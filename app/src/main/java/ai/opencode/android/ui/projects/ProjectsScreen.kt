package ai.opencode.android.ui.projects
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import kotlinx.coroutines.launch
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import ai.opencode.android.ui.common.GoldCapsuleButton

import ai.opencode.android.R
import ai.opencode.android.projects.Project
import ai.opencode.android.projects.ProjectStore
import ai.opencode.android.ui.common.EmptyState
import ai.opencode.android.ui.common.relativeTimeLabel
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import ai.opencode.android.ui.common.SheetDialog
import ai.opencode.android.ui.common.SheetScrim
import ai.opencode.android.ui.chat.sheetSurface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Close
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.unit.IntOffset
import ai.opencode.android.ui.chat.ChatMenuItem
import kotlin.math.roundToInt

/** One session (chat) inside a project, as the server lists it. */
data class ProjectSession(val id: String, val title: String, val updatedAtMs: Long)

/** A workspace root the app can switch to. [current] is the one it uses now. */
data class KnownWorkspace(val path: String, val projectCount: Int, val current: Boolean)

/**
 * The page's list, flattened: the expanded project's conversations are REAL lazy
 * items of the one LazyColumn, not an eager loop inside a row - a project can
 * hold arbitrarily many sessions, and phase 6's list rule (check-ui-lists) is
 * exactly about collections like that.
 */
private sealed interface PageRow {
    val key: String
    data class Header(val project: Project) : PageRow {
        override val key get() = "p:" + project.name
    }
    data class NoSessions(val projectName: String) : PageRow {
        override val key get() = "e:" + projectName
    }
    data class OneSession(val projectName: String, val session: ProjectSession) : PageRow {
        override val key get() = "s:" + session.id
    }
    data class NewSession(val projectName: String) : PageRow {
        override val key get() = "n:" + projectName
    }
}

