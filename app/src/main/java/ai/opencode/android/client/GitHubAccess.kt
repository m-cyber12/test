package ai.opencode.android.client

/**
 * 2026-12-01 (owner, item 6): GitHub as a Plan/Build option, per chat, temporary (memory only, reset when the
 * app restarts). The owner granted all access: the connected GitHub account's token is already in the runtime
 * environment (RuntimeEnv, only while connected), so this block only tells the model it may use it.
 *
 * The block travels inside the prompt text, like the workflow rules, and is stripped from the chat view
 * ([Transcript] strips it with the workflow blocks).
 */
object GitHubAccess {
    const val OPEN = "<github-access>"
    const val CLOSE = "</github-access>"

    /** The whole block, with the blank line after it. */
    val block = Regex("(?s)<github-access>.*?</github-access>\\s*")

    const val NOTE = "GitHub access is on for this chat. You may use the connected GitHub account for this chat, " +
        "as the user asks: read and change the repository, commit, push, and open or update pull requests and " +
        "issues. Use git against GitHub with the account's token, which is already in your environment. " +
        "If no token is present, say so instead of guessing."

    /** The prompt as sent: the access block in front, any earlier block removed first. */
    fun withAccess(text: String): String = "$OPEN\n$NOTE\n$CLOSE\n\n${text.replace(block, "").trim()}"
}
