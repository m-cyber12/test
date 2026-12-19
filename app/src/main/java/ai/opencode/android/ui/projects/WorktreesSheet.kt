package ai.opencode.android.ui.projects

import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import ai.opencode.android.R
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.ui.chat.ChatMenuItem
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

internal val Mono = FontFamily.Monospace
internal val Green = Color(0xFF5FB878)
internal val Red = Color(0xFFE5584F)
internal val Ink = Color(0xFF1A1407)
internal val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
internal val CardShape = RoundedCornerShape(20.dp)
internal val PickShape = RoundedCornerShape(16.dp)

/** One folder of the project: the main checkout (shown as "master"), or a linked worktree. */
private class FolderRow(val directory: String, val isMain: Boolean)

/**
 * 2026-12-15 (owner's design, revised): the worktree sheet. The header has Add (+), Refresh and Close. Add opens the
 * New worktree section above the list, with an animation. "Existing Branch" lists the main checkout (tagged "master")
 * and each linked worktree in one scrolling list. Tapping a row continues the chat in that folder.
 * The sheet takes the model selector's colour. Its opening and closing are animated by WorktreeDialog.
 */
@OptIn(ExperimentalFoundationApi::class)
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
    /** Opens the pull requests sheet (2026-12-18). */
    onOpenPulls: () -> Unit,
    /** Opens a worktree's details: its changed files and their changes (2026-12-19). */
    onDetails: (String) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    val mainLabel = stringResource(R.string.worktree_main_branch)
    /** Whether the New worktree section is open. */
    var newOpen by remember { mutableStateOf(false) }
    /** One full turn per tap of Refresh: a quick spin that shows the list is being read again. */
    var refreshTurns by remember { mutableStateOf(0) }
    /** The branch to start from: "" is the current commit, null until one is chosen. Required before Create. */
    var branch by remember { mutableStateOf<String?>(null) }
    /** The commit to start from: "" is the latest commit of the chosen branch. */
    var commit by remember { mutableStateOf("") }
    /** Folders whose Delete is confirmed. Their rows fade out first; the removal is sent when the fade ends. */
    var hidden by remember { mutableStateOf(emptySet<String>()) }
    /** The folder whose Delete is waiting for the user's confirmation. */
    var confirming by remember { mutableStateOf<String?>(null) }
    // A removal that failed brings its row back: once the request is over, no row stays hidden.
    LaunchedEffect(busy) {
        if (!busy) hidden = emptySet()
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
            // 2026-12-18 (owner): the pull request button sits beside the new-branch (+) button.
            SheetCircleButton(
                icon = painterResource(R.drawable.ic_pull_request),
                label = stringResource(R.string.worktree_pulls_open),
                enabled = true,
                tag = "worktree_pulls",
                // The Octicons glyph fills its whole box; 20 dp reads the same size as the 24 dp Material glyphs.
                iconSize = 20.dp,
                onClick = onOpenPulls,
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
                    // A row that moves (a new or removed row above it) slides to its place instead of jumping.
                    Box(Modifier.animateItemPlacement()) {
                        ExistingRow(
                            index = index,
                            directory = row.directory,
                            isMain = row.isMain,
                            active = row.directory == activeFolder,
                            leaving = row.directory in hidden,
                            busy = busy,
                            mainLabel = mainLabel,
                            onChat = { onChatHere(row.directory) },
                            onDetails = { onDetails(row.directory) },
                            onDelete = { confirming = row.directory },
                            onGone = { onRemove(row.directory) },
                        )
                    }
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

    val asking = confirming
    if (asking != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.worktree_delete_title),
            body = stringResource(R.string.worktree_delete_body, File(asking).name),
            onDismiss = { confirming = null },
            onConfirm = {
                confirming = null
                hidden = hidden + asking
            },
        )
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

/** The width of a row's menu, as in the chat menu. */
/** The folder as the sheet shows it: the phone's storage root is left out (2026-12-19, owner). */
internal fun shownPath(path: String): String =
    path.removePrefix("/storage/emulated/0").ifEmpty { "/" }

private val WorktreeMenuWidth = 150.dp

/**
 * One folder row. It fades and expands in when it appears. A long press on a worktree opens its menu (Details, Delete).
 * Delete fades the row out, and only then does the caller remove it, so the row never jumps out of the list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExistingRow(
    index: Int,
    directory: String,
    isMain: Boolean,
    active: Boolean,
    leaving: Boolean,
    busy: Boolean,
    mainLabel: String,
    onChat: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    /** Called once the row has faded out while leaving. The removal is sent from here. */
    onGone: () -> Unit,
) {
    val shown = remember(directory) { MutableTransitionState(false) }
    LaunchedEffect(leaving) { shown.targetState = !leaving }
    val currentGone by rememberUpdatedState(onGone)
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (leaving && shown.isIdle && !shown.targetState) currentGone()
    }
    var menuOpen by remember { mutableStateOf(false) }
    // Where the long press landed, in pixels inside the row. The menu opens from that point (2026-12-19, owner).
    var pressAt by remember { mutableStateOf(IntOffset.Zero) }
    val interaction = remember { MutableInteractionSource() }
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
    val detailsLabel = stringResource(R.string.worktree_menu_details)
    val deleteLabel = stringResource(R.string.worktree_menu_delete)
    AnimatedVisibility(
        visibleState = shown,
        enter = fadeIn(tween(220)) + expandVertically(tween(260)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .indication(interaction, LocalIndication.current)
                    .border(1.dp, border, CardShape)
                    .then(
                        if (busy || leaving) {
                            Modifier
                        } else {
                            Modifier.pointerInput(isMain) {
                                detectTapGestures(
                                    onPress = { at ->
                                        val press = PressInteraction.Press(at)
                                        interaction.emit(press)
                                        val released = tryAwaitRelease()
                                        interaction.emit(
                                            if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                                        )
                                    },
                                    onTap = { onChat() },
                                    // The main checkout has no menu: it is never removed from here.
                                    onLongPress = if (isMain) null else ({ at: Offset ->
                                        pressAt = IntOffset(at.x.roundToInt(), at.y.roundToInt())
                                        menuOpen = true
                                    }),
                                )
                            }
                        },
                    )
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
                        shownPath(directory),
                        color = ChatTheme.chat.muted,
                        fontSize = 11.sp,
                        fontFamily = Mono,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!isMain) {
                // An empty anchor at the press point. The menu hangs from it, so it opens where the finger was.
                Box(Modifier.offset { pressAt }.size(0.dp)) {
                    MaterialTheme(shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp))) {
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            modifier = Modifier.width(WorktreeMenuWidth).semantics { testTag = "worktree_menu_$index" },
                        ) {
                            ChatMenuItem(
                                text = detailsLabel,
                                icon = R.drawable.ic_chat_menu_info,
                                tag = "worktree_details_$index",
                                onClick = {
                                    menuOpen = false
                                    onDetails()
                                },
                            )
                            HorizontalDivider(color = ChatTheme.chat.toolBorder, modifier = Modifier.padding(vertical = 4.dp))
                            ChatMenuItem(
                                text = deleteLabel,
                                icon = R.drawable.ic_chat_menu_delete,
                                tag = "worktree_delete_$index",
                                color = MaterialTheme.colorScheme.error,
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The Delete confirmation (2026-12-19, owner): a short card in the sheet's surface, with Cancel and a red Delete. It fades
 * and scales in, and it fades out before the answer is acted on.
 */
@Composable
internal fun ConfirmDeleteDialog(title: String, body: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val shown = remember { MutableTransitionState(false) }
    var then by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(Unit) { shown.targetState = true }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState) {
            val action = then
            then = null
            action?.invoke()
        }
    }
    fun close(action: () -> Unit) {
        then = action
        shown.targetState = false
    }
    Dialog(onDismissRequest = { close(onDismiss) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
            AnimatedVisibility(
                visibleState = shown,
                enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.92f),
                exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.92f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(sheetSurface())
                        .border(1.dp, ChatTheme.chat.toolBorder, RoundedCornerShape(28.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        body,
                        color = ChatTheme.chat.muted,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConfirmPill(
                            text = stringResource(R.string.action_cancel),
                            tag = "worktree_delete_cancel",
                            fill = ChatTheme.chat.toolContainer,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            onClick = { close(onDismiss) },
                        )
                        ConfirmPill(
                            text = stringResource(R.string.worktree_delete_confirm),
                            tag = "worktree_delete_confirm",
                            fill = MaterialTheme.colorScheme.error,
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.weight(1f),
                            onClick = { close(onConfirm) },
                        )
                    }
                }
            }
        }
    }
}

