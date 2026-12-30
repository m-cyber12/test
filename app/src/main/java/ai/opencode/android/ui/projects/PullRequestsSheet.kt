package ai.opencode.android.ui.projects

import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import ai.opencode.android.R
import ai.opencode.android.client.HunkReview
import ai.opencode.android.client.NoticeTone
import ai.opencode.android.client.ReviewComments
import ai.opencode.android.github.PullRequest
import ai.opencode.android.projects.LocalPulls
import ai.opencode.android.projects.PullGit
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.common.DiffNumber
import ai.opencode.android.ui.common.diffTint
import ai.opencode.android.ui.notice.SheetBubbles
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MergedPurple
import androidx.compose.material.icons.filled.Add
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A branch, or a worktree that has no branch yet, offered as the compare side of a new pull request. [id] comes back as given. */
data class PullBranch(val id: String, val label: String, val badge: String? = null)

/** An open local pull request with its comparison, as its detail page shows it. */
/** [reopenable] is true only when the app can reopen the pull request: its branches still exist (2026-12-21, owner). */
data class PullDetail(val pull: LocalPulls.Pull, val comparison: PullGit.Comparison, val reopenable: Boolean = false)

/** The diff of one file of pull request [number]. */
data class PullDiff(val number: Int, val path: String, val text: String)

/** How a base and a compare branch merge, checked as soon as both are chosen. [comparison] is null when git could not run. */
data class PullPreview(val base: String, val compareId: String, val comparison: PullGit.Comparison?, val problem: String)

/** The pages of the sheet. [depth] decides the direction of the slide between them. */
private enum class PullsPage(val depth: Int) { LIST(0), NEW(1), DETAIL(1), FILE(2) }

/** The two tabs of the local list (2026-12-21, owner): Open, and Closed with the merged ones. */
private enum class PullFilter { OPEN, CLOSED }


/**
 * 2026-12-18 (owner): the pull request sheet, opened from the pull request button beside the new-branch button. It lists
 * the project's pull requests (local ones, and the GitHub ones for a GitHub project), makes a new one by choosing the base
 * and compare branches as GitHub does, and shows a pull request's commits, files, mergeability, and its merge on request.
 * Every change of page, and every state that changes on screen, animates.
 */
@Composable
fun PullRequestsDialog(
    projectName: String,
    localProject: Boolean,
    pulls: List<LocalPulls.Pull>,
    branches: List<String>,
    compareOptions: List<PullBranch>,
    githubPulls: List<PullRequest>?,
    githubProblem: String,
    showGithub: Boolean,
    /** The Remote tab of a GitHub project: the GitHub pull requests only (2026-12-24, owner). */
    remoteTab: Boolean = false,
    /** The repository's default branch: the base of a pull request made on the Remote tab. */
    defaultBranch: String = "",
    /** The repository's other branches: the compare choices of a pull request made on the Remote tab. */
    remoteBranches: List<String> = emptyList(),
    /** True while a write to GitHub runs; the New pull request page waits. */
    remoteBusy: Boolean = false,
    /** Counts successful GitHub pull request creates; the New page returns to the list when it changes. */
    remotePulled: Int = 0,
    /** Creates a pull request on GitHub: the compare branch, then the title. */
    onCreateRemote: (compare: String, title: String) -> Unit = { _, _ -> },
    busy: Boolean,
    /** The pull requests are being read: the list shows a loading state until they are (2026-12-22, owner). */
    loading: Boolean,
    notice: String,
    noticeTone: NoticeTone,
    /** The work in progress, shown as a loading bubble (2026-12-21), or "". */
    progress: String,
    detail: PullDetail?,
    diff: PullDiff?,
    preview: PullPreview?,
    onPreview: (String, String) -> Unit,
    onCreate: (base: String, compareId: String, title: String) -> Unit,
    onOpen: (Int) -> Unit,
    onMerge: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onUpdate: (Int) -> Unit,
    onClosePull: (Int) -> Unit,
    onReopen: (Int) -> Unit,
    onOpenFile: (Int, String) -> Unit,
    onOpenGithub: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    // The same slide-in as the worktree sheet. Closing slides it down first, then the dismissal runs.
    val shown = remember { MutableTransitionState(false) }
    LaunchedEffect(Unit) { shown.targetState = true }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState && closing) onDismiss()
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
                PullRequestsSheet(
                    projectName = projectName,
                    localProject = localProject,
                    remoteTab = remoteTab,
                    defaultBranch = defaultBranch,
                    remoteBranches = remoteBranches,
                    remoteBusy = remoteBusy,
                    remotePulled = remotePulled,
                    onCreateRemote = onCreateRemote,
                    pulls = pulls,
                    branches = branches,
                    compareOptions = compareOptions,
                    githubPulls = githubPulls,
                    githubProblem = githubProblem,
                    showGithub = showGithub,
                    busy = busy,
                    loading = loading,
                    detail = detail,
                    diff = diff,
                    preview = preview,
                    onPreview = onPreview,
                    onCreate = onCreate,
                    onOpen = onOpen,
                    onMerge = onMerge,
                    onDelete = onDelete,
                    onUpdate = onUpdate,
                    onClosePull = onClosePull,
                    onReopen = onReopen,
                    onOpenFile = onOpenFile,
                    onOpenGithub = onOpenGithub,
                    onClose = { close() },
                )
            }
            // The bubbles sit at the top right, as the diff page's do (2026-12-21, owner).
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                SheetBubbles(notice = notice, tone = noticeTone, progress = progress, modifier = Modifier.align(Alignment.TopEnd))
            }
        }
    }
}

