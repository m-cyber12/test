package ai.opencode.android.client

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Desktop parity, REV-01 (2026-12-04): keeps each change's review on disk, so Keep and Reject survive leaving the Diff
 * screen and a restart. One small JSON file per change: the text before and after the agent's edit, and the rejected
 * hunks. A file written by an earlier build (without "before") is ignored, and the review is rebuilt from the file.
 */
object HunkReviewStore {

    fun load(dir: File, changeId: String): HunkWriter.ReviewState? {
        val file = fileFor(dir, changeId)
        if (!file.isFile) return null
        return runCatching {
            val o = JSONObject(file.readText(Charsets.UTF_8))
            val rejected = o.getJSONArray("rejected")
            HunkWriter.ReviewState(
                before = o.getString("before"),
                after = o.getString("after"),
                rejected = (0 until rejected.length()).map { rejected.getInt(it) }.toSet(),
            )
        }.getOrNull()
    }

    fun save(dir: File, changeId: String, state: HunkWriter.ReviewState) {
        dir.mkdirs()
        val json = JSONObject()
            .put("before", state.before)
            .put("after", state.after)
            .put("rejected", JSONArray(state.rejected.sorted()))
        val target = fileFor(dir, changeId)
        val tmp = File(dir, target.name + ".tmp")
        tmp.writeText(json.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IllegalStateException("rename failed")
        }
    }

    private fun fileFor(dir: File, changeId: String): File =
        File(dir, changeId.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")
}
