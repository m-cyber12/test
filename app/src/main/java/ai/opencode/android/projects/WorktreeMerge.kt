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

    /** One file a worktree changed since it forked from master, with its added and removed lines. */
    data class Change(val path: String, val added: Int, val removed: Int)

    private const val MAX_DIFF_CHARS = 200_000

    /** The commit the worktree forked from master at, or null when git cannot say. */
    private fun forkOf(runner: Runner, folder: File): String? {
        val fork = runner.run(folder, listOf("merge-base", "HEAD", MAIN))
        return if (fork.ok) fork.out.trim().ifEmpty { null } else null
    }

    /**
     * The files a worktree changed since it forked from master, with their line counts (2026-12-19, owner: details of a
     * worktree). The same set [changedFiles] counts, so the list and the row's count agree.
     */
    fun changes(runner: Runner, folder: File): Result<List<Change>> {
        val fork = forkOf(runner, folder) ?: return Result.failure(IllegalStateException("no fork point with $MAIN"))
        val numstat = runner.run(folder, listOf("diff", "--numstat", "--no-renames", fork))
        if (!numstat.ok) return Result.failure(IllegalStateException(problemOf(numstat)))
        val untracked = runner.run(folder, listOf("ls-files", "--others", "--exclude-standard"))
        if (!untracked.ok) return Result.failure(IllegalStateException(problemOf(untracked)))
        val listed = numstat.out.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split('\t', limit = 3)
            if (p.size < 3) null else Change(p[2], p[0].toIntOrNull() ?: 0, p[1].toIntOrNull() ?: 0)
        }.toList()
        val seen = listed.map { it.path }.toSet()
        val extra = names(untracked.out).filter { it !in seen }.map { Change(it, 0, 0) }
        return Result.success((listed + extra).sortedBy { it.path })
    }

    /** The diff of one file since the fork point, cut at [MAX_DIFF_CHARS]. Empty when git has no diff for it. */
    fun changeDiff(runner: Runner, folder: File, path: String): Result<String> {
        val fork = forkOf(runner, folder) ?: return Result.failure(IllegalStateException("no fork point with $MAIN"))
        val r = runner.run(folder, listOf("diff", "--no-renames", fork, "--", path))
        if (!r.ok) return Result.failure(IllegalStateException(problemOf(r)))
        return Result.success(r.out.take(MAX_DIFF_CHARS))
    }

    /** git's own words for a failed call: its error text, else its output, else the exit code. */
    private fun problemOf(r: Run): String = r.err.ifBlank { r.out }.trim().ifEmpty { "git exit ${r.code}" }.take(240)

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

    /**
     * When the folder's branch was started and last committed, in epoch seconds (2026-12-20, owner: the details show them).
     * [first] is the oldest commit the branch has of its own, not in master; [last] is its HEAD. Null where git cannot say.
     */
    fun datesOf(runner: Runner, folder: File): Pair<Long?, Long?> {
        val last = runner.run(folder, listOf("log", "-1", "--format=%ct", "HEAD")).out.trim().toLongOrNull()
        val first = runner.run(folder, listOf("log", "--reverse", "--format=%ct", "refs/heads/$MAIN..HEAD"))
            .out.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.toLongOrNull()
        return first to last
    }

    /** One path per line, without the carriage return some platforms add. */
    fun names(text: String): List<String> =
        text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotEmpty() }.toList()

    private const val MAX = 160
}
