package ai.opencode.android.ui.projects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ai.opencode.android.R
import ai.opencode.android.projects.Project
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import ai.opencode.android.ui.common.absoluteTimeLabel
import ai.opencode.android.ui.common.relativeTimeLabel
import ai.opencode.android.ui.theme.ChatTheme
import kotlinx.coroutines.launch

/**
 * The project's details (2026-12-30, owner): its folder, when it was made and last changed, and its chats.
 * Two pages (2027-01-01, owner): the table alone when the sheet opens, with "Swipe to chats" under it. A swipe up
 * takes the table up and out and brings the chats in from below; a swipe down brings the table back.
 */
@Composable
fun ProjectDetailsSheet(
    project: Project,
    sessions: List<ProjectSession>,
    now: Long,
    /** The chat that is open now: it takes the drawer's selection style. */
    activeSession: String = "",
    onOpen: (String) -> Unit,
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
    fun close(then: () -> Unit = {}) {
        afterClose = {
            then()
            onDismiss()
        }
        shown.targetState = false
    }

    // 0 = the table, 1 = the chats. The drag sets it directly, so it follows the finger without a lag.
    var page by remember { mutableFloatStateOf(0f) }
    var bodyHeightPx by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    fun settle(target: Float) {
        scope.launch {
            animate(initialValue = page, targetValue = target, animationSpec = tween(260)) { value, _ -> page = value }
        }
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.9f)
                        .clip(SheetShape)
                        .background(sheetSurface())
                        .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
                        .navigationBarsPadding()
                        .semantics { testTag = "project_details_sheet" },
                ) {
                    // The header's side margins match the table's (16 dp), so the close button lines up with the table's edge.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.projects_details),
                                style = MaterialTheme.typography.labelSmall,
                                color = ChatTheme.chat.muted,
                            )
                            Text(
                                text = project.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        SheetCircleButton(
                            icon = Icons.Filled.Close,
                            label = stringResource(R.string.action_close),
                            enabled = true,
                            tag = "project_details_close",
                            onClick = { close() },
                        )
                    }
                    // The two pages share this body. Each one is moved by `page`; the body clips what is outside it.
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                            .onSizeChanged { bodyHeightPx = it.height.toFloat() }
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragEnd = { settle(if (page > 0.5f) 1f else 0f) },
                                    onDragCancel = { settle(if (page > 0.5f) 1f else 0f) },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        if (bodyHeightPx > 0f) page = (page - dragAmount / bodyHeightPx).coerceIn(0f, 1f)
                                    },
                                )
                            },
                    ) {
                        // Page 1: the table alone, with the hint under it. It leaves upward as the chats come in.
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = -page * bodyHeightPx
                                    alpha = 1f - page
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .semantics { testTag = "project_details_table" },
                        ) {
                            ProjectInfoCard(project = project, chats = sessions.size, now = now)
                            Spacer(Modifier.weight(1f))
                            SwipeHint(
                                text = stringResource(R.string.projects_details_swipe_chats),
                                icon = Icons.Filled.KeyboardArrowUp,
                                tag = "project_details_swipe_chats",
                            )
                        }
                        // Page 2: the chats, sliding in from below.
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = (1f - page) * bodyHeightPx
                                    alpha = page
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .semantics { testTag = "project_details_chats_page" },
                        ) {
                            Text(
                                text = stringResource(R.string.projects_details_chats),
                                style = MaterialTheme.typography.labelLarge,
                                color = ChatTheme.chat.muted,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
                            )
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (sessions.isEmpty()) {
                                    item(key = "no_chats") {
                                        Text(
                                            text = stringResource(R.string.projects_sessions_empty),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ChatTheme.chat.muted,
                                            modifier = Modifier.padding(start = 4.dp),
                                        )
                                    }
                                }
                                items(items = sessions, key = { it.id }) { session ->
                                    ProjectChatLine(
                                        session = session,
                                        now = now,
                                        isSelected = session.id == activeSession,
                                        onOpen = { close { onOpen(session.id) } },
                                    )
                                }
                            }
                            SwipeHint(
                                text = stringResource(R.string.projects_details_swipe_details),
                                icon = Icons.Filled.KeyboardArrowDown,
                                tag = "project_details_swipe_details",
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The small prompt under a page: an arrow and a line of text. It is decoration, so it has no semantics of its own. */
@Composable
private fun SwipeHint(text: String, icon: ImageVector, tag: String) {
    val muted = ChatTheme.chat.muted
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics { testTag = tag },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = muted,
            modifier = Modifier.size(16.dp).clearAndSetSemantics { },
        )
        Spacer(Modifier.width(6.dp))
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = muted)
    }
}

/** The facts about the folder, in one card. */
@Composable
private fun ProjectInfoCard(project: Project, chats: Int, now: Long) {
    val chat = ChatTheme.chat
    val created = absoluteTimeLabel(project.createdMs)
    val updated = relativeTimeLabel(project.lastUpdatedMs, now)
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, shape),
    ) {
        InfoLine(label = stringResource(R.string.projects_details_folder), value = shownPath(project.path), mono = true)
        HorizontalDivider(color = chat.toolBorder)
        InfoLine(label = stringResource(R.string.projects_details_created), value = created)
        HorizontalDivider(color = chat.toolBorder)
        // The last update is the relative time only: no date line under it (owner, 2027-01-01).
        InfoLine(label = stringResource(R.string.projects_details_updated), value = updated)
        HorizontalDivider(color = chat.toolBorder)
        InfoLine(label = stringResource(R.string.projects_details_count), value = chats.toString())
    }
}

@Composable
private fun InfoLine(label: String, value: String, mono: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ChatTheme.chat.muted,
        )
        Text(
            text = value,
            style = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono) else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * One chat of the project. A tap opens it. No border: the open chat takes the drawer's selection style
 * (the selected fill and a gold edge), as the drawer's chat rows do.
 */
@Composable
private fun ProjectChatLine(session: ProjectSession, now: Long, isSelected: Boolean, onOpen: () -> Unit) {
    val chat = ChatTheme.chat
    val title = session.title.ifEmpty { session.id }
    val updated = relativeTimeLabel(session.updatedAtMs, now)
    val edge = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) chat.selectedContainer else Color.Transparent)
            .drawBehind {
                if (isSelected) drawRect(color = edge, size = Size(3.dp.toPx(), size.height))
            }
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics {
                testTag = "project_details_session_${session.id}"
                role = Role.Button
                contentDescription = title
                selected = isSelected
            },
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (updated.isNotEmpty()) {
            Text(
                text = updated,
                style = MaterialTheme.typography.labelSmall,
                color = chat.muted,
            )
        }
    }
}
