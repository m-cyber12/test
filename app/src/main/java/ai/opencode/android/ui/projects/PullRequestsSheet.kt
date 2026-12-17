package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.github.PullRequest
import ai.opencode.android.projects.LocalPulls
import ai.opencode.android.projects.PullGit
import ai.opencode.android.projects.WorktreeMerge
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** A branch, or a worktree that has no branch yet, offered as the compare side of a new pull request. [id] comes back as given. */
data class PullBranch(val id: String, val label: String, val badge: String? = null)

/** A local pull request with its comparison, as its detail page shows it. [mergeSha] is set once it is merged. */
data class PullDetail(val pull: LocalPulls.Pull, val comparison: PullGit.Comparison, val mergeSha: String = "")

/** The diff of one file of pull request [number]. */
data class PullDiff(val number: Int, val path: String, val text: String)

private enum class PullsPage { LIST, NEW, DETAIL, FILE }

/**
 * 2026-12-18 (owner): the pull request sheet, opened from the pull request button beside the new-branch button. It lists
 * the project's pull requests (local ones, and the GitHub ones for a GitHub project), makes a new one by choosing the base
 * and compare branches as GitHub does, and shows a pull request's commits, files, mergeability, and its merge on request.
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
    busy: Boolean,
    notice: String,
    detail: PullDetail?,
    diff: PullDiff?,
    onCreate: (base: String, compareId: String, title: String) -> Unit,
    onOpen: (Int) -> Unit,
    onMerge: (Int) -> Unit,
    onOpenFile: (Int, String) -> Unit,
    onOpenGithub: (String) -> Unit,
    onRefresh: () -> Unit,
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
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visibleState = shown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(280)) { it / 3 } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
            ) {
                PullRequestsSheet(
                    projectName = projectName,
                    localProject = localProject,
                    pulls = pulls,
                    branches = branches,
                    compareOptions = compareOptions,
                    githubPulls = githubPulls,
                    githubProblem = githubProblem,
                    showGithub = showGithub,
                    busy = busy,
                    notice = notice,
                    detail = detail,
                    diff = diff,
                    onCreate = onCreate,
                    onOpen = onOpen,
                    onMerge = onMerge,
                    onOpenFile = onOpenFile,
                    onOpenGithub = onOpenGithub,
                    onRefresh = onRefresh,
                    onClose = { close() },
                )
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
    busy: Boolean,
    notice: String,
    detail: PullDetail?,
    diff: PullDiff?,
    onCreate: (String, String, String) -> Unit,
    onOpen: (Int) -> Unit,
    onMerge: (Int) -> Unit,
    onOpenFile: (Int, String) -> Unit,
    onOpenGithub: (String) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    var page by remember { mutableStateOf(PullsPage.LIST) }
    var selected by remember { mutableStateOf(0) }
    var selectedPath by remember { mutableStateOf("") }
    var askMerge by remember { mutableStateOf(false) }

    // A new pull request opens on its own detail page, once it exists.
    LaunchedEffect(detail?.pull?.number) {
        val made = detail
        if (page == PullsPage.NEW && made != null) {
            selected = made.pull.number
            page = PullsPage.DETAIL
        }
    }

    val titleText = when (page) {
        PullsPage.LIST -> stringResource(R.string.pulls_title)
        PullsPage.NEW -> stringResource(R.string.pulls_new_title)
        PullsPage.DETAIL -> stringResource(R.string.pulls_number, selected)
        PullsPage.FILE -> selectedPath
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (page == PullsPage.LIST) {
                Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        titleText,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(projectName, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1)
                }
                SheetCircleButton(
                    icon = Icons.Filled.Refresh,
                    label = stringResource(R.string.worktree_refresh),
                    enabled = !busy,
                    tag = "pulls_refresh",
                    onClick = onRefresh,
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
                    titleText,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = if (page == PullsPage.FILE) Mono else null,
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
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        when (page) {
            PullsPage.LIST -> PullList(
                localProject = localProject,
                pulls = pulls,
                canCreate = localProject && !busy && compareOptions.isNotEmpty(),
                githubPulls = githubPulls,
                githubProblem = githubProblem,
                showGithub = showGithub,
                notice = notice,
                onNew = { page = PullsPage.NEW },
                onOpen = { number ->
                    selected = number
                    page = PullsPage.DETAIL
                    onOpen(number)
                },
                onOpenGithub = onOpenGithub,
            )
            PullsPage.NEW -> NewPull(
                branches = branches,
                compareOptions = compareOptions,
                busy = busy,
                onCreate = onCreate,
            )
            PullsPage.DETAIL -> PullDetailPage(
                detail = detail?.takeIf { it.pull.number == selected },
                busy = busy,
                notice = notice,
                onFile = { path ->
                    selectedPath = path
                    page = PullsPage.FILE
                    onOpenFile(selected, path)
                },
                onRefresh = { onOpen(selected) },
                onAskMerge = { askMerge = true },
            )
            PullsPage.FILE -> FileDiff(
                diff = diff?.takeIf { it.number == selected && it.path == selectedPath },
            )
        }
    }

    val current = detail?.takeIf { it.pull.number == selected }
    if (askMerge && current != null) {
        AlertDialog(
            onDismissRequest = { askMerge = false },
            title = { Text(stringResource(R.string.pulls_merge_title, current.pull.base)) },
            text = {
                Text(
                    stringResource(
                        R.string.pulls_merge_body,
                        current.comparison.commits.size,
                        current.pull.compare,
                        current.pull.base,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askMerge = false
                    onMerge(current.pull.number)
                }) {
                    Text(stringResource(R.string.pulls_merge_confirm), color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { askMerge = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun PullList(
    localProject: Boolean,
    pulls: List<LocalPulls.Pull>,
    canCreate: Boolean,
    githubPulls: List<PullRequest>?,
    githubProblem: String,
    showGithub: Boolean,
    notice: String,
    onNew: () -> Unit,
    onOpen: (Int) -> Unit,
    onOpenGithub: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "new") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .alpha(if (canCreate) 1f else 0.45f)
                        .clip(PickShape)
                        .background(ChatTheme.chat.toolContainer)
                        .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
                        .clickable(enabled = canCreate, onClick = onNew)
                        .semantics { testTag = "pulls_new" }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_pull_request),
                        contentDescription = null,
                        tint = ChatTheme.chat.onToolContainer,
                        modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                    )
                    Text(
                        stringResource(R.string.pulls_new),
                        modifier = Modifier.padding(start = 10.dp),
                        color = ChatTheme.chat.onToolContainer,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (!localProject) {
                    Text(stringResource(R.string.pulls_github_only), color = ChatTheme.chat.muted, fontSize = 13.sp)
                } else {
                    Text(stringResource(R.string.pulls_local_note), color = ChatTheme.chat.muted, fontSize = 12.sp)
                }
            }
        }

        if (localProject) {
            item(key = "local-label") { SheetSectionLabel(stringResource(R.string.pulls_title)) }
            if (pulls.isEmpty()) {
                item(key = "local-none") {
                    Text(stringResource(R.string.pulls_none), color = ChatTheme.chat.muted, fontSize = 13.sp)
                }
            } else {
                items(pulls, key = { "local-${it.number}" }) { pull -> LocalPullRow(pull = pull, onOpen = { onOpen(pull.number) }) }
            }
        }

        if (showGithub) {
            item(key = "github-label") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetSectionLabel(stringResource(R.string.pulls_github_section))
                    if (githubPulls != null) CountPill(githubPulls.size.toString())
                }
            }
            if (githubPulls != null) {
                items(githubPulls, key = { "gh-${it.number}" }) { pr -> GithubPullRow(pr = pr, onOpen = { onOpenGithub(pr.url) }) }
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

        if (notice.isNotEmpty()) {
            item(key = "notice") { Text(notice, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}

/** The New pull request page: a base branch and a compare branch, as on GitHub, then a title and Create. */
@Composable
private fun NewPull(
    branches: List<String>,
    compareOptions: List<PullBranch>,
    busy: Boolean,
    onCreate: (String, String, String) -> Unit,
) {
    var base by remember { mutableStateOf(branches.firstOrNull { it == WorktreeMerge.MAIN } ?: branches.firstOrNull().orEmpty()) }
    var compareId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    val choices = compareOptions.filter { it.id != base }
    val compare = choices.firstOrNull { it.id == compareId } ?: choices.firstOrNull()
    val ready = base.isNotEmpty() && compare != null && !busy

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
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
                onPick = { picked ->
                    base = picked
                    if (compareId == picked) compareId = ""
                },
            )
        }
        item(key = "compare-label") { SheetFieldLabel(stringResource(R.string.pulls_compare)) }
        item(key = "compare") {
            DropdownField(
                iconPainter = painterResource(R.drawable.ic_worktree_branch),
                text = compare?.label ?: stringResource(R.string.pulls_pick_compare),
                filled = compare != null,
                enabled = choices.isNotEmpty() && !busy,
                tag = "pulls_compare_pick",
                options = choices.map { PickOption(it.id, it.label, it.badge) },
                onPick = { compareId = it },
                badge = compare?.badge,
            )
        }
        item(key = "title-label") { SheetFieldLabel(stringResource(R.string.pulls_title_field)) }
        item(key = "title") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(PickShape)
                    .background(ChatTheme.chat.toolContainer)
                    .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (title.isEmpty()) {
                    Text(
                        compare?.label.orEmpty(),
                        color = ChatTheme.chat.muted,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = title,
                    onValueChange = { title = it.replace('\n', ' ') },
                    singleLine = true,
                    enabled = !busy,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
                    cursorBrush = SolidColor(ChatTheme.chat.goldBright),
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "pulls_title_field" },
                )
            }
        }
        if (base.isNotEmpty() && compare != null && compare.id == base) {
            item(key = "same") { Text(stringResource(R.string.pulls_same), color = ChatTheme.chat.muted, fontSize = 13.sp) }
        }
        item(key = "create") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .alpha(if (ready) 1f else 0.45f)
                    .clip(PickShape)
                    .background(ChatTheme.chat.goldBright.copy(alpha = 0.2f))
                    .border(1.dp, ChatTheme.chat.goldBright.copy(alpha = 0.5f), PickShape)
                    .clickable(enabled = ready) {
                        val chosen = compare ?: return@clickable
                        onCreate(base, chosen.id, title.trim().ifEmpty { chosen.label })
                    }
                    .semantics { testTag = "pulls_create" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    stringResource(R.string.pulls_create),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/** One pull request: its number and title, then the branches, with its state. */
@Composable
private fun LocalPullRow(pull: LocalPulls.Pull, onOpen: () -> Unit) {
    val stateLabel = if (pull.state == LocalPulls.State.MERGED) {
        stringResource(R.string.worktree_pr_merged)
    } else {
        stringResource(R.string.worktree_pr_open)
    }
    val stateColor = if (pull.state == LocalPulls.State.MERGED) MaterialTheme.colorScheme.primary else Green
    PullCard(
        tag = "pulls_row_${pull.number}",
        title = stringResource(R.string.worktree_pr_line, pull.number, pull.title),
        line = stringResource(R.string.pulls_branches, pull.base, pull.compare),
        stateLabel = stateLabel,
        stateColor = stateColor,
        onClick = onOpen,
    )
}

/** A GitHub pull request, read-only. A tap opens it on GitHub. */
@Composable
private fun GithubPullRow(pr: PullRequest, onOpen: () -> Unit) {
    val stateLabel = when {
        pr.merged -> stringResource(R.string.worktree_pr_merged)
        pr.state == "open" -> stringResource(R.string.worktree_pr_open)
        else -> stringResource(R.string.worktree_pr_closed)
    }
    val stateColor = when {
        pr.merged -> MaterialTheme.colorScheme.primary
        pr.state == "open" -> Green
        else -> ChatTheme.chat.muted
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
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
            .clickable(onClick = onClick)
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
    detail: PullDetail?,
    busy: Boolean,
    notice: String,
    onFile: (String) -> Unit,
    onRefresh: () -> Unit,
    onAskMerge: () -> Unit,
) {
    if (detail == null) {
        Text(
            stringResource(R.string.worktree_loading),
            modifier = Modifier.padding(20.dp),
            color = ChatTheme.chat.muted,
            fontSize = 13.sp,
        )
        return
    }
    val pull = detail.pull
    val c = detail.comparison
    val merged = pull.state == LocalPulls.State.MERGED
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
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
                    SheetPill(
                        if (merged) stringResource(R.string.worktree_pr_merged) else stringResource(R.string.worktree_pr_open),
                        if (merged) MaterialTheme.colorScheme.primary else Green,
                    )
                    Text(stringResource(R.string.pulls_branches, pull.base, pull.compare), color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        item(key = "check") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MergeCheckText(pull = pull, comparison = c, mergeSha = detail.mergeSha)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!merged) {
                        val canMerge = c.mergeable == PullGit.Mergeable.CLEAN && !busy
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .alpha(if (canMerge) 1f else 0.45f)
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
                    }
                    SheetCircleButton(
                        icon = Icons.Filled.Refresh,
                        label = stringResource(R.string.pulls_check_again),
                        enabled = !busy,
                        tag = "pulls_check",
                        onClick = onRefresh,
                    )
                }
            }
        }

        item(key = "commits-label") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        if (notice.isNotEmpty()) {
            item(key = "notice") { Text(notice, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}

/** What the app found when it checked the merge: clean, conflicts (named), nothing new, or merged. */
@Composable
private fun MergeCheckText(pull: LocalPulls.Pull, comparison: PullGit.Comparison, mergeSha: String) {
    if (pull.state == LocalPulls.State.MERGED) {
        Text(stringResource(R.string.pulls_merged_into, pull.base), color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
        if (mergeSha.isNotEmpty()) GreenTag(mergeSha.take(7))
        return
    }
    when (comparison.mergeable) {
        PullGit.Mergeable.CLEAN -> Text(stringResource(R.string.pulls_able), color = Green, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        PullGit.Mergeable.CONFLICTS -> Text(
            stringResource(R.string.pulls_conflicts, comparison.conflicts.joinToString(", ").ifEmpty { "-" }),
            color = Red,
            fontSize = 14.sp,
        )
        PullGit.Mergeable.NOTHING_NEW -> Text(stringResource(R.string.pulls_nothing), color = ChatTheme.chat.muted, fontSize = 14.sp)
        PullGit.Mergeable.UNKNOWN -> Text(stringResource(R.string.pulls_unknown), color = ChatTheme.chat.muted, fontSize = 14.sp)
    }
}

/** One file's diff: added lines green, removed lines red, hunks muted. Scrolls by line. */
@Composable
private fun FileDiff(diff: PullDiff?) {
    if (diff == null) {
        Text(
            stringResource(R.string.worktree_loading),
            modifier = Modifier.padding(20.dp),
            color = ChatTheme.chat.muted,
            fontSize = 13.sp,
        )
        return
    }
    val lines = remember(diff) { diff.text.lines() }
    if (lines.all { it.isBlank() }) {
        Text(
            stringResource(R.string.pulls_no_diff),
            modifier = Modifier.padding(20.dp),
            color = ChatTheme.chat.muted,
            fontSize = 13.sp,
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
    ) {
        itemsIndexed(lines) { _, line ->
            val color = when {
                line.startsWith("+++") || line.startsWith("---") -> ChatTheme.chat.muted
                line.startsWith("+") -> Green
                line.startsWith("-") -> Red
                line.startsWith("@@") -> ChatTheme.chat.muted
                else -> MaterialTheme.colorScheme.onSurface
            }
            Text(line, color = color, fontSize = 12.sp, fontFamily = Mono)
        }
    }
}
