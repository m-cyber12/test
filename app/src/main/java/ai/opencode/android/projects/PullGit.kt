package ai.opencode.android.projects

import java.io.File

/**
 * 2026-12-18 (owner approved): the git side of the local pull requests. A pull request brings a [compare] branch into a
 * [base] branch. This object compares the two, says whether they merge cleanly, lists the commits and files, shows the
 * diff of one file, and merges. Every step runs the bundled git through [WorktreeMerge.Runner]. Nothing is pushed.
 *
 * A git failure is never reported as "nothing new": it comes back as [Comparison.problem] (or a failed merge outcome) with
 * git's own words, so the reason is visible.
 *
 * A merge always makes a merge commit, so a merged pull request keeps its own commits: they are the commits between the
 * merge commit's first and second parents.
 */
object PullGit {

    data class Commit(val sha: String, val subject: String, val author: String, val time: Long)

    data class FileChange(val path: String, val added: Int, val removed: Int)

    /** NOTHING_NEW: the compare branch has no commit the base lacks. UNKNOWN: git could not say (see the problem). */
    enum class Mergeable { CLEAN, CONFLICTS, NOTHING_NEW, UNKNOWN }

    data class Comparison(
        val base: String,
        val compare: String,
        val commits: List<Commit>,
        val files: List<FileChange>,
        val mergeable: Mergeable,
        /** The files that would conflict. Empty when the merge is clean or git did not say. */
        val conflicts: List<String>,
        /** What the user reads when the comparison could not be read, or "". Never git's raw text (2026-12-20, owner). */
        val problem: String = "",
        /** Commits the base has that the branch lacks. The Update button shows when this is above zero (2026-12-19). */
        val behind: Int = 0,
        /** git's own words for [problem], for the runtime log (Settings > Diagnostics). */
        val raw: String = "",
    )

    enum class Status { MERGED, CONFLICTS, NOTHING_NEW, MAIN_DIRTY, BASE_MISSING, FAILED }

    data class MergeOutcome(val status: Status, val sha: String = "", val detail: String = "")

    private data class Check(val state: Mergeable, val conflicts: List<String>, val problem: String)

    private val SHA = Regex("[0-9a-f]{40}")

    /** A revision as git reads it: a full commit id as it is, a branch name as refs/heads/<name>. */
    fun ref(name: String): String = if (SHA.matches(name)) name else "refs/heads/$name"

    /** Branch name to the folder that has it checked out. */
    fun checkedOut(runner: WorktreeMerge.Runner, dir: File): Map<String, File> {
        val r = runner.run(dir, listOf("worktree", "list", "--porcelain"))
        if (!r.ok) return emptyMap()
        val out = LinkedHashMap<String, File>()
        var folder: String? = null
        for (line in r.out.lineSequence()) {
            if (line.startsWith("worktree ")) {
                folder = line.removePrefix("worktree ").trim()
            } else if (line.startsWith("branch refs/heads/")) {
                val name = line.removePrefix("branch refs/heads/").trim()
                folder?.let { out[name] = File(it) }
            }
        }
        return out
    }

    /** Every folder of the repository, as `git worktree list` gives them: the main checkout first. */
    fun folders(runner: WorktreeMerge.Runner, dir: File): List<File> {
        val r = runner.run(dir, listOf("worktree", "list", "--porcelain"))
        if (!r.ok) return emptyList()
        return r.out.lineSequence().filter { it.startsWith("worktree ") }
            .map { File(it.removePrefix("worktree ").trim()) }.toList()
    }

    /** The folders whose HEAD is detached (a worktree that has no branch yet). Their work can be named as a branch. */
    fun detachedFolders(runner: WorktreeMerge.Runner, dir: File): List<File> {
        val r = runner.run(dir, listOf("worktree", "list", "--porcelain"))
        if (!r.ok) return emptyList()
        val out = mutableListOf<File>()
        var folder: String? = null
        for (line in r.out.lineSequence()) {
            if (line.startsWith("worktree ")) folder = line.removePrefix("worktree ").trim()
            if (line.trim() == "detached" && folder != null) out += File(folder)
        }
        return out
    }

