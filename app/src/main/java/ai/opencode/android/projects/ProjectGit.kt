package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git

/**
 * 2026-12-13 (owner: "A, and old projects that don't have a commit yet"): a git worktree starts from a commit, and a
 * repository made by `git init` has none. These helpers look at that, and make the first commit when it is missing.
 */
object ProjectGit {

    /**
     * True when [dir] is a repository with at least one commit. A folder that is not a repository counts as having one,
     * so the server reports its own error instead of this guessing.
     */
    fun hasCommits(dir: File): Boolean = runCatching {
        Git.open(dir).use { git -> git.repository.resolve("HEAD") != null }
    }.getOrDefault(true)

    /**
     * Makes an empty first commit when [dir] is a repository with no commit and no `origin` remote. A GitHub checkout
     * has a remote, and its branch comes from the remote instead (GitSync), so it is left alone. No file is added, so
     * the owner's files stay untracked exactly as they were. Returns true only when a commit was made.
     */
    fun ensureInitialCommit(dir: File): Boolean = runCatching {
        Git.open(dir).use { git ->
            val repo = git.repository
            if (repo.resolve("HEAD") != null) return@use false
            if (repo.config.getString("remote", "origin", "url") != null) return@use false
            git.commit()
                .setAllowEmpty(true)
                .setMessage("Initial commit (OpenCode)")
                .setAuthor("OpenCode", "opencode@localhost")
                .setCommitter("OpenCode", "opencode@localhost")
                .setSign(false)
                .call()
            true
        }
    }.getOrDefault(false)
}
