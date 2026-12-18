package ai.opencode.android.ui.chat

import ai.opencode.android.client.ChatMoveActions
import ai.opencode.android.client.NO_CHAT_LOCKS
import ai.opencode.android.client.NO_CHAT_MOVES
import ai.opencode.android.client.ChatLockActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.AlertDialog
import ai.opencode.android.client.AppMode
import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.Transcript
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.common.EmptyState
import ai.opencode.android.ui.common.StatusPill
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.opencode.android.workflow.WorkflowChatRef
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.runtime.remember

/**
 * The conversation list: switching, starting, renaming and deleting sessions.
 *
 * Sessions are upstream objects (`GET /session`): the id, the title the server
 * generated or the user set, its directory and its own timestamps. Nothing here is
 * a client-side notion of a conversation, and the list is a real [LazyColumn] with
 * stable keys because a heavy user accumulates hundreds of them.
 *
 * v9.41 (owner item 15): the row's actions moved into a menu, and the list
 * became its own composable so the chat's hamburger drawer embeds exactly the
 * same rows (one implementation, one look). 2026-12-12 (owner): the menu opens
 * on long-press only; there is no three-dot button.
 */
@Composable
fun SessionPanel(
    sessions: List<OpenCodeApi.SessionInfo>,
    selectedSession: String,
    transcript: Transcript.Snapshot,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
    onNew: () -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
    /** 2026-11-20 (owner): the list has not come back yet - a spinner, not an empty state. */
    loading: Boolean = false,
    /** 2026-11-30: New offers Conversation or Workflow. */
    onNewWorkflow: () -> Unit = {},
    onNewIncognito: () -> Unit = {},
    workflowChats: Map<String, WorkflowChatRef> = emptyMap(),
    /** 2026-12-01: New follows the mode (Agent: a chat; Chat: a two-option menu; Workflow: Discovery). */
    appMode: AppMode = AppMode.AGENT,
    /** 2026-12-01 (item 11): pinned chat ids, and the toggle. */
    pinned: Set<String> = emptySet(),
    onTogglePin: (String) -> Unit = {},
    /** 2026-12-01 (item 11): the lock state and actions of the chats. */
    lockActions: ChatLockActions = NO_CHAT_LOCKS,
    moveActions: ChatMoveActions = NO_CHAT_MOVES,
    /** 2026-12-01 (item 12): chats with an unsent draft. */
    draftChats: Set<String> = emptySet(),
) {
    val newLabel = stringResource(R.string.sessions_new)
    var newMenuOpen by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxSize().semantics { testTag = "sessions_screen" }) {
        AppTopBar(
            title = stringResource(R.string.sessions_title),
            subtitle = stringResource(R.string.sessions_count, sessions.size),
            onBack = onBack,
            actions = {
                Box {
                    IconButton(
                        onClick = {
                            if (appMode == AppMode.CHAT) {
                                newMenuOpen = true
                            } else if (appMode == AppMode.WORKFLOW) {
                                onNewWorkflow()
                            } else {
                                onNew()
                            }
                        },
                        modifier = Modifier.semantics { testTag = "session_new" },
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = newLabel)
                    }
                    NewChatMenu(
                        expanded = newMenuOpen,
                        onDismiss = { newMenuOpen = false },
                        onConversation = {
                            newMenuOpen = false
                            onNew()
                        },
                        onIncognito = {
                            newMenuOpen = false
                            onNewIncognito()
                        },
                    )
                }
            },
        )
        Text(
            text = stringResource(R.string.sessions_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = ChatTheme.chat.muted,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )
        if (loading && sessions.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics { testTag = "sessions_loading" },
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.drawer_sessions_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = ChatTheme.chat.muted,
                )
            }
        } else if (sessions.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.sessions_empty_title),
                body = stringResource(R.string.sessions_empty_body),
            )
        } else {
            SessionList(
                sessions = sessions,
                workflowChats = workflowChats,
                selectedSession = selectedSession,
                transcript = transcript,
                now = now,
                onSelect = onSelect,
                onDelete = onDelete,
                onRename = onRename,
                listTag = "session_list",
                pinned = pinned,
                onTogglePin = onTogglePin,
                lockActions = lockActions,
                moveActions = moveActions,
                draftChats = draftChats,
            )
        }
    }
}

