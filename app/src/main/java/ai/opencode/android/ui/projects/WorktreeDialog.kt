package ai.opencode.android.ui.projects

import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import ai.opencode.android.R
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.github.PullRequest
import ai.opencode.android.github.RemoteListing
import ai.opencode.android.projects.ProjectGit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ai.opencode.android.client.NoticeTone
import ai.opencode.android.ui.notice.SheetBubbles
import androidx.compose.ui.res.stringResource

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
    /** A local project (no GitHub origin): its pull requests are kept on the phone. */
    val local: Boolean = false,
    /** A GitHub project: its sheet has the Local and Remote tabs (2026-12-24, owner). */
    val githubProject: Boolean = false,
    /** The repository's branches for the Remote tab; null when they are not read. */
    val remote: RemoteListing? = null,
    /** Why the branches could not be read, or "". */
    val remoteProblem: String = "",
    /** The repository the branches and pull requests come from, or "". */
    val remoteRepo: String = "",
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
    /** The tone of [notice]: green when it worked, grey for a kept branch, red for a failure. */
    noticeTone: NoticeTone = NoticeTone.ERROR,
    /** The work in progress shown as a loading bubble (2026-12-21), or "". */
    progress: String,
    busy: Boolean,
    /** The list is being read again (the refresh spin). */
    refreshing: Boolean = false,
    /** Counts successful creates. */
    createdCount: Int = 0,
    forceFolder: String,
    noCommits: Boolean,
    /** Why the repository could not be read or committed to, or "". Shown as it is, so it can be reported. */
    problem: String,
    /** The project's own folder. It is the main checkout, shown by its branch name, and is never offered for removal. */
    rootDirectory: String,
    /** The folder the open chat runs in. Its row is the Active one. */
    activeDirectory: String,
    /** The branches and newest commits to start from. Null while they load or when they cannot be read. */
    refs: ProjectGit.Refs?,
    /** Opens the pull requests sheet (2026-12-18). */
    onOpenPulls: (remote: Boolean) -> Unit,
    /** Opens a worktree's details (2026-12-19). */
    onDetails: (String) -> Unit,
    onCreate: (String) -> Unit,
    extra: ai.opencode.android.projects.ExtraFiles.Found? = null,
    includeExtra: Boolean = false,
    onIncludeExtra: (Boolean) -> Unit = {},
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirmForce: (String) -> Unit,
    onDismissForce: () -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    /** A GitHub project: the sheet shows the Local and Remote tabs (2026-12-24, owner). */
    githubProject: Boolean = false,
    /** The repository's branches for the Remote tab; null while they load. */
    remote: RemoteListing? = null,
    remoteProblem: String = "",
    /** The repository's pull requests, shown on the Remote tab; null while they load. */
    pulls: List<PullRequest>? = null,
    pullsProblem: String = "",
    /** Opens a remote branch's details. */
    onRemoteDetails: (String) -> Unit = {},
    /** Opens a pull request on GitHub. */
    onOpenGithub: (String) -> Unit = {},
    remoteBusy: Boolean = false,
    remoteCreated: Int = 0,
    onCreateBranch: (name: String, source: String) -> Unit = { _, _ -> },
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
    SheetDialog(onDismissRequest = { close(onDismiss) }) {
        Box(Modifier.fillMaxSize()) {
            SheetScrim(shown)
            AnimatedVisibility(
                visibleState = shown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(280)) { it / 3 } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
            ) {
                WorktreesSheet(
                    projectName = projectName,
                    refreshing = refreshing,
                    createdCount = createdCount,
                    entries = entries,
                    activeDirectory = activeDirectory,
                    rootDirectory = rootDirectory,
                    refs = refs,
                    onOpenPulls = onOpenPulls,
                    onDetails = onDetails,
                    busy = busy,
                    noCommits = noCommits,
                    problem = problem,
                    onCreate = onCreate,
                    extra = extra,
                    includeExtra = includeExtra,
                    onIncludeExtra = onIncludeExtra,
                    onChatHere = { folder -> close { onChatHere(folder) } },
                    onRemove = onRemove,
                    githubProject = githubProject,
                    remote = remote,
                    remoteProblem = remoteProblem,
                    pulls = pulls,
                    pullsProblem = pullsProblem,
                    onRemoteDetails = onRemoteDetails,
                    onOpenGithub = onOpenGithub,
                    remoteBusy = remoteBusy,
                    remoteCreated = remoteCreated,
                    onCreateBranch = onCreateBranch,
                    onRefresh = onRefresh,
                    onClose = { close(onDismiss) },
                )
            }
            // The bubbles sit at the top right, as the diff page's do (2026-12-21, owner). Git's "invalid reference" means the
            // start point does not exist: the hint follows the text.
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                SheetBubbles(
                    notice = if (notice.contains("invalid reference", ignoreCase = true)) {
                        notice + " " + stringResource(R.string.worktree_invalid_start)
                    } else {
                        notice
                    },
                    tone = noticeTone,
                    progress = progress,
                    modifier = Modifier.align(Alignment.TopEnd),
                )
            }
        }
    }
    if (forceFolder.isNotEmpty()) {
        // Removing with uncommitted work is the one confirmation the user must answer twice (DESIGN §7): the shared card.
        ConfirmCard(
            icon = R.drawable.ic_chat_menu_delete,
            tone = ConfirmTone.DESTRUCTIVE,
            title = stringResource(R.string.worktree_force_title),
            body = stringResource(R.string.worktree_force_body),
            confirmText = stringResource(R.string.worktree_force_confirm),
            confirmTag = "worktree_force_confirm",
            cancelTag = "worktree_force_cancel",
            onDismiss = onDismissForce,
            onConfirm = { onConfirmForce(forceFolder) },
        )
    }
}
