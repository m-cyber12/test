package ai.opencode.android.projects

import java.io.File

/**
 * 2026-12-17 (owner approved), 2026-12-18 (merge button removed; merges now go through pull requests, see [PullGit]):
 * the git runner for a linked worktree, the save of its pending work, its changed-file count and the branch name of its
 * folder. JGit cannot read a linked worktree (it has no commondir support), so every step runs the real `git` binary
 * through [Runner]. The runtime supplies the bundled binary, its safe.directory trust and the commit identity.
 */
object WorktreeMerge {

    const val MAIN = "master"

    /** Runs git with [args] in [dir]. */
    fun interface Runner {
        fun run(dir: File, args: List<String>): Run
    }

    data class Run(val code: Int, val out: String, val err: String) {
        val ok: Boolean get() = code == 0
    }

    /** The branch a worktree merges from: its folder name, which is unique under the project's worktrees folder. */
    fun branchFor(folder: File): String =
        folder.name.replace(Regex("[^A-Za-z0-9._-]"), "-").ifEmpty { "worktree" }

    /**
     * How many files the worktree changed since it forked from [main]: tracked changes (saved or not) plus the new files
     * not yet saved. 0 when git cannot read the folder, so the row simply offers no merge.
     */
    fun changedFiles(runner: Runner, folder: File, main: String = MAIN): Int {
        val fork = runner.run(folder, listOf("merge-base", "HEAD", main))
        if (!fork.ok) return 0
        val tracked = runner.run(folder, listOf("diff", "--name-only", fork.out.trim()))
        val untracked = runner.run(folder, listOf("ls-files", "--others", "--exclude-standard"))
        if (!tracked.ok || !untracked.ok) return 0
        return (names(tracked.out) + names(untracked.out)).toSet().size
    }

    /**
     * Commits the worktree's pending work on its own HEAD, the way the main checkout's auto-save does: tracked changes,
     * and new files up to [AutoCommit.MAX_NEW_FILE_BYTES]. Null when done or when there was nothing to save; else the reason.
     */
    fun save(runner: Runner, folder: File): String? {
        val untracked = runner.run(folder, listOf("ls-files", "--others", "--exclude-standard"))
        if (!untracked.ok) return "list: ${untracked.err.take(MAX)}"
        for (name in names(untracked.out)) {
            if (File(folder, name).length() <= AutoCommit.MAX_NEW_FILE_BYTES) {
                val add = runner.run(folder, listOf("add", "--", name))
                if (!add.ok) return "add: ${add.err.take(MAX)}"
            }
        }
        val tracked = runner.run(folder, listOf("add", "-u"))
        if (!tracked.ok) return "add: ${tracked.err.take(MAX)}"
        val staged = runner.run(folder, listOf("diff", "--cached", "--quiet"))
        if (staged.code == 0) return null
        if (staged.code != 1) return "diff: ${staged.err.take(MAX)}"
        val commit = runner.run(folder, listOf("commit", "-q", "-m", AutoCommit.FALLBACK_NAME))
        return if (commit.ok) null else "commit: ${commit.err.ifBlank { commit.out }.take(MAX)}"
    }

    /** One path per line, without the carriage return some platforms add. */
    fun names(text: String): List<String> =
        text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotEmpty() }.toList()

    private const val MAX = 160
}
