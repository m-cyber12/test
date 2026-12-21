package ai.opencode.android.projects

import java.io.File

/**
 * The start points of the New worktree section (2026-12-19, owner). Each one is a row of "Existing Branches": the main
 * checkout, which is master, and each worktree folder. A worktree is created detached (`git worktree add --detach`), so
 * its own commits are the walk from its HEAD back to master. A source reads nothing from another source, and it is
 * numbered as its own project: its first commit of its own is Prompt 1.
 *
 * Only prompt commits are offered. The app's own commits are left out: its merges (the Update branch and the merged
 * pull request) and its auto-save made before any prompt, which is named [AutoCommit.FALLBACK_NAME].
 */
object WorktreeSources {
    /** The id of the main checkout's source. Stable, whatever branch the checkout is on. */
    const val MAIN_ID = "main"

    /** How far back one source is read. Prompt numbers count within this window. */
    const val READ_LIMIT = 500

    /** How many commits a source offers in its menu, newest first. */
    const val SHOW_LIMIT = 20

    private const val SEP = '\u001f'
    private const val FORMAT = "--format=%H%x1f%P%x1f%s"

    /**
     * The sources, in menu order: the main checkout first, then each worktree folder that is not the main checkout.
     * A checkout whose main branch cannot be found offers its own HEAD under its branch name. A folder whose HEAD cannot be read is left out.
     */
    fun build(runner: WorktreeMerge.Runner, mainDir: File, worktrees: List<File>): List<ProjectGit.Source> {
        val out = ArrayList<ProjectGit.Source>()
        // The main checkout's own branch (2026-12-21: a project whose main is not master showed no commits).
        val main = PullGit.mainBranch(runner, mainDir)
        val hasMain = PullGit.hasBranch(runner, mainDir, main)
        if (hasMain) {
            out += ProjectGit.Source(
                id = MAIN_ID,
                label = main,
                ref = main,
                commits = commitsOf(runner, mainDir, head = "refs/heads/$main", exclude = null),
            )
        } else {
            val head = headOf(runner, mainDir) ?: return out
            val name = runner.run(mainDir, listOf("symbolic-ref", "--short", "-q", "HEAD")).out.trim().ifEmpty { "HEAD" }
            out += ProjectGit.Source(
                id = MAIN_ID,
                label = name,
                ref = head,
                commits = commitsOf(runner, mainDir, head = head, exclude = null),
            )
        }
        val mainCanon = mainDir.canonicalPath
        for (dir in worktrees) {
            if (runCatching { dir.canonicalPath }.getOrNull() == mainCanon) continue
            val head = headOf(runner, dir) ?: continue
            out += ProjectGit.Source(
                id = dir.canonicalPath,
                label = dir.name,
                ref = head,
                commits = commitsOf(runner, dir, head = "HEAD", exclude = if (hasMain) "refs/heads/$main" else null),
            )
        }
        return out
    }

    /** The commit a folder's HEAD points at, or null when it cannot be read. */
    private fun headOf(runner: WorktreeMerge.Runner, dir: File): String? {
        val r = runner.run(dir, listOf("rev-parse", "--verify", "-q", "HEAD"))
        return if (r.ok) r.out.trim().takeIf { it.isNotEmpty() } else null
    }

    /**
     * The prompt commits of one source, newest first, numbered, and at most [SHOW_LIMIT]. When a source has no prompt of
     * its own (a branch cut from master with nothing made since), its head is offered alone, if that head is a prompt.
     */
    private fun commitsOf(runner: WorktreeMerge.Runner, dir: File, head: String, exclude: String?): List<ProjectGit.Commit> {
        val args = mutableListOf("log", "-n", READ_LIMIT.toString(), FORMAT, head)
        if (exclude != null) {
            args += "--not"
            args += exclude
        }
        val log = runner.run(dir, args)
        if (!log.ok) return emptyList()
        val own = parse(log.out)
        if (own.isNotEmpty()) return numberPrompts(own).take(SHOW_LIMIT)
        // Nothing of its own: the head alone, and it is not a prompt of this source, so it takes no number. It is offered even
        // when it is an app commit (2026-12-20, owner: the menu was empty); the menu shows only its id, never its subject.
        return parse(runner.run(dir, listOf("log", "-n", "1", FORMAT, head)).out, every = true).take(1)
    }

    /**
     * One `git log` line per commit: id, parents, subject. Only prompt commits are kept: the initial commit, the app's
     * merges (more than one parent), and the app's auto-save named [AutoCommit.FALLBACK_NAME] are left out.
     */
    internal fun parse(text: String, every: Boolean = false): List<ProjectGit.Commit> {
        val out = ArrayList<ProjectGit.Commit>()
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split(SEP, limit = 3)
            if (parts.size < 3) continue
            val subject = parts[2]
            val parents = parts[1].split(' ').filter { it.isNotEmpty() }
            // [every] keeps the commits the prompt list leaves out: the one commit a source always offers as Latest.
            if (!every && (subject == ProjectGit.INITIAL_MESSAGE || subject == AutoCommit.FALLBACK_NAME || parents.size > 1)) continue
            out += ProjectGit.Commit(id = parts[0], subject = subject)
        }
        return out
    }

    /** The "Prompt N" number of each commit, counted from the oldest. [newestFirst] is the list as git shows it. */
    fun numberPrompts(newestFirst: List<ProjectGit.Commit>): List<ProjectGit.Commit> {
        val total = newestFirst.size
        return newestFirst.mapIndexed { i, c -> c.copy(prompt = total - i) }
    }
}
