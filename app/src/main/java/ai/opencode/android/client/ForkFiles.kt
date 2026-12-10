package ai.opencode.android.client

import java.io.File

/**
 * 2026-12-11, fork option 2 (owner: "start with option 2 if you're sure it doesn't damage plain restore").
 *
 * "Fork before prompt P":
 *  1. find the files as they were before P: the snapshot the server saved when P's first reply began;
 *  2. create a new project folder next to the original, named "<original>-fork" (a numbered name if that is taken);
 *  3. write those files into it, reading the server's snapshot store with the device's git;
 *  4. fork the chat before P (the server's fork: chat only), then move the fork into the new folder.
 *
 * The original folder and the server's revert state are never touched: no revert or un-revert is called. If the snapshot
 * is missing, nothing is made. If a step fails before the move, the new folder is removed and no fork is kept. If only the
 * move fails, the fork stays in the original folder and the caller says so (owner's approved rule).
 *
 * Known gap: the fork is in a new project, so undoing inside the fork reads snapshots the new project does not have, and
 * fails with the server's error. The notice says undo is not available there yet.
 */
interface ForkFilesServer {
    fun forkSession(sessionID: String, beforeMessageID: String): String
    fun moveSession(sessionID: String, directory: String)
    fun deleteSession(sessionID: String)

    /** The folder the server has the session in (its `directory`). */
    fun directoryOf(sessionID: String): String
}

/** Folders and snapshot reads for a fork. */
interface ForkFolders {
    /** Makes a new empty project folder called [name] (numbered if taken). Returns its path. */
    fun make(name: String): String

    /** Removes a folder [make] made, when the fork does not stay. Only folders directly in the project root may be removed. */
    fun drop(path: String)

    /** The snapshot repository that holds [tree], or null. */
    fun findSnapshot(tree: String): File?

    /** Writes the files of [tree] from [gitDir] into [into]. Throws on failure. */
    fun extract(gitDir: File, tree: String, into: File)

    /** How many files [tree] holds (symbolic links count as files). */
    fun treeFileCount(gitDir: File, tree: String): Int

    /** How many files [folder] holds now, not counting its top-level `.git`. */
    fun folderFileCount(folder: File): Int
}

/** What the fork flow ended with. */
sealed interface ForkFilesOutcome {
    /** The fork is in its own project folder and has the files as they were before the prompt ([files] of them). */
    data class Moved(val childID: String, val folder: String, val files: Int) : ForkFilesOutcome

    /** The fork exists but could not be moved. It stays in the original folder, so its files are the current ones. */
    data class KeptInOriginal(val childID: String, val reason: String) : ForkFilesOutcome

    /** Nothing was kept. [step] names the step that failed. */
    data class Failed(val step: String, val message: String) : ForkFilesOutcome
}

class ForkFilesFlow(
    private val server: ForkFilesServer,
    private val folders: ForkFolders,
) {
    fun forkBefore(
        sessionID: String,
        turns: List<OpenCodeApi.TurnSnapshot>,
        messageID: String,
        folderName: String,
    ): ForkFilesOutcome {
        val tree = stateBefore(turns, messageID)
            ?: return ForkFilesOutcome.Failed("snapshot", "this prompt has no saved file snapshot")
        var step = "snapshot store"
        var folder: String? = null
        var files = 0
        try {
            val gitDir = folders.findSnapshot(tree)
                ?: throw IllegalStateException("the snapshot is not in this project's store")
            step = "folder"
            folder = folders.make(folderName)
            step = "files"
            folders.extract(gitDir, tree, File(folder))
            step = "files"
            val expected = folders.treeFileCount(gitDir, tree)
            val written = folders.folderFileCount(File(folder))
            if (written != expected) throw IllegalStateException("wrote $written of $expected files")
            files = written
        } catch (t: Throwable) {
            folder?.let { runCatching { folders.drop(it) } }
            return ForkFilesOutcome.Failed(step, t.message ?: t.javaClass.simpleName)
        }
        val target = folder!!
        val child: String
        try {
            step = "fork"
            child = server.forkSession(sessionID, messageID)
        } catch (t: Throwable) {
            runCatching { folders.drop(target) }
            return ForkFilesOutcome.Failed(step, t.message ?: t.javaClass.simpleName)
        }
        try {
            server.moveSession(child, target)
            // The move is not trusted until the server itself names the new folder for the fork.
            val now = server.directoryOf(child)
            if (!sameFolder(now, target)) throw IllegalStateException("the server still has the fork in $now")
        } catch (t: Throwable) {
            runCatching { folders.drop(target) }
            return ForkFilesOutcome.KeptInOriginal(child, t.message ?: t.javaClass.simpleName)
        }
        return ForkFilesOutcome.Moved(child, target, files)
    }

    companion object {
        private fun sameFolder(a: String, b: String): Boolean =
            runCatching { File(a).canonicalPath == File(b).canonicalPath }.getOrDefault(a == b)

        /**
         * The snapshot of the files before [messageID]: the snapshot the server saved when the EARLIEST reply to it began.
         * [turns] are newest first (as the server lists them). Null when the prompt is not there or that reply has no
         * snapshot.
         */
        fun stateBefore(turns: List<OpenCodeApi.TurnSnapshot>, messageID: String): String? {
            val boundary = turns.indexOfFirst { it.id == messageID }
            if (boundary <= 0) return null
            // Newer items sit before the prompt in this list; the one nearest the prompt is the earliest reply.
            for (i in boundary - 1 downTo 0) {
                val t = turns[i]
                if (t.isUser) continue
                return t.snapshotStart.takeIf { it.isNotBlank() }
            }
            return null
        }
    }
}

/** Failure text for the screen. The full error goes to the runtime log. */
object ForkFailureText {
    fun notice(step: String): String {
        val why = when (step) {
            "snapshot" -> "this prompt has no saved file snapshot"
            "snapshot store" -> "its files are not in the project's snapshot store"
            "folder" -> "its new project folder could not be made"
            "files" -> "its files could not be written in full"
            "fork" -> "the chat could not be forked"
            else -> "the fork could not be made"
        }
        return "Fork not made: $why. No fork was kept, and the original chat's files were not changed."
    }
}
