package ai.opencode.android.client

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 2026-12-09 (fork files), rewritten 2026-12-10 (owner: a fork is a new project; its files come from the snapshot at the
 * prompt). "Fork before prompt P" in these steps:
 *
 *  1. stage a revert on the original at P: the server puts the original's files back to before P, from its snapshots;
 *  2. create a new project folder next to the original, named "<original>-fork" (a numbered name if that is taken);
 *  3. copy the working files of the original into it. They are the files from step 1, not the files as they are now;
 *  4. make the new folder's first commit, so the server can name it as a project;
 *  5. back to latest on the original, fork the original before P, and move the fork into the new folder.
 *
 * A failure before the move leaves nothing behind: the new folder is removed and the original is put back to latest. If
 * only the move fails, the fork stays in the original folder and the caller says so.
 */
interface ForkFilesServer {
    fun stageRevert(sessionID: String, messageID: String)
    fun unstageRevert(sessionID: String)

    /** Makes a new, empty project folder called [name] (a numbered name if it is taken). Returns its path. */
    fun makeFolder(name: String): String

    /** Removes a folder that [makeFolder] made for this fork. */
    fun dropFolder(path: String)

    /** Commits the folder's files as they are now, so the server can name the project. */
    fun commitFirst(dir: File)

    fun forkSession(sessionID: String, beforeMessageID: String): String
    fun deleteSession(sessionID: String)
    fun moveSession(sessionID: String, directory: String)
}

/** What the fork flow ended with. */
sealed interface ForkFilesOutcome {
    /** The fork is in its own project folder and has the files as they were before the prompt. */
    data class Moved(val childID: String, val folder: String) : ForkFilesOutcome

    /** The fork exists but could not be moved. It stays in the original folder, so its files are not rolled back. */
    data class KeptInOriginal(val childID: String, val reason: String) : ForkFilesOutcome

    /**
     * Nothing was left behind. [step] names the step that failed. [originalStaged] is true only when the original's staged
     * revert could not be cleared, so its files may still be the earlier ones.
     */
    data class Failed(val step: String, val message: String, val originalStaged: Boolean) : ForkFilesOutcome
}

class ForkFilesFlow(
    private val server: ForkFilesServer,
    private val copyFiles: (File, File) -> Unit = WorkingFiles::mirror,
) {
    fun forkBefore(sessionID: String, projectDir: File, messageID: String, folderName: String): ForkFilesOutcome {
        var step = "revert"
        var staged = false
        var folder: String? = null
        var child: String? = null
        try {
            server.stageRevert(sessionID, messageID)
            staged = true
            step = "folder"
            val made = server.makeFolder(folderName)
            require(made.isNotBlank()) { "the server gave no folder" }
            folder = made
            step = "copy"
            copyFiles(projectDir, File(made))
            step = "first commit"
            server.commitFirst(File(made))
            step = "back to latest"
            server.unstageRevert(sessionID)
            staged = false
            step = "fork"
            child = server.forkSession(sessionID, messageID)
        } catch (t: Throwable) {
            return rollback(step, t, sessionID, staged, folder, child)
        }
        val target = checkNotNull(folder)
        val id = checkNotNull(child)
        try {
            server.moveSession(id, target)
        } catch (t: Throwable) {
            // The new folder is not used once the fork stays where it is, so it goes.
            runCatching { server.dropFolder(target) }
            return ForkFilesOutcome.KeptInOriginal(id, t.message ?: t.javaClass.simpleName)
        }
        return ForkFilesOutcome.Moved(id, target)
    }

    private fun rollback(
        step: String,
        t: Throwable,
        sessionID: String,
        staged: Boolean,
        folder: String?,
        child: String?,
    ): ForkFilesOutcome.Failed {
        var originalStaged = staged
        if (staged) runCatching { server.unstageRevert(sessionID) }.onSuccess { originalStaged = false }
        child?.let { runCatching { server.deleteSession(it) } }
        folder?.let { runCatching { server.dropFolder(it) } }
        return ForkFilesOutcome.Failed(step, t.message ?: t.javaClass.simpleName, originalStaged)
    }
}

/**
 * The short reason a fork was not made, for the screen. The full error is logged by the caller, not shown: it is long and
 * only useful to someone auditing the backend.
 */
object ForkFailureText {
    fun notice(step: String, detail: String, originalStaged: Boolean): String {
        val why = when (step) {
            "folder" -> "its new project folder could not be made"
            "copy" -> "its files could not be copied"
            "first commit" -> "git could not make its first commit"
            "back to latest" -> "the chat's files could not be put back to latest"
            "fork" -> "the chat could not be forked"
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

/** Server calls of [ForkFilesServer] over the app's API and the device's folders and git. */
class OpenCodeForkServer(
    private val api: OpenCodeApi,
    private val makeProjectFolder: (String) -> String = { error("the project store is not connected") },
    private val removeProjectFolder: (String) -> Unit = { error("the project store is not connected") },
    private val firstCommit: (File) -> Unit = { error("the device git is not connected") },
) : ForkFilesServer {
    override fun stageRevert(sessionID: String, messageID: String) {
        api.revert(sessionID, messageID)
    }

    override fun unstageRevert(sessionID: String) {
        api.unrevert(sessionID)
    }

    override fun makeFolder(name: String): String = makeProjectFolder(name)

    override fun dropFolder(path: String) {
        removeProjectFolder(path)
    }

    override fun commitFirst(dir: File) {
        firstCommit(dir)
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

/** Copies a project's working files into a new folder. */
object WorkingFiles {
    /**
     * Makes [to] hold the working files of [from]: every regular file and folder, except `.git` and symbolic links. Files in
     * [to] that [from] does not have are removed, so the copy matches the folder it copies. Symbolic links in [to] are
     * never followed or changed.
     */
    fun mirror(from: File, to: File) {
        val source = from.canonicalFile
        val target = to.canonicalFile
        require(target != source && !target.path.startsWith(source.path + File.separator)) {
            "the copy is inside the project folder"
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
