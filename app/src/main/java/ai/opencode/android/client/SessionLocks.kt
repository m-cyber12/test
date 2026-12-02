package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Per-chat locks (2026-12-01, owner item 11). A lock keeps only a salted PBKDF2 hash of the password on the
 * device, per chat id. The password itself is never stored. A locked chat is opened again with the password
 * on every open: the lock is forgotten whenever the chat screen is left.
 */
object ChatLock {
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val PREFIX = "v1"

    fun make(password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(password, salt)
        return listOf(PREFIX, Base64.getEncoder().encodeToString(salt), Base64.getEncoder().encodeToString(hash))
            .joinToString(":")
    }

    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split(":")
        if (parts.size != 3 || parts[0] != PREFIX) return false
        val salt = runCatching { Base64.getDecoder().decode(parts[1]) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false
        return constantTimeEquals(derive(password, salt), expected)
    }

    private fun derive(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

/** The stored lock hash per chat id. Null means the chat is not locked. */
interface SessionLocks {
    fun hashOf(sessionID: String): String?
    fun put(sessionID: String, hash: String?)
    fun lockedIds(): Set<String>
}

/** In-memory locks, for tests and one-off callers. */
class MemorySessionLocks : SessionLocks {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun hashOf(sessionID: String): String? = map[sessionID]
    override fun put(sessionID: String, hash: String?) {
        if (hash == null) map.remove(sessionID) else map[sessionID] = hash
    }
    override fun lockedIds(): Set<String> = map.keys.toSet()
}

/** The device copy of the locks: SharedPreferences, one entry per locked chat. */
class PrefsSessionLocks private constructor(private val prefs: SharedPreferences) : SessionLocks {
    override fun hashOf(sessionID: String): String? = prefs.getString(KEY_PREFIX + sessionID, null)

    override fun put(sessionID: String, hash: String?) {
        val editor = prefs.edit()
        if (hash == null) editor.remove(KEY_PREFIX + sessionID) else editor.putString(KEY_PREFIX + sessionID, hash)
        editor.apply()
    }

    override fun lockedIds(): Set<String> =
        prefs.all.keys.filter { it.startsWith(KEY_PREFIX) }.map { it.removePrefix(KEY_PREFIX) }.toSet()

    companion object {
        private const val KEY_PREFIX = "lock:"

        fun get(context: Context): SessionLocks =
            PrefsSessionLocks(context.applicationContext.getSharedPreferences("session_locks", Context.MODE_PRIVATE))
    }
}

/** The lock actions the chat list needs. `locked` holds the locked chat ids. */
data class ChatLockActions(
    val locked: Set<String>,
    val onSet: (String, String) -> Unit,
    val onRemove: (String, String) -> Boolean,
    /** 2026-12-01 (item 11): the mode a chat moves to (Chat <-> Agent), or null when it cannot move. */
    val moveTargetOf: (String) -> AppMode? = { null },
    val onMove: (String, AppMode) -> Unit = { _, _ -> },
)

val NO_CHAT_LOCKS = ChatLockActions(emptySet(), { _, _ -> }, { _, _ -> true })