@Composable
private fun PullRequestsSheet(
    projectName: String,
    localProject: Boolean,
    pulls: List<LocalPulls.Pull>,
    branches: List<String>,
    compareOptions: List<PullBranch>,
    githubPulls: List<PullRequest>?,
    githubProblem: String,
    showGithub: Boolean,
    remoteTab: Boolean,
    busy: Boolean,
    defaultBranch: String = "",
    remoteBranches: List<String> = emptyList(),
    remoteBusy: Boolean = false,
    remotePulled: Int = 0,
    onCreateRemote: (compare: String, title: String) -> Unit = { _, _ -> },
    loading: Boolean,
    detail: PullDetail?,
    diff: PullDiff?,
    preview: PullPreview?,
    onPreview: (String, String) -> Unit,
    onCreate: (String, String, String) -> Unit,
    onOpen: (Int) -> Unit,
    onMerge: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onUpdate: (Int) -> Unit,
    onClosePull: (Int) -> Unit,
    onReopen: (Int) -> Unit,
    onOpenFile: (Int, String) -> Unit,
    onOpenGithub: (String) -> Unit,
    onClose: () -> Unit,
) {
    var page by remember { mutableStateOf(PullsPage.LIST) }
    var filter by remember { mutableStateOf(PullFilter.OPEN) }
    /** True from the merge confirmation until the merged pull request is seen, so the page then returns to the list. */
    var merging by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(0) }
    var selectedPath by remember { mutableStateOf("") }
    var askMerge by remember { mutableStateOf(false) }
    // Each page keeps its own scroll: the list stays where it was while a pull request is open, and returning from a
    // file or a pull request lands where it was left (2026-12-23, owner). A pull request opened fresh starts at the top.
    val listState = rememberLazyListState()
    var detailState by remember { mutableStateOf(LazyListState()) }
    fun openDetail(number: Int) {
        selected = number
        detailState = LazyListState()
        page = PullsPage.DETAIL
    }
    // A pull request made on the Remote tab closes its New page, as the New section closes (2026-12-24, owner).
    LaunchedEffect(remotePulled) { if (remotePulled > 0 && page == PullsPage.NEW) page = PullsPage.LIST }
    // A new pull request opens on its own detail page, once it exists.
    LaunchedEffect(detail?.pull?.number) {
        val made = detail
        if (page == PullsPage.NEW && made != null) openDetail(made.pull.number)
    }
    // A pull request that left the list (removed with its branch), or that was just merged, goes back to the list
    // (2026-12-20, owner: after a merge the app goes to the PR list). A merged one stays in the list, under Closed.
    LaunchedEffect(pulls) {
        val now = pulls.firstOrNull { it.number == selected }
        if ((page == PullsPage.DETAIL || page == PullsPage.FILE) && (now == null || (merging && now.state == LocalPulls.State.MERGED))) {
            page = PullsPage.LIST
            merging = false
        }
    }

    val back: () -> Unit = {
        page = when (page) {
            PullsPage.FILE -> PullsPage.DETAIL
            else -> PullsPage.LIST
        }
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
        // The header changes with the page: the list has Refresh, the other pages have Back and a title.
        AnimatedContent(
            targetState = page,
            transitionSpec = { pageTransition(initialState, targetState) },
            label = "pullsHeader",
        ) { p ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (p == PullsPage.LIST) {
                    Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            stringResource(R.string.pulls_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(projectName, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1)
                    }
                    // The New PR button sits in the header, as the worktree sheet's New worktree (+) does.
                    SheetCircleButton(
                        icon = Icons.Filled.Add,
                        label = stringResource(R.string.pulls_new),
                        enabled = if (remoteTab) !remoteBusy && remoteBranches.isNotEmpty() else localProject && !busy && compareOptions.isNotEmpty(),
                        tag = "pulls_new",
                        onClick = { page = PullsPage.NEW },
                    )
                } else {
                    SheetCircleButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = stringResource(R.string.action_back),
                        enabled = true,
                        tag = "pulls_back",
                        onClick = back,
                    )
                    Text(
                        when (p) {
                            PullsPage.NEW -> stringResource(R.string.pulls_new_title)
                            PullsPage.DETAIL -> stringResource(R.string.pulls_number, selected)
                            else -> selectedPath
                        },
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = if (p == PullsPage.FILE) Mono else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SheetCircleButton(
                    icon = Icons.Filled.Close,
                    label = stringResource(R.string.worktree_close),
                    enabled = true,
                    tag = "pulls_close",
                    onClick = onClose,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        // The body slides: forward pages come in from the right, going back slides out to the right.
        AnimatedContent(
            targetState = page,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { pageTransition(initialState, targetState) },
            label = "pullsPage",
        ) { p ->
            when (p) {
                PullsPage.LIST -> PullList(
                    state = listState,
                    localProject = localProject,
                    remoteTab = remoteTab,
                    pulls = pulls,
                    filter = filter,
                    onFilter = { filter = it },
                    githubPulls = githubPulls,
                    githubProblem = githubProblem,
                    showGithub = showGithub,
                    loading = loading,
                    onOpen = { number ->
                        openDetail(number)
                        onOpen(number)
                    },
                    onOpenGithub = onOpenGithub,
                )
                PullsPage.NEW -> if (remoteTab) NewGithubPull(
                    defaultBranch = defaultBranch,
                    branches = remoteBranches,
                    busy = remoteBusy,
                    onCreate = onCreateRemote,
                ) else NewPull(
                    branches = branches,
                    compareOptions = compareOptions,
                    busy = busy,
                    preview = preview,
                    onPreview = onPreview,
                    onCreate = onCreate,
                )
                PullsPage.DETAIL -> PullDetailPage(
                    state = detailState,
                    detail = detail?.takeIf { it.pull.number == selected },
                    busy = busy,
                    onFile = { path ->
                        selectedPath = path
                        page = PullsPage.FILE
                        onOpenFile(selected, path)
                    },
                    onAskMerge = { askMerge = true },
                    onDelete = { page = PullsPage.LIST; onDelete(selected) },
                    onUpdate = { onUpdate(selected) },
                    onClosePull = { onClosePull(selected) },
                    onReopen = { onReopen(selected) },
                )
                PullsPage.FILE -> FileDiff(
                    text = diff?.takeIf { it.number == selected && it.path == selectedPath }?.text,
                )
            }
        }
    }

    val current = detail?.takeIf { it.pull.number == selected }
    if (askMerge && current != null) {
        // The merge confirmation is the shared ConfirmCard (2026-12-19, owner: one confirmation style everywhere).
        ConfirmCard(
            icon = R.drawable.ic_pull_request,
            tone = ConfirmTone.PRIMARY,
            title = stringResource(R.string.pulls_merge_title, current.pull.base),
            body = stringResource(
                R.string.pulls_merge_body,
                current.comparison.commits.size,
                current.pull.compare,
                current.pull.base,
            ),
            detail = stringResource(R.string.pulls_route, current.pull.compare, current.pull.base),
            confirmText = stringResource(R.string.pulls_merge_confirm),
            confirmTag = "pulls_merge_confirm",
            cancelTag = "pulls_merge_cancel",
            onDismiss = { askMerge = false },
            onConfirm = {
                askMerge = false
                merging = true
                onMerge(current.pull.number)
            },
        )
    }
}

/** A forward page slides in from the right and the old one out to the left; going back does the reverse. */
private fun pageTransition(from: PullsPage, to: PullsPage): ContentTransform {
    val forward = to.depth >= from.depth
    return (slideInHorizontally(tween(260)) { if (forward) it / 5 else -it / 5 } + fadeIn(tween(220))) togetherWith
        (slideOutHorizontally(tween(220)) { if (forward) -it / 5 else it / 5 } + fadeOut(tween(160)))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PullList(
    state: LazyListState,
    localProject: Boolean,
    pulls: List<LocalPulls.Pull>,
    filter: PullFilter,
    onFilter: (PullFilter) -> Unit,
    githubPulls: List<PullRequest>?,
    githubProblem: String,
    showGithub: Boolean,
    remoteTab: Boolean,
    loading: Boolean,
    onOpen: (Int) -> Unit,
    onOpenGithub: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (remoteTab) {
            item(key = "github-note") {
                Text(stringResource(R.string.pulls_github_only), color = ChatTheme.chat.muted, fontSize = 13.sp)
            }
        }

        if (!remoteTab) {
            val open = pulls.count { it.state == LocalPulls.State.OPEN }
            val shown = pulls.filter { (it.state == LocalPulls.State.OPEN) == (filter == PullFilter.OPEN) }
            item(key = "local-filter") {
                PullFilterBar(filter, open, pulls.size - open, onFilter)
            }
            // Closed and merged pull requests leave the list on their own (owner, 2026-12-21): the notice is for Closed only.
            if (filter == PullFilter.CLOSED) {
                item(key = "local-keep") {
                    AppearingRow(fromEnd = true) { Text(stringResource(R.string.pulls_keep_notice), color = ChatTheme.chat.muted, fontSize = 12.sp) }
                }
            }
            // Until the pull requests are read, the list shows a loading state; New and the rows appear with the data.
            if (loading) {
                item(key = "local-loading") {
                    AppearingRow { Text(stringResource(R.string.worktree_loading), color = ChatTheme.chat.muted, fontSize = 13.sp) }
                }
            } else if (shown.isEmpty()) {
                item(key = "local-none-${filter.name}") {
                    AppearingRow(fromEnd = filter == PullFilter.CLOSED) {
                        Text(
                            stringResource(if (filter == PullFilter.OPEN) R.string.pulls_none else R.string.pulls_none_closed),
                            color = ChatTheme.chat.muted,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                items(shown, key = { "local-${it.number}" }) { pull ->
                    AppearingRow(fromEnd = filter == PullFilter.CLOSED) { LocalPullRow(pull = pull, onOpen = { onOpen(pull.number) }) }
                }
            }
        }

        // The GitHub section belongs to the Remote tab only (owner, 2026-12-24).
        if (remoteTab && showGithub) {
            item(key = "github-label") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SheetSectionLabel(stringResource(R.string.pulls_github_section))
                    if (githubPulls != null) CountPill(githubPulls.size.toString())
                }
            }
            if (githubPulls != null) {
                items(githubPulls, key = { "gh-${it.number}" }) { pr ->
                    AppearingRow { GithubPullRow(pr = pr, onOpen = { onOpenGithub(pr.url) }) }
                }
                if (githubPulls.isEmpty()) {
                    item(key = "github-none") {
                        Text(stringResource(R.string.worktree_pulls_none), color = ChatTheme.chat.muted, fontSize = 13.sp)
                    }
                }
            }
            if (githubProblem.isNotEmpty()) {
                item(key = "github-problem") {
                    Text(
                        stringResource(R.string.worktree_pulls_problem, githubProblem),
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                    )
                }
            }
        }

    }
}

/**
 * Gives a list item its appearance transition (owner, 2026-12-21: any item's appearance is animated). The row starts hidden
 * and expands in on its first composition, so a row that comes in with a filter change animates too.
 */
@Composable
internal fun AppearingRow(fromEnd: Boolean = false, content: @Composable () -> Unit) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = shown,
        // Closed rows come in from the right and Open rows from the left (owner, 2026-12-21: the filter switch animates).
        enter = fadeIn(tween(200)) +
            slideInHorizontally(tween(220)) { if (fromEnd) it / 3 else -it / 3 } +
            expandVertically(tween(200)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
    ) {
        content()
    }
}

/**
 * The Open and Closed tabs above the local pull requests. Each shows how many pull requests it holds. The selected tab's
 * fill is one indicator that slides to the other tab (2026-12-21, owner: switching the filter must animate).
 */
@Composable
private fun PullFilterBar(filter: PullFilter, open: Int, closed: Int, onFilter: (PullFilter) -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PickShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
            .padding(4.dp),
    ) {
        val tabWidth = (maxWidth - 4.dp) / 2
        val slide by animateDpAsState(
            targetValue = if (filter == PullFilter.OPEN) 0.dp else tabWidth + 4.dp,
            animationSpec = tween(260),
            label = "filterSlide",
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
            PullFilterTab(
                label = stringResource(R.string.worktree_pr_open),
                count = open,
                on = filter == PullFilter.OPEN,
                tag = "pulls_filter_open",
                modifier = Modifier.weight(1f),
                onClick = { onFilter(PullFilter.OPEN) },
            )
            PullFilterTab(
                label = stringResource(R.string.worktree_pr_closed),
                count = closed,
                on = filter == PullFilter.CLOSED,
                tag = "pulls_filter_closed",
                modifier = Modifier.weight(1f),
                onClick = { onFilter(PullFilter.CLOSED) },
            )
        }
    }
}

@Composable
private fun PullFilterTab(label: String, count: Int, on: Boolean, tag: String, modifier: Modifier, onClick: () -> Unit) {
    val ink by animateColorAsState(
        if (on) MaterialTheme.colorScheme.onSurface else ChatTheme.chat.muted,
        tween(200),
        label = "filterInk",
    )
    Row(
        modifier = modifier
            .height(36.dp)
            .clickable(onClick = onClick)
            .semantics { testTag = tag },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            color = ink,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(6.dp))
        CountPill(count.toString())
    }
}