/**
 * The bare scrollable list of [SessionRow]s, shared by the full panel and the
 * chat's side drawer. [listTag] keeps the panel's gate contract ("session_list")
 * while the drawer stays under its own tag.
 */
@Composable
fun SessionList(
    sessions: List<OpenCodeApi.SessionInfo>,
    selectedSession: String,
    transcript: Transcript.Snapshot,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
    listTag: String = "session_list",
    /** 2026-12-12 (owner): space the list leaves at its bottom, for things that float over it. */
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    pinned: Set<String> = emptySet(),
    onTogglePin: (String) -> Unit = {},
    lockActions: ChatLockActions = NO_CHAT_LOCKS,
    moveActions: ChatMoveActions = NO_CHAT_MOVES,
    draftChats: Set<String> = emptySet(),
    /** 2026-11-30: chats started from a workflow, by session id, get a marker. */
    workflowChats: Map<String, WorkflowChatRef> = emptyMap(),
) {
    // 2026-12-12 (owner): date groups - Pinned, Recently, Yesterday, Previous 7 days, Older.
    val rows = remember(sessions, pinned, now) { chatRows(sessions, pinned, now) }
    LazyColumn(
        modifier = modifier.fillMaxSize().semantics { testTag = listTag },
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp + bottomInset),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(items = rows, key = { row -> if (row is ChatGroup) "group_${row.name}" else (row as OpenCodeApi.SessionInfo).id }) { row ->
            if (row is ChatGroup) {
                ChatGroupHead(row)
            } else {
            val session = row as OpenCodeApi.SessionInfo
            SessionRow(
                session = session,
                selected = session.id == selectedSession,
                view = transcript.session(session.id),
                now = now,
                onSelect = { onSelect(session.id) },
                onDelete = { onDelete(session.id) },
                onRename = { title -> onRename(session.id, title) },
                pinned = session.id in pinned,
                onTogglePin = { onTogglePin(session.id) },
                locked = session.id in lockActions.locked,
                onSetLock = { pw -> lockActions.onSet(session.id, pw) },
                onRemoveLock = { pw -> lockActions.onRemove(session.id, pw) },
                draftChat = session.id in draftChats,
                // 2026-12-03 (owner, item 1): one "Move" item; it opens the Move page for the destination and options.
                canMove = moveActions.modeTargetOf(session.id) != null || moveActions.projectTargetsOf(session.id).isNotEmpty(),
                onOpenMove = { moveActions.onOpenMove(session.id) },
            )
            }
        }
    }
}

/** The groups of the chat list, in the order they show. */
private enum class ChatGroup { PINNED, RECENT, YESTERDAY, WEEK, OLDER }

/**
 * The list in order: each non-empty group's heading, then its chats (in the order they came). Pinned chats
 * come first; the rest group by when they last changed, in local time.
 */
private fun chatRows(sessions: List<OpenCodeApi.SessionInfo>, pinned: Set<String>, now: Long): List<Any> {
    val cal = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }
    val todayStart = cal.timeInMillis
    cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
    val yesterdayStart = cal.timeInMillis
    cal.add(java.util.Calendar.DAY_OF_YEAR, -6)
    val weekStart = cal.timeInMillis
    val byGroup = sessions.groupBy { s ->
        when {
            s.id in pinned -> ChatGroup.PINNED
            s.updatedAt >= todayStart -> ChatGroup.RECENT
            s.updatedAt >= yesterdayStart -> ChatGroup.YESTERDAY
            s.updatedAt >= weekStart -> ChatGroup.WEEK
            else -> ChatGroup.OLDER
        }
    }
    val rows = ArrayList<Any>()
    for (g in ChatGroup.values()) {
        val list = byGroup[g].orEmpty()
        if (list.isEmpty()) continue
        rows.add(g)
        rows.addAll(list)
    }
    return rows
}

