package ai.opencode.android.client

import java.io.File

/**
 * Desktop parity, REV-01: writes the accepted hunks of one project file. Approved 2026-12-03 as a direct write with a
 * conflict check and a backup before each write (this is an exception to the app's "server owns writes" rule, which
 * the owner approved for this feature only).
 *
 * Safety, in order:
 *  1. the path must resolve inside the project root (no `..`, no absolute path, no symlink out);
 *  2. the text is computed by [HunkApply] first; any conflict stops here with nothing written;
 *  3. the original is copied to [backupDir] and the copy is verified before the file is touched;
 *  4. the new text goes to a temporary file that is renamed over the target; a failed rename removes the temporary
 *     file and leaves the target as it was.
 * [restore] puts a backup back. Backups are kept outside the project so they never show up in Git.
 */
object HunkWriter {

    sealed class Outcome {
        /** Written. [backup] is the copy of the previous text, or null when the file was newly created. */
        data class Written(val backup: File?) : Outcome()
        data class Refused(val reason: String) : Outcome()
        data class Conflict(val hunk: Int, val reason: String) : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    private const val TMP_SUFFIX = ".arena-hunk-tmp"

    fun applyAccepted(
        projectRoot: File,
        relativePath: String,
        patch: String,
        accepted: Set<Int>,
        backupDir: File,
    ): Outcome {
        if (accepted.isEmpty()) return Outcome.Refused("no hunk is accepted")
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
        val computed = when (val r = HunkApply.apply(original, HunkReview.parse(patch), accepted)) {
            is HunkApply.Result.Conflict -> return Outcome.Conflict(r.hunk, r.reason)
            is HunkApply.Result.Applied -> r.content
        }
        if (computed == original && existed) return Outcome.Refused("the accepted hunks change nothing")

        var backup: File? = null
        if (existed) {
            backup = runCatching { backupOf(target, relativePath, original, backupDir) }.getOrNull()
                ?: return Outcome.Failed("the backup could not be made; nothing was written")
        }
        return try {
            writeAtomically(target, computed)
            Outcome.Written(backup)
        } catch (e: Exception) {
            Outcome.Failed("the write failed: ${e.javaClass.simpleName}")
        }
    }

    /** Puts [backup] back over the file at [relativePath]. Used for undo. */
    fun restore(projectRoot: File, relativePath: String, backup: File): Outcome {
        val target = resolveInside(projectRoot, relativePath)
            ?: return Outcome.Refused("the path is outside the project")
        if (!backup.isFile) return Outcome.Refused("the backup is missing")
        return try {
            writeAtomically(target, backup.readText(Charsets.UTF_8))
            Outcome.Written(null)
        } catch (e: Exception) {
            Outcome.Failed("the restore failed: ${e.javaClass.simpleName}")
        }
    }

    /** The target if it lies inside [projectRoot] after resolving symlinks, else null. */
    internal fun resolveInside(projectRoot: File, relativePath: String): File? {
        if (relativePath.isBlank() || relativePath.startsWith("/") || relativePath.contains("..")) return null
        val root = projectRoot.canonicalFile
        val target = File(root, relativePath).canonicalFile
        val prefix = root.path + File.separator
        return if (target.path.startsWith(prefix)) target else null
    }

    private fun backupOf(target: File, relativePath: String, text: String, backupDir: File): File {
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