/** The New pull request page: a base branch and a compare branch, then the merge check, then a title and Create. */
@Composable
private fun NewPull(
    branches: List<String>,
    compareOptions: List<PullBranch>,
    busy: Boolean,
    preview: PullPreview?,
    onPreview: (String, String) -> Unit,
    onCreate: (String, String, String) -> Unit,
) {
    // 2026-12-22 (owner: the base field did not follow the branches). Until the user picks a base, it is the first branch,
    // which is the main checkout's (the list puts it first), so it matches the branch details count. It is read every
    // time the branches change, so a stale choice never sticks: a picked base that is gone falls back to the main one.
    var picked by remember { mutableStateOf<String?>(null) }
    val base = picked?.takeIf { it in branches } ?: branches.firstOrNull().orEmpty()
    var compareId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    // Every branch is offered, base included: choosing the base as compare shows "Choose two different branches".
    val compare = compareOptions.firstOrNull { it.id == compareId } ?: compareOptions.firstOrNull { it.id != base }

    // The merge check runs as soon as both branches are chosen, as GitHub's compare page does.
    LaunchedEffect(base, compare?.id) {
        val chosen = compare
        if (base.isNotEmpty() && chosen != null && chosen.id != base) onPreview(base, chosen.id)
    }
    val checked = preview?.takeIf { it.base == base && compare != null && it.compareId == compare.id }
    // 2026-12-20 (owner): with nothing to bring in, the pull request is not created. The check's card says why.
    // 2026-12-21 (owner): Create waits for the automatic check to finish (`checked` is null while it runs).
    val nothingToBring = checked?.comparison?.mergeable == PullGit.Mergeable.NOTHING_NEW
    val ready = base.isNotEmpty() && compare != null && compare.id != base && !busy && checked != null && !nothingToBring

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "base-label") { SheetFieldLabel(stringResource(R.string.pulls_base)) }
        item(key = "base") {
            DropdownField(
                iconPainter = painterResource(R.drawable.ic_worktree_branch),
                text = base.ifEmpty { stringResource(R.string.pulls_pick_base) },
                filled = base.isNotEmpty(),
                enabled = branches.isNotEmpty() && !busy,
                tag = "pulls_base_pick",
                options = branches.map { PickOption(it, it) },
                onPick = { choice ->
                    picked = choice
                    if (compareId == choice) compareId = ""
                },
            )
        }
        item(key = "compare-label") { SheetFieldLabel(stringResource(R.string.pulls_compare)) }
        item(key = "compare") {
            DropdownField(
                iconPainter = painterResource(R.drawable.ic_worktree_branch),
                text = compare?.label ?: stringResource(R.string.pulls_pick_compare),
                filled = compare != null,
                enabled = compareOptions.isNotEmpty() && !busy,
                tag = "pulls_compare_pick",
                options = compareOptions.map { PickOption(it.id, it.label, it.badge) },
                onPick = { compareId = it },
                badge = compare?.badge,
            )
        }

        // The merge check: it changes as the branches change, and fades between results.
        item(key = "check") {
            val pending = base.isNotEmpty() && compare != null && compare.id == base
            AnimatedVisibility(visible = pending, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
                Text(stringResource(R.string.pulls_same), color = ChatTheme.chat.muted, fontSize = 13.sp)
            }
            AnimatedVisibility(
                visible = !pending && base.isNotEmpty() && compare != null,
                enter = fadeIn(tween(200)) + expandVertically(tween(200)),
                exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                        .padding(14.dp),
                ) {
                    AnimatedContent(
                        targetState = checked,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                        label = "mergeCheck",
                    ) { c ->
                        if (c == null) {
                            Text(stringResource(R.string.pulls_checking), color = ChatTheme.chat.muted, fontSize = 14.sp)
                        } else {
                            CheckSummary(c.comparison, c.problem)
                        }
                    }
                }
            }
        }

        item(key = "title-label") { SheetFieldLabel(stringResource(R.string.pulls_title_field)) }
        item(key = "title") {
            SheetTextField(
                value = title,
                onValueChange = { title = it },
                enabled = !busy,
                tag = "pulls_title_field",
                placeholder = compare?.label.orEmpty(),
            )
        }
        item(key = "create") {
            // While the merge check runs, the label says so: the button is off for that time, and must not look broken.
            CreateButton(
                text = stringResource(if (checked == null && compare != null && compare.id != base) R.string.pulls_create_checking else R.string.pulls_create),
                icon = painterResource(R.drawable.ic_pull_request),
                enabled = ready,
                tag = "pulls_create",
                onClick = {
                    val chosen = compare
                    if (chosen != null) onCreate(base, chosen.id, title.trim().ifEmpty { chosen.label })
                },
            )
        }
    }
}

