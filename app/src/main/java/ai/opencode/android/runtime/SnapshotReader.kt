package ai.opencode.android.runtime

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 2026-12-11 (fork, option 2): reads a saved snapshot tree from the server's snapshot store and writes its files into
 * another folder, with the device's git.
 *
 * It only READS the server's snapshot repository: `read-tree` and `checkout-index` run with a temporary index file, so
 * the server's own index and objects are not changed. The original project folder and the server's revert state are
 * never touched.
 */
object SnapshotReader {
    private const val TIMEOUT_SECONDS = 300L
    private val hex = Regex("^[0-9a-f]{40,64}$")

    class Failure(message: String) : RuntimeException(message)

    /**
     * The snapshot repository under [snapshotBase] (`<data>/opencode/snapshot`) that holds [tree]. The store is
     * `<projectID>/<worktree hash>`; a tree id is a content hash, so every repository is asked and the first that has it
     * is used. Null when none holds it.
     */
    fun findRepo(git: File, env: Map<String, String>, snapshotBase: File, tree: String): File? {
        if (!hex.matches(tree)) return null
        val repos = snapshotBase.listFiles().orEmpty()
            .filter { it.isDirectory }
            .flatMap { project -> project.listFiles().orEmpty().filter { File(it, "HEAD").isFile } }
        return repos.firstOrNull { dir ->
            run(git, env, snapshotBase, listOf("--git-dir", dir.absolutePath, "cat-file", "-e", "$tree^{tree}")).exit == 0
        }
    }

    /**
     * Writes the files of [tree] (from [gitDir]) into [into], which must be an empty folder. Files that the snapshot does
     * not have are not created. Throws [Failure] with git's own first line when git refuses.
     */
    fun extract(git: File, env: Map<String, String>, gitDir: File, tree: String, into: File, tempIndex: File) {
        require(hex.matches(tree)) { "bad tree id" }
        require(into.isDirectory) { "the folder is not there" }
        tempIndex.parentFile?.mkdirs()
        tempIndex.delete()
        val indexEnv = env + mapOf("GIT_INDEX_FILE" to tempIndex.absolutePath)
        try {
            val read = run(git, indexEnv, into, listOf("--git-dir", gitDir.absolutePath, "read-tree", tree))
            if (read.exit != 0) throw Failure("read-tree failed: ${read.firstLine}")
            val out = run(
                git, indexEnv, into,
                listOf("--git-dir", gitDir.absolutePath, "--work-tree", into.absolutePath, "checkout-index", "-a", "-f"),
            )
            if (out.exit != 0) throw Failure("checkout-index failed: ${out.firstLine}")
        } finally {
            tempIndex.delete()
        }
    }

    /** How many entries [tree] has, as `ls-tree -r` lists them (a symbolic link is one entry). */
    fun treeFileCount(git: File, env: Map<String, String>, gitDir: File, tree: String): Int {
        require(hex.matches(tree)) { "bad tree id" }
        val r = run(git, env, gitDir, listOf("--git-dir", gitDir.absolutePath, "ls-tree", "-r", "--name-only", tree))
        if (r.exit != 0) throw Failure("ls-tree failed: ${r.firstLine}")
        return r.output.lines().count { it.isNotBlank() }
    }

    /** How many files [folder] holds, not following symbolic links and not counting its top-level `.git`. */
    fun folderFileCount(folder: File): Int {
        val root = folder.toPath()
        return java.nio.file.Files.walk(root).use { stream ->
            stream
                .filter { it != root }
                .filter { !(it.startsWith(root.resolve(".git"))) }
                .filter { !java.nio.file.Files.isDirectory(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }
                .count()
                .toInt()
        }
    }

    /** The environment the server's git gets (same HOME and trust), for the device's git. */
    fun env(paths: RuntimePaths): Map<String, String> = mapOf(
        "HOME" to paths.home.absolutePath,
        "TMPDIR" to paths.tmp.absolutePath,
        "GIT_EXEC_PATH" to paths.binDir.absolutePath,
        "PATH" to paths.binDir.absolutePath + ":/system/bin",
    )

    private class Result(val exit: Int, val output: String) {
        val firstLine: String get() = output.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(240)
    }

    private fun run(git: File, env: Map<String, String>, dir: File, args: List<String>): Result {
        if (!git.exists()) return Result(-1, "bundled git is missing")
        val pb = ProcessBuilder(listOf(git.absolutePath, "-c", "gc.auto=0") + args).directory(dir).redirectErrorStream(true)
        pb.environment().apply {
            keys.removeAll { it.startsWith("GIT_CONFIG_") }
            putAll(env)
        }
        return try {
            val proc = pb.start()
            if (!proc.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                return Result(-1, "git did not finish in time")
            }
            Result(proc.exitValue(), proc.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            Result(-1, "git did not start: ${e.message}")
        }
    }
}
