package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private val Mono = FontFamily.Monospace
private val Green = Color(0xFF5FB878)
private val Red = Color(0xFFE5584F)
private val Ink = Color(0xFF1A1407)
private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

/**
 * 2026-12-15 (owner's design): the worktree sheet. Active, Linked worktrees and New worktree. The whole sheet takes the
 * model selector's colour. It is shown in a Dialog pinned to the bottom, because the Material bottom sheet cannot stop
 * a drag that starts while the list scrolls (see WorktreeDialog).
 */
@Composable
internal fun WorktreesSheet(
    projectName: String,
    entries: List<WorktreeApi.Entry>?,
    activeDirectory: String,
    rootDirectory: String,
    refs: ProjectGit.Refs?,
    busy: Boolean,
    noCommits: Boolean,
    notice: String,
    problem: String,
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    /** The branch to start from: "" is the current commit, null until one is chosen. Required before Create. */
    var branch by remember { mutableStateOf<String?>(null) }
    /** The commit to start from: "" is the latest commit of the chosen branch. */
    var commit by remember { mutableStateOf("") }
    val canCreate = branch != null && !busy && !noCommits
    val linked = entries?.filter { it.directory != activeDirectory }.orEmpty()
    // Read here, in composable scope: the semantics block below is not @Composable.
    val removeLabel = stringResource(R.string.worktree_remove)
    val commitOptions = branch?.let { b -> if (b.isEmpty()) refs?.commits else refs?.commitsByBranch?.get(b) }.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SheetShape)
            .background(sheetSurface())
            .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 10.dp, bottom = 6.dp)
                .width(36.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(ChatTheme.chat.muted.copy(alpha = 0.4f)),
        )

        // Header: title and project, refresh, close.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    stringResource(R.string.worktree_sheet_title),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(projectName, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono)
            }
            SheetCircleButton(Icons.Filled.Refresh, stringResource(R.string.worktree_refresh), !busy, "worktree_refresh", onRefresh)
            SheetCircleButton(Icons.Filled.Close, stringResource(R.string.worktree_close), true, "worktree_close", onClose)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Active: the folder the open chat runs in.
            SheetSectionLabel(stringResource(R.string.worktree_open_in_chat))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(ChatTheme.chat.toolContainer)
                    .border(1.dp, ChatTheme.chat.goldBright.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.verticalGradient(listOf(ChatTheme.chat.goldBright, ChatTheme.chat.goldDeep))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_worktree_branch),
                        contentDescription = null,
                        tint = Ink,
                        modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            File(activeDirectory).name.ifEmpty { activeDirectory },
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        SheetPill(stringResource(R.string.worktree_active), Green)
                    }
                    Text(
                        activeDirectory,
                        color = ChatTheme.chat.muted,
                        fontSize = 11.sp,
                        fontFamily = Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Linked worktrees: every other folder of this project. Tap to continue the chat there; the bin removes it.
            Row(
                modifier = Modifier.padding(start = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SheetSectionLabel(stringResource(R.string.worktree_linked))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(ChatTheme.chat.toolContainer)
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                ) {
                    Text(linked.size.toString(), color = ChatTheme.chat.muted, fontSize = 11.sp, fontFamily = Mono)
                }
            }
            when {
                entries == null -> Text(
                    stringResource(R.string.worktree_loading),
                    color = ChatTheme.chat.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 2.dp),
                )
                linked.isEmpty() -> Text(
                    stringResource(R.string.worktree_empty),
                    color = ChatTheme.chat.muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 2.dp),
                )
                else -> linked.forEachIndexed { i, entry ->
                    val name = File(entry.directory).name.ifEmpty { entry.directory }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .border(1.dp, ChatTheme.chat.toolBorder, RoundedCornerShape(20.dp))
                            .clickable(enabled = !busy) { onChatHere(entry.directory) }
                            .semantics { testTag = "worktree_chat_$i" }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ChatTheme.chat.toolContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_worktree_branch),
                                contentDescription = null,
                                tint = ChatTheme.chat.muted,
                                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                name,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontFamily = Mono,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                entry.directory,
                                color = ChatTheme.chat.muted,
                                fontSize = 11.sp,
                                fontFamily = Mono,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // The main checkout is never removed from here.
                        if (entry.directory != rootDirectory) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Red.copy(alpha = 0.12f))
                                    .clickable(enabled = !busy) { onRemove(entry.directory) }
                                    .semantics {
                                        testTag = "worktree_remove_$i"
                                        contentDescription = removeLabel
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = Red,
                                    modifier = Modifier.size(18.dp).clearAndSetSemantics { },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // New worktree: a branch, then optionally a commit of that branch. Create needs the branch.
            SheetSectionLabel(stringResource(R.string.worktree_new))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.dp, ChatTheme.chat.toolBorder, RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SheetFieldLabel(stringResource(R.string.worktree_branches))
                DropdownField(
                    iconPainter = painterResource(R.drawable.ic_call_split),
                    text = branch?.let { b -> if (b.isEmpty()) stringResource(R.string.worktree_from_current) else b }
                        ?: stringResource(R.string.worktree_pick_branch),
                    filled = branch != null,
                    enabled = !busy && !noCommits,
                    tag = "worktree_branch_pick",
                    options = listOf("" to stringResource(R.string.worktree_from_current)) +
                        (refs?.branches.orEmpty()).map { it to it },
                    onPick = { picked ->
                        branch = picked
                        commit = ""
                    },
                )
                Spacer(Modifier.height(2.dp))
                SheetFieldLabel(stringResource(R.string.worktree_commits))
                DropdownField(
                    iconPainter = painterResource(R.drawable.ic_tag),
                    text = if (commit.isEmpty()) {
                        stringResource(R.string.worktree_tip)
                    } else {
                        commitOptions.firstOrNull { it.id == commit }
                            ?.let { "${it.id.take(7)}  ${it.subject}" } ?: commit.take(7)
                    },
                    filled = commit.isNotEmpty(),
                    enabled = branch != null && !busy && !noCommits,
                    tag = "worktree_commit_pick",
                    options = listOf("" to stringResource(R.string.worktree_tip)) +
                        commitOptions.map { it.id to "${it.id.take(7)}  ${it.subject}" },
                    onPick = { commit = it },
                )
            }

            Spacer(Modifier.height(6.dp))

            // The chosen start point stays after a failed try, so the user can see and change it.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
                    .background(
                        if (canCreate) {
                            Brush.verticalGradient(listOf(ChatTheme.chat.goldBright, ChatTheme.chat.goldDeep))
                        } else {
                            Brush.verticalGradient(listOf(ChatTheme.chat.toolContainer, ChatTheme.chat.toolContainer))
                        },
                    )
                    .clickable(enabled = canCreate) { onCreate(if (commit.isNotEmpty()) commit else branch.orEmpty()) }
                    .semantics { testTag = "worktree_create" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    tint = if (canCreate) Ink else ChatTheme.chat.muted,
                    modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.worktree_create_btn),
                    color = if (canCreate) Ink else ChatTheme.chat.muted,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (noCommits) {
                Text(
                    stringResource(R.string.worktree_no_commits),
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                )
            }
            if (problem.isNotEmpty()) {
                Text(
                    stringResource(R.string.worktree_repo_problem, problem),
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                )
            }
            if (notice.isNotEmpty()) {
                Text(notice, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                // Git's "invalid reference" means the start point it was given does not exist.
                if (notice.contains("invalid reference", ignoreCase = true)) {
                    Text(
                        stringResource(R.string.worktree_invalid_start),
                        color = ChatTheme.chat.muted,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetCircleButton(icon: ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(ChatTheme.chat.toolContainer)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics {
                testTag = tag
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = ChatTheme.chat.onToolContainer,
            modifier = Modifier.size(20.dp).clearAndSetSemantics { },
        )
    }
}

@Composable
private fun SheetPill(text: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(color))
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text,
        color = ChatTheme.chat.onToolContainer,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 2.dp, top = 2.dp),
    )
}

