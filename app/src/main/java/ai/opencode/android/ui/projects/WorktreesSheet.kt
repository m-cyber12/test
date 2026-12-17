package ai.opencode.android.ui.projects

import ai.opencode.android.R
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.github.PullRequest
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
private val CardShape = RoundedCornerShape(20.dp)
private val PickShape = RoundedCornerShape(16.dp)

/** One folder of the project: the main checkout (shown as "master"), or a linked worktree. */
private class FolderRow(val directory: String, val isMain: Boolean)

/**
 * 2026-12-15 (owner's design, revised): the worktree sheet. The header has Add (+), Refresh and Close. Add opens the
 * New worktree section above the list, with an animation. "Existing Branch" lists the main checkout (tagged "master")
 * and each linked worktree in one scrolling list. Tapping a row continues the chat in that folder.
 * The sheet takes the model selector's colour. Its opening and closing are animated by WorktreeDialog.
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
    /** GitHub pull requests of the project's repository; null when they are not read. */
    pulls: List<PullRequest>?,
    pullsProblem: String,
    /** True only with GitHub connected: without it the section does not appear. */
    showPulls: Boolean,
    onOpenPull: (String) -> Unit,
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    mergeLocal: Boolean,
    mainOffMaster: Boolean,
    onMerge: () -> Unit,
    /** Changed files per worktree folder (2026-12-17). */
    changes: Map<String, Int>,
    onMergeWorktree: (String) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val removeLabel = stringResource(R.string.worktree_remove)
    val mainLabel = stringResource(R.string.worktree_main_branch)
    val mergeLabel = stringResource(R.string.worktree_merge)
    /** Whether the New worktree section is open. */
    var newOpen by remember { mutableStateOf(false) }
    /** One full turn per tap of Refresh: a quick spin that shows the list is being read again. */
    var refreshTurns by remember { mutableStateOf(0) }
    /** The branch to start from: "" is the current commit, null until one is chosen. Required before Create. */
    var branch by remember { mutableStateOf<String?>(null) }
    /** The commit to start from: "" is the latest commit of the chosen branch. */
    var commit by remember { mutableStateOf("") }
    /** Folders being removed. Their rows fade out at once and come back if the removal fails. */
    var pendingRemove by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(busy, entries) {
        if (!busy) pendingRemove = emptySet()
    }

    val rows = remember(entries, rootDirectory) { folderRows(entries, rootDirectory) }
    val activeFolder = remember(rows, activeDirectory) {
        rows?.firstOrNull { sameFolder(it.directory, activeDirectory) }?.directory.orEmpty()
    }
    val canCreate = branch != null && !busy && !noCommits
    val commitOptions = branch?.let { b -> refs?.commitsByBranch?.get(b) }.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.9f)
            .clip(SheetShape)
            .background(sheetSurface())
            .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
            .navigationBarsPadding(),
    ) {
        // Header: title and project, then Add, Refresh and Close. All three share one design.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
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
            SheetCircleButton(
                icon = Icons.Filled.Add,
                label = stringResource(R.string.worktree_new),
                enabled = true,
                tag = "worktree_add",
                rotation = if (newOpen) 45f else 0f,
                onClick = { newOpen = !newOpen },
            )
            SheetCircleButton(
                icon = Icons.Filled.Refresh,
                label = stringResource(R.string.worktree_refresh),
                enabled = !busy,
                tag = "worktree_refresh",
                rotation = refreshTurns * 360f,
                spinMillis = 600,
                onClick = {
                    refreshTurns += 1
                    onRefresh()
                },
            )
            SheetCircleButton(Icons.Filled.Close, stringResource(R.string.worktree_close), true, "worktree_close", onClick = onClose)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        // One scrolling list holds everything below the header, so many branches scroll.
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "new") {
                AnimatedVisibility(
                    visible = newOpen,
                    enter = fadeIn(tween(200)) + expandVertically(tween(260)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(220)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetSectionLabel(stringResource(R.string.worktree_new))
                        NewWorktreeCard(
                            refs = refs,
                            branch = branch,
                            commit = commit,
                            commitOptions = commitOptions,
                            busy = busy,
                            noCommits = noCommits,
                            canCreate = canCreate,
                            onBranch = { picked ->
                                branch = picked
                                commit = ""
                            },
                            onCommit = { commit = it },
                            onCreate = { onCreate(if (commit.isNotEmpty()) commit else branch.orEmpty()) },
                        )
                    }
                }
            }

            item(key = "existing-label") {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SheetSectionLabel(stringResource(R.string.worktree_existing))
                    if (rows != null) CountPill(rows.size.toString())
                }
            }

            val list = rows
            if (list == null) {
                item(key = "loading") {
                    Text(
                        stringResource(R.string.worktree_loading),
                        color = ChatTheme.chat.muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                }
            } else {
                itemsIndexed(list, key = { _, row -> row.directory }) { index, row ->
                    ExistingRow(
                        index = index,
                        directory = row.directory,
                        isMain = row.isMain,
                        active = row.directory == activeFolder,
                        leaving = row.directory in pendingRemove,
                        busy = busy,
                        mainLabel = mainLabel,
                        removeLabel = removeLabel,
                        onChat = { onChatHere(row.directory) },
                        // The main row: only while the checkout is off master (the one-time move of its branch).
                        // A worktree row: only with changes, and only while the main checkout is on master.
                        mergeLabel = when {
                            !mergeLocal -> null
                            row.isMain -> if (mainOffMaster) mergeLabel else null
                            (changes[row.directory] ?: 0) > 0 && !mainOffMaster -> mergeLabel
                            else -> null
                        },
                        changedText = if (row.isMain || (changes[row.directory] ?: 0) == 0) {
                            null
                        } else {
                            stringResource(R.string.worktree_changed_count, changes[row.directory] ?: 0)
                        },
                        onMerge = if (row.isMain) onMerge else ({ onMergeWorktree(row.directory) }),
                        onRemove = {
                            pendingRemove = pendingRemove + row.directory
                            onRemove(row.directory)
                        },
                    )
                }
                if (list.size <= 1) {
                    item(key = "none") {
                        Text(
                            stringResource(R.string.worktree_empty),
                            color = ChatTheme.chat.muted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                    }
                }
            }

            if (showPulls) {
                item(key = "pulls-label") {
                    Row(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SheetSectionLabel(stringResource(R.string.worktree_pulls))
                        if (pulls != null) CountPill(pulls.size.toString())
                    }
                }
                if (pulls != null) {
                    itemsIndexed(pulls, key = { _, pr -> "pr-${pr.number}" }) { _, pr ->
                        PullRow(pr = pr, onOpen = { onOpenPull(pr.url) })
                    }
                    if (pulls.isEmpty()) {
                        item(key = "pulls-none") {
                            Text(
                                stringResource(R.string.worktree_pulls_none),
                                color = ChatTheme.chat.muted,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(start = 2.dp),
                            )
                        }
                    }
                }
                if (pullsProblem.isNotEmpty()) {
                    item(key = "pulls-problem") {
                        Text(
                            stringResource(R.string.worktree_pulls_problem, pullsProblem),
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            if (noCommits) {
                item(key = "no-commits") {
                    Text(stringResource(R.string.worktree_no_commits), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
            if (problem.isNotEmpty()) {
                item(key = "problem") {
                    Text(stringResource(R.string.worktree_repo_problem, problem), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            }
            if (notice.isNotEmpty()) {
                item(key = "notice") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(notice, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        // Git's "invalid reference" means the start point it was given does not exist.
                        if (notice.contains("invalid reference", ignoreCase = true)) {
                            Text(stringResource(R.string.worktree_invalid_start), color = ChatTheme.chat.muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

/** The main checkout first, then each linked worktree once. Null while the list loads. */
private fun folderRows(entries: List<WorktreeApi.Entry>?, root: String): List<FolderRow>? {
    if (entries == null) return null
    val out = ArrayList<FolderRow>()
    if (root.isNotEmpty()) out += FolderRow(root, isMain = true)
    for (entry in entries) {
        if (out.any { sameFolder(it.directory, entry.directory) }) continue
        out += FolderRow(entry.directory, isMain = false)
    }
    return out
}

/** Two folder paths name the same place: equal after trailing slashes are dropped, or the same real path. */
private fun sameFolder(a: String, b: String): Boolean {
    if (a.trimEnd('/') == b.trimEnd('/')) return true
    return runCatching { File(a).canonicalPath == File(b).canonicalPath }.getOrDefault(false)
}

/** One folder row. It fades and expands in when it appears, and fades out when it is being removed. */
@Composable
private fun ExistingRow(
    index: Int,
    directory: String,
    isMain: Boolean,
    active: Boolean,
    leaving: Boolean,
    busy: Boolean,
    mainLabel: String,
    removeLabel: String,
    mergeLabel: String?,
    /** The changed-file line of a worktree row, or null. */
    changedText: String?,
    onMerge: () -> Unit,
    onChat: () -> Unit,
    onRemove: () -> Unit,
) {
    val shown = remember(directory) { MutableTransitionState(false) }
    LaunchedEffect(leaving) { shown.targetState = !leaving }
    val border by animateColorAsState(
        if (active) ChatTheme.chat.goldBright.copy(alpha = 0.4f) else ChatTheme.chat.toolBorder,
        animationSpec = tween(220),
        label = "rowBorder",
    )
    val iconTint by animateColorAsState(
        if (active) Ink else ChatTheme.chat.muted,
        animationSpec = tween(220),
        label = "rowIcon",
    )
    AnimatedVisibility(
        visibleState = shown,
        enter = fadeIn(tween(220)) + expandVertically(tween(260)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CardShape)
                .border(1.dp, border, CardShape)
                .clickable(enabled = !busy && !leaving) { onChat() }
                .semantics { testTag = "worktree_chat_$index" }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.verticalGradient(
                            if (active) {
                                listOf(ChatTheme.chat.goldBright, ChatTheme.chat.goldDeep)
                            } else {
                                listOf(ChatTheme.chat.toolContainer, ChatTheme.chat.toolContainer)
                            },
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_worktree_branch),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        File(directory).name.ifEmpty { directory },
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontFamily = Mono,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isMain) TagPill(mainLabel)
                    if (active) SheetPill(stringResource(R.string.worktree_active), Green)
                }
                Text(
                    directory,
                    color = ChatTheme.chat.muted,
                    fontSize = 11.sp,
                    fontFamily = Mono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (changedText != null) {
                    Text(
                        changedText,
                        color = ChatTheme.chat.muted,
                        fontSize = 11.sp,
                        fontFamily = Mono,
                        maxLines = 1,
                    )
                }
                if (mergeLabel != null) {
                    MergeAction(
                        text = mergeLabel,
                        enabled = !busy && !leaving,
                        tag = "worktree_merge_$index",
                        onClick = onMerge,
                    )
                }
            }
            // The main checkout is never removed from here.
            if (!isMain) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Red.copy(alpha = 0.12f))
                        .clickable(enabled = !busy && !leaving) { onRemove() }
                        .semantics {
                            testTag = "worktree_remove_$index"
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

/** The New worktree card: a Branch, then optionally a Commit of that branch, then Create. */
@Composable
private fun NewWorktreeCard(
    refs: ProjectGit.Refs?,
    branch: String?,
    commit: String,
    commitOptions: List<ProjectGit.Commit>,
    busy: Boolean,
    noCommits: Boolean,
    canCreate: Boolean,
    onBranch: (String) -> Unit,
    onCommit: (String) -> Unit,
    onCreate: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SheetFieldLabel(stringResource(R.string.worktree_branches))
        // Source branch: master and the existing branches only (the app's own project branch is left out by the caller).
        DropdownField(
            iconPainter = painterResource(R.drawable.ic_call_split),
            text = branch ?: stringResource(R.string.worktree_pick_branch),
            filled = branch != null,
            enabled = !busy && !noCommits,
            tag = "worktree_branch_pick",
            options = (refs?.branches.orEmpty()).map { PickOption(it, it) },
            onPick = onBranch,
        )
        Spacer(Modifier.height(2.dp))
        SheetFieldLabel(stringResource(R.string.worktree_commits))
        // "Latest" is the branch's current commit and is selected by default; the other commits follow it.
        val latestLabel = stringResource(R.string.worktree_latest)
        val tip = commitOptions.firstOrNull()
        DropdownField(
            iconPainter = painterResource(R.drawable.ic_tag),
            text = if (commit.isEmpty()) {
                latestLabel
            } else {
                commitOptions.firstOrNull { it.id == commit }
                    ?.let { "${it.id.take(7)}  ${it.subject}" } ?: commit.take(7)
            },
            filled = commit.isNotEmpty(),
            enabled = branch != null && !busy && !noCommits,
            tag = "worktree_commit_pick",
            badge = if (commit.isEmpty()) latestLabel else null,
            options = listOf(
                PickOption("", label = tip?.id?.take(7).orEmpty(), badge = latestLabel, subject = tip?.subject),
            ) + commitOptions.drop(1).map { PickOption(it.id, label = it.id.take(7), subject = it.subject) },
            onPick = onCommit,
        )
        Spacer(Modifier.height(6.dp))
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
                .clickable(enabled = canCreate) { onCreate() }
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
    }
}

@Composable
private fun SheetCircleButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tag: String,
    rotation: Float = 0f,
    spinMillis: Int = 220,
    onClick: () -> Unit,
) {
    // The Add button turns into a cross while its section is open; Refresh spins once per tap. Finite turns, not loops.
    val angle by animateFloatAsState(rotation, animationSpec = tween(spinMillis), label = "iconRotate")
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
            modifier = Modifier.size(24.dp).rotate(angle).clearAndSetSemantics { },
        )
    }
}

@Composable
private fun CountPill(text: String) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(ChatTheme.chat.toolContainer)
            .padding(horizontal = 7.dp, vertical = 1.dp),
    ) {
        Text(text, color = ChatTheme.chat.muted, fontSize = 11.sp, fontFamily = Mono)
    }
}

/** A neutral tag: names a row without a status, such as the main checkout's "master". */
@Composable
private fun TagPill(text: String) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(text, color = ChatTheme.chat.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

/** The merge action on a row: a small outlined pill in the green of the tiny tags. */
@Composable
private fun MergeAction(text: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Text(
        text,
        modifier = Modifier
            .padding(top = 2.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .border(1.dp, Green.copy(alpha = 0.5f), CircleShape)
            .clickable(enabled = enabled) { onClick() }
            .semantics { testTag = tag }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        color = Green,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
    )
}

/** One row of a dropdown: an id to report, the text shown, and optional tiny green tags (a badge, a commit name). */
private data class PickOption(val id: String, val label: String, val badge: String? = null, val subject: String? = null)

/** A tiny green tag: the commit names and the \"Latest\" marker. */
@Composable
private fun GreenTag(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .clip(CircleShape)
            .background(Green.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = Green,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun PickRow(option: PickOption) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (option.label.isNotEmpty()) {
            Text(option.label, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1)
        }
        option.badge?.let { GreenTag(it) }
        option.subject?.let { GreenTag(it, Modifier.weight(1f, fill = false)) }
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

/** One pull request: its number, title, and the branch it comes from, with its state. A tap opens it on GitHub. */
@Composable
private fun PullRow(pr: PullRequest, onOpen: () -> Unit) {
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
            .clickable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { testTag = "worktree_pr_${pr.number}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                stringResource(R.string.worktree_pr_line, pr.number, pr.title),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                pr.head,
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
 * A dropdown field. The menu is exactly as wide as the field it opens from. The menu scrolls, so a long list of
 * branches or commits stays usable.
 */
@Composable
private fun DropdownField(
    iconPainter: Painter,
    text: String,
    filled: Boolean,
    enabled: Boolean,
    tag: String,
    options: List<PickOption>,
    onPick: (String) -> Unit,
    badge: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var fieldWidth by remember { mutableStateOf(0.dp) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .onGloballyPositioned { fieldWidth = (it.size.width / density.density).dp }
                .alpha(if (enabled) 1f else 0.45f)
                .clip(PickShape)
                .background(ChatTheme.chat.toolContainer)
                .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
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
            if (badge != null) {
                Box(Modifier.weight(1f)) { GreenTag(badge) }
            } else {
                Text(
                    text,
                    color = if (filled) MaterialTheme.colorScheme.onSurface else ChatTheme.chat.muted,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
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
            options.forEach { option ->
                DropdownMenuItem(
                    text = { PickRow(option) },
                    onClick = {
                        open = false
                        onPick(option.id)
                    },
                )
            }
        }
    }
}
