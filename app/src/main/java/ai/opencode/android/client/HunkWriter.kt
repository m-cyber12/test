package ai.opencode.android.client

import java.io.File

/**
 * Desktop parity, REV-01: writes hunks of one project file. Approved 2026-12-03 as a direct write with a conflict
 * check and a backup before each write (an exception to the app's "server owns writes" rule, for this feature only).
 *
 * The agent has already edited the file when review starts, so the file on disk is the NEW state. Rejecting a hunk
 * therefore means reversing it: [revertRejected] reverses the agent's patch and applies only the rejected hunks to
 * the current text. [applyAccepted] is the forward direction, for a file still in its old state.
 *
 * Safety, in order:
 *  1. the path must resolve inside the project root (relative or absolute, symlinks resolved; no escape);
 *  2. the new text is computed by [HunkApply] first; any conflict stops here with nothing written;
 *  3. the original is copied to [backupDir] and the copy is verified before the file is touched;
 *  4. the new text goes to a temporary file that is renamed over the target; a failed rename removes the temporary
 *     file and leaves the target as it was.
 * [restore] puts a backup back, for undo. Backups live outside the project so they never show up in Git.
 */
object HunkWriter {

    sealed class Outcome {
        /**
         * Written. [backup] is the copy of the previous text, or null when the file was newly created. [text] is what
         * the file holds now, so an undo can check that nothing changed since.
         */
        data class Written(val backup: File?, val text: String = "") : Outcome()
        data class Refused(val reason: String) : Outcome()
        data class Conflict(val hunk: Int, val reason: String) : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    private const val TMP_SUFFIX = ".arena-hunk-tmp"

    /** Forward: applies the accepted hunks of [patch] to a file that is still in its old state. */
    fun applyAccepted(
        projectRoot: File,
        relativePath: String,
        patch: String,
        accepted: Set<Int>,
        backupDir: File,
    ): Outcome {
        if (accepted.isEmpty()) return Outcome.Refused("no hunk is accepted")
        return applyParsed(projectRoot, relativePath, HunkReview.parse(patch), accepted, backupDir)
    }

    /**
     * Reverse: undoes the [rejected] hunks of the agent's [patch] in the file as it is now. A file the agent created
     * cannot be reverted hunk by hunk, so it is refused rather than guessed at.
     */
    fun revertRejected(
        projectRoot: File,
        relativePath: String,
        patch: String,
        rejected: Set<Int>,
        backupDir: File,
    ): Outcome {
        if (rejected.isEmpty()) return Outcome.Refused("no hunk is rejected")
        if (relativePath.isBlank()) return Outcome.Refused("the file name for this change is not known")
        val parsed = HunkReview.parse(patch)
        if (parsed.header.any { it.startsWith("--- /dev/null") }) {
            return Outcome.Refused("a new file cannot be reverted hunk by hunk")
        }
        val target = resolveInside(projectRoot, relativePath)
            ?: return Outcome.Refused("the path is outside the project")
        if (!target.isFile) return Outcome.Refused("the file is no longer there")
        return applyParsed(projectRoot, relativePath, HunkReview.reverse(parsed), rejected, backupDir)
    }

    /**
     * Undo of a revert: puts [backup] back, but only if the file still holds [expectedCurrent] (the text the revert
     * wrote). If the user or the agent changed it since, nothing is written and the result is a conflict.
     */
    fun undo(projectRoot: File, relativePath: String, backup: File, expectedCurrent: String): Outcome {
        if (relativePath.isBlank()) return Outcome.Refused("the file name for this change is not known")
        val target = resolveInside(projectRoot, relativePath)
            ?: return Outcome.Refused("the path is outside the project")
        if (!target.isFile) return Outcome.Refused("the file is no longer there")
        if (!backup.isFile) return Outcome.Refused("the backup is missing")
        val current = runCatching { target.readText(Charsets.UTF_8) }.getOrElse {
            return Outcome.Failed("the file could not be read")
        }
        if (current != expectedCurrent) return Outcome.Conflict(-1, "the file changed after the revert")
        return try {
            val restored = backup.readText(Charsets.UTF_8)
            writeAtomically(target, restored)
            Outcome.Written(null, restored)
        } catch (e: Exception) {
            Outcome.Failed("the undo failed: ${e.javaClass.simpleName}")
        }
    }

    /** The target if it lies inside [projectRoot] after resolving symlinks, else null. */
    internal fun resolveInside(projectRoot: File, relativePath: String): File? {
        if (relativePath.isBlank()) return null
        val root = projectRoot.canonicalFile
        val candidate = if (File(relativePath).isAbsolute) File(relativePath) else File(root, relativePath)
        val target = candidate.canonicalFile
        val prefix = root.path + File.separator
        return if (target.path.startsWith(prefix)) target else null
    }

    private fun applyParsed(
        projectRoot: File,
        relativePath: String,
        file: HunkReview.FilePatch,
        accepted: Set<Int>,
        backupDir: File,
    ): Outcome {
        val target = resolveInside(projectRoot, relativePath)
            ?: return Outcome.Refused("the path is outside the project")
        if (target.exists() && !target.isFile) return Outcome.Refused("the path is not a file")
        val existed = target.isFile
        val original = if (existed) {
            runCatching { target.readText(Charsets.UTF_8) }.getOrElse {
                return Outcome.Failed("the file could not be read")
            }
        } else {
            ""
        }
        val computed = when (val r = HunkApply.apply(original, file, accepted)) {
            is HunkApply.Result.Conflict -> return Outcome.Conflict(r.hunk, r.reason)
            is HunkApply.Result.Applied -> r.content
        }
        if (computed == original && existed) return Outcome.Refused("the chosen hunks change nothing")

        var backup: File? = null
        if (existed) {
            backup = runCatching { backupOf(relativePath, original, backupDir) }.getOrNull()
                ?: return Outcome.Failed("the backup could not be made; nothing was written")
        }
        return try {
            writeAtomically(target, computed)
            Outcome.Written(backup, computed)
        } catch (e: Exception) {
            Outcome.Failed("the write failed: ${e.javaClass.simpleName}")
        }
    }

    private fun backupOf(relativePath: String, text: String, backupDir: File): File {
        backupDir.mkdirs()
        val safeName = relativePath.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val backup = File(backupDir, "${System.currentTimeMillis()}-$safeName.bak")
        backup.writeText(text, Charsets.UTF_8)
        if (backup.readText(Charsets.UTF_8) != text) {
            backup.delete()
            throw IllegalStateException("backup verification failed")
        }
        return backup
    }

    private fun writeAtomically(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + TMP_SUFFIX)
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IllegalStateException("rename failed")
        }
    }
}
