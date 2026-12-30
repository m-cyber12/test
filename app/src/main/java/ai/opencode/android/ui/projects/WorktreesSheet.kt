package ai.opencode.android.ui.projects

import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import ai.opencode.android.R
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import ai.opencode.android.github.PullRequest
import ai.opencode.android.github.RemoteListing
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.projects.ExtraFiles
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.projects.WorktreeSources
import ai.opencode.android.client.NoticeTone
import ai.opencode.android.ui.notice.SheetNotice
import ai.opencode.android.ui.chat.ChatMenuItem
import ai.opencode.android.ui.chat.sheetSurface
import ai.opencode.android.ui.theme.ChatTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.Switch
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

internal val Mono = FontFamily.Monospace
internal val Green = Color(0xFF5FB878)
internal val Red = Color(0xFFE5584F)

/** The refresh spin: one full turn, a little more, then back (degrees). */
private const val REFRESH_TURN = 360f
private const val REFRESH_EXTRA = 15f
internal val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
internal val CardShape = RoundedCornerShape(20.dp)
internal val PickShape = RoundedCornerShape(16.dp)

/** The opening motion of the rows (2026-12-19, owner): a section, a list and an arrow open in this time. */
internal const val MotionFadeMs = 220
internal const val MotionExpandMs = 260