/** A capsule button of the Delete confirmation. */
@Composable
private fun ConfirmPill(text: String, tag: String, fill: Color, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(onClick = onClick)
            .semantics { testTag = tag },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium)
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
        // The commit field (2026-12-19, owner): the commit name, then its tag. "Prompt N" counts oldest first; "Latest"
        // is the branch's current commit and shows only its name and the Latest tag.
        val latestLabel = stringResource(R.string.worktree_latest)
        val total = commitOptions.size
        val pickedIndex = if (commit.isEmpty()) 0 else commitOptions.indexOfFirst { it.id == commit }.coerceAtLeast(0)
        val picked = commitOptions.getOrNull(pickedIndex)
        val pickedLatest = commit.isEmpty() || pickedIndex == 0
        val pickedPrompt = stringResource(R.string.worktree_prompt_n, total - pickedIndex)
        DropdownField(
            iconPainter = painterResource(R.drawable.ic_tag),
            text = picked?.subject?.takeIf { it.isNotBlank() } ?: picked?.id?.take(7).orEmpty(),
            filled = true,
            enabled = branch != null && !busy && !noCommits,
            tag = "worktree_commit_pick",
            trailing = { if (pickedLatest) GreenTag(latestLabel) else GreenTag(pickedPrompt) },
            options = commitOptions.mapIndexed { index, c ->
                PickOption(
                    id = if (index == 0) "" else c.id,
                    label = c.id.take(7),
                    badge = stringResource(R.string.worktree_prompt_n, total - index),
                    subject = c.subject,
                    latest = if (index == 0) latestLabel else null,
                )
            },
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
internal fun SheetCircleButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    tag: String,
    rotation: Float = 0f,
    spinMillis: Int = 220,
    onClick: () -> Unit,
) = SheetCircleButton(
    icon = rememberVectorPainter(icon),
    label = label,
    enabled = enabled,
    tag = tag,
    rotation = rotation,
    spinMillis = spinMillis,
    onClick = onClick,
)