/**
 * The New pull request page of the GitHub Remote tab (2026-12-24, owner): the base is the repository's default branch,
 * the compare is one of its other branches, and the title starts as that branch's name. Create sends it to GitHub.
 */
@Composable
private fun NewGithubPull(
    defaultBranch: String,
    branches: List<String>,
    busy: Boolean,
    onCreate: (compare: String, title: String) -> Unit,
) {
    var compare by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    val chosen = compare?.takeIf { it in branches }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "base-label") { SheetFieldLabel(stringResource(R.string.pulls_base)) }
        item(key = "base") {
            // Fixed: a pull request made here always merges into the default branch, so the field only shows it.
            SheetTextField(value = defaultBranch, onValueChange = {}, enabled = false, tag = "remote_pull_base")
        }
        item(key = "compare-label") { SheetFieldLabel(stringResource(R.string.pulls_compare)) }
        item(key = "compare") {
            DropdownField(
                iconPainter = painterResource(R.drawable.ic_worktree_branch),
                text = chosen ?: stringResource(R.string.pulls_pick_compare),
                filled = chosen != null,
                enabled = branches.isNotEmpty() && !busy,
                tag = "remote_pull_compare_pick",
                options = branches.map { PickOption(it, it) },
                onPick = { picked ->
                    compare = picked
                    title = picked
                },
            )
        }
        item(key = "title-label") { SheetFieldLabel(stringResource(R.string.pulls_title_field)) }
        item(key = "title") {
            SheetTextField(
                value = title,
                onValueChange = { title = it },
                enabled = !busy && chosen != null,
                tag = "pulls_title_field",
                placeholder = chosen.orEmpty(),
            )
        }
        item(key = "create") {
            CreateButton(
                text = stringResource(R.string.pulls_create),
                icon = painterResource(R.drawable.ic_pull_request),
                enabled = !busy && chosen != null && title.isNotBlank(),
                tag = "pulls_create",
                onClick = { chosen?.let { onCreate(it, title.trim()) } },
            )
        }
    }
}

