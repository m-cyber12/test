package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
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
)

/** What the user is told when a worktree request fails: the server's message. The force case is read by the caller. */
fun worktreeNoticeOf(t: Throwable): String = when (t) {
    is OpenCodeApi.ApiException -> WorktreeApi.failureOf(t.status, t.body).message
    else -> t.message.orEmpty()
}

/**
 * 1.4 (GIT-01): the worktrees of the open project. [entries] is null while the list loads. Each worktree offers
 * "New chat here" (a chat bound to that folder) and "Remove". Removal asks a second time when the server reports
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
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirmForce: (String) -> Unit,
    onDismissForce: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    var branch by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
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
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Text(
                                File(entry.directory).name.ifEmpty { entry.directory },
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                entry.directory,
                                style = MaterialTheme.typography.bodySmall,
                                color = ChatTheme.chat.muted,
                            )
                            Row {
                                TextButton(
                                    onClick = { onChatHere(entry.directory) },
                                    enabled = !busy,
                                    modifier = Modifier.semantics { testTag = "worktree_chat_$i" },
                                ) { Text(stringResource(R.string.worktree_chat_here)) }
                                if (entry.directory != rootDirectory) {
                                    TextButton(
                                        onClick = { onRemove(entry.directory) },
                                        enabled = !busy,
                                        modifier = Modifier.semantics { testTag = "worktree_remove_$i" },
                                    ) {
                                        Text(stringResource(R.string.worktree_remove), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text(stringResource(R.string.worktree_branch_label)) },
                    singleLine = true,
                    enabled = !busy && !noCommits,
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "worktree_branch" },
                )
                Text(
                    stringResource(R.string.worktree_start_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = ChatTheme.chat.muted,
                )
                TextButton(
                    // The typed text stays after a failed try, so the user can see and fix it.
                    onClick = { onCreate(branch.trim()) },
                    enabled = !busy && !noCommits,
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
