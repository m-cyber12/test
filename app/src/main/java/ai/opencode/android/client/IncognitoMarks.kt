package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences

/** The title an Incognito Chat is created with on the server. It is never shown in a list. */
const val INCOGNITO_SESSION_TITLE = "Incognito Chat"

/**
 * The ids of Incognito Chats that still exist on the server (2026-11-30).
 *
 * An Incognito Chat is deleted when the user leaves it. This list only exists so that a chat a
 * killed process left behind is deleted at the next start. It holds session ids and nothing else.
 */
interface IncognitoMarks {
    fun all(): Set<String>
    fun add(sessionID: String)
    fun remove(sessionID: String)
}

/** In-memory marks, for tests and one-off callers. */
class MemoryIncognitoMarks : IncognitoMarks {
    private val ids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    override fun all(): Set<String> = ids.toSet()
    override fun add(sessionID: String) {
        ids.add(sessionID)
    }
    override fun remove(sessionID: String) {
        ids.remove(sessionID)
    }
}

/** The device copy of the marks: SharedPreferences, ids only. */
class PrefsIncognitoMarks private constructor(private val prefs: SharedPreferences) : IncognitoMarks {
    private val lock = Any()

    override fun all(): Set<String> = synchronized(lock) {
        prefs.getStringSet(KEY, emptySet()).orEmpty().toSet()
    }

    override fun add(sessionID: String) {
        synchronized(lock) {
            val next = prefs.getStringSet(KEY, emptySet()).orEmpty().toSet() + sessionID
            prefs.edit().putStringSet(KEY, next).apply()
        }
    }

    override fun remove(sessionID: String) {
        synchronized(lock) {
            val next = prefs.getStringSet(KEY, emptySet()).orEmpty().toSet() - sessionID
            prefs.edit().putStringSet(KEY, next).apply()
        }
    }

    companion object {
        private const val KEY = "incognito_pending"

        fun get(context: Context): IncognitoMarks =
            PrefsIncognitoMarks(context.applicationContext.getSharedPreferences("incognito", Context.MODE_PRIVATE))
    }
}
