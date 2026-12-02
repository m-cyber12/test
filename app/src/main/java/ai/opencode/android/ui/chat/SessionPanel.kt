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
import ai.opencode.android.ui.common.relativeTimeLabel
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
 * v9.41 (owner item 15): the row's actions moved behind a three-dot menu -
 * Delete and Rename - and the list became its own composable so the chat's
 * hamburger drawer embeds exactly the same rows (one implementation, one look).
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
    pinned: Set<String> = emptySet(),
    onTogglePin: (String) -> Unit = {},
    lockActions: ChatLockActions = NO_CHAT_LOCKS,
    moveActions: ChatMoveActions = NO_CHAT_MOVES,
    draftChats: Set<String> = emptySet(),
    /** 2026-11-30: chats started from a workflow, by session id, get a marker. */
    workflowChats: Map<String, WorkflowChatRef> = emptyMap(),
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().semantics { testTag = listTag },
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 2026-12-01 (item 11): pinned chats first; the rest keep their order.
        items(items = sessions.sortedBy { if (it.id in pinned) 0 else 1 }, key = { it.id }) { session ->
            SessionRow(
                session = session,
                selected = session.id == selectedSession,
                view = transcript.session(session.id),
                now = now,
                onSelect = { onSelect(session.id) },
                onDelete = { onDelete(session.id) },
                onRename = { title -> onRename(session.id, title) },
                workflowName = workflowChats[session.id]?.name,
                pinned = session.id in pinned,
                onTogglePin = { onTogglePin(session.id) },
                locked = session.id in lockActions.locked,
                onSetLock = { pw -> lockActions.onSet(session.id, pw) },
                onRemoveLock = { pw -> lockActions.onRemove(session.id, pw) },
                draftChat = session.id in draftChats,
                modeTarget = moveActions.modeTargetOf(session.id),
                onMoveMode = { target -> moveActions.onMoveMode(session.id, target) },
                projectTargets = moveActions.projectTargetsOf(session.id),
                onMoveToProject = { dir -> moveActions.onMoveToProject(session.id, dir) },
            )
        }
    }
}

@Composable
private fun SessionRow(
    session: OpenCodeApi.SessionInfo,
    selected: Boolean,
    view: Transcript.SessionView?,
    now: Long,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    onRename: (String) -> Unit,
    workflowName: String? = null,
    pinned: Boolean = false,
    onTogglePin: () -> Unit = {},
    locked: Boolean = false,
    onSetLock: (String) -> Unit = {},
    /** 2026-12-01 (item 11): the mode this chat moves to, and the move. */
    draftChat: Boolean = false,
    modeTarget: AppMode? = null,
    onMoveMode: (AppMode) -> Unit = {},
    projectTargets: List<Pair<String, String>> = emptyList(),
    onMoveToProject: (String) -> Unit = {},
    onRemoveLock: (String) -> Boolean = { true },
) {
    val chat = ChatTheme.chat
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
    val updated = relativeTimeLabel(session.updatedAt, now)
    val stateLabel = when {
        waiting > 0 -> stringResource(R.string.sessions_pending)
        busy -> stringResource(R.string.sessions_busy)
        else -> ""
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                testTag = "session_row_${session.id}"
                role = Role.Button
                this.selected = selected
            }
            .clickable(onClick = onSelect),
        color = if (selected) chat.selectedContainer else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (selected) chat.attention else chat.toolBorder),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (workflowName != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = stringResource(R.string.session_workflow_marker, workflowName),
                        tint = chat.attention,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (updated.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.sessions_updated, updated),
                            style = MaterialTheme.typography.labelSmall,
                            color = chat.muted,
                        )
                    }
                }
                if (stateLabel.isNotEmpty()) {
                    StatusPill(
                        text = stateLabel,
                        color = if (waiting > 0) chat.attention else chat.success,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                // v9.41 (owner item 15): one quiet three-dot affordance; Delete
                // and Rename live in the small menu it opens (Delete first, as
                // the owner listed them). The per-action testTags moved INTO the
                // menu items, so every existing driver keeps its anchors.
                if (draftChat) {
                    // 2026-12-01 (item 12): a pencil marks a chat with an unsent draft.
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.chat_draft_marker),
                        tint = chat.muted,
                        modifier = Modifier.size(16.dp).semantics { testTag = "session_draft_${session.id}" },
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Box {
                    // The semantics builder is NOT a composable context - the label
                    // is read here, where composition is.
                    val menuDesc = stringResource(R.string.sessions_actions, title)
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.semantics {
                            testTag = "session_menu_${session.id}"
                            contentDescription = menuDesc
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = null,
                            tint = chat.muted,
                            modifier = Modifier.clearAndSetSemantics { },
                        )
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
                    MaterialTheme(
                        shapes = MaterialTheme.shapes.copy(extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)),
                    ) {
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sessions_action_delete)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = null,
                                        tint = chat.muted,
                                        modifier = Modifier.clearAndSetSemantics { },
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                },
                                modifier = Modifier.semantics {
                                    testTag = "session_delete_${session.id}"
                                    contentDescription = deleteLabel
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(if (locked) R.string.chat_lock_remove else R.string.chat_lock_set)) },
                                onClick = {
                                    menuOpen = false
                                    if (locked) removeLockOpen = true else setLockOpen = true
                                },
                                modifier = Modifier.semantics { testTag = "session_lock_${session.id}" },
                            )
                            if (modeTarget != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (modeTarget == AppMode.CHAT) R.string.chat_move_to_chat else R.string.chat_move_to_agent)) },
                                    onClick = {
                                        menuOpen = false
                                        onMoveMode(modeTarget)
                                    },
                                    modifier = Modifier.semantics { testTag = "session_move_${session.id}" },
                                )
                            }
                            projectTargets.forEach { (name, directory) ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chat_move_to_project, name)) },
                                    onClick = {
                                        menuOpen = false
                                        onMoveToProject(directory)
                                    },
                                    modifier = Modifier.semantics { testTag = "session_move_project_${session.id}" },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(if (pinned) R.string.sessions_action_unpin else R.string.sessions_action_pin)) },
                                onClick = {
                                    menuOpen = false
                                    onTogglePin()
                                },
                                modifier = Modifier.semantics { testTag = "session_pin_${session.id}" },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sessions_action_rename)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = null,
                                        tint = chat.muted,
                                        modifier = Modifier.clearAndSetSemantics { },
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    editing = true
                                },
                                modifier = Modifier.semantics {
                                    testTag = "session_rename_${session.id}"
                                    contentDescription = renameLabel
                                },
                            )
                        }
                    }
                }
            }
            if (session.revertMessageID.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.sessions_reverted, session.revertMessageID),
                    style = MonoSmall,
                    color = chat.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (editing) {
                Spacer(Modifier.height(6.dp))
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
