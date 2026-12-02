package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/**
 * The three top-level modes (2026-12-01, owner). Each one shows only its own features and its own sessions:
 * - [AGENT]: the existing Agent experience (Plan/Build, Super agent, Files, Changes, Terminal, projects).
 * - [CHAT]: conversations only, no projects and no Agent tools; a New menu with Chat and Incognito Chat.
 * - [WORKFLOW]: workflow chats only; New goes straight to Workflow Discovery; no Super agent.
 */
enum class AppMode { AGENT, CHAT, WORKFLOW }

/**
 * Which mode a session belongs to. The server knows only sessions, so the mode is kept on the device:
 * a workflow chat is in the workflow store, a Chat-mode session is in [AppModeStore.chatSessions], and every
 * other session is an Agent session (the sessions that existed before modes did).
 */
fun modeOfSession(sessionID: String, workflowChats: Map<String, *>, chatSessions: Set<String>): AppMode = when {
    workflowChats.containsKey(sessionID) -> AppMode.WORKFLOW
    chatSessions.contains(sessionID) -> AppMode.CHAT
    else -> AppMode.AGENT
}

/** Device-side memory of the selected mode and of which sessions were started in Chat mode. */
interface AppModeStore {
    fun mode(): AppMode
    fun saveMode(mode: AppMode)
    fun chatSessions(): Set<String>
    fun addChatSession(sessionID: String)
    /** 2026-12-01 (item 11): a chat that moved out of Chat mode. */
    fun removeChatSession(sessionID: String)
}

/** Process memory only; used by tests and by callers that do not pass the real store. */
class MemoryAppModeStore : AppModeStore {
    private var current = AppMode.AGENT
    private val chats = LinkedHashSet<String>()

    override fun mode(): AppMode = current
    override fun saveMode(mode: AppMode) { current = mode }
    override fun chatSessions(): Set<String> = synchronized(chats) { LinkedHashSet(chats) }
    override fun addChatSession(sessionID: String) { synchronized(chats) { chats.add(sessionID) } }
    override fun removeChatSession(sessionID: String) { synchronized(chats) { chats.remove(sessionID) } }
}

/** The app's store: SharedPreferences. A bad or missing value reads as the Agent mode and no Chat sessions. */
class PrefsAppModeStore private constructor(private val prefs: SharedPreferences) : AppModeStore {

    override fun mode(): AppMode {
        val raw = prefs.getString(KEY_MODE, "").orEmpty()
        return runCatching { AppMode.valueOf(raw) }.getOrDefault(AppMode.AGENT)
    }

    override fun saveMode(mode: AppMode) {
        prefs.edit().putString(KEY_MODE, mode.name).apply()
    }

    override fun chatSessions(): Set<String> {
        val raw = prefs.getString(KEY_CHATS, "").orEmpty()
        if (raw.isBlank()) return emptySet()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptySet()
        val out = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optString(i)
            if (id.isNotEmpty()) out.add(id)
        }
        return out
    }

    override fun removeChatSession(sessionID: String) {
        val next = chatSessions() - sessionID
        prefs.edit().putString(KEY_CHATS, JSONArray(next.toList()).toString()).apply()
    }

    override fun addChatSession(sessionID: String) {
        val next = chatSessions() + sessionID
        prefs.edit().putString(KEY_CHATS, JSONArray(next.toList()).toString()).apply()
    }

    companion object {
        private const val PREFS = "app_modes"
        private const val KEY_MODE = "mode"
        private const val KEY_CHATS = "chat_sessions"

        @Volatile
        private var instance: PrefsAppModeStore? = null

        fun get(context: Context): PrefsAppModeStore =
            instance ?: synchronized(this) {
                instance ?: PrefsAppModeStore(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
    }
}
