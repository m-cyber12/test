package ai.opencode.android.ui.changes

import android.content.Context
import ai.opencode.android.R
import ai.opencode.android.client.HunkReview
import ai.opencode.android.client.HunkWriter
import ai.opencode.android.client.ReviewComments
import ai.opencode.android.client.WorkLog
import ai.opencode.android.ui.common.AppTopBar
import ai.opencode.android.ui.common.EmptyState
import ai.opencode.android.ui.common.ProjectTab
import ai.opencode.android.ui.common.ProjectTabs
import ai.opencode.android.ui.common.ReviewCommentDialog
import ai.opencode.android.ui.common.ReviewCommentEditDialog
import ai.opencode.android.ui.common.ReviewCommentLine
import ai.opencode.android.ui.common.StatusPill
import ai.opencode.android.ui.common.relativeTimeLabel
import ai.opencode.android.ui.markdown.CodeBlock
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.border
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 2026-12-04 (desktop parity, REV-01): what the Changes screen may ask for hunk reviews. */
data class HunkActions(
    /**
     * Keep (reject = false) or Reject (reject = true) one hunk, written to the file at once. The outcome and the rejected
     * hunks the file now reflects come back on the main thread.
     */
    val setRejected: (WorkLog.Change, List<String>, Int, Boolean, (HunkWriter.Outcome, Set<Int>) -> Unit) -> Unit,
    /** The review's hunks for this change: the line diff of the edit, or the server's patch when that is not possible. */
    val reviewOf: (WorkLog.Change, List<String>, (HunkReview.FilePatch) -> Unit) -> Unit,
    /** The hunks the review has rejected for this change, as saved on disk. */
    val rejectedOf: (WorkLog.Change) -> Set<Int>,
    /**
     * Puts the review text into the chat's draft for the user to send (REV-02). The first argument is the change's key,
     * so its comments can be cleared once the chat actually sends the review (audit F4).
     */
    val sendReview: (String, List<ReviewComments.Comment>) -> Unit,
) {
    companion object {
        val NONE = HunkActions(
            setRejected = { _, _, _, _, _ -> },
            reviewOf = { change, _, done -> done(HunkReview.parse(change.patch)) },
            rejectedOf = { _ -> emptySet() },
            sendReview = { _, _ -> },
        )
    }
}

/**
 * v7: the CHANGES surface - what the agent did to the files, stage by stage.
 *
 * Each assistant turn that touched a file is one stage card: when it ran, which
 * files it wrote or edited, the per-file +/- counts the server computed, and the
 * patch itself one tap away. Newest stage first, because the question this page
 * answers is "what just changed".
 *
 * Pure function of [WorkLog.TurnChanges] + callbacks, like every other screen -
 * no repository, no runtime, so the Compose gates can render it from fabricated
 * state.
 */