/** One folder of the project: the main checkout (shown by its branch name), or a linked worktree. */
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
    /** True while the list is being read again: the refresh button turns until it is done. */
    refreshing: Boolean = false,
    /** Counts successful creates; the New section closes when it changes (2026-12-24, owner). */
    createdCount: Int = 0,
    noCommits: Boolean,
    problem: String,
    /** Files the user added by hand that no commit holds; null while they are read. */
    extra: ExtraFiles.Found? = null,
    includeExtra: Boolean = false,
    onIncludeExtra: (Boolean) -> Unit = {},
    onCreate: (String) -> Unit,
    onChatHere: (String) -> Unit,
    onRemove: (String) -> Unit,
    /** Opens the pull requests sheet (2026-12-18). */
    onOpenPulls: (remote: Boolean) -> Unit,
    /** Opens a worktree's details: its changed files and their changes (2026-12-19). */
    onDetails: (String) -> Unit,
    /** Whether the project is on GitHub: its sheet then has the Local and Remote tabs (2026-12-24, owner). */
    githubProject: Boolean = false,
    /** The repository's branches for the Remote tab; null while they load. */
    remote: RemoteListing? = null,
    /** Why the branches could not be read, or "". */
    remoteProblem: String = "",
    /** The repository's pull requests, shown on the Remote tab; null while they load. */
    pulls: List<PullRequest>? = null,
    /** Why the pull requests could not be read, or "". */
    pullsProblem: String = "",
    /** Opens a remote branch's details. */
    onRemoteDetails: (String) -> Unit = {},
    /** Opens a pull request on GitHub. */
    onOpenGithub: (String) -> Unit = {},
    /** Cuts a branch on GitHub from a chosen branch: the name, then the source (2026-12-24, owner: the + on the Remote tab). */
    onCreateBranch: (name: String, source: String) -> Unit = { _, _ -> },
    /** True while a write to GitHub runs; the Remote New section waits. */
    remoteBusy: Boolean = false,
    /** Counts successful GitHub branch creates; the Remote New section closes when it changes. */
    remoteCreated: Int = 0,
    onRefresh: () -> Unit,
    onClose: () -> Unit,
) {
    /** Whether the New worktree section is open. */
    var newOpen by remember(projectName) { mutableStateOf(false) }
    // A created worktree closes the New section with its usual exit animation (owner, 2026-12-24).
    LaunchedEffect(createdCount) { if (createdCount > 0) newOpen = false }
    /** Whether the New section of the Remote tab is open: its branch form, opened by the + in the header. */
    var remoteNewOpen by remember(projectName) { mutableStateOf(false) }
    LaunchedEffect(remoteCreated) { if (remoteCreated > 0) remoteNewOpen = false }
    // Refresh (owner, 2026-12-24): while the list is read again the icon turns a full turn plus a little more, comes back
    // to the start, pauses a second, and repeats. Each cycle runs to its end, so the icon never stops part way through.
    // Finite animations only: the UI layer may not hold an infinite one (phase10 gate).
    val refreshAngle = remember { Animatable(0f) }
    val refreshingNow by rememberUpdatedState(refreshing)
    LaunchedEffect(Unit) {
        while (true) {
            snapshotFlow { refreshingNow }.first { it }
            refreshAngle.snapTo(0f)
            do {
                refreshAngle.animateTo(REFRESH_TURN + REFRESH_EXTRA, tween(700))
                refreshAngle.animateTo(REFRESH_TURN, tween(220))
                delay(1000)
            } while (refreshingNow)
        }
    }
    /** The tab shown: false is Local, true is Remote (2026-12-24, owner). A local project has only Local. */
    var remoteOn by remember(projectName) { mutableStateOf(false) }
    val onRemote = githubProject && remoteOn
    /** Each tab keeps its own scroll position while the other is shown. */
    val localList = rememberLazyListState()
    val remoteList = rememberLazyListState()
    /** One full turn per tap of Refresh: a quick spin that shows the list is being read again. */
    /** The branch to start from: "" is the current commit, null until one is chosen. Required before Create. */
    var branch by remember(projectName) { mutableStateOf<String?>(null) }
    /** The commit to start from: "" is the latest commit of the chosen branch. */
    var commit by remember(projectName) { mutableStateOf("") }
    /** Folders whose Delete is confirmed. Their rows fade out first; the removal is sent when the fade ends. */
    var hidden by remember(projectName) { mutableStateOf(emptySet<String>()) }
    /** The folder whose Delete is waiting for the user's confirmation. */
    var confirming by remember(projectName) { mutableStateOf<String?>(null) }
    /** Rows this list has shown. A row that scrolls out and back in is shown at once; only a new row fades in (2026-12-20). */
    val shownRows = remember(projectName) { mutableSetOf<String>() }
    // A removal that failed brings its row back: once the request is over, no row stays hidden.
    LaunchedEffect(busy) {
        if (!busy) hidden = emptySet()
    }

    val rows = remember(entries, rootDirectory) { folderRows(entries, rootDirectory) }
    /** The main checkout's branch, from the start points the list is built with. */
    val mainBranch = refs?.sources?.firstOrNull { it.id == WorktreeSources.MAIN_ID }?.label
    val activeFolder = remember(rows, activeDirectory) {
        rows?.firstOrNull { sameFolder(it.directory, activeDirectory) }?.directory.orEmpty()
    }
    val branchNames = remember(remote) { remote?.branches?.map { it.name }.orEmpty() }
    val canCreate = branch != null && !busy && !noCommits
    // The start points that exist now (2026-12-19, owner: the menu matches the existing branches). The source of this
    // project, its commits, and the picks are all read from the list the app built.
    val source = refs?.sources?.firstOrNull { it.id == branch }
    val commitOptions = source?.commits.orEmpty()
    // A source that is gone (its worktree was removed) clears the pick; a commit that is not in the source clears too.
    LaunchedEffect(refs, branch) {
        if (refs == null) return@LaunchedEffect
        if (branch != null && source == null) {
            branch = null
            commit = ""
        } else if (commit.isNotEmpty() && commitOptions.none { it.id == commit }) {
            commit = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.9f)
            .clip(SheetShape)
            .background(sheetSurface())
            .border(1.dp, ChatTheme.chat.toolBorder, SheetShape)
            .navigationBarsPadding()
            .semantics { testTag = "worktrees_sheet" },
    ) {
        // A compact phone cannot fit a title/project and four 48dp targets on one row.
        // Keep Close with the heading; the animated action toolbar has its own row.
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        stringResource(R.string.worktree_sheet_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 20.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().semantics { testTag = "worktree_title" },
                    )
                    Text(
                        projectName, color = ChatTheme.chat.muted, fontSize = 12.sp, fontFamily = Mono,
                        lineHeight = 18.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().semantics { testTag = "worktree_project_$projectName" },
                    )
                }
                SheetCircleButton(Icons.Filled.Close, stringResource(R.string.worktree_close), true, "worktree_close", onClick = onClose)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // The + opens the New section of the tab shown: a local worktree, or a branch on GitHub (owner, 2026-12-24).
                val addOpen = if (onRemote) remoteNewOpen else newOpen
                AnimatedContent(
                    targetState = addOpen,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "newFormToggle",
                ) { opened ->
                    // A minus collapses this form; only the separate Close button is an X.
                    SheetCircleButton(
                        icon = if (opened) painterResource(R.drawable.ic_worktree_collapse) else rememberVectorPainter(Icons.Filled.Add),
                        label = stringResource(if (opened) R.string.worktree_hide_form else if (onRemote) R.string.remote_branch_new else R.string.worktree_new),
                        enabled = !onRemote || remote != null,
                        tag = "worktree_add",
                        onClick = { if (onRemote) remoteNewOpen = !remoteNewOpen else newOpen = !newOpen },
                    )
                }
                // 2026-12-18 (owner): the pull request button sits beside the new-branch (+) button.
                SheetCircleButton(
                    icon = painterResource(R.drawable.ic_pull_request),
                    label = stringResource(R.string.worktree_pulls_open),
                    enabled = true,
                    tag = "worktree_pulls",
                    // The Octicons glyph fills its whole box; 20 dp reads the same size as the 24 dp Material glyphs.
                    iconSize = 20.dp,
                    onClick = { onOpenPulls(onRemote) },
                )
                Spacer(Modifier.weight(1f))
                SheetCircleButton(
                    icon = Icons.Filled.Refresh,
                    label = stringResource(R.string.worktree_refresh),
                    enabled = !busy,
                    tag = "worktree_refresh",
                    liveRotation = { refreshAngle.value },
                    onClick = onRefresh,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(ChatTheme.chat.toolBorder))

        if (githubProject) {
            WorktreeTabs(
                remoteOn = remoteOn,
                onSelect = { remoteOn = it },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // The open form takes priority at EVERY text size; collapsing New restores the list.
            // Reserving a list row made even the collapsed Commit control clip in the GitHub variant.
            val maxFormHeight = maxHeight
            AnimatedContent(
                targetState = onRemote,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
                label = "worktreeTab",
            ) { remoteNow ->
                if (remoteNow) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        NewSection(open = remoteNewOpen, label = stringResource(R.string.remote_branch_new), maxHeight = maxFormHeight) {
                            NewRemoteBranchCard(
                                branches = branchNames,
                                defaultBranch = remote?.defaultBranch.orEmpty(),
                                busy = remoteBusy,
                                onCreate = onCreateBranch,
                            )
                        }
                        RemoteBranchList(
                            state = remoteList,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            listing = remote,
                            problem = remoteProblem,
                            pulls = pulls,
                            pullsProblem = pullsProblem,
                            onDetails = onRemoteDetails,
                            onOpenPull = onOpenGithub,
                        )
                    }
                } else {
                    // The New section is a plain column above the list, not a lazy item: a lazy item does not re-measure while its
                    // content animates, so the rows below did not move down as the source and commit menus opened.
                    Column(modifier = Modifier.fillMaxSize()) {
                        NewSection(open = newOpen, label = stringResource(R.string.worktree_new), maxHeight = maxFormHeight) {
                            NewWorktreeCard(
                                sources = refs?.sources.orEmpty(),
                                branch = branch,
                                commit = commit,
                                commitOptions = commitOptions,
                                busy = busy,
                                noCommits = noCommits,
                                canCreate = canCreate,
                                extra = extra,
                                includeExtra = includeExtra,
                                onIncludeExtra = onIncludeExtra,
                                onBranch = { picked ->
                                    branch = picked
                                    commit = ""
                                },
                                onCommit = { commit = it },
                                // A picked commit is the ref; with none picked, the source's own ref (master, or a worktree's head).
                                onCreate = { onCreate(if (commit.isNotEmpty()) commit else source?.ref.orEmpty()) },
                            )
                        }
                        // One scrolling list holds everything below the header, so many branches scroll.
                        LazyColumn(
                            state = localList,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 48.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "existing-label") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                                    )
                                }
                            } else {
                                itemsIndexed(list, key = { _, row -> row.directory }) { index, row ->
                                    // A row that moves (a new or removed row above it) slides to its place instead of jumping.
                                    Box(Modifier.animateItemPlacement()) {
                                        ExistingRow(
                                            index = index,
                                            directory = row.directory,
                                            // The main checkout is named by its branch (2026-12-22, owner), not by the project's folder.
                                            title = if (row.isMain) mainBranch.orEmpty() else File(row.directory).name.ifEmpty { row.directory },
                                            isMain = row.isMain,
                                            active = row.directory == activeFolder,
                                            leaving = row.directory in hidden,
                                            busy = busy,
                                            onChat = { onChatHere(row.directory) },
                                            onDetails = { onDetails(row.directory) },
                                            onDelete = { confirming = row.directory },
                                            onGone = { onRemove(row.directory) },
                                            shownRows = shownRows,
                                        )
                                    }
                                }
                                if (list.size <= 1) {
                                    item(key = "none") {
                                        Text(
                                            stringResource(R.string.worktree_empty),
                                            color = ChatTheme.chat.muted,
                                            fontSize = 13.sp,
                                            )
                                    }
                                }
                            }

                            if (noCommits) {
                                item(key = "no-commits") {
                                    SheetNotice(stringResource(R.string.worktree_no_commits), NoticeTone.ERROR, tag = "worktree_no_commits")
                                }
                            }
                            if (problem.isNotEmpty()) {
                                item(key = "problem") {
                                    SheetNotice(stringResource(R.string.worktree_repo_problem, problem), NoticeTone.ERROR, tag = "worktree_problem")
                                }
                            }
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
internal fun sameFolder(a: String, b: String): Boolean {
    if (a.trimEnd('/') == b.trimEnd('/')) return true
    return runCatching { File(a).canonicalPath == File(b).canonicalPath }.getOrDefault(false)
}

/** Keep the distinguishing folder tail visible instead of repeating Android's long private-storage prefix. */
internal fun shownPath(path: String): String {
    val parts = path.trimEnd('/').split('/').filter { it.isNotEmpty() }
    return if (parts.size > 3) "…/" + parts.takeLast(3).joinToString("/") else path.ifEmpty { "/" }
}

private val WorktreeMenuWidth = 150.dp

/**
 * One folder row. A row new to the list fades and expands in; scrolling never replays that. A long press on a worktree
 * opens its menu (Details, Delete). A visible 48dp actions button also opens it; main offers only Details.
 * Delete fades the row out, and only then does the caller remove it, so the row never jumps out of the list.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun ExistingRow(
    index: Int,
    directory: String,
    title: String,
    isMain: Boolean,
    active: Boolean,
    leaving: Boolean,
    busy: Boolean,
    onChat: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    /** Called once the row has faded out while leaving. The removal is sent from here. */
    onGone: () -> Unit,
    shownRows: MutableSet<String>,
) {
    // The state is kept by the list, not the row: a row scrolled off screen is disposed, and must come back without a fade.
    val shown = remember(directory) { MutableTransitionState(directory in shownRows) }
    LaunchedEffect(directory) { shownRows += directory }
    LaunchedEffect(leaving) { shown.targetState = !leaving }
    val currentGone by rememberUpdatedState(onGone)
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (leaving && shown.isIdle && !shown.targetState) currentGone()
    }
    var menuOpen by remember { mutableStateOf(false) }
    // Where the long press landed, in pixels inside the row. The menu opens from that point (2026-12-19, owner).
    var pressAt by remember { mutableStateOf(IntOffset.Zero) }
    var menuFromButton by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val border by animateColorAsState(
        if (active) ChatTheme.chat.goldBright.copy(alpha = 0.4f) else ChatTheme.chat.toolBorder,
        animationSpec = tween(220),
        label = "rowBorder",
    )
    val iconTint by animateColorAsState(
        if (active) ChatTheme.chat.onGold else ChatTheme.chat.muted,
        animationSpec = tween(220),
        label = "rowIcon",
    )
    val detailsLabel = stringResource(R.string.worktree_menu_details)
    val deleteLabel = stringResource(R.string.worktree_menu_delete)
    val chatLabel = stringResource(R.string.project_tab_chat)
    val actionsLabel = stringResource(R.string.projects_menu, title)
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
                                        menuFromButton = false
                                        menuOpen = true
                                    }),
                                )
                            }
                        },
                    )
                    .semantics(mergeDescendants = true) {
                        testTag = "worktree_chat_$index"
                        role = Role.Button
                        if (busy || leaving) {
                            disabled()
                        } else {
                            // pointerInput alone is invisible to TalkBack, keyboards and UI Automator.
                            onClick(label = chatLabel) { onChat(); true }
                            if (!isMain) onLongClick(label = actionsLabel) {
                                pressAt = IntOffset.Zero
                                menuFromButton = false
                                menuOpen = true
                                true
                            }
                        }
                    }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .semantics { testTag = "worktree_icon_$index" }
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
                            title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontFamily = Mono,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (isMain || active) {
                        Text(
                            listOfNotNull(
                                stringResource(R.string.worktree_main).takeIf { isMain },
                                stringResource(R.string.worktree_active).takeIf { active },
                            ).joinToString(" · "),
                            color = ChatTheme.chat.onToolContainer,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.semantics { testTag = "worktree_state_$index" },
                        )
                    }
                    Text(
                        shownPath(directory),
                        color = ChatTheme.chat.muted,
                        fontSize = 11.sp,
                        fontFamily = Mono,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SheetCircleButton(
                    icon = Icons.Filled.MoreVert,
                    label = actionsLabel,
                    enabled = !busy && !leaving,
                    tag = "worktree_actions_$index",
                    onClick = {
                        menuFromButton = true
                        menuOpen = true
                    },
                )
            }
            // Main has read-only Details as well; Delete is NEVER rendered for the main checkout.
            run {
                // Long presses retain their press-point anchor; the visible menu works without discovering a hold.
                val anchor = if (menuFromButton) {
                    Modifier.align(Alignment.TopEnd).padding(14.dp).size(48.dp)
                } else {
                    Modifier.offset { pressAt }.size(0.dp)
                }
                Box(anchor) {
                    MaterialTheme(shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp))) {
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            modifier = Modifier.width(WorktreeMenuWidth).semantics {
                                testTag = "worktree_menu_$index"
                                testTagsAsResourceId = true
                            },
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
                            if (!isMain) {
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
}

/**
 * The Delete confirmation of worktrees and pull requests (2026-12-19, owner: the same card as every other confirmation).
 * A destructive [ConfirmCard] with the worktree Delete tags.
 */
@Composable
internal fun ConfirmDeleteDialog(title: String, body: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmCard(
        icon = R.drawable.ic_chat_menu_delete,
        tone = ConfirmTone.DESTRUCTIVE,
        title = title,
        body = body,
        confirmText = stringResource(R.string.worktree_delete_confirm),
        confirmTag = "worktree_delete_confirm",
        cancelTag = "worktree_delete_cancel",
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}

/** Only the fields scroll. The primary action stays outside this viewport and is never clipped by a menu. */
@Composable
internal fun ColumnScope.ScrollingForm(tag: String, resetKey: Any? = null, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    // Entering/leaving a picker is an explicit form view change, not a stale offset into other fields.
    LaunchedEffect(resetKey) { scroll.scrollTo(0) }
    Column(
        modifier = Modifier.weight(1f, fill = false).fillMaxWidth()
            .verticalScroll(scroll).semantics { testTag = tag },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
    AnimatedVisibility(
        visible = scroll.canScrollForward || scroll.canScrollBackward,
        enter = fadeIn(tween(180)), exit = fadeOut(tween(140)),
    ) {
        Text(
            stringResource(R.string.worktree_scroll_options),
            color = ChatTheme.chat.muted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(vertical = 2.dp),
        )
    }
}

/** Source/commit/extra fields scroll independently of the pinned Create action. */
@Composable
private fun ColumnScope.NewWorktreeCard(
    sources: List<ProjectGit.Source>,
    branch: String?,
    commit: String,
    commitOptions: List<ProjectGit.Commit>,
    busy: Boolean,
    noCommits: Boolean,
    canCreate: Boolean,
    extra: ExtraFiles.Found?,
    includeExtra: Boolean,
    onIncludeExtra: (Boolean) -> Unit,
    onBranch: (String) -> Unit,
    onCommit: (String) -> Unit,
    onCreate: () -> Unit,
) {
    // An open picker gets the fields viewport to itself, instead of pushing the next label
    // half-under the footer. The outlined field/arrow still closes it; picking restores the form.
    var choosing by remember { mutableStateOf<String?>(null) }
    ScrollingForm("worktree_form_scroll", resetKey = choosing) {
        if (choosing != "commit") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetFieldLabel(stringResource(R.string.worktree_branches))
                if (choosing == "source") CountPill(sources.size.toString())
            }
            // Source branch: master and the existing branches only (the app's own project branch is left out by the caller).
            DropdownField(
                iconPainter = painterResource(R.drawable.ic_call_split),
                text = sources.firstOrNull { it.id == branch }?.label ?: stringResource(R.string.worktree_pick_branch),
                filled = sources.any { it.id == branch },
                enabled = !busy && !noCommits,
                tag = "worktree_branch_pick",
                options = sources.map { PickOption(it.id, it.label) },
                expanded = choosing == "source",
                onExpandedChange = { choosing = if (it) "source" else null },
                onPick = onBranch,
            )
        }
        if (choosing != "source") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetFieldLabel(stringResource(R.string.worktree_commits))
                if (choosing == "commit") CountPill(commitOptions.size.toString())
            }
            // "Latest" is the branch's current commit and is selected by default; the other commits follow it. The list holds
            // only this branch's own prompt commits (the app's merges and auto-saves are not listed).
            val latestLabel = stringResource(R.string.worktree_latest)
            val pickedIndex = if (commit.isEmpty()) 0 else commitOptions.indexOfFirst { it.id == commit }.coerceAtLeast(0)
            val picked = commitOptions.getOrNull(pickedIndex)
            val pickedLatest = commit.isEmpty() || pickedIndex == 0
            DropdownField(
                iconPainter = painterResource(R.drawable.ic_tag),
                text = picked?.id?.take(7).orEmpty(),
                filled = true,
                enabled = branch != null && !busy && !noCommits,
                tag = "worktree_commit_pick",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (pickedLatest) {
                            GreenTag(latestLabel)
                        } else {
                            picked?.prompt?.let { GreenTag(stringResource(R.string.worktree_prompt_n, it)) }
                        }
                    }
                },
                options = commitOptions.mapIndexed { index, c ->
                    PickOption(
                        id = if (index == 0) "" else c.id,
                        label = c.id.take(7),
                        badge = c.prompt?.let { stringResource(R.string.worktree_prompt_n, it) },
                        latest = if (index == 0) latestLabel else null,
                    )
                },
                expanded = choosing == "commit",
                onExpandedChange = { choosing = if (it) "commit" else null },
                onPick = onCommit,
            )
        }
        if (choosing == null && extra != null && !extra.empty) {
            ExtraFilesRow(
                extra = extra,
                checked = includeExtra,
                enabled = !busy && !noCommits && branch != null,
                onChange = onIncludeExtra,
            )
        }
    }
    CreateButton(
        text = stringResource(R.string.worktree_create_btn),
        icon = rememberVectorPainter(Icons.Filled.Add),
        enabled = canCreate,
        tag = "worktree_create",
        onClick = onCreate,
    )
}

