package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences

/**
 * The text a user has typed but not sent (2026-12-01, item 12). It stays on the device until the text is sent or the
 * chat is deleted. A chat's draft is keyed by its session id. A blank chat has no session yet, so it keeps one draft per
 * mode (see [newChatDraftKey]); modes never share a draft.
 */
interface DraftStore {
    fun get(key: String): String

    /** An empty text removes the draft. */
    fun put(key: String, text: String)

    fun all(): Map<String, String>
}

/** The draft key of a blank chat in [mode]. Session ids start with "ses_", so the two never collide. */
fun newChatDraftKey(mode: AppMode): String = "new:${mode.name}"

fun isNewChatDraftKey(key: String): Boolean = key.startsWith("new:")

/** In-memory drafts, for tests and one-off callers. */
class MemoryDraftStore : DraftStore {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun get(key: String): String = map[key].orEmpty()
    override fun put(key: String, text: String) {
        if (text.isEmpty()) map.remove(key) else map[key] = text
    }
    override fun all(): Map<String, String> = map.toMap()
}

/** Drafts in the app's own SharedPreferences ("drafts"); one entry per key. */
class PrefsDraftStore private constructor(private val prefs: SharedPreferences) : DraftStore {
    override fun get(key: String): String = prefs.getString(KEY_PREFIX + key, null).orEmpty()

    override fun put(key: String, text: String) {
        val editor = prefs.edit()
        if (text.isEmpty()) editor.remove(KEY_PREFIX + key) else editor.putString(KEY_PREFIX + key, text)
        editor.apply()
    }

    override fun all(): Map<String, String> =
        prefs.all.mapNotNull { (k, v) -> if (k.startsWith(KEY_PREFIX) && v is String) k.removePrefix(KEY_PREFIX) to v else null }.toMap()

    companion object {
        private const val PREFS = "drafts"
        private const val KEY_PREFIX = "draft:"

        @Volatile
        private var instance: PrefsDraftStore? = null

        fun get(context: Context): PrefsDraftStore =
            instance ?: synchronized(this) {
                instance ?: PrefsDraftStore(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
                    .also { instance = it }
            }
    }
}