/**
 * Choosing, creating and managing the folders the agent works in.
 *
 * Phase 6 kept this to list, create, open. Phase 7 adds the rest of workspace
 * management: import a folder from outside the app (via the system picker),
 * export a project as a zip, rename, and delete. Every project lives under the
 * app's own storage ([ProjectStore]) and the server scopes sessions by that
 * directory, so "project" here means exactly what it means to OpenCode - and
 * nothing here exposes the rest of the Android filesystem to the agent.
 *
 * Phase 10 continuation v6: the page now shows the workspace it is a listing OF.
 * The folder sits at the top with a Switch action (and the small import action);
 * only that folder's projects are listed, as expandable rows - expanding reveals
 * the project's sessions with New/Rename/Delete actions; a collapsed History
 * section keeps previously used folders discoverable (tap switches back) so a
 * switch never looks like data loss. Project-level rename/files/export/delete
 * stay in the long-press menu (2026-12-30).
 *
 * The screen stays a pure function of its parameters: every management action is
 * a callback the caller (AppRoot) wires to [ProjectStore] and the SAF transfer.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProjectsScreen(
    projects: List<Project>,
    activeName: String,
    runtimeLine: String,
    onCreate: (String) -> Unit,
    onOpen: (String) -> Unit,
    onBack: (() -> Unit)?,
    // v9.41 (owner item 11): workspacePath / onBrowseWorkspace / onImport and
    // the Workspace card they fed left this screen for good - Settings owns
    // the workspace now. `workspaces` remains for the collapsed history row.
    workspaces: List<KnownWorkspace> = emptyList(),
    onSwitchTo: (String) -> Unit = {},
    sessions: Map<String, List<ProjectSession>> = emptyMap(),
    expandedName: String = "",
    /** The chat that is open now. It is shown selected in the project's chat list (Details). */
    activeSession: String = "",
    onToggleExpand: (String) -> Unit = {},
    onOpenSession: (String, String) -> Unit = { _, _ -> },
    onNewSession: (String) -> Unit = {},
    onRenameSession: (String, String) -> Unit = { _, _ -> },
    onDeleteSession: (String) -> Unit = {},
    onRename: (String, String) -> Unit = { _, _ -> },
    onDelete: (String) -> Unit = {},
    onExport: (String) -> Unit = {},
    onFiles: (String) -> Unit = {},
    importError: String = "",
    /**
     * Something the user should know about the project *location* (Phase 10
     * continuation v3: a storage change moved their projects, or could not). Shown
     * on this screen, not only on the Files screen, because this is the screen the
     * app opens on - a move the user never sees is a move that looks like data loss.
     */
    notice: String = "",
    sessionCounts: Map<String, Int> = emptyMap(),
    /** v9.26: GitHub-in-create-card UX - all defaulted so gate call sites stay valid. */
    /** v9.30 (owner): GitHub projects LOOK different - these names get the mark. */
    githubProjects: Set<String> = emptySet(),
    githubConnected: Boolean = false,
    githubRepos: List<ai.opencode.android.github.GithubRepos.Repo> = emptyList(),
    githubBusy: Boolean = false,
    githubProgress: String = "",
    githubError: String = "",
    onLoadGithubRepos: () -> Unit = {},
    onConnectGithub: () -> Unit = {},
    onCreateFromRepo: (ai.opencode.android.github.GithubRepos.Repo, String, String) -> Unit = { _, _, _ -> },
    /** The branches of the picked repository, for its branch picker (UI review 2, owner: branch selector). */
    githubBranches: List<String> = emptyList(),
    githubBranchesFor: String = "",
    onLoadGithubBranches: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
) {
    var renameTarget by remember { mutableStateOf<Project?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Project?>(null) }
    var sessionDeleteTarget by remember { mutableStateOf<ProjectSession?>(null) }
    var sessionRenameTarget by remember { mutableStateOf<ProjectSession?>(null) }
    var sessionRenameText by rememberSaveable { mutableStateOf("") }
    var detailsTarget by remember { mutableStateOf<Project?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var createOpen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    // The header's count fades out while the list is scrolled, and comes back at the top (2026-12-30, owner).
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
    val countAlpha by animateFloatAsState(targetValue = if (scrolled) 0f else 1f, animationSpec = tween(220), label = "projects_count")
    // The title size follows where the list is, in both directions (owner, 2027-01-01: no lag, no snap, and no change
    // near the bottom). The distance from the top is read from the list itself: the first row's offset, plus the rows above
    // it estimated from the visible rows' average height. Pure state, so it moves frame by frame with the finger.
    val density = LocalDensity.current
    val collapseMaxPx = with(density) { 240.dp.toPx() }
    val collapseProgress by remember(collapseMaxPx) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            val first = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset.toFloat()
            val scrolledPx = if (first == 0 || visible.isEmpty()) {
                offset
            } else {
                val rowPx = visible.sumOf { it.size + info.mainAxisItemSpacing }.toFloat() / visible.size
                first * rowPx + offset
            }
            (scrolledPx / collapseMaxPx).coerceIn(0f, 1f)
        }
    }
    val scope = rememberCoroutineScope()
    // The focus request waits for the list to reach the top, then takes the field and opens the keyboard.
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var focusWanted by remember { mutableStateOf(false) }
    LaunchedEffect(focusWanted, scrolled) {
        if (focusWanted && !scrolled) {
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
            focusWanted = false
        }
    }
    // A new search starts at the top of the list.
    LaunchedEffect(query) { listState.scrollToItem(0) }
    // The header uses the model selector sheet's background, and fades to transparent below the back and search buttons.
    val headerBase = sheetSurface()
    val headerBrush = Brush.verticalGradient(
        colorStops = arrayOf(0f to headerBase, 0.66f to headerBase, 1f to androidx.compose.ui.graphics.Color.Transparent),
    )
    val chat = ChatTheme.chat
    val shownProjects = remember(projects, query) {
        val q = query.trim()
        if (q.isEmpty()) projects else projects.filter { it.name.contains(q, ignoreCase = true) }
    }
    // The count follows the search: it tells how many rows the list shows.
    val countText = LocalContext.current.resources.getQuantityString(R.plurals.projects_count, shownProjects.size, shownProjects.size)
    val searchLabel = stringResource(R.string.projects_search)
    val newLabel = stringResource(R.string.projects_new)

    Box(modifier = modifier.fillMaxSize().semantics { testTag = "projects_screen" }) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerBrush)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                // The same circle as the details sheet's close button (40 dp, 24 dp icon), so the sizes match.
                SheetCircleButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = stringResource(R.string.action_back),
                    enabled = true,
                    tag = "projects_back",
                    onClick = onBack,
                )
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = stringResource(R.string.projects_title),
                fontSize = lerp(32f, 22f, collapseProgress).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.width(8.dp))
            // The count sits on the title's baseline, not its centre (owner, 2027-01-01).
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall,
                color = chat.muted,
                modifier = Modifier
                    .alignByBaseline()
                    .alpha(countAlpha)
                    .clip(RoundedCornerShape(50))
                    .background(chat.muted.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            Spacer(Modifier.weight(1f))
            AnimatedVisibility(
                visible = scrolled,
                enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.6f),
                exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.6f),
            ) {
                SheetCircleButton(
                    icon = Icons.Filled.Search,
                    label = searchLabel,
                    enabled = true,
                    tag = "projects_search_open",
                    onClick = {
                        focusWanted = true
                        scope.launch { listState.animateScrollToItem(0) }
                    },
                )
            }
        }
        // v9.41 (owner item 11): the "Workspace" box that led this page is
        // GONE. Everything it held was either reachable from elsewhere already
        // or now lives in the one place that owns it - Settings > Workspace,
        // which carries the path, the import action and the known-workspace
        // switcher as a dedicated dropdown. The page leads with what the page
        // is for: projects. (The collapsed history row below keeps a quick
        // path back to folders this app has worked in.)
        if (importError.isNotBlank()) {
            Text(
                text = stringResource(R.string.projects_import_failed, importError),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
        if (notice.isNotBlank()) {
            Text(
                text = notice,
                style = MaterialTheme.typography.labelSmall,
                color = ChatTheme.chat.attention,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .semantics { testTag = "projects_notice" },
            )
        }
        val pageRows = remember(shownProjects, expandedName, sessions) {
            buildList {
                for (project in shownProjects) {
                    add(PageRow.Header(project))
                    if (project.name == expandedName) {
                        val list = sessions[project.name].orEmpty()
                        if (list.isEmpty()) add(PageRow.NoSessions(project.name))
                        for (sess in list) add(PageRow.OneSession(project.name, sess))
                        add(PageRow.NewSession(project.name))
                    }
                }
            }
        }
        // The search bar floats over the list: no container, only the outline, 16 dp below the header (2026-12-31, owner).
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().semantics { testTag = "project_list" },
            state = listState,
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 84.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (projects.isEmpty()) {
                item(key = "projects_empty") {
                    EmptyState(
                        title = stringResource(R.string.projects_empty_title),
                        body = stringResource(R.string.projects_empty_body),
                    )
                }
            }
            items(items = pageRows, key = { it.key }) { row ->
                Box(Modifier.fillMaxWidth().animateItemPlacement()) {
                when (row) {
                    is PageRow.Header -> ProjectRow(
                        project = row.project,
                        active = row.project.name == activeName,
                        github = row.project.name in githubProjects,
                        expanded = row.project.name == expandedName,
                        sessionCount = sessionCounts[row.project.name]
                            ?: (sessions[row.project.name]?.size ?: 0),
                        now = now,
                        onToggle = { onToggleExpand(row.project.name) },
                        onDetails = { detailsTarget = row.project },
                        onRename = {
                            renameText = row.project.name
                            renameTarget = row.project
                        },
                        onDelete = { deleteTarget = row.project },
                        onExport = { onExport(row.project.name) },
                    )
                    is PageRow.NoSessions -> Text(
                        text = stringResource(R.string.projects_sessions_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = ChatTheme.chat.muted,
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp),
                    )
                    is PageRow.OneSession -> SessionRow(
                        session = row.session,
                        now = now,
                        active = row.session.id == activeSession,
                        onOpen = { onOpenSession(row.projectName, row.session.id) },
                        onRename = {
                            sessionRenameText = row.session.title
                            sessionRenameTarget = row.session
                        },
                        onDelete = { sessionDeleteTarget = row.session },
                    )
                    is PageRow.NewSession -> NewSessionButton(
                        projectName = row.projectName,
                        onNewSession = { onNewSession(row.projectName) },
                    )
                }
                }
            }
        }
        // Qualified, so the Column's own AnimatedVisibility overload is not picked for this Box child.
        androidx.compose.animation.AnimatedVisibility(
            visible = !scrolled,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 2 },
        ) {
            ProjectSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = searchLabel,
                tag = "projects_search",
                focusRequester = focusRequester,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp),
            )
        }
        }
    }
    // The New project FAB, bottom end. It opens the create form in a sheet.
    FloatingActionButton(
        onClick = { createOpen = true },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 16.dp, bottom = 16.dp)
            .semantics { testTag = "projects_new_fab"; contentDescription = newLabel },
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = null,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
    }

    if (createOpen) {
        // The create form is the same card as before, in a sheet. Creating closes the sheet.
        CreateProjectSheet(
            existing = projects.map { it.name },
            onCreate = { name ->
                onCreate(name)
                createOpen = false
            },
            onCreateFromRepo = { repo, name, branch ->
                onCreateFromRepo(repo, name, branch)
                createOpen = false
            },
            onDismiss = { createOpen = false },
            githubConnected = githubConnected,
            githubRepos = githubRepos,
            githubBusy = githubBusy,
            githubProgress = githubProgress,
            githubError = githubError,
            githubBranches = githubBranches,
            githubBranchesFor = githubBranchesFor,
            onLoadGithubRepos = onLoadGithubRepos,
            onLoadGithubBranches = onLoadGithubBranches,
            onConnectGithub = onConnectGithub,
        )
    }

    renameTarget?.let { target ->
        RenameDialog(
            project = target,
            name = renameText,
            onNameChange = { renameText = it },
            onConfirm = {
                onRename(target.name, renameText)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    deleteTarget?.let { target ->
        // A project delete is a destructive confirmation: the shared card (2026-12-19, owner).
        ConfirmCard(
            icon = R.drawable.ic_chat_menu_delete,
            tone = ConfirmTone.DESTRUCTIVE,
            title = stringResource(R.string.projects_delete_title, target.name),
            body = stringResource(R.string.projects_delete_body),
            confirmText = stringResource(R.string.projects_delete_confirm),
            confirmTag = "project_delete_confirm",
            cancelTag = "project_delete_cancel",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                onDelete(target.name)
                deleteTarget = null
            },
        )
    }

    sessionRenameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { sessionRenameTarget = null },
            title = { Text(stringResource(R.string.projects_session_rename)) },
            text = {
                OutlinedTextField(
                    value = sessionRenameText,
                    onValueChange = { sessionRenameText = it },
                    label = { Text(stringResource(R.string.projects_rename_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "session_rename_input" },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameSession(target.id, sessionRenameText)
                        sessionRenameTarget = null
                    },
                    enabled = sessionRenameText.isNotBlank(),
                    modifier = Modifier.semantics { testTag = "session_rename_save" },
                ) { Text(stringResource(R.string.projects_rename_save), textAlign = TextAlign.Center) }
            },
            dismissButton = {
                TextButton(onClick = { sessionRenameTarget = null }) { Text(stringResource(R.string.action_cancel), textAlign = TextAlign.Center) }
            },
        )
    }

    sessionDeleteTarget?.let { target ->
        ConfirmCard(
            icon = R.drawable.ic_chat_menu_delete,
            tone = ConfirmTone.DESTRUCTIVE,
            title = stringResource(R.string.projects_session_delete_title, activeName),
            body = stringResource(R.string.projects_session_delete_body),
            confirmText = stringResource(R.string.projects_session_delete_confirm),
            confirmTag = "session_delete_confirm",
            cancelTag = "session_delete_cancel",
            onDismiss = { sessionDeleteTarget = null },
            onConfirm = {
                onDeleteSession(target.id)
                sessionDeleteTarget = null
            },
        )
    }

    detailsTarget?.let { target ->
        ProjectDetailsSheet(
            project = target,
            sessions = sessions[target.name].orEmpty(),
            now = now,
            activeSession = activeSession,
            onOpen = { id -> onOpenSession(target.name, id) },
            onDismiss = { detailsTarget = null },
        )
    }

}