/**
 * The toggle for files the user added by hand (2026-12-19, owner). It shows how many files, and their size, and the switch
 * carries them into the new worktree. Above the copy limit the switch is disabled and says so.
 */
@Composable
private fun ExtraFilesRow(extra: ExtraFiles.Found, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val mb = "%.1f".format(extra.bytes / 1048576.0)
    val tooLarge = extra.tooLarge
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PickShape)
            .background(ChatTheme.chat.toolContainer)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(R.string.worktree_extra_title),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp,
            )
            Text(
                if (tooLarge) {
                    stringResource(R.string.worktree_extra_large, extra.count, mb)
                } else {
                    stringResource(R.string.worktree_extra_detail, extra.count, mb)
                },
                color = ChatTheme.chat.muted,
                fontSize = 12.sp,
            )
        }
        Switch(
            checked = checked && !tooLarge,
            onCheckedChange = onChange,
            enabled = enabled && !tooLarge,
            modifier = Modifier.semantics { testTag = "worktree_extra_toggle" },
        )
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
    iconSize: Dp = 24.dp,
    liveRotation: (() -> Float)? = null,
    onClick: () -> Unit,
) = SheetCircleButton(
    icon = rememberVectorPainter(icon),
    label = label,
    enabled = enabled,
    tag = tag,
    rotation = rotation,
    spinMillis = spinMillis,
    iconSize = iconSize,
    liveRotation = liveRotation,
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
    tint: Color? = null,
    background: Color? = null,
    /** A rotation driven elsewhere (the refresh spin); when set it replaces the tween on [rotation]. */
    liveRotation: (() -> Float)? = null,
    onClick: () -> Unit,
) {
    // Finite rotations are shared by disclosure controls and the refresh animation.
    val angle by animateFloatAsState(rotation, animationSpec = tween(spinMillis), label = "iconRotate")
    Box(
        modifier = Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(background ?: ChatTheme.chat.toolContainer)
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
            tint = tint ?: ChatTheme.chat.onToolContainer,
            modifier = Modifier.size(iconSize).graphicsLayer { rotationZ = liveRotation?.invoke() ?: angle }.clearAndSetSemantics { },
        )
    }
}

