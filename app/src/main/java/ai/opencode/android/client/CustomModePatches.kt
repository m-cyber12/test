package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** The editable values of a custom mode, as one record. */
data class ModeSnapshot(
    val name: String,
    val instructions: String,
    val steps: Int?,
    val seniorEngineer: Boolean,
) {
    companion object {
        fun of(mode: CustomMode): ModeSnapshot =
            ModeSnapshot(mode.name, mode.instructions, mode.steps, mode.seniorEngineer)
    }
}

/**
 * One change to a custom mode (Phase B, spec §5). [before] is null for a create. [source] is "user", "model" (a
 * proposal the user saved) or "undo". The log is append-only; undo adds an entry and removes nothing.
 */
data class ModePatch(
    val modeID: String,
    val atMs: Long,
    val source: String,
    val reason: String,
    val before: ModeSnapshot?,
    val after: ModeSnapshot,
)

/** Reads and writes the patch log. Pure, so it is tested on the JVM. */
object CustomModePatchCodec {
    const val VERSION = 1
    /** Per mode. The oldest entries go first when the cap is reached. */
    const val MAX_PER_MODE = 200
    const val SOURCE_USER = "user"
    const val SOURCE_MODEL = "model"
    const val SOURCE_UNDO = "undo"

    fun encode(log: Map<String, List<ModePatch>>): String {
        val modes = JSONObject()
        for ((id, list) in log) {
            val arr = JSONArray()
            for (p in list) arr.put(encodePatch(p))
            modes.put(id, arr)
        }
        return JSONObject().put("version", VERSION).put("modes", modes).toString()
    }

    /** Never throws. A document that cannot be read gives an empty log; entries that cannot be read are skipped. */
    fun decode(raw: String?): Map<String, List<ModePatch>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val modes = root.optJSONObject("modes") ?: return emptyMap()
        val out = LinkedHashMap<String, List<ModePatch>>()
        val keys = modes.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val arr = modes.optJSONArray(id) ?: continue
            val list = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { decodePatch(id, it) } }
            out[id] = list.takeLast(MAX_PER_MODE)
        }
        return out
    }

    /** The log with [patch] added at the end of its mode's list, and the cap applied. */
    fun append(log: Map<String, List<ModePatch>>, patch: ModePatch): Map<String, List<ModePatch>> {
        val list = (log[patch.modeID].orEmpty() + patch).takeLast(MAX_PER_MODE)
        return LinkedHashMap(log).also { it[patch.modeID] = list }
    }

    /**
     * The values "Undo last change" restores: the value before the latest entry. Null when there is no entry, or when
     * the latest entry is a create (nothing to restore; the user deletes the mode instead).
     */
    fun undoTarget(list: List<ModePatch>): ModeSnapshot? = list.lastOrNull()?.before

    private fun encodePatch(p: ModePatch): JSONObject {
        val o = JSONObject()
            .put("at_ms", p.atMs)
            .put("source", p.source)
            .put("reason", p.reason)
            .put("after", encodeSnapshot(p.after))
        p.before?.let { o.put("before", encodeSnapshot(it)) }
        return o
    }

    private fun decodePatch(modeID: String, o: JSONObject): ModePatch? {
        val after = o.optJSONObject("after")?.let { decodeSnapshot(it) } ?: return null
        val before = o.optJSONObject("before")?.let { decodeSnapshot(it) }
        return ModePatch(
            modeID = modeID,
            atMs = o.optLong("at_ms"),
            source = o.optString("source", SOURCE_USER),
            reason = o.optString("reason", "").take(ModeProposals.MAX_REASON),
            before = before,
            after = after,
        )
    }

    private fun encodeSnapshot(s: ModeSnapshot): JSONObject {
        val o = JSONObject()
            .put("name", s.name)
            .put("instructions", s.instructions)
            .put("senior_engineer", s.seniorEngineer)
        if (s.steps != null) o.put("steps", s.steps)
        return o
    }

    private fun decodeSnapshot(o: JSONObject): ModeSnapshot {
        val steps = if (o.has("steps") && !o.isNull("steps")) o.optInt("steps") else null
        return ModeSnapshot(
            name = o.optString("name"),
            instructions = o.optString("instructions"),
            steps = steps?.takeIf { it in CustomModeCodec.MIN_STEPS..CustomModeCodec.MAX_STEPS },
            seniorEngineer = o.optBoolean("senior_engineer", false),
        )
    }
}

/** Where the patch log is kept. The app uses prefs; tests use [MemoryCustomModePatchStore]. */
interface CustomModePatchStore {
    fun read(): String?
    fun write(raw: String)
}

class MemoryCustomModePatchStore : CustomModePatchStore {
    private var raw: String? = null
    override fun read(): String? = raw
    override fun write(raw: String) { this.raw = raw }
}

/** The app's store: SharedPreferences `custom_mode_patches`, key `log`. */
class PrefsCustomModePatchStore private constructor(private val prefs: SharedPreferences) : CustomModePatchStore {
    override fun read(): String? = prefs.getString(KEY, null)
    override fun write(raw: String) { prefs.edit().putString(KEY, raw).apply() }

    companion object {
        private const val PREFS = "custom_mode_patches"
        private const val KEY = "log"

        @Volatile
        private var instance: PrefsCustomModePatchStore? = null

        fun get(context: Context): PrefsCustomModePatchStore =
            instance ?: synchronized(this) {
                instance ?: PrefsCustomModePatchStore(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
    }
}

/** The patch log on top of a [CustomModePatchStore]. Each change is one write. */
class CustomModePatchLog(private val store: CustomModePatchStore) {
    fun all(): Map<String, List<ModePatch>> = CustomModePatchCodec.decode(store.read())

    fun forMode(modeID: String): List<ModePatch> = all()[modeID].orEmpty()

    fun append(patch: ModePatch) {
        store.write(CustomModePatchCodec.encode(CustomModePatchCodec.append(all(), patch)))
    }
}