/**
 * The create button of the worktree sheet's design (2026-12-19, owner): a 52 dp capsule, the gold gradient when it can be
 * pressed and the muted container when it cannot. The gradient fades in and out, so a change of state is a transition.
 */
@Composable
internal fun CreateButton(text: String, icon: Painter, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val goldAlpha by animateFloatAsState(if (enabled) 1f else 0f, tween(200), label = "createGold")
    val ink by animateColorAsState(if (enabled) ChatTheme.chat.onGold else ChatTheme.chat.muted, tween(200), label = "createInk")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(CircleShape)
            .background(ChatTheme.chat.toolContainer)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { testTag = tag },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .alpha(goldAlpha)
                .background(Brush.verticalGradient(listOf(ChatTheme.chat.goldBright, ChatTheme.chat.goldDeep))),
        )
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            // At large type the label takes priority over a redundant decorative icon.
            if (LocalDensity.current.fontScale < 1.5f) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                modifier = Modifier.weight(1f),
                color = ink,
                fontSize = 15.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}

/** One pull request: its number and title, then the branches, with its state. */
@Composable
private fun LocalPullRow(pull: LocalPulls.Pull, onOpen: () -> Unit) {
    PullCard(
        tag = "pulls_row_${pull.number}",
        title = stringResource(R.string.worktree_pr_line, pull.number, pull.title),
        line = stringResource(R.string.pulls_branches, pull.base, pull.compare),
        stateLabel = stateLabel(pull.state),
        stateColor = stateColor(pull.state),
        onClick = onOpen,
    )
}

