package ai.opencode.android.client

/**
 * A restore that would overwrite another chat's file changes, waiting for the user's answer. A fork and its original
 * share one project folder, so a restore in one can overwrite what the other changed. [userMessageID] is the prompt to
 * go back to, or "" for "back to latest".
 */
data class RestoreWarning(val chats: List<String>, val userMessageID: String, val trim: Boolean)

/** Decides which other chats in a folder a restore would overwrite. Pure, so it is tested without a server. */
object RestoreGuard {
    /** One prompt of another chat: when it was sent, and whether its diff has files. */
    data class Prompt(val createdMs: Long, val changesFiles: Boolean)

    data class OtherChat(val name: String, val prompts: List<Prompt>)

    /**
     * A chat's title as one short line for the warning. A chat's title is its first prompt, which can run over several
     * lines, so whitespace is collapsed and the text is cut to [max] characters. A fork's "(fork #N)" suffix is kept.
     */
    fun label(title: String, max: Int = 60): String {
        val one = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        if (one.isEmpty()) return "Untitled chat"
        if (one.length <= max) return one
        val fork = Regex("^(.*) (\\(fork #\\d+\\))$").find(one)
        if (fork != null) {
            val suffix = fork.groupValues[2]
            val base = fork.groupValues[1].take(max - suffix.length - 2).trimEnd()
            return "$base… $suffix"
        }
        return one.take(max - 1).trimEnd() + "…"
    }

    /** The names of the other chats with a prompt sent at or after [sinceMs] that changed files. */
    fun conflicts(sinceMs: Long, others: List<OtherChat>): List<String> =
        others.filter { chat -> chat.prompts.any { it.changesFiles && it.createdMs >= sinceMs } }.map { it.name }
}