    /** The commit a folder's HEAD is at, or null when git cannot say. */
    fun headOf(runner: WorktreeMerge.Runner, folder: File): String? {
        val r = runner.run(folder, listOf("rev-parse", "--verify", "-q", "HEAD"))
        return if (r.ok) r.out.trim().ifEmpty { null } else null
    }

    /**
     * Makes the work of [folder] a named branch, so a pull request can refer to it. The folder's pending work is saved
     * first. A folder already on a branch keeps it. Returns the branch name, or the reason it failed.
     */
    fun ensureBranch(runner: WorktreeMerge.Runner, folder: File): Result<String> {
        WorktreeMerge.save(runner, folder)?.let { return Result.failure(IllegalStateException("save: $it")) }
        val current = runner.run(folder, listOf("symbolic-ref", "-q", "--short", "HEAD"))
        if (current.ok && current.out.isNotBlank()) return Result.success(current.out.trim())
        val base = WorktreeMerge.branchFor(folder)
        var name = base
        var n = 2
        while (runner.run(folder, listOf("rev-parse", "--verify", "-q", "refs/heads/$name")).ok && n <= 10) {
            name = "$base-$n"
            n++
        }
        val made = runner.run(folder, listOf("switch", "-c", name))
        return if (made.ok) Result.success(name)
        else Result.failure(IllegalStateException(problemOf(made)))
    }

    /**
     * The comparison of [compare] against [base], as a pull request shows it. Each side is a branch name or a full commit
     * id. Every folder of the repository shares the branches, so [dir] can be any folder of the project.
     */
    fun compare(runner: WorktreeMerge.Runner, dir: File, base: String, compare: String): Comparison {
        val baseRef = ref(base)
        val compareRef = ref(compare)
        // A branch removed with its worktree is said so, not git's "ambiguous argument" (2026-12-20, owner).
        if (!SHA.matches(compare) && !runner.run(dir, listOf("show-ref", "--verify", "-q", compareRef)).ok) {
            return Comparison(
                base, compare, emptyList(), emptyList(), Mergeable.UNKNOWN, emptyList(),
                "The branch $compare no longer exists in this project, so this pull request cannot be merged here.",
            )
        }
        val commits = commitsOf(runner, dir, listOf("$baseRef..$compareRef"))
        val files = filesOf(runner, dir, listOf("$baseRef...$compareRef"))
        val failed = commits.exceptionOrNull()?.message ?: files.exceptionOrNull()?.message
        if (failed != null) return unreadable(base, compare, failed)
        val list = commits.getOrThrow()
        // Counted before the early return: a branch with no commits of its own can still be behind the base.
        val behind = runner.run(dir, listOf("rev-list", "--count", "$compareRef..$baseRef")).out.trim().toIntOrNull() ?: 0
        if (list.isEmpty()) return Comparison(base, compare, list, files.getOrThrow(), Mergeable.NOTHING_NEW, emptyList(), "", behind)
        val check = mergeability(runner, dir, baseRef, compareRef)
        return Comparison(base, compare, list, files.getOrThrow(), check.state, check.conflicts, check.problem, behind)
    }

