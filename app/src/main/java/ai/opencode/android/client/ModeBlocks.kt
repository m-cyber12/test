package ai.opencode.android.client

/**
 * Slice 5 (2026-12-02): text the app puts in front of a prompt for a Chat conversation or for a custom mode. Like
 * the GitHub block, it travels inside the prompt and is stripped from the chat view by
 * [ai.opencode.android.workflow.WorkflowAgents.stripBlocks].
 *
 * Why a prompt block and not an agent setting: in OpenCode 2.2.5 an agent's `system` replaces the default coding
 * prompt, and the environment brief is appended to every session through the global `instructions`. A per-agent
 * `system` therefore cannot remove the brief from Chat without rewriting Agent's own prompt. The block tells the
 * model which kind of conversation it is in instead.
 */
object ModeBlocks {
    const val CHAT_OPEN = "<chat-rules>"
    const val CHAT_CLOSE = "</chat-rules>"
    const val MODE_OPEN = "<mode-instructions>"
    const val MODE_CLOSE = "</mode-instructions>"

    const val CHAT_NOTE = "This is a Chat conversation, not an Agent session. Answer as a helpful assistant in plain text. " +
        "Do not run tools, change files, or start work on the device unless the user asks for it. " +
        "The environment notes in your context describe the Agent setup; ignore them here unless the user asks about the device."

    const val SENIOR_NOTE = "Work like a senior software engineer: plan before you change code, find the cause before " +
        "you fix it, reproduce a failure before you debug it, make the smallest correct change, and check the result " +
        "with a test or a run before you report it."

    private val chatBlock = Regex("(?s)<chat-rules>.*?</chat-rules>\\s*")
    private val modeBlock = Regex("(?s)<mode-instructions>.*?</mode-instructions>\\s*")

    /** The text with every mode block removed. */
    fun strip(text: String): String = text.replace(chatBlock, "").replace(modeBlock, "")

    /** The prompt for a Chat conversation: the Chat rules in front. */
    fun chat(text: String): String = "$CHAT_OPEN\n$CHAT_NOTE\n$CHAT_CLOSE\n\n${strip(text)}"

    /**
     * The prompt for a custom mode: its instructions, and the senior-engineer rules when switched on. With nothing
     * to add, the text is returned without a block.
     */
    fun mode(text: String, instructions: String, seniorEngineer: Boolean): String {
        val trimmed = instructions.trim()
        val parts = listOfNotNull(
            if (seniorEngineer) SENIOR_NOTE else null,
            trimmed.takeIf { it.isNotEmpty() },
        )
        if (parts.isEmpty()) return strip(text)
        return "$MODE_OPEN\n${parts.joinToString("\n")}\n$MODE_CLOSE\n\n${strip(text)}"
    }
}
