package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.NoticeTone
import ai.opencode.android.github.PullRequest
import ai.opencode.android.github.RemoteDetail
import ai.opencode.android.github.RemoteListing
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import ai.opencode.android.ui.notice.SheetNotice
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The Local and Remote tabs of a GitHub project's worktree sheet (2026-12-24, owner). Two equal-width tabs share one
 * sliding indicator, as the pull request filter does. [remoteOn] is true on the Remote tab.
 */
@Composable
internal fun WorktreeTabs(remoteOn: Boolean, onSelect: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(PickShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
            .padding(4.dp),
    ) {
        // Both tabs take half the width, so they are even by construction.
        val tabWidth = (maxWidth - 4.dp) / 2
        val slide by animateDpAsState(
            targetValue = if (remoteOn) tabWidth + 4.dp else 0.dp,
            animationSpec = tween(260),
            label = "tabSlide",
        )
        Box(
            Modifier
                .offset(x = slide)
                .width(tabWidth)
                .height(36.dp)
                .clip(PickShape)
                .background(ChatTheme.chat.toolBorder),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WorktreeTabLabel(
                label = stringResource(R.string.worktree_tab_local),
                on = !remoteOn,
                tag = "worktree_tab_local",
                modifier = Modifier.weight(1f),
                onClick = { onSelect(false) },
            )
            WorktreeTabLabel(
                label = stringResource(R.string.worktree_tab_remote),
                on = remoteOn,
                tag = "worktree_tab_remote",
                modifier = Modifier.weight(1f),
                onClick = { onSelect(true) },
            )
        }
    }
}

@Composable
private fun WorktreeTabLabel(label: String, on: Boolean, tag: String, modifier: Modifier, onClick: () -> Unit) {
    val ink by animateColorAsState(
        if (on) MaterialTheme.colorScheme.onSurface else ChatTheme.chat.muted,
        tween(200),
        label = "tabInk",
    )
    Box(
        modifier = modifier
            .height(36.dp)
            .clickable(onClick = onClick)
            .semantics { testTag = tag },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * The Remote tab (2026-12-24, owner): the repository's branches, then its pull requests. A tap on a branch opens its
 * details; a tap on a pull request opens it on GitHub. It keeps the Local list's 20 dp side margins and 48 dp bottom
 * space, and [state] is kept by the sheet so the scroll position survives a switch to Local.
 */
@Composable
internal fun RemoteBranchList(
    state: LazyListState,
    listing: RemoteListing?,
    problem: String,
    pulls: List<PullRequest>?,
    pullsProblem: String,
    onDetails: (String) -> Unit,
    onOpenPull: (String) -> Unit,
) {
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "remote-branches-label") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetSectionLabel(stringResource(R.string.worktree_remote_branches))
                if (listing != null) CountPill(listing.branches.size.toString())
            }
        }
        if (listing == null) {
            if (problem.isEmpty()) {
                item(key = "remote-branches-loading") {
                    Text(stringResource(R.string.worktree_remote_loading), color = ChatTheme.chat.muted, fontSize = 13.sp)
                }
            }
        } else if (listing.branches.isEmpty()) {
            item(key = "remote-branches-none") {
                Text(stringResource(R.string.worktree_remote_none), color = ChatTheme.chat.muted, fontSize = 13.sp)
            }
        } else {
            items(listing.branches, key = { "branch-${it.name}" }) { branch ->
                AppearingRow {
                    RemoteBranchRow(
                        name = branch.name,
                        sha = branch.sha,
                        pullCount = pulls?.count { it.head == branch.name } ?: 0,
                        onClick = { onDetails(branch.name) },
                    )
                }
            }
        }
        if (problem.isNotEmpty()) {
            item(key = "remote-branches-problem") {
                SheetNotice(stringResource(R.string.worktree_remote_problem, problem), NoticeTone.ERROR, tag = "remote_problem")
            }
        }

        item(key = "remote-pulls-label") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetSectionLabel(stringResource(R.string.worktree_remote_pulls))
                if (pulls != null) CountPill(pulls.size.toString())
            }
        }
        if (pulls == null) {
            if (pullsProblem.isEmpty()) {
                item(key = "remote-pulls-loading") {
                    Text(stringResource(R.string.worktree_remote_pulls_loading), color = ChatTheme.chat.muted, fontSize = 13.sp)
                }
            }
        } else if (pulls.isEmpty()) {
            item(key = "remote-pulls-none") {
                Text(stringResource(R.string.worktree_pulls_none), color = ChatTheme.chat.muted, fontSize = 13.sp)
            }
        } else {
            items(pulls, key = { "pr-${it.number}" }) { pr ->
                AppearingRow { GithubPullRow(pr = pr, onOpen = { onOpenPull(pr.url) }) }
            }
        }
        if (pullsProblem.isNotEmpty()) {
            item(key = "remote-pulls-problem") {
                SheetNotice(stringResource(R.string.worktree_pulls_problem, pullsProblem), NoticeTone.ERROR, tag = "remote_pulls_problem")
            }
        }
    }
}

