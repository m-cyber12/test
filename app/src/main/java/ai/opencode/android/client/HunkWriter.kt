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

    /**
     * 2026-12-07 (timeline restore, app side): sets a file to [restored] (null = remove it), but only if it still holds
     * [expected] (null = the file is absent). A backup of the current text is kept first. Nothing is written on a
     * mismatch, so a file the user or the agent changed since the plan is left as it is.
     */
    fun restoreText(
        projectRoot: File,
        relativePath: String,
        expected: String?,
        restored: String?,
        backupDir: File,
    ): Outcome {
        if (relativePath.isBlank()) return Outcome.Refused("the file name for this change is not known")
        val target = resolveInside(projectRoot, relativePath)
            ?: return Outcome.Refused("the path is outside the project")
        if (target.exists() && !target.isFile) return Outcome.Refused("the path is not a file")
        val current: String? = if (target.isFile) {
            runCatching { target.readText(Charsets.UTF_8) }.getOrElse {
                return Outcome.Failed("the file could not be read")
            }
        } else {
            null
        }
        if (current != expected) return Outcome.Conflict(-1, "the file changed after the edits")
        if (current == restored) return Outcome.Written(null, restored.orEmpty())
        val backup = current?.let {
            runCatching { backupOf(relativePath, it, backupDir) }.getOrNull()
                ?: return Outcome.Failed("the backup could not be made; nothing was written")
        }
        return try {
            if (restored == null) {
                if (!target.delete()) throw IllegalStateException("delete failed")
            } else {
                writeAtomically(target, restored)
            }
            Outcome.Written(backup, restored.orEmpty())
        } catch (e: Exception) {
            Outcome.Failed("the write failed: ${e.javaClass.simpleName}")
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

    /**
     * What the review remembers about one change: the file's text before the agent's edit and after it, and the hunks
     * the user has rejected. Both texts are fixed once taken, so the hunks shown never shift under the user's choices.
     */
    data class ReviewState(val before: String, val after: String, val rejected: Set<Int>)

    /**
     * The state of a change that has no saved review yet: the text before the agent's edit, rebuilt by reversing the
     * server's patch on the file as it stands. Null when the file no longer matches that edit.
     */
    fun reviewStateOf(
        projectRoot: File,
        relativePath: String,
        patch: String,
        laterPatches: List<String> = emptyList(),
    ): ReviewState? {
        if (relativePath.isBlank()) return null
        val parsed = HunkReview.parse(patch)
        if (HunkReview.isNewFile(parsed)) return null
        val target = resolveInside(projectRoot, relativePath) ?: return null
        if (!target.isFile) return null
        val current = runCatching { target.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        // 2026-12-05 (owner: Keep and Reject work on earlier diffs): the text right after this edit is the file now with
        // the later edits to it undone, newest first. The text before this edit is that text with this edit undone.
        val after = reverseChain(current, laterPatches) ?: return null
        val before = reverseChain(after, listOf(patch)) ?: return null
        return ReviewState(before = before, after = after, rejected = emptySet())
    }

    /**
     * 2026-12-05 (REV structure, per file per turn): the text from before a run of edits to one file, rebuilt by
     * reversing each edit's patch on the current text, newest edit first. [patches] are the edits in the order the
     * agent made them. A created file is undone to empty text. Null when any step no longer fits the text.
     */
    fun reverseChain(current: String, patches: List<String>): String? {
        var text = current
        for (patch in patches.asReversed()) {
            val parsed = HunkReview.parse(patch)
            val previous: String = if (HunkReview.isNewFile(parsed)) {
                ""
            } else {
                val reversed = HunkReview.reverse(parsed)
                val all = reversed.hunks.map { it.index }.toSet()
                when (val r = HunkApply.apply(text, reversed, all)) {
                    is HunkApply.Result.Applied -> r.content
                    is HunkApply.Result.Conflict -> return null
                }
            }
            // Check the step forwards: the rebuilt text must give back exactly the text it was rebuilt from. Where
            // identical lines make the match ambiguous, the rebuilt text can be a wrong alignment; then nothing is
            // guessed and the caller shows a conflict.
            if (!forwardStep(previous, parsed, text)) return null
            text = previous
        }
        return text
    }

    private fun forwardStep(previous: String, parsed: HunkReview.FilePatch, expected: String): Boolean {
        if (HunkReview.isNewFile(parsed)) return previous.isEmpty() && expected.isNotEmpty()
        val all = parsed.hunks.map { it.index }.toSet()
        return when (val r = HunkApply.apply(previous, parsed, all)) {
            is HunkApply.Result.Applied -> r.content == expected
            is HunkApply.Result.Conflict -> false
        }
    }

    /**
     * Keep or Reject for one hunk, written to the file at once (owner, 2026-12-04: no separate confirm or undo step;
     * tapping the other choice puts the hunk back).
     *
     * 2026-12-05 (owner: Keep and Reject work on earlier diffs): the hunk is applied to the file as it is NOW, by its own
     * context lines, so the edits made after this change stay as they are. A hunk whose own lines were changed since
     * fails with a conflict and nothing is written. A backup is made before each write.
     *
     * Returns the outcome and the state to keep: the file's text before and after this change, and the hunks rejected
     * so far. The state is returned even when nothing was written, so the text first seen is kept.
     */
    fun toggle(
        projectRoot: File,
        relativePath: String,
        patch: String,
        state: ReviewState?,
        hunk: Int,
        reject: Boolean,
        backupDir: File,
        laterPatches: List<String> = emptyList(),
    ): Pair<Outcome, ReviewState?> {
        if (relativePath.isBlank()) return Outcome.Refused("the file name for this change is not known") to state
        val parsed = HunkReview.parse(patch)
        if (HunkReview.isNewFile(parsed)) {
            return Outcome.Refused("a new file cannot be reverted hunk by hunk") to state
        }
        val target = resolveInside(projectRoot, relativePath)
            ?: return Outcome.Refused("the path is outside the project") to state
        if (!target.isFile) return Outcome.Refused("the file is no longer there") to state
        val base = state ?: reviewStateOf(projectRoot, relativePath, patch, laterPatches)
            ?: return Outcome.Conflict(-1, "the file no longer matches this edit or the edits made after it") to state
        val model = LineReview.build(base.before, base.after)
            ?: return Outcome.Refused("this change is too large to review line by line") to base
        val count = model.patch.hunks.size
        if (hunk !in 0 until count) return Outcome.Refused("that hunk is not in this change") to base
        val before = base.rejected
        val next = if (reject) before + hunk else before - hunk
        if (next == before) {
            return Outcome.Refused(if (reject) "this hunk is already rejected" else "this hunk is already kept") to base
        }
        // The file still shows exactly the choices saved so far (nothing edited since): the whole text is composed from
        // the saved choices, as before the later edits were allowed. This keeps the newline at the end of the file.
        val all = (0 until count).toSet()
        val current = runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
            ?: return Outcome.Failed("the file could not be read") to base
        if (model.compose(all - before) == current) {
            val wanted = model.compose(all - next)
            if (wanted == current) return Outcome.Written(null, current) to ReviewState(base.before, base.after, next)
            val backup = runCatching { backupOf(relativePath, current, backupDir) }.getOrNull()
                ?: return Outcome.Failed("the backup could not be made; nothing was written") to base
            return try {
                writeAtomically(target, wanted)
                Outcome.Written(backup, wanted) to ReviewState(base.before, base.after, next)
            } catch (e: Exception) {
                Outcome.Failed("the write failed: ${e.javaClass.simpleName}") to base
            }
        }
        // Later edits changed the file. This hunk is then found by its own lines in the file as it stands (its context
        // may have moved): the hunk as the review shows it first, then the same hunk by its changed lines alone. A
        // conflict writes nothing, so trying both is safe.
        val full = if (reject) HunkReview.reverse(model.patch) else model.patch
        val attempts = listOf(full, HunkReview.changesOnly(full)).distinct()
        var last: Pair<Outcome, ReviewState?> = Outcome.Refused("the hunk could not be written") to base
        for (candidate in attempts) {
            val written = applyParsed(projectRoot, relativePath, candidate, setOf(hunk), backupDir)
            if (written is Outcome.Written) return written to ReviewState(base.before, base.after, next)
            last = written to base
            if (written !is Outcome.Conflict) break
        }
        return last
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