/** The tag of a local pull request: green Open, red Closed (owner, 2026-12-21), purple Merged. */
@Composable
private fun stateLabel(state: LocalPulls.State): String = when (state) {
    LocalPulls.State.OPEN -> stringResource(R.string.worktree_pr_open)
    LocalPulls.State.CLOSED -> stringResource(R.string.worktree_pr_closed)
    LocalPulls.State.MERGED -> stringResource(R.string.worktree_pr_merged)
}

private fun stateColor(state: LocalPulls.State): Color = when (state) {
    LocalPulls.State.OPEN -> Green
    LocalPulls.State.CLOSED -> Red
    LocalPulls.State.MERGED -> MergedPurple
}

/** A GitHub pull request, read-only. A tap opens it on GitHub. */
@Composable
internal fun GithubPullRow(pr: PullRequest, onOpen: () -> Unit) {
    val stateLabel = when {
        pr.merged -> stringResource(R.string.worktree_pr_merged)
        pr.state == "open" -> stringResource(R.string.worktree_pr_open)
        else -> stringResource(R.string.worktree_pr_closed)
    }
    val stateColor = when {
        pr.merged -> MergedPurple
        pr.state == "open" -> Green
        // The Closed tag is red everywhere (owner, 2026-12-21), GitHub rows included.
        else -> Red
    }
    PullCard(
        tag = "worktree_pr_${pr.number}",
        title = stringResource(R.string.worktree_pr_line, pr.number, pr.title),
        line = pr.head,
        stateLabel = stateLabel,
        stateColor = stateColor,
        onClick = onOpen,
    )
}

@Composable
private fun PullCard(tag: String, title: String, line: String, stateLabel: String, stateColor: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .clickable(onClick = onClick)
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { testTag = tag },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                line,
                color = ChatTheme.chat.muted,
                fontSize = 12.sp,
                fontFamily = Mono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SheetPill(stateLabel, stateColor)
    }
}

