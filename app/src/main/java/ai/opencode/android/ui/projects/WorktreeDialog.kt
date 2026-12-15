package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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

/** A start point the user can pick. The picked one gets the Active look: a rounded fill. */
@Composable
private fun StartRow(
    label: String,
    detail: String,
    isSelected: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) ChatTheme.chat.toolContainer else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                testTag = tag
                selected = isSelected
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (detail.isNotEmpty()) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = ChatTheme.chat.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirmForce: (String) -> Unit,
    onDismissForce: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    /** The start point the user picked, required before Create: "" is the current commit, else a branch or commit id. */
    var picked by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // 2026-12-15 (owner): the same surface colour as the model selector.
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
                // 2026-12-15 (owner): the app lists the branches and commits; the user picks the one to start from.
                Text(
                    stringResource(R.string.worktree_create_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                StartRow(
                    label = stringResource(R.string.worktree_from_current),
                    detail = "",
                    isSelected = picked == "",
                    enabled = !busy && !noCommits,
                    tag = "worktree_ref_current",
                    onClick = { picked = "" },
                )
                refs?.branches?.takeIf { it.isNotEmpty() }?.let { branches ->
                    Text(
                        stringResource(R.string.worktree_branches),
                        style = MaterialTheme.typography.labelSmall,
                        color = ChatTheme.chat.muted,
                    )
                    branches.forEachIndexed { i, name ->
                        StartRow(
                            label = name,
                            detail = "",
                            isSelected = picked == name,
                            enabled = !busy && !noCommits,
                            tag = "worktree_ref_branch_$i",
                            onClick = { picked = name },
                        )
                    }
                }
                refs?.commits?.takeIf { it.isNotEmpty() }?.let { commits ->
                    Text(
                        stringResource(R.string.worktree_commits),
                        style = MaterialTheme.typography.labelSmall,
                        color = ChatTheme.chat.muted,
                    )
                    commits.forEachIndexed { i, commit ->
                        StartRow(
                            label = commit.subject.ifEmpty { commit.id.take(7) },
                            detail = commit.id.take(7),
                            isSelected = picked == commit.id,
                            enabled = !busy && !noCommits,
                            tag = "worktree_ref_commit_$i",
                            onClick = { picked = commit.id },
                        )
                    }
                }
                Text(
                    stringResource(R.string.worktree_start_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = ChatTheme.chat.muted,
                )
                TextButton(
                    // The picked start point stays after a failed try, so the user can see and change it.
                    onClick = { picked?.let(onCreate) },
                    enabled = !busy && !noCommits && picked != null,
                    modifier = Modifier.semantics { testTag = "worktree_create" },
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
