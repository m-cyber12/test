package ai.opencode.android.projects

import ai.opencode.android.github.GitSync
import java.io.File
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.ResetCommand

/**
 * Owner, 2026-12-17 (option 3): the one-time move of a local project's own branch (`opencode/<project>`, made before
 * option A) into master. The main checkout's pending work is saved first, then its branch is merged into master and the
 * checkout ends on master. Nothing is pushed. A dirty tree, a GitHub origin, or a conflict leaves the repository as it was.
 *
 * Not offered for linked worktrees: JGit 6.10 cannot read or write a linked worktree's commits (it has no commondir
 * support), so a worktree's work cannot be merged from here yet.
 */
object ProjectMerge {

    const val MAIN = "master"

    enum class Status { MERGED, UP_TO_DATE, DIRTY, CONFLICT, NO_MASTER, GITHUB, FAILED }

    data class Outcome(val status: Status, val detail: String = "")

    fun intoMaster(main: File, name: String): Outcome = try {
        Git.open(main).use { git -> mergeWith(git, main, name) }
    } catch (t: Throwable) {
        Outcome(Status.FAILED, t.message ?: t.javaClass.simpleName)
    }

    private fun mergeWith(git: Git, main: File, name: String): Outcome {
        val repo = git.repository
        if (GitSync.hasOrigin(main)) return Outcome(Status.GITHUB)
        if (repo.resolve("refs/heads/$MAIN") == null) return Outcome(Status.NO_MASTER)
        // Save what is pending first; unsaved work would otherwise be left out of the merge.
        AutoCommit.commitPending(main, "Changes").onFailure {
            return Outcome(Status.FAILED, "save: ${it.message ?: it.javaClass.simpleName}")
        }
        if (!git.status().call().isClean) return Outcome(Status.DIRTY)
        val source = repo.resolve("HEAD") ?: return Outcome(Status.FAILED, "the checkout has no commit")
        if (repo.branch != MAIN) git.checkout().setName(MAIN).call()
        if (!git.status().call().isClean) return Outcome(Status.DIRTY)
        val result = git.merge().include(source).setMessage("Merge $name into master").call()
        return when (result.mergeStatus) {
            MergeResult.MergeStatus.ALREADY_UP_TO_DATE -> Outcome(Status.UP_TO_DATE)
            MergeResult.MergeStatus.FAST_FORWARD, MergeResult.MergeStatus.MERGED -> Outcome(Status.MERGED)
            else -> {
                undo(git, repo.directory)
                Outcome(Status.CONFLICT, result.mergeStatus.name)
            }
        }
    }

    /** Puts the checkout back to master's last commit and clears the merge state. Saved work is untouched. */
    private fun undo(git: Git, gitDir: File) {
        runCatching { git.reset().setMode(ResetCommand.ResetType.HARD).call() }
        File(gitDir, "MERGE_HEAD").delete()
        File(gitDir, "MERGE_MSG").delete()
    }
}