    /**
     * Brings the base into the compare branch, so a pull request that is behind can merge (2026-12-19, owner: an Update
     * button, as on GitHub). A folder that has the compare branch open gets the merge there, and that folder must be
     * clean; otherwise the merge commit is written without a checkout. A conflict changes nothing. MERGED means the branch
     * moved; NOTHING_NEW means it was already up to date.
     */
    fun update(runner: WorktreeMerge.Runner, dir: File, base: String, compare: String, message: String): MergeOutcome {
        val baseRef = ref(base)
        val compareRef = ref(compare)
        if (!runner.run(dir, listOf("rev-parse", "--verify", "-q", baseRef)).ok) return MergeOutcome(Status.BASE_MISSING)
        // A count, not the list: a branch far behind a long-lived master costs one number, not every commit (large projects).
        val behind = countBehind(runner, dir, base, compare)
        if (behind.isFailure) return MergeOutcome(Status.FAILED, detail = behind.exceptionOrNull()?.message.orEmpty())
        if (behind.getOrThrow() == 0) return MergeOutcome(Status.NOTHING_NEW)
        // 2026-12-19 (owner: every pull request came out one unknown commit behind). A branch with no commit of its own only
        // moves forward: the update is a fast-forward, so no "Update" merge commit is made for the next merge to carry.
        if (isOnlyBehind(runner, dir, baseRef, compareRef)) return fastForward(runner, dir, compare, baseRef)
        val check = mergeability(runner, dir, compareRef, baseRef)
        if (check.state == Mergeable.CONFLICTS) return MergeOutcome(Status.CONFLICTS)
        if (check.state == Mergeable.UNKNOWN) return MergeOutcome(Status.FAILED, detail = check.problem)
        val holder = checkedOut(runner, dir)[compare]
            ?: return mergeWithoutCheckout(runner, dir, compare, base, message)
        val dirty = runner.run(holder, listOf("status", "--porcelain"))
        if (!dirty.ok) return MergeOutcome(Status.FAILED, detail = problemOf(dirty))
        if (dirty.out.isNotBlank()) return MergeOutcome(Status.MAIN_DIRTY)
        val merged = runner.run(holder, listOf("merge", "--no-ff", "-m", message, baseRef))
        if (merged.ok) {
            return MergeOutcome(Status.MERGED, sha = runner.run(holder, listOf("rev-parse", "HEAD")).out.trim())
        }
        runner.run(holder, listOf("merge", "--abort"))
        return MergeOutcome(Status.FAILED, detail = problemOf(merged))
    }

    /** True when [compare] is a branch and every commit of it is already in [base]: it can only move forward. */
    private fun isOnlyBehind(runner: WorktreeMerge.Runner, dir: File, baseRef: String, compareRef: String): Boolean {
        val isBranch = runner.run(dir, listOf("show-ref", "--verify", "-q", compareRef)).ok
        return isBranch && runner.run(dir, listOf("merge-base", "--is-ancestor", compareRef, baseRef)).ok
    }

    /**
     * Moves [compare] to [baseRef] without a merge commit. A folder that has the branch open gets the move there, and that
     * folder must be clean. Otherwise the branch ref is moved, if it is still where it was read.
     */
    private fun fastForward(runner: WorktreeMerge.Runner, dir: File, compare: String, baseRef: String): MergeOutcome {
        val holder = checkedOut(runner, dir)[compare]
        if (holder != null) {
            val dirty = runner.run(holder, listOf("status", "--porcelain"))
            if (!dirty.ok) return MergeOutcome(Status.FAILED, detail = problemOf(dirty))
            if (dirty.out.isNotBlank()) return MergeOutcome(Status.MAIN_DIRTY)
            val moved = runner.run(holder, listOf("merge", "--ff-only", baseRef))
            if (!moved.ok) return MergeOutcome(Status.FAILED, detail = problemOf(moved))
        } else {
            val before = runner.run(dir, listOf("rev-parse", "refs/heads/$compare")).out.trim()
            val target = runner.run(dir, listOf("rev-parse", baseRef)).out.trim()
            val moved = runner.run(dir, listOf("update-ref", "-m", "update", "refs/heads/$compare", target, before))
            if (!moved.ok) return MergeOutcome(Status.FAILED, detail = problemOf(moved))
        }
        val sha = runner.run(dir, listOf("rev-parse", "refs/heads/$compare")).out.trim()
        return MergeOutcome(Status.MERGED, sha = sha)
    }

    /**
     * How many commits [base] has that [compare] lacks: the Update button's count and the notice's number. A git failure
     * is returned, so a broken repository is never read as "up to date".
     */
    fun countBehind(runner: WorktreeMerge.Runner, dir: File, base: String, compare: String): Result<Int> {
        val r = runner.run(dir, listOf("rev-list", "--count", "${ref(compare)}..${ref(base)}"))
        if (!r.ok) return Result.failure(IllegalStateException(problemOf(r)))
        return Result.success(r.out.trim().toIntOrNull() ?: 0)
    }

    /** A comparison git could not read: the user is told so in plain words, and git's exact text goes to the log. */
    private fun unreadable(base: String, compare: String, raw: String) = Comparison(
        base, compare, emptyList(), emptyList(), Mergeable.UNKNOWN, emptyList(),
        "Git could not read this branch's commits or files.",
        raw = raw,
    )