/** A group heading in the chat list. */
@Composable
private fun ChatGroupHead(group: ChatGroup) {
    val label = stringResource(
        when (group) {
            ChatGroup.PINNED -> R.string.chat_group_pinned
            ChatGroup.RECENT -> R.string.chat_group_recent
            ChatGroup.YESTERDAY -> R.string.chat_group_yesterday
            ChatGroup.WEEK -> R.string.chat_group_week
            ChatGroup.OLDER -> R.string.chat_group_older
        },
    )
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = ChatTheme.chat.muted,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
    )
}

/** The chat menu: the design's narrow panel. */
private val ChatMenuWidth = 124.dp

/**
 * One chat in the list: a borderless row. The open chat has a gold bar on its left edge. A long press opens
 * the chat menu (2026-12-12, owner); the pencil marks a chat with an unsent draft and stays in its own slot,
 * so a long title never pushes it out of sight.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    session: OpenCodeApi.SessionInfo,
    selected: Boolean,
    view: Transcript.SessionView?,
    now: Long,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    pinned: Boolean = false,
    onTogglePin: () -> Unit = {},
    locked: Boolean = false,
    onSetLock: (String) -> Unit = {},
    /** 2026-12-01 (item 11): the mode this chat moves to, and the move. */
    draftChat: Boolean = false,
    canMove: Boolean = false,
    onOpenMove: () -> Unit = {},
    onRemoveLock: (String) -> Boolean = { true },
) {
    val chat = ChatTheme.chat
    val gold = MaterialTheme.colorScheme.primary
    var setLockOpen by rememberSaveable(session.id) { mutableStateOf(false) }
    var removeLockOpen by rememberSaveable(session.id) { mutableStateOf(false) }
    var editing by rememberSaveable(session.id) { mutableStateOf(false) }
    var menuOpen by rememberSaveable(session.id) { mutableStateOf(false) }
    var draft by rememberSaveable(session.id) { mutableStateOf(session.title) }
    val title = session.title.ifBlank { stringResource(R.string.sessions_untitled) }
    val deleteLabel = stringResource(R.string.sessions_delete, title)
    val renameLabel = stringResource(R.string.sessions_rename, title)
    val busy = view?.busy == true
    val waiting = (view?.pending?.size ?: 0) + (view?.questions?.size ?: 0)
    val stateLabel = when {
        waiting > 0 -> stringResource(R.string.sessions_pending)
        busy -> stringResource(R.string.sessions_busy)
        else -> ""
    }

    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) chat.selectedContainer else Color.Transparent)
                    .drawBehind {
                        if (selected) drawRect(color = gold, size = Size(3.dp.toPx(), size.height))
                    }
                    .combinedClickable(onClick = onSelect, onLongClick = { menuOpen = true })
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics {
                        testTag = "session_row_${session.id}"
                        role = Role.Button
                        this.selected = selected
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (stateLabel.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    StatusPill(
                        text = stateLabel,
                        color = if (waiting > 0) chat.attention else chat.success,
                    )
                }
                if (draftChat) {
                    // 2026-12-01 (item 12): a pencil marks a chat with an unsent draft. Fixed slot, always shown.
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.chat_draft_marker),
                        tint = gold,
                        modifier = Modifier.size(16.dp).semantics { testTag = "session_draft_${session.id}" },
                    )
                }
            }
            if (setLockOpen) {
                SetLockDialog(
                    onDismiss = { setLockOpen = false },
                    onConfirm = { pw ->
                        onSetLock(pw)
                        setLockOpen = false
                    },
                )
            }
            if (removeLockOpen) {
                RemoveLockDialog(
                    onDismiss = { removeLockOpen = false },
                    onConfirm = { pw ->
                        val ok = onRemoveLock(pw)
                        if (ok) removeLockOpen = false
                        ok
                    },
                )
            }
            // The menu hangs off the row, which is its anchor. Order and icons follow the design.
            MaterialTheme(
                shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp)),
            ) {
                // Right-aligned under the row, as in the design.
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.width(ChatMenuWidth).semantics { testTag = "session_menu_${session.id}" },
                    offset = DpOffset(maxWidth - ChatMenuWidth, 0.dp),
                ) {
                    ChatMenuItem(
                        text = stringResource(if (pinned) R.string.sessions_action_unpin else R.string.sessions_action_pin),
                        icon = R.drawable.ic_chat_menu_pin,
                        tag = "session_pin_${session.id}",
                        onClick = {
                            menuOpen = false
                            onTogglePin()
                        },
                    )
                    ChatMenuItem(
                        text = stringResource(R.string.sessions_action_rename),
                        icon = R.drawable.ic_chat_menu_edit,
                        tag = "session_rename_${session.id}",
                        description = renameLabel,
                        onClick = {
                            menuOpen = false
                            editing = true
                        },
                    )
                    if (canMove) {
                        ChatMenuItem(
                            text = stringResource(R.string.chat_move),
                            icon = R.drawable.ic_chat_menu_folder,
                            tag = "session_move_${session.id}",
                            onClick = {
                                menuOpen = false
                                onOpenMove()
                            },
                        )
                    }
                    ChatMenuItem(
                        text = stringResource(if (locked) R.string.chat_lock_remove else R.string.chat_lock_set),
                        icon = R.drawable.ic_chat_menu_lock,
                        tag = "session_lock_${session.id}",
                        onClick = {
                            menuOpen = false
                            if (locked) removeLockOpen = true else setLockOpen = true
                        },
                    )
                    HorizontalDivider(color = chat.toolBorder, modifier = Modifier.padding(vertical = 4.dp))
                    ChatMenuItem(
                        text = stringResource(R.string.sessions_action_delete),
                        icon = R.drawable.ic_chat_menu_delete,
                        tag = "session_delete_${session.id}",
                        description = deleteLabel,
                        color = MaterialTheme.colorScheme.error,
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
        if (editing) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(stringResource(R.string.sessions_rename_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            onRename(draft)
                            editing = false
                        },
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(stringResource(R.string.sessions_rename_save), textAlign = TextAlign.Center)
                    }
                    TextButton(onClick = { editing = false }, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text(stringResource(R.string.action_cancel), textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** One item of the chat menu: an outline icon and its label. */
@Composable
internal fun ChatMenuItem(
    text: String,
    icon: Int,
    tag: String,
    description: String? = null,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(text, color = color, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        },
        onClick = onClick,
        modifier = Modifier.semantics {
            testTag = tag
            if (description != null) contentDescription = description
        },
    )
}

/** 2026-12-01 (item 11): set a chat's password. The two entries must match. */
@Composable
private fun SetLockDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_lock_set_title)) },
        text = {
            Column {
                Text(stringResource(R.string.chat_lock_set_body), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = first,
                    onValueChange = { first = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.chat_lock_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.semantics { testTag = "chat_lock_new" },
                )
                OutlinedTextField(
                    value = again,
                    onValueChange = { again = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.chat_lock_password_again)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.semantics { testTag = "chat_lock_again" },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(first) },
                enabled = first.isNotEmpty() && first == again,
                modifier = Modifier.semantics { testTag = "chat_lock_confirm" },
            ) { Text(stringResource(R.string.chat_lock_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_lock_cancel)) } },
    )
}

/** 2026-12-01 (item 11): remove a chat's lock. The current password must match. */
@Composable
private fun RemoveLockDialog(onDismiss: () -> Unit, onConfirm: (String) -> Boolean) {
    var password by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_lock_remove_title)) },
        text = {
            Column {
                Text(stringResource(R.string.chat_lock_remove_body), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        wrong = false
                    },
                    singleLine = true,
                    isError = wrong,
                    label = { Text(stringResource(R.string.chat_lock_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.semantics { testTag = "chat_lock_current" },
                )
                if (wrong) {
                    Text(
                        stringResource(R.string.chat_lock_wrong),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (!onConfirm(password)) wrong = true },
                enabled = password.isNotEmpty(),
                modifier = Modifier.semantics { testTag = "chat_lock_confirm" },
            ) { Text(stringResource(R.string.chat_lock_remove)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_lock_cancel)) } },
    )
}
