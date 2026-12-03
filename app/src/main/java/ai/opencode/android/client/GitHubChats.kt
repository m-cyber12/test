package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences

/**
 * The chats that have GitHub switched on in Plan/Build (2026-12-03, owner, item 6). Ids only, on the device.
 * Once on, a chat stays on until the user turns it off: nothing here is cleared when the app closes or restarts.
 */
interface GitHubChatStore {
    fun all(): Set<String>
    fun set(sessionID: String, on: Boolean)
}

/** In-memory copy, for tests and one-off callers. */
class MemoryGitHubChats : GitHubChatStore {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    override fun all(): Set<String> = ids.toSet()
    override fun set(sessionID: String, on: Boolean) {
        if (on) ids.add(sessionID) else ids.remove(sessionID)
    }
}

/** The device copy: a string set in SharedPreferences. */
class PrefsGitHubChats private constructor(private val prefs: SharedPreferences) : GitHubChatStore {
    private val lock = Any()

    override fun all(): Set<String> = synchronized(lock) {
        prefs.getStringSet(KEY, emptySet()).orEmpty().toSet()
    }

    override fun set(sessionID: String, on: Boolean) {
        if (sessionID.isEmpty()) return
        synchronized(lock) {
            val current = prefs.getStringSet(KEY, emptySet()).orEmpty().toSet()
            val next = if (on) current + sessionID else current - sessionID
            prefs.edit().putStringSet(KEY, next).apply()
        }
    }

    companion object {
        private const val KEY = "on"

        fun get(context: Context): GitHubChatStore =
            PrefsGitHubChats(context.applicationContext.getSharedPreferences("github_chats", Context.MODE_PRIVATE))
    }
}