/**
 * The item count after a section label (2026-12-19, owner: a smaller circle, the number centred exactly in it). A fixed
 * 16 dp circle with a gold tint. The text line is trimmed to the digits, with no font padding, so they sit in the middle.
 * Counts above 99 read "99+", in a smaller size so the circle never stretches.
 */
@Composable
internal fun CountPill(text: String) {
    val shown = text.toIntOrNull()?.let { if (it > 99) "99+" else it.toString() } ?: text
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(ChatTheme.chat.goldBright.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            shown,
            color = ChatTheme.chat.goldBright,
            style = TextStyle(
                fontSize = if (shown.length > 2) 6.sp else 8.sp,
                lineHeight = 8.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = Mono,
                textAlign = TextAlign.Center,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
            maxLines = 1,
            softWrap = false,
        )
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

/** A tiny green tag: the commit names and the "Latest" marker. */
@Composable
internal fun GreenTag(text: String, modifier: Modifier = Modifier) {
    val color = ChatTheme.chat.success
    Text(
        text,
        modifier = modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = color,
        fontSize = 10.sp,
        lineHeight = 14.sp,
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
            Text(option.label, color = ChatTheme.chat.muted, fontSize = 12.sp, lineHeight = 18.sp,
                fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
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

/**
 * A New section that slides open above its list. Its height is bounded by the remaining body viewport, not the
 * device's total screen height. Fields can scroll; the label and primary action stay visible in both project variants.
 */
@Composable
internal fun NewSection(open: Boolean, label: String, maxHeight: Dp, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = open,
        enter = fadeIn(tween(MotionFadeMs)) + expandVertically(tween(MotionExpandMs)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(220)),
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = maxHeight)
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 10.dp)
                .semantics { testTag = "worktree_new_section" }
                .shadow(6.dp, CardShape)
                .clip(CardShape)
                .background(ChatTheme.chat.toolContainer)
                .border(1.dp, ChatTheme.chat.toolBorder, CardShape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SheetSectionLabel(label)
            content()
        }
    }
}

/** A single-line text field in the 52 dp box of the forms; it dims while it cannot be edited. */
@Composable
internal fun SheetTextField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    tag: String,
    placeholder: String = "",
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(PickShape)
            .background(ChatTheme.chat.toolContainer)
            .border(1.dp, ChatTheme.chat.toolBorder, PickShape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(
                placeholder,
                color = ChatTheme.chat.muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = { onValueChange(it.replace('\n', ' ')) },
            singleLine = true,
            enabled = enabled,
            textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp),
            cursorBrush = SolidColor(ChatTheme.chat.goldBright),
            modifier = Modifier.fillMaxWidth().semantics { testTag = tag },
        )
    }
}