/** One local pull request: whether it merges, its commits and its files, and the merge on request. */
@Composable
private fun PullDetailPage(
    state: LazyListState,
    detail: PullDetail?,
    busy: Boolean,
    onFile: (String) -> Unit,
    onAskMerge: () -> Unit,
    onDelete: () -> Unit,
    onUpdate: () -> Unit,
    onClosePull: () -> Unit,
    onReopen: () -> Unit,
) {
    var askDelete by remember { mutableStateOf(false) }
    if (detail == null) {
        AnimatedVisibility(visible = true, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
            Text(
                stringResource(R.string.worktree_loading),
                modifier = Modifier.padding(20.dp),
                color = ChatTheme.chat.muted,
                fontSize = 13.sp,
            )
        }
        return
    }
    val pull = detail.pull
    val c = detail.comparison
    val open = pull.state == LocalPulls.State.OPEN
    val canMerge = open && c.mergeable == PullGit.Mergeable.CLEAN && !busy
    val mergeAlpha by animateFloatAsState(if (canMerge) 1f else 0.45f, tween(200), label = "mergeAlpha")
    if (askDelete) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.pulls_delete_title),
            body = stringResource(R.string.pulls_delete_body, pull.number),
            onDismiss = { askDelete = false },
            onConfirm = {
                askDelete = false
                onDelete()
            },
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    pull.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetPill(stateLabel(pull.state), stateColor(pull.state))
                    Text(
                        stringResource(R.string.pulls_branches, pull.base, pull.compare),
                        color = ChatTheme.chat.muted,
                        fontSize = 12.sp,
                        fontFamily = Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        item(key = "check") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(tween(220))
                    .clip(CardShape)
                    .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CheckSummary(c, "")
                // Update (2026-12-19, owner): only when the pull request has commits to bring in and the branch is behind the
                // base. A pull request that says "Nothing new" has nothing to update.
                if (open && c.behind > 0 && c.commits.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(PickShape)
                            .background(ChatTheme.chat.toolContainer)
                            .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
                            .clickable(enabled = !busy, onClick = onUpdate)
                            .semantics { testTag = "pulls_update" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            stringResource(R.string.pulls_update, c.behind),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Open: merge. Closed: reopen, only when the app can reopen it. Merged: nothing to act on but the list.
                    when (pull.state) {
                        LocalPulls.State.OPEN -> Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .alpha(mergeAlpha)
                                .clip(PickShape)
                                .background(ChatTheme.chat.goldBright.copy(alpha = 0.2f))
                                .border(1.dp, ChatTheme.chat.goldBright.copy(alpha = 0.5f), PickShape)
                                .clickable(enabled = canMerge, onClick = onAskMerge)
                                .semantics { testTag = "pulls_merge" },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                stringResource(R.string.pulls_merge),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        LocalPulls.State.CLOSED -> Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .alpha(if (detail.reopenable && !busy) 1f else 0.45f)
                                .clip(PickShape)
                                .background(ChatTheme.chat.toolContainer)
                                .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
                                .clickable(enabled = detail.reopenable && !busy, onClick = onReopen)
                                .semantics { testTag = "pulls_reopen" },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                stringResource(R.string.pulls_reopen),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        LocalPulls.State.MERGED -> Spacer(Modifier.weight(1f))
                    }
                    // Close is an icon only, in a circle beside Merge (owner, 2026-12-22). It keeps GitHub's closed-PR glyph.
                    if (open) {
                        SheetCircleButton(
                            icon = painterResource(R.drawable.ic_pull_request_closed),
                            label = stringResource(R.string.pulls_close),
                            enabled = !busy,
                            tag = "pulls_close_pr",
                            tint = Red,
                            onClick = onClosePull,
                        )
                    }
                    // Trash: only for a closed or merged pull request, and it leaves the history (owner, 2026-12-21).
                    if (!open) {
                        PullDeleteButton(
                            enabled = !busy,
                            label = stringResource(R.string.pulls_delete),
                            onClick = { askDelete = true },
                        )
                    }
                }
                if (pull.state == LocalPulls.State.CLOSED && !detail.reopenable) {
                    Text(stringResource(R.string.pulls_reopen_blocked_hint), color = ChatTheme.chat.muted, fontSize = 12.sp)
                }
            }
        }

        item(key = "commits-label") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetSectionLabel(stringResource(R.string.pulls_commits))
                CountPill(c.commits.size.toString())
            }
        }
        if (c.commits.isEmpty()) {
            item(key = "commits-none") {
                Text(stringResource(R.string.pulls_no_commits), color = ChatTheme.chat.muted, fontSize = 13.sp)
            }
        } else {
            items(c.commits, key = { "c-${it.sha}" }) { commit ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        commit.subject,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GreenTag(commit.sha.take(7))
                        Text(commit.author, color = ChatTheme.chat.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item(key = "files-label") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetSectionLabel(stringResource(R.string.pulls_files))
                CountPill(c.files.size.toString())
            }
        }
        if (c.files.isEmpty()) {
            item(key = "files-none") {
                Text(stringResource(R.string.pulls_no_files), color = ChatTheme.chat.muted, fontSize = 13.sp)
            }
        } else {
            items(c.files, key = { "f-${it.path}" }) { file ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                        .clickable { onFile(file.path) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .semantics { testTag = "pulls_file_${file.path}" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        file.path,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        fontFamily = Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(stringResource(R.string.pulls_added, file.added), color = Green, fontSize = 12.sp, fontFamily = Mono)
                    Text(stringResource(R.string.pulls_removed, file.removed), color = Red, fontSize = 12.sp, fontFamily = Mono)
                }
            }
        }

    }
}

/**
 * What the check found for a comparison: clean (with the commits and files it brings), conflicts (the files named),
 * nothing new, or git's own problem. A null comparison means git could not run; its [problem] is shown instead.
 */
