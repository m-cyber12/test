package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git

/**
 * 2026-12-13 (owner: "A, and old projects that don't have a commit yet"): a git worktree starts from a commit, and a
 * repository made by `git init` has none. These helpers look at that, and make the first commit when it is missing.
 */
object ProjectGit {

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
                .setMessage("Initial commit (OpenCode)")
                .setAuthor("OpenCode", "opencode@localhost")
                .setCommitter("OpenCode", "opencode@localhost")
                .setSign(false)
                .call()
            true
        }
    }
}
