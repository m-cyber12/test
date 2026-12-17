package ai.opencode.android.projects

import java.io.File

/**
 * 2026-12-17 (owner approved): review and merge of a linked worktree into master, for LOCAL projects. Nothing is pushed.
 *
 * JGit cannot read a linked worktree (it has no commondir support), so every step runs the real `git` binary through
 * [Runner]. The runtime supplies the bundled binary, its safe.directory trust and the commit identity.
 *
 * The steps: save the worktree's own work as a commit, give its detached HEAD a branch named after its folder, then merge
 * that branch into master in the main checkout. A conflict is aborted, so both folders are left as they were.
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

    enum class Status { MERGED, UP_TO_DATE, MAIN_NOT_ON_MASTER, MAIN_DIRTY, NO_MASTER, CONFLICT, FAILED }

    data class Outcome(val status: Status, val branch: String = "", val detail: String = "")

    /** The branch a worktree merges from: its folder name, which is unique under the project's worktrees folder. */
    fun branchFor(folder: File): String =
        folder.name.replace(Regex("[^A-Za-z0-9._-]"), "-").ifEmpty { "worktree" }

    /**
     * How many files the worktree changed since it forked from master: tracked changes (saved or not) plus the new files
     * not yet saved. 0 when git cannot read the folder, so the row simply offers no merge.
     */
    fun changedFiles(runner: Runner, folder: File): Int {
        val fork = runner.run(folder, listOf("merge-base", "HEAD", MAIN))
        if (!fork.ok) return 0
        val tracked = runner.run(folder, listOf("diff", "--name-only", fork.out.trim()))
        val untracked = runner.run(folder, listOf("ls-files", "--others", "--exclude-standard"))
        if (!tracked.ok || !untracked.ok) return 0
        return (names(tracked.out) + names(untracked.out)).toSet().size
    }

    fun mergeWorktree(runner: Runner, main: File, folder: File): Outcome {
        val branch = branchFor(folder)
        if (!runner.run(main, listOf("rev-parse", "--verify", "-q", "refs/heads/$MAIN")).ok) {
            return Outcome(Status.NO_MASTER, branch)
        }
        val head = runner.run(main, listOf("rev-parse", "--abbrev-ref", "HEAD"))
        if (!head.ok || head.out.trim() != MAIN) return Outcome(Status.MAIN_NOT_ON_MASTER, branch)
        val dirty = runner.run(main, listOf("status", "--porcelain"))
        if (!dirty.ok) return Outcome(Status.FAILED, branch, dirty.err.take(MAX))
        if (dirty.out.isNotBlank()) return Outcome(Status.MAIN_DIRTY, branch)

        save(runner, folder)?.let { return Outcome(Status.FAILED, branch, it) }

        // A worktree is created detached. Its work gets a branch of its own, so the merge has a name to refer to.
        val current = runner.run(folder, listOf("symbolic-ref", "-q", "--short", "HEAD"))
        if (!current.ok || current.out.isBlank()) {
            val made = runner.run(folder, listOf("switch", "-c", branch))
            if (!made.ok) return Outcome(Status.FAILED, branch, made.err.ifBlank { made.out }.take(MAX))
        }

        val ahead = runner.run(main, listOf("rev-list", "--count", "$MAIN..$branch"))
        if (!ahead.ok) return Outcome(Status.FAILED, branch, ahead.err.take(MAX))
        if (ahead.out.trim() == "0") return Outcome(Status.UP_TO_DATE, branch)

        val merged = runner.run(main, listOf("merge", "--no-edit", branch))
        if (merged.ok) return Outcome(Status.MERGED, branch)
        val conflicted = runner.run(main, listOf("rev-parse", "-q", "--verify", "MERGE_HEAD")).ok
        // Undoes a conflicted merge; with no merge in progress git only reports that, which is harmless.
        runner.run(main, listOf("merge", "--abort"))
        return if (conflicted) {
            Outcome(Status.CONFLICT, branch)
        } else {
            Outcome(Status.FAILED, branch, merged.err.ifBlank { merged.out }.take(MAX))
        }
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