    /**
     * The commits the branch has that master does not, newest first: the same range the pull request counts. A branch
     * already merged has none left, so its own history (from where it forked) is listed instead (2026-12-21, owner).
     */
    fun branchCommits(runner: WorktreeMerge.Runner, folder: File, main: String = WorktreeMerge.MAIN): Result<List<Commit>> {
        // The main branch has nothing to be measured from, so its own history is its list (2026-12-21: it showed zero).
        if (currentBranch(runner, folder) == main) return commitsOf(runner, folder, listOf("HEAD"))
        // No cap on the count: a limit would make this count differ from the pull request's (owner, 2026-12-21).
        val ahead = commitsOf(runner, folder, listOf("${ref(main)}..HEAD"))
        if (ahead.isFailure || ahead.getOrThrow().isNotEmpty()) return ahead
        return commitsOf(runner, folder, listOf("${branchStart(runner, folder, main)}..HEAD"))
    }

    /** Whether the branch exists in the repository. */
    fun hasBranch(runner: WorktreeMerge.Runner, dir: File, name: String): Boolean =
        runner.run(dir, listOf("show-ref", "--verify", "-q", ref(name))).ok

    /**
     * The branch the project's main checkout is on: the base the branches are measured from. A project whose main branch
     * is not named master (2026-12-21: the details showed "ambiguous argument 'master..HEAD'") uses its own name. A
     * detached main checkout falls back to master.
     */
    fun mainBranch(runner: WorktreeMerge.Runner, root: File): String {
        val r = runner.run(root, listOf("symbolic-ref", "-q", "--short", "HEAD"))
        return if (r.ok && r.out.isNotBlank()) r.out.trim() else WorktreeMerge.MAIN
    }

    /** When a branch was made and when its last commit was made, in epoch seconds; null where git cannot say. */
    data class BranchDates(val made: Long?, val lastCommit: Long?)

    fun branchDates(runner: WorktreeMerge.Runner, folder: File): BranchDates {
        val last = runner.run(folder, listOf("log", "-1", "--format=%ct", "HEAD")).out.trim().toLongOrNull()
        val name = currentBranch(runner, folder)
        val made = if (name == null) null else {
            // The oldest entry of the branch's reflog is the moment it was made.
            val history = runner.run(folder, listOf("log", "-g", "--format=%ct", "refs/heads/$name"))
            history.out.lineSequence().filter { it.isNotBlank() }.lastOrNull()?.trim()?.toLongOrNull()
        }
        return BranchDates(made, last)
    }

    /** The branch a folder has checked out, or null when its HEAD is detached. */
    fun currentBranch(runner: WorktreeMerge.Runner, folder: File): String? {
        val r = runner.run(folder, listOf("symbolic-ref", "-q", "--short", "HEAD"))
        return if (r.ok) r.out.trim().ifEmpty { null } else null
    }

    /** A closed pull request can be reopened while both of its branches still exist (2026-12-21, owner). */
    fun canReopen(runner: WorktreeMerge.Runner, dir: File, base: String, compare: String): Boolean =
        branchExists(runner, dir, base) && branchExists(runner, dir, compare)

    private fun branchExists(runner: WorktreeMerge.Runner, dir: File, name: String): Boolean =
        SHA.matches(name) || runner.run(dir, listOf("show-ref", "--verify", "-q", ref(name))).ok

    /**
     * Where the branch's own commits start: the point it forked from master, which git keeps while master moves on. A merged
     * branch has no fork point left, so its creation point is used. Failing both, master itself.
     */
    private fun branchStart(runner: WorktreeMerge.Runner, folder: File, main: String): String {
        val fork = runner.run(folder, listOf("merge-base", "--fork-point", ref(main), "HEAD"))
        if (fork.ok && fork.out.isNotBlank()) return fork.out.trim()
        val name = runner.run(folder, listOf("symbolic-ref", "-q", "--short", "HEAD"))
        if (name.ok && name.out.isNotBlank()) {
            val history = runner.run(folder, listOf("log", "-g", "--format=%H", "refs/heads/${name.out.trim()}"))
            if (history.ok) history.out.lineSequence().filter { it.isNotBlank() }.lastOrNull()?.let { return it.trim() }
        }
        return ref(main)
    }

