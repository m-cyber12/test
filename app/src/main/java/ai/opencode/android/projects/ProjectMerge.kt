package ai.opencode.android.projects

import ai.opencode.android.github.GitSync
import java.io.File
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.ObjectId

/**
 * Owner, 2026-12-17 (option 3): merging into master, for a LOCAL project (no GitHub origin). Nothing is pushed.
 *  - From the main checkout (no [worktree]): the checkout's own branch, the project branch of a project made before
 *    option A, is merged into master, and the checkout moves to master. That is the one-time move.
 *  - From a linked worktree: its work (saved first) is merged into master, in the main checkout.
 * Everything pending is saved first. The merge runs only on a clean main checkout. A conflict is undone, so the
 * repository is left as it was before the merge.
 */
object ProjectMerge {

    const val MAIN = "master"

    enum class Status { MERGED, UP_TO_DATE, DIRTY, CONFLICT, NO_MASTER, GITHUB, FAILED }

    data class Outcome(val status: Status, val detail: String = "")

    fun intoMaster(main: File, worktree: File?, name: String): Outcome = try {
        Git.open(main).use { git -> mergeWith(git, main, worktree, name) }
    } catch (t: Throwable) {
        Outcome(Status.FAILED, t.message ?: t.javaClass.simpleName)
    }

    private fun mergeWith(git: Git, main: File, worktree: File?, name: String): Outcome {
        val repo = git.repository
        if (GitSync.hasOrigin(main)) return Outcome(Status.GITHUB)
        if (repo.resolve("refs/heads/$MAIN") == null) return Outcome(Status.NO_MASTER)
        // Save what is pending on both sides first; unsaved work would otherwise be left out of the merge.
        worktree?.let { AutoCommit.commitPending(it, "Changes") }
        AutoCommit.commitPending(main, "Changes")
        if (!git.status().call().isClean) return Outcome(Status.DIRTY)
        val source: ObjectId = if (worktree == null) {
            repo.resolve("HEAD") ?: return Outcome(Status.FAILED, "the checkout has no commit")
        } else {
            Git.open(worktree).use { w -> w.repository.resolve("HEAD") }
                ?: return Outcome(Status.FAILED, "the worktree has no commit")
        }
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

    /** Puts the main checkout back to master's last commit and clears the merge state. The saved work is untouched. */
    private fun undo(git: Git, gitDir: File) {
        runCatching { git.reset().setMode(ResetCommand.ResetType.HARD).call() }
        File(gitDir, "MERGE_HEAD").delete()
        File(gitDir, "MERGE_MSG").delete()
    }
}
