package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences

/**
 * The ids of pinned chats (2026-12-01, owner item 11). Ids only. A pinned chat keeps its
 * content and its place in the list; it is only listed first among the Chats.
 */
interface SessionPins {
    fun all(): Set<String>
    fun set(sessionID: String, pinned: Boolean)
}

/** In-memory pins, for tests and one-off callers. */
class MemorySessionPins : SessionPins {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    override fun all(): Set<String> = ids.toSet()
    override fun set(sessionID: String, pinned: Boolean) {
        if (pinned) ids.add(sessionID) else ids.remove(sessionID)
    }
}

/** The device copy of the pins: SharedPreferences, ids only. */
class PrefsSessionPins private constructor(private val prefs: SharedPreferences) : SessionPins {
    private val lock = Any()

    override fun all(): Set<String> = synchronized(lock) {
        prefs.getStringSet(KEY, emptySet()).orEmpty().toSet()
    }

    override fun set(sessionID: String, pinned: Boolean) {
        synchronized(lock) {
            val current = prefs.getStringSet(KEY, emptySet()).orEmpty().toSet()
            val next = if (pinned) current + sessionID else current - sessionID
            prefs.edit().putStringSet(KEY, next).apply()
        }
    }

    companion object {
        private const val KEY = "pinned"

        fun get(context: Context): SessionPins =
            PrefsSessionPins(context.applicationContext.getSharedPreferences("session_pins", Context.MODE_PRIVATE))
    }
}