@Composable
fun ChangesScreen(
    projectName: String,
    turns: List<WorkLog.TurnChanges>,
    /** v9.41 (owner item 17): tab page - no navigation button. */
    onBack: (() -> Unit)?,
    onSelectTab: (ProjectTab) -> Unit,
    /** 2026-12-04 (desktop parity, REV-01): Keep and Reject for hunk reviews. */
    hunkActions: HunkActions = HunkActions.NONE,
    /**
     * 2026-12-05 (owner: a vertical timeline): the session's prompts, newest first, drawn as a timeline beside the cards.
     * Null shows the plain list of stages.
     */
    checkpoints: List<WorkLog.Checkpoint>? = null,
    /** The user message the files were restored to, or "" when the session is at its latest state. */
    restoredFrom: String = "",
    /** False while the agent runs: the timeline cannot be used then. */
    timelineEnabled: Boolean = true,
    /** 2026-12-09 (owner: no notice appeared): the result of the last restore or return, shown on this page. */
    notice: String = "",
    /** The last error of a restore or return, shown on this page; it used to reach no screen. */
    error: String = "",
    /** Restore the files to before the prompt with this user message id. */
    onGoBack: (String) -> Unit = {},
    /** REV-03 (2026-12-09, owner: a menu on each prompt): open a new session copied from the history before this prompt. */
    onFork: (String) -> Unit = {},
    onReturnToLatest: () -> Unit = {},
    /** A restore paused because another chat in this folder would be overwritten; null when there is none. */
    restoreWarning: ai.opencode.android.client.RestoreWarning? = null,
    onRestoreAnyway: () -> Unit = {},
    onDismissRestoreWarning: () -> Unit = {},
    /** 2026-12-05 (owner: trim the chat): when on, going back also removes the later prompts from the chat. */
    trimChat: Boolean = false,
    onSetTrimChat: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    var restoring by remember { mutableStateOf<RestoreAsk?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize().semantics { testTag = "changes_screen" }) {
        AppTopBar(
            title = stringResource(R.string.changes_title),
            subtitle = projectName,
            onBack = null,
            actions = {
                if (checkpoints != null) {
                    IconButton(
                        onClick = { settingsOpen = true },
                        modifier = Modifier.semantics { testTag = "changes_timeline_settings" },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.changes_timeline_settings_open),
                        )
                    }
                }
            },
        )
        if (turns.isEmpty() && checkpoints.isNullOrEmpty()) {
            EmptyState(
                title = stringResource(R.string.changes_empty_title),
                body = stringResource(R.string.changes_empty_body),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
            )
        } else {
            // 2026-12-05 (owner: Keep and Reject on earlier diffs too): every diff offers its hunks. The later edits to the
            // same file are passed, so an earlier hunk can be undone without touching them.
            val laterOf = remember(turns) { WorkLog.laterPatches(turns) }
            val prompts = checkpoints
            if (prompts == null) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    items(
                        count = turns.size,
                        key = { turns[it].messageID },
                    ) { index ->
                        TurnCard(turns[index], now, hunkActions, laterOf)
                        Spacer(Modifier.height(12.dp))
                    }
                }
            } else {
                TrimChatRow(trimChat = trimChat, onSetTrimChat = onSetTrimChat)
                // 2026-12-12 (owner): notices and errors are bubbles now (see NoticeBubbles), not lines above the timeline.
                TimelineHeader(enabled = timelineEnabled)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    items(
                        count = prompts.size,
                        key = { prompts[it].userMessageID },
                    ) { index ->
                        val checkpoint = prompts[index]
                        // Prompts are newest first. The marker is the user message the files were restored to: that prompt
                        // and the ones newer than it are undone. The prompt just older than the marker is the current point.
                        val markerAt = if (restoredFrom.isEmpty()) -1 else prompts.indexOfFirst { it.userMessageID == restoredFrom }
                        val undone = markerAt >= 0 && index <= markerAt
                        // 2026-12-12 (audit R1): when the files were restored to a prompt that is not in this list (trimmed away, or a
                        // fork), no prompt is marked current. The old rule marked the newest prompt, which was wrong.
                        val current = when {
                            restoredFrom.isEmpty() -> index == 0
                            markerAt < 0 -> false
                            else -> index == markerAt + 1
                        }
                        val oldest = index == prompts.lastIndex
                        // 2026-12-06 (owner): every prompt's circle keeps that prompt's diff and undoes the newer prompts.
                        // The newest prompt has none, so its circle returns to the latest state.
                        // 2026-12-09 (owner): moving between prompts is easy, so going back needs no question. It asks
                        // only when trim prompts is on, because then the later prompts are removed for good.
                        val askGoBack: () -> Unit = {
                            when {
                                index == 0 -> onReturnToLatest()
                                trimChat -> restoring = RestoreAsk(prompts[index - 1].userMessageID, undoAll = false)
                                else -> onGoBack(prompts[index - 1].userMessageID)
                            }
                        }
                        // 2026-12-06 (owner): one circle at the bottom of the oldest prompt undoes every prompt.
                            CheckpointRow(
                            checkpoint = checkpoint,
                            first = index == 0,
                            undone = undone,
                            current = current,
                            enabled = timelineEnabled && !current,
                            now = now,
                            laterOf = laterOf,
                            hunkActions = hunkActions,
                            onAskGoBack = askGoBack,
                            // Only a prompt the server knows can be forked; a local stand-in has no server id.
                            forkEnabled = timelineEnabled,
                            onFork = if (WorkLog.isServerMessageId(checkpoint.userMessageID)) {
                                { onFork(checkpoint.userMessageID) }
                            } else {
                                null
                            },
                            onAskUndoAll = null,
                            undoAllEnabled = timelineEnabled && markerAt != index,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
        // v8: the surfaces live in a bottom bar now - same tags as the v7 strip.
        ProjectTabs(current = ProjectTab.CHANGES, onSelect = onSelectTab)
    }
    if (settingsOpen) {
        // 2026-12-06 (owner): the trim switch moved to the timeline; this dialog stays for further options.
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text(stringResource(R.string.changes_timeline_settings_title)) },
            text = {
                Text(
                    text = stringResource(R.string.changes_timeline_settings_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ChatTheme.chat.muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { settingsOpen = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
    restoreWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = onDismissRestoreWarning,
            title = { Text(stringResource(R.string.changes_overwrite_title)) },
            text = {
                // One line per chat, so a long prompt title does not run into the question.
                val intro = stringResource(
                    if (warning.chats.size == 1) R.string.changes_overwrite_intro_one else R.string.changes_overwrite_intro_many,
                )
                val items = warning.chats.map { stringResource(R.string.changes_overwrite_item, it) }
                val outro = stringResource(R.string.changes_overwrite_outro)
                Text((listOf(intro) + items + listOf("", outro)).joinToString("\n"))
            },
            confirmButton = {
                TextButton(
                    onClick = onRestoreAnyway,
                    modifier = Modifier.semantics { testTag = "changes_overwrite_confirm" },
                ) {
                    Text(stringResource(R.string.changes_overwrite_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRestoreWarning) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    restoring?.let { ask ->
        val bodyRes = when {
            ask.undoAll && trimChat -> R.string.changes_timeline_undo_all_body_trim
            ask.undoAll -> R.string.changes_timeline_undo_all_body
            else -> R.string.changes_timeline_restore_body_trim
        }
        AlertDialog(
            onDismissRequest = { restoring = null },
            title = { Text(stringResource(if (ask.undoAll) R.string.changes_timeline_undo_all_title else R.string.changes_timeline_restore_title)) },
            text = { Text(stringResource(bodyRes)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        restoring = null
                        onGoBack(ask.userMessageID)
                    },
                    modifier = Modifier.semantics { testTag = "changes_restore_confirm" },
                ) {
                    Text(stringResource(R.string.changes_timeline_restore_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { restoring = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun TurnCard(
    turn: WorkLog.TurnChanges,
    now: Long,
    hunkActions: HunkActions,
    laterOf: Map<String, List<String>>,
) {
    val chat = ChatTheme.chat
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { testTag = "changes_turn_${turn.messageID}" },
        color = chat.toolContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, chat.toolBorder),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.changes_turn_label, turn.turnIndex),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (turn.atMs > 0) {
                    Text(
                        text = relativeTimeLabel(turn.atMs, now),
                        style = MaterialTheme.typography.labelSmall,
                        color = chat.muted,
                    )
                }
            }
            val createdCount = turn.changes.count { isCreated(it) }
            val edited = turn.changes.filterNot { isCreated(it) }
            Spacer(Modifier.height(2.dp))
            Row {
                if (edited.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.changes_turn_files, edited.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = chat.muted,
                    )
                    Spacer(Modifier.width(10.dp))
                    PlusMinus(edited.sumOf { it.additions }, edited.sumOf { it.deletions })
                }
                if (createdCount > 0) {
                    if (edited.isNotEmpty()) Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.changes_turn_created, createdCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = chat.success,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Column {
                for (i in turn.changes.indices) {
                    val change = turn.changes[i]
                    if (isCreated(change)) {
                        CreatedFileCard(change, hunkActions)
                    } else {
                        ChangeRow(change, hunkActions, later = laterOf[change.partId].orEmpty())
                    }
                    if (i != turn.changes.lastIndex) Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

/** 2026-12-04 (owner): a created file is its own card, so it never reads as an edit to review. */
private fun isCreated(change: WorkLog.Change): Boolean = HunkReview.isNewFile(HunkReview.parse(change.patch))

/** The file's lines, read back from a created file's patch (its `+` lines). */
private fun createdContents(patch: String): List<String> =
    patch.lines().filter { it.startsWith("+") && !it.startsWith("+++ ") }.map { it.substring(1) }

/**
 * 2026-12-04 (owner): a file the agent created is shown in its own card, labelled Created, with its size and, on
 * request, its contents. It has no Keep or Reject, because a new file is not reviewed hunk by hunk.
 * 2026-12-05 (owner): the card is closed by default, and each line of the contents can be commented on, as a hunk's
 * lines can. The comments go to the chat as a review, with the same Send as the hunks.
 */
@Composable
private fun CreatedFileCard(change: WorkLog.Change, hunkActions: HunkActions) {
    val chat = ChatTheme.chat
    var isOpen by rememberSaveable(change.partId) { mutableStateOf(false) }
    val contents = remember(change.patch) { createdContents(change.patch) }
    var comments by remember(change.partId) { mutableStateOf(ReviewComments.Store.all(change.partId)) }
    var commenting by remember(change.partId) { mutableStateOf<Pair<Int, String>?>(null) }
    var draftComment by remember(change.partId) { mutableStateOf("") }
    var editing by remember(change.partId) { mutableStateOf<ReviewComments.Comment?>(null) }
    val toggleLabel = stringResource(
        if (isOpen) R.string.chat_tool_collapse else R.string.chat_tool_expand,
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, chat.success),
        modifier = Modifier.fillMaxWidth().semantics { testTag = "changes_created_${change.partId}" },
    ) {
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clickable { isOpen = !isOpen }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .semantics {
                        role = Role.Button
                        contentDescription = toggleLabel
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = change.file.ifBlank { stringResource(R.string.changes_unknown_file) },
                        style = MonoSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.changes_created_lines, contents.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = chat.muted,
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(text = stringResource(R.string.changes_created_label), color = chat.success)
            }
            AnimatedVisibility(
                visible = isOpen,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                    // 2026-12-05 (owner): the whole content shows when the card is opened; there is no cut-off.
                    for ((i, line) in contents.withIndex()) {
                        CreatedLine(
                            number = i + 1,
                            text = line,
                            comments = comments,
                            onComment = {
                                draftComment = ""
                                commenting = (i + 1) to line
                            },
                            onOpenComment = { editing = it },
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = comments.isNotEmpty(),
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Button(
                    onClick = {
                        // The comments stay until the chat sends the review (audit F4), as for the hunks.
                        hunkActions.sendReview(change.partId, comments)
                    },
                    modifier = Modifier
                        .padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                        .semantics { testTag = "changes_send_review_${change.partId}" },
                ) {
                    Text(stringResource(R.string.changes_comments_send, comments.size))
                }
            }
        }
    }
    editing?.let { c ->
        ReviewCommentEditDialog(
            comment = c,
            onSave = { text ->
                comments = ReviewComments.Store.update(change.partId, c.id, text)
                editing = null
            },
            onRemove = {
                comments = ReviewComments.Store.remove(change.partId, c.id)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    commenting?.let { (number, lineText) ->
        ReviewCommentDialog(
            line = number,
            draft = draftComment,
            onDraftChange = { draftComment = it },
            onAdd = { text ->
                comments = ReviewComments.Store.add(
                    change.partId,
                    ReviewComments.Comment(System.nanoTime(), change.file, number, lineText, text.trim()),
                )
                commenting = null
            },
            onDismiss = { commenting = null },
        )
    }
}

/** One line of a created file: its number, its text, and the comments made on it (2026-12-05). */
@Composable
private fun CreatedLine(
    number: Int,
    text: String,
    comments: List<ReviewComments.Comment>,
    onComment: () -> Unit,
    onOpenComment: (ReviewComments.Comment) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().background(diffTint("+")).clickable(onClick = onComment)) {
            Text(
                text = number.toString().padStart(4),
                style = MonoSmall,
                color = ChatTheme.chat.muted,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text.ifEmpty { " " },
                style = MonoSmall,
                modifier = Modifier.weight(1f),
            )
        }
        comments.filter { it.line == number }.forEach { c ->
            val appear = remember(c.id) { MutableTransitionState(false).apply { targetState = true } }
            AnimatedVisibility(
                visibleState = appear,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                ReviewCommentLine(
                    quote = stringResource(R.string.changes_comment_quote, c.text),
                    onClick = { onOpenComment(c) },
                )
            }
        }
    }
}

@Composable
private fun ChangeRow(
    change: WorkLog.Change,
    hunkActions: HunkActions,
    later: List<String>,
) {
    val chat = ChatTheme.chat
    var expanded by rememberSaveable(change.partId) { mutableStateOf(false) }
    val hasPatch = change.patch.isNotBlank()
    // 2026-12-04: the hunks come from the review's own diff, read once the row is opened (see reviewOf).
    var reviewView by remember(change.partId, change.patch) { mutableStateOf<HunkReview.FilePatch?>(null) }
    LaunchedEffect(expanded, change.partId, change.patch) {
        if (expanded && reviewView == null) hunkActions.reviewOf(change, later) { reviewView = it }
    }
    val toggleLabel = stringResource(
        if (expanded) R.string.chat_tool_collapse else R.string.chat_tool_expand,
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().animateContentSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clickable(enabled = hasPatch) { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .semantics {
                        testTag = "changes_row_${change.partId}"
                        if (hasPatch) {
                            role = Role.Button
                            contentDescription = toggleLabel
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = change.file.ifBlank { stringResource(R.string.changes_unknown_file) },
                        style = MonoSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = change.tool,
                        style = MaterialTheme.typography.labelSmall,
                        color = chat.muted,
                    )
                }
                Spacer(Modifier.width(8.dp))
                if (change.status == "error") {
                    StatusPill(
                        text = stringResource(R.string.chat_tool_status_error),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                PlusMinus(change.additions, change.deletions)
            }
            if (expanded && hasPatch) {
                Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
                    when (val shown = reviewView) {
                        null -> Unit // the review is still reading the file
                        else -> if (shown.hunks.isNotEmpty()) {
                            HunkReviewPanel(change, shown, hunkActions, later)
                        } else {
                            CodeBlock(language = "diff", source = change.patch)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2026-12-04 (desktop parity, REV-01): each hunk has Keep and Reject as two choices that stay visible. Choosing one
 * writes the file at once, so there is no Revert or Undo step. The choice is saved, so it is still there after leaving
 * the screen or a restart. Comments on lines (REV-02) are sent to the chat as a review.
 */
@Composable
private fun HunkReviewPanel(
    change: WorkLog.Change,
    file: HunkReview.FilePatch,
    hunkActions: HunkActions,
    later: List<String>,
) {
    val context = LocalContext.current
    val chat = ChatTheme.chat
    var rejected by remember(change.partId, change.patch) { mutableStateOf(hunkActions.rejectedOf(change)) }
    var busy by remember(change.partId, change.patch) { mutableStateOf(false) }
    var message by remember(change.partId, change.patch) { mutableStateOf<String?>(null) }
    var messageIsError by remember(change.partId, change.patch) { mutableStateOf(false) }
    var comments by remember(change.partId) { mutableStateOf(ReviewComments.Store.all(change.partId)) }
    var commenting by remember(change.partId) { mutableStateOf<Pair<Int, String>?>(null) }
    var draftComment by remember(change.partId) { mutableStateOf("") }
    var editing by remember(change.partId) { mutableStateOf<ReviewComments.Comment?>(null) }
    // Without a file name nothing can be written, so the panel says so and does not try.
    val fileKnown = change.file.isNotBlank()

    fun choose(index: Int, reject: Boolean) {
        if (busy) return
        busy = true
        message = null
        hunkActions.setRejected(change, later, index, reject) { outcome, now ->
            busy = false
            // The screen shows what the file really holds, not what was asked for.
            rejected = now
            messageIsError = outcome !is HunkWriter.Outcome.Written
            message = writeOutcomeText(context, outcome, reject)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        for (hunk in file.hunks) {
            val isRejected = hunk.index in rejected
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = hunk.header,
                    style = MonoSmall,
                    color = chat.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                HunkChoice(
                    labelRes = R.string.changes_hunk_keep,
                    selected = !isRejected,
                    enabled = fileKnown,
                    tag = "changes_hunk_keep_${change.partId}_${hunk.index}",
                ) { choose(hunk.index, reject = false) }
                Spacer(Modifier.width(4.dp))
                HunkChoice(
                    labelRes = R.string.changes_hunk_reject,
                    selected = isRejected,
                    enabled = fileKnown,
                    tag = "changes_hunk_reject_${change.partId}_${hunk.index}",
                ) { choose(hunk.index, reject = true) }
            }
            // REV-02: each line of the new file can be commented; removed lines have no line in the new file.
            val numbers = remember(change.partId, hunk.header, hunk.lines) { ReviewComments.newLineNumbers(hunk) }
            val oldNumbers = remember(change.partId, hunk.header, hunk.lines) { ReviewComments.oldLineNumbers(hunk) }
            Column(Modifier.fillMaxWidth()) {
                for (i in hunk.lines.indices) {
                    val line = hunk.lines[i]
                    val number = numbers[i]
                    val tint = when {
                        line.startsWith("+") -> chat.success
                        line.startsWith("-") -> MaterialTheme.colorScheme.error
                        else -> chat.muted
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(diffTint(line))
                            .then(
                                if (number != null) {
                                    Modifier.clickable {
                                        draftComment = ""
                                        commenting = number to line
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        DiffNumber(oldNumbers[i])
                        Spacer(Modifier.width(4.dp))
                        DiffNumber(number)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = line.ifEmpty { " " },
                            style = MonoSmall,
                            color = tint,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    comments.filter { number != null && it.line == number }.forEach { c ->
                        val appear = remember(c.id) { MutableTransitionState(false).apply { targetState = true } }
                        AnimatedVisibility(
                            visibleState = appear,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically(),
                        ) {
                            ReviewCommentLine(
                                quote = stringResource(R.string.changes_comment_quote, c.text),
                                onClick = { editing = c },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        AnimatedVisibility(
            visible = !fileKnown,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Text(
                text = stringResource(R.string.changes_revert_no_file),
                style = MaterialTheme.typography.labelSmall,
                color = chat.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        AnimatedVisibility(
            visible = fileKnown,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Text(
                text = stringResource(R.string.changes_revert_hint),
                style = MaterialTheme.typography.labelSmall,
                color = chat.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        AnimatedVisibility(
            visible = comments.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Button(
                enabled = !busy,
                onClick = {
                    // 2026-12-05 (audit F4): the comments stay until the chat sends the review.
                    hunkActions.sendReview(change.partId, comments)
                    message = null
                },
                modifier = Modifier.padding(top = 6.dp).semantics { testTag = "changes_send_review_${change.partId}" },
            ) {
                Text(if (comments.isEmpty()) "" else stringResource(R.string.changes_comments_send, comments.size))
            }
        }
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = if (messageIsError) MaterialTheme.colorScheme.error else chat.muted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        editing?.let { c ->
            ReviewCommentEditDialog(
                comment = c,
                onSave = { text ->
                    comments = ReviewComments.Store.update(change.partId, c.id, text)
                    editing = null
                },
                onRemove = {
                    comments = ReviewComments.Store.remove(change.partId, c.id)
                    editing = null
                },
                onDismiss = { editing = null },
            )
        }
        commenting?.let { (number, lineText) ->
            ReviewCommentDialog(
                line = number,
                draft = draftComment,
                onDraftChange = { draftComment = it },
                onAdd = { text ->
                    comments = ReviewComments.Store.add(
                        change.partId,
                        ReviewComments.Comment(System.nanoTime(), change.file, number, lineText, text.trim()),
                    )
                    commenting = null
                },
                onDismiss = { commenting = null },
            )
        }
    }
}

/** One Keep or Reject choice. Selecting it animates the chip's colour (Material chip transition). */
@Composable
private fun HunkChoice(labelRes: Int, selected: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        enabled = enabled,
        onClick = onClick,
        label = { Text(stringResource(labelRes)) },
        modifier = Modifier.semantics { testTag = tag },
    )
}

/** The message under the panel after a choice: what changed, or why nothing was written. */
private fun writeOutcomeText(context: Context, outcome: HunkWriter.Outcome, reject: Boolean): String = when (outcome) {
    is HunkWriter.Outcome.Written -> context.getString(if (reject) R.string.changes_revert_done else R.string.changes_keep_done)
    is HunkWriter.Outcome.Conflict -> context.getString(R.string.changes_toggle_refused, outcome.reason)
    is HunkWriter.Outcome.Refused -> context.getString(R.string.changes_toggle_refused, outcome.reason)
    is HunkWriter.Outcome.Failed -> context.getString(R.string.changes_revert_failed)
}

/** The tint of a diff row (2026-12-19, owner): green for an added line, red for a removed one, none for context. */
@Composable
private fun diffTint(line: String): Color = when {
    line.startsWith("+") -> ChatTheme.chat.success.copy(alpha = DIFF_TINT_ALPHA)
    line.startsWith("-") -> MaterialTheme.colorScheme.error.copy(alpha = DIFF_TINT_ALPHA)
    else -> Color.Transparent
}

/** A line number of a diff, four digits wide, in the muted colour. Blank when the line has no number on that side. */
@Composable
private fun DiffNumber(number: Int?) {
    Text(
        text = number?.toString()?.padStart(4) ?: "    ",
        style = MonoSmall,
        color = ChatTheme.chat.muted,
    )
}

private const val DIFF_TINT_ALPHA = 0.16f

/** "+12 -3", coloured, always both signs so the shape of the row is stable. */
@Composable
private fun PlusMinus(additions: Int, deletions: Int) {
    val chat = ChatTheme.chat
    Row {
        Text(
            text = stringResource(R.string.changes_additions, additions),
            style = MonoSmall,
            color = chat.success,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.changes_deletions, deletions),
            style = MonoSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** A restore waiting for the owner's confirmation: [userMessageID] is the restore point, [undoAll] the bottom circle. */
private data class RestoreAsk(val userMessageID: String, val undoAll: Boolean)

/**
 * 2026-12-05 (owner: a vertical timeline, go back anywhere): the line above the prompts, shown while the session is busy.
 * 2026-12-09 (owner: the return button had no duty of its own): there is no return button. The newest prompt's circle
 * returns to the latest state, and the restore notice is shown above this line.
 */
@Composable
private fun TimelineHeader(enabled: Boolean) {
    val chat = ChatTheme.chat
    if (enabled) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = stringResource(R.string.changes_timeline_busy),
            style = MaterialTheme.typography.labelSmall,
            color = chat.muted,
        )
    }
}

// A top-level helper, not an inline call: AnimatedVisibility inside a Box that sits in a Column resolves to the
// ColumnScope overload, which cannot be used from a BoxScope. Here there is no outer scope, so the plain overload is used.
@Composable
private fun RevealedLabel(visible: Boolean, text: String) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/**
 * One prompt on the timeline: its node on the rail, its title and text, and the file changes its replies made. The node
 * asks for a confirmation before the files are restored to the end of this prompt: its own changes stay, and the prompts
 * after it are undone. The bottom node, on the oldest prompt only, undoes every prompt.
 */
@Composable
private fun CheckpointRow(
    checkpoint: WorkLog.Checkpoint,
    first: Boolean,
    undone: Boolean,
    current: Boolean,
    enabled: Boolean,
    now: Long,
    laterOf: Map<String, List<String>>,
    hunkActions: HunkActions,
    onAskGoBack: () -> Unit,
    /** REV-03: the prompt's menu offers "Fork from before this prompt". Null hides the menu. */
    onFork: (() -> Unit)? = null,
    /** False while the agent runs: the menu shows but cannot be used. */
    forkEnabled: Boolean = false,
    onAskUndoAll: (() -> Unit)? = null,
    undoAllEnabled: Boolean = false,
) {
    val chat = ChatTheme.chat
    val nodeLabel = stringResource(R.string.changes_timeline_node, checkpoint.index)
    val restoreLabel = stringResource(R.string.changes_timeline_restore_confirm)
    // 2026-12-06 (owner: swipe the timeline as well as tap the circle, with a transition): the prompt's header follows a swipe
    // to the left and reveals a Restore strip behind it. Past [swipeDistance], letting go asks the same question as the circle.
    // Either way the header springs back to its place. The file cards below are not moved, so they open and close as before.
    val density = LocalDensity.current
    val swipeDistance = with(density) { 72.dp.toPx() }
    val maxPull = with(density) { 120.dp.toPx() }
    val slide = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentAsk by rememberUpdatedState(onAskGoBack)
    // An undone prompt's diff shows, but it is not applied to the files now, so it cannot be kept or rejected.
    val diffActions = if (undone) HunkActions.NONE else hunkActions
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { testTag = "changes_checkpoint_${checkpoint.userMessageID}" },
    ) {
        // 2026-12-08 (owner: the rail is not right yet): the line is a layer the size of this card's content. The card's
        // open and close animation changes that size frame by frame, so the line follows it. A row with a fixed
        // intrinsic height made the line jump to the end size.
        TimelineLine(first = first, modifier = Modifier.matchParentSize())
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(28.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f).padding(bottom = 6.dp)) {
            Box(Modifier.fillMaxWidth()) {
                // The strip under the header. Its width is how far the header has been pulled.
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                    val revealed = with(density) { (-slide.value).coerceAtLeast(0f).toDp() }
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(revealed)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        // 2026-12-12 (owner: jumpy actions): the label fades in when the strip is wide enough, not on a cut.
                        RevealedLabel(visible = revealed > 40.dp, text = restoreLabel)
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .offset { IntOffset(slide.value.roundToInt(), 0) }
                        .draggable(
                            state = rememberDraggableState { delta ->
                                scope.launch { slide.snapTo((slide.value + delta).coerceIn(-maxPull, 0f)) }
                            },
                            orientation = Orientation.Horizontal,
                            enabled = enabled,
                            onDragStopped = {
                                if (enabled && slide.value <= -swipeDistance) currentAsk()
                                slide.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            },
                        ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.changes_timeline_prompt, checkpoint.index),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (checkpoint.atMs > 0) {
                            Text(
                                text = relativeTimeLabel(checkpoint.atMs, now),
                                style = MaterialTheme.typography.labelSmall,
                                color = chat.muted,
                            )
                        }
                        if (onFork != null) {
                            PromptMenu(enabled = forkEnabled, checkpoint = checkpoint, onFork = onFork)
                        }
                    }
                    if (checkpoint.prompt.isNotBlank()) {
                        Text(
                            text = checkpoint.prompt,
                            style = MaterialTheme.typography.labelSmall,
                            color = chat.muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // The status pill fades and grows in when a prompt becomes current or undone, and goes the same way back.
                    AnimatedVisibility(
                        visible = current || undone,
                        enter = fadeIn(tween(200)) + expandVertically(tween(200)),
                        exit = fadeOut(tween(160)) + shrinkVertically(tween(160)),
                    ) {
                        Column {
                            Spacer(Modifier.height(4.dp))
                            StatusPill(
                                text = stringResource(if (current) R.string.changes_timeline_current else R.string.changes_timeline_undone),
                                color = if (current) MaterialTheme.colorScheme.primary else chat.muted,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            if (checkpoint.stages.isEmpty()) {
                Text(
                    text = stringResource(R.string.changes_timeline_no_changes),
                    style = MaterialTheme.typography.labelSmall,
                    color = chat.muted,
                )
            } else {
                for (stage in checkpoint.stages) {
                    TurnCard(stage, now, diffActions, laterOf)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        }
        TimelineNode(
            current = current,
            undone = undone,
            enabled = enabled,
            label = nodeLabel,
            onClick = onAskGoBack,
            modifier = Modifier.align(Alignment.TopStart),
        )
        if (onAskUndoAll != null) {
            TimelineUndoAll(
                enabled = undoAllEnabled,
                label = stringResource(R.string.changes_timeline_undo_all_node),
                onClick = onAskUndoAll,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
    }
}

/**
 * The prompt's "more" menu (REV-03, owner: a menu on each prompt). It holds one action for now: fork the session from the
 * history before this prompt. Disabled while the agent runs, like the timeline itself.
 */
@Composable
private fun PromptMenu(enabled: Boolean, checkpoint: WorkLog.Checkpoint, onFork: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { open = true },
            enabled = enabled,
            modifier = Modifier.size(32.dp).semantics { testTag = "changes_prompt_menu_${checkpoint.userMessageID}" },
        ) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.changes_prompt_menu_open),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.changes_fork_before_prompt)) },
                onClick = {
                    open = false
                    onFork()
                },
                modifier = Modifier.semantics { testTag = "changes_fork_before_${checkpoint.userMessageID}" },
            )
        }
    }
}

/** The rail's line, down the centre of the 28dp rail column. [modifier] sizes it to the card (see CheckpointRow). */
@Composable
private fun TimelineLine(first: Boolean, modifier: Modifier) {
    val chat = ChatTheme.chat
    Box(modifier) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 13.dp, top = if (first) 20.dp else 0.dp)
                .width(2.dp)
                .fillMaxHeight()
                .background(chat.toolBorder),
        )
    }
}

/** The prompt's node on the rail: a button unless it is the current point. Its colour says whether the prompt is undone. */
@Composable
private fun TimelineNode(
    current: Boolean,
    undone: Boolean,
    enabled: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val chat = ChatTheme.chat
    val targetColor = when {
        current -> MaterialTheme.colorScheme.primary
        undone -> chat.muted
        else -> chat.success
    }
    // 2026-12-12 (owner: most actions had no transition): the dot changes colour and size over a short, finite tween.
    val dotColor by animateColorAsState(targetValue = targetColor, animationSpec = tween(220), label = "timeline_dot_color")
    val dotSize by animateDpAsState(targetValue = if (current) 14.dp else 10.dp, animationSpec = tween(220), label = "timeline_dot_size")
    Box(
        modifier
            .padding(top = 12.dp)
            .size(28.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(dotColor),
        )
    }
}

/** 2026-12-06 (owner): the bottom circle of the oldest prompt undoes every prompt. */
@Composable
private fun TimelineUndoAll(enabled: Boolean, label: String, onClick: () -> Unit, modifier: Modifier) {
    val chat = ChatTheme.chat
    Box(
        modifier
            .padding(bottom = 4.dp)
            .size(28.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics {
                contentDescription = label
                testTag = "changes_timeline_undo_all"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .border(2.dp, if (enabled) MaterialTheme.colorScheme.error else chat.muted, CircleShape),
        )
    }
}

/**
 * 2026-12-06 (owner: trim chat on the page): the switch that decides whether going back also removes the later prompts
 * from the chat. The small circled question mark explains it.
 */
@Composable
private fun TrimChatRow(trimChat: Boolean, onSetTrimChat: (Boolean) -> Unit) {
    val chat = ChatTheme.chat
    var explaining by remember { mutableStateOf(false) }
    val helpLabel = stringResource(R.string.changes_timeline_trim_help)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics { testTag = "changes_timeline_trim_row" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.changes_timeline_trim_label),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(16.dp)
                .border(1.dp, chat.muted, CircleShape)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = helpLabel) { explaining = true }
                .semantics { contentDescription = helpLabel },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.changes_timeline_trim_help_mark),
                style = MaterialTheme.typography.labelSmall,
                color = chat.muted,
            )
        }
        Spacer(Modifier.weight(1f))
        Switch(
            checked = trimChat,
            onCheckedChange = onSetTrimChat,
            modifier = Modifier.semantics { testTag = "changes_timeline_trim_switch" },
        )
    }
    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(R.string.changes_timeline_trim_info_title)) },
            text = { Text(stringResource(R.string.changes_timeline_trim_info_body)) },
            confirmButton = {
                TextButton(onClick = { explaining = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}
