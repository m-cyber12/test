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
import ai.opencode.android.ui.common.StatusPill
import ai.opencode.android.ui.common.relativeTimeLabel
import ai.opencode.android.ui.markdown.CodeBlock
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 2026-12-03 (desktop parity, REV-01): what the Changes screen may ask for hunk reviews. */
data class HunkActions(
    /** Reverts the rejected hunks of one file change; the outcome comes back on the main thread. */
    val revertRejected: (WorkLog.Change, Set<Int>, (HunkWriter.Outcome) -> Unit) -> Unit,
    /** Undoes a completed revert, if the file still matches what the revert wrote. */
    val undoRevert: (WorkLog.Change, HunkWriter.Outcome.Written, (HunkWriter.Outcome) -> Unit) -> Unit,
    /** Puts the review text into the chat's draft for the user to send (REV-02). */
    val sendReview: (String) -> Unit,
) {
    companion object {
        val NONE = HunkActions(revertRejected = { _, _, _ -> }, undoRevert = { _, _, _ -> }, sendReview = { _ -> })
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
    /** 2026-12-03 (desktop parity, REV-01): the revert and undo actions for hunk reviews. */
    hunkActions: HunkActions = HunkActions.NONE,
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    Column(modifier.fillMaxSize().semantics { testTag = "changes_screen" }) {
        AppTopBar(
            title = stringResource(R.string.changes_title),
            subtitle = projectName,
            onBack = null,
        )
        if (turns.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.changes_empty_title),
                body = stringResource(R.string.changes_empty_body),
                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                items(
                    count = turns.size,
                    key = { turns[it].messageID },
                ) { index ->
                    TurnCard(turns[index], now, hunkActions)
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        // v8: the surfaces live in a bottom bar now - same tags as the v7 strip.
        ProjectTabs(current = ProjectTab.CHANGES, onSelect = onSelectTab)
    }
}

@Composable
private fun TurnCard(
    turn: WorkLog.TurnChanges,
    now: Long,
    hunkActions: HunkActions,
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
            Spacer(Modifier.height(2.dp))
            Row {
                Text(
                    text = stringResource(R.string.changes_turn_files, turn.changes.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = chat.muted,
                )
                Spacer(Modifier.width(10.dp))
                PlusMinus(turn.additions, turn.deletions)
            }
            Spacer(Modifier.height(8.dp))
            Column {
                for (i in turn.changes.indices) {
                    ChangeRow(turn.changes[i], hunkActions)
                    if (i != turn.changes.lastIndex) Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun ChangeRow(
    change: WorkLog.Change,
    hunkActions: HunkActions,
) {
    val chat = ChatTheme.chat
    var expanded by rememberSaveable(change.partId) { mutableStateOf(false) }
    val hasPatch = change.patch.isNotBlank()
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
                    val file = remember(change.patch) { HunkReview.parse(change.patch) }
                    val reviewable = file.hunks.isNotEmpty() && file.header.none { it.startsWith("--- /dev/null") }
                    if (reviewable) {
                        HunkReviewPanel(change, file, hunkActions)
                    } else {
                        CodeBlock(language = "diff", source = change.patch)
                    }
                }
            }
        }
    }
}

/**
 * 2026-12-03 (desktop parity, REV-01): each hunk of the agent's edit, with Keep (the default) or Reject. The agent has
 * already written the edit, so Revert puts back only the rejected hunks, and only if the file still matches what the
 * agent wrote; otherwise nothing is written and the screen says so.
 */
@Composable
private fun HunkReviewPanel(
    change: WorkLog.Change,
    file: HunkReview.FilePatch,
    hunkActions: HunkActions,
) {
    val context = LocalContext.current
    val chat = ChatTheme.chat
    var rejected by remember(change.partId, change.patch) { mutableStateOf(emptySet<Int>()) }
    var busy by remember(change.partId, change.patch) { mutableStateOf(false) }
    var message by remember(change.partId, change.patch) { mutableStateOf<String?>(null) }
    var messageIsError by remember(change.partId, change.patch) { mutableStateOf(false) }
    var lastRevert by remember(change.partId, change.patch) { mutableStateOf<HunkWriter.Outcome.Written?>(null) }
    var comments by remember(change.partId) { mutableStateOf(ReviewComments.Store.all(change.partId)) }
    var commenting by remember(change.partId) { mutableStateOf<Pair<Int, String>?>(null) }
    var draftComment by remember(change.partId) { mutableStateOf("") }
    // Without a file name nothing can be written, so the panel says so and does not try.
    val fileKnown = change.file.isNotBlank()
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
                    enabled = !busy,
                    tag = "changes_hunk_keep_${change.partId}_${hunk.index}",
                ) {
                    rejected = rejected - hunk.index
                    message = null
                }
                Spacer(Modifier.width(4.dp))
                HunkChoice(
                    labelRes = R.string.changes_hunk_reject,
                    selected = isRejected,
                    enabled = !busy,
                    tag = "changes_hunk_reject_${change.partId}_${hunk.index}",
                ) {
                    rejected = rejected + hunk.index
                    message = null
                }
            }
            // REV-02: each line of the new file can be commented; removed lines have no line in the new file.
            val numbers = remember(change.partId, hunk.header, hunk.lines) { ReviewComments.newLineNumbers(hunk) }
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
                            .then(
                                if (number != null && !busy) {
                                    Modifier.clickable {
                                        draftComment = ""
                                        commenting = number to line
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Text(
                            text = number?.toString()?.padStart(4) ?: "    ",
                            style = MonoSmall,
                            color = chat.muted,
                        )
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
                            Text(
                                text = stringResource(R.string.changes_comment_quote, c.text),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 40.dp, bottom = 2.dp),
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
            visible = fileKnown && rejected.isEmpty(),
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
            visible = rejected.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Button(
                enabled = !busy && fileKnown,
                onClick = {
                    busy = true
                    message = null
                    hunkActions.revertRejected(change, rejected) { outcome ->
                        busy = false
                        if (outcome is HunkWriter.Outcome.Written) {
                            rejected = emptySet()
                            lastRevert = outcome
                        }
                        messageIsError = outcome !is HunkWriter.Outcome.Written
                        message = writeOutcomeText(context, outcome, undo = false)
                    }
                },
                modifier = Modifier.padding(top = 6.dp).semantics { testTag = "changes_revert_${change.partId}" },
            ) {
                Text(if (rejected.isEmpty()) "" else stringResource(R.string.changes_revert_action, rejected.size))
            }
        }
        AnimatedVisibility(
            visible = comments.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Button(
                enabled = !busy,
                onClick = {
                    hunkActions.sendReview(ReviewComments.format(comments))
                    ReviewComments.Store.clear(change.partId)
                    comments = emptyList()
                    message = null
                },
                modifier = Modifier.padding(top = 6.dp).semantics { testTag = "changes_send_review_${change.partId}" },
            ) {
                Text(if (comments.isEmpty()) "" else stringResource(R.string.changes_comments_send, comments.size))
            }
        }
        AnimatedVisibility(
            visible = lastRevert != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            TextButton(
                enabled = !busy,
                onClick = {
                    val written = lastRevert ?: return@TextButton
                    busy = true
                    message = null
                    hunkActions.undoRevert(change, written) { outcome ->
                        busy = false
                        if (outcome is HunkWriter.Outcome.Written) lastRevert = null
                        messageIsError = outcome !is HunkWriter.Outcome.Written
                        message = writeOutcomeText(context, outcome, undo = true)
                    }
                },
                modifier = Modifier.semantics { testTag = "changes_undo_${change.partId}" },
            ) {
                Text(stringResource(R.string.changes_revert_undo))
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
        commenting?.let { (number, lineText) ->
            AlertDialog(
                onDismissRequest = { commenting = null },
                title = { Text(stringResource(R.string.changes_comment_title, number)) },
                text = {
                    OutlinedTextField(
                        value = draftComment,
                        onValueChange = { draftComment = it },
                        placeholder = { Text(stringResource(R.string.changes_comment_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = draftComment.isNotBlank(),
                        onClick = {
                            comments = ReviewComments.Store.add(
                                change.partId,
                                ReviewComments.Comment(System.nanoTime(), change.file, number, lineText, draftComment.trim()),
                            )
                            commenting = null
                        },
                    ) {
                        Text(stringResource(R.string.changes_comment_add))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { commenting = null }) {
                        Text(stringResource(R.string.changes_comment_cancel))
                    }
                },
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

/** The message under the panel after a write, with the reason when nothing was written. */
private fun writeOutcomeText(context: Context, outcome: HunkWriter.Outcome, undo: Boolean): String = when (outcome) {
    is HunkWriter.Outcome.Written -> context.getString(if (undo) R.string.changes_undo_done else R.string.changes_revert_done)
    is HunkWriter.Outcome.Conflict -> context.getString(if (undo) R.string.changes_undo_conflict else R.string.changes_revert_conflict)
    is HunkWriter.Outcome.Refused -> context.getString(
        if (undo) R.string.changes_undo_refused else R.string.changes_revert_refused,
        outcome.reason,
    )
    is HunkWriter.Outcome.Failed -> context.getString(R.string.changes_revert_failed)
}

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