/** One branch: its name, the start of its newest commit, and how many pull requests come from it. */
@Composable
private fun RemoteBranchRow(name: String, sha: String, pullCount: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .clickable(onClick = onClick)
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { testTag = "remote_branch_$name" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = Mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(sha.take(7), color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1)
        }
        if (pullCount > 0) {
            CountPill(pluralStringResource(R.plurals.worktree_remote_pr_count, pullCount, pullCount))
        }
        Icon(
            imageVector = Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = ChatTheme.chat.muted,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/**
 * A remote branch's details (2026-12-24, owner): it slides up over the sheet, as the local details do. The values show
 * loading dots until they are read, and "Unknown" once the read has failed.
 */
@Composable
internal fun RemoteBranchDialog(
    name: String,
    defaultBranch: String,
    detail: RemoteDetail?,
    problem: String,
    pullCount: Int,
    busy: Boolean,
    notice: String,
    noticeTone: NoticeTone,
    onCreatePull: (String) -> Unit,
    onCreateBranch: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val shown = remember { MutableTransitionState(false) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown.targetState = true }
    // The caller removes the dialog only after the sheet has slid away, so the exit is seen.
    LaunchedEffect(closing, shown.isIdle) {
        if (closing && shown.isIdle) onDismiss()
    }
    fun close() {
        closing = true
        shown.targetState = false
    }
    SheetDialog(onDismissRequest = { close() }) {
        Box(Modifier.fillMaxSize()) {
            SheetScrim(shown)
            AnimatedVisibility(
                visibleState = shown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(280)) { it / 3 } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
            ) {
                RemoteDetailSheet(
                    name = name,
                    defaultBranch = defaultBranch,
                    detail = detail,
                    problem = problem,
                    pullCount = pullCount,
                    busy = busy,
                    notice = notice,
                    noticeTone = noticeTone,
                    onCreatePull = onCreatePull,
                    onCreateBranch = onCreateBranch,
                    onClose = { close() },
                )
            }
        }
    }
}

@Composable
private fun RemoteDetailSheet(
    name: String,
    defaultBranch: String,
    detail: RemoteDetail?,
    problem: String,
    pullCount: Int,
    busy: Boolean,
    notice: String,
    noticeTone: NoticeTone,
    onCreatePull: (String) -> Unit,
    onCreateBranch: (String) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val unknown = stringResource(R.string.worktree_details_unknown)
    val last = detail?.lastCommit
    val failed = problem.isNotEmpty()
    // Until the read finishes a value is loading (null shows the dots); once it has failed, a missing value is "Unknown".
    fun shownValue(known: String?): String? = when {
        detail != null -> known ?: unknown
        failed -> unknown
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.9f)
            .clip(SheetShape)
            .background(sheetSurface())
            .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                name,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = Mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SheetCircleButton(Icons.Filled.Close, stringResource(R.string.worktree_close), true, "remote_details_close", onClick = onClose)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .border(1.dp, ChatTheme.chat.toolBorder, CardShape),
            ) {
                DetailsField(stringResource(R.string.worktree_remote_default), defaultBranch.ifEmpty { unknown }, "remote_default")
                Divider()
                DetailsField(
                    stringResource(R.string.worktree_remote_last_commit),
                    shownValue(last?.date?.takeIf { it > 0 }?.let { relativeOrDate(context, it) }),
                    "remote_last_commit",
                )
                Divider()
                DetailsField(stringResource(R.string.worktree_remote_author), shownValue(last?.author?.ifEmpty { null }), "remote_author")
                Divider()
                DetailsField(
                    stringResource(R.string.worktree_remote_ahead, defaultBranch),
                    shownValue(detail?.ahead?.toString()),
                    "remote_ahead",
                )
                Divider()
                DetailsField(
                    stringResource(R.string.worktree_remote_behind, defaultBranch),
                    shownValue(detail?.behind?.toString()),
                    "remote_behind",
                )
                Divider()
                DetailsField(stringResource(R.string.worktree_remote_pulls), pullCount.toString(), "remote_pulls")
            }
            val message = last?.message.orEmpty()
            if (message.isNotEmpty()) {
                Text(
                    message,
                    color = ChatTheme.chat.muted,
                    fontSize = 13.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Writes to GitHub (2026-12-24, owner): a pull request from this branch into the default branch, and a new
            // branch cut from this branch's commit.
            RemoteWriteCard(
                name = name,
                defaultBranch = defaultBranch,
                busy = busy,
                onCreatePull = onCreatePull,
                onCreateBranch = onCreateBranch,
            )
            if (notice.isNotEmpty()) {
                SheetNotice(notice, noticeTone, tag = "remote_write_notice")
            }
            if (failed) {
                SheetNotice(stringResource(R.string.worktree_remote_detail_problem, problem), NoticeTone.ERROR, tag = "remote_detail_problem")
            }
        }
    }
}