/** The same circle button for a drawable icon (the GitHub pull-request icon). */
@Composable
internal fun SheetCircleButton(
    icon: Painter,
    label: String,
    enabled: Boolean,
    tag: String,
    rotation: Float = 0f,
    spinMillis: Int = 220,
    iconSize: Dp = 24.dp,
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
            modifier = Modifier.size(iconSize).rotate(angle).clearAndSetSemantics { },
        )
    }
}

@Composable
internal fun CountPill(text: String) {
    // A small round count (2026-12-19, owner): one digit makes a true circle; more digits stretch it to a capsule.
    Box(
        modifier = Modifier
            .height(18.dp)
            .then(if (text.length > 1) Modifier.widthIn(min = 18.dp) else Modifier.width(18.dp))
            .clip(CircleShape)
            .background(ChatTheme.chat.toolContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ChatTheme.chat.muted, fontSize = 9.sp, fontFamily = Mono, maxLines = 1)
    }
}

/** A neutral tag: names a row without a status, such as the main checkout's "master". */
@Composable
internal fun TagPill(text: String) {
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

/** One row of a dropdown: an id to report, the text shown, and optional tiny green tags (a badge, a commit name). */
internal data class PickOption(
    val id: String,
    val label: String,
    val badge: String? = null,
    val subject: String? = null,
    /** A second tag, placed right of [badge] (2026-12-19: the "Latest" tag of a commit). */
    val latest: String? = null,
)

/** A tiny green tag: the commit names and the \"Latest\" marker. */
@Composable
internal fun GreenTag(text: String, modifier: Modifier = Modifier) {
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
internal fun PickRow(option: PickOption) {
    // The commit name is plain text; its tags sit at the right, the prompt number first and "Latest" after it.
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (option.label.isNotEmpty()) {
            Text(option.label, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono, maxLines = 1)
        }
        option.subject?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        option.badge?.let { GreenTag(it) }
        option.latest?.let { GreenTag(it) }
    }
}

@Composable
internal fun SheetPill(text: String, color: Color) {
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
internal fun SheetSectionLabel(text: String) {
    Text(
        text,
        color = ChatTheme.chat.onToolContainer,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 2.dp, top = 2.dp),
    )
}

@Composable
internal fun SheetFieldLabel(text: String) {
    Text(
        text,
        color = ChatTheme.chat.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp),
    )
}

/**
 * A dropdown field (2026-12-19, owner: no gap at the sides). The field and its list are one outlined element: the list
 * opens inside the field's outline, under a divider, at the field's exact width. There is no popup, so no side inset,
 * no rounded list corners, and no seam: the outline is the same shape open or closed. Tapping the field again closes it.
 */
@Composable
internal fun DropdownField(
    iconPainter: Painter,
    text: String,
    filled: Boolean,
    enabled: Boolean,
    tag: String,
    options: List<PickOption>,
    onPick: (String) -> Unit,
    badge: String? = null,
    /** Drawn after the text, at the right: the commit field's prompt and "Latest" tags. */
    trailing: (@Composable () -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) open = false }
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(PickShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, PickShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clickable(enabled = enabled) { open = !open }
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
            trailing?.invoke()
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = ChatTheme.chat.muted,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(200)) + expandVertically(tween(240)),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
        ) {
            Column {
                HorizontalDivider(color = ChatTheme.chat.toolBorder)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    options.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    open = false
                                    onPick(option.id)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PickRow(option)
                        }
                    }
                }
            }
        }
    }
}
