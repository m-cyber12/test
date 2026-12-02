package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Slice 5, Phase A (2026-12-02): user-made modes. A custom mode is a copy of a built-in mode with its own id, name
 * and instructions. Built-in modes stay in code and are never written here, so a bad store cannot lose them.
 *
 * Stored as JSON in prefs `custom_modes`: `{"version":1,"modes":[...]}`. Keys this build does not know are kept in
 * [extraJson] and written back, so a save from this build does not drop a newer build's fields.
 */
data class CustomMode(
    val id: String,
    val name: String,
    val base: AppMode,
    val instructions: String,
    val createdMs: Long,
    val updatedMs: Long,
    /** Unknown keys of this entry, as a JSON object string. Always a valid object, "{}" when there are none. */
    val extraJson: String = "{}",
)

/** Why a create or edit was refused. The UI maps each value to a string. */
enum class CustomModeRefusal {
    NOT_CLONEABLE,
    NAME_EMPTY,
    NAME_TOO_LONG,
    NAME_RESERVED,
    NAME_TAKEN,
    INSTRUCTIONS_TOO_LONG,
    ID_EXHAUSTED,
}

sealed interface CustomModeResult {
    data class Ok(val mode: CustomMode) : CustomModeResult
    data class Refused(val why: CustomModeRefusal) : CustomModeResult
}

/** Reads and writes the JSON document. Pure, so it is unit-tested on the JVM. */
object CustomModeCodec {
    const val VERSION = 1
    const val MAX_NAME = 40
    const val MAX_INSTRUCTIONS = 4000

    /** Phase A: only Agent can be cloned. Chat and Workflow have their own features and are not cloned yet. */
    val CLONEABLE: Set<AppMode> = setOf(AppMode.AGENT)

    /** English words that would read as a built-in mode. Compared without case. */
    private val RESERVED = setOf("agent", "chat", "workflow", "build", "plan", "incognito")
    private val KNOWN_KEYS = setOf("id", "name", "base", "instructions", "created_ms", "updated_ms")

    /**
     * [foreign] holds entries this build cannot read, for example a base mode from a newer build. They are written
     * back unchanged. [unreadable] is true when the whole document is not valid JSON in the expected shape.
     */
    class Decoded(val modes: List<CustomMode>, val foreign: List<String>, val unreadable: Boolean)

    fun decode(raw: String?): Decoded {
        if (raw.isNullOrBlank()) return Decoded(emptyList(), emptyList(), unreadable = false)
        val root = runCatching { JSONObject(raw) }.getOrNull()
            ?: return Decoded(emptyList(), emptyList(), unreadable = true)
        val arr = root.optJSONArray("modes")
            ?: return Decoded(emptyList(), emptyList(), unreadable = true)
        val modes = mutableListOf<CustomMode>()
        val foreign = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val base = runCatching { AppMode.valueOf(o.optString("base")) }.getOrNull()
            if (id.isBlank() || base == null) {
                foreign += o.toString()
                continue
            }
            val extra = JSONObject()
            val keys = o.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key !in KNOWN_KEYS) extra.put(key, o.get(key))
            }
            modes += CustomMode(
                id = id,
                name = o.optString("name"),
                base = base,
                instructions = o.optString("instructions"),
                createdMs = o.optLong("created_ms"),
                updatedMs = o.optLong("updated_ms"),
                extraJson = extra.toString(),
            )
        }
        return Decoded(modes, foreign, unreadable = false)
    }

    fun encode(modes: List<CustomMode>, foreign: List<String>): String {
        val arr = JSONArray()
        for (m in modes) {
            val o = JSONObject(m.extraJson)
            o.put("id", m.id)
            o.put("name", m.name)
            o.put("base", m.base.name)
            o.put("instructions", m.instructions)
            o.put("created_ms", m.createdMs)
            o.put("updated_ms", m.updatedMs)
            arr.put(o)
        }
        for (f in foreign) arr.put(JSONObject(f))
        return JSONObject().put("version", VERSION).put("modes", arr).toString()
    }

    /** Null when the name may be used; otherwise the reason. [editing] is the id being renamed, if any. */
    fun checkName(name: String, existing: List<CustomMode>, editing: String? = null): CustomModeRefusal? {
        val t = name.trim()
        return when {
            t.isEmpty() -> CustomModeRefusal.NAME_EMPTY
            t.length > MAX_NAME -> CustomModeRefusal.NAME_TOO_LONG
            t.lowercase() in RESERVED -> CustomModeRefusal.NAME_RESERVED
            existing.any { it.id != editing && it.name.trim().equals(t, ignoreCase = true) } ->
                CustomModeRefusal.NAME_TAKEN
            else -> null
        }
    }

    /**
     * A new mode cloned from [base]. The id is new: it is not any stored id, and built-in modes never take a
     * `cmode_` id. [newId] is a parameter so the retry path can be tested.
     */
    fun clone(
        base: AppMode,
        name: String,
        existing: List<CustomMode>,
        now: Long,
        newId: () -> String = ::newCustomModeId,
    ): CustomModeResult {
        if (base !in CLONEABLE) return CustomModeResult.Refused(CustomModeRefusal.NOT_CLONEABLE)
        checkName(name, existing)?.let { return CustomModeResult.Refused(it) }
        var id = newId()
        var tries = 0
        while (existing.any { it.id == id }) {
            tries++
            if (tries >= 5) return CustomModeResult.Refused(CustomModeRefusal.ID_EXHAUSTED)
            id = newId()
        }
        return CustomModeResult.Ok(
            CustomMode(
                id = id,
                name = name.trim(),
                base = base,
                instructions = "",
                createdMs = now,
                updatedMs = now,
            ),
        )
    }

    /** Rename and change instructions. The id and the base never change. */
    fun edit(
        mode: CustomMode,
        name: String,
        instructions: String,
        existing: List<CustomMode>,
        now: Long,
    ): CustomModeResult {
        checkName(name, existing, editing = mode.id)?.let { return CustomModeResult.Refused(it) }
        if (instructions.length > MAX_INSTRUCTIONS) {
            return CustomModeResult.Refused(CustomModeRefusal.INSTRUCTIONS_TOO_LONG)
        }
        return CustomModeResult.Ok(
            mode.copy(name = name.trim(), instructions = instructions, updatedMs = now),
        )
    }
}

