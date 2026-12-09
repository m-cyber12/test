package ai.opencode.android.runtime

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 2026-12-09 (fork files, owner choice: "make an initial commit in the project"). A worktree is made from HEAD, so a
 * project with no commit cannot be forked. This runs the bundled git in the project folder, as GitProbe does, to look
 * for a commit and to make one from the files as they are now.
 *
 * It only ever adds files git does not ignore (`git add -A` honours .gitignore) and makes one commit. It never pushes
 * and never changes branches or remotes. If git has no user identity, the commit uses "OpenCode" for this one commit only.
 */
object GitFirstCommit {
    private const val TIMEOUT_SECONDS = 120L
    private const val IDENTITY_NAME = "OpenCode"
    private const val IDENTITY_EMAIL = "opencode@localhost"
    const val MESSAGE = "Initial commit (made by OpenCode so a chat can be forked)"

    /** True when the folder's git has a commit (HEAD resolves). */
    fun hasCommit(paths: RuntimePaths, dir: File): Boolean =
        run(paths, dir, listOf("rev-parse", "--verify", "-q", "HEAD")).exit == 0

    /** Commits the folder's files as they are now. Fails with git's own first line when git refuses. */
    fun makeFirstCommit(paths: RuntimePaths, dir: File) {
        val add = run(paths, dir, listOf("add", "-A"))
        if (add.exit != 0) error("git add failed: ${add.firstLine}")
        val hasIdentity = run(paths, dir, listOf("config", "user.email")).exit == 0
        val identity = if (hasIdentity) emptyList() else listOf("-c", "user.name=$IDENTITY_NAME", "-c", "user.email=$IDENTITY_EMAIL")
        // --allow-empty: a folder with no files still gets a commit, so a worktree can start from it.
        val commit = run(paths, dir, identity + listOf("commit", "--allow-empty", "-q", "-m", MESSAGE))
        if (commit.exit != 0) error("git commit failed: ${commit.firstLine}")
    }

    private class Result(val exit: Int, val output: String) {
        val firstLine: String get() = output.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty().take(240)
    }

    private fun run(paths: RuntimePaths, dir: File, args: List<String>): Result {
        val git = paths.gitBinary()
        if (!git.exists()) return Result(-1, "bundled git is missing")
        val pb = ProcessBuilder(listOf(git.absolutePath) + args).directory(dir).redirectErrorStream(true)
        pb.environment().apply {
            // The same environment the server's git gets, so it trusts the same folders.
            keys.removeAll { it.startsWith("GIT_CONFIG_") }
            put("HOME", paths.home.absolutePath)
            put("TMPDIR", paths.tmp.absolutePath)
            put("GIT_EXEC_PATH", paths.binDir.absolutePath)
            put("PATH", paths.binDir.absolutePath + ":/system/bin")
            putAll(RuntimeEnv.gitTrustEnv(listOf(dir.canonicalPath)))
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