@Composable
private fun SheetFieldLabel(text: String) {
    Text(
        text,
        color = ChatTheme.chat.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp),
    )
}

/**
 * A dropdown field. The menu is exactly as wide as the field it opens from.
 * 2026-12-15 (owner): dropdowns, so one branch and one commit can both be chosen.
 */
@Composable
private fun DropdownField(
    iconPainter: Painter,
    text: String,
    filled: Boolean,
    enabled: Boolean,
    tag: String,
    options: List<Pair<String, String>>,
    onPick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var fieldWidth by remember { mutableStateOf(0.dp) }
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .onGloballyPositioned { fieldWidth = (it.size.width / density.density).dp }
                .alpha(if (enabled) 1f else 0.45f)
                .clip(shape)
                .background(ChatTheme.chat.toolContainer)
                .border(1.dp, ChatTheme.chat.toolBorder, shape)
                .clickable(enabled = enabled) { open = true }
                .semantics { testTag = tag }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                iconPainter,
                contentDescription = null,
                tint = ChatTheme.chat.muted,
                modifier = Modifier.size(18.dp).clearAndSetSemantics { },
            )
            Text(
                text,
                color = if (filled) MaterialTheme.colorScheme.onSurface else ChatTheme.chat.muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = ChatTheme.chat.muted,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.width(fieldWidth),
        ) {
            options.forEach { (id, label) ->
                DropdownMenuItem(
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        onPick(id)
                    },
                )
            }
        }
    }
}