fun newCustomModeId(): String {
    val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
    val random = java.security.SecureRandom()
    return "cmode_" + (1..16).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
}

/** Where the JSON document is kept. The app uses prefs; tests use [MemoryCustomModeStore]. */
interface CustomModeStore {
    fun read(): String?
    fun write(raw: String)

    /** Keeps data that could not be read, for recovery. The first copy is kept; a later one does not replace it. */
    fun setAside(raw: String)
}

/** Create, edit and delete, on top of a [CustomModeStore]. Writes are whole-document, so one write per change. */
class CustomModeRegistry(private val store: CustomModeStore) {

    fun all(): List<CustomMode> = CustomModeCodec.decode(store.read()).modes

    fun create(base: AppMode, name: String, now: Long): CustomModeResult {
        val current = CustomModeCodec.decode(store.read())
        val result = CustomModeCodec.clone(base, name, current.modes, now)
        if (result is CustomModeResult.Ok) write(current, upsert(current.modes, result.mode))
        return result
    }

    fun edit(mode: CustomMode, name: String, instructions: String, now: Long): CustomModeResult {
        val current = CustomModeCodec.decode(store.read())
        val result = CustomModeCodec.edit(mode, name, instructions, current.modes, now)
        if (result is CustomModeResult.Ok) write(current, upsert(current.modes, result.mode))
        return result
    }

    /** Removes one custom mode. Chats are not touched; they keep their own mode record. */
    fun delete(id: String) {
        val current = CustomModeCodec.decode(store.read())
        if (current.modes.none { it.id == id }) return
        write(current, current.modes.filterNot { it.id == id })
    }

    private fun write(current: CustomModeCodec.Decoded, modes: List<CustomMode>) {
        // Unreadable data is set aside before it is replaced. It is never deleted.
        if (current.unreadable) store.setAside(store.read().orEmpty())
        store.write(CustomModeCodec.encode(modes, current.foreign))
    }

    private fun upsert(list: List<CustomMode>, mode: CustomMode): List<CustomMode> =
        if (list.any { it.id == mode.id }) list.map { if (it.id == mode.id) mode else it } else list + mode
}

class MemoryCustomModeStore : CustomModeStore {
    private var raw: String? = null
    private var aside: String? = null

    /** What was set aside, for tests. */
    val asideRaw: String? get() = aside

    override fun read(): String? = raw
    override fun write(raw: String) { this.raw = raw }
    override fun setAside(raw: String) { if (aside == null) aside = raw }
}

/** The app's store: SharedPreferences `custom_modes`. */
class PrefsCustomModeStore private constructor(private val prefs: SharedPreferences) : CustomModeStore {

    override fun read(): String? = prefs.getString(KEY, null)

    override fun write(raw: String) {
        prefs.edit().putString(KEY, raw).apply()
    }

    override fun setAside(raw: String) {
        if (prefs.getString(KEY_ASIDE, null) == null) prefs.edit().putString(KEY_ASIDE, raw).apply()
    }

    companion object {
        private const val PREFS = "custom_modes"
        private const val KEY = "modes"
        private const val KEY_ASIDE = "modes_unreadable"

        @Volatile
        private var instance: PrefsCustomModeStore? = null

        fun get(context: Context): PrefsCustomModeStore =
            instance ?: synchronized(this) {
                instance ?: PrefsCustomModeStore(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
    }
}