/**
 * v7 redesign: the rounded code-glyph tile that leads a project row - the
 * reference design's one-glance "this is a codebase" mark. Text, not an icon
 * asset: material-icons-core has no code glyph, and a mono "</>" IS the brand.
 */
@Composable
private fun ProjectGlyph(active: Boolean, github: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .background(
                color = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                shape = MaterialTheme.shapes.small,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // v9.30 (owner): a GitHub project must LOOK different from a default
        // one - its tile carries the GitHub mark instead of the "</>" glyph.
        if (github) {
            Icon(
                painter = painterResource(R.drawable.ic_github_mark),
                contentDescription = stringResource(R.string.projects_github_label),
                modifier = Modifier
                    .size(22.dp)
                    .semantics { testTag = "project_github_mark" },
                tint = if (active) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        } else {
            Text(
                text = stringResource(R.string.project_glyph),
                style = MonoSmall,
                fontWeight = FontWeight.Bold,
                color = if (active) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        }
    }
}

@Composable
private fun RenameDialog(
    project: Project,
    name: String,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.projects_rename)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.projects_folder) + ": " + project.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = ChatTheme.chat.muted,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text(stringResource(R.string.projects_rename_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().semantics { testTag = "project_rename_input" },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = name.isNotBlank(),
                modifier = Modifier.semantics { testTag = "project_rename_save" },
            ) {
                Text(stringResource(R.string.projects_rename_save), textAlign = TextAlign.Center)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), textAlign = TextAlign.Center) }
        },
    )
}

