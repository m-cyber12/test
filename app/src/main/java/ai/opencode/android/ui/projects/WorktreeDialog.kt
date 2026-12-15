package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File

/** One load of the worktree list: the server's project id, its worktrees, and what the dialog needs to know about the project. */
data class WorktreeLoad(
    val projectID: String,
    val entries: List<WorktreeApi.Entry>,
    /** Null when the repository could not be read; [problem] then says why. */
    val hasCommits: Boolean?,
    val rootDirectory: String,
    /** The reason the repository could not be read or committed to, or "". */
    val problem: String = "",
    /** The branches and newest commits to start from; null when they cannot be read. */
    val refs: ProjectGit.Refs? = null,
)

/**
 * A dropdown field for the Create section. [valueText] null shows [placeholder] in the muted colour.
 * 2026-12-15 (owner): dropdowns, so one branch and one commit can both be chosen.
 */
@Composable
private fun PickerField(
    label: String,
    valueText: String?,
    placeholder: String,
    enabled: Boolean,
    tag: String,
    options: List<Pair<String, String>>,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    // 2026-12-15 (owner): the menu is exactly as wide as the field it opens from.
    val density = LocalDensity.current
    var fieldWidth by remember { mutableStateOf(0.dp) }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = ChatTheme.chat.muted)
        Box(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (enabled) 1f else 0.5f)
                    .onGloballyPositioned { fieldWidth = (it.size.width / density.density).dp }
                    .clip(RoundedCornerShape(10.dp))
                    .background(sheetSurface())
                    .border(1.dp, ChatTheme.chat.muted.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled) { open = true }
                    .semantics { testTag = tag }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    valueText ?: placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (valueText == null) ChatTheme.chat.muted else Color.Unspecified,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = ChatTheme.chat.muted,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                modifier = Modifier.width(fieldWidth),
            ) {
                options.forEach { (id, text) ->
                    DropdownMenuItem(
                        text = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        onClick = {
                            open = false
                            onPick(id)
                        },
                    )
                }
            }
        }
    }
}

/** What the user is told when a worktree request fails: the server's message. The force case is read by the caller. */
fun worktreeNoticeOf(t: Throwable): String = when (t) {
    is OpenCodeApi.ApiException -> WorktreeApi.failureOf(t.status, t.body).message
    else -> t.message.orEmpty()
}

/**
 * 1.4 (GIT-01): the worktrees of the open project. [entries] is null while the list loads. Each worktree offers
 * continues the chat on it, and "Remove" sits beside it. Removal asks a second time when the server reports
 * uncommitted work; nothing is forced without that answer.
 */