    /** One commit's changes as a patch, cut at [MAX_DIFF]. For the commit's own page in the branch details. */
    fun commitPatch(runner: WorktreeMerge.Runner, folder: File, sha: String): String {
        val r = runner.run(folder, listOf("show", "--format=", "--no-color", sha))
        return if (r.ok) r.out.take(MAX_DIFF) else problemOf(r)
    }

    /** One file's diff, from the base to the compare branch. */
    fun fileDiff(runner: WorktreeMerge.Runner, dir: File, base: String, compare: String, path: String): String {
        val r = runner.run(dir, listOf("diff", "${ref(base)}...${ref(compare)}", "--", path))
        return if (r.ok) r.out.take(MAX_DIFF) else problemOf(r)
    }

    /**
     * Merges [compare] into [base] with a merge commit. The merge runs in the folder that has [base] checked out, the main
     * checkout or a worktree, and that folder must be clean. When no folder has [base] checked out, the merge commit is
     * written straight to the branch. A conflict changes nothing.
     */
    fun merge(
        runner: WorktreeMerge.Runner,
        dir: File,
        base: String,
        compare: String,
        message: String,
    ): MergeOutcome {
        val baseRef = ref(base)
        val compareRef = ref(compare)
        if (!runner.run(dir, listOf("rev-parse", "--verify", "-q", baseRef)).ok) {
            return MergeOutcome(Status.BASE_MISSING)
        }
        val commits = commitsOf(runner, dir, listOf("$baseRef..$compareRef"))
        if (commits.isFailure) return MergeOutcome(Status.FAILED, detail = commits.exceptionOrNull()?.message.orEmpty())
        if (commits.getOrThrow().isEmpty()) return MergeOutcome(Status.NOTHING_NEW)
        val check = mergeability(runner, dir, baseRef, compareRef)
        if (check.state == Mergeable.CONFLICTS) return MergeOutcome(Status.CONFLICTS)
        if (check.state == Mergeable.UNKNOWN) return MergeOutcome(Status.FAILED, detail = check.problem)
        // Git lets a branch move in the folder that has it open, so that folder takes the merge (2026-12-20, owner).
        val holder = checkedOut(runner, dir)[base]
            ?: return mergeWithoutCheckout(runner, dir, base, compare, message).also { out ->
                if (out.status == Status.MERGED) followMerge(runner, dir, compare, out.sha)
            }
        return mergeInFolder(runner, holder, compare, message)
    }

    /** Merges [compare] into the branch checked out in [dir], which must be clean. */
    private fun mergeInFolder(runner: WorktreeMerge.Runner, dir: File, compare: String, message: String): MergeOutcome {
        val dirty = runner.run(dir, listOf("status", "--porcelain"))
        if (!dirty.ok) return MergeOutcome(Status.FAILED, detail = problemOf(dirty))
        if (dirty.out.isNotBlank()) return MergeOutcome(Status.MAIN_DIRTY)
        val merged = runner.run(dir, listOf("merge", "--no-ff", "-m", message, "refs/heads/$compare"))
        if (merged.ok) {
            val sha = runner.run(dir, listOf("rev-parse", "HEAD")).out.trim()
            followMerge(runner, dir, compare, sha)
            return MergeOutcome(Status.MERGED, sha = sha)
        }
        val conflicted = runner.run(dir, listOf("rev-parse", "-q", "--verify", "MERGE_HEAD")).ok
        runner.run(dir, listOf("merge", "--abort"))
        return if (conflicted) MergeOutcome(Status.CONFLICTS)
        else MergeOutcome(Status.FAILED, detail = problemOf(merged))
    }

