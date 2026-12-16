package ai.opencode.android.projects

import org.eclipse.jgit.api.Git
import java.io.File

/**
 * Owner, 2026-12-16 (option 1): after every prompt the last turn's changes are saved as a LOCAL commit on the checked-out
 * branch. The engine's snapshot cannot do this on its own: it lives in the app's data folder and never writes to the
 * project's `.git`. This never pushes, never creates a branch, and does nothing when there is no `.git` folder.
 * New files larger than [MAX_NEW_FILE_BYTES] are left out, so a stray build folder cannot become a commit.
 */
object AutoCommit {

    const val MESSAGE = "Save changes from the last prompt (OpenCode)"
    const val MAX_NEW_FILE_BYTES = 2L * 1024 * 1024

    /** Success is true when a commit was made, false when there was nothing to save. */
    fun commitPending(dir: File?): Result<Boolean> = runCatching {
        if (dir == null || !File(dir, ".git").isDirectory) return@runCatching false
        Git.open(dir).use { git ->
            val status = git.status().call()
            if (status.isClean) return@use false
            status.untracked
                .filter { File(dir, it).length() <= MAX_NEW_FILE_BYTES }
                .forEach { git.add().addFilepattern(it).call() }
            git.add().setUpdate(true).addFilepattern(".").call()
            val staged = git.status().call()
            if (staged.added.isEmpty() && staged.changed.isEmpty() && staged.removed.isEmpty()) return@use false
            git.commit().setMessage(MESSAGE).call()
            true
        }
    }
}
