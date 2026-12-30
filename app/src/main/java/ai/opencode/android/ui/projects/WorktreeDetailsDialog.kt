package ai.opencode.android.ui.projects

import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import ai.opencode.android.R
import ai.opencode.android.projects.PullGit
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.common.LoadingDots
import ai.opencode.android.ui.theme.ChatTheme
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

/**
 * A branch's commits, newest first, the initial commit included. [commits] is null while they load; [problem] says why
 * they cannot be read. [dates] are the branch's created and last commit times; [pulls] counts the pull requests that use
 * the branch (2026-12-21, owner: the details table).
 */
data class WorktreeDetail(
    val folder: String,
    val name: String,
    val commits: List<PullGit.Commit>?,
    val problem: String,
    val dates: PullGit.BranchDates? = null,
    val pulls: Int = 0,
)

/** One commit's changes in a worktree's details. [text] is null while it loads. */
data class WorktreeCommitDiff(val folder: String, val sha: String, val text: String?)

/**
 * The details of a branch (2026-12-20, owner; table 2026-12-21): a table of its dates, its pull requests and its commit
 * count. Tapping the commit count shows the commits, and tapping a commit slides to its changes. It is pinned to the
 * bottom like the other sheets, and it slides down before it closes.
 */
@Composable
fun WorktreeDetailsDialog(
    detail: WorktreeDetail,
    commit: WorktreeCommitDiff?,
    onCommit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val shown = remember { MutableTransitionState(false) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(Unit) { shown.targetState = true }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState) {
            val action = afterClose
            afterClose = null
            action?.invoke()
        }
    }
    fun close() {
        afterClose = onDismiss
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
                DetailsSheet(detail = detail, commit = commit, onCommit = onCommit, onClose = { close() })
            }
        }
    }
}

