package ai.opencode.android.client

/**
 * 2026-12-01 (item 11): what the chat menu may do with a chat's position. The defaults move nothing, so callers
 * that do not offer moves need not pass it.
 * 2026-12-03 (owner, item 1): "Move" opens a dedicated page that picks the destination and the options.
 */
data class ChatMoveActions(
    /** The mode a chat moves to (Chat <-> Agent), or null when it cannot move (Workflow, running, locked). */
    val modeTargetOf: (String) -> AppMode?,
    val onMoveMode: (String, AppMode, MoveOptions) -> Unit,
    /** The other projects an Agent chat can move to, as (name, directory). Empty for Chat and Workflow chats. */
    val projectTargetsOf: (String) -> List<Pair<String, String>>,
    val onMoveToProject: (String, String, MoveOptions) -> Unit,
    /** Opens the Move page for a chat. */
    val onOpenMove: (String) -> Unit = {},
)

val NO_CHAT_MOVES = ChatMoveActions(
    modeTargetOf = { null },
    onMoveMode = { _, _, _ -> },
    projectTargetsOf = { emptyList() },
    onMoveToProject = { _, _, _ -> },
    onOpenMove = {},
)
