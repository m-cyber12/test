package ai.opencode.android.client

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 2026-12-07 (owner: "fix server and add restore in app too"): restoring the timeline on the app's side.
 *
 * The server's staged revert restores files from snapshots, and on the device those snapshots are not always there, so
 * the files stayed as they were. This object restores the files itself, from the per-file edit patches the transcript
 * already holds, the same way the review rebuilds the text from before an edit ([HunkWriter.reverseChain]).
 *
 * Rules:
 *  - the edits undone are every prompt from the restore point on; the prompt before it keeps its own edits;
 *  - each file is rebuilt from the file AS IT IS NOW, so the text is never guessed: a file that no longer matches its
 *    recorded edits is left alone and reported;
 *  - a file created by an undone edit is removed (its backup is kept);
 *  - a file that a shell command changed is not rebuilt here (the transcript has no patch for it), and is reported;
 *  - every write checks the file still holds the text planned for it, and keeps a backup first.
 */
object TurnRestore {

    /**
     * One file the restore changes: [before] is the text it holds now (null when absent), [after] the text it gets
     * (null = removed). [skipped] explains why a file was left alone; a skipped step changes nothing.
     */
    data class Step(val file: String, val before: String?, val after: String?, val skipped: String? = null)

    /** What a restore wrote, kept so "return to latest" can put it back: [before] the latest text, [after] what it was set to. */
    data class Record(val file: String, val before: String?, val after: String?)

    /** The result of applying a plan: the records to keep and the reasons some files were not changed. */
    data class Applied(val records: List<Record>, val problems: List<String>)

    /**
     * [undone] holds the file changes of every prompt the restore undoes, OLDEST first. The steps are only computed here:
     * nothing is written.
     */
    fun plan(projectRoot: File, undone: List<WorkLog.Change>): List<Step> {
        val out = ArrayList<Step>()
        for ((file, edits) in undone.groupBy { it.file.ifBlank { it.partId } }) {
            if (edits.any { it.partId.startsWith(WorkLog.SERVER_PREFIX) }) {
                out.add(Step(file, null, null, skipped = "a shell command changed this file, so it is not restored here"))
                continue
            }
            if (edits.any { it.patch.isBlank() }) {
                out.add(Step(file, null, null, skipped = "the change has no patch to undo"))
                continue
            }
            val target = HunkWriter.resolveInside(projectRoot, file)
            if (target == null) {
                out.add(Step(file, null, null, skipped = "the path is outside the project"))
                continue
            }
            if (!target.isFile) continue // already gone: nothing to restore
            val current = runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
            if (current == null) {
                out.add(Step(file, null, null, skipped = "the file could not be read"))
                continue
            }
            if (HunkReview.isNewFile(HunkReview.parse(edits.first().patch))) {
                out.add(Step(file, current, null))
                continue
            }
            val restored = HunkWriter.reverseChain(current, edits.map { it.patch })
            if (restored == null) {
                out.add(Step(file, current, current, skipped = "the file no longer matches these edits, so it was left as it is"))
                continue
            }
            if (restored != current) out.add(Step(file, current, restored))
        }
        return out
    }

    /**
     * Writes the planned steps. A step whose file changed since the plan is not written; its reason is reported. Only
     * steps that were written appear in [Applied.records].
     */
    fun apply(projectRoot: File, steps: List<Step>, backupDir: File): Applied {
        val records = ArrayList<Record>()
        val problems = ArrayList<String>()
        for (step in steps) {
            val skipped = step.skipped
            if (skipped != null) {
                problems.add("${step.file}: $skipped")
                continue
            }
            when (val outcome = HunkWriter.restoreText(projectRoot, step.file, step.before, step.after, backupDir)) {
                is HunkWriter.Outcome.Written -> records.add(Record(step.file, step.before, step.after))
                is HunkWriter.Outcome.Conflict -> problems.add("${step.file}: ${outcome.reason}")
                is HunkWriter.Outcome.Refused -> problems.add("${step.file}: ${outcome.reason}")
                is HunkWriter.Outcome.Failed -> problems.add("${step.file}: ${outcome.reason}")
            }
        }
        return Applied(records, problems)
    }

    /**
     * 2026-12-07 (owner: return to latest did not work): the records are kept on disk, one file per session, so they
     * survive a rebuilt repository (a project switch) and an app restart. Without them the latest text could not be put back.
     */
    private fun recordsFile(dir: File, sessionID: String): File =
        File(dir, sessionID.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".json")

    fun save(dir: File, sessionID: String, records: List<Record>) {
        dir.mkdirs()
        val array = JSONArray()
        for (r in records) {
            array.put(
                JSONObject()
                    .put("file", r.file)
                    .put("before", r.before ?: JSONObject.NULL)
                    .put("after", r.after ?: JSONObject.NULL),
            )
        }
        val target = recordsFile(dir, sessionID)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(array.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IllegalStateException("rename failed")
        }
    }

    fun load(dir: File, sessionID: String): List<Record> {
        val target = recordsFile(dir, sessionID)
        if (!target.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(target.readText(Charsets.UTF_8))
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Record(
                    file = o.getString("file"),
                    before = if (o.isNull("before")) null else o.getString("before"),
                    after = if (o.isNull("after")) null else o.getString("after"),
                )
            }
        }.getOrElse { emptyList() }
    }

    fun clear(dir: File, sessionID: String) {
        recordsFile(dir, sessionID).delete()
    }

    /** Puts back what a restore wrote, so the files hold their latest text again. Files changed since are left as they are. */
    fun reapply(projectRoot: File, records: List<Record>, backupDir: File): List<String> {
        val problems = ArrayList<String>()
        for (record in records.asReversed()) {
            when (val outcome = HunkWriter.restoreText(projectRoot, record.file, record.after, record.before, backupDir)) {
                is HunkWriter.Outcome.Written -> Unit
                is HunkWriter.Outcome.Conflict -> problems.add("${record.file}: ${outcome.reason}")
                is HunkWriter.Outcome.Refused -> problems.add("${record.file}: ${outcome.reason}")
                is HunkWriter.Outcome.Failed -> problems.add("${record.file}: ${outcome.reason}")
            }
        }
        return problems
    }
}
