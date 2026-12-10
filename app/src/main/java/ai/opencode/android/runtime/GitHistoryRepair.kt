package ai.opencode.android.runtime

import java.io.File

/**
 * 2026-12-10 (owner: "fix restore like past"). Earlier fork builds made a first commit in the ORIGINAL project folder before
 * the fork. The server derives a project's ID from its root commit once one exists, so the ID changed. Snapshots of older
 * prompts are stored under the old ID, and restore failed with HTTP 500 after that.
 *
 * This removes only the app's own first commit, and only where it is the one and only commit, has no parent, carries the
 * app's message, and is the only ref. The project's files are not touched. The whole `.git` folder is copied to app storage
 * first, so the change can be undone by copying it back. Forks (`<name>-fork`) are skipped: their first commit is the one
 * the fork flow makes on purpose. Each project is handled once; a marker file records it.
 */
object GitHistoryRepair {
    private val forkFolder = Regex(".*-fork(-\\d+)?$")

    /** Repairs every project folder under [projectsRoot]. Failures skip that project and are logged. */
    fun run(paths: RuntimePaths, projectsRoot: File, backupRoot: File, log: (String) -> Unit) {
        val dirs = projectsRoot.listFiles().orEmpty().filter { File(it, ".git").isDirectory }
        for (dir in dirs) {
            if (forkFolder.matches(dir.name)) continue
            val marker = File(backupRoot, dir.name + ".repaired")
            if (marker.exists()) continue
            runCatching { repairOne(paths, dir, backupRoot, log) }
                .onFailure { log("repair ${dir.name}: skipped (${it.message})") }
        }
    }

    private fun repairOne(paths: RuntimePaths, dir: File, backupRoot: File, log: (String) -> Unit) {
        val branch = git(paths, dir, listOf("symbolic-ref", "-q", "HEAD"))?.trim()
        if (branch.isNullOrEmpty()) return
        if (git(paths, dir, listOf("rev-list", "--all", "--count"))?.trim() != "1") return
        if (git(paths, dir, listOf("log", "-1", "--format=%s"))?.trim() != GitFirstCommit.MESSAGE) return
        val parents = git(paths, dir, listOf("rev-list", "--parents", "-n", "1", "HEAD"))?.trim().orEmpty()
        if (parents.split(" ").size != 1) return
        val refs = git(paths, dir, listOf("for-each-ref", "--format=%(refname)"))
            ?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (refs != listOf(branch)) return

        // The backup comes first: if it cannot be made, nothing is changed.
        val backup = File(backupRoot, dir.name)
        backup.deleteRecursively()
        File(dir, ".git").copyRecursively(File(backup, ".git"), overwrite = true)

        val commit = git(paths, dir, listOf("rev-parse", "HEAD"))?.trim().orEmpty()
        val del = GitFirstCommit.run(paths, dir, listOf("update-ref", "-d", branch))
        check(del.exit == 0) { "update-ref failed: ${del.output.trim().take(200)}" }
        File(backupRoot, dir.name + ".repaired").apply { parentFile?.mkdirs() }.writeText("commit=$commit\nbranch=$branch\n")
        log("repair ${dir.name}: removed the app's first commit $commit (files kept; backup in ${backup.path})")
    }

    private fun git(paths: RuntimePaths, dir: File, args: List<String>): String? {
        val r = GitFirstCommit.run(paths, dir, args)
        return if (r.exit == 0) r.output else null
    }
}
