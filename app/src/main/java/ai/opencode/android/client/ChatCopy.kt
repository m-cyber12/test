package ai.opencode.android.client

import org.json.JSONArray
import org.json.JSONObject

/**
 * What a Move carries (2026-12-03, owner, item 1, options page).
 */
data class MoveOptions(
    /** Copy the chat and leave the original where it is. Off: the original is removed after the copy is checked. */
    val keepOriginal: Boolean = false,
    /** Carry the chat's file attachments into the copy. */
    val attachments: Boolean = true,
    /** Carry the chat's context into the copy: its custom mode, and its GitHub switch. */
    val context: Boolean = true,
)

/**
 * Ids in upstream's format: a prefix, 12 hex characters of time (48 bits, from millis << 12 plus a counter, as the
 * server builds them), then 14 base-62 characters. The copy used to get a 26-character random tail, which is not
 * the server's shape.
 */
object UpstreamIds {
    private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val random = java.security.SecureRandom()

    fun create(prefix: String, timeMs: Long, counter: Long): String {
        val time = ((timeMs shl 12) + counter) and 0xFFFFFFFFFFFFL
        val tail = (1..14).map { ALPHABET[random.nextInt(ALPHABET.length)] }.joinToString("")
        return prefix + String.format("%012x", time) + tail
    }
}

/** The copy of a chat: fresh ids for its messages and parts, and every reference pointed at them. */
object ChatCopy {

    /**
     * Gives every message (`msg_`) and part (`prt_`) a new id, and maps the old session id to [newSession] wherever it
     * is referenced. Two passes: first every own id is assigned (so a reference that appears before its target, in any
     * key order, still resolves), then every string that names a mapped id is rewritten. Rewrites [messages] in place.
     */
    fun renumber(messages: JSONArray, oldSession: String, newSession: String, timeMs: Long = System.currentTimeMillis()) {
        val map = HashMap<String, String>()
        map[oldSession] = newSession
        var counter = 0L
        fun collect(node: Any?) {
            when (node) {
                is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i))
                is JSONObject -> for (key in node.keys().asSequence().toList()) {
                    val v = node.opt(key)
                    if (v is String) {
                        if (key == "id" && (v.startsWith("msg_") || v.startsWith("prt_")) && !map.containsKey(v)) {
                            map[v] = UpstreamIds.create(v.substringBefore('_') + "_", timeMs, counter++)
                        }
                    } else {
                        collect(v)
                    }
                }
                else -> Unit
            }
        }
        fun rewrite(node: Any?) {
            when (node) {
                is JSONArray -> for (i in 0 until node.length()) {
                    val v = node.opt(i)
                    if (v is String) {
                        map[v]?.let { node.put(i, it) }
                    } else {
                        rewrite(v)
                    }
                }
                is JSONObject -> for (key in node.keys().asSequence().toList()) {
                    val v = node.opt(key)
                    if (v is String) {
                        map[v]?.let { node.put(key, it) }
                    } else {
                        rewrite(v)
                    }
                }
                else -> Unit
            }
        }
        collect(messages)
        rewrite(messages)
    }

    /** Drops the file parts (attachments) from every message. The text and the rest of the history stay. */
    fun dropAttachments(messages: JSONArray) {
        for (i in 0 until messages.length()) {
            val message = messages.optJSONObject(i) ?: continue
            for (key in listOf("content", "parts")) {
                val parts = message.optJSONArray(key) ?: continue
                val kept = JSONArray()
                for (j in 0 until parts.length()) {
                    val part = parts.optJSONObject(j)
                    if (part == null || part.optString("type") != "file") kept.put(parts.get(j))
                }
                message.put(key, kept)
            }
        }
    }
}
