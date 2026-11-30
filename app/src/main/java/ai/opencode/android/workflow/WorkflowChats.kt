package ai.opencode.android.workflow

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/** The workflow a chat was started from (2026-11-30). The chat itself lives on the server. */
data class WorkflowChatRef(val templateId: String, val name: String)

/**
 * Which chats were started as workflow chats, by session id. A chat with no entry is a
 * conversation. Kept on the device: the server knows the chat, not that it is a workflow.
 */
interface WorkflowChatStore {
    fun all(): Map<String, WorkflowChatRef>
    fun put(sessionID: String, ref: WorkflowChatRef)
}

/** Process memory only; used by tests and by callers that do not pass the real store. */
class MemoryWorkflowChatStore : WorkflowChatStore {
    private val map = LinkedHashMap<String, WorkflowChatRef>()

    override fun all(): Map<String, WorkflowChatRef> = synchronized(map) { LinkedHashMap(map) }

    override fun put(sessionID: String, ref: WorkflowChatRef) {
        synchronized(map) { map[sessionID] = ref }
    }
}

/** The app's store: one JSON object in SharedPreferences, written on each new workflow chat. */
class PrefsWorkflowChatStore private constructor(private val prefs: SharedPreferences) : WorkflowChatStore {

    override fun all(): Map<String, WorkflowChatRef> = decode(prefs.getString(KEY, "").orEmpty())

    override fun put(sessionID: String, ref: WorkflowChatRef) {
        val next = all() + (sessionID to ref)
        prefs.edit().putString(KEY, encode(next)).apply()
    }

    companion object {
        private const val PREFS = "workflow_chats"
        private const val KEY = "chats"

        @Volatile
        private var instance: PrefsWorkflowChatStore? = null

        fun get(context: Context): PrefsWorkflowChatStore =
            instance ?: synchronized(this) {
                instance ?: PrefsWorkflowChatStore(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }

        /** Session id to {templateId, name}. A bad or empty value reads as no workflow chats. */
        internal fun encode(map: Map<String, WorkflowChatRef>): String {
            val root = JSONObject()
            for ((id, ref) in map) {
                root.put(id, JSONObject().put("templateId", ref.templateId).put("name", ref.name))
            }
            return root.toString()
        }

        internal fun decode(raw: String): Map<String, WorkflowChatRef> {
            if (raw.isBlank()) return emptyMap()
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
            val out = LinkedHashMap<String, WorkflowChatRef>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val entry = root.optJSONObject(id) ?: continue
                out[id] = WorkflowChatRef(
                    templateId = entry.optString("templateId"),
                    name = entry.optString("name"),
                )
            }
            return out
        }
    }
}
