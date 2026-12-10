package ai.opencode.android.client

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 2026-12-09 (fork files, plan option A, owner-approved). The steps of "fork before prompt P" that give the fork the files
 * as they were before P:
 *
 *  0. if the project has no commit yet (a worktree starts from HEAD), commit its files as they are now, with the app's
 *     identity if git has none. This is done before anything else, so the commit holds the user's current files;
 *  1. stage a revert on the original at P: the server puts the original's files back to before P;
 *  2. create a worktree of the project (from HEAD, in the app's worktree folder, made by the device git so git's own
 *     error is kept);
 *  3. copy the working files of the project folder into the worktree (they are the files from step 1);
 *  4. back to latest on the original: its files return to where they were;
 *  5. fork the original before P;
 *  6. move the fork into the worktree.
 *
 * A failure before step 6 puts the original back to latest and removes what was made. If only the move fails, the fork
 * stays in the original folder and the caller says so.
 */
interface ForkFilesServer {
    fun stageRevert(sessionID: String, messageID: String)
    fun unstageRevert(sessionID: String)
    fun createWorktree(projectID: String, projectDir: File): String
    fun removeWorktree(projectID: String, directory: String, projectDir: File)
    fun forkSession(sessionID: String, beforeMessageID: String): String
    fun deleteSession(sessionID: String)
    fun moveSession(sessionID: String, directory: String)

    /** Whether the project's git has a commit to start a worktree from. Default: yes (nothing to do). */
    fun hasCommit(projectDir: File): Boolean = true

    /** Commits the project's files as they are now, so a worktree can start from HEAD. Default: nothing. */
    fun makeFirstCommit(projectDir: File) {}
}

/** What the fork flow ended with. */
sealed interface ForkFilesOutcome {
    /** The fork is in its own worktree and has the files as they were before the prompt. */
    data class Moved(val childID: String, val worktree: String) : ForkFilesOutcome

    /** The fork exists but could not be moved. It stays in the original folder, so its files are not rolled back. */
    data class KeptInOriginal(val childID: String, val reason: String) : ForkFilesOutcome

    /**
     * No fork was kept. [step] names the step that failed. [originalStaged] is true only when the original's staged
     * revert could not be cleared, so its files may still be the earlier ones.
     */
    data class Failed(val step: String, val message: String, val originalStaged: Boolean) : ForkFilesOutcome
}

class ForkFilesFlow(
    private val server: ForkFilesServer,
    private val copyFiles: (File, File) -> Unit = WorkingFiles::mirror,
) {
    fun forkBefore(sessionID: String, projectID: String, projectDir: File, messageID: String): ForkFilesOutcome {
        var step = "first commit"
        var staged = false
        var worktree: String? = null
        var child: String? = null
        try {
            if (!server.hasCommit(projectDir)) server.makeFirstCommit(projectDir)
            step = "revert"
            server.stageRevert(sessionID, messageID)
            staged = true
            step = "worktree"
            val made = server.createWorktree(projectID, projectDir)
            require(made.isNotBlank()) { "the server gave no worktree folder" }
            worktree = made
            step = "copy"
            copyFiles(projectDir, File(made))
            step = "back to latest"
            server.unstageRevert(sessionID)
            staged = false
            step = "fork"
            child = server.forkSession(sessionID, messageID)
        } catch (t: Throwable) {
            return rollback(step, t, sessionID, projectID, projectDir, staged, worktree, child)
        }
        val wt = checkNotNull(worktree)
        val id = checkNotNull(child)
        try {
            server.moveSession(id, wt)
        } catch (t: Throwable) {
            // The worktree is not used once the fork stays where it is, so it goes.
            runCatching { server.removeWorktree(projectID, wt, projectDir) }
            return ForkFilesOutcome.KeptInOriginal(id, t.message ?: t.javaClass.simpleName)
        }
        return ForkFilesOutcome.Moved(id, wt)
    }

    private fun rollback(
        step: String,
        t: Throwable,
        sessionID: String,
        projectID: String,
        projectDir: File,
        staged: Boolean,
        worktree: String?,
        child: String?,
    ): ForkFilesOutcome.Failed {
        var originalStaged = staged
        if (staged) runCatching { server.unstageRevert(sessionID) }.onSuccess { originalStaged = false }
        child?.let { runCatching { server.deleteSession(it) } }
        worktree?.let { runCatching { server.removeWorktree(projectID, it, projectDir) } }
        return ForkFilesOutcome.Failed(step, t.message ?: t.javaClass.simpleName, originalStaged)
    }
}