@Composable
fun WorktreeDialog(
    projectName: String,
    entries: List<WorktreeApi.Entry>?,
    notice: String,
    busy: Boolean,
    forceFolder: String,
    /** The project's repository has no commit yet, so there is nothing to start a worktree from. */
    noCommits: Boolean,
    /** Why the repository could not be read or committed to, or "". Shown as it is, so it can be reported. */
    problem: String,
    /** The project's own folder. It is the main checkout, never offered for removal. */
    rootDirectory: String,
    /** The folder the open chat runs in. Its row is marked Active. */
    activeDirectory: String,
    /** The branches and newest commits to start from. Null while they load or when they cannot be read. */
    refs: ProjectGit.Refs?,
    /** False while the server starts: the pickers stay shut and Create is faded. */
    serverReady: Boolean,
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirmForce: (String) -> Unit,
    onDismissForce: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    /** The branch to start from, required before Create: "" is the current commit, null is not chosen yet. */
    var branch by remember { mutableStateOf<String?>(null) }
    /** The commit to start from: "" is the latest commit of the chosen branch. */
    var commit by remember { mutableStateOf("") }
    // Ready = the server is healthy and this project's worktree list has loaded. Until then the pickers stay shut
    // and Create is faded.
    val ready = serverReady && !busy && entries != null
    AlertDialog(
        onDismissRequest = onDismiss,
        // 2026-12-15 (owner: the whole page, not a part): the model selector's colour.
        containerColor = sheetSurface(),
        title = { Text(stringResource(R.string.worktree_title, projectName)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (noCommits) {
                    Text(
                        stringResource(R.string.worktree_no_commits),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (problem.isNotEmpty()) {
                    Text(
                        stringResource(R.string.worktree_repo_problem, problem),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                when {
                    entries == null -> Text(
                        stringResource(R.string.worktree_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = ChatTheme.chat.muted,
                    )
                    entries.isEmpty() -> Text(
                        stringResource(R.string.worktree_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = ChatTheme.chat.muted,
                    )
                    else -> entries.forEachIndexed { i, entry ->
                        // 2026-12-14 (owner): a row like the drawer's chat list. Tapping it continues on that folder.
                        // The folder the open chat runs in is marked Active; its Remove is off, so the chat keeps its folder.
                        val active = entry.directory == activeDirectory
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) ChatTheme.chat.toolContainer else Color.Transparent)
                                .clickable(enabled = !busy) { onChatHere(entry.directory) }
                                .semantics {
                                    testTag = "worktree_chat_$i"
                                    selected = active
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        File(entry.directory).name.ifEmpty { entry.directory },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (active) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.worktree_active),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChatTheme.chat.muted,
                                        )
                                    }
                                }
                                Text(
                                    entry.directory,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChatTheme.chat.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (entry.directory != rootDirectory) {
                                IconButton(
                                    onClick = { onRemove(entry.directory) },
                                    enabled = !busy && !active,
                                    modifier = Modifier.semantics { testTag = "worktree_remove_$i" },
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_chat_menu_delete),
                                        contentDescription = stringResource(R.string.worktree_remove),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                // 2026-12-15 (owner): the Create section has the model selector's colour. The commit list follows the branch.
                val commitOptions = branch?.let { b -> if (b.isEmpty()) refs?.commits else refs?.commitsByBranch?.get(b) }
                    .orEmpty()
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, ChatTheme.chat.muted.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        stringResource(R.string.worktree_create_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    PickerField(
                        label = stringResource(R.string.worktree_branches),
                        valueText = branch?.let { b -> if (b.isEmpty()) stringResource(R.string.worktree_from_current) else b },
                        placeholder = stringResource(R.string.worktree_pick_branch),
                        enabled = ready && !noCommits,
                        tag = "worktree_branch_pick",
                        options = listOf("" to stringResource(R.string.worktree_from_current)) +
                            (refs?.branches.orEmpty()).map { it to it },
                        onPick = { picked ->
                            branch = picked
                            commit = ""
                        },
                    )
                    PickerField(
                        label = stringResource(R.string.worktree_commits),
                        valueText = if (commit.isEmpty()) {
                            stringResource(R.string.worktree_tip)
                        } else {
                            commitOptions.firstOrNull { it.id == commit }
                                ?.let { "${it.id.take(7)}  ${it.subject}" } ?: commit.take(7)
                        },
                        placeholder = stringResource(R.string.worktree_tip),
                        enabled = ready && !noCommits && branch != null,
                        tag = "worktree_commit_pick",
                        options = listOf("" to stringResource(R.string.worktree_tip)) +
                            commitOptions.map { it.id to "${it.id.take(7)}  ${it.subject}" },
                        onPick = { commit = it },
                    )
                }
                TextButton(
                    // The chosen start point stays after a failed try, so the user can see and change it.
                    onClick = { onCreate(if (commit.isNotEmpty()) commit else branch.orEmpty()) },
                    enabled = ready && !noCommits && branch != null,
                    modifier = Modifier
                        .alpha(if (ready) 1f else 0.38f)
                        .semantics { testTag = "worktree_create" },
                ) { Text(stringResource(R.string.worktree_create)) }
                if (notice.isNotEmpty()) {
                    Text(
                        notice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    // Git's "invalid reference" means the start point it was given does not exist.
                    if (notice.contains("invalid reference", ignoreCase = true)) {
                        Text(
                            stringResource(R.string.worktree_invalid_start),
                            style = MaterialTheme.typography.bodySmall,
                            color = ChatTheme.chat.muted,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onRefresh, enabled = !busy) { Text(stringResource(R.string.worktree_refresh)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.worktree_close)) }
        },
    )
    if (forceFolder.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissForce,
            title = { Text(stringResource(R.string.worktree_force_title)) },
            text = { Text(stringResource(R.string.worktree_force_body)) },
            confirmButton = {
                TextButton(onClick = { onConfirmForce(forceFolder) }) {
                    Text(stringResource(R.string.worktree_force_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissForce) { Text(stringResource(R.string.worktree_close)) }
            },
        )
    }
}
