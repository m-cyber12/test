package ai.opencode.android.workflow

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Workflows the user created and approved (2026-11-30). They are listed in Discovery after the
 * library and work exactly like a library workflow. The list lives on the device as one JSON array
 * in SharedPreferences. Nothing about them is sent anywhere except as a chat's instructions.
 */
object CustomWorkflows {
    private const val PREFS = "custom_workflows"
    private const val KEY = "items"

    private val lock = Any()
    private var loaded = false
    @Volatile private var current: List<WorkflowTemplate> = emptyList()

    /** The approved custom workflows, in the order they were approved. */
    val items: List<WorkflowTemplate> get() = current

    /**
     * Reads the saved list once per process. The repository is built at app start, so a restored
     * workflow chat can resolve its workflow before Discovery is ever opened.
     */
    fun load(context: Context) {
        synchronized(lock) {
            if (loaded) return
            val text = prefs(context).getString(KEY, null)
            current = decode(text)
            loaded = true
        }
    }

    /** Saves [template]: a new workflow, or the edited copy of one with the same id. */
    fun save(context: Context, template: WorkflowTemplate) {
        synchronized(lock) {
            load(context)
            current = current.filterNot { it.id == template.id } + template
            prefs(context).edit().putString(KEY, encode(current)).apply()
        }
    }

    fun byId(id: String): WorkflowTemplate? = current.firstOrNull { it.id == id }

    /** A new id for a generated workflow: "custom-", a slug of its name, and a time stamp so it never repeats. */
    fun newId(name: String): String {
        val slug = name.lowercase()
            .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
            .joinToString("")
            .split('-')
            .filter { it.isNotEmpty() }
            .take(6)
            .joinToString("-")
        return "custom-" + slug.ifEmpty { "workflow" } + "-" + System.currentTimeMillis().toString(36)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    internal fun encode(list: List<WorkflowTemplate>): String {
        val arr = JSONArray()
        for (t in list) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("name", t.name)
                    .put("category", t.category)
                    .put("priority", t.priority)
                    .put("trigger", t.trigger)
                    .put("description", t.description)
                    .put("steps", JSONArray(t.steps))
                    .put("expectedOutput", JSONArray(t.expectedOutput))
                    .put("requirements", JSONArray(t.requirements)),
            )
        }
        return arr.toString()
    }

    internal fun decode(text: String?): List<WorkflowTemplate> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                WorkflowTemplate(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    category = o.optString("category"),
                    priority = o.optString("priority"),
                    trigger = o.optString("trigger"),
                    description = o.getString("description"),
                    steps = strings(o.optJSONArray("steps")),
                    expectedOutput = strings(o.optJSONArray("expectedOutput")),
                    requirements = strings(o.optJSONArray("requirements")),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun strings(a: JSONArray?): List<String> =
        if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
}