@Composable
internal fun SheetSectionLabel(text: String) {
    Text(
        text,
        color = ChatTheme.chat.onToolContainer,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
internal fun SheetFieldLabel(text: String) {
    Text(
        text,
        color = ChatTheme.chat.muted,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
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
    /** Worktree forms coordinate exclusive pickers; other callers keep the same self-contained field. */
    expanded: Boolean? = null,
    onExpandedChange: (Boolean) -> Unit = {},
) {
    var internalOpen by remember { mutableStateOf(false) }
    val open = expanded ?: internalOpen
    fun setOpen(value: Boolean) {
        internalOpen = value
        onExpandedChange(value)
    }
    LaunchedEffect(enabled) { if (!enabled && open) setOpen(false) }
    // The arrow turns 180 degrees on open and back on close, with one time and curve both ways (DESIGN §5).
    val turn by animateFloatAsState(if (open) 180f else 0f, animationSpec = tween(MotionFadeMs), label = "dropdownArrow")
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
                .clickable(enabled = enabled) { setOpen(!open) }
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
            // The name always shows (2026-12-22, owner: a worktree showed only its badge). The badge follows it.
            Text(
                text,
                color = if (filled) MaterialTheme.colorScheme.onSurface else ChatTheme.chat.muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            badge?.let { GreenTag(it) }
            trailing?.invoke()
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = ChatTheme.chat.muted,
                modifier = Modifier.size(20.dp).rotate(turn).clearAndSetSemantics { },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(MotionFadeMs)) + expandVertically(tween(MotionExpandMs)),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(200)),
        ) {
            Column {
                HorizontalDivider(color = ChatTheme.chat.toolBorder)
                Column(
                    Modifier
                        .fillMaxWidth(),
                ) {
                    options.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    setOpen(false)
                                    onPick(option.id)
                                }
                                .semantics { testTag = "${tag}_option_${option.id.ifEmpty { "latest" }}" }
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
