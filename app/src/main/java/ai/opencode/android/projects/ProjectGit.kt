package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.Repository

/**
 * 2026-12-13 (owner: "A, and old projects that don't have a commit yet"): a git worktree starts from a commit, and a
 * repository made by `git init` has none. These helpers look at that, and make the first commit when it is missing.
 */
object ProjectGit {

    /** The empty commit the app makes so a repository has a HEAD. It holds no files, so it is never offered as a start point. */
    const val INITIAL_MESSAGE = "Initial commit (OpenCode)"

    /** One commit a worktree can start from: its full id and its subject line. */
    data class Commit(val id: String, val subject: String)

    /** The local branches and the newest commits of a repository, for the worktree start list. */
    /** [commits] is the current branch; [commitsByBranch] lists each local branch, newest first. */
    data class Refs(
        val branches: List<String>,
        val commits: List<Commit>,
        val commitsByBranch: Map<String, List<Commit>> = emptyMap(),
    )

    /**
     * 2026-12-15 (owner: the app lists the branches and commits to start from): read with JGit, the same library as the
     * rest of this file. A repository with no commit has no commits to list.
     */
    fun refs(dir: File, maxCommits: Int = 20): Result<Refs> = runCatching {
        Git.open(dir).use { git ->
            val branches = git.branchList().call().map { Repository.shortenRefName(it.name) }
            Refs(
                branches = branches,
                commits = recentCommits(git, "HEAD", maxCommits),
                commitsByBranch = branches.associateWith { recentCommits(git, "refs/heads/$it", maxCommits) },
            )
        }
    }

    /** The newest [max] commits reachable from [rev]; none when [rev] does not resolve (no commit yet). */
    private fun recentCommits(git: Git, rev: String, max: Int): List<Commit> {
        val id = git.repository.resolve(rev) ?: return emptyList()
        return git.log().add(id).setMaxCount(max).call()
            .filterNot { it.shortMessage == INITIAL_MESSAGE }
            .map { Commit(it.name, it.shortMessage) }
    }

    /**
     * True when [dir] is a repository with at least one commit. A failure means the repository could not be read at
     * all; its message says why. Callers must show that, never assume a commit exists.
     */
    fun hasCommits(dir: File): Result<Boolean> = runCatching {
        Git.open(dir).use { git -> git.repository.resolve("HEAD") != null }
    }

    /**
     * Makes an empty first commit when [dir] is a repository with no commit and no `origin` remote. A GitHub checkout
     * has a remote, and its branch comes from the remote instead (GitSync), so it is left alone. No file is added, so
     * the owner's files stay untracked exactly as they were. Success is true only when a commit was made; a failure
     * carries the reason, such as a folder the storage would not let git write to.
     */
    fun ensureInitialCommit(dir: File): Result<Boolean> = runCatching {
        Git.open(dir).use { git ->
            val repo = git.repository
            if (repo.resolve("HEAD") != null) return@use false
            if (repo.config.getString("remote", "origin", "url") != null) return@use false
            git.commit()
                .setAllowEmpty(true)
                .setMessage(INITIAL_MESSAGE)
                .setAuthor("OpenCode", "opencode@localhost")
                .setCommitter("OpenCode", "opencode@localhost")
                .setSign(false)
                .call()
            true
        }
    }
}
