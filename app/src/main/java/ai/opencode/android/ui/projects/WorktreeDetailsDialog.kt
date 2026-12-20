package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.projects.WorktreeMerge
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** A worktree's changes since it forked from master. [files] is null while they load; [problem] says why they cannot be read. */
data class WorktreeDetail(
    val folder: String,
    val name: String,
    val files: List<WorktreeMerge.Change>?,
    val problem: String,
    /** Epoch seconds: the branch's first commit of its own, and its last commit. */
    val created: Long? = null,
    val last: Long? = null,
)

/** One file's diff in a worktree's details. [text] is null while it loads. */
data class WorktreeFileDiff(val folder: String, val path: String, val text: String?)

/**
 * The details of a worktree (2026-12-19, owner): the files it changed since master, with their added and removed lines.
 * Opening a file slides to its diff. It is pinned to the bottom like the other sheets, and it slides down before it closes.
 */
@Composable
fun WorktreeDetailsDialog(
    detail: WorktreeDetail,
    file: WorktreeFileDiff?,
    onFile: (String) -> Unit,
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
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visibleState = shown,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(280)) { it / 3 } + fadeIn(tween(220)),
                exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
            ) {
                DetailsSheet(detail = detail, file = file, onFile = onFile, onClose = { close() })
            }
        }
    }
}

@Composable
private fun DetailsSheet(
    detail: WorktreeDetail,
    file: WorktreeFileDiff?,
    onFile: (String) -> Unit,
    onClose: () -> Unit,
) {
    /** True on a file's diff page; false on the list of changed files. */
    var inFile by remember { mutableStateOf(false) }
    var selectedPath by remember { mutableStateOf("") }
    val changed = detail.files

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.9f)
            .clip(SheetShape)
            .background(sheetSurface())
            .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
            .navigationBarsPadding(),
    ) {
        // The header follows the page: the list has the folder name, a file has Back and its path.
        AnimatedContent(
            targetState = inFile,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
            label = "detailsHeader",
        ) { opened ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (opened) {
                    SheetCircleButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = stringResource(R.string.action_back),
                        enabled = true,
                        tag = "worktree_details_back",
                        onClick = { inFile = false },
                    )
                    Text(
                        selectedPath,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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

        // The body slides: a file comes in from the right, and going back slides out to the right.
        AnimatedContent(
            targetState = inFile,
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
                FileDiff(text = file?.takeIf { it.folder == detail.folder && it.path == selectedPath }?.text)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "where") {
                        Text(detail.folder, color = ChatTheme.chat.muted, fontSize = 11.sp, fontFamily = Mono)
                    }
                    if (detail.files != null) {
                        item(key = "dates") {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    detail.created?.let { stringResource(R.string.worktree_details_created, shortDate(it)) }
                                        ?: stringResource(R.string.worktree_details_no_own),
                                    color = ChatTheme.chat.muted,
                                    fontSize = 12.sp,
                                )
                                detail.last?.let {
                                    Text(stringResource(R.string.worktree_details_last, shortDate(it)), color = ChatTheme.chat.muted, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    item(key = "label") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SheetSectionLabel(stringResource(R.string.worktree_details_changed))
                            if (changed != null) CountPill(changed.size.toString())
                        }
                    }
                    when {
                        detail.problem.isNotEmpty() -> item(key = "problem") {
                            Text(
                                stringResource(R.string.worktree_details_problem, detail.problem),
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 13.sp,
                            )
                        }
                        changed == null -> item(key = "loading") {
                            Text(stringResource(R.string.worktree_loading), color = ChatTheme.chat.muted, fontSize = 13.sp)
                        }
                        changed.isEmpty() -> item(key = "none") {
                            Text(stringResource(R.string.worktree_details_none), color = ChatTheme.chat.muted, fontSize = 13.sp)
                        }
                        else -> itemsIndexed(changed, key = { _, c -> c.path }) { index, change ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CardShape)
                                    .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                                    .clickable {
                                        selectedPath = change.path
                                        inFile = true
                                        onFile(change.path)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .semantics { testTag = "worktree_detail_file_$index" },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    change.path,
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 12.sp,
                                    fontFamily = Mono,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(stringResource(R.string.pulls_added, change.added), color = Green, fontSize = 12.sp, fontFamily = Mono)
                                Text(stringResource(R.string.pulls_removed, change.removed), color = Red, fontSize = 12.sp, fontFamily = Mono)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A date for the details, in the phone's own format. [epochSeconds] is when git says the commit was made. */
private fun shortDate(epochSeconds: Long): String =
    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(epochSeconds * 1000))