    private fun mergeWithoutCheckout(
        runner: WorktreeMerge.Runner,
        dir: File,
        base: String,
        compare: String,
        message: String,
    ): MergeOutcome {
        val before = runner.run(dir, listOf("rev-parse", "refs/heads/$base")).out.trim()
        val tree = runner.run(dir, listOf("merge-tree", "--write-tree", "refs/heads/$base", "refs/heads/$compare"))
        if (!tree.ok) return MergeOutcome(Status.FAILED, detail = problemOf(tree))
        val treeId = tree.out.lineSequence().firstOrNull()?.trim().orEmpty()
        val commit = runner.run(
            dir,
            listOf("commit-tree", treeId, "-p", before, "-p", "refs/heads/$compare", "-m", message),
        )
        if (!commit.ok) return MergeOutcome(Status.FAILED, detail = problemOf(commit))
        val sha = commit.out.trim()
        val moved = runner.run(dir, listOf("update-ref", "-m", message, "refs/heads/$base", sha, before))
        if (!moved.ok) return MergeOutcome(Status.FAILED, detail = problemOf(moved))
        return MergeOutcome(Status.MERGED, sha = sha)
    }

    /**
     * After a merge the compare branch moves to the merge commit, which already holds it. Without this the branch is one
     * commit behind the base, so the next pull request for it asks for an update that has nothing in it (2026-12-19, owner).
     * A folder that has the branch open moves there, and only when that folder is clean. Best effort: the merge has happened,
     * so a branch that cannot move is left where it is.
     */
    private fun followMerge(runner: WorktreeMerge.Runner, dir: File, compare: String, sha: String) {
        if (sha.isEmpty()) return
        val holder = checkedOut(runner, dir)[compare]
        if (holder != null) {
            val dirty = runner.run(holder, listOf("status", "--porcelain"))
            if (dirty.ok && dirty.out.isBlank()) runner.run(holder, listOf("merge", "--ff-only", sha))
        } else {
            val before = runner.run(dir, listOf("rev-parse", "refs/heads/$compare")).out.trim()
            runner.run(dir, listOf("update-ref", "-m", "merged", "refs/heads/$compare", sha, before))
        }
    }

    /**
     * Git (2.38 or later; the bundled one is newer) merges in memory: exit 0 is clean, exit 1 names the conflicting files
     * after the tree id, one per line, up to the first blank line. Any other exit is a problem, with git's words.
     */
    private fun mergeability(runner: WorktreeMerge.Runner, dir: File, baseRef: String, compareRef: String): Check {
        val r = runner.run(dir, listOf("merge-tree", "--write-tree", "--name-only", baseRef, compareRef))
        return when (r.code) {
            0 -> Check(Mergeable.CLEAN, emptyList(), "")
            1 -> Check(Mergeable.CONFLICTS, r.out.lineSequence().drop(1).takeWhile { it.isNotBlank() }.toList(), "")
            else -> Check(Mergeable.UNKNOWN, emptyList(), problemOf(r))
        }
    }

    private fun commitsOf(runner: WorktreeMerge.Runner, dir: File, range: List<String>): Result<List<Commit>> {
        val r = runner.run(dir, listOf("log", "--format=%H%x1f%s%x1f%an%x1f%ct") + range)
        if (!r.ok) return Result.failure(IllegalStateException(problemOf(r)))
        return Result.success(
            r.out.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
                val p = line.split('\u001f')
                if (p.size < 4) null else Commit(p[0], p[1], p[2], p[3].toLongOrNull() ?: 0L)
            }.toList(),
        )
    }

    private fun filesOf(runner: WorktreeMerge.Runner, dir: File, range: List<String>): Result<List<FileChange>> {
        val r = runner.run(dir, listOf("diff", "--numstat", "--no-renames") + range)
        if (!r.ok) return Result.failure(IllegalStateException(problemOf(r)))
        return Result.success(
            r.out.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
                val p = line.split('\t', limit = 3)
                if (p.size < 3) null else FileChange(p[2], p[0].toIntOrNull() ?: 0, p[1].toIntOrNull() ?: 0)
            }.toList(),
        )
    }

    /** git's own words for a failed call: its error text, else its output, else the exit code. */
    private fun problemOf(r: WorktreeMerge.Run): String =
        r.err.ifBlank { r.out }.trim().ifEmpty { "git exit ${r.code}" }.take(MAX_PROBLEM)

    private const val MAX_PROBLEM = 240
    private const val MAX_DIFF = 200_000
}