/**
 * The short reason a fork was not made, for the screen. The full server error is logged by the caller, not shown: it is
 * long and only useful to someone auditing the backend.
 */
object ForkFailureText {
    fun notice(step: String, detail: String, originalStaged: Boolean): String {
        val why = when {
            detail.contains("invalid reference: HEAD") -> "this project has no commit yet, and a fork needs one"
            step == "first commit" -> "the project could not get its first commit"
            step == "worktree" -> "its worktree could not be made"
            step == "copy" -> "its files could not be copied"
            step == "back to latest" -> "the chat's files could not be put back to latest"
            step == "fork" -> "the chat could not be forked"
            else -> "the files could not be set to this prompt"
        }
        val tail = if (originalStaged) {
            "The chat's files may still be the earlier ones; use back to latest."
        } else {
            "No fork was kept."
        }
        return "Fork not made: $why. $tail"
    }
}

/** Server calls of [ForkFilesServer] over the app's API. */
class OpenCodeForkServer(
    private val api: OpenCodeApi,
    private val commitCheck: (File) -> Boolean = { true },
    private val commitMaker: (File) -> Unit = {},
    private val worktreeAdd: (File, String) -> String = { _, _ -> error("the device git is not connected") },
    private val worktreeRemove: (File, String) -> Unit = { _, _ -> error("the device git is not connected") },
) : ForkFilesServer {
    override fun hasCommit(projectDir: File): Boolean = commitCheck(projectDir)

    override fun makeFirstCommit(projectDir: File) = commitMaker(projectDir)

    override fun stageRevert(sessionID: String, messageID: String) {
        api.revert(sessionID, messageID)
    }

    override fun unstageRevert(sessionID: String) {
        api.unrevert(sessionID)
    }

    override fun createWorktree(projectID: String, projectDir: File): String = worktreeAdd(projectDir, projectID)

    override fun removeWorktree(projectID: String, directory: String, projectDir: File) {
        worktreeRemove(projectDir, directory)
    }

    override fun forkSession(sessionID: String, beforeMessageID: String): String =
        api.forkSession(sessionID, beforeMessageID).id

    override fun deleteSession(sessionID: String) {
        api.deleteSession(sessionID)
    }

    override fun moveSession(sessionID: String, directory: String) {
        api.moveSession(sessionID, directory)
    }
}

/** Copies a project's working files into a worktree. */
object WorkingFiles {
    /**
     * Makes [to] hold the working files of [from]: every regular file and folder, except `.git` and symbolic links. Files in
     * [to] that [from] does not have are removed, so the worktree matches the folder it copies. Symbolic links in [to] are
     * never followed or changed.
     */
    fun mirror(from: File, to: File) {
        val source = from.canonicalFile
        val target = to.canonicalFile
        require(target != source && !target.path.startsWith(source.path + File.separator)) {
            "the worktree is inside the project folder"
        }
        copyTree(source, target)
        pruneTree(source, target)
    }

    private fun isLink(f: File): Boolean = Files.isSymbolicLink(f.toPath())

    private fun copyTree(src: File, dst: File) {
        if (isLink(dst)) return
        if (dst.exists() && dst.isDirectory != src.isDirectory) dst.deleteRecursively()
        if (src.isDirectory) {
            if (!dst.isDirectory) dst.mkdirs()
            for (f in src.listFiles().orEmpty()) {
                if (f.name == ".git" || isLink(f)) continue
                copyTree(f, File(dst, f.name))
            }
        } else {
            Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun pruneTree(src: File, dst: File) {
        for (t in dst.listFiles().orEmpty()) {
            if (t.name == ".git" || isLink(t)) continue
            val s = File(src, t.name)
            if (!s.exists() || isLink(s)) {
                t.deleteRecursively()
                continue
            }
            if (t.isDirectory && s.isDirectory) pruneTree(s, t)
        }
    }
}
