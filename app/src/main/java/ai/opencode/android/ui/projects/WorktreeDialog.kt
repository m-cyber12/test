package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.github.PullRequest
import ai.opencode.android.projects.ProjectGit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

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
    /** The repository's GitHub pull requests; null when GitHub is not connected or the project has no GitHub origin. */
    val pulls: List<PullRequest>? = null,
    /** Why the pull requests could not be read, or empty. */
    val pullsProblem: String = "",
    /** A local project (no GitHub origin): merging into master is offered. */
    val mergeLocal: Boolean = false,
    /** Changed files per worktree folder (2026-12-17). The main checkout is not in it. */
    val changes: Map<String, Int> = emptyMap(),
    /** The main checkout is on a branch other than master. */
    val mainOffMaster: Boolean = false,
)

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
    noCommits: Boolean,
    /** Why the repository could not be read or committed to, or "". Shown as it is, so it can be reported. */
    problem: String,
    /** The project's own folder. It is the main checkout, shown as "master", and is never offered for removal. */
    rootDirectory: String,
    /** The folder the open chat runs in. Its row is the Active one. */
    activeDirectory: String,
    /** The branches and newest commits to start from. Null while they load or when they cannot be read. */
    refs: ProjectGit.Refs?,
    pulls: List<PullRequest>?,
    pullsProblem: String,
    /** True only with GitHub connected. Without it the pull request section does not appear. */
    showPulls: Boolean,
    onOpenPull: (String) -> Unit,
    /** True for a local project: the main row offers Merge into master. */
    mergeLocal: Boolean,
    mainOffMaster: Boolean,
    /** Moves the main checkout's branch into master (the one-time move). */
    onMerge: () -> Unit,
    /** Changed files per worktree folder (2026-12-17). */
    changes: Map<String, Int>,
    /** The worktree folder waiting for the merge confirmation, or "". */
    mergeFolder: String,
    /** Changed files of [mergeFolder], for the confirmation text. */
    mergeFiles: Int,
    /** Asks to merge a worktree into master: the confirmation opens first. */
    onMergeWorktree: (String) -> Unit,
    onConfirmMerge: (String) -> Unit,
    onDismissMerge: () -> Unit,
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirmForce: (String) -> Unit,
    onDismissForce: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 2026-12-15 (owner): the sheet slides up and fades in. Closing slides it down first, and only then does the
    // caller's action run (a chat opening, or the dialog going away).
    val shown = remember { MutableTransitionState(false) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(Unit) { shown.targetState = true }
    fun close(then: () -> Unit) {
        afterClose = then
        shown.targetState = false
    }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState) {
            val action = afterClose
            afterClose = null
            action?.invoke()
        }
    }
    Dialog(onDismissRequest = { close(onDismiss) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visibleState = shown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(280)) { it / 3 } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
            ) {
                WorktreesSheet(
                    projectName = projectName,
                    entries = entries,
                    activeDirectory = activeDirectory,
                    rootDirectory = rootDirectory,
                    refs = refs,
                    pulls = pulls,
                    pullsProblem = pullsProblem,
                    showPulls = showPulls,
                    onOpenPull = onOpenPull,
                    mergeLocal = mergeLocal,
                    mainOffMaster = mainOffMaster,
                    onMerge = onMerge,
                    changes = changes,
                    onMergeWorktree = onMergeWorktree,
                    busy = busy,
                    noCommits = noCommits,
                    notice = notice,
                    problem = problem,
                    onCreate = onCreate,
                    onChatHere = { folder -> close { onChatHere(folder) } },
                    onRemove = onRemove,
                    onRefresh = onRefresh,
                    onClose = { close(onDismiss) },
                )
            }
        }
    }
    if (mergeFolder.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onDismissMerge,
            title = { Text(stringResource(R.string.worktree_merge_wt_title)) },
            text = { Text(stringResource(R.string.worktree_merge_wt_body, mergeFiles, java.io.File(mergeFolder).name)) },
            confirmButton = {
                TextButton(onClick = { onConfirmMerge(mergeFolder) }) {
                    Text(stringResource(R.string.worktree_merge), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMerge) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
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
