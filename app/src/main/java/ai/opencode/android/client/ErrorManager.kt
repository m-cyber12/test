package ai.opencode.android.client

import java.security.MessageDigest

/** The colour of a notice bubble: what kind of message it is. */
enum class NoticeTone {
    /** Plain information: nothing failed and nothing is pending. */
    INFO,

    /** Something finished as asked (green). */
    SUCCESS,

    /** A restore or fork is still running (yellow). It stays until the work ends. */
    PROGRESS,

    /** Something did not work (red). */
    ERROR,
}

/**
 * 2026-12-12 (owner: "we shouldn't show that huge and difficult error to user").
 *
 * The one place that turns a failed call into what the user sees. The full error text (scrubbed of account data) goes to
 * the runtime log under a reference, and the screen gets one short line plus that reference, so a report can name it.
 *
 * Pure Kotlin: no Android types, so it is covered by JVM tests.
 */
object ErrorManager {

    /** What the screen shows, and the reference the full text was logged under. */
    data class Reported(val text: String, val ref: String)

    /**
     * Logs [t] under [what] (the internal step name, e.g. "revert") and returns the short text. [log] receives the area
     * and the full line; it may be null (no log is kept).
     */
    fun report(what: String, t: Throwable, log: ((String, String) -> Unit)? = null): Reported {
        val raw = AccountRedaction.scrub(t.message ?: t.javaClass.simpleName).take(2000)
        val ref = reference(what, raw)
        log?.invoke("error", "$ref $what: $raw")
        return Reported(text = shortText(what, t), ref = ref)
    }

    /** The short line for the user, without any server text. */
    fun shortText(what: String, t: Throwable): String {
        val status = (t as? OpenCodeApi.ApiException)?.status ?: -1
        val headline = headline(what)
        val hint = when {
            status == -1 -> "The agent did not answer."
            status >= 500 -> "The agent failed on the server."
            status in 400..499 -> "The agent refused the request."
            else -> ""
        }
        val ref = reference(what, AccountRedaction.scrub(t.message ?: t.javaClass.simpleName).take(2000))
        return listOf(headline, hint, "Try again. (ref $ref)").filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** A short human name for each internal step. Unknown steps get a plain fallback, never the raw step name. */
    fun headline(what: String): String = when {
        what == "revert" -> "Restore did not finish."
        what == "unrevert" -> "Back to latest did not finish."
        what == "fork" -> "Fork did not finish."
        what == "prompt_async" -> "Your message was not sent."
        what == "shell" -> "The command did not run."
        what == "abort" -> "Stop did not work."
        what == "sessions" -> "Chats did not load."
        what == "messages" -> "Messages did not load."
        what == "permission reply" || what == "question reply" || what == "question reject" -> "The answer was not sent."
        what.startsWith("mcp") -> "The MCP server did not respond."
        what.startsWith("activate key") -> "The key was not switched."
        what.startsWith("move chat") -> "The chat was not moved."
        else -> "Something did not work."
    }

    /** `err_` and 8 hex digits, from the step and the text, so the same failure keeps the same reference. */
    fun reference(what: String, raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$what\n$raw".toByteArray(Charsets.UTF_8))
        return "err_" + digest.take(4).joinToString("") { "%02x".format(it) }
    }
}