@Composable
private fun DetailsSheet(
    detail: WorktreeDetail,
    commit: WorktreeCommitDiff?,
    onCommit: (String) -> Unit,
    onClose: () -> Unit,
) {
    /** True on a commit's page; false on the list of commits. */
    var inCommit by remember { mutableStateOf(false) }
    var selectedSha by remember { mutableStateOf("") }
    /** The commit list is hidden until the commit count is tapped (owner, 2026-12-21). */
    var commitsShown by remember { mutableStateOf(false) }
    /** The rows stay in the list while it collapses, so they can leave with a transition (2026-12-23, owner). */
    var commitRows by remember { mutableStateOf(false) }
    LaunchedEffect(commitsShown) {
        if (commitsShown) {
            commitRows = true
        } else {
            delay(LEAVE_MS)
            commitRows = false
        }
    }
    /** The list keeps its scroll while a commit is open and comes back (2026-12-23, owner). */
    val listState = rememberLazyListState()
    val commits = detail.commits
    /** The commits already animated in since the list was opened; a row scrolled back into view does not animate again. */
    val revealed = remember(commitsShown) { HashSet<String>() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.9f)
            .clip(SheetShape)
            .background(sheetSurface())
            .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
            .navigationBarsPadding(),
    ) {
        // The header follows the page: the list has the branch name, a commit has Back and its id.
        AnimatedContent(
            targetState = inCommit,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
            label = "detailsHeader",
        ) { opened ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (opened) {
                    SheetCircleButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = stringResource(R.string.action_back),
                        enabled = true,
                        tag = "worktree_details_back",
                        onClick = { inCommit = false },
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        val subject = detail.commits?.firstOrNull { it.sha == selectedSha }?.subject.orEmpty()
                        if (subject.isNotEmpty()) {
                            Text(
                                subject,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            selectedSha.take(7),
                            color = ChatTheme.chat.muted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            fontFamily = Mono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            stringResource(R.string.worktree_details_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(detail.name, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                SheetCircleButton(
                    icon = Icons.Filled.Close,
                    label = stringResource(R.string.worktree_close),
                    enabled = true,
                    tag = "worktree_details_close",
                    onClick = onClose,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        // The body slides: a commit comes in from the right, and going back slides out to the right.
        AnimatedContent(
            targetState = inCommit,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                if (targetState) {
                    (slideInHorizontally(tween(260)) { it / 5 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(220)) { -it / 5 } + fadeOut(tween(160)))
                } else {
                    (slideInHorizontally(tween(260)) { -it / 5 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(220)) { it / 5 } + fadeOut(tween(160)))
                }
            },
            label = "detailsBody",
        ) { opened ->
            if (opened) {
                val patch = commit?.takeIf { it.folder == detail.folder && it.sha == selectedSha }?.text
                // The loaded marker is evidence of an actual commit patch, not an empty/loading/error state.
                FileDiff(text = patch, modifier = Modifier.semantics {
                    testTag = if (patch?.contains("diff --git ") == true) "worktree_details_diff" else "worktree_details_diff_pending"
                })
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "table") {
                        DetailsTable(detail, commitsShown, onCommits = { commitsShown = !commitsShown })
                    }
                    // The commits are lazy and shown only once the count is tapped: a branch can have hundreds (2026-12-21).
                    if (commitRows) {
                        when {
                            detail.problem.isNotEmpty() -> item(key = "problem") {
                                RevealRow("problem", commitsShown, revealed) {
                                    Text(
                                        stringResource(R.string.worktree_details_problem, detail.problem),
                                        color = MaterialTheme.colorScheme.error,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                            // The commits load late: the loading line gives way to rows that each come in with a transition.
                            commits == null -> item(key = "loading") {
                                RevealRow("loading", commitsShown, revealed) {
                                    Text(stringResource(R.string.worktree_loading), color = ChatTheme.chat.muted, fontSize = 13.sp)
                                }
                            }
                            commits.isEmpty() -> item(key = "none") {
                                RevealRow("none", commitsShown, revealed) {
                                    Text(stringResource(R.string.pulls_no_commits), color = ChatTheme.chat.muted, fontSize = 13.sp)
                                }
                            }
                            else -> items(commits, key = { it.sha }) { entry ->
                                RevealRow(entry.sha, commitsShown, revealed) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(CardShape)
                                            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                                            .clickable {
                                                selectedSha = entry.sha
                                                inCommit = true
                                                onCommit(entry.sha)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
                                            .semantics { testTag = "worktree_detail_commit_${entry.sha.take(7)}" },
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            entry.subject,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 14.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        GreenTag(entry.sha.take(7))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** How long the rows take to leave; the list is removed after it (2026-12-23). */
private const val LEAVE_MS = 260L

/**
 * A row of the commit list that comes in with a transition, and leaves with one when the list collapses (2026-12-22 and
 * 2026-12-23, owner). [revealed] holds the rows already shown, so a row scrolled back into view does not animate again.
 */
@Composable
private fun RevealRow(id: String, visible: Boolean, revealed: MutableSet<String>, content: @Composable () -> Unit) {
    val shown = remember(id) { MutableTransitionState(visible && id in revealed) }
    LaunchedEffect(id, visible) {
        if (visible) revealed += id
        shown.targetState = visible
    }
    AnimatedVisibility(
        visibleState = shown,
        enter = fadeIn(tween(200)) + expandVertically(tween(220)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
    ) {
        content()
    }
}

/** The branch's table (2026-12-21, owner): when it was made, its last commit, its pull requests and its commits. */
@Composable
private fun DetailsTable(detail: WorktreeDetail, commitsShown: Boolean, onCommits: () -> Unit) {
    // Until the details are read, each value is loading dots, not "Unknown" (2026-12-22, owner). "Unknown" is for a
    // value git could not give once the read has finished.
    val loaded = detail.commits != null
    val unknown = stringResource(R.string.worktree_details_unknown)
    val made = if (!loaded) null else detail.dates?.made?.let { shortDate(it) } ?: unknown
    val context = LocalContext.current
    val updated = if (!loaded) null else detail.dates?.lastCommit?.let { relativeOrDate(context, it) } ?: unknown
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape),
    ) {
        DetailsField(stringResource(R.string.worktree_details_made), made, "worktree_details_made")
        Divider()
        DetailsField(stringResource(R.string.worktree_details_updated), updated, "worktree_details_updated")
        Divider()
        DetailsField(
            stringResource(R.string.worktree_details_pulls),
            if (loaded) detail.pulls.toString() else null,
            "worktree_details_pulls",
        )
        Divider()
        DetailsField(
            label = stringResource(R.string.worktree_details_commit_count),
            value = detail.commits?.size?.toString(),
            tag = "worktree_details_commits",
            expanded = commitsShown,
            onClick = onCommits,
        )
    }
}

@Composable
internal fun DetailsField(label: String, value: String?, tag: String, expanded: Boolean? = null, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { testTag = tag },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f), color = ChatTheme.chat.muted, fontSize = 13.sp)
        // A value that arrives (or changes) comes in with a transition, and leaves the same way (2026-12-22, owner).
        // A null value is still loading: its three dots move until it arrives.
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(220))) togetherWith
                    (slideOutVertically(tween(160)) { it / 2 } + fadeOut(tween(160)))
            },
            label = "detailsValue",
        ) { shown ->
            if (shown == null) {
                LoadingDots(color = ChatTheme.chat.muted)
            } else {
                Text(shown, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (expanded != null) {
            // The arrow turns to show the list is open, as the other expanders do.
            val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(220), label = "detailsArrow")
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = ChatTheme.chat.muted,
                modifier = Modifier.size(20.dp).rotate(turn).clearAndSetSemantics { },
            )
        }
    }
}

@Composable
internal fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))
}

/**
 * When the last commit was made (2026-12-21, owner): "Today", "Yesterday" or "N days ago" while it is within a year, the
 * date once it is older than that.
 */
internal fun relativeOrDate(context: Context, epochSeconds: Long): String {
    val day = Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).toLocalDate()
    val days = ChronoUnit.DAYS.between(day, LocalDate.now()).coerceAtLeast(0)
    return when {
        days > 365 -> shortDate(epochSeconds)
        days == 0L -> context.getString(R.string.worktree_details_today)
        days == 1L -> context.getString(R.string.worktree_details_yesterday)
        else -> context.resources.getQuantityString(R.plurals.worktree_details_days_ago, days.toInt(), days.toInt())
    }
}

/** A date for the details, in the phone's own format. [epochSeconds] is when git says the commit was made. */
private fun shortDate(epochSeconds: Long): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(epochSeconds * 1000))
