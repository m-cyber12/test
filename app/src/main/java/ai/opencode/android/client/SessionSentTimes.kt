package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences

/**
 * When the user last SENT a message in each chat (2026-12-03, owner, item 7). The chat list is ordered by this:
 * a sent message moves its chat to the top, and opening a chat does not, because the server's own update time
 * moves on every open. Ids to times, on the device only. A chat this device never sent from falls back to its
 * creation time.
 */
interface SessionSentTimes {
    fun all(): Map<String, Long>
    fun mark(sessionID: String, atMs: Long)
}

/** In-memory copy, for tests and one-off callers. */
class MemorySessionSentTimes : SessionSentTimes {
    private val times = java.util.concurrent.ConcurrentHashMap<String, Long>()
    override fun all(): Map<String, Long> = times.toMap()
    override fun mark(sessionID: String, atMs: Long) {
        times[sessionID] = atMs
    }
}

/** The device copy: one SharedPreferences entry per chat, keyed by its session id. */
class PrefsSessionSentTimes private constructor(private val prefs: SharedPreferences) : SessionSentTimes {
    private val lock = Any()

    override fun all(): Map<String, Long> = synchronized(lock) {
        prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    }

    override fun mark(sessionID: String, atMs: Long) {
        synchronized(lock) {
            prefs.edit().putLong(sessionID, atMs).apply()
        }
    }

    companion object {
        fun get(context: Context): SessionSentTimes =
            PrefsSessionSentTimes(context.applicationContext.getSharedPreferences("session_sent", Context.MODE_PRIVATE))
    }
}