@Composable
private fun CheckSummary(c: PullGit.Comparison?, problem: String) {
    if (c == null) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.pulls_unknown), color = ChatTheme.chat.muted, fontSize = 14.sp)
            if (problem.isNotEmpty()) {
                Text(stringResource(R.string.pulls_problem, problem), color = MaterialTheme.colorScheme.error, fontSize = 12.sp, fontFamily = Mono)
            }
        }
        return
    }
    when (c.mergeable) {
        PullGit.Mergeable.CLEAN -> Text(
            stringResource(R.string.pulls_able, c.commits.size, c.files.size),
            color = Green,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        PullGit.Mergeable.CONFLICTS -> Text(
            stringResource(R.string.pulls_conflicts, c.conflicts.joinToString(", ").ifEmpty { "-" }),
            color = Red,
            fontSize = 14.sp,
        )
        PullGit.Mergeable.NOTHING_NEW -> Text(stringResource(R.string.pulls_nothing), color = ChatTheme.chat.muted, fontSize = 14.sp)
        PullGit.Mergeable.UNKNOWN -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.pulls_unknown), color = ChatTheme.chat.muted, fontSize = 14.sp)
            val text = c.problem.ifEmpty { problem }
            if (text.isNotEmpty()) {
                Text(stringResource(R.string.pulls_problem, text), color = MaterialTheme.colorScheme.error, fontSize = 12.sp, fontFamily = Mono)
            }
        }
    }
}

/**
 * A diff of one or more files (2026-12-22, owner): with several files, each one shows only its name, and its changes are
 * listed underneath. Added lines are green, removed lines red, and a long line wraps. Scrolls by line.
 */
@Composable
internal fun FileDiff(text: String?, modifier: Modifier = Modifier) {
    if (text == null) {
        AnimatedVisibility(visible = true, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
            Text(
                stringResource(R.string.worktree_loading),
                modifier = modifier.padding(20.dp),
                color = ChatTheme.chat.muted,
                fontSize = 13.sp,
            )
        }
        return
    }
    val items = remember(text) { diffItems(text) }
    if (items.isEmpty()) {
        Text(
            stringResource(R.string.pulls_no_diff),
            modifier = modifier.padding(20.dp),
            color = ChatTheme.chat.muted,
            fontSize = 13.sp,
        )
        return
    }
    // One style for the number and the text, so both sit on the same baseline (2026-12-20, owner: the text was too low).
    val diffStyle = remember { TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontFamily = Mono) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        itemsIndexed(items) { _, item ->
            when (item) {
                is DiffItem.File -> Text(
                    item.name,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp)
                        .semantics { testTag = "diff_file_${item.name}" },
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    fontFamily = Mono,
                    fontWeight = FontWeight.Medium,
                )
                is DiffItem.Line -> {
                    val row = item.row
                    val color = when {
                        row.text.startsWith("+") -> ChatTheme.code.diffAdded
                        row.text.startsWith("-") -> ChatTheme.code.diffRemoved
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Row(modifier = Modifier.fillMaxWidth().background(diffTint(row.text))) {
                        DiffNumber(row.number, diffStyle)
                        Spacer(Modifier.width(8.dp))
                        Text(row.text.ifEmpty { " " }, color = color, style = diffStyle, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** One row of a diff list: a file's name, or one line of a file's changes. */
private sealed interface DiffItem {
    class File(val name: String) : DiffItem
    class Line(val row: DiffRow) : DiffItem
}

/** Every named file keeps its path, even in a one-file commit whose sheet header only identifies the commit. */
private fun diffItems(text: String): List<DiffItem> {
    val files = patchFiles(text)
    return files.flatMap { file ->
        val head: List<DiffItem> = if (file.name.isNotEmpty()) listOf(DiffItem.File(file.name)) else emptyList()
        head + diffRows(file.text).map { DiffItem.Line(it) }
    }
}

/** One file of a patch: its path, and its own patch text. */
private class PatchFile(val name: String, val text: String)

private val GIT_FILE_HEADER = Regex("^diff --git a/.* b/(.*)$")

/** Splits a patch at each `diff --git` line. A patch with no such line is one file, with no name. */
private fun patchFiles(text: String): List<PatchFile> {
    val names = ArrayList<String>()
    val bodies = ArrayList<MutableList<String>>()
    for (line in text.split("\n")) {
        if (line.startsWith("diff --git ")) {
            names.add(GIT_FILE_HEADER.find(line)?.groupValues?.get(1).orEmpty())
            bodies.add(ArrayList())
        } else if (bodies.isEmpty()) {
            names.add("")
            bodies.add(ArrayList())
        }
        bodies.last().add(line)
    }
    return names.indices.map { PatchFile(names[it], bodies[it].joinToString("\n")) }
}

/** The numbered rows of one file's patch. Git's header and "no newline" lines are left out. */
private fun diffRows(patch: String): List<DiffRow> = HunkReview.parse(patch).hunks.flatMap { hunk ->
    val old = ReviewComments.oldLineNumbers(hunk)
    val new = ReviewComments.newLineNumbers(hunk)
    hunk.lines.indices
        .filterNot { hunk.lines[it].startsWith("\\") }
        .map { i ->
            val line = hunk.lines[i]
            DiffRow(if (line.startsWith("-")) old[i] else new[i], line)
        }
}

/** One line of a file's diff, with its number in the new file (null for a removed line, which is not in it). */
private data class DiffRow(val number: Int?, val text: String)

/** The trash button of a pull request: it removes the pull request from this phone, after a confirmation. */
@Composable
private fun PullDeleteButton(enabled: Boolean, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.error)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                testTag = "pulls_delete"
                contentDescription = label
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_chat_menu_delete),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onError,
            modifier = Modifier.size(24.dp).clearAndSetSemantics { },
        )
    }
}