/**
 * The Remote tab's write forms (2026-12-24, owner): one floating card, like the local New section, with a pull request
 * form and a branch form. Each field is the 52 dp box of the local forms with its label above, and each action is the
 * 52 dp gold capsule. A form that cannot run stays visible with its capsule muted, so it never looks broken.
 * The pull request starts from this branch, with a title that starts as the branch name and can be changed.
 */
@Composable
private fun RemoteWriteCard(
    name: String,
    defaultBranch: String,
    busy: Boolean,
    onCreatePull: (String) -> Unit,
    onCreateBranch: (String) -> Unit,
) {
    var title by remember(name) { mutableStateOf(name) }
    var branch by remember { mutableStateOf("") }
    val pullAllowed = !busy && defaultBranch.isNotEmpty() && name != defaultBranch
    val branchValid = branch.isNotBlank() && branch.none { it.isWhitespace() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(6.dp, CardShape)
            .clip(CardShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SheetSectionLabel(stringResource(R.string.remote_pull_new, defaultBranch))
        SheetFieldLabel(stringResource(R.string.remote_pull_title))
        WriteField(value = title, onValueChange = { title = it }, enabled = pullAllowed, tag = "remote_pull_title")
        CreateButton(
            text = stringResource(R.string.remote_pull_create),
            icon = painterResource(R.drawable.ic_pull_request),
            enabled = pullAllowed && title.isNotBlank(),
            tag = "remote_pull_create",
            onClick = { onCreatePull(title) },
        )
        Divider()
        SheetSectionLabel(stringResource(R.string.remote_branch_new))
        SheetFieldLabel(stringResource(R.string.remote_branch_name))
        WriteField(value = branch, onValueChange = { branch = it }, enabled = !busy, tag = "remote_branch_name")
        CreateButton(
            text = stringResource(R.string.remote_branch_create),
            icon = painterResource(R.drawable.ic_worktree_branch),
            enabled = !busy && branchValid,
            tag = "remote_branch_create",
            onClick = { onCreateBranch(branch) },
        )
    }
}

/** A single-line field in the 52 dp box of the local forms; it dims while it cannot be edited. */
@Composable
private fun WriteField(value: String, onValueChange: (String) -> Unit, enabled: Boolean, tag: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(PickShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.replace('\n', ' ')) },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
            cursorBrush = SolidColor(ChatTheme.chat.goldBright),
            modifier = Modifier.fillMaxWidth().semantics { testTag = tag },
        )
    }
}
