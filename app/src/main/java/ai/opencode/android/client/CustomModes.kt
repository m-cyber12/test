package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Slice 5 (2026-12-02): user-made modes. A custom mode is a copy of a built-in mode with its own id, name,
 * instructions, and optional step limit and senior-engineer setting. Built-in modes stay in code and are never
 * written here, so a bad store cannot lose them.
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
    /** Upstream step limit for this mode's chats, 1..200. Null keeps the Agent default. */
    val steps: Int? = null,
    /** Adds the senior-engineer working rules to each message of this mode. */
    val seniorEngineer: Boolean = false,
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
    STEPS_OUT_OF_RANGE,
    ID_EXHAUSTED,
    NOT_FOUND,
    /** Slice 5, Phase B: a model proposal that is not a readable set of fields. */
    PROPOSAL_UNREADABLE,
    /** Slice 5, Phase B: "Undo last change" with no earlier value to restore. */
    NOTHING_TO_UNDO,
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
    const val MIN_STEPS = 1
    const val MAX_STEPS = 200

    /** Only Agent can be cloned. Chat and Workflow have their own features and are not cloned. */
    val CLONEABLE: Set<AppMode> = setOf(AppMode.AGENT)

    /** English words that would read as a built-in mode. Compared without case. */
    private val RESERVED = setOf("agent", "chat", "workflow", "build", "plan", "incognito")
    private val KNOWN_KEYS = setOf(
        "id", "name", "base", "instructions", "created_ms", "updated_ms", "steps", "senior_engineer",
    )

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
            // A step value outside the range is not trusted: the mode falls back to the Agent default.
            val steps = if (o.has("steps") && !o.isNull("steps")) o.optInt("steps") else null
            modes += CustomMode(
                id = id,
                name = o.optString("name"),
                base = base,
                instructions = o.optString("instructions"),
                createdMs = o.optLong("created_ms"),
                updatedMs = o.optLong("updated_ms"),
                steps = steps?.takeIf { it in MIN_STEPS..MAX_STEPS },
                seniorEngineer = o.optBoolean("senior_engineer", false),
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
            if (m.steps != null) o.put("steps", m.steps) else o.remove("steps")
            o.put("senior_engineer", m.seniorEngineer)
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

    /** Null when the instructions and the step limit are allowed; otherwise the reason. */
    fun checkSettings(instructions: String, steps: Int?): CustomModeRefusal? = when {
        instructions.length > MAX_INSTRUCTIONS -> CustomModeRefusal.INSTRUCTIONS_TOO_LONG
        steps != null && steps !in MIN_STEPS..MAX_STEPS -> CustomModeRefusal.STEPS_OUT_OF_RANGE
        else -> null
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
        instructions: String = "",
        steps: Int? = null,
        seniorEngineer: Boolean = false,
        newId: () -> String = ::newCustomModeId,
    ): CustomModeResult {
        if (base !in CLONEABLE) return CustomModeResult.Refused(CustomModeRefusal.NOT_CLONEABLE)
        checkName(name, existing)?.let { return CustomModeResult.Refused(it) }
        checkSettings(instructions, steps)?.let { return CustomModeResult.Refused(it) }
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
                instructions = instructions.trim(),
                createdMs = now,
                updatedMs = now,
                steps = steps,
                seniorEngineer = seniorEngineer,
            ),
        )
    }

    /** Rename, change instructions, step limit or senior-engineer setting. The id and the base never change. */
    fun edit(
        mode: CustomMode,
        name: String,
        instructions: String,
        existing: List<CustomMode>,
        now: Long,
        steps: Int? = mode.steps,
        seniorEngineer: Boolean = mode.seniorEngineer,
    ): CustomModeResult {
        checkName(name, existing, editing = mode.id)?.let { return CustomModeResult.Refused(it) }
        checkSettings(instructions, steps)?.let { return CustomModeResult.Refused(it) }
        return CustomModeResult.Ok(
            mode.copy(
                name = name.trim(),
                instructions = instructions.trim(),
                steps = steps,
                seniorEngineer = seniorEngineer,
                updatedMs = now,
            ),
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

    fun create(
        base: AppMode,
        name: String,
        now: Long,
        instructions: String = "",
        steps: Int? = null,
        seniorEngineer: Boolean = false,
    ): CustomModeResult {
        val current = CustomModeCodec.decode(store.read())
        val result = CustomModeCodec.clone(
            base, name, current.modes, now,
            instructions = instructions, steps = steps, seniorEngineer = seniorEngineer,
        )
        if (result is CustomModeResult.Ok) write(current, upsert(current.modes, result.mode))
        return result
    }

    fun edit(
        mode: CustomMode,
        name: String,
        instructions: String,
        now: Long,
        steps: Int? = mode.steps,
        seniorEngineer: Boolean = mode.seniorEngineer,
    ): CustomModeResult {
        val current = CustomModeCodec.decode(store.read())
        val result = CustomModeCodec.edit(
            mode, name, instructions, current.modes, now, steps = steps, seniorEngineer = seniorEngineer,
        )
        if (result is CustomModeResult.Ok) write(current, upsert(current.modes, result.mode))
        return result
    }

    /** Removes one custom mode. Chats are not touched; they keep their own record and run as plain Agent. */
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

/**
 * Which chats run as a custom mode: session id to mode id. Kept on the device, like the Chat-mode list. A session
 * whose mode was deleted keeps its entry and runs as plain Agent.
 */
interface CustomModeSessionStore {
    fun all(): Map<String, String>
    fun put(sessionID: String, modeID: String)
}

class MemoryCustomModeSessionStore : CustomModeSessionStore {
    private val map = LinkedHashMap<String, String>()

    override fun all(): Map<String, String> = synchronized(map) { LinkedHashMap(map) }
    override fun put(sessionID: String, modeID: String) { synchronized(map) { map[sessionID] = modeID } }
}

class PrefsCustomModeSessionStore private constructor(private val prefs: SharedPreferences) : CustomModeSessionStore {

    override fun all(): Map<String, String> {
        val raw = prefs.getString(KEY, null) ?: return emptyMap()
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.optString(k)
            if (v.isNotEmpty()) out[k] = v
        }
        return out
    }

    override fun put(sessionID: String, modeID: String) {
        val o = JSONObject()
        for ((k, v) in all()) o.put(k, v)
        o.put(sessionID, modeID)
        prefs.edit().putString(KEY, o.toString()).apply()
    }

    companion object {
        private const val PREFS = "custom_mode_sessions"
        private const val KEY = "map"

        @Volatile
        private var instance: PrefsCustomModeSessionStore? = null

        fun get(context: Context): PrefsCustomModeSessionStore =
            instance ?: synchronized(this) {
                instance ?: PrefsCustomModeSessionStore(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
    }
}