@Composable
private fun CreateProjectCard(
    onCreate: (String) -> Unit,
    existing: List<String>,
    githubConnected: Boolean = false,
    githubRepos: List<ai.opencode.android.github.GithubRepos.Repo> = emptyList(),
    githubBusy: Boolean = false,
    githubProgress: String = "",
    githubError: String = "",
    githubBranches: List<String> = emptyList(),
    githubBranchesFor: String = "",
    onLoadRepos: () -> Unit = {},
    onLoadBranches: (String) -> Unit = {},
    onConnectGithub: () -> Unit = {},
    onCreateFromRepo: (ai.opencode.android.github.GithubRepos.Repo, String, String) -> Unit = { _, _, _ -> },
) {
    var name by rememberSaveable { mutableStateOf("") }
    // v9.26 (owner): GitHub lives in THIS card. Toggle on -> pick a repo -> Create clones it as the project
    // (one opencode/<project> branch for all its chats). Saved, not remembered (UI review 2, item 8): the card
    // is a list item now, and the list disposes what scrolls out of view. The toggle, the repository and the
    // branch must survive that. The repository is kept by its full name and read back from the loaded list.
    var fromGithub by rememberSaveable { mutableStateOf(false) }
    var pickOpen by rememberSaveable { mutableStateOf(false) }
    var branchOpen by rememberSaveable { mutableStateOf(false) }
    var pickedRepoName by rememberSaveable { mutableStateOf("") }
    var pickedBranch by rememberSaveable { mutableStateOf("") }
    val pickedRepo = githubRepos.firstOrNull { it.fullName == pickedRepoName }
    val githubMode = githubConnected && fromGithub
    // v8 redesign, after the reference's "Start a project" card: the brand
    // glyph leads, a plain sentence says what a project IS, the input and the
    // one filled action follow. Same tags, same callback, same name rule.
    val chat = ChatTheme.chat
    val toggleDesc = stringResource(R.string.projects_github_toggle_desc)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        color = chat.toolContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, chat.toolBorder),
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProjectGlyph(active = false)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = stringResource(R.string.projects_new),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.projects_new_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = chat.muted,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.projects_name_label)) },
                placeholder = {
                    // In GitHub mode a blank name takes the repository's name, so that name shows here, faintly.
                    Text(
                        text = if (githubMode && pickedRepo != null) pickedRepo.name else stringResource(R.string.projects_name_placeholder),
                        color = chat.muted.copy(alpha = 0.55f),
                    )
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { testTag = "project_name_input" },
            )
            // -------- GitHub sits between the name and Create (UI review 2, item 7): the toggle, the
            // repository and the branch come before the one primary action, so the form reads top to bottom.
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = chat.toolBorder)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // v9.28 (owner): the section is just "GitHub", mark first.
                Icon(
                    painter = painterResource(R.drawable.ic_github_mark),
                    contentDescription = stringResource(R.string.projects_github_label),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp).semantics { testTag = "github_mark" },
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.projects_github_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.projects_github_setup_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = chat.muted,
                    )
                }
                Spacer(Modifier.width(12.dp))
                if (githubConnected) {
                    Switch(
                        checked = fromGithub,
                        onCheckedChange = { on ->
                            fromGithub = on
                            if (on && githubRepos.isEmpty()) onLoadRepos()
                        },
                        modifier = Modifier.semantics {
                            testTag = "github_toggle"
                            contentDescription = toggleDesc
                        },
                    )
                } else {
                    OutlinedButton(
                        onClick = onConnectGithub,
                        modifier = Modifier.heightIn(min = 40.dp).semantics { testTag = "github_connect" },
                    ) {
                        Text(stringResource(R.string.projects_github_connect), textAlign = TextAlign.Center)
                    }
                }
            }
            // The GitHub section opens and closes with the toggle (2026-12-31, owner: animate, not snap).
            AnimatedVisibility(
                visible = githubMode,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
            Column {
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            if (githubRepos.isEmpty()) onLoadRepos() else pickOpen = true
                        },
                        enabled = !githubBusy || githubRepos.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            .semantics { testTag = "github_repo_dropdown" },
                    ) {
                        // The name comes in where the placeholder was: no label, no jump (owner, 2026-12-30).
                        AnimatedContent(
                            targetState = pickedRepo?.name ?: stringResource(
                                if (githubBusy && githubRepos.isEmpty()) R.string.projects_github_loading else R.string.projects_github_pick,
                            ),
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                                    (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 3 })
                            },
                            label = "repoName",
                        ) { shown ->
                            Text(
                                text = shown,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (pickOpen) {
                        RepoPickerSheet(
                            repos = githubRepos,
                            selectedName = pickedRepoName,
                            onPick = { repo ->
                                pickedRepoName = repo.fullName
                                pickedBranch = ""
                                pickOpen = false
                            },
                            onDismiss = { pickOpen = false },
                        )
                    }
                }
                if (pickedRepo != null) {
                    // Branch selector: the default is used unless another branch is picked.
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            branchOpen = true
                            if (githubBranchesFor != pickedRepo.fullName) onLoadBranches(pickedRepo.fullName)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            .semantics { testTag = "github_branch_dropdown" },
                    ) {
                        AnimatedContent(
                            targetState = pickedBranch.ifEmpty { pickedRepo.defaultBranch },
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                                    (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 3 })
                            },
                            label = "branchName",
                        ) { shown ->
                            Text(
                                text = shown,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (branchOpen) {
                        BranchPickerSheet(
                            branches = githubBranches.takeIf { githubBranchesFor == pickedRepo.fullName }.orEmpty(),
                            selectedBranch = pickedBranch.ifEmpty { pickedRepo.defaultBranch },
                            defaultBranch = pickedRepo.defaultBranch,
                            loading = githubBranchesFor != pickedRepo.fullName,
                            onPick = { branch ->
                                pickedBranch = branch
                                branchOpen = false
                            },
                            onDismiss = { branchOpen = false },
                        )
                    }
                }
                if (githubBusy && githubProgress.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    // git's own progress line ("Receiving objects: 42% ..."),
                    // plain text - finite animations only; git counts for us.
                    Text(
                        text = githubProgress,
                        style = MonoSmall,
                        color = chat.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { testTag = "github_clone_progress" },
                    )
                }
                if (githubError.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.projects_github_error, githubError),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { testTag = "github_clone_error" },
                    )
                }
            }
            }
            // The one primary action, last (UI review 2, item 7). Disabled until it can work: a name
            // for a plain project, and a picked repository for a GitHub one. A name already taken is allowed: create() adds a number.
            Spacer(Modifier.height(12.dp))
            GoldCapsuleButton(
                label = stringResource(R.string.projects_create),
                enabled = !githubBusy && (if (githubMode) pickedRepo != null else name.isNotBlank()),
                tag = "project_create",
                onClick = {
                    val repo = pickedRepo
                    if (githubMode) {
                        if (repo != null) {
                            // The default branch is passed as "" so a later change of the repository's default does not move the project.
                            val branch = pickedBranch.takeIf { it.isNotEmpty() && it != repo.defaultBranch }.orEmpty()
                            onCreateFromRepo(repo, name, branch)
                            name = ""
                            pickedRepoName = ""
                            pickedBranch = ""
                            pickOpen = false
                            branchOpen = false
                        }
                    } else {
                        onCreate(name)
                        name = ""
                    }
                },
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * The branch picker of the New project card (owner: "add branch selector"). Same sheet shape as
 * [RepoPickerSheet]: a bottom dialog with the shared scrim, and a close that slides down before the pick runs.
 * Branch names are shown in full, in the monospace face that branch names use (DESIGN.md section 4).
 */
@Composable
private fun BranchPickerSheet(
    branches: List<String>,
    selectedBranch: String = "",
    defaultBranch: String,
    loading: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val chat = ChatTheme.chat
    val shown = remember { MutableTransitionState(false) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    LaunchedEffect(Unit) { shown.targetState = true }
    fun close(then: () -> Unit) {
        afterClose = then
        shown.targetState = false
    }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState) {
            val action = afterClose
            afterClose = null
            action?.invoke()
        }
    }
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    SheetDialog(onDismissRequest = { close(onDismiss) }) {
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
                        .fillMaxHeight(0.6f)
                        .clip(sheetShape)
                        .background(sheetSurface())
                        .border(1.dp, chat.toolBorder, sheetShape)
                        .padding(20.dp)
                        .semantics { testTag = "github_branch_sheet" },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.projects_github_branch_pick),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        SheetCircleButton(
                            icon = Icons.Filled.Close,
                            label = stringResource(R.string.projects_github_close),
                            enabled = true,
                            tag = "github_branch_close",
                            onClick = { close(onDismiss) },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (loading) {
                        Text(
                            text = stringResource(R.string.projects_github_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = chat.muted,
                            modifier = Modifier.semantics { testTag = "github_branch_loading" },
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().semantics { testTag = "github_branch_list" },
                        contentPadding = PaddingValues(bottom = 48.dp),
                    ) {
                        items(branches, key = { it }) { branch ->
                            // The chosen branch wears the chat list's selection style (2026-12-31, owner).
                            val isSel = branch == selectedBranch
                            val gold = MaterialTheme.colorScheme.primary
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSel) chat.selectedContainer else androidx.compose.ui.graphics.Color.Transparent)
                                    .drawBehind { if (isSel) drawRect(color = gold, size = Size(3.dp.toPx(), size.height)) }
                                    .padding(horizontal = 12.dp)
                                    .clickable { close { onPick(branch) } }
                                    .semantics { testTag = "github_branch_row"; this.selected = isSel },
                            ) {
                                Text(
                                    text = branch,
                                    style = MonoSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (branch == defaultBranch) {
                                    Text(
                                        text = stringResource(R.string.projects_github_branch_default),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chat.muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The project's folder for the row (UI review 2, item 5): the phone's storage root and the app's own data prefix are
 * left out, and a long path keeps its end, where the project's own folder name is (DESIGN section 11, paths).
 */
private fun shownProjectPath(path: String): String {
    val short = path
        .removePrefix("/storage/emulated/0")
        .replace(Regex("^/Android/data/[^/]+/files"), "")
        .ifEmpty { "/" }
    return if (short.length > 36) "\u2026" + short.takeLast(34) else short
}

/** The width of the project menu: the worktree menu's. */
private val ProjectMenuWidth = 150.dp

/**
 * One project row (2026-12-30, owner). A tap opens or closes its chats and never selects the project. A long press
 * opens the project's menu at the press point, as the worktree menu does. The chat count is a tag that appears only
 * while the project is open, with the expansion triangle inside it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectRow(
    project: Project,
    active: Boolean,
    github: Boolean,
    expanded: Boolean,
    sessionCount: Int,
    now: Long,
    onToggle: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onDetails: () -> Unit,
) {
    val chat = ChatTheme.chat
    val updated = relativeTimeLabel(project.lastUpdatedMs, now)
    val menuLabel = stringResource(R.string.projects_menu, project.name)
    val detailsLabel = stringResource(R.string.projects_details)
    val renameLabel = stringResource(R.string.projects_rename)
    val exportLabel = stringResource(R.string.projects_export)
    val deleteLabel = stringResource(R.string.projects_delete)
    var menuOpen by remember { mutableStateOf(false) }
    var pressAt by remember { mutableStateOf(IntOffset.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val currentToggle by rememberUpdatedState(onToggle)
    val turn by animateFloatAsState(targetValue = if (expanded) 90f else 0f, animationSpec = tween(220), label = "project_turn")
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (active) chat.selectedContainer else chat.toolContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else chat.toolBorder),
        shadowElevation = 6.dp,
    ) {
        Column {
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .indication(interaction, LocalIndication.current)
                        .pointerInput(project.name) {
                            detectTapGestures(
                                onPress = { at ->
                                    val press = PressInteraction.Press(at)
                                    interaction.emit(press)
                                    val released = tryAwaitRelease()
                                    interaction.emit(
                                        if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press),
                                    )
                                },
                                onTap = { currentToggle() },
                                onLongPress = { at ->
                                    pressAt = IntOffset(at.x.roundToInt(), at.y.roundToInt())
                                    menuOpen = true
                                },
                            )
                        }
                        .semantics {
                            testTag = "project_row_${project.name}"
                            role = Role.Button
                            contentDescription = project.name
                            onClick { currentToggle(); true }
                            onLongClick(label = menuLabel) {
                                menuOpen = true
                                true
                            }
                        }
                        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProjectGlyph(active = active, github = github)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = project.name,
                            style = fixedLineStyle(MaterialTheme.typography.titleSmall, 20.sp),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // The second line is where this project LIVES, in mono.
                        Text(
                            text = shownProjectPath(project.path),
                            style = fixedLineStyle(MonoSmall, 16.sp),
                            color = chat.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (updated.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.projects_last_updated, updated),
                                style = fixedLineStyle(MaterialTheme.typography.labelSmall, 16.sp),
                                color = chat.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // The chat count comes in while the project is open; its triangle sits inside the tag.
                    AnimatedVisibility(
                        visible = expanded,
                        enter = fadeIn(tween(200)) + expandHorizontally(tween(220)),
                        exit = fadeOut(tween(140)) + shrinkHorizontally(tween(180)),
                    ) {
                        ChatCountTag(count = sessionCount, turn = turn)
                    }
                }
                // An empty anchor at the press point. The menu hangs from it, so it opens where the finger was.
                Box(Modifier.offset { pressAt }.size(0.dp)) {
                    MaterialTheme(shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(16.dp))) {
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            modifier = Modifier.width(ProjectMenuWidth).semantics { testTag = "project_menu_${project.name}" },
                        ) {
                            ChatMenuItem(
                                text = detailsLabel,
                                icon = R.drawable.ic_chat_menu_info,
                                tag = "project_details_${project.name}",
                                onClick = {
                                    menuOpen = false
                                    onDetails()
                                },
                            )
                            ChatMenuItem(
                                text = renameLabel,
                                icon = R.drawable.ic_chat_menu_edit,
                                tag = "project_rename_${project.name}",
                                onClick = {
                                    menuOpen = false
                                    onRename()
                                },
                            )
                            ChatMenuItem(
                                text = exportLabel,
                                icon = R.drawable.ic_chat_menu_export,
                                tag = "project_export_${project.name}",
                                onClick = {
                                    menuOpen = false
                                    onExport()
                                },
                            )
                            HorizontalDivider(color = chat.toolBorder, modifier = Modifier.padding(vertical = 4.dp))
                            ChatMenuItem(
                                text = deleteLabel,
                                icon = R.drawable.ic_chat_menu_delete,
                                tag = "project_delete_${project.name}",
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

/** The chat count and the expansion triangle, as one tag (2026-12-30, owner). */
@Composable
private fun ChatCountTag(count: Int, turn: Float) {
    val chat = ChatTheme.chat
    val text = LocalContext.current.resources.getQuantityString(R.plurals.projects_chat_count, count, count)
    Row(
        modifier = Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(50))
            .background(chat.muted.copy(alpha = 0.16f))
            .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = chat.muted)
        Spacer(Modifier.width(2.dp))
        Icon(
            imageVector = Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = chat.muted,
            modifier = Modifier.size(16.dp).rotate(turn).clearAndSetSemantics { },
        )
    }
}

/** The expanded project's way into a fresh conversation - its own lazy item. */
@Composable
private fun NewSessionButton(
    projectName: String,
    onNewSession: () -> Unit,
) {
    val newSessionLabel = stringResource(R.string.projects_session_new)
    OutlinedButton(
        onClick = onNewSession,
        modifier = Modifier
            .padding(start = 20.dp)
            .heightIn(min = 40.dp)
            .semantics {
                testTag = "projects_new_session_${projectName}"
                contentDescription = newSessionLabel
            },
    ) {
        Text(newSessionLabel, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SessionRow(
    session: ProjectSession,
    now: Long,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    /** The chat the user is in now: it takes the chat menu's selection style (fill and gold edge). */
    active: Boolean = false,
) {
    val chat = ChatTheme.chat
    val gold = MaterialTheme.colorScheme.primary
    val title = session.title.ifEmpty { session.id }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) chat.selectedContainer else androidx.compose.ui.graphics.Color.Transparent)
            .drawBehind {
                if (active) drawRect(color = gold, size = Size(3.dp.toPx(), size.height))
            }
            .heightIn(min = 44.dp)
            .clickable(onClick = onOpen)
            .semantics {
                testTag = "projects_session_${session.id}"
                role = Role.Button
                contentDescription = title
            }
            .padding(start = 4.dp, end = 0.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val updated = relativeTimeLabel(session.updatedAtMs, now)
            if (updated.isNotEmpty()) {
                Text(
                    text = updated,
                    style = MaterialTheme.typography.labelSmall,
                    color = chat.muted,
                )
            }
        }
        val renameLabel = stringResource(R.string.projects_session_rename)
        val deleteLabel = stringResource(R.string.projects_session_delete)
        IconButton(
            onClick = onRename,
            modifier = Modifier.semantics {
                testTag = "session_rename_${session.id}"
                contentDescription = renameLabel
            },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chat_menu_edit),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier.semantics {
                testTag = "session_delete_${session.id}"
                contentDescription = deleteLabel
            },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_chat_menu_delete),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        }
    }
}

/**
 * The GitHub repository picker (UI review #13): a bottom sheet with a search field, so a long list can be narrowed.
 * It follows DESIGN.md section 1: a bottom dialog with the shared scrim, a slide-and-fade open, and a close that
 * slides down before the pick runs. Rows show the repository NAME only, as the trigger does: the owner's account
 * name must not appear on screen (B.108, AccountRedaction.kt).
 */
@Composable
private fun RepoPickerSheet(
    repos: List<ai.opencode.android.github.GithubRepos.Repo>,
    selectedName: String = "",
    onPick: (ai.opencode.android.github.GithubRepos.Repo) -> Unit,
    onDismiss: () -> Unit,
) {
    val chat = ChatTheme.chat
    val shown = remember { MutableTransitionState(false) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { shown.targetState = true }
    fun close(then: () -> Unit) {
        afterClose = then
        shown.targetState = false
    }
    LaunchedEffect(shown.isIdle, shown.targetState) {
        if (shown.isIdle && !shown.targetState) {
            val action = afterClose
            afterClose = null
            action?.invoke()
        }
    }
    val narrowed = remember(repos, query) {
        val q = query.trim()
        if (q.isEmpty()) repos else repos.filter { it.name.contains(q, ignoreCase = true) }
    }
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    SheetDialog(onDismissRequest = { close(onDismiss) }) {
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
                        .fillMaxHeight(0.8f)
                        .clip(sheetShape)
                        .background(sheetSurface())
                        .border(1.dp, chat.toolBorder, sheetShape)
                        .padding(20.dp)
                        .semantics { testTag = "github_repo_sheet" },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.projects_github_pick),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        SheetCircleButton(
                            icon = Icons.Filled.Close,
                            label = stringResource(R.string.projects_github_close),
                            enabled = true,
                            tag = "github_repo_close",
                            onClick = { close(onDismiss) },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    ProjectSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = stringResource(R.string.projects_github_search),
                        tag = "github_repo_search",
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (narrowed.isEmpty()) {
                        Text(
                            text = stringResource(R.string.projects_github_none_match),
                            style = MaterialTheme.typography.bodySmall,
                            color = chat.muted,
                            modifier = Modifier.semantics { testTag = "github_repo_none" },
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().semantics { testTag = "github_repo_list" },
                        contentPadding = PaddingValues(bottom = 48.dp),
                    ) {
                        items(narrowed, key = { it.fullName }) { repo ->
                            // The chosen repository wears the chat list's selection style (2026-12-31, owner).
                            val isSel = repo.fullName == selectedName
                            val gold = MaterialTheme.colorScheme.primary
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSel) chat.selectedContainer else androidx.compose.ui.graphics.Color.Transparent)
                                    .drawBehind { if (isSel) drawRect(color = gold, size = Size(3.dp.toPx(), size.height)) }
                                    .padding(horizontal = 12.dp)
                                    .clickable { close { onPick(repo) } }
                                    .semantics { testTag = "github_repo_row"; this.selected = isSel },
                            ) {
                                Text(
                                    text = repo.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (repo.private) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.projects_github_private),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = chat.muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The create form, opened by the New project FAB (2026-12-30, owner). It is the same card as before, in a sheet over a
 * scrim. A tap on the scrim closes it; a tap on the card does not.
 */
@Composable
private fun CreateProjectSheet(
    existing: List<String>,
    onCreate: (String) -> Unit,
    onCreateFromRepo: (ai.opencode.android.github.GithubRepos.Repo, String, String) -> Unit,
    onDismiss: () -> Unit,
    githubConnected: Boolean,
    githubRepos: List<ai.opencode.android.github.GithubRepos.Repo>,
    githubBusy: Boolean,
    githubProgress: String,
    githubError: String,
    githubBranches: List<String>,
    githubBranchesFor: String,
    onLoadGithubRepos: () -> Unit,
    onLoadGithubBranches: (String) -> Unit,
    onConnectGithub: () -> Unit,
) {
    val insetDensity = LocalDensity.current
    SheetDialog(onDismissRequest = onDismiss) {
        // The keyboard and the navigation bar are one inset: the sheet sits above whichever is taller, and nothing is counted twice.
        val bottomInset = with(insetDensity) {
            maxOf(WindowInsets.ime.getBottom(insetDensity), WindowInsets.navigationBars.getBottom(insetDensity)).toDp()
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomInset)
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 16.dp)
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { },
            ) {
                CreateProjectCard(
                    onCreate = onCreate,
                    existing = existing,
                    githubConnected = githubConnected,
                    githubRepos = githubRepos,
                    githubBusy = githubBusy,
                    githubProgress = githubProgress,
                    githubError = githubError,
                    githubBranches = githubBranches,
                    githubBranchesFor = githubBranchesFor,
                    onLoadRepos = onLoadGithubRepos,
                    onLoadBranches = onLoadGithubBranches,
                    onConnectGithub = onConnectGithub,
                    onCreateFromRepo = onCreateFromRepo,
                )
            }
        }
    }
}

/**
 * The search field of the Projects page and the GitHub repo sheet (owner, 2027-01-01): the project row's 1 dp border,
 * no fill, and the same border when focused, so it never thickens like an outlined field does.
 */
@Composable
private fun ProjectSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    tag: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val chat = ChatTheme.chat
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = androidx.compose.ui.graphics.Color.Transparent,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, chat.toolBorder),
    ) {
        Row(
            modifier = Modifier.height(56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = muted,
                modifier = Modifier.clearAndSetSemantics { },
            )
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(text = placeholder, style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 1)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                        .semantics { testTag = tag },
                )
            }
        }
    }
}

/**
 * A text style with one fixed line height and no font padding, so a line is the same height whatever the script
 * (the fallback font for Arabic, Persian, CJK, Hindi or Thai has taller metrics). Trim is off, so tall glyphs are not clipped.
 */
private fun fixedLineStyle(style: TextStyle, lineHeight: TextUnit): TextStyle = style.copy(
    lineHeight = lineHeight,
    lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None),
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)
