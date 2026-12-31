package ai.opencode.android.ui

import kotlinx.coroutines.delay
import ai.opencode.android.projects.WorktreeSources
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import ai.opencode.android.projects.ExtraFiles
import ai.opencode.android.memory.MemorySwitch
import ai.opencode.android.client.ChatLockActions
import ai.opencode.android.client.ChatMoveActions
import ai.opencode.android.client.ReviewComments
import ai.opencode.android.client.modeOfSession
import ai.opencode.android.AppContainer
import ai.opencode.android.R
import ai.opencode.android.client.AgentAvailability
import ai.opencode.android.client.AppMode
import ai.opencode.android.github.GitClone
import ai.opencode.android.github.GitSync
import ai.opencode.android.github.GithubBranches
import ai.opencode.android.github.GithubPulls
import ai.opencode.android.github.GithubWrite
import ai.opencode.android.github.PullRequest
import ai.opencode.android.github.RemoteDetail
import ai.opencode.android.github.RemoteListing
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import ai.opencode.android.ui.common.HiddenFromUser
import ai.opencode.android.client.CustomProviderConfig
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.OpenCodeRepository
import ai.opencode.android.client.NoticeTone
import ai.opencode.android.client.ProviderSetupClassifier
import ai.opencode.android.client.UiError
import ai.opencode.android.client.TimelineSettings
import ai.opencode.android.client.WorkLog
import ai.opencode.android.memory.MemoryState
import ai.opencode.android.projects.Project
import ai.opencode.android.projects.ProjectStore
import ai.opencode.android.projects.SafProjectTransfer
import ai.opencode.android.projects.StorageController
import ai.opencode.android.runtime.RuntimeManager
import ai.opencode.android.runtime.RuntimeStatus
import ai.opencode.android.runtime.RuntimePaths
import ai.opencode.android.runtime.StorageChoice
import ai.opencode.android.ui.changes.ChangesScreen
import ai.opencode.android.ui.chat.ChatScreen
import ai.opencode.android.ui.chat.MoveChatScreen
import ai.opencode.android.ui.chat.SessionPanel
import ai.opencode.android.ui.chat.WorkersScreen
import ai.opencode.android.ui.files.FileNode
import ai.opencode.android.ui.files.FilesScreen
import ai.opencode.android.ui.files.OpenFile
import ai.opencode.android.ui.common.ProjectTab
import ai.opencode.android.ui.common.RuntimeSummary
import ai.opencode.android.ui.common.ThemeChoice
import ai.opencode.android.ui.common.TextSizeChoice
import ai.opencode.android.ui.common.toSummary
import ai.opencode.android.ui.onboarding.PermissionOnboardingScreen
import ai.opencode.android.ui.onboarding.ProviderOnboardingScreen
import ai.opencode.android.ui.onboarding.WorkspaceChoice
import ai.opencode.android.ui.onboarding.WorkspaceOnboardingScreen
import ai.opencode.android.ui.projects.KnownWorkspace
import ai.opencode.android.ui.projects.PullBranch
import ai.opencode.android.ui.projects.PullDetail
import ai.opencode.android.ui.projects.PullDiff
import ai.opencode.android.ui.projects.PullPreview
import ai.opencode.android.ui.projects.PullRequestsDialog
import ai.opencode.android.ui.projects.ProjectSession
import ai.opencode.android.ui.projects.ProjectsScreen
import ai.opencode.android.ui.projects.WorktreeCommitDiff
import ai.opencode.android.ui.projects.WorktreeDetail
import ai.opencode.android.ui.projects.WorktreeDetailsDialog
import ai.opencode.android.ui.projects.WorktreeDialog
import ai.opencode.android.ui.projects.RemoteBranchDialog
import ai.opencode.android.ui.projects.WorktreeLoad
import ai.opencode.android.ui.projects.sameFolder
import ai.opencode.android.ui.projects.worktreeNoticeOf
import ai.opencode.android.projects.LocalPulls
import ai.opencode.android.projects.ProjectGit
import ai.opencode.android.projects.PullGit
import ai.opencode.android.projects.WorktreeMerge
import ai.opencode.android.client.WorktreeApi
import ai.opencode.android.ui.settings.CustomProvidersList
import ai.opencode.android.ui.settings.KeysSection
import ai.opencode.android.ui.settings.ProvidersCatalogSection
import ai.opencode.android.ui.settings.ProvidersScreen
import ai.opencode.android.ui.settings.SettingsScreen
import ai.opencode.android.ui.terminal.TerminalScreen
import ai.opencode.android.ui.notice.NoticeBubbles
import ai.opencode.android.ui.theme.OpenCodeTheme
import ai.opencode.android.ui.welcome.WelcomeScreen
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import ai.opencode.android.ui.workflow.WorkflowBuilderDraft
import ai.opencode.android.ui.workflow.WorkflowCreateScreen
import ai.opencode.android.ui.workflow.WorkflowDiscoveryScreen
import ai.opencode.android.workflow.CustomWorkflows
import ai.opencode.android.ui.chat.ModeSetupBody
import ai.opencode.android.ui.chat.ModelQuickSwitch
import ai.opencode.android.ui.chat.quickCatalogOf

/**
 * The only place in the UI layer that touches the process-level singletons.
 *
 * That is a rule, not a convenience: `phase6/scripts/check-ui-purity.py` fails the
 * build if any other file under `ui/` names `RuntimeManager`, `RuntimeService`,
 * `AppContainer`, `RuntimePaths`, `SecretStore` or constructs a repository, because
 * the screens have to stay pure functions of the state they are handed. This file
 * does the wiring - runtime state, project choice, repository lifetime, the file
 * picker, the diagnostics collection - and hands plain values down.
 *
 * Flow of a first run (what the Phase 6 first-run gate walks):
 *   install -> open -> WELCOME (the activity already started the runtime service,
 *   which extracts the payload and starts the server by itself) -> the supervisor
 *   reports HEALTHY -> WORKSPACE (v4: one folder, one action) -> the first project
 *   is created and its first chat opens -> CHAT.
 * A returning user with a project goes WELCOME -> CHAT; a user who removed every
 * project goes WELCOME -> PROJECTS, because the workspace step already ran.
 */

private const val ROUTE_WELCOME = "welcome"

/** v11: how long a transport failure right after HEALTHY still reads as the start. */
private const val STARTUP_GRACE_MS = 10_000L
private const val ROUTE_PROJECTS = "projects"
private const val ROUTE_CHAT = "chat"
private const val ROUTE_SESSIONS = "sessions"
private const val ROUTE_SETTINGS = "settings"

// v9.1: provider management left Settings for its own surface, opened from the
// chat's hamburger menu (owner decision: Settings stays one compact page).
private const val ROUTE_PROVIDERS = "providers"
private const val ROUTE_FILES = "files"

// v7 redesign: two more project surfaces beside the chat - the agent's file
// changes stage by stage, and the shell commands it ran, as a console.
private const val ROUTE_CHANGES = "changes"

/** The fork notice shown on the chat page it opens. [seq] makes each fork's notice new; empty [text] shows nothing. */
private data class ForkBubble(val seq: Int, val text: String)
private const val ROUTE_TERMINAL = "terminal"

/**
 * Phase 10 continuation v4, item 4: the first-run workspace step. It is a route of
 * its own rather than part of WELCOME because it appears only after the runtime is
 * actually up (the folder that will be used is resolved from the platform, and
 * asking before the agent can run would be asking about a location nothing can
 * write to yet).
 */
private const val ROUTE_WORKSPACE = "workspace"
private const val ROUTE_WORKERS = "workers"
// 2026-12-03 (owner, item 1): the Move page for one chat (moveSession).
private const val ROUTE_MOVE = "move"
private const val ROUTE_WORKFLOWS = "workflows"
private const val ROUTE_WORKFLOW_CREATE = "workflow_create"

// 2026-11-20 (owner, item 6): the second onboarding screen - connect a provider, then Start.
private const val ROUTE_ONBOARDING_PERMISSION = "onboarding_permission"
private const val ROUTE_ONBOARDING_PROVIDER = "onboarding_provider"

/** A prompt waiting for the agent to boot, with its repository sequence number. */
private data class QueuedPrompt(val text: String, val seq: Long)

@Composable
fun AppRoot(onOpenUrl: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 2026-12-05 (owner: trim the chat): the Changes timeline's settings, kept on the device; the first-use notice
    // is shown until it is answered.
    val timelineSettings = remember {
        TimelineSettings(context.getSharedPreferences(TimelineSettings.FILE, android.content.Context.MODE_PRIVATE))
    }
    var trimChat by remember { mutableStateOf(timelineSettings.trim) }

    // Singletons: reached for here and nowhere else in the UI layer.
    val container = remember { AppContainer.get(context) }
    val runtime = remember { RuntimeManager.get(context) }
    val store = remember { ProjectStore.get(context) }
    val secrets = remember { container.secrets }
    // v9.25/v9.27: GitHub project UX - the app lists repos, clones and
    // pushes with JGit over Android's platform TLS. The bundled git cannot
    // do https (NO_CURL build) and is never exec'd by the app.
    val githubClone = remember {
        ai.opencode.android.github.GithubCloneManager(
            apiBase = context.getString(R.string.github_api_url),
            webBase = context.getString(R.string.github_web_url),
        )
    }
    val githubCloneState by githubClone.state.collectAsState()
    /** The connector token, read fresh per use - never cached in state. */
    fun githubToken(): String? =
        try {
            secrets.get(ai.opencode.android.security.GithubConnector.SECRET_NAME)
        } catch (t: Throwable) {
            // A stored token that cannot be read used to look like "not connected" with no trace. Log why.
            runtime.note("github", "stored token could not be read: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(160)}")
            null
        }
    // v9.23: whether a GitHub token is on file (Keystore). Read once at
    // composition; flipped by the Settings save/disconnect callbacks.
    var githubConnected by remember {
        mutableStateOf(
            runCatching {
                secrets.get(ai.opencode.android.security.GithubConnector.SECRET_NAME) != null
            }.getOrDefault(false),
        )
    }

    val runtimeState by runtime.state.collectAsState()
    val summary = remember(runtimeState) { runtimeState.toSummary() }

    // v9.41 (owner item 6): the boot does not wait behind a splash any more.
    // Once the workspace is confirmed and a project exists, the FIRST frame is
    // the chat; the runtime status lives inside it (gold while starting). The
    // welcome screen stays exactly where setup is genuinely unfinished.
    // The Create Custom Workflow draft survives leaving its page (2026-11-30).
    var builderDraft by remember { mutableStateOf(WorkflowBuilderDraft()) }
    var route by rememberSaveable {
        mutableStateOf(
            if (ai.opencode.android.runtime.StorageChoice.workspaceConfirmed(context) &&
                store.activeName().isNotEmpty()
            ) ROUTE_CHAT else ROUTE_WELCOME
        )
    }
    // The fork's notice, shown as a bubble on the chat page that the fork opens (see the overlay at the end of this screen).
    // Leaving the chat page clears it, so it does not come back later.
    var forkBubble by remember { mutableStateOf(ForkBubble(0, "")) }
    LaunchedEffect(route) { if (route != ROUTE_CHAT) forkBubble = ForkBubble(forkBubble.seq, "") }
    // v9.41 (owner item 1): the theme was `rememberSaveable` only - it survived
    // rotation but a process death reset the app to dark, and the DEFAULT was
    // dark too. It is a user choice now: persisted in the app's own prefs file
    // (the one the preview-port map already uses), defaulting to SYSTEM.
    val uiPrefs = remember(context) {
        context.getSharedPreferences("opencode", android.content.Context.MODE_PRIVATE)
    }
    var themeName by remember {
        mutableStateOf(uiPrefs.getString("theme", ThemeChoice.SYSTEM.name) ?: ThemeChoice.SYSTEM.name)
    }
    var dynamicColor by remember {
        mutableStateOf(uiPrefs.getBoolean("dynamic_color", false))
    }
    var textSizeName by remember {
        mutableStateOf(
            TextSizeChoice.restore(
                current = uiPrefs.getString("text_size_v2", null),
                legacy = uiPrefs.getString("text_size", null),
            ).name,
        )
    }
    val textSize = runCatching { TextSizeChoice.valueOf(textSizeName) }.getOrDefault(TextSizeChoice.DEFAULT)
    // v9.41 (owner item 20): the empty-chat subtitle belongs to the FIRST
    // launch after install; afterwards it returns rarely (one day in thirteen,
    // a stable rule, not dice-rolled per view). The flag flips on first send.
    val emptyChatFirstLaunch = remember { !uiPrefs.getBoolean("empty_chat_launch_seen", false) }
    fun markEmptyChatSeen() {
        if (emptyChatFirstLaunch) uiPrefs.edit().putBoolean("empty_chat_launch_seen", true).apply()
    }
    // v9.42 (owner bug 1, the silent half): a GitHub sync that failed used to
    // vanish into runCatching. It now says one small line until the next send.
    var repoSyncError by remember { mutableStateOf("") }
    var projectName by rememberSaveable { mutableStateOf(store.activeName()) }
    var projects by remember { mutableStateOf(emptyList<Project>()) }
    // 2026-12-01 (item 11): the other projects an Agent chat can move to.
    // 2026-12-03 (owner, item 1): the chat the Move page is for.
    var moveSession by rememberSaveable { mutableStateOf("") }
    val otherProjects = projects.filter { it.name != projectName }.map { it.name to it.path }
    // v9.30 (owner): GitHub projects must LOOK different on the projects page.
    // Which names are GitHub checkouts is an on-disk fact (origin URL), so it
    // is computed off the main thread; re-keyed on the clone phase so a repo
    // that JUST finished cloning gets its mark without waiting for a reload.
    var githubProjects by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(projects, githubCloneState.phase) {
        githubProjects = withContext(Dispatchers.IO) {
            // v9.41 (owner item 3): a GitHub project is recognized BEFORE the
            // clone exists - the creation-time marker counts just like the
            // origin URL does afterwards, so the mark appears instantly.
            projects.filter {
                ai.opencode.android.github.GitSync.isGithubProject(it.dir) ||
                    ai.opencode.android.github.GithubProjectMeta.has(context, it.name)
            }
                .map { it.name }
                .toSet()
        }
    }
    // v6: the projects page is a workspace view. The expanded row, the sessions
    // under each project (same server list the session panel reads), the folders
    // the page can switch to, and a tick that re-reads the sessions after a
    // rename/delete (the repository calls are async).
    var expandedProject by rememberSaveable { mutableStateOf("") }
    var sessionsByProject by remember { mutableStateOf(emptyMap<String, List<ProjectSession>>()) }
    var knownWorkspaces by remember { mutableStateOf(emptyList<KnownWorkspace>()) }
    var sessionsTick by remember { mutableStateOf(0) }

    val theme = runCatching { ThemeChoice.valueOf(themeName) }.getOrDefault(ThemeChoice.SYSTEM)
    val dark = when (theme) {
        ThemeChoice.DARK -> true
        ThemeChoice.LIGHT -> false
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
    }

    // The repository follows the open project and the credential. AppContainer owns
    // the caching and stops the previous instance's event stream when it replaces
    // one, so a rotation or a recomposition does not leak a stream.
    val workspaceDir = remember(projectName) {
        if (projectName.isEmpty()) null else File(container.workspacesRoot(), projectName).absolutePath
    }
    val credentialReady = remember(runtimeState.status) { container.serverPasswordAvailable() }
    val repository = remember(workspaceDir, credentialReady) { container.repositoryFor(workspaceDir) }
    // 2026-11-21 (owner): the custom providers are read from the config when their screen opens.
    LaunchedEffect(route) {
        if (route == ROUTE_PROVIDERS || route == ROUTE_ONBOARDING_PROVIDER) repository.refreshCustomProviders()
    }
    val stateFlow = remember(repository) { repository.state }

    // 1.4 (GIT-01): the worktree dialog of the open project. The server behind [repository] is that project's, so only
    // the open project offers it (ProjectsScreen).
    var worktreeFor by rememberSaveable { mutableStateOf("") }
    var worktreeEntries by remember { mutableStateOf<List<WorktreeApi.Entry>?>(null) }
    var worktreeProjectID by remember { mutableStateOf("") }
    var worktreeNotice by remember { mutableStateOf("") }
    /** The tone of [worktreeNotice]: red for a failure, green when it worked, grey when a branch was kept. */
    var worktreeTone by remember { mutableStateOf(NoticeTone.ERROR) }
    /** The work in progress of a worktree action, shown as a loading bubble (2026-12-21). */
    var worktreeProgress by remember { mutableStateOf("") }
    var worktreeBusy by remember { mutableStateOf(false) }
    // True only while the list is read again, so the refresh button spins for a refresh and not for a create or delete.
    var worktreeRefreshing by remember { mutableStateOf(false) }
    // Counts successful creates; the sheet closes its New section when it changes.
    var worktreeCreated by remember { mutableStateOf(0) }
    var worktreeForce by remember { mutableStateOf("") }
    var worktreeNoCommits by remember { mutableStateOf(false) }
    var worktreeRoot by remember { mutableStateOf("") }
    var worktreeProblem by remember { mutableStateOf("") }
    // 2026-12-15 (owner): the branches and commits the Create section offers as start points.
    var worktreeRefs by remember { mutableStateOf<ProjectGit.Refs?>(null) }
    // Files the user added by hand that no commit holds, and whether the next worktree takes them (2026-12-19).
    var worktreeExtra by remember { mutableStateOf<ExtraFiles.Found?>(null) }
    var worktreeIncludeExtra by remember { mutableStateOf(false) }
    var pullNoticeTone by remember { mutableStateOf(NoticeTone.ERROR) }
    // GitHub pull requests of the project (read-only). Null when not read; the section needs GitHub connected.
    var worktreePulls by remember { mutableStateOf<List<PullRequest>?>(null) }
    var worktreePullsProblem by remember { mutableStateOf("") }
    // 2026-12-18 (owner): a local project's pull requests are kept on the phone; a GitHub project's are read from GitHub.
    var worktreeLocal by remember { mutableStateOf(false) }
    // 2026-12-24 (owner): a GitHub project's Remote tab lists the repository's branches; one branch's details are read on tap.
    var worktreeGithub by remember { mutableStateOf(false) }
    var remoteListing by remember { mutableStateOf<RemoteListing?>(null) }
    var remoteProblem by remember { mutableStateOf("") }
    var remoteRepo by remember { mutableStateOf("") }
    // The Remote tab's writes to GitHub (2026-12-24, owner): one at a time, with a notice for the result.
    var remoteBusy by remember { mutableStateOf(false) }
    /** Counts successful GitHub writes: the New sections close when one changes (2026-12-24, owner). */
    var remotePullCreated by remember { mutableStateOf(0) }
    var remoteBranchCreated by remember { mutableStateOf(0) }
    /** The branch whose details are open, or "" when none is. */
    var remoteOpen by remember { mutableStateOf("") }
    var remoteDetail by remember { mutableStateOf<RemoteDetail?>(null) }
    var remoteDetailProblem by remember { mutableStateOf("") }
    // 2026-12-17 (owner approved): changed files per worktree.
    // 2026-12-18 (owner): the pull request sheet, opened from the pull request button beside the new-branch button.
    var pullsOpen by remember { mutableStateOf(false) }
    // Which tab the pull request sheet was opened from: Local shows local pull requests, Remote the GitHub ones (owner, 2026-12-24).
    var pullsRemote by remember { mutableStateOf(false) }
    var pullList by remember { mutableStateOf<List<LocalPulls.Pull>>(emptyList()) }
    var pullBranches by remember { mutableStateOf<List<String>>(emptyList()) }
    var pullCompare by remember { mutableStateOf<List<PullBranch>>(emptyList()) }
    var pullDetail by remember { mutableStateOf<PullDetail?>(null) }
    var pullDiff by remember { mutableStateOf<PullDiff?>(null) }
    // The merge check of the New pull request page for the base and compare branches picked there.
    var pullPreview by remember { mutableStateOf<PullPreview?>(null) }
    // 2026-12-19 (owner): a worktree's details: its commits, and the changes of one commit (2026-12-20).
    var worktreeDetail by remember { mutableStateOf<WorktreeDetail?>(null) }
    var worktreeCommit by remember { mutableStateOf<WorktreeCommitDiff?>(null) }
    var pullBusy by remember { mutableStateOf(false) }
    /** True while the pull requests are read, so the list shows a loading state (2026-12-22, owner). */
    var pullsLoading by remember { mutableStateOf(false) }
    var pullNotice by remember { mutableStateOf("") }
    /** The work in progress of a pull request action, shown as a loading bubble (2026-12-21). */
    var pullProgress by remember { mutableStateOf("") }
    val worktreeNoID = stringResource(R.string.worktree_no_id)
    // 2026-12-13 (owner: diagnostics must show the log): every worktree failure goes to the runtime log with the
    // server's own error body, so the reason is in Settings > Diagnostics.
    fun logWorktreeFailure(what: String, t: Throwable) {
        val body = (t as? OpenCodeApi.ApiException)?.body?.take(600).orEmpty()
        runtime.note(
            "worktree",
            "$what failed: ${t.javaClass.simpleName}: ${worktreeNoticeOf(t)}" + if (body.isEmpty()) "" else " body=$body",
        )
    }
    // The name of the prompt that produced the next save's changes: each auto-save commit is named after it.
    val savePromptName = remember { mutableStateOf("") }
    /**
     * Option 1 (owner, 2026-12-16): the folder's pending changes become a local commit. Runs on IO. A GitHub project
     * that is not cloned yet is skipped: its first clone needs a folder with no commit of the app's.
     */
    fun saveChangesLocally(dir: File?, project: String, trigger: String) {
        val github = ai.opencode.android.github.GithubProjectMeta.has(context, project) ||
            ai.opencode.android.github.GitSync.isGithubProject(dir)
        if (github && !ai.opencode.android.github.GitSync.hasOrigin(dir)) {
            runtime.note("git", "auto-save ($trigger): skipped, GitHub project not cloned yet")
            return
        }
        val before = ai.opencode.android.projects.AutoCommit.describe(dir)
        // Only the turn end saves a prompt's changes, so only it names the commit after the prompt. Any other save
        // (sheet open, create, pull request, or the prompt itself) takes the app's own name, and is not a prompt commit.
        val name = if (trigger == "turn end") savePromptName.value else ""
        ai.opencode.android.projects.AutoCommit.commitPending(dir, name)
            .onSuccess { made ->
                val after = if (made) " -> " + ai.opencode.android.projects.AutoCommit.describe(dir) else ""
                runtime.note("git", "auto-save ($trigger): ${if (made) "committed" else "nothing to save"}; was $before$after")
            }
            .onFailure { runtime.note("git", "auto-save ($trigger) FAILED: ${it.message ?: it.javaClass.simpleName}; was $before") }
    }

    /** The Remote tab's details for one branch: read on tap and compared with the default branch (2026-12-24, owner). */
    fun openRemoteBranch(branch: String) {
        val listing = remoteListing ?: return
        val token = githubToken() ?: return
        val repo = remoteRepo
        remoteOpen = branch
        remoteDetail = null
        remoteDetailProblem = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    GithubBranches.detail(context.getString(R.string.github_api_url), repo, token, listing.defaultBranch, branch)
                }
            }
            // A read for a branch that is no longer open must not overwrite the one that is.
            if (remoteOpen != branch) return@launch
            result.onSuccess { remoteDetail = it }
                .onFailure { remoteDetailProblem = it.message ?: it.javaClass.simpleName }
        }
    }

    fun loadWorktrees(name: String, refresh: Boolean, keepNotice: Boolean = false) {
        worktreeBusy = true
        worktreeRefreshing = refresh
        // A fresh open shows the Remote tab's loading state, not the branches of the project opened before.
        if (!refresh) {
            remoteListing = null
            remoteProblem = ""
        }
        scope.launch {
            // 2026-12-19: the files a commit cannot hold (ignored, or over 2 MB), read from the main folder.
            val dir = withContext(Dispatchers.IO) { store.projects().firstOrNull { it.name == name }?.dir }
            val found = dir?.let { d -> withContext(Dispatchers.IO) { ExtraFiles.find(runtime.worktreeGit(), d).getOrNull() } }
            if (worktreeFor == name) worktreeExtra = found
        }
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    // 2026-12-14 (owner: "server does not know this project" after a restart, old projects fine after
                    // opening the Projects page): the `projects` list is filled only when that page opens, so right after
                    // a restart it is empty here. Read the project from the store itself.
                    val project = store.projects().firstOrNull { it.name == name } ?: run {
                        runtime.note("worktree", "list: project '$name' is not in the app's project list")
                        throw IllegalStateException(worktreeNoID)
                    }
                    val id = repository.worktreeProjectID(project.path) ?: run {
                        // 2026-12-16 (owner: worktrees for all old projects): the server lists a folder only after a request
                        // named it. A session list for this folder registers it, as the Projects page does.
                        runCatching { repository.api.listSessions(limit = 1, directory = project.path) }
                        repository.worktreeProjectID(project.path)
                    } ?: run {
                        // 2026-12-14: the server's own list, so the log shows why the project is not found.
                        val report = repository.projectLookupReport(project.path)
                        runtime.note("worktree", "project lookup failed for ${project.name} (app path ${project.path}): $report")
                        throw IllegalStateException(worktreeNoID)
                    }
                    if (refresh) repository.api.refreshWorktrees(id)
                    // An older project with no commit yet gets its first one here, before the list is read.
                    val commit = ProjectGit.ensureInitialCommit(project.dir)
                    val commits = ProjectGit.hasCommits(project.dir)
                    // The list must show the last edit: save pending changes before it is read.
                    saveChangesLocally(project.dir, name, "sheet open")
                    // Pull requests (read-only): only with the stored GitHub token and a GitHub origin. The token rides
                    // in a header; a failure is shown in the section, not thrown.
                    val token = githubToken()
                    // The repository the project was created around comes first; the folder's own origin is the fallback.
                    val createdRepo = if (token != null) ai.opencode.android.github.GithubProjectMeta.read(context, name)?.repo ?: "" else ""
                    val repoName = when {
                        token == null -> ""
                        createdRepo.isNotEmpty() -> createdRepo
                        GitSync.isGithubProject(project.dir) -> GitSync.originRepo(project.dir)
                        else -> ""
                    }
                    val pullCall = if (token != null && repoName.isNotEmpty()) {
                        runCatching { GithubPulls.fetch(context.getString(R.string.github_api_url), repoName, token) }
                    } else {
                        null
                    }
                    // The section always says why it has no list, so a missing list is never silent.
                    // 2026-12-16 (owner): a local project has no pull requests, so the section must not appear for it.
                    val isGithubProject = ai.opencode.android.github.GithubProjectMeta.has(context, name) ||
                        GitSync.isGithubProject(project.dir)
                    val pullsWhy = when {
                        !isGithubProject -> ""
                        // Disconnected is not the same as connected with an unreadable token (owner, 2026-12-24).
                        token == null -> context.getString(
                            if (githubConnected) R.string.worktree_pulls_no_token else R.string.worktree_pulls_not_connected,
                        )
                        repoName.isEmpty() -> context.getString(R.string.worktree_pulls_no_remote)
                        else -> ""
                    }
                    // 2026-12-24 (owner): the Remote tab's branches, read with the same token and repository as the pull requests.
                    val branchCall = if (token != null && repoName.isNotEmpty()) {
                        runCatching { GithubBranches.fetch(context.getString(R.string.github_api_url), repoName, token) }
                    } else {
                        null
                    }
                    // 2026-12-17 (owner approved): a local project can merge a worktree here; its rows show the changed files.
                    val localProject = !GitSync.hasOrigin(project.dir) &&
                        !ai.opencode.android.github.GithubProjectMeta.has(context, name)
                    val listed = repository.api.worktrees(id)
                    WorktreeLoad(
                        pulls = pullCall?.getOrNull(),
                        pullsProblem = pullsWhy.ifEmpty {
                            pullCall?.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: ""
                        },
                        projectID = id,
                        entries = listed,
                        // 2026-12-19 (owner): the start points are the rows of Existing Branches: the main checkout (master) and
                        // each worktree, each with its own commits. Built here, off the main thread.
                        refs = ProjectGit.Refs(
                            sources = WorktreeSources.build(runtime.worktreeGit(), project.dir, listed.map { File(it.directory) }),
                        ),
                        hasCommits = commits.getOrNull(),
                        rootDirectory = project.dir.canonicalPath,
                        local = localProject,
                        githubProject = isGithubProject,
                        remote = branchCall?.getOrNull(),
                        remoteProblem = pullsWhy.ifEmpty {
                            branchCall?.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: ""
                        },
                        remoteRepo = repoName,
                        // The first failure is the one to report: it is the reason no commit exists.
                        problem = (commit.exceptionOrNull() ?: commits.exceptionOrNull())
                            ?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
                            .orEmpty(),
                    )
                }
            }.onSuccess { load ->
                // A list read for a project that is no longer open must not overwrite the one that is.
                if (worktreeFor != name) return@onSuccess
                worktreeProjectID = load.projectID
                worktreeEntries = load.entries
                worktreeNoCommits = load.hasCommits == false
                worktreeProblem = load.problem
                worktreeRefs = load.refs
                worktreePulls = load.pulls
                worktreePullsProblem = load.pullsProblem
                worktreeRoot = load.rootDirectory
                worktreeLocal = load.local
                worktreeGithub = load.githubProject
                remoteListing = load.remote
                remoteProblem = load.remoteProblem
                remoteRepo = load.remoteRepo
                runtime.note(
                    "worktree",
                    "list ok: ${load.entries.size} worktrees, hasCommits=${load.hasCommits}, " +
                        "problem=${load.problem.ifEmpty { "-" }}, root=${load.rootDirectory}",
                )
                if (!keepNotice) worktreeNotice = ""
            }.onFailure {
                logWorktreeFailure("list", it)
                worktreeNotice = worktreeFailureText(context, it)
                worktreeEntries = worktreeEntries ?: emptyList()
            }
            worktreeBusy = false
            worktreeRefreshing = false
        }
    }
    /** Opens a pull request from [compare] into the default branch, with the title the owner typed (2026-12-24, owner). */
    fun createRemotePull(compare: String, title: String) {
        val token = githubToken() ?: return
        val repo = remoteRepo
        val base = remoteListing?.defaultBranch.orEmpty()
        if (remoteBusy || repo.isEmpty() || base.isEmpty() || compare.isEmpty() || title.isBlank()) return
        remoteBusy = true
        pullNotice = ""
        pullProgress = context.getString(R.string.remote_pull_creating)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    GithubWrite.createPull(context.getString(R.string.github_api_url), repo, token, title.trim(), compare, base)
                }
            }
            remoteBusy = false
            pullProgress = ""
            result.onSuccess { pull ->
                pullNotice = context.getString(R.string.remote_pull_created, pull.number)
                pullNoticeTone = NoticeTone.SUCCESS
                remotePullCreated += 1
                loadWorktrees(worktreeFor, refresh = true, keepNotice = true)
            }.onFailure {
                pullNotice = context.getString(R.string.remote_write_failed, it.message ?: it.javaClass.simpleName)
                pullNoticeTone = NoticeTone.ERROR
            }
        }
    }

    /** Cuts a new branch on GitHub from the commit of [source] (2026-12-24, owner: the + on the Remote tab). */
    fun createRemoteBranch(newName: String, source: String) {
        val token = githubToken() ?: return
        val repo = remoteRepo
        val sha = remoteListing?.branches?.firstOrNull { it.name == source }?.sha.orEmpty()
        if (remoteBusy || repo.isEmpty() || sha.isEmpty() || newName.isBlank()) return
        remoteBusy = true
        worktreeNotice = ""
        worktreeProgress = context.getString(R.string.remote_branch_creating)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    GithubWrite.createBranch(context.getString(R.string.github_api_url), repo, token, newName, sha)
                }
            }
            remoteBusy = false
            worktreeProgress = ""
            result.onSuccess {
                worktreeNotice = context.getString(R.string.remote_branch_created, newName)
                worktreeTone = NoticeTone.SUCCESS
                remoteBranchCreated += 1
                loadWorktrees(worktreeFor, refresh = true, keepNotice = true)
            }.onFailure {
                worktreeNotice = context.getString(R.string.remote_write_failed, it.message ?: it.javaClass.simpleName)
                worktreeTone = NoticeTone.ERROR
            }
        }
    }

    fun createWorktreeFor(branch: String) {
        val id = worktreeProjectID
        if (id.isEmpty()) return
        worktreeBusy = true
        worktreeProgress = context.getString(R.string.worktree_progress_create)
        // Copied only when the user chose it, and never above the copy limit (the toggle is off there).
        val copyExtra = worktreeIncludeExtra && worktreeExtra?.let { !it.tooLarge && !it.empty } == true
        val extraEntries = worktreeExtra?.entries.orEmpty()
        val before = worktreeEntries.orEmpty().map { it.directory }.toSet()
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    // Option 1: the branch is cut from a commit that holds every change so far.
                    val folder = store.projects().firstOrNull { it.name == projectName }?.dir
                    saveChangesLocally(folder, projectName, "create")
                    folder?.let { runtime.note("worktree", "create: source ${ai.opencode.android.projects.AutoCommit.describeRef(it, branch)}") }
                    // 2026-12-14: the folder is named and trusted here, before the server checks it (see newWorktreeSlot).
                    // 2026-12-17 (owner approved): the folder is visible to the user, beside the project folders.
                    val (base, name) = runtime.newWorktreeSlot(store.worktreesFolder(projectName))
                    repository.api.createWorktree(id, branch = branch, directory = base, name = name)
                    val listed = repository.api.worktrees(id)
                    if (copyExtra) {
                        val folderNow = store.projects().firstOrNull { it.name == projectName }?.dir
                        val made = listed.firstOrNull { it.directory !in before }
                        if (folderNow != null && made != null) {
                            val copied = ai.opencode.android.projects.ExtraFiles.copy(folderNow, File(made.directory), extraEntries)
                            runtime.note("worktree", "create: files added by hand copied ${copied.copied}, kept ${copied.failed}")
                        }
                    }
                    listed.filter { it.directory !in before }.forEach {
                        runtime.note("worktree", "create: new folder ${ai.opencode.android.projects.AutoCommit.describeFolder(File(it.directory))}")
                    }
                    // The Source list is read again with the folders: a new worktree is a new start point (2026-12-20, owner).
                    listed to folder?.let { WorktreeSources.build(runtime.worktreeGit(), it, listed.map { f -> File(f.directory) }) }
                }
            }.onSuccess { (listed, sources) ->
                worktreeEntries = listed
                sources?.let { worktreeRefs = ProjectGit.Refs(it) }
                worktreeNotice = ""
                worktreeCreated += 1
            }.onFailure {
                logWorktreeFailure("create (start point '$branch')", it)
                worktreeNotice = worktreeFailureText(context, it)
                worktreeTone = NoticeTone.ERROR
                // 2026-12-13 (owner: "Created worktree could not be opened"): git made the folder, but the server could not
                // open it. Ask git about each folder that is new since before the create, and log its own answer.
                val listed = runCatching { withContext(Dispatchers.IO) { repository.api.worktrees(id) } }
                val now = listed.getOrDefault(emptyList())
                val fresh = now.filter { it.directory !in before }
                runtime.note(
                    "worktree",
                    if (listed.isSuccess) {
                        "after failed create: ${now.size} listed, ${fresh.size} new"
                    } else {
                        "after failed create: list failed: ${listed.exceptionOrNull()?.message.orEmpty().take(200)}"
                    },
                )
                // 2026-12-13: what git registers for the project, and what the store holds on disk, each with git's answer.
                val root = worktreeRoot
                if (root.isNotEmpty()) {
                    val registered = withContext(Dispatchers.IO) { runtime.probeWorktreeList(root) }
                    runtime.note("worktree", "after failed create: project $registered")
                }
                withContext(Dispatchers.IO) { runtime.worktreeStoreFolders() }.forEach { folder ->
                    val answer = withContext(Dispatchers.IO) { runtime.probeGit(folder.absolutePath) }
                    runtime.note("worktree", "store folder ${folder.absolutePath}: git says: $answer")
                }
                fresh.forEach { e ->
                    val answer = withContext(Dispatchers.IO) { runtime.probeGit(e.directory) }
                    runtime.note("worktree", "new folder ${e.directory}: git says: $answer")
                }
            }
            worktreeProgress = ""
            worktreeBusy = false
        }
    }
    /** The branch checked out in a worktree folder; null when the folder has none (detached) or cannot be matched. */
    fun branchOfFolder(dir: File, folder: String): String? {
        val target = runCatching { File(folder).canonicalPath }.getOrDefault(folder)
        return PullGit.checkedOut(runtime.worktreeGit(), dir).entries.firstOrNull { entry ->
            runCatching { entry.value.canonicalPath == target }.getOrDefault(false)
        }?.key
    }

    /**
     * Deletes the branch of a removed worktree with `git branch -d`, which keeps any branch that has commits the main
     * checkout lacks, so no work is lost. The main branch and the app's project branch are never touched. Then the
     * project's worktrees folder goes too once it is empty. Returns a notice when a branch was kept, else "".
     */
    fun deleteBranchAfterRemove(project: Project, branch: String?): String {
        val git = runtime.worktreeGit()
        var notice = ""
        val main = PullGit.mainBranch(git, project.dir)
        if (branch != null && branch != main && !branch.startsWith("opencode/")) {
            val r = git.run(project.dir, listOf("branch", "-d", branch))
            if (r.ok) {
                runtime.note("worktree", "branch $branch deleted with its folder")
            } else {
                val why = r.err.ifBlank { r.out }.trim().take(160)
                runtime.note("worktree", "branch $branch kept: $why")
                notice = context.getString(R.string.worktree_delete_kept, branch)
            }
        }
        val parent = store.worktreesFolder(project.name)
        if (parent.isDirectory && parent.list().isNullOrEmpty()) parent.delete()
        return notice
    }
    fun pullsStore(name: String): File = LocalPulls.fileFor(context.filesDir, name)
    /** Drops the pull requests whose base or compare is [branch]. Returns how many. A list that cannot be read drops nothing. */
    fun deletePullsOf(name: String, branch: String): Int {
        val file = pullsStore(name)
        val all = LocalPulls.read(file)
        val rest = all.filterNot { it.base == branch || it.compare == branch }
        val gone = all.size - rest.size
        if (gone > 0) {
            LocalPulls.write(file, rest)
            runtime.note("worktree", "$gone pull request(s) removed with branch $branch")
        }
        return gone
    }

    /**
     * Removes a worktree's folder. 2026-12-19 (owner): Delete takes the folder's branch and the empty project folder with
     * it, so the branch leaves every picker. The branch is read before git forgets the folder. A branch that still has
     * commits master lacks is kept (git branch -d refuses), and the sheet says so.
     */
    fun removeWorktreeFor(folder: String, force: Boolean) {
        val id = worktreeProjectID
        if (id.isEmpty()) return
        val project = store.projects().firstOrNull { it.name == worktreeFor }
        worktreeBusy = true
        worktreeProgress = context.getString(R.string.worktree_progress_remove)
        scope.launch {
            val branch = if (project != null) withContext(Dispatchers.IO) { branchOfFolder(project.dir, folder) } else null
            val removed = runCatching {
                withContext(Dispatchers.IO) {
                    repository.api.removeWorktree(id, folder, force)
                    // The Source list drops the removed folder too (2026-12-20, owner).
                    val listed = repository.api.worktrees(id)
                    listed to project?.let { WorktreeSources.build(runtime.worktreeGit(), it.dir, listed.map { f -> File(f.directory) }) }
                }
            }
            removed.onSuccess { (listed, sources) ->
                worktreeEntries = listed
                sources?.let { worktreeRefs = ProjectGit.Refs(it) }
                worktreeNotice = context.getString(R.string.worktree_removed, File(folder).name)
                worktreeTone = NoticeTone.SUCCESS
                worktreeForce = ""
                // The chat (or draft) that ran in the removed folder moves to the main checkout (2026-12-22, owner).
                val now = repository.state.value
                val running = now.selectedInfo?.directory.orEmpty().ifEmpty { now.draftFolder }
                if (running.isNotEmpty() && worktreeRoot.isNotEmpty() && sameFolder(running, folder)) {
                    repository.continueInWorktree(worktreeRoot)
                }
            }.onFailure {
                // The server refuses with uncommitted work and says so; only the user's second answer forces it.
                val needsForce = it is OpenCodeApi.ApiException && WorktreeApi.failureOf(it.status, it.body).forceRequired
                if (needsForce && !force) {
                    worktreeForce = folder
                } else {
                    logWorktreeFailure("remove (force=$force) of $folder", it)
                    worktreeNotice = worktreeFailureText(context, it)
                    worktreeTone = NoticeTone.ERROR
                }
            }
            if (removed.isSuccess && project != null) {
                val kept = withContext(Dispatchers.IO) { deleteBranchAfterRemove(project, branch) }
                if (kept.isNotEmpty()) {
                    worktreeNotice = kept
                    worktreeTone = NoticeTone.INFO
                }
                if (branch != null) {
                    val gone = withContext(Dispatchers.IO) { deletePullsOf(project.name, branch) }
                    if (gone > 0) {
                        pullList = LocalPulls.read(pullsStore(project.name)).sortedByDescending { it.number }
                        if (pullDetail?.pull?.let { it.base == branch || it.compare == branch } == true) pullDetail = null
                    }
                }
            }
            worktreeProgress = ""
            worktreeBusy = false
        }
    }

    fun openWorktrees(name: String) {
        worktreeFor = name
        worktreeEntries = null
        // 2026-12-19 (owner: the previous project's branches showed in a new project): nothing from the last project is kept.
        worktreeRefs = null
        worktreeExtra = null
        worktreeIncludeExtra = false
        worktreeNotice = ""
        worktreeNoCommits = false
        worktreeProblem = ""
        loadWorktrees(name, refresh = false)
    }
    fun closeWorktrees() {
        worktreeFor = ""
        worktreeEntries = null
        worktreeExtra = null
        worktreeIncludeExtra = false
        worktreeNotice = ""
        worktreeForce = ""
        pullsOpen = false
        pullDetail = null
        pullDiff = null
        pullPreview = null
        pullNotice = ""
        worktreeDetail = null
        worktreeCommit = null
    }
    val uiState by stateFlow.collectAsState()
    // 2026-12-18 (owner): the local pull requests. Every step runs on IO. Each folder is saved first, so the comparison
    // and the merge read the last edit of every branch.

    /** The main checkout through the app's own auto-save; each linked worktree through the same bundled git. */
    fun saveAllFolders(dir: File, name: String) {
        saveChangesLocally(dir, name, "pull request")
        val git = runtime.worktreeGit()
        PullGit.folders(git, dir).drop(1).forEach { folder ->
            WorktreeMerge.save(git, folder)?.let { runtime.note("git", "save before pull request (${folder.name}): $it") }
        }
    }

    /**
     * The branches and the compare choices, read from the folders the project has (2026-12-19, owner: the New PR fields
     * must match the actual branches and worktrees). A branch is offered only while a folder has it checked out, master
     * first, so a branch whose worktree was removed is not listed. Each worktree with no branch is offered as itself.
     */
    fun pullBranchesOf(dir: File): Pair<List<String>, List<PullBranch>> {
        val git = runtime.worktreeGit()
        // The main checkout's own branch comes first: it is the base the PR picker and branch details both count from.
        val mainName = PullGit.mainBranch(git, dir)
        val branches = PullGit.checkedOut(git, dir).keys.sortedWith(compareBy { it != mainName })
        val main = dir.canonicalPath
        val detached = PullGit.detachedFolders(git, dir).filter { it.canonicalPath != main }
        val options = branches.map { PullBranch(it, it) } +
            detached.map { PullBranch("wt:" + it.absolutePath, it.name, context.getString(R.string.pulls_worktree_tag)) }
        return branches to options
    }

    /** The comparison of one open pull request. */
    fun pullDetailOf(dir: File, pull: LocalPulls.Pull): PullDetail {
        val git = runtime.worktreeGit()
        val reopenable = pull.state == LocalPulls.State.CLOSED && PullGit.canReopen(git, dir, pull.base, pull.compare)
        return PullDetail(pull, PullGit.compare(git, dir, pull.base, pull.compare), reopenable)
    }

    fun closePulls() {
        pullsOpen = false
        pullDetail = null
        pullDiff = null
        pullPreview = null
        pullNotice = ""
    }

    /** Reads the project's pull requests and the branch choices. Pending work is saved first. */
    fun loadPulls(name: String) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        pullBusy = true
        pullsLoading = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    saveAllFolders(project.dir, name)
                    val (branches, options) = pullBranchesOf(project.dir)
                    val file = pullsStore(name)
                    val git = runtime.worktreeGit()
                    val main = PullGit.mainBranch(git, project.dir)
                    // A pull request stored with base "master" from before the main branch was read from the checkout
                    // (2026-12-21, owner) is moved to the real main branch, when this project has no master at all.
                    val legacy = main != WorktreeMerge.MAIN && !PullGit.hasBranch(git, project.dir, WorktreeMerge.MAIN)
                    val raw = LocalPulls.read(file)
                    val all = if (!legacy) raw else raw.map { p ->
                        p.copy(
                            base = if (p.base == WorktreeMerge.MAIN) main else p.base,
                            compare = if (p.compare == WorktreeMerge.MAIN) main else p.compare,
                        )
                    }
                    val kept = LocalPulls.keptAt(all, System.currentTimeMillis())
                    if (kept != raw) LocalPulls.write(file, kept)
                    Triple(kept.sortedByDescending { it.number }, branches, options)
                }
            }
            loaded.onSuccess { (list, branches, options) ->
                pullList = list
                pullBranches = branches
                pullCompare = options
            }.onFailure {
                pullNotice = context.getString(R.string.pulls_load_failed, it.message.orEmpty().take(160))
                pullNoticeTone = NoticeTone.ERROR
            }
            pullBusy = false
            pullsLoading = false
        }
    }

    // 2026-12-19 (owner: the New section and every sheet update in the background): on return to the foreground the
    // open worktree and pull request sheets read their data again, so branches added or deleted meanwhile show at once.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && worktreeFor.isNotEmpty()) {
                loadWorktrees(worktreeFor, refresh = true, keepNotice = true)
                if (pullsOpen) loadPulls(worktreeFor)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 2026-12-19 (owner: the bubbles disappear after three seconds): a notice is cleared three seconds after it appears.
    // A new notice, or the same text again later, starts a new three seconds.
    LaunchedEffect(worktreeNotice) {
        if (worktreeNotice.isNotEmpty()) {
            delay(3_000)
            worktreeNotice = ""
        }
    }
    LaunchedEffect(pullNotice) {
        if (pullNotice.isNotEmpty()) {
            delay(3_000)
            pullNotice = ""
        }
    }
    fun openPulls(name: String, remote: Boolean) {
        pullsOpen = true
        pullsRemote = remote
        pullDetail = null
        pullDiff = null
        pullPreview = null
        pullNotice = ""
        loadPulls(name)
    }

    fun openPull(name: String, number: Int) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        pullBusy = true
        pullNotice = ""
        pullDiff = null
        scope.launch {
            val opened = withContext(Dispatchers.IO) {
                runCatching {
                    saveAllFolders(project.dir, name)
                    val pull = LocalPulls.read(pullsStore(name)).firstOrNull { it.number == number }
                        ?: throw IllegalStateException("pull request $number is not in the list")
                    pullDetailOf(project.dir, pull)
                }
            }
            opened.onSuccess { pullDetail = it }.onFailure {
                pullNotice = context.getString(R.string.pulls_load_failed, it.message.orEmpty().take(160))
                pullNoticeTone = NoticeTone.ERROR
            }
            pullBusy = false
        }
    }

    /** Opens a worktree's details: its commits, newest first, initial commit included. Its pending work is saved first. */
    fun openWorktreeDetails(folder: String, name: String) {
        worktreeDetail = WorktreeDetail(folder, name, null, "")
        worktreeCommit = null
        val projectName = worktreeFor
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    val git = runtime.worktreeGit()
                    val dir = File(folder)
                    WorktreeMerge.save(git, dir)?.let { runtime.note("git", "save before details ($name): $it") }
                    // The main checkout's own branch is the base; a worktree's branch must never be used here.
                    val main = store.projects().firstOrNull { it.name == projectName }?.dir?.let { PullGit.mainBranch(git, it) }
                        ?: WorktreeMerge.MAIN
                    val commits = PullGit.branchCommits(git, dir, main).getOrThrow()
                    val branch = PullGit.currentBranch(git, dir)
                    val pulls = LocalPulls.read(pullsStore(projectName)).count { branch != null && (it.base == branch || it.compare == branch) }
                    Triple(commits, PullGit.branchDates(git, dir), pulls)
                }
            }
            // The sheet may have been closed while the list was read.
            if (worktreeDetail?.folder != folder) return@launch
            worktreeDetail = read.fold(
                onSuccess = { (commits, dates, pulls) -> WorktreeDetail(folder, name, commits, "", dates, pulls) },
                onFailure = { WorktreeDetail(folder, name, emptyList(), it.message.orEmpty().take(240)) },
            )
        }
    }

    /** Opens one commit's changes in the branch details. */
    fun openWorktreeCommit(folder: String, sha: String) {
        worktreeCommit = WorktreeCommitDiff(folder, sha, null)
        scope.launch {
            val text = withContext(Dispatchers.IO) { PullGit.commitPatch(runtime.worktreeGit(), File(folder), sha) }
            if (worktreeCommit?.folder == folder && worktreeCommit?.sha == sha) {
                worktreeCommit = WorktreeCommitDiff(folder, sha, text)
            }
        }
    }

    /**
     * The merge check for a base and a compare branch, run as soon as both are chosen on the New pull request page.
     * Each folder is saved first, so the check reads the last edit. A worktree with no branch is compared at its commit.
     */
    fun previewPull(name: String, base: String, compareId: String) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    saveAllFolders(project.dir, name)
                    val git = runtime.worktreeGit()
                    val compare = if (compareId.startsWith("wt:")) {
                        val folder = File(compareId.removePrefix("wt:"))
                        PullGit.headOf(git, folder) ?: throw IllegalStateException("no commit in ${folder.name}")
                    } else {
                        compareId
                    }
                    val comparison = PullGit.compare(git, project.dir, base, compare)
                    // 2026-12-19 (owner: "can't merge" where it can merge): the commits and the verdict, so the log shows what was compared.
                    val baseSha = git.run(project.dir, listOf("rev-parse", "-q", "--verify", PullGit.ref(base))).out.trim()
                    val compareSha = git.run(project.dir, listOf("rev-parse", "-q", "--verify", PullGit.ref(compare))).out.trim()
                    runtime.note(
                        "worktree",
                        "pull preview $base ($baseSha) <- $compare ($compareSha): ${comparison.mergeable} conflicts=${comparison.conflicts.size} commits=${comparison.commits.size} git=${comparison.raw.ifEmpty { comparison.problem }.take(400)}",
                    )
                    comparison
                }
            }
            pullPreview = result.fold(
                onSuccess = { PullPreview(base, compareId, it, it.problem) },
                onFailure = { PullPreview(base, compareId, null, it.message.orEmpty().take(240)) },
            )
        }
    }

    /** Creates a pull request. A worktree chosen as the compare side is named as a branch first (its work is kept). */
    fun createPull(name: String, base: String, compareId: String, title: String) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        if (pullBusy) {
            pullNotice = context.getString(R.string.pulls_busy)
            pullNoticeTone = NoticeTone.PROGRESS
            return
        }
        if (ai.opencode.android.github.GitSync.hasOrigin(project.dir)) {
            pullNotice = context.getString(R.string.pulls_github_refused)
            pullNoticeTone = NoticeTone.ERROR
            return
        }
        pullBusy = true
        pullProgress = context.getString(R.string.pulls_progress_create)
        pullNotice = ""
        scope.launch {
            val made = withContext(Dispatchers.IO) {
                runCatching {
                    saveAllFolders(project.dir, name)
                    val git = runtime.worktreeGit()
                    val compare = if (compareId.startsWith("wt:")) {
                        PullGit.ensureBranch(git, File(compareId.removePrefix("wt:"))).getOrThrow()
                    } else {
                        compareId
                    }
                    val file = pullsStore(name)
                    val all = LocalPulls.read(file)
                    val pull = LocalPulls.Pull(
                        number = LocalPulls.nextNumber(all),
                        title = title,
                        base = base,
                        compare = compare,
                        created = System.currentTimeMillis(),
                    )
                    LocalPulls.write(file, all + pull)
                    Triple(pull, pullDetailOf(project.dir, pull), pullBranchesOf(project.dir))
                }
            }
            made.onSuccess { (pull, detail, choices) ->
                pullList = LocalPulls.read(pullsStore(name)).sortedByDescending { it.number }
                pullBranches = choices.first
                pullCompare = choices.second
                pullDetail = detail
                pullNotice = context.getString(R.string.pulls_created, pull.number)
                pullNoticeTone = NoticeTone.SUCCESS
            }.onFailure {
                pullNotice = context.getString(R.string.pulls_create_failed, it.message.orEmpty().take(160))
                pullNoticeTone = NoticeTone.ERROR
            }
            pullProgress = ""
            pullBusy = false
        }
    }

    /** Merges a local pull request into its base, with a merge commit. A conflict or a dirty checkout changes nothing. */
    /** Removes a pull request from this phone (2026-12-19, owner). Git is not changed: the branches and commits stay. */
    fun deletePull(name: String, number: Int) {
        val file = pullsStore(name)
        scope.launch {
            val kept = withContext(Dispatchers.IO) {
                runCatching {
                    val all = LocalPulls.read(file)
                    // An unreadable file reads as empty, so only write when the pull request is really in the list.
                    if (all.none { it.number == number }) throw IllegalStateException("pull request $number is not in the list")
                    val rest = all.filterNot { it.number == number }
                    LocalPulls.write(file, rest)
                    rest.sortedByDescending { it.number }
                }
            }
            kept.onSuccess { list ->
                runtime.note("worktree", "pull request #$number removed from this phone")
                pullList = list
                pullDetail = null
            }.onFailure {
                runtime.note("worktree", "pull request #$number not removed: ${it.message.orEmpty().take(160)}")
                pullNotice = context.getString(R.string.pulls_delete_failed)
                pullNoticeTone = NoticeTone.ERROR
            }
        }
    }

    /** The shared path of closing and reopening (2026-12-21). Declared before use: these are local functions. */
    fun changePullState(name: String, number: Int, to: LocalPulls.State) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        if (pullBusy) {
            pullNotice = context.getString(R.string.pulls_busy)
            pullNoticeTone = NoticeTone.PROGRESS
            return
        }
        pullBusy = true
        pullProgress = context.getString(if (to == LocalPulls.State.CLOSED) R.string.pulls_progress_close else R.string.pulls_progress_reopen)
        pullNotice = ""
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching<Pair<LocalPulls.Pull?, PullDetail>> {
                    val file = pullsStore(name)
                    val all = LocalPulls.read(file)
                    val pull = all.firstOrNull { it.number == number }
                        ?: throw IllegalStateException("pull request $number is not in the list")
                    // Only an open one closes, and only a closed one reopens; a merged one never reopens.
                    val allowed = if (to == LocalPulls.State.CLOSED) pull.state == LocalPulls.State.OPEN else pull.state == LocalPulls.State.CLOSED
                    if (!allowed) throw IllegalStateException("pull request $number is ${pull.state}")
                    val git = runtime.worktreeGit()
                    // A pull request whose branch is gone stays closed; its page says why.
                    if (to == LocalPulls.State.OPEN && !PullGit.canReopen(git, project.dir, pull.base, pull.compare)) {
                        return@runCatching Pair(null, pullDetailOf(project.dir, pull))
                    }
                    val now = System.currentTimeMillis()
                    val changed = pull.copy(state = to, closed = if (to == LocalPulls.State.CLOSED) now else 0L)
                    LocalPulls.write(file, all.map { if (it.number == number) changed else it })
                    Pair(changed, pullDetailOf(project.dir, changed))
                }
            }
            done.onSuccess { (changed, detail) ->
                if (changed == null) {
                    pullNotice = context.getString(R.string.pulls_reopen_blocked)
                    pullNoticeTone = NoticeTone.ERROR
                    pullDetail = detail
                    return@onSuccess
                }
                runtime.note("worktree", "pull request #$number: ${changed.state}")
                pullList = LocalPulls.read(pullsStore(name)).sortedByDescending { it.number }
                pullDetail = detail
                pullNoticeTone = NoticeTone.SUCCESS
                pullNotice = context.getString(if (to == LocalPulls.State.CLOSED) R.string.pulls_closed_done else R.string.pulls_reopened)
            }.onFailure {
                runtime.note("worktree", "pull request #$number not changed: ${it.message.orEmpty().take(160)}")
                pullNotice = context.getString(R.string.pulls_change_failed)
                pullNoticeTone = NoticeTone.ERROR
            }
            pullProgress = ""
            pullBusy = false
        }
    }

    /** Closes an open pull request (2026-12-21, owner). It is kept in the Closed list, and git is not changed. */
    fun closePull(name: String, number: Int) = changePullState(name, number, LocalPulls.State.CLOSED)

    /** Reopens a closed pull request when its branches still exist (2026-12-21, owner). */
    fun reopenPull(name: String, number: Int) = changePullState(name, number, LocalPulls.State.OPEN)

    /** Brings the base into a pull request's branch so it can merge (2026-12-19, owner). Pending work is saved first. */
    fun updatePull(name: String, number: Int) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        if (pullBusy) {
            pullNotice = context.getString(R.string.pulls_busy)
            pullNoticeTone = NoticeTone.PROGRESS
            return
        }
        pullBusy = true
        pullProgress = context.getString(R.string.pulls_progress_update)
        pullNotice = ""
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    saveAllFolders(project.dir, name)
                    val git = runtime.worktreeGit()
                    val pull = LocalPulls.read(pullsStore(name)).firstOrNull { it.number == number }
                        ?: throw IllegalStateException("pull request $number is not in the list")
                    val outcome = PullGit.update(git, project.dir, pull.base, pull.compare, "Update ${pull.compare} with ${pull.base} (pull request #${pull.number})")
                    runtime.note("worktree", "pull request #$number update: ${outcome.status} ${outcome.detail.take(160)}")
                    Pair(outcome, pullDetailOf(project.dir, pull))
                }
            }
            done.onSuccess { (outcome, detail) ->
                pullDetail = detail
                pullNoticeTone = when (outcome.status) {
                    PullGit.Status.MERGED -> NoticeTone.SUCCESS
                    PullGit.Status.NOTHING_NEW -> NoticeTone.INFO
                    else -> NoticeTone.ERROR
                }
                pullNotice = when (outcome.status) {
                    PullGit.Status.MERGED -> context.getString(R.string.pulls_update_done, detail.pull.base)
                    PullGit.Status.NOTHING_NEW -> context.getString(R.string.pulls_update_nothing, detail.pull.base)
                    PullGit.Status.CONFLICTS -> context.getString(R.string.pulls_update_conflicts)
                    else -> context.getString(R.string.pulls_update_failed, outcome.detail.take(160))
                }
            }.onFailure {
                pullNotice = context.getString(R.string.pulls_update_failed, it.message.orEmpty().take(160))
                pullNoticeTone = NoticeTone.ERROR
            }
            pullProgress = ""
            pullBusy = false
        }
    }

    fun mergePull(name: String, number: Int) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        if (pullBusy) {
            pullNotice = context.getString(R.string.pulls_busy)
            pullNoticeTone = NoticeTone.PROGRESS
            return
        }
        pullBusy = true
        pullProgress = context.getString(R.string.pulls_progress_merge)
        pullNotice = ""
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    saveAllFolders(project.dir, name)
                    val git = runtime.worktreeGit()
                    val file = pullsStore(name)
                    val all = LocalPulls.read(file)
                    val pull = all.firstOrNull { it.number == number }
                        ?: throw IllegalStateException("pull request $number is not in the list")
                    val out = PullGit.merge(git, project.dir, pull.base, pull.compare, "Merge pull request #${pull.number}: ${pull.title}")
                    val merged = out.status == PullGit.Status.MERGED
                    // A merged pull request is kept under Closed (2026-12-21, owner), so the list shows what was merged.
                    val list = if (merged) {
                        all.map { if (it.number == number) it.copy(state = LocalPulls.State.MERGED, closed = System.currentTimeMillis()) else it }
                    } else {
                        all
                    }
                    if (merged) LocalPulls.write(file, list)
                    MergeDone(out, pull.base, if (merged) null else pullDetailOf(project.dir, pull), list.sortedByDescending { it.number })
                }
            }
            done.onSuccess { result ->
                runtime.note("worktree", "pull request #$number: ${result.outcome.status} ${result.outcome.detail.take(160)}")
                pullList = result.list
                pullDetail = result.detail
                pullNoticeTone = when (result.outcome.status) {
                    PullGit.Status.MERGED -> NoticeTone.SUCCESS
                    PullGit.Status.NOTHING_NEW -> NoticeTone.INFO
                    else -> NoticeTone.ERROR
                }
                pullNotice = when (result.outcome.status) {
                    PullGit.Status.MERGED -> context.getString(R.string.pulls_merge_done, result.base)
                    PullGit.Status.CONFLICTS -> context.getString(R.string.pulls_merge_conflicts)
                    PullGit.Status.NOTHING_NEW -> context.getString(R.string.pulls_merge_nothing)
                    PullGit.Status.MAIN_DIRTY -> context.getString(R.string.pulls_merge_dirty)
                    PullGit.Status.BASE_MISSING -> context.getString(R.string.pulls_merge_missing)
                    PullGit.Status.FAILED -> context.getString(R.string.pulls_merge_failed, result.outcome.detail.take(160))
                }
            }.onFailure {
                pullNotice = context.getString(R.string.pulls_merge_failed, it.message.orEmpty().take(160))
                pullNoticeTone = NoticeTone.ERROR
            }
            pullProgress = ""
            pullBusy = false
        }
    }

    /** The diff of one file of a pull request, base to compare. */
    fun openPullFile(name: String, number: Int, path: String) {
        val project = store.projects().firstOrNull { it.name == name } ?: return
        val d = pullDetail?.takeIf { it.pull.number == number } ?: return
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { PullGit.fileDiff(runtime.worktreeGit(), project.dir, d.pull.base, d.pull.compare, path) }
            }
            pullDiff = PullDiff(number, path, text.getOrElse { it.message.orEmpty() })
        }
    }

    // The folder the open chat runs in: its worktree, or the folder the user continued in (the draft). Empty = the
    // main checkout. The Sandbox and the worktree sheet's Active both follow it.
    val activeChatFolder = uiState.selectedInfo?.directory?.takeIf { it.isNotEmpty() } ?: uiState.draftFolder
    // A fork moved into its own project folder: the open project follows it, and the fork's chat opens there.
    // The fork's notice is shown in the fork's own repository (the old one is no longer on screen).
    DisposableEffect(repository) {
        repository.onForkMoved = { folder, childID, notice ->
            val name = File(folder).name
            store.select(name)
            projectName = name
            projects = store.projects()
            forkBubble = ForkBubble(forkBubble.seq + 1, notice)
            route = ROUTE_CHAT
            val forked = container.repositoryFor(File(container.workspacesRoot(), name).absolutePath)
            forked.selectSession(childID)
            forked.showNotice(notice)
        }
        onDispose { repository.onForkMoved = null }
    }

    // v9.34 (owner): the v9.31-v9.33 app-side hand-off (flip mode, wait for
    // the plan turn to end, send an "execute the plan" prompt) is GONE.
    // Upstream's experimental plan mode continues the SAME turn as the build
    // agent the moment the user answers plan_exit's question with Yes - the
    // server does the hand-off, the app only mirrors the mode chip.

    // Diagnostics are collected off the main thread and handed down as plain lines:
    // no screen ever calls the collector itself.
    var diagnosticsLines by remember { mutableStateOf(emptyList<String>()) }
    var diagnosticsLoading by remember { mutableStateOf(false) }
    // 2026-12-13 (owner: the diagnostics section must print the log): the newest runtime log lines, shown directly.
    var diagnosticsLog by remember { mutableStateOf(emptyList<String>()) }
    val loadDiagnostics: () -> Unit = {
        diagnosticsLoading = true
        scope.launch {
            val (text, log) = withContext(Dispatchers.IO) {
                // v11 (owner, B.108): shared diagnostics carry no account name either.
                ai.opencode.android.client.AccountRedaction.scrub(runtime.diagnostics().text) to
                    ai.opencode.android.client.AccountRedaction.scrub(runtime.logTail())
            }
            diagnosticsLines = text.split("\n")
            diagnosticsLog = log.split("\n").filter { it.isNotBlank() }
            diagnosticsLoading = false
        }
    }

    // ---- Phase 7: project import/export, memory, provider state -------------

    // The memory files OpenCode itself reads (per-project AGENTS.md + the global
    // one). Read/written here and handed to Settings as plain values so the
    // screen stays pure; every write goes through OpenCode's own mechanism.
    val projectMemory = remember(container) { container.memory() }
    // 2026-12-01 (item 13): memory is opt-in. The file is parked while it is off, and put back when it is on.
    val memorySwitch = remember(context) { MemorySwitch.get(context) }
    var memoryOn by remember {
        mutableStateOf(memorySwitch.isOn(projectMemory.hasGlobal() || projectMemory.hasParkedGlobal()))
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { projectMemory.setGlobalActive(memoryOn) }
    }
    var memory by remember { mutableStateOf(MemoryState()) }
    var importing by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf("") }
    // Storage/import outcomes, shown wherever the action happened (projects page
    // notice, onboarding, Files). Declared BEFORE the pickers: their result
    // callbacks write it (CI #83's one compile error was this exact forward
    // reference).
    var storageMessage by remember { mutableStateOf("") }
    var sessionCounts by remember { mutableStateOf(emptyMap<String, Int>()) }

    // SAF pickers: import a document tree, export a project as a zip.
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val display = uri.lastPathSegment?.substringAfterLast('/') ?: ProjectStore.DEFAULT_NAME
                        val name = store.uniqueName(display)
                        val imported = SafProjectTransfer(context, container.workspacesRoot()).importTree(uri, name)
                        store.adopt(imported.name)
                        imported.name
                    }
                }
                result.onSuccess { name ->
                    projects = store.projects()
                    projectName = name
                    importError = ""
                    // v6.1 (owner decision "keep copy, say it louder"): import IS a
                    // copy, so land back on the page that shows the copy and state
                    // plainly that the original folder was not touched - instead of
                    // silently jumping into the new project's chat.
                    storageMessage = context.getString(R.string.projects_import_done, name)
                    route = ROUTE_PROJECTS
                }.onFailure { t ->
                    importError = (t.message ?: t.javaClass.simpleName)
                }
                importing = false
            }
        }
    }
    var exportTarget by remember { mutableStateOf<Project?>(null) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val project = exportTarget
        if (uri != null && project != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    runCatching { SafProjectTransfer(context, container.workspacesRoot()).exportZip(project, uri) }
                }
            }
        }
        exportTarget = null
    }

    // ---- Phase 10 continuation v4: the first-run workspace step -----------------
    //
    // Three pieces of state, and the split matters: whether the step still has to
    // run is persisted ([StorageChoice.workspaceConfirmed], set when the user
    // confirms a folder), whether a confirm is waiting for the system grant screen
    // survives the Activity recreate a storage change triggers (rememberSaveable),
    // and the one-shot guard stops a loop when the user comes back without granting.
    var workspaceConfirmed by remember { mutableStateOf(StorageChoice.workspaceConfirmed(context)) }
    var onboardingMessage by rememberSaveable { mutableStateOf("") }
    var pendingOnboarding by rememberSaveable { mutableStateOf(false) }
    // 2026-11-20 (owner, item 6): the first onboarding screen's choice, and the two follow-ups it starts.
    var workspaceChoice by rememberSaveable { mutableStateOf("") }
    // A storage grant started from the first screen returns to the folder picker at Documents.
    var pendingDocumentsPicker by rememberSaveable { mutableStateOf(false) }
    var openDocumentsPicker by rememberSaveable { mutableStateOf(false) }
    var grantLaunched by rememberSaveable { mutableStateOf(false) }

    // ---- Phase 10 continuation: the project's files, in the app ---------------
    //
    // The lists come from OpenCode's own file API (the layer the agent's tools
    // use), so the user sees the real workspace, not a parallel view of it. The
    // repository already carries the active project as its instance directory,
    // which is exactly the scope `/file` resolves in.
    var filesPath by remember { mutableStateOf("") }
    var filesNodes by remember { mutableStateOf(emptyList<FileNode>()) }
    var filesLoading by remember { mutableStateOf(false) }
    var filesError by remember { mutableStateOf("") }
    var openFile by remember { mutableStateOf<OpenFile?>(null) }
    val projectDir = remember(projectName) {
        if (projectName.isEmpty()) null else File(container.workspacesRoot(), projectName)
    }

    // The drawer lists the chats of this folder only, titled with its branch (2026-12-19, owner). The branch is read off the
    // main thread; a detached folder has none, and the title then reads just "Chats".
    val chatFolder = activeChatFolder.ifEmpty { projectDir?.path.orEmpty() }
    val chatBranch by produceState("", chatFolder) {
        value = if (chatFolder.isEmpty()) {
            ""
        } else {
            withContext(Dispatchers.IO) {
                runtime.worktreeGit().run(File(chatFolder), listOf("symbolic-ref", "-q", "--short", "HEAD")).let { r ->
                    if (r.ok) {
                        r.out.trim()
                    } else {
                        // Detached HEAD has no branch to name; the log says why the title reads "Chats" (2026-12-20).
                        runtime.note("chat", "no branch for $chatFolder (title reads Chats): ${r.err.ifBlank { r.out }.trim().take(200)}")
                        ""
                    }
                }
            }
        }
    }

    // v9.28 (owner): a GitHub project is ALWAYS on its project branch - the
    // moment it becomes the active project, the checkout is re-asserted.
    // v9.29 (owner): auto-push is GONE - the model pushes itself (the brief
    // teaches the $key URL form; device-proven via git-remote-https). The
    // app's job here is token ISOLATION instead: `key` may exist in the
    // server env only while a GITHUB project is active, so switching across
    // the GitHub/non-GitHub boundary restarts the server with the right env
    // (same restart the Settings token save already uses).
    LaunchedEffect(projectName) {
        // A GitHub error belongs to the project it happened in. Switching projects
        // clears the chat's sync line and the clone manager's error, so it can no
        // longer appear in another chat or on another project's create card.
        repoSyncError = ""
        githubClone.dismissError()
        githubClone.ensureProjectBranch(projectDir)
        if (projectName.isNotEmpty() && summary.ready) {
            val want = withContext(Dispatchers.IO) {
                // v9.41 (owner item 3): a GitHub project that is not cloned
                // yet is still a GitHub project - the token env must be wired
                // for the very first prompt, which is the one that CLONES.
                val isGit = ai.opencode.android.github.GitSync.isGithubProject(projectDir) ||
                    ai.opencode.android.github.GithubProjectMeta.has(context, projectName)
                // 2026-12-16 (owner): the GitHub rules are part of the system prompt (the environment brief), not a
                // file in the user's folder. Projects made by an earlier build lose the copy they got.
                if (isGit) projectDir?.let {
                    runCatching { ai.opencode.android.runtime.GithubWorkspaceNotes.retire(it) }
                }
                githubToken() != null && isGit
            }
            // A restart without the runtime wipe: the wipe raced a second restart and crashed the server on a new GitHub project.
            if (want != runtime.envHasGithubToken) runtime.restartForEnvChange()
        }
    }

    // Where the projects live, and the actions that can change it. The snapshot is
    // rebuilt from the platform on every entry to the Files screen, so a grant made
    // in system settings shows up here without the app having to be restarted.
    val storageController = remember { StorageController.get(context) }
    var storage by remember { mutableStateOf(storageController.snapshot()) }

    /**
     * Run one storage change off the main thread, then rebuild every singleton that
     * had resolved the old root. A mode change is followed by a full recomposition
     * ([Activity.recreate]): the repository, the memory store and the project list
     * all derive from the project root, and leaving stale instances behind is how
     * an app ends up showing one location while writing to another.
     */
    fun runStorageChange(action: () -> StorageController.ChangeResult) {
        scope.launch {
            val before = withContext(Dispatchers.IO) { storageController.snapshot() }
            val result = withContext(Dispatchers.IO) {
                runCatching { action() }.getOrElse { t ->
                    StorageController.ChangeResult(
                        ok = false,
                        messageKey = StorageController.MessageKey.FOLDER_UNUSABLE,
                        detail = t.message ?: t.javaClass.simpleName,
                    )
                }
            }
            RuntimePaths.refresh()
            ProjectStore.refresh()
            StorageController.refresh()
            AppContainer.refresh()
            storageMessage = storageMessageOf(context, result)
            val after = withContext(Dispatchers.IO) { StorageController.get(context).snapshot() }
            storage = after
            if (after.mode != before.mode || after.rootPath != before.rootPath) {
                (context as? Activity)?.recreate()
            } else {
                projects = withContext(Dispatchers.IO) { ProjectStore.get(context).projects() }
                // The projects list just changed under the same root (an import,
                // a move) - the per-project conversation lists must follow it
                // (v8 fix round, owner's issue 1).
                sessionsTick++
            }
        }
    }

    /**
     * v4 item 4, the single action: confirm the shown folder as the workspace.
     *
     * Order matters. The folder is probed by writing into it ([StorageChoice.isUsableRoot])
     * before anything is created; when the probe fails because the app lacks All files
     * access, the SAME action opens that system screen and remembers that a confirm is
     * waiting, so the user comes back to a project rather than to the same question.
     * Only after a successful probe is the first project created - and a chat opened
     * in it, which is what "lands in chat" means (the project is the folder, the chat
     * is an OpenCode session in it; no folder is created for the chat).
     */

    // All files access is granted in system settings, not by a dialog, so the app
    // sends the user there and re-checks when the screen comes back. v9.4 (owner's
    // bug 1): when the trip was triggered by a CUSTOM folder the app could not
    // write, the exact folder the user picked is retried on return instead of
    // bouncing them back to the same error.
    // v9.7 Sandbox: the loopback static preview servers. Owned here (the
    // screens stay pure functions of state); v9.37 (owner): ONE PER PROJECT -
    // opening another project never kills a running server ("it's fine for
    // the server from the previous project to remain running"), and a second
    // project naturally gets a DIFFERENT port because the first still holds
    // the preferred one. Stopped with the composition.
    val previewServers = remember {
        mutableStateMapOf<String, ai.opencode.android.preview.PreviewServer>()
    }
    // v9.37 (owner): "its server option should not be displayed in the new
    // project's interface." A port belongs to the project that was open when
    // it appeared (that is who started it); the mapping survives app
    // restarts and is forgotten when the port closes.
    val portOwners = remember { mutableStateMapOf<Int, String>() }
    fun persistPortOwners() {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val o = org.json.JSONObject()
                    portOwners.forEach { (p, n) -> o.put(p.toString(), n) }
                    context.getSharedPreferences("opencode", 0).edit()
                        .putString("preview_port_owner", o.toString()).apply()
                }
            }
        }
    }
    // v9.37: a non-empty url IS the state "this project has something to
    // show" - the old previewOpen flag became exactly that, so it is gone.
    var previewUrl by remember { mutableStateOf("") }
    // v9.14: the project whose page the PANE is actually showing - console
    // lines must land in THAT project's console.log, not in whichever
    // project happens to be selected when a late message arrives (the
    // FocusList run surfaced stale cross-project lines).
    var previewProjectDir by remember { mutableStateOf<File?>(null) }
    // v9.10: bumped on every serve.json write so the pane reloads fresh bytes
    // even when the url stays the same (the agent edited the page in place).
    var previewReload by remember { mutableStateOf(0L) }
    // v9.35: the preview lives in the CHAT now - a console under the TODO
    // panel plus a full-screen overlay fading over the conversation.
    // The phase machine: CLOSED -> OPENING -> OPEN -> CLOSING -> CLOSED,
    // each hop a finite 240ms fade window owned by the LaunchedEffect below.
    var previewPhase by remember {
        mutableStateOf(ai.opencode.android.ui.chat.PreviewState.CLOSED)
    }
    var previewPort by remember { mutableStateOf(0) }
    // v9.37 (owner): "show a message or indicator on the console to let the
    // user know that the project has been updated" - a label res id
    // ("Project updated" for a fresh hand-off/restarted server, "Reloaded"
    // for reconnects after an app restart) that arrives and leaves.
    var previewFlashRes by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        onDispose {
            previewServers.values.forEach { runCatching { it.stop() } }
            previewServers.clear()
        }
    }

    LaunchedEffect(previewPhase) {
        if (previewPhase == ai.opencode.android.ui.chat.PreviewState.OPENING) {
            // The overlay's fade tween runs 240ms; give it the window.
            kotlinx.coroutines.delay(300)
            previewPhase = ai.opencode.android.ui.chat.PreviewState.OPEN
        } else if (previewPhase == ai.opencode.android.ui.chat.PreviewState.CLOSING) {
            kotlinx.coroutines.delay(300)
            // v9.35.4 (owner): exit fades back to the LIVE console - the
            // server stays open; only the overlay closes. Tapping the bar
            // opens it again.
            previewPhase = ai.opencode.android.ui.chat.PreviewState.CLOSED
        }
    }

    // v9.37: a port's owner was persisted before this process started -
    // rehydrate the map so a restart neither forgets project ports nor
    // re-attributes an old project's server to whichever project opens.
    LaunchedEffect(Unit) {
        val raw = withContext(Dispatchers.IO) {
            runCatching {
                context.getSharedPreferences("opencode", 0).getString("preview_port_owner", "{}")
            }.getOrNull().orEmpty()
        }
        runCatching {
            val o = org.json.JSONObject(raw)
            for (k in o.keys()) portOwners[k.toInt()] = o.getString(k)
        }
    }

    /** v9.37 (owner): the console's acknowledgement - a label that arrives,
     * stays ~2.4s, and leaves. Finite by construction (one delayed reset). */
    fun flash(resId: Int) {
        previewFlashRes = resId
        scope.launch {
            kotlinx.coroutines.delay(2400)
            if (previewFlashRes == resId) previewFlashRes = 0
        }
    }

    /** v9.35: open the chat preview page - ONLY ever from a user tap
     *  (v9.37: a server starting never opens it; the console asks instead). */
    fun openChatPreview(url: String, port: Int, dir: File?) {
        previewUrl = url
        previewPort = port
        if (dir != null) previewProjectDir = dir
        previewPhase = if (previewPhase == ai.opencode.android.ui.chat.PreviewState.CLOSED) {
            ai.opencode.android.ui.chat.PreviewState.OPENING
        } else {
            ai.opencode.android.ui.chat.PreviewState.OPEN
        }
        route = ROUTE_CHAT
    }

    /**
     * v9.37 (owner): a project got something to show - light the console,
     * reload an open pane, but NEVER grab the screen. The user's tap on
     * "See What You've Made" decides when the page appears.
     */
    fun setPreviewTarget(url: String, port: Int, dir: File?, stamp: Long, flashRes: Int) {
        previewUrl = url
        previewPort = port
        if (dir != null) previewProjectDir = dir
        previewReload = stamp
        if (flashRes != 0) flash(flashRes)
    }

    /** v9.35.4: the same sequence in reverse - the overlay fades back into
     *  the console bar; the preview session itself stays live. */
    fun closeChatPreview() {
        if (previewPhase == ai.opencode.android.ui.chat.PreviewState.OPEN ||
            previewPhase == ai.opencode.android.ui.chat.PreviewState.OPENING
        ) {
            previewPhase = ai.opencode.android.ui.chat.PreviewState.CLOSING
        }
    }

    /**
     * Start (or reuse) the loopback server for [dir] off the main thread.
     * v9.12: extracted from openPreviewFor so the headless capture engine can
     * get a server WITHOUT flipping any preview UI state. Returns null when
     * the server could not start. v9.37: one server per directory - opening
     * another project never stops this one, and a fresh project's server
     * lands on a different port by itself (the preferred one is taken).
     */
    suspend fun ensureServerFor(dir: File): ai.opencode.android.preview.PreviewServer? {
        val key = dir.absolutePath
        val existing = previewServers[key]
        val server = withContext(Dispatchers.IO) {
            if (existing != null && existing.running) {
                existing
            } else {
                runCatching { existing?.stop() }
                ai.opencode.android.preview.PreviewServer(dir).also { fresh ->
                    runCatching { fresh.start() }
                }
            }
        }
        return if (server.running) {
            previewServers[key] = server
            server
        } else {
            previewServers.remove(key)
            null
        }
    }

    /**
     * v9.37: resolve what a project's serve.json points at: a declared port
     * is the agent's own server; without one, the app serves the project
     * statically. Returns null when the static server could not start.
     */
    suspend fun previewTargetFor(
        dir: File,
        declaredPort: Int,
        cleanPath: String,
    ): Pair<String, Int>? {
        return if (declaredPort in 1..65535) {
            "http://127.0.0.1:$declaredPort$cleanPath" to declaredPort
        } else {
            val server = ensureServerFor(dir) ?: return null
            "http://127.0.0.1:${server.port}$cleanPath" to server.port
        }
    }

    /**
     * v9.38 (owner): "The server should also support being stopped - both
     * when the project is finished and whenever the agent decides to shut it
     * down." Stops THIS project's in-process static server and, when the
     * console was showing it, clears the bar and frees the port ownership.
     * A declared external port is the agent's own process: the app never
     * kills it (its livePorts watcher notices when it closes) - here the
     * project simply stops following it.
     */
    suspend fun stopProjectPreview(dir: File?) {
        if (dir != null) {
            val srv = previewServers.remove(dir.absolutePath)
            withContext(Dispatchers.IO) { runCatching { srv?.stop() } }
        }
        val aboutThisProject = dir == null ||
            previewProjectDir?.absolutePath == dir.absolutePath || previewUrl.isEmpty()
        if (aboutThisProject) {
            if (previewPort > 0 && portOwners[previewPort] == projectName) {
                portOwners.remove(previewPort)
                persistPortOwners()
            }
            previewUrl = ""
            previewPort = 0
            previewProjectDir = null
            if (previewPhase != ai.opencode.android.ui.chat.PreviewState.CLOSED) {
                previewPhase = ai.opencode.android.ui.chat.PreviewState.CLOSED
            }
        }
    }

    // .preview/capture.json {"name": "02-after-login-fix", "path": "/x.html",
    // "port": 8080} and the app loads that page in an OFF-SCREEN WebView at
    // device size - no pane needs to be open, no tab needs to be visible -
    // then files the settled frame in the project-root screenshots/ folder
    // (v9.13, owner: next to the project's other files, not hidden in
    // .preview) and refreshes latest.png. Omitted port = the app's own
    // static server. Same mtime gating as serve.json: stale markers inert.
    val headlessCapture = remember { ai.opencode.android.preview.HeadlessCapture(context) }
    LaunchedEffect(projectDir) {
        val dir = projectDir ?: return@LaunchedEffect
        val marker = File(dir, ".preview/capture.json")
        var handled = withContext(Dispatchers.IO) { if (marker.exists()) marker.lastModified() else 0L }
        while (true) {
            kotlinx.coroutines.delay(1500)
            val stamp = withContext(Dispatchers.IO) { if (marker.exists()) marker.lastModified() else 0L }
            if (stamp > handled) {
                handled = stamp
                val declared = withContext(Dispatchers.IO) {
                    runCatching { org.json.JSONObject(marker.readText()) }.getOrNull()
                }
                val name = (declared?.optString("name").orEmpty()).ifEmpty { "shot" }
                val declaredPort = declared?.optInt("port", 0) ?: 0
                val requested = (declared?.optString("path", "/") ?: "/").ifEmpty { "/" }
                val cleanPath = if (requested.startsWith("/")) requested else "/$requested"
                val url = if (declaredPort in 1..65535) {
                    "http://127.0.0.1:$declaredPort$cleanPath"
                } else {
                    val server = ensureServerFor(dir) ?: continue
                    "http://127.0.0.1:${server.port}$cleanPath"
                }
                val metrics = context.resources.displayMetrics
                headlessCapture.capture(url, metrics.widthPixels, metrics.heightPixels) { bitmap, reason, probeRaw ->
                    scope.launch {
                        val resultLine = withContext(Dispatchers.IO) {
                            runCatching {
                                if (bitmap != null) {
                                    val preview = File(dir, ".preview")
                                    preview.mkdirs()
                                    val shot = ai.opencode.android.preview.ShotStore.nextFile(dir, name)
                                    shot.outputStream().use { out ->
                                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, out)
                                    }
                                    File(preview, "latest.png").outputStream().use { out ->
                                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, out)
                                    }
                                    // v9.36 (owner): the agent's cheap loop -
                                    // the small JPEG it may read, the text
                                    // report it should read FIRST, and the
                                    // frame hash that catches "my edit did
                                    // not reach the render" before another
                                    // screenshot is ever burned.
                                    ai.opencode.android.preview.ShotStore.writeAgentJpeg(bitmap, preview)
                                    val sig = ai.opencode.android.preview.ShotStore.frameSig(bitmap)
                                    val sigFile = File(preview, "frame.sig")
                                    val frame = when {
                                        !sigFile.isFile -> "first"
                                        runCatching { sigFile.readText().trim() }.getOrNull() == sig -> "unchanged-vs-prev"
                                        else -> "changed"
                                    }
                                    runCatching { sigFile.writeText(sig + "\n") }
                                    if (probeRaw != null) {
                                        runCatching { File(preview, ai.opencode.android.preview.RenderProbe.REPORT_FILE).writeText(probeRaw + "\n") }
                                    }
                                    val seq = shot.name.take(3).toIntOrNull() ?: 0
                                    val budget = if (seq > 8) {
                                        "\nBUDGET shot #$seq this project: every image read rides on ALL later steps - verify with the REPORT line and report.json; read .preview/${ai.opencode.android.preview.ShotStore.AGENT_VIEW} at most once per fix round, never a PNG."
                                    } else {
                                        ""
                                    }
                                    "CAPTURE saved ${ai.opencode.android.preview.ShotStore.SHOTS_DIR}/${shot.name} (${bitmap.width}x${bitmap.height}) view=${ai.opencode.android.preview.ShotStore.AGENT_VIEW} url=$url\n" +
                                        ai.opencode.android.preview.RenderProbe.digest(probeRaw, frame) + budget
                                } else {
                                    "CAPTURE FAILED name=$name url=$url reason=$reason"
                                }
                            }.getOrElse { e -> "CAPTURE FAILED name=$name url=$url reason=save-error:${e.message}" }
                        }
                        // v9.14: the capture pipeline must never be a silent
                        // no-op again - every outcome lands in console.log.
                        withContext(Dispatchers.IO) {
                            runCatching {
                                val folder = File(dir, ".preview")
                                folder.mkdirs()
                                val log = File(folder, "console.log")
                                if (log.length() > 64_000) log.writeText("")
                                log.appendText(resultLine + "\n")
                            }
                        }
                    }
                }
            }
        }
    }

    // Intent-to-tests (agent.md 11, first slice): the agent's acceptance sheet
    // .acceptance/criteria.json is checked for shape and counts, and the verdict
    // goes to .acceptance/report.txt. The app does not run the checks. The file is
    // re-read every tick and compared by text (not by mtime, which shared storage
    // may round to seconds), so a partial write is picked up by the next tick.
    LaunchedEffect(projectDir) {
        val dir = projectDir ?: return@LaunchedEffect
        val sheet = File(dir, "${ai.opencode.android.task.AcceptanceCheck.DIR}/${ai.opencode.android.task.AcceptanceCheck.SHEET_FILE}")
        var lastText = ""
        while (true) {
            kotlinx.coroutines.delay(1500)
            val text = withContext(Dispatchers.IO) {
                runCatching { if (sheet.isFile) sheet.readText() else "" }.getOrDefault("")
            }
            if (text.isEmpty() || text == lastText) continue
            lastText = text
            withContext(Dispatchers.IO) {
                runCatching {
                    val report = ai.opencode.android.task.AcceptanceCheck.report(ai.opencode.android.task.AcceptanceCheck.parse(text))
                    val out = File(dir, ai.opencode.android.task.AcceptanceCheck.DIR).apply { mkdirs() }
                    File(out, ai.opencode.android.task.AcceptanceCheck.REPORT_FILE).writeText(report)
                }
            }
        }
    }

    // Background engineering (agent.md 12, first slice): each .tasks/<name>.json
    // runs one at a time in its own session of the open project, with a time limit
    // and a completion file, and the verdict goes to .tasks/<name>.result.txt. It
    // runs while the app is open; closing the app stops the watch, and the server
    // turn it started ends at its own pace.
    LaunchedEffect(projectDir, repository) {
        val dir = projectDir ?: return@LaunchedEffect
        val api = repository.api
        val port = object : ai.opencode.android.task.BackgroundTask.Port {
            override fun createSession(title: String): String = api.createSession(title).id
            override fun prompt(sessionID: String, text: String) {
                // Same model as chat: a null model is refused (ZenPolicy), so the port must pass one.
                api.promptAsync(sessionID, text, repository.state.value.model)
            }
            // Checked before any session exists: no model means no session, and a clear reason on the result.
            override fun blocker(): String? {
                val model = repository.state.value.model
                return if (model == null || ai.opencode.android.client.ZenPolicy.hidden(model.providerID)) {
                    "No model is selected. Pick a model in the chat, then run the task again."
                } else {
                    null
                }
            }
            override fun busy(sessionID: String): Boolean = api.sessionStatus()[sessionID]?.busy == true
            override fun abort(sessionID: String) {
                api.abortSession(sessionID)
            }
            override fun lastReply(sessionID: String): String =
                api.messages(sessionID).lastOrNull { it.role == "assistant" }
                    ?.parts?.filter { it.optString("type") == "text" }
                    ?.joinToString("") { it.optString("text") }
                    .orEmpty()
        }
        while (true) {
            kotlinx.coroutines.delay(3000)
            val file = withContext(Dispatchers.IO) { ai.opencode.android.task.BackgroundTask.pending(dir) }
            if (file == null) {
                ai.opencode.android.task.BackgroundTaskHub.setQueued(null)
                continue
            }
            val queuedName = file.name.removeSuffix(".json")
            // Cancelled while still waiting: write the result so it is never picked up. The spec file is kept.
            if (ai.opencode.android.task.BackgroundTaskHub.consumeCancelled(queuedName)) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        ai.opencode.android.task.BackgroundTask.resultFile(dir, queuedName)
                            .writeText(ai.opencode.android.task.BackgroundTask.cancelledBeforeStart(queuedName))
                    }
                }
                ai.opencode.android.task.BackgroundTaskHub.setQueued(null)
                continue
            }
            if (!summary.ready) {
                ai.opencode.android.task.BackgroundTaskHub.setQueued(queuedName)
                continue
            }
            ai.opencode.android.task.BackgroundTaskHub.setQueued(null)
            val name = file.name.removeSuffix(".json")
            val report = withContext(Dispatchers.IO) {
                runCatching {
                    when (val parsed = ai.opencode.android.task.BackgroundTask.parse(name, file.readText())) {
                        is ai.opencode.android.task.BackgroundTask.Parsed.Invalid ->
                            ai.opencode.android.task.BackgroundTask.invalidReport(name, parsed.reason)
                        is ai.opencode.android.task.BackgroundTask.Parsed.Ok -> {
                            val spec = parsed.spec
                            val control = ai.opencode.android.task.BackgroundTaskHub.begin(spec.name)
                            val finished = ai.opencode.android.task.BackgroundTask.run(
                                spec,
                                port,
                                doneExists = { ai.opencode.android.task.BackgroundTask.doneFileReady(dir, spec) },
                                control = control,
                            )
                            ai.opencode.android.task.BackgroundTask.report(spec, finished)
                        }
                    }
                }.getOrElse {
                    ai.opencode.android.task.BackgroundTaskHub.failCurrent()
                    "TASK $name FAILED: ${it.message}\n"
                }
            }
            withContext(Dispatchers.IO) {
                runCatching { ai.opencode.android.task.BackgroundTask.resultFile(dir, name).writeText(report) }
            }
        }
    }

    // Background-task notification follows the current task (post, update, clear). It lives as long as the UI.
    val taskContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        ai.opencode.android.task.BackgroundTaskHub.publishNotices(taskContext)
    }

    // v9.9 (owner): the app WATCHES the loopback - a connect-probe of ~15
    // ports every 2.5s is microseconds of kernel work (Android denies
    // /proc/net/tcp, so probing is the honest way to know). v9.37 (owner):
    // a server appearing NEVER opens the preview - "the app shouldn't
    // automatically open the preview when a server starts." It is instead
    // attributed to the project that was open when it appeared (persisted, so
    // other projects' consoles never list it), and the console asks.
    var livePorts by remember { mutableStateOf(listOf<Int>()) }
    LaunchedEffect(Unit) {
        val scanner = ai.opencode.android.preview.PortScanner()
        var seen: Set<Int>? = null
        while (true) {
            livePorts = withContext(Dispatchers.IO) { scanner.scan() }
            val current = livePorts.toSet()
            val before = seen
            val project = projectName
            if (before == null) {
                // App (re)start: a server still up from before reconnects the
                // console of ITS project only, with the "Reloaded" nod.
                // A live target the serve.json watcher already armed is kept
                // (it carries the PATH the port scan cannot know).
                if (project.isNotEmpty()) {
                    val mine = current.filter { portOwners[it] == project }.sorted()
                    if (mine.isNotEmpty()) {
                        if (previewUrl.isEmpty() || previewPort !in current) {
                            val target = mine.first()
                            setPreviewTarget(
                                "http://127.0.0.1:$target/",
                                target,
                                null,
                                System.currentTimeMillis(),
                                R.string.sandbox_console_reloaded,
                            )
                        } else {
                            flash(R.string.sandbox_console_reloaded)
                        }
                    }
                }
            } else {
                val fresh = current - before
                if (fresh.isNotEmpty()) {
                    // The project that is open when a port APPEARS is the one
                    // whose agent started the server - that is the ownership
                    // signal, and the answer to "a new project should open its
                    // server on a different port": 8080 was taken by the old
                    // project, so a model following its brief lands on the
                    // next free one, and the brief says to record it in
                    // serve.json.
                    if (project.isNotEmpty()) {
                        fresh.forEach { portOwners[it] = project }
                        persistPortOwners()
                        // v9.38 (owner): "a foreign live port must never be
                        // this project's target" - a target is only kept if
                        // it is live AND owned by THIS project; otherwise the
                        // project's freshest port takes it (this is also what
                        // re-points the bar after the user switches back).
                        val targetMineAndLive = previewUrl.isNotEmpty() &&
                            previewPort in current && portOwners[previewPort] == project
                        if (!targetMineAndLive && previewUrl.isNotEmpty() && previewPort in fresh) {
                            // Same port came back (restart) - an open pane
                            // reloads; a closed one just lights the bar.
                            setPreviewTarget(
                                previewUrl, previewPort, null,
                                System.currentTimeMillis(),
                                R.string.sandbox_console_updated,
                            )
                        } else if (!targetMineAndLive) {
                            val firstPort = fresh.min()
                            setPreviewTarget(
                                "http://127.0.0.1:$firstPort/",
                                firstPort,
                                null,
                                System.currentTimeMillis(),
                                R.string.sandbox_console_updated,
                            )
                        } else {
                            flash(R.string.sandbox_console_updated)
                        }
                    }
                }
                val gone = before - current
                if (gone.isNotEmpty()) {
                    // A closed port is unowned again - the next project to
                    // see it appear owns it.
                    gone.forEach { portOwners.remove(it) }
                    persistPortOwners()
                }
            }
            seen = current
            kotlinx.coroutines.delay(2500)
        }
    }

    // v9.8/v9.9: the AGENT'S hand-off. Writing .preview/serve.json into the
    // project is how it says "there is something to look at":
    //   {"port": 8080, "path": "/"} -> preview the agent's OWN server (any port)
    //   {"path": "/index.html"}     -> the app serves the project statically
    // v9.37 (owner): a write never opens the page - it updates the console
    // target, reloads an OPEN pane with fresh bytes, and flashes "Project
    // updated" so the user knows the model moved something. An EXISTING
    // marker still arms the console when the project opens (quietly, no
    // flash), so the bar survives app restarts.
    LaunchedEffect(projectDir) {
        val dir = projectDir
        // v9.38 (owner): "when I switched to the second project, the previous
        // server was still displayed... nothing related to the server should
        // be displayed in a new chat." A preview target belongs to exactly one
        // project; crossing the boundary clears it first, so bar, door and
        // overlay - all driven by this one state - show NOTHING of the old
        // project and nothing that was never this project's.
        if (previewUrl.isNotEmpty() && previewProjectDir?.absolutePath != dir?.absolutePath) {
            previewUrl = ""
            previewPort = 0
            previewProjectDir = null
            if (previewPhase != ai.opencode.android.ui.chat.PreviewState.CLOSED) {
                previewPhase = ai.opencode.android.ui.chat.PreviewState.CLOSED
            }
        }
        if (dir == null) return@LaunchedEffect
        val marker = File(dir, ".preview/serve.json")
        var handled = withContext(Dispatchers.IO) { if (marker.exists()) marker.lastModified() else 0L }
        if (handled > 0L) {
            val declared = withContext(Dispatchers.IO) {
                runCatching { org.json.JSONObject(marker.readText()) }.getOrNull()
            }
            val p = declared?.optInt("port", 0) ?: 0
            val r = (declared?.optString("path", "/") ?: "/").ifEmpty { "/" }
            val clean = if (r.startsWith("/")) r else "/$r"
            // v9.38 (owner's "No such file or directory" after an app
            // restart): the START-UP arm has to be believed before the bar
            // offers it - a marker outlives the server it described, and the
            // static fallback may point at a path that is not at the project
            // root at all. A declared port must actually answer; a static
            // path must actually exist. A lie at start-up stays dark and
            // quiet - any NEW hand-off re-arms the console as before.
            if (declared?.optBoolean("stop", false) != true) {
                val live = p !in 1..65535 || withContext(Dispatchers.IO) {
                    runCatching { ai.opencode.android.preview.PortScanner().scan().contains(p) }
                        .getOrDefault(true)
                }
                val existsAtRoot = p in 1..65535 || withContext(Dispatchers.IO) {
                    runCatching { File(dir, clean.substringBefore('?').removePrefix("/")).exists() }
                        .getOrDefault(true)
                }
                if (live && existsAtRoot) {
                    // previewTargetFor covers both kinds: a declared port (the
                    // agent's server, wherever it runs) or the app's own static
                    // server for the project - started quietly, never opened.
                    previewTargetFor(dir, p, clean)?.let { (u, port) ->
                        setPreviewTarget(u, port, dir, handled, 0)
                    }
                }
            }
        }
        // v9.38 (owner): returning to a project whose OWNED port is still
        // live re-arms the bar without needing a fresh write (the switch away
        // just cleared it) - quietly, and only while nothing claimed it.
        if (previewUrl.isEmpty() && projectName.isNotEmpty()) {
            val mineNow = livePorts.filter { portOwners[it] == projectName }.minOrNull()
            if (mineNow != null) {
                setPreviewTarget(
                    "http://127.0.0.1:$mineNow/",
                    mineNow,
                    dir,
                    System.currentTimeMillis(),
                    0,
                )
            }
        }
        // v11 (owner): the agent wrote a page (index.html) but did not hand off with
        // serve.json, so the console stayed dark. A new or changed index.html now lights
        // the console with the app's own static server - the same as a hand-off. It still
        // never opens the page by itself, and it never takes over a project whose
        // serve.json declares its own running server (a dev server's index.html is source).
        val indexFile = File(dir, "index.html")
        var lastIndexStamp = withContext(Dispatchers.IO) { if (indexFile.exists()) indexFile.lastModified() else 0L }
        while (true) {
            kotlinx.coroutines.delay(1500)
            val indexStamp = withContext(Dispatchers.IO) { if (indexFile.exists()) indexFile.lastModified() else 0L }
            if (indexStamp > lastIndexStamp) {
                lastIndexStamp = indexStamp
                val markerStamp = withContext(Dispatchers.IO) { if (marker.exists()) marker.lastModified() else 0L }
                val declaredPort = withContext(Dispatchers.IO) {
                    runCatching { org.json.JSONObject(marker.readText()).optInt("port", 0) }.getOrDefault(0)
                }
                // The agent's own serve.json hand-off for this same write wins.
                if (markerStamp < indexStamp && declaredPort !in 1..65535) {
                    previewTargetFor(dir, 0, "/")?.let { (u, port) ->
                        setPreviewTarget(u, port, dir, indexStamp, R.string.sandbox_console_updated)
                    }
                }
            }
            val stamp = withContext(Dispatchers.IO) { if (marker.exists()) marker.lastModified() else 0L }
            if (stamp > handled) {
                handled = stamp
                val declared = withContext(Dispatchers.IO) {
                    runCatching { org.json.JSONObject(marker.readText()) }.getOrNull()
                }
                // v9.38 (owner): {"stop": true} in serve.json is the agent's
                // shutdown request for the APP's server of this project
                // (killing a server it started itself stays its own bash
                // business). Quiet by design - the bar simply goes dark.
                if (declared?.optBoolean("stop", false) == true) {
                    stopProjectPreview(dir)
                    continue
                }
                val declaredPort = declared?.optInt("port", 0) ?: 0
                val requested = (declared?.optString("path", "/") ?: "/").ifEmpty { "/" }
                val cleanPath = if (requested.startsWith("/")) requested else "/$requested"
                // v9.37: whoever DECLARES a port in their serve.json owns it
                // for the console filter - the declaration is stronger than
                // the appear-time heuristic (a server hand-over between
                // projects is then honest, and late attribution can't strand
                // the row).
                if (declaredPort in 1..65535 && projectName.isNotEmpty()) {
                    portOwners[declaredPort] = projectName
                    persistPortOwners()
                }
                val target = previewTargetFor(dir, declaredPort, cleanPath)
                if (target != null) {
                    setPreviewTarget(
                        target.first, target.second, dir, stamp,
                        if (previewPhase == ai.opencode.android.ui.chat.PreviewState.OPEN ||
                            previewPhase == ai.opencode.android.ui.chat.PreviewState.OPENING
                        ) {
                            0 // the pane is on screen and reloading - no flash
                        } else {
                            R.string.sandbox_console_updated
                        },
                    )
                }
            }
        }
    }

    var pendingChosenTree by remember { mutableStateOf<android.net.Uri?>(null) }
    val allFilesAccessLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (pendingDocumentsPicker) {
            // 2026-11-20 (owner, item 6): back from the grant screen - open the folder picker at Documents.
            pendingDocumentsPicker = false
            openDocumentsPicker = true
            return@rememberLauncherForActivityResult
        }
        val pendingTree = pendingChosenTree
        pendingChosenTree = null
        if (pendingTree != null && StorageChoice.hasAllFilesAccess()) {
            runStorageChange { storageController.useChosenFolder(pendingTree) }
        } else {
            runStorageChange { storageController.activateAllFilesAccess() }
        }
    }

    // The system folder picker, for a project root the user chooses themselves.
    // Folders that cannot be handed to a POSIX runtime (SD card, cloud provider) are
    // refused with the reason - see StorageChoice.realPathOf.
    //
    // v9.4 (owner's bug 1): "cannot write here" used to be a dead end when the real
    // cause was the missing All files access grant - the folder was fine, the app
    // just was not allowed into shared storage yet. Now that exact case explains
    // itself and walks the user to the system switch, then connects the folder
    // they picked when they come back with the grant.
    val chosenFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                val dir = withContext(Dispatchers.IO) { StorageChoice.realPathOf(uri) }
                val writable = dir != null && withContext(Dispatchers.IO) { StorageChoice.isUsableRoot(dir) }
                val grant = StorageChoice.allFilesAccessIntent(context)
                if (dir != null && !writable && grant != null && !StorageChoice.hasAllFilesAccess()) {
                    val text = context.getString(
                        R.string.onboarding_workspace_grant_for_folder,
                        dir.absolutePath,
                    )
                    onboardingMessage = text
                    storageMessage = text
                    pendingChosenTree = uri
                    allFilesAccessLauncher.launch(grant)
                } else {
                    runStorageChange { storageController.useChosenFolder(uri) }
                }
            }
        }
    }

    // Opens the folder picker at the shared Documents folder (the owner's "navigate to Documents").
    // Falls back to the picker's own start when the document URI cannot be built.
    LaunchedEffect(openDocumentsPicker) {
        if (openDocumentsPicker) {
            openDocumentsPicker = false
            chosenFolderPicker.launch(documentsStartUri())
        }
    }

    // [nextRoute]: where a confirmed workspace goes. The first run sends it to the provider
    // step; every other caller still lands on Projects.
    fun confirmWorkspace(nextRoute: String = ROUTE_PROJECTS) {
        scope.launch {
            val root = withContext(Dispatchers.IO) { RuntimePaths.get(context).workspaces }
            val usable = withContext(Dispatchers.IO) { StorageChoice.isUsableRoot(root) }
            if (!usable) {
                val intent = StorageChoice.allFilesAccessIntent(context)
                if (intent != null && !grantLaunched) {
                    grantLaunched = true
                    pendingOnboarding = true
                    onboardingMessage = context.getString(
                        R.string.onboarding_workspace_needs_access,
                        root.absolutePath,
                    )
                    allFilesAccessLauncher.launch(intent)
                } else {
                    pendingOnboarding = false
                    onboardingMessage = context.getString(
                        R.string.onboarding_workspace_unusable,
                        root.absolutePath,
                    )
                }
                return@launch
            }
            val created = withContext(Dispatchers.IO) { store.create(ProjectStore.FIRST_PROJECT_NAME) }
            runtime.restartServerIfIdle()
            StorageChoice.markWorkspaceConfirmed(context)
            workspaceConfirmed = true
            projectName = created.name
            projects = store.projects()
            pendingOnboarding = false
            onboardingMessage = ""
            // v6: the projects page is the post-setup surface - the new first
            // project is there, expanded, with the first chat already on the
            // server (tapping its session enters the conversation).
            expandedProject = created.name
            route = nextRoute
            // 2026-11-21: the intro's Next does not wait for the runtime, so the first chat is
            // created only when the server is up. A failure here would show as an error on the
            // next screen; Projects creates a session on demand anyway.
            if (summary.ready) repository.newSession(null)
        }
    }

    // 2026-11-20 (owner, item 6): Next on the first screen. Default Workspace moves the workspace
    // to the app root first; Selected Folder needs a folder that was actually chosen.
    fun onboardingNext() {
        scope.launch {
            if (workspaceChoice == WorkspaceChoice.DEFAULT) {
                val appRoot = withContext(Dispatchers.IO) {
                    val paths = RuntimePaths.get(context)
                    paths.externalWorkspaces ?: paths.internalWorkspaces
                }
                val result = withContext(Dispatchers.IO) {
                    runCatching { storageController.switchTo(appRoot) }.getOrElse { t ->
                        StorageController.ChangeResult(
                            ok = false,
                            messageKey = StorageController.MessageKey.FOLDER_UNUSABLE,
                            detail = t.message ?: t.javaClass.simpleName,
                        )
                    }
                }
                if (!result.ok) {
                    onboardingMessage = storageMessageOf(context, result)
                    return@launch
                }
                val before = storage
                withContext(Dispatchers.IO) {
                    RuntimePaths.refresh()
                    ProjectStore.refresh()
                    StorageController.refresh()
                    AppContainer.refresh()
                }
                storage = withContext(Dispatchers.IO) { StorageController.get(context).snapshot() }
                storageMessage = storageMessageOf(context, result)
                if (storage.rootPath != before.rootPath || storage.mode != before.mode) {
                    // Same as every root change: the Activity restarts so the runtime uses the
                    // new root. The route and the choice are saved; the effect above finishes
                    // the confirm (and lands on the provider step) after the restart.
                    pendingOnboarding = true
                    (context as? Activity)?.recreate()
                } else {
                    confirmWorkspace(ROUTE_ONBOARDING_PERMISSION)
                }
            } else if (workspaceChoice == WorkspaceChoice.SELECTED) {
                if (!storage.hasChosenFolder) {
                    onboardingMessage = context.getString(R.string.onboarding_selected_needs_folder)
                    return@launch
                }
                confirmWorkspace(ROUTE_ONBOARDING_PERMISSION)
            }
        }
    }

    // SAF: save one file out of the viewer. Whole-project export went away in v4
    // together with the storage screen it lived on - the live project folder is a
    // normal, file-manager-visible folder since v3, so "export a copy" was a second
    // way to reach files the user can already reach, and it was the button that made
    // the storage panel look like a settings screen. Single-file "Save a copy"
    // stays: it is how a binary file the viewer refuses to render gets opened
    // elsewhere.
    var saveCopyTarget by remember { mutableStateOf<File?>(null) }
    val saveCopyPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val source = saveCopyTarget
        saveCopyTarget = null
        if (uri != null && source != null && projectDir != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { SafProjectTransfer(context, container.workspacesRoot()).saveFileCopy(source, uri) }
                }
                result.onSuccess { bytes ->
                    // v4: the panel this label used to feed is gone with the copy/export
                    // controls; the singular "Save a copy" outcome is reported through the
                    // same storage channel the file screen already shows.
                    filesError = ""
                    storageMessage = context.resources.getQuantityString(R.plurals.files_save_copy_done, bytes.toInt(), source.name, bytes)
                }.onFailure { t ->
                    filesError = context.getString(R.string.files_save_copy_failed, t.message ?: t.javaClass.simpleName)
                }
            }
        }
    }
    // Option 1 (owner, 2026-12-16): the end of every turn is a save point. The save before a prompt alone left the last
    // edit out of the branch list until another prompt was sent.
    var turnWasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.busy) {
        if (uiState.busy) {
            turnWasBusy = true
        } else if (turnWasBusy) {
            turnWasBusy = false
            withContext(Dispatchers.IO) { saveChangesLocally(projectDir, projectName, "turn end") }
        }
    }
    // The Sandbox shows the folder of the active chat: its branch's worktree, or the main checkout. Owner: "the
    // Sandbox path should follow the active branch's worktree path".
    val sandboxRoot: File? = remember(activeChatFolder, projectDir) {
        if (activeChatFolder.isEmpty()) projectDir else File(activeChatFolder)
    }

    fun loadFiles(relPath: String) {
        filesLoading = true
        filesError = ""
        // v9.40 (owner, up-navigation "teleports, second tap works"): the
        // displayed path follows the REQUEST immediately (what the user tapped
        // is what the next tap computes from) and rolls back only on a genuine
        // failure. v9.41 (owner items 5+14): the listing itself no longer goes
        // THROUGH THE SERVER at all. The old path made a directory read wait
        // on the agent's HTTP port - "Failed to connect to /127.0.0.1:4111"
        // as a red error, late listings on slow boots, up-navigation reading as
        // broken - for what is a single local syscall. The Files page is disk,
        // and it is fast now, and the agent's state cannot make it fail.
        val shownPath = filesPath
        filesPath = relPath
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val root = sandboxRoot ?: error("no project open")
                    val dir = if (relPath.isEmpty()) root else File(root, relPath)
                    val rootCanon = root.canonicalPath
                    val canon = dir.canonicalPath
                    require(canon == rootCanon || canon.startsWith(rootCanon + File.separator)) {
                        "outside the project"
                    }
                    if (!dir.isDirectory) emptyList()
                    else (dir.listFiles()?.asSequence() ?: emptySequence())
                        // v9.41 (owner item 4): the machinery stays invisible -
                        // dot-entries (.git, .opencode, caches) and the
                        // app-maintained root AGENTS.md are not user files.
                        .filter { f -> !HiddenFromUser.isListingHidden(f.name) }
                        .map { f ->
                            val isDir = f.isDirectory
                            FileNode(
                                name = f.name,
                                path = if (relPath.isEmpty()) f.name else "$relPath/${f.name}",
                                isDirectory = isDir,
                                bytes = if (isDir) -1L else f.length(),
                                modifiedMs = f.lastModified(),
                            )
                        }
                        .sortedWith(
                            compareByDescending<FileNode> { it.isDirectory }
                                .thenBy { it.name.lowercase() },
                        )
                        .toList()
                }
            }
            result.onSuccess { nodes ->
                filesNodes = nodes
                filesPath = relPath
            }.onFailure { t ->
                filesPath = shownPath
                filesError = context.getString(R.string.files_load_failed, t.message ?: t.javaClass.simpleName)
            }
            filesLoading = false
        }
    }

    // A different folder for the Sandbox (another worktree, or back to the main checkout) opens at its root.
    LaunchedEffect(sandboxRoot?.absolutePath) {
        if (sandboxRoot == null) return@LaunchedEffect
        filesPath = ""
        loadFiles("")
    }

    fun openProjectFile(relPath: String) {
        // v9.41 (owner items 5+14): direct disk read, same reasoning as the
        // listing - a file preview must never depend on the agent's port.
        if (sandboxRoot == null) return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(sandboxRoot, relPath)
                    if (!f.isFile) error("not a file")
                    val cap = FILE_VIEW_LIMIT.toLong() * 4L
                    val bytes = f.inputStream().use { ins ->
                        ins.readNBytes(if (f.length() > cap) cap.toInt() else Integer.MAX_VALUE)
                    }
                    Triple(f, bytes, f.length() > bytes.size.toLong())
                }
            }
            result.onSuccess { (f, bytes, truncated) ->
                val binary = bytes.any { it == 0.toByte() }
                val shown = String(bytes, Charsets.UTF_8)
                openFile = OpenFile(
                    path = relPath,
                    name = relPath.substringAfterLast('/'),
                    text = if (binary) "" else shown,
                    bytes = f.length(),
                    binary = binary,
                    truncated = truncated,
                )
            }.onFailure { t ->
                filesError = context.getString(R.string.files_load_failed, t.message ?: t.javaClass.simpleName)
            }
        }
    }

    val stageAttach: (android.net.Uri) -> Unit = { uri ->
        scope.launch {
            val staged = withContext(Dispatchers.IO) { AttachmentStager.stage(context, uri) }
            if (staged != null) repository.attach(staged)
        }
    }
    // 2026-11-29 (owner): shared items go into the prompt by themselves. Text joins the draft and
    // files are staged like the attach menu does; the payload is taken once.
    val sharedPayload by ShareIntake.pending.collectAsState()
    LaunchedEffect(sharedPayload) {
        val payload = ShareIntake.take() ?: return@LaunchedEffect
        if (payload.text.isNotBlank()) {
            val current = repository.state.value.draft
            repository.setDraft(if (current.isBlank()) payload.text else current + "\n" + payload.text)
        }
        payload.uris.forEach { stageAttach(it) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) stageAttach(uri)
    }
    // v9.41 (owner item 16): the `+` menu's other two doors. Pictures opens a
    // MIME-filtered document picker (images only). Camera captures to a real
    // JPEG in the app's own files dir through the EXISTING FileProvider
    // (files-path covers it: no new permission, no new provider entry) and
    // stages the result through the same AttachmentStager the picker uses.
    val picturesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) stageAttach(uri)
    }
    var pendingCaptureUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    val cameraCapture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCaptureUri
        val file = pendingCaptureFile
        pendingCaptureUri = null
        if (ok && uri != null && file != null && file.isFile && file.length() > 0L) {
            stageAttach(uri)
        }
        runCatching { file?.delete() }
    }
    fun launchCameraCapture() {
        val dir = File(context.filesDir, "captures").apply { mkdirs() }
        val file = File(dir, "capture-${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file,
            )
        }.getOrNull()
        if (uri == null) {
            storageMessage = context.getString(R.string.chat_camera_unavailable)
        } else {
            pendingCaptureUri = uri
            pendingCaptureFile = file
            cameraCapture.launch(uri)
        }
    }

    // Startup storage pass: if this build resolves a different default root than the
    // previous install did, the projects in the old location are moved (once, only
    // into an empty root, never overwriting - see ProjectStore.ensureMigrated). The
    // result is reported on the Files screen rather than happening silently.
    LaunchedEffect(Unit) {
        val migrated = withContext(Dispatchers.IO) {
            runCatching { storageController.migrateOnStart() }.getOrDefault(0)
        }
        if (migrated > 0) {
            projects = withContext(Dispatchers.IO) { ProjectStore.get(context).projects() }
            val now = RuntimePaths.get(context)
            storageMessage = context.resources.getQuantityString(R.plurals.files_storage_moved_on_start, migrated, migrated, storageLabel(now))
        }
        storage = withContext(Dispatchers.IO) { storageController.snapshot() }
    }

    // v9.41 (owner item 6): a prompt sent while the agent is still starting is
    // QUEUED - never dropped, never fired at a dead port - and goes out by
    // itself the moment the server is up. (The owner's exact requirement: the
    // user can type and send; anything that needs the agent waits.)
    // The queue holds the prompt together with its repository sequence number (see
    // OpenCodeRepository.beginPrompt). Pause clears it along with the waiting text.
    var pendingSend by remember { mutableStateOf<QueuedPrompt?>(null) }
    // v9.41 (owner item 3): the GitHub clone/refresh that runs right before a
    // prompt rides this flag so the chat can say what it is waiting on.
    var repoSyncing by remember { mutableStateOf(false) }
    // v9.41 (owner item 13): "owner/name · branch" for the sandbox header,
    // read off the disk (marker and/or origin) when the page opens - it costs
    // one tiny IO tick and never waits on the agent.
    var filesRepoLabel by remember { mutableStateOf("") }
    // v9.42 (owner): which Settings section a navigation intends to land on
    // ("connectors" from the Projects page's Connect button). Consumed once by
    // SettingsScreen (expand + scroll), then cleared when the page is left.
    var settingsFocus by remember { mutableStateOf<String?>(null) }
    // The screen a Connect button opened Settings from (Projects). Back returns there (UI review 2, item 1).
    var settingsReturnRoute by remember { mutableStateOf<String?>(null) }
    // v11 (owner, B.107): the skills Settings lists - read off the disk when the
    // page opens, and again after a save. Never touches the running agent.
    var skills by remember { mutableStateOf(emptyList<ai.opencode.android.runtime.SkillCatalog.Skill>()) }
    LaunchedEffect(route, projectDir) {
        if (route == ROUTE_SETTINGS) {
            val globalDir = withContext(Dispatchers.IO) { RuntimePaths.get(context).xdgConfigOpencode }
            skills = withContext(Dispatchers.IO) { ai.opencode.android.runtime.SkillCatalog.scan(projectDir, globalDir) }
        }
    }
    val sendWaitLabel = when {
        repoSyncing -> stringResource(R.string.chat_wait_repo)
        pendingSend != null -> stringResource(R.string.chat_wait_boot)
        // v9.42 (owner bug 1, the silent half): a failed clone used to vanish
        // inside runCatching - the model then worked on an EMPTY folder and
        // the user was told nothing. One quiet line, cleared by the next send.
        repoSyncError.isNotBlank() -> stringResource(R.string.chat_repo_sync_failed, repoSyncError)
        else -> ""
    }

    // The stream is the only source of live progress; it starts once the supervisor
    // says the server is healthy and is re-asserted when the project changes.
    LaunchedEffect(summary.ready, repository) {
        if (summary.ready) repository.startStream()
    }
    // v9.42 (owner bug 1): THE pre-prompt gate, shared by the live send and by
    // the queue drain. A GitHub project's code is made REAL and FRESH here, at
    // the door the model walks through - first prompt clones, later prompts
    // fast-forward; a non-GitHub project just gets its branch re-parked
    // (v9.40's master-leak guard; the AGENTS.md block teaches the mid-turn
    // half). Failures never block the send - the prompt proceeds against what
    // IS on disk - but a failure now says so in one small line instead of
    // dying silently inside runCatching.
    suspend fun promptGateAndSend(text: String, seq: Long) {
        // The environment brief is the app's text: restore and re-lock it before
        // every prompt, so nothing the agent changed in the last turn survives.
        withContext(Dispatchers.IO) { runCatching { runtime.relockBrief() } }
        val isGithub = withContext(Dispatchers.IO) {
            ai.opencode.android.github.GithubProjectMeta.has(context, projectName) ||
                ai.opencode.android.github.GitSync.isGithubProject(projectDir)
        }
        // Option 1 (owner, 2026-12-16): the last turn's changes are a local commit before the sync (the sync skips its
        // fast-forward while the tree has changes). Never a push.
        withContext(Dispatchers.IO) { saveChangesLocally(projectDir, projectName, "prompt") }
        // The changes this prompt makes are saved under this prompt's name at its turn end.
        savePromptName.value = ai.opencode.android.projects.AutoCommit.nameFor(text)
        if (isGithub) {
            repoSyncing = true
            repoSyncError = ""
            withContext(Dispatchers.IO) {
                runCatching {
                    githubClone.materialize(context, projectName, projectDir, githubToken())
                }
            }
            repoSyncing = false
            // The clone can land files in a folder whose listing was read before it ran (the Sandbox
            // opened on an empty folder). Re-read the disk now, or the owner sees "empty" until navigating.
            loadFiles(filesPath)
            val gs = githubClone.state.value
            runtime.note("github", "project sync: phase=${gs.phase} error=${gs.error.take(160)}")
            if (gs.phase == ai.opencode.android.github.GithubCloneManager.Phase.ERROR) {
                repoSyncError = gs.error.take(180)
            }
        } else {
            githubClone.ensureProjectBranch(projectDir)
        }
        // A sent message moves its project to the top and marks it updated (owner, 2026-12-30).
        store.markUpdated(projectName)
        // Pause during the gate took the text back: sendPrompt sees that and sends nothing.
        repository.sendPrompt(text, seq)
    }
    // v9.42 (owner bug 1): the queue drains through EXACTLY the same pre-prompt
    // gate as a live send. v9.41 ran the gate on the tap but drained with only
    // a branch-no-op - so a first prompt typed while the agent was still
    // booting never materialized its GitHub project ("clone does not
    // happen"). One gate function, both doors.
    LaunchedEffect(summary.ready, pendingSend) {
        val q = pendingSend ?: return@LaunchedEffect
        if (!summary.ready) return@LaunchedEffect
        pendingSend = null
        promptGateAndSend(q.text, q.seq)
    }
    // v8 fix round (owner's issue 1): the workspace root is a key on purpose.
    // A switch that does not recreate the Activity used to leave this effect
    // dormant - the projects list swapped but the conversation lists were never
    // re-fetched until the user navigated away and back.
    LaunchedEffect(route, summary.ready, sessionsTick, storage.rootPath) {
        if (summary.ready) repository.refresh()
        if (route == ROUTE_PROJECTS) {
            projects = withContext(Dispatchers.IO) { store.projects() }
            // v9.41 (owner item 8): per-project lists are fetched PER DIRECTORY.
            // The old single unscoped call was grouped client-side afterwards -
            // but upstream scopes `GET /session` to the request's own directory,
            // so the map only ever held the ACTIVE project's rows: everything
            // else read empty, or briefly showed the previous root's rows before
            // the refetch erased them ("appears for a second, then gone"). The
            // explicit `directory=` parameter is upstream's own filter; each
            // project asks for its own list, all in parallel.
            val rootPath = container.workspacesRoot().absolutePath
            // Owner: "sessions in Projects are slow and vanish". Two causes, both
            // fixed here. (1) A failed list used to read as an EMPTY list, and the
            // whole map was replaced, so a project's rows vanished on one flaky
            // call. A failure now returns null and keeps that project's last rows.
            // (2) The "try again if empty" loop waited 1.2 s twice before the page
            // could settle, and broke the one-attempt rule. It is gone: one pass,
            // and the answer stands.
            suspend fun fetchFor(name: String): List<ProjectSession>? = withContext(Dispatchers.IO) {
                runCatching {
                    repository.api.listSessions(
                        limit = 200,
                        directory = java.io.File(rootPath, name).absolutePath,
                    )
                }.getOrNull()
                    ?.map { ProjectSession(it.id, it.title, it.updatedAt) }
                    ?.sortedByDescending { it.updatedAtMs }
            }
            val fetched: Map<String, List<ProjectSession>?> = kotlinx.coroutines.coroutineScope {
                projects.map { pr ->
                    async { pr.name to fetchFor(pr.name) }
                }.awaitAll().toMap()
            }
            val previous = sessionsByProject
            val merged = HashMap<String, List<ProjectSession>>()
            val counts = HashMap<String, Int>()
            for (pr in projects) {
                val now = fetched[pr.name]
                val rows = now ?: previous[pr.name].orEmpty()
                if (rows.isNotEmpty()) merged[pr.name] = rows
                counts[pr.name] = rows.size
            }
            sessionsByProject = merged
            sessionCounts = counts
            // The switch-party: the current root plus the remembered ones that are
            // still live folders, each with its project count read off the disk.
            val currentRoot = container.workspacesRoot()
            val legacy = withContext(Dispatchers.IO) {
                val paths = ai.opencode.android.runtime.RuntimePaths.get(context)
                listOfNotNull(paths.externalWorkspaces, paths.internalWorkspaces)
            }
            knownWorkspaces = withContext(Dispatchers.IO) {
                val previous = ai.opencode.android.runtime.StorageChoice.previousRoots(context, currentRoot, legacy)
                listOf(KnownWorkspace(
                    path = currentRoot.absolutePath,
                    projectCount = currentRoot.listFiles { f -> f.isDirectory }?.size ?: 0,
                    current = true,
                )) + previous.map { dir ->
                    KnownWorkspace(
                        path = dir.absolutePath,
                        projectCount = dir.listFiles { f -> f.isDirectory }?.size ?: 0,
                        current = false,
                    )
                }
            }
        }
        if (route == ROUTE_WORKSPACE || route == ROUTE_FILES) {
            // Reset the viewer on entry so the screen always opens on the listing.
            openFile = null
            if (route == ROUTE_FILES) {
                filesRepoLabel = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = projectDir
                        val meta = ai.opencode.android.github.GithubProjectMeta.read(context, projectName)
                        val isGit = meta != null || ai.opencode.android.github.GitSync.isGithubProject(dir)
                        if (!isGit) ""
                        else {
                            // Repo NAME only: the owner's account name stays out of the header.
                            val repo = ai.opencode.android.github.GitSync.originRepo(dir)
                                .ifEmpty { meta?.repo ?: "" }
                                .substringAfterLast('/')
                            val branch = ai.opencode.android.github.GitSync.currentBranch(dir)
                                .ifEmpty { GitClone.projectBranch(projectName) }
                            listOf(repo, branch).filter { it.isNotBlank() }.joinToString(" · ")
                        }
                    }.getOrDefault("")
                }
            }
            // The first-run step prints the folder the app would use, so it has to
            // be read from the platform (a grant made a moment ago counts) - and the
            // persisted answer to "did the workspace step already run" is re-read
            // here for the same reason.
            workspaceConfirmed = StorageChoice.workspaceConfirmed(context)
            // Re-read the platform (a grant may have been made in system settings
            // while the app was in the background) before showing the panel.
            storage = withContext(Dispatchers.IO) { storageController.snapshot() }
            if (filesPath.isEmpty()) loadFiles("")
        }
        // v7: the terminal page appends the runtime log, so entering it loads the
        // same diagnostics text the Settings view shows (once; refresh lives there).
        if (route == ROUTE_TERMINAL && diagnosticsLines.isEmpty()) loadDiagnostics()
        if (route == ROUTE_SETTINGS) {
            if (diagnosticsLines.isEmpty()) loadDiagnostics()
            memory = withContext(Dispatchers.IO) {
                MemoryState(
                    projectName = projectName,
                    projectContent = if (projectName.isEmpty()) "" else projectMemory.readProject(projectName),
                    projectHasRules = projectName.isNotEmpty() && projectMemory.hasProject(projectName),
                    globalContent = projectMemory.readGlobal(),
                    globalHasRules = projectMemory.hasGlobal(),
                )
            }
        }
    }
    // First-run advance. v9.41 (owner item 6): WELCOME used to be a GATE -
    // nothing could be opened or typed until the agent finished booting. It is
    // a status surface now: a returning user with a confirmed workspace and a
    // project goes through it immediately (the chat shows the gold "starting"
    // state itself); a genuinely fresh install still waits on the workspace
    // step, which is a user decision, not a boot phase.
    // 2026-11-21 (owner): the intro is the landing page of a first run and waits for Next.
    // It no longer advances by itself when the runtime is ready - setup is invisible, and a
    // screen that moved on by itself skipped the introduction.
    // A confirm that was interrupted by the system grant screen finishes itself when
    // the app comes back (the storage change recreates the Activity, so the pending
    // flag has to be saveable for this to survive).
    LaunchedEffect(route, storage.rootPath, pendingOnboarding) {
        if (route == ROUTE_WORKSPACE && pendingOnboarding) confirmWorkspace(ROUTE_ONBOARDING_PERMISSION)
    }

    val appVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        }.getOrDefault("")
    }
    // Both of these read the Keystore, so they are loaded off the main thread and
    // only for the screen that shows them.
    var storedIds by remember { mutableStateOf("") }
    var storedIdList by remember { mutableStateOf(emptyList<String>()) }
    var hardwareBacked by remember { mutableStateOf("") }
    // 2026-11-21 (owner): Start on the provider step follows the keys saved there. A save
    // sets and then clears the connecting state and updates the provider list, so this reads again then.
    LaunchedEffect(route, uiState.connectingProviders, uiState.providers) {
        if (route == ROUTE_ONBOARDING_PROVIDER) {
            storedIdList = withContext(Dispatchers.IO) { container.storedProviderIds() }
        }
    }
    LaunchedEffect(route) {
        // v9.1: the Providers surface shows the same Keystore facts Settings used to.
        if (route == ROUTE_SETTINGS || route == ROUTE_PROVIDERS) {
            storedIds = withContext(Dispatchers.IO) { container.storedProviderIdsLabel() }
            storedIdList = withContext(Dispatchers.IO) { container.storedProviderIds() }
            hardwareBacked = withContext(Dispatchers.IO) { container.hardwareBackedLabel() }
        }
        // v9.25.1: the GitHub-connector flag re-reads the Keystore whenever a
        // surface that depends on it opens. The one-shot `remember` read froze
        // whatever a cold start saw for the whole process lifetime - so a token
        // pasted (or lost) later never changed the Projects page until relaunch.
        if (route == ROUTE_PROJECTS || route == ROUTE_SETTINGS) {
            githubConnected = withContext(Dispatchers.IO) {
                runCatching {
                    secrets.get(ai.opencode.android.security.GithubConnector.SECRET_NAME) != null
                }.getOrDefault(githubConnected)
            }
        }
    }
    // "Is a model actually configured" - derived only from server + Keystore facts.
    // Zen is hidden while it is "coming soon" (ZenPolicy), so it cannot make the
    // app say "Connected": the only provider the agent reports may be Zen.
    val providerSetup = ProviderSetupClassifier.classify(
        connected = ai.opencode.android.client.ZenPolicy.usable(uiState.providers?.connected ?: emptyList()),
        storedIds = storedIdList,
        providersKnown = uiState.providers != null,
    )
    val runtimeLine = stringResource(R.string.welcome_runtime_line, summary.opencodeVersion)

    // Availability: the three facts, combined by the pure classifier. The runtime
    // outranks the server, which outranks a single failed turn - so a provider
    // problem can never make the whole app look broken.
    // v11 (owner, B.107): "the red error flashes at the end of loading". The
    // runtime reports HEALTHY a moment before the app's own first calls land, and
    // one of those can fail at the transport level. A transport failure in the
    // first seconds after HEALTHY is the start, not an outage: the flag below
    // turns true after STARTUP_GRACE_MS, and only then is a failure shown as
    // Offline. One attempt per call, no retry loop - this only changes the label.
    var startGraceOver by remember { mutableStateOf(false) }
    LaunchedEffect(summary.ready) {
        startGraceOver = false
        if (summary.ready) {
            kotlinx.coroutines.delay(STARTUP_GRACE_MS)
            startGraceOver = true
        }
    }
    val serverAvailability = when {
        uiState.serverReachable -> uiState.errorKind
        // v10 (owner): the runtime just reported healthy but the first server
        // check has not answered yet - that is still the start, not an error.
        // The red "not responding" line only appears once a real error exists.
        summary.ready -> when {
            uiState.error.isBlank() -> AgentAvailability.RUNTIME_STARTING
            !startGraceOver && uiState.errorKind == AgentAvailability.SERVER_UNREACHABLE ->
                AgentAvailability.RUNTIME_STARTING
            else -> AgentAvailability.SERVER_UNREACHABLE
        }
        // v9.41 (owner item 6): while the runtime is still coming up the
        // status is STARTING - gold, honest, NOT red. Before this, the cold
        // launch fell through to "whatever the last turn's error was" and the
        // whole app looked broken while it was merely young.
        !summary.ready -> AgentAvailability.RUNTIME_STARTING
        else -> uiState.errorKind
    }
    val turnAvailability = uiState.turnError?.kind ?: AgentAvailability.READY
    val availability = UiError.combine(summary.availability, serverAvailability, turnAvailability)

    BackHandler(enabled = route == ROUTE_ONBOARDING_PROVIDER) { route = ROUTE_WORKSPACE }
    BackHandler(enabled = route == ROUTE_WORKFLOWS || route == ROUTE_WORKERS || route == ROUTE_SESSIONS || route == ROUTE_SETTINGS || route == ROUTE_PROVIDERS || route == ROUTE_PROJECTS || route == ROUTE_FILES || route == ROUTE_CHANGES || route == ROUTE_TERMINAL) {
        val back = if (route == ROUTE_SETTINGS) settingsReturnRoute else null
        settingsReturnRoute = null
        route = back ?: if (projectName.isEmpty()) ROUTE_WELCOME else ROUTE_CHAT
    }

    BackHandler(enabled = route == ROUTE_MOVE) { route = ROUTE_SESSIONS }

    DisposableEffect(repository) {
        onDispose {
            // Deliberately not stopping the stream: it belongs to the cached
            // repository, which outlives a rotation, and AppContainer stops it when
            // the workspace or the credential changes.
        }
    }

    OpenCodeTheme(darkTheme = dark, dynamicColor = dynamicColor, textScale = textSize.scale) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxSize(),
        ) {
            // Edge-to-edge: the Surface paints under the system bars; the content
            // pads by the safe-drawing insets (status bar, gesture bar, IME).
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            // Background task status and taps (pause, resume, cancel, dismiss). Empty when no task.
            ai.opencode.android.ui.task.BackgroundTaskBar()
            Box(Modifier.weight(1f).fillMaxWidth()) {
            // v9.34 (owner: the auto-jump to the live preview "has no
            // animation, it's not a smooth transition"). EVERY route change
            // now crossfades - one finite 240ms tween, so the UI gates'
            // waitForIdle still settles and the no-infinite-animation rule
            // holds. The lambda switches on its own parameter: during the
            // fade both screens are composed, and the outgoing one must keep
            // rendering its OWN route, not the new value of `route`.
            // 1.4 (GIT-01): the worktree dialog. It is a separate window, so its place in the tree does not matter.
            if (worktreeFor.isNotEmpty()) {
                WorktreeDialog(
                    projectName = worktreeFor,
                    entries = worktreeEntries,
                    notice = worktreeNotice,
                    noticeTone = worktreeTone,
                    progress = worktreeProgress,
                    busy = worktreeBusy,
                    refreshing = worktreeRefreshing,
                    createdCount = worktreeCreated,
                    forceFolder = worktreeForce,
                    noCommits = worktreeNoCommits,
                    rootDirectory = worktreeRoot,
                    // The folder the open chat runs in. With no chat open, the folder the user continued in (the draft),
                    // or the main checkout.
                    activeDirectory = activeChatFolder.ifEmpty { worktreeRoot },
                    problem = worktreeProblem,
                    // The project's own branch (opencode/<project>) is not a start point the user picks: master and the
                    // existing branches are.
                    refs = worktreeRefs,
                    // 2026-12-18 (owner): the pull request sheet opens over this one.
                    onOpenPulls = { remote -> openPulls(worktreeFor, remote) },
                    onDetails = { folder -> openWorktreeDetails(folder, File(folder).name) },
                    extra = worktreeExtra,
                    includeExtra = worktreeIncludeExtra,
                    onIncludeExtra = { worktreeIncludeExtra = it },
                    onCreate = { branch -> createWorktreeFor(branch) },
                    onChatHere = { folder ->
                        runtime.note("worktree", "continue in $folder; selected session folder=${uiState.selectedInfo?.directory ?: "none"}")
                        // Owner: "continue on the branch you selected". The folder's newest chat opens; nothing is created.
                        repository.continueInWorktree(folder)
                        closeWorktrees()
                        route = ROUTE_CHAT
                    },
                    onRemove = { folder -> removeWorktreeFor(folder, force = false) },
                    onConfirmForce = { folder -> removeWorktreeFor(folder, force = true) },
                    onDismissForce = { worktreeForce = "" },
                    // 2026-12-24 (owner): the Remote tab shows the repository's branches and pull requests.
                    githubProject = worktreeGithub,
                    remote = remoteListing,
                    remoteProblem = remoteProblem,
                    pulls = worktreePulls,
                    pullsProblem = worktreePullsProblem,
                    onRemoteDetails = { branch -> openRemoteBranch(branch) },
                    onOpenGithub = { url -> onOpenUrl(url) },
                    remoteBusy = remoteBusy,
                    remoteCreated = remoteBranchCreated,
                    onCreateBranch = { name, source -> createRemoteBranch(name, source) },
                    onRefresh = { loadWorktrees(worktreeFor, refresh = true) },
                    onDismiss = { closeWorktrees() },
                )
                if (remoteOpen.isNotEmpty()) {
                    RemoteBranchDialog(
                        name = remoteOpen,
                        defaultBranch = remoteListing?.defaultBranch.orEmpty(),
                        detail = remoteDetail,
                        problem = remoteDetailProblem,
                        pullCount = worktreePulls?.count { it.head == remoteOpen } ?: 0,
                        // The dialog asks for this only after it has slid away, so the removal is seen.
                        onDismiss = { remoteOpen = "" },
                    )
                }
                if (pullsOpen) {
                    PullRequestsDialog(
                        onRefresh = { loadWorktrees(worktreeFor, refresh = true) },
                        projectName = worktreeFor,
                        localProject = worktreeLocal,
                        remoteTab = pullsRemote,
                        defaultBranch = remoteListing?.defaultBranch.orEmpty(),
                        remoteBranches = remoteListing?.let { l -> l.branches.map { it.name }.filter { it != l.defaultBranch } }.orEmpty(),
                        remoteBusy = remoteBusy,
                        remotePulled = remotePullCreated,
                        onCreateRemote = { compare, title -> createRemotePull(compare, title) },
                        pulls = pullList,
                        branches = pullBranches,
                        compareOptions = pullCompare,
                        githubPulls = worktreePulls,
                        githubProblem = worktreePullsProblem,
                        // Without GitHub connected the GitHub list does not appear at all.
                        showGithub = githubConnected && (worktreePulls != null || worktreePullsProblem.isNotEmpty()),
                        busy = pullBusy,
                        loading = pullsLoading,
                        notice = pullNotice,
                        progress = pullProgress,
                        noticeTone = pullNoticeTone,
                        detail = pullDetail,
                        diff = pullDiff,
                        preview = pullPreview,
                        onPreview = { base, compareId -> previewPull(worktreeFor, base, compareId) },
                        onCreate = { base, compareId, title -> createPull(worktreeFor, base, compareId, title) },
                        onOpen = { number -> openPull(worktreeFor, number) },
                        onMerge = { number -> mergePull(worktreeFor, number) },
                        onDelete = { number -> deletePull(worktreeFor, number) },
                        onUpdate = { number -> updatePull(worktreeFor, number) },
                        onClosePull = { number -> closePull(worktreeFor, number) },
                        onReopen = { number -> reopenPull(worktreeFor, number) },
                        onOpenFile = { number, path -> openPullFile(worktreeFor, number, path) },
                        onOpenGithub = { url -> onOpenUrl(url) },
                        onDismiss = { closePulls() },
                    )
                }
                worktreeDetail?.let { detail ->
                    WorktreeDetailsDialog(
                        detail = detail,
                        commit = worktreeCommit,
                        onCommit = { sha -> openWorktreeCommit(detail.folder, sha) },
                        onDismiss = {
                            worktreeDetail = null
                            worktreeCommit = null
                        },
                    )
                }
            }
            Crossfade(
                targetState = route,
                animationSpec = tween(durationMillis = 240),
                label = "route_transition",
            ) { screen ->
            when (screen) {
                ROUTE_WELCOME -> WelcomeScreen(
                    // A first run goes to the workspace step; the rule is firstRunDestination.
                    onContinue = { route = firstRunDestination(projectName, workspaceConfirmed) },
                )

                ROUTE_WORKSPACE -> WorkspaceOnboardingScreen(
                    folderPath = storage.rootPath,
                    visibleToFileManagers = storage.visibleToFileManagers,
                    // A refused folder pick is reported by the storage controller, and
                    // it must be visible on the screen that is asking.
                    message = onboardingMessage.ifEmpty { storageMessage },
                    choice = workspaceChoice,
                    folderChosen = storage.hasChosenFolder,
                    onChoose = { choice ->
                        workspaceChoice = choice
                        onboardingMessage = ""
                    },
                    // Choose Your Workspace: the card is the Selected Folder option, so the
                    // choice follows the button. Storage permission first when it is missing.
                    onChooseWorkspace = {
                        workspaceChoice = WorkspaceChoice.SELECTED
                        onboardingMessage = ""
                        val intent = StorageChoice.allFilesAccessIntent(context)
                        if (intent != null && !StorageChoice.hasAllFilesAccess()) {
                            pendingDocumentsPicker = true
                            allFilesAccessLauncher.launch(intent)
                        } else {
                            openDocumentsPicker = true
                        }
                    },
                    onNext = { onboardingNext() },
                )

                ROUTE_ONBOARDING_PERMISSION -> PermissionOnboardingScreen(
                    // 2026-11-21 (owner): the five permissions sit on this page. A tap shows at once;
                    // the server write runs in the background and Next does not wait for it.
                    policy = uiState.permissionPolicy,
                    onPolicy = { key, action -> repository.setPermissionPolicy(key, action) },
                    onBashPolicy = { policy -> repository.setPermissionPolicy("bash", policy) },
                    onNext = { route = ROUTE_ONBOARDING_PROVIDER },
                )

                ROUTE_ONBOARDING_PROVIDER -> ProviderOnboardingScreen(
                    // 2026-11-21 (owner): Start needs a saved key. Without one, only "I'll do this later" works.
                    canStart = storedIdList.isNotEmpty(),
                    catalog = { addOpen, onToggleAdd ->
                        ProvidersCatalogSection(
                            providers = uiState.providers,
                            onConnectProvider = { providerId, key, answers -> repository.provisionProvider(providerId, key, secrets, answers) },
                            onRevokeKey = { providerId -> repository.revokeProvider(providerId, secrets) },
                            providerKeys = { providerId ->
                                runCatching { container.keyring().entries(providerId) }.getOrDefault(emptyList())
                            },
                            onUseKey = { providerId, slot -> repository.activateProviderKey(providerId, slot) },
                            onDeleteKey = { providerId, slot -> repository.removeProviderKey(providerId, slot) },
                            connecting = uiState.connectingProviders,
                            addOpen = addOpen,
                            onToggleAdd = onToggleAdd,
                            initiallyExpanded = true,
                        )
                    },
                    customList = { onEdit ->
                        CustomProvidersList(
                            providers = uiState.customProviders,
                            onEdit = onEdit,
                            onRemove = { id -> repository.removeCustomProvider(id, secrets) },
                        )
                    },
                    addForm = { editing ->
                        KeysSection(
                            onAddCustomProvider = { id, name, baseUrl, models, key ->
                                repository.addCustomProvider(id, name, baseUrl, CustomProviderConfig.parseModels(models), key, secrets)
                            },
                            customProviderStatus = uiState.customProviderStatus,
                            editing = editing,
                            onFormOpened = { repository.clearCustomProviderStatus() },
                        )
                    },
                    onStart = { route = ROUTE_PROJECTS },
                    onLater = { route = ROUTE_PROJECTS },
                )

                ROUTE_PROJECTS -> ProjectsScreen(
                    projects = projects,
                    activeName = projectName,
                    activeSession = uiState.selectedSession,
                    runtimeLine = runtimeLine,
                    onCreate = { name ->
                        // v6: creating stays on the page (the new row expanded);
                        // entering the chat is the session buttons' job.
                        val created = store.create(name)
                        // 2026-12-07: a new folder gets a server restart (skipped while a session is busy).
                        runtime.restartServerIfIdle()
                        projects = store.projects()
                        projectName = created.name
                        expandedProject = created.name
                    },
                    onOpen = { name ->
                        store.select(name)
                        projectName = name
                        projects = store.projects()
                        route = ROUTE_CHAT
                    },
                    // v9.41 (owner item 11): the Workspace box is gone from
                    // this page; only the collapsed history row keeps the
                    // known-folders switch here. Import + path moved to
                    // Settings > Workspace (wired at the SettingsScreen call).
                    workspaces = knownWorkspaces,
                    onSwitchTo = { path ->
                        runStorageChange { storageController.switchTo(java.io.File(path)) }
                    },
                    sessions = sessionsByProject,
                    expandedName = expandedProject,
                    onToggleExpand = { name ->
                        expandedProject = if (expandedProject == name) "" else name
                    },
                    onOpenSession = { name, id ->
                        store.select(name)
                        projectName = name
                        repository.selectSession(id)
                        route = ROUTE_CHAT
                    },
                    onNewSession = { name ->
                        store.select(name)
                        projectName = name
                        // v9.26/v9.28 (owner): a git project lives on ONE
                        // branch (opencode/<project>) and every session must
                        // be ON it - re-assert, never assume.
                        githubClone.ensureProjectBranch(File(container.workspacesRoot(), name))
                        repository.newSession(null)
                        route = ROUTE_CHAT
                    },
                    onRenameSession = { id, title ->
                        repository.renameSession(id, title)
                        sessionsTick++
                    },
                    onDeleteSession = { id ->
                        repository.deleteSession(id)
                        sessionsTick++
                    },
                    onRename = { old, new ->
                        val renamed = store.rename(old, new)
                        if (renamed != null) {
                            if (projectName == old) projectName = renamed.name
                            projects = store.projects()
                            // v9.41 item 3: the GitHub marker travels with it.
                            ai.opencode.android.github.GithubProjectMeta.rename(context, old, new)
                        }
                    },
                    onDelete = { name ->
                        // Best-effort server-side session cleanup for that directory,
                        // then the folder itself and its preference history.
                        repository.deleteSessionsForDirectory(File(container.workspacesRoot(), name).absolutePath)
                        store.delete(name)
                        // v9.41 item 3: the marker dies with the project.
                        ai.opencode.android.github.GithubProjectMeta.delete(context, name)
                        // v9.38 (owner): "the server should support being
                        // stopped when the project is finished" - deleting a
                        // project ENDS it: its in-process preview server
                        // stops and its port claims are freed.
                        run {
                            val dead = File(container.workspacesRoot(), name).absolutePath
                            previewServers.keys.filter { it == dead }.forEach { key ->
                                runCatching { previewServers.remove(key)?.stop() }
                            }
                            val gonePorts = portOwners.keys.filter { portOwners[it] == name }
                            if (gonePorts.isNotEmpty()) {
                                gonePorts.forEach { portOwners.remove(it) }
                                persistPortOwners()
                            }
                            if (previewProjectDir?.absolutePath == dead && previewUrl.isNotEmpty()) {
                                previewUrl = ""
                                previewPort = 0
                                previewProjectDir = null
                                if (previewPhase != ai.opencode.android.ui.chat.PreviewState.CLOSED) {
                                    previewPhase = ai.opencode.android.ui.chat.PreviewState.CLOSED
                                }
                            }
                        }
                        if (projectName == name) projectName = store.activeName()
                        projects = store.projects()
                    },
                    onFiles = { name ->
                        val opened = store.projects().firstOrNull { it.name == name }
                        if (opened != null) {
                            store.select(opened.name)
                            projectName = opened.name
                        }
                        filesPath = ""
                        route = ROUTE_FILES
                    },
                    onExport = { name ->
                        exportTarget = store.projects().firstOrNull { it.name == name }
                        exportPicker.launch("$name.zip")
                    },
                    importError = importError,
                    // v9.26 (owner): GitHub lives INSIDE the create card - a
                    // toggle (or, before first setup, a Connect key) and a
                    // repository dropdown; Create then clones the repo as the
                    // project and parks it on its opencode/<project> branch.
                    // v9.30 (owner): GitHub projects carry the mark in the list.
                    githubProjects = githubProjects,
                    githubConnected = githubConnected,
                    githubRepos = githubCloneState.repos,
                    githubBranches = githubCloneState.branches,
                    githubBranchesFor = githubCloneState.branchesFor,
                    onLoadGithubBranches = { full ->
                        githubToken()?.let { githubClone.listBranches(full, it) }
                    },
                    githubBusy = githubCloneState.phase == ai.opencode.android.github.GithubCloneManager.Phase.LISTING ||
                        githubCloneState.phase == ai.opencode.android.github.GithubCloneManager.Phase.CLONING,
                    githubProgress = githubCloneState.progress,
                    githubError = githubCloneState.error,
                    onLoadGithubRepos = {
                        githubToken()?.let { githubClone.listRepos(it) }
                    },
                    // v9.42 (owner): "when I click the Connect button in the
                    // Projects section, it should navigate directly to that
                    // exact section in Settings and expand the dropdown".
                    onConnectGithub = {
                        settingsFocus = "connectors"
                        settingsReturnRoute = ROUTE_PROJECTS
                        route = ROUTE_SETTINGS
                    },
                    onCreateFromRepo = { repo, typedName, branch ->
                        // v9.41 (owner item 3): creating is INSTANT - no clone,
                        // no wait, no "repository uploading" feel. The project
                        // row appears immediately with its GitHub mark; the
                        // clone happens at the first prompt (onSend below),
                        // where the model actually needs it, exactly like the
                        // owner's Arena reference. The marker says which repo.
                        val created = store.create(typedName.ifBlank { repo.name })
                        // 2026-12-07: a new folder gets a server restart (skipped while a session is busy).
                        runtime.restartServerIfIdle()
                        ai.opencode.android.github.GithubProjectMeta.write(
                            context, created.name, repo.fullName, branch,
                        )
                        projects = store.projects()
                        projectName = created.name
                        expandedProject = created.name
                        // A stale error banner from a previous listing/clone is
                        // not this project's story.
                        githubClone.dismissError()
                    },
                    sessionCounts = sessionCounts,
                    // A refused folder pick (SD card, cloud provider, unwritable) must
                    // be visible on the page that asked - the owner's fourth device
                    // pass read the silence as "the app ignored my choice".
                    notice = storageMessage,
                    // With no project open yet there is nothing to go back to except
                    // the welcome screen (where the runtime status lives).
                    onBack = { route = if (projectName.isEmpty()) ROUTE_WELCOME else ROUTE_CHAT },
                )

                ROUTE_WORKFLOWS -> WorkflowDiscoveryScreen(
                    onBack = { route = ROUTE_CHAT },
                    onUse = { template ->
                        repository.startWorkflowChat(template)
                        route = ROUTE_CHAT
                    },
                    onCreate = { route = ROUTE_WORKFLOW_CREATE },
                )

                ROUTE_WORKFLOW_CREATE -> {
                    val quick = remember(uiState.providers) { quickCatalogOf(uiState.providers) }
                    WorkflowCreateScreen(
                        draft = builderDraft,
                        onDraftChange = { builderDraft = it },
                        modelPicker = { current, onPick ->
                            ModelQuickSwitch(
                                current = current,
                                starred = uiState.starredModels.filterNot { ai.opencode.android.client.ZenPolicy.hidden(it.providerID) },
                                onPick = { providerID, modelID -> onPick(OpenCodeApi.ModelRef(providerID, modelID)) },
                                onOpenSettings = { route = ROUTE_PROVIDERS },
                                freeModels = quick.free,
                                providerGroups = quick.groups,
                                variantsOf = quick.variantsOf,
                                modelsLoading = uiState.providers == null,
                                hasSetup = true,
                                setupContent = { close ->
                                    // Setup for the workflow page: every item of the chat's Setup except Super agent,
                                    // and no GitHub (its switch belongs to a chat, and this page has none).
                                    ModeSetupBody(
                                        agentMode = uiState.agentMode,
                                        workers = uiState.workflowWorkers,
                                        workflowOn = uiState.workflowOn,
                                        autoAdd = uiState.workflowAutoAdd,
                                        showSuper = false,
                                        onPickMode = { mode -> repository.setAgentMode(mode) },
                                        onSetWorkflow = { on -> repository.setWorkflowOn(on) },
                                        onSetAutoAdd = { on -> repository.setWorkflowAutoAdd(on) },
                                        onOpenWorkers = { route = ROUTE_WORKERS },
                                        githubOn = false,
                                        onSetGithub = {},
                                        githubConnected = false,
                                        onConnectGithub = {},
                                        showGithub = false,
                                        close = close,
                                    )
                                },
                            )
                        },
                        generate = { request, model -> repository.generateWorkflow(request, model) },
                        onSave = { template ->
                            // 2026-11-30 (owner): only the Save button persists a custom workflow. It is kept
                            // across restarts, listed at the top of Discovery with a Custom tag, and nothing starts.
                            CustomWorkflows.save(context, template)
                            builderDraft = WorkflowBuilderDraft()
                            route = ROUTE_WORKFLOWS
                        },
                        onBack = { route = ROUTE_WORKFLOWS },
                    )
                }

                ROUTE_MOVE -> {
                    val moving = moveSession
                    val destinationMode = repository.moveTargetOf(moving)
                    MoveChatScreen(
                        chatTitle = uiState.sessions.firstOrNull { it.id == moving }?.title.orEmpty(),
                        modeTarget = destinationMode,
                        projects = if (destinationMode == AppMode.CHAT) otherProjects else emptyList(),
                        onMoveMode = { target, options ->
                            repository.moveChat(moving, target, options)
                            route = ROUTE_SESSIONS
                        },
                        onMoveToProject = { directory, options ->
                            repository.moveChatToProject(moving, directory, options)
                            route = ROUTE_SESSIONS
                        },
                        onBack = { route = ROUTE_SESSIONS },
                    )
                }
                ROUTE_WORKERS -> WorkersScreen(
                    workers = uiState.workflowWorkers,
                    modelOptions = uiState.starredModels
                        .filterNot { ai.opencode.android.client.ZenPolicy.hidden(it.providerID) }
                        .map { "${it.providerID}/${it.modelID}" },
                    variantsFor = uiState.starredModels.associate { ref ->
                        "${ref.providerID}/${ref.modelID}" to uiState.providers?.variantsOf(ref).orEmpty()
                    },
                    // The live activity is read-only: it shows the transcript and never writes to it.
                    transcript = uiState.transcript,
                    managerSession = uiState.selectedSession,
                    onSave = { list -> repository.saveWorkers(list) },
                    onBack = { route = ROUTE_CHAT },
                )

                ROUTE_SESSIONS -> SessionPanel(
                    sessions = uiState.sessions.filter {
                        modeOfSession(it.id, uiState.workflowChats, uiState.chatSessions) == uiState.appMode
                    },
                    appMode = uiState.appMode,
                    loading = !uiState.sessionsLoaded,
                    pinned = uiState.pinned,
                    draftChats = uiState.draftChats,
                    lockActions = ChatLockActions(
                        locked = uiState.locked,
                        onSet = { id, pw -> repository.setChatLock(id, pw) },
                        onRemove = { id, pw -> repository.removeChatLock(id, pw) },
                    ),
                    moveActions = ChatMoveActions(
                        modeTargetOf = { id -> repository.moveTargetOf(id) },
                        onMoveMode = { id, target, options -> repository.moveChat(id, target, options) },
                        onOpenMove = { id ->
                            moveSession = id
                            route = ROUTE_MOVE
                        },
                        projectTargetsOf = { id -> if (repository.moveTargetOf(id) == AppMode.CHAT) otherProjects else emptyList() },
                        onMoveToProject = { id, dir, options -> repository.moveChatToProject(id, dir, options) },
                    ),
                    onTogglePin = { id -> repository.setPinned(id, id !in uiState.pinned) },
                    selectedSession = uiState.selectedSession,
                    transcript = uiState.transcript,
                    onBack = { route = ROUTE_CHAT },
                    onSelect = { id ->
                        repository.selectSession(id)
                        route = ROUTE_CHAT
                    },
                    onNew = {
                        // v9.28 (owner): sessions never leave the project branch.
                        githubClone.ensureProjectBranch(projectDir)
                        repository.newSession(null)
                        route = ROUTE_CHAT
                    },
                    onDelete = { id -> repository.deleteSession(id) },
                    onRename = { id, title -> repository.renameSession(id, title) },
                    onNewWorkflow = { route = ROUTE_WORKFLOWS },
                    onNewIncognito = {
                        githubClone.ensureProjectBranch(projectDir)
                        repository.newIncognitoChat()
                        route = ROUTE_CHAT
                    },
                    workflowChats = uiState.workflowChats,
                )

                ROUTE_FILES -> FilesScreen(
                    // v9.35 (owner): the preview itself moved into the chat
                    // screen (console under the TODO panel + morph overlay);
                    // the Sandbox keeps the port door, and opening it now
                    // walks the user to the chat where the preview lives.
                    livePorts = livePorts.filter { it == previewPort || portOwners[it] == projectName },
                    onOpenPort = { port ->
                        openChatPreview(
                            "http://127.0.0.1:$port/",
                            port,
                            projectDir,
                        )
                    },
                    onSelectTab = { tab -> route = routeForTab(tab) },
                    projectName = projectName.ifEmpty { stringResource(R.string.projects_title) },
                    projectPath = sandboxRoot?.absolutePath.orEmpty(),
                    storageMode = storage.mode,
                    storageVisibleToFileManagers = storage.visibleToFileManagers,
                    storageAppFolderBrowsableByFileManagers = storage.appFolderBrowsableByFileManagers,
                    storageCanGrantAllFilesAccess = storage.canGrantAllFilesAccess,
                    storagePendingMove = storage.pendingProjects,
                    storageMessage = storageMessage,
                    currentPath = filesPath,
                    nodes = filesNodes,
                    loading = filesLoading,
                    error = filesError,
                    openFile = openFile,
                    onOpenDir = { rel -> loadFiles(rel) },
                    onOpenFile = { rel -> openProjectFile(rel) },
                    onUp = {
                        val parent = filesPath.substringBeforeLast('/', "")
                        loadFiles(parent)
                    },
                    onCloseFile = { openFile = null },
                    // 1.4 (GIT-01): worktrees of the open project, from the Sandbox page.
                    onWorktrees = { openWorktrees(projectName) },
                    // 2026-12-15 (owner): the worktrees button waits until the server is healthy.
                    worktreesEnabled = runtimeState.status == RuntimeStatus.HEALTHY,
                    // 2026-12-05 (owner): sandbox comments go to the chat as a review, like the Changes screen's.
                    onSendComments = { key, comments ->
                        // 2026-12-05 (audit F6): the lines are read again when the review is sent, and placed on their text.
                        repository.prepareReview(key, comments) { text ->
                            ReviewComments.Queued.add(key, text)
                            val current = repository.state.value.draft
                            if (!current.contains(text)) {
                                repository.setDraft(if (current.isBlank()) text else current + "\n" + text)
                            }
                            route = ROUTE_CHAT
                        }
                    },
                    onSaveCopy = { rel ->
                        val source = projectDir?.let { File(it, rel) }
                        if (source != null) {
                            saveCopyTarget = source
                            saveCopyPicker.launch(rel.substringAfterLast('/'))
                        }
                    },
                    onRequestAllFilesAccess = {
                        val intent = StorageChoice.allFilesAccessIntent(context)
                        if (intent != null) allFilesAccessLauncher.launch(intent)
                    },
                    onMoveProjects = {
                        filesError = ""
                        runStorageChange { storageController.moveProjectsIntoPlace() }
                    },
                    // v9.41 (owner item 13): repo · branch, right in the
                    // header of the sandbox page, for GitHub projects only.
                    repoLabel = filesRepoLabel,
                    // v9.41 (owner item 17): the tab pages get NO navigation
                    // button at all - the tab strip below already is the
                    // navigation, and system back is complete without it.
                    onBack = null,
                )

                ROUTE_SETTINGS -> SettingsScreen(
                    runtime = summary,
                    state = uiState,
                    availability = availability,
                    diagnosticsLines = diagnosticsLines,
                    diagnosticsLoading = diagnosticsLoading,
                    diagnosticsLog = diagnosticsLog,
                    appVersion = appVersion,
                    theme = theme,
                    dynamicColor = dynamicColor,
                    onThemeChange = {
                        themeName = it.name
                        uiPrefs.edit().putString("theme", it.name).apply()
                    },
                    onDynamicColorChange = {
                        dynamicColor = it
                        uiPrefs.edit().putBoolean("dynamic_color", it).apply()
                    },
                    textSize = textSize,
                    onTextSizeChange = {
                        textSizeName = it.name
                        uiPrefs.edit().putString("text_size_v2", it.name).apply()
                    },
                    workspacePath = storage.rootPath,
                    workspaceVisibleToFileManagers = storage.visibleToFileManagers,
                    workspaceCanGrantAllFilesAccess = storage.canGrantAllFilesAccess,
                    workspacePendingMove = storage.pendingProjects,
                    onPickWorkspace = { chosenFolderPicker.launch(null) },
                    onGrantAllFilesAccess = {
                        val intent = StorageChoice.allFilesAccessIntent(context)
                        if (intent != null) allFilesAccessLauncher.launch(intent)
                    },
                    onMoveWorkspaceProjects = {
                        filesError = ""
                        runStorageChange { storageController.moveProjectsIntoPlace() }
                    },
                    // v9.41 (owner item 11): what the Projects page's Workspace
                    // box carried, now in the dropdown that owns the workspace.
                    workspaceImporting = importing,
                    onImportProject = { importPicker.launch(null) },
                    knownWorkspaces = knownWorkspaces,
                    onSwitchWorkspace = { path ->
                        runStorageChange { storageController.switchTo(java.io.File(path)) }
                    },
                    onAddMcp = { name, config, persist ->
                        // Returns whether the config parsed: the form shows an
                        // inline error instead of swallowing a bad paste (v8 fix
                        // round, owner's issue 7 - the button used to "do nothing").
                        val parsed = runCatching { JSONObject(config) }.getOrNull()
                        if (parsed != null) repository.addMcp(name, parsed, persist)
                        parsed != null
                    },
                    onConnectMcp = { name -> repository.connectMcp(name) },
                    onDisconnectMcp = { name -> repository.disconnectMcp(name) },
                    onRefreshMcp = { repository.refreshMcp() },
                    skills = skills,
                    onCreateSkill = { name, description, body ->
                        // Writes one global skill; an existing one is never replaced.
                        // Returns null on success, else the reason key the form shows.
                        val globalDir = RuntimePaths.get(context).xdgConfigOpencode
                        when (val made = ai.opencode.android.runtime.SkillCatalog.create(globalDir, name, description, body)) {
                            is ai.opencode.android.runtime.SkillCatalog.Created.Ok -> {
                                skills = ai.opencode.android.runtime.SkillCatalog.scan(projectDir, globalDir)
                                null
                            }
                            is ai.opencode.android.runtime.SkillCatalog.Created.Invalid -> when (made.reason) {
                                "name", "description" -> made.reason
                                else -> "folder"
                            }
                            is ai.opencode.android.runtime.SkillCatalog.Created.Exists -> "exists"
                        }
                    },
                    onImportSkill = { fileName, text ->
                        // 2026-11-20 (owner): an uploaded skill file. Same rules as the form:
                        // null on success, else the reason key the card shows.
                        val globalDir = RuntimePaths.get(context).xdgConfigOpencode
                        when (val made = ai.opencode.android.runtime.SkillCatalog.importFile(globalDir, fileName, text)) {
                            is ai.opencode.android.runtime.SkillCatalog.Created.Ok -> {
                                skills = ai.opencode.android.runtime.SkillCatalog.scan(projectDir, globalDir)
                                null
                            }
                            is ai.opencode.android.runtime.SkillCatalog.Created.Invalid -> when (made.reason) {
                                "type", "size", "header", "name", "description" -> made.reason
                                else -> "folder"
                            }
                            is ai.opencode.android.runtime.SkillCatalog.Created.Exists -> "exists"
                        }
                    },
                    onBashPolicy = { policy -> repository.setPermissionPolicy("bash", policy) },
                    permissionPolicy = uiState.permissionPolicy,
                    permissionPending = uiState.pendingPermissionKeys,
                    onPermissionPolicy = { key, action -> repository.setPermissionPolicy(key, action) },
                    memory = memory,
                    memoryOn = memoryOn,
                    onSetMemoryOn = { on ->
                        scope.launch {
                            val moved = withContext(Dispatchers.IO) { projectMemory.setGlobalActive(on) }
                            if (moved) {
                                withContext(Dispatchers.IO) { memorySwitch.set(on) }
                                memoryOn = on
                                memory = withContext(Dispatchers.IO) {
                                    MemoryState(
                                        projectName = projectName,
                                        projectContent = if (projectName.isEmpty()) "" else projectMemory.readProject(projectName),
                                        projectHasRules = projectName.isNotEmpty() && projectMemory.hasProject(projectName),
                                        globalContent = projectMemory.readGlobal(),
                                        globalHasRules = projectMemory.hasGlobal(),
                                    )
                                }
                            }
                        }
                    },
                    onSaveMemory = { scopeName, text ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                if (scopeName == "project" && projectName.isNotEmpty()) {
                                    projectMemory.writeProject(projectName, text)
                                } else if (scopeName == "global") {
                                    projectMemory.writeGlobal(text)
                                } else {
                                    // Neither a project nor the global scope: nothing to write.
                                    Unit
                                }
                            }
                            memory = withContext(Dispatchers.IO) {
                                MemoryState(
                                    projectName = projectName,
                                    projectContent = if (projectName.isEmpty()) "" else projectMemory.readProject(projectName),
                                    projectHasRules = projectName.isNotEmpty() && projectMemory.hasProject(projectName),
                                    globalContent = projectMemory.readGlobal(),
                                    globalHasRules = projectMemory.hasGlobal(),
                                )
                            }
                        }
                    },
                    onRemoveMemory = { scopeName ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                if (scopeName == "project" && projectName.isNotEmpty()) {
                                    projectMemory.removeProject(projectName)
                                } else if (scopeName == "global") {
                                    projectMemory.removeGlobal()
                                } else {
                                    // Neither a project nor the global scope: nothing to remove.
                                    Unit
                                }
                            }
                            memory = withContext(Dispatchers.IO) {
                                MemoryState(
                                    projectName = projectName,
                                    projectContent = if (projectName.isEmpty()) "" else projectMemory.readProject(projectName),
                                    projectHasRules = projectName.isNotEmpty() && projectMemory.hasProject(projectName),
                                    globalContent = projectMemory.readGlobal(),
                                    globalHasRules = projectMemory.hasGlobal(),
                                )
                            }
                        }
                    },
                    onCopyDiagnostics = { copyToClipboard(context, diagnosticsLines.joinToString("\n")) },
                    onRefreshDiagnostics = { loadDiagnostics() },
                    onRestartRuntime = { runtime.resetAndRestart() },
                    // v9.23 GitHub connector: Keystore in, env `key` out. A save
                    // or disconnect restarts the local server so the agent's
                    // environment is correct IMMEDIATELY, not after the next
                    // app launch.
                    githubConnected = githubConnected,
                    onSaveGithubToken = save@{ raw ->
                        if (!ai.opencode.android.security.GithubConnector.looksLikeToken(raw)) return@save false
                        val ok = runCatching {
                            secrets.put(
                                ai.opencode.android.security.GithubConnector.SECRET_NAME,
                                ai.opencode.android.security.GithubConnector.normalize(raw),
                            )
                        }.isSuccess
                        if (ok) {
                            githubConnected = true
                            runtime.resetAndRestart()
                        }
                        ok
                    },
                    onRemoveGithubToken = {
                        runCatching { secrets.delete(ai.opencode.android.security.GithubConnector.SECRET_NAME) }
                        githubConnected = false
                        runtime.resetAndRestart()
                    },
                    // Phase 10: the About / open-source section opens external pages
                    // (upstream project, licence texts, this project's own notices).
                    // The URL itself comes from strings.xml - the UI layer never
                    // compiles a URL literal, which is also what P5-G19 checks for.
                    onOpenUrl = onOpenUrl,
                    // v9.42 (owner): the Projects page's Connect button must
                    // land ON the connectors accordion - opened, and scrolled
                    // into view - not at the top of a long settings page.
                    focusSection = settingsFocus,
                    onBack = {
                        settingsFocus = null
                        route = settingsReturnRoute ?: if (projectName.isEmpty()) ROUTE_WELCOME else ROUTE_CHAT
                        settingsReturnRoute = null
                    },
                )

                // v9.1: the Providers surface - the provider/model/keys sections that
                // used to sit inside Settings, unchanged in behaviour, plus the `+`
                // that opens the manual custom-provider form.
                ROUTE_PROVIDERS -> {
                    // v9.42 (owner): "the Zen models that are automatically
                    // pinned must also stay up to date with updates". Opening
                    // the Providers page re-reads the catalog, so a model the
                    // server added or removed shows (or stops showing) here -
                    // the disk snapshot only ever seeds the FIRST frame.
                    LaunchedEffect(Unit) { repository.refresh() }
                    ProvidersScreen(
                        state = uiState,
                        availability = availability,
                        storedProviderIds = storedIds,
                        hardwareBacked = hardwareBacked,
                        onSetModel = { providerId, modelId -> repository.setModel(providerId, modelId) },
                        onClearModel = { repository.clearModel() },
                        // v9.41 (owner item 22): a thinking-level tap in the Models
                        // card picks the model AND its level in one gesture.
                        onSetThinking = { providerId, modelId, variant ->
                        repository.setModel(providerId, modelId)
                        repository.setThinkingVariant(variant)
                        },
                        onToggleStar = { providerId, modelId, starred ->
                        repository.setStarred(OpenCodeApi.ModelRef(providerId, modelId), starred)
                        },
                        onConnectProvider = { providerId, key, answers -> repository.provisionProvider(providerId, key, secrets, answers) },
                        // v6.1: the keyring (several saved keys per provider, one active).
                        providerKeys = { providerId ->
                        runCatching { container.keyring().entries(providerId) }.getOrDefault(emptyList())
                        },
                        onUseKey = { providerId, slot -> repository.activateProviderKey(providerId, slot) },
                        onDeleteKey = { providerId, slot -> repository.removeProviderKey(providerId, slot) },
                        onAddCustomProvider = { id, name, baseUrl, models, key ->
                        repository.addCustomProvider(id, name, baseUrl, CustomProviderConfig.parseModels(models), key, secrets)
                        },
                        customProviderStatus = uiState.customProviderStatus,
                        customProviders = uiState.customProviders,
                        onRemoveCustomProvider = { id -> repository.removeCustomProvider(id, secrets) },
                        onClearCustomStatus = { repository.clearCustomProviderStatus() },
                        onRevokeKey = { providerId -> repository.revokeProvider(providerId, secrets) },
                        providerSetup = providerSetup,
                        onBack = { route = if (projectName.isEmpty()) ROUTE_WELCOME else ROUTE_CHAT },
                    )
                }

                ROUTE_CHANGES -> {
                    // 2026-12-06: the timeline includes the prompts a restore undid (see timelineView).
                    val view = remember(uiState.transcript, uiState.selectedSession, uiState.selectedInfo?.revertMessageID) {
                        repository.timelineView(uiState.selectedSession)
                    }
                    // 2026-12-05 (owner: Bash edits in the Diff): the server's diff of each finished prompt that ran a shell command.
                    LaunchedEffect(uiState.selectedSession, view) {
                        repository.refreshTurnDiffs(uiState.selectedSession)
                    }
                    // 2026-12-05 (owner: a vertical timeline): every prompt, newest first, with the stages that changed files.
                    // v9.41 (owner item 4): the app-maintained AGENTS.md is not the model editing the user's project - it never
                    // appears as a change row. (The file stays fully real on disk; only the surface is quiet.)
                    val prompts = remember(view, uiState.turnDiffs) {
                        WorkLog.checkpoints(view, uiState.turnDiffs).map { cp ->
                            cp.copy(
                                stages = cp.stages
                                    .map { t ->
                                        t.copy(changes = t.changes.filterNot { ch ->
                                            ai.opencode.android.ui.common.HiddenFromUser.isDiffHidden(ch.file)
                                        })
                                    }
                                    .filter { it.changes.isNotEmpty() },
                            )
                        }
                    }
                    ChangesScreen(
                        projectName = projectName.ifEmpty { stringResource(R.string.projects_title) },
                        turns = remember(prompts) { prompts.flatMap { it.stages } },
                        checkpoints = prompts,
                        restoredFrom = uiState.selectedInfo?.revertMessageID.orEmpty(),
                        timelineEnabled = !uiState.agentRunning,
                        notice = uiState.notice,
                        error = uiState.error,
                        onGoBack = { id -> repository.revertToTurn(id, trimChat) },
                        // REV-03 (owner: a menu on each prompt): fork the session from the history before this prompt.
                        onFork = { id -> repository.forkBefore(id) },
                        trimChat = trimChat,
                        onSetTrimChat = { on ->
                            trimChat = on
                            timelineSettings.trim = on
                        },
                        onReturnToLatest = { repository.returnToLatestTurn() },
                        restoreWarning = uiState.restoreWarning,
                        onRestoreAnyway = { repository.confirmRestoreAnyway() },
                        onDismissRestoreWarning = { repository.dismissRestoreWarning() },
                        // v9.41 (owner item 17): tab page - no navigation button.
                        onBack = null,
                        onSelectTab = { tab -> route = routeForTab(tab) },
                        // 2026-12-03 (desktop parity, REV-01): Keep or Reject a hunk, written to the file at once.
                        hunkActions = ai.opencode.android.ui.changes.HunkActions(
                            setRejected = { change, later, hunk, reject, done -> repository.setHunkRejected(change, later, hunk, reject, done) },
                            rejectedOf = { change -> repository.rejectedHunks(change) },
                            reviewOf = { change, later, done -> repository.reviewOf(change, later, done) },
                            // REV-02: the review goes into the chat's draft; the user reads it and presses Send.
                            // 2026-12-05 (audit F6, F7): the comments are placed on their lines again before they are queued.
                            sendReview = { key, comments ->
                                repository.prepareReview(key, comments) { text ->
                                    // 2026-12-05 (audit F4): remembered until the chat sends a message with this text.
                                    ReviewComments.Queued.add(key, text)
                                    val current = repository.state.value.draft
                                    if (!current.contains(text)) {
                                        repository.setDraft(if (current.isBlank()) text else current + "\n" + text)
                                    }
                                    route = ROUTE_CHAT
                                }
                            },
                        ),
                    )
                }

                ROUTE_TERMINAL -> {
                    val view = remember(uiState.transcript, uiState.selectedSession) {
                        uiState.transcript.session(uiState.selectedSession)
                    }
                    TerminalScreen(
                        projectName = projectName.ifEmpty { stringResource(R.string.projects_title) },
                        commands = remember(view) { WorkLog.commands(view) },
                        // v9.41 (owner item 17): tab page - no navigation button.
                        onBack = null,
                        onSelectTab = { tab -> route = routeForTab(tab) },
                    )
                }

                else -> ChatScreen(
                    state = uiState,
                    scopeFolder = chatFolder,
                    scopeLabel = chatBranch,
                    onTogglePin = { id -> repository.setPinned(id, id !in uiState.pinned) },
                    lockActions = ChatLockActions(
                        locked = uiState.locked,
                        onSet = { id, pw -> repository.setChatLock(id, pw) },
                        onRemove = { id, pw -> repository.removeChatLock(id, pw) },
                    ),
                    moveActions = ChatMoveActions(
                        modeTargetOf = { id -> repository.moveTargetOf(id) },
                        onMoveMode = { id, target, options -> repository.moveChat(id, target, options) },
                        onOpenMove = { id ->
                            moveSession = id
                            route = ROUTE_MOVE
                        },
                        projectTargetsOf = { id -> if (repository.moveTargetOf(id) == AppMode.CHAT) otherProjects else emptyList() },
                        onMoveToProject = { id, dir, options -> repository.moveChatToProject(id, dir, options) },
                    ),
                    onUnlockChat = { id, pw -> repository.unlockChat(id, pw) },
                    onLeaveChat = { repository.relockChats() },
                    runtime = summary,
                    availability = availability,
                    projectName = projectName,
                    githubProject = projectName in githubProjects,
                    onSend = { text ->
                        markEmptyChatSeen()
                        // 2026-12-05 (audit F4): a sent review clears its comments only now.
                        ReviewComments.Queued.sent(text)
                        scope.launch {
                            // 2026-11-30 (owner, live steering): while the agent works, typed text is an
                            // instruction for the running turn. Nothing is stopped or restarted.
                            val now = repository.state.value
                            if (now.busy && !now.awaitingAccept && now.attachments.isEmpty() &&
                                text.isNotBlank() && now.selectedSession.isNotEmpty()
                            ) {
                                store.markUpdated(projectName)
                                repository.steer(text)
                                return@launch
                            }
                            // v9.41 (owner item 6): one unaccepted send at a time -
                            // a second tap while one waits must not double-send
                            // the first. The text moves into the chat as waiting
                            // right here (2026-11-23, owner: Pause takes it back).
                            if (repository.state.value.awaitingAccept) return@launch
                            val seq = repository.beginPrompt(text)
                            // v9.41 (owner item 6) + v9.42 (owner): the agent
                            // is not up? The message goes to the queue (and
                            // shows in the chat as waiting) - the gate below
                            // runs at DRAIN time, so a queued first prompt of
                            // a GitHub project clones just like a live one.
                            if (!summary.ready) {
                                pendingSend = QueuedPrompt(text, seq)
                                return@launch
                            }
                            // If the gate fails, the text goes back into the composer.
                            runCatching { promptGateAndSend(text, seq) }
                                .onFailure { repository.cancelUnacceptedPrompt() }
                        }
                    },
                    onDraftChange = { text -> repository.setDraft(text) },
                    // 2026-11-23 (owner): Pause before the server has the prompt takes it back
                    // into the composer (nothing reaches the model). Once the server has it,
                    // Pause stops the turn as before.
                    onStop = {
                        if (!repository.cancelUnacceptedPrompt()) repository.abort()
                        pendingSend = null
                    },
                    onRetry = { repository.retryLastTurn() },
                    onNewSession = {
                        // v9.28 (owner): sessions never leave the project branch.
                        githubClone.ensureProjectBranch(projectDir)
                        repository.newSession(null)
                    },
                    onOpenSessions = { route = ROUTE_SESSIONS },
                    onOpenProjects = {
                        projects = store.projects()
                        route = ROUTE_PROJECTS
                    },
                    onOpenSettings = { route = ROUTE_SETTINGS },
                    // v9.1: provider management has its own surface behind the menu.
                    onOpenProviders = { route = ROUTE_PROVIDERS },
                    onOpenFiles = {
                        filesPath = ""
                        route = ROUTE_FILES
                    },
                    onOpenChanges = { route = ROUTE_CHANGES },
                    onOpenTerminal = { route = ROUTE_TERMINAL },
                    // v4 item 3: pick a starred model without leaving the chat.
                    onPickModel = { providerId, modelId -> repository.setModel(providerId, modelId) },
                    // Build/plan mode and the model's own thinking level, both
                    // sent with the next prompt (PromptInput.agent / .variant).
                    onPickMode = { mode -> repository.setAgentMode(mode) },
                    onNeedSubagentTokens = { ids -> repository.ensureSubagentTokens(ids) },
                    onSetWorkflow = { on -> repository.setWorkflowOn(on) },
                    githubOn = uiState.githubChats.contains(uiState.selectedSession),
                    onSetGithub = { on -> repository.setGithubChat(on) },
                    githubConnected = githubConnected,
                    onConnectGithub = {
                        settingsFocus = "connectors"
                        route = ROUTE_SETTINGS
                    },
                    customModes = uiState.customModes,
                    activeCustomMode = uiState.activeCustomMode,
                    onPickCustomMode = { id -> repository.selectCustomMode(id) },
                    onSaveCustomMode = { id, name, instructions, steps, senior ->
                        repository.saveCustomMode(id, name, instructions, steps, senior)
                    },
                    onDeleteCustomMode = { id -> repository.deleteCustomMode(id) },
                    onSaveModeProposal = { p -> repository.approveModeProposal(p) },
                    onDismissModeProposal = { id -> repository.dismissModeProposal(id) },
                    undoableCustomModes = uiState.undoableCustomModes,
                    onUndoCustomMode = { id -> repository.undoCustomMode(id) },
                    onPickAppMode = { mode ->
                        // 2026-12-01: Workflow without a workflow chat opens Discovery, not an Agent chat.
                        val selected = repository.setAppMode(mode)
                        if (mode == AppMode.WORKFLOW && !selected) route = ROUTE_WORKFLOWS
                    },
                    onSetAutoAdd = { on -> repository.setWorkflowAutoAdd(on) },
                    onOpenWorkers = { route = ROUTE_WORKERS },
                    onNewWorkflow = { route = ROUTE_WORKFLOWS },
                    onNewIncognito = {
                        githubClone.ensureProjectBranch(projectDir)
                        repository.newIncognitoChat()
                        route = ROUTE_CHAT
                    },
                    workflowChats = uiState.workflowChats,
                    onPickThinking = { variant -> repository.setThinkingVariant(variant) },
                    // v9.19 token saver: upstream /compact - the server summarizes
                    // the history so later turns stop resending the whole transcript.
                    onPermissionReply = { id, reply -> repository.replyPermission(id, reply) },
                    onQuestionSubmit = { id, answers -> repository.replyQuestion(id, answers) },
                    onQuestionSkip = { id -> repository.rejectQuestion(id) },
                    onAttach = { picker.launch(ANY_CONTENT) },
                    // v9.41 (owner item 16): the `+` menu's other two doors.
                    onAttachCamera = { launchCameraCapture() },
                    onAttachPictures = { picturesPicker.launch(arrayOf("image/*")) },
                    // v9.41 (owner item 15): the conversation drawer's own
                    // callbacks (select / rename / delete right from the chat).
                    onSelectSession = { id -> repository.selectSession(id) },
                    onRenameSession = { id, title -> repository.renameSession(id, title) },
                    onDeleteSession = { id -> repository.deleteSession(id) },
                    // v9.41 items 3+6: what the chat shows while a send waits.
                    sendWaitLabel = sendWaitLabel,
                    // v9.42 (owner): the queued message rides the
                    // conversation itself - the user sees their own words the
                    // instant they send, whether or not the agent is up yet.
                    pendingMessage = uiState.unacceptedPrompt.takeIf { uiState.awaitingAccept }
                        ?: uiState.pendingSteer.takeIf { it.isNotBlank() },
                    // v9.41 (owner item 20): the "Say what should exist…" line
                    // belongs to the install's first launch; afterwards it
                    // returns only on one day in thirteen.
                    emptyChatSubtitle = emptyChatFirstLaunch ||
                        (java.time.LocalDate.now().toEpochDay() % 13L == 0L),
                    onRemoveAttachment = { url -> repository.detach(url) },
                    onDismissBanner = { repository.clearBanner() },
                    // v9.35 (owner): the live preview is a chat surface now -
                    // the console sits under the TODO panel and the overlay
                    // morphs circle -> page over the conversation.
                    preview = ai.opencode.android.ui.chat.PreviewUi(
                        phase = previewPhase,
                        url = previewUrl,
                        port = previewPort,
                        reloadStamp = previewReload,
                        flashLabelRes = previewFlashRes,
                        // v9.38 (owner): the overlay's Stop key exists only
                        // when the shown port IS this project's in-process
                        // server - an honest button, not a wish.
                        canStop = previewPort > 0 && previewProjectDir?.let {
                            previewServers[it.absolutePath]
                        }?.let { it.running && it.port == previewPort } == true,
                        // Watch and tap: the pane's project, where .preview/act.json is read.
                        projectDir = previewProjectDir,
                    ),
                    // v9.37 (owner): a project's console shows only ITS ports -
                    // the ones owned by this project (a previous project's still
                    // running server is deliberately invisible here) plus the
                    // target this chat is already previewing.
                    livePorts = livePorts.filter { it == previewPort || portOwners[it] == projectName },
                    onOpenPreviewPort = { port ->
                        openChatPreview("http://127.0.0.1:$port/", port, projectDir)
                    },
                    onPreviewShow = {
                        if (previewUrl.isNotEmpty()) {
                            openChatPreview(previewUrl, previewPort, previewProjectDir)
                        }
                    },
                    onPreviewClose = { closeChatPreview() },
                    onPreviewReload = { previewReload = System.currentTimeMillis() },
                    onPreviewStop = {
                        val dir = previewProjectDir
                        scope.launch { stopProjectPreview(dir) }
                    },
                    onPreviewBrowser = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(previewUrl),
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    onPreviewCapture = { bitmap ->
                        val dir = projectDir
                        if (dir != null) {
                            scope.launch {
                                val outcome = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val folder = File(dir, ".preview")
                                        folder.mkdirs()
                                        File(folder, "latest.png").outputStream().use { out ->
                                            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, out)
                                        }
                                        // v9.36: the pane refresh also keeps
                                        // the agent's cheap view current.
                                        ai.opencode.android.preview.ShotStore.writeAgentJpeg(bitmap, folder)
                                    }
                                }
                                // Silent on purpose (v9.8): the snapshot is the
                                // AGENT'S eye, not a user event.
                                outcome.getOrNull()
                            }
                        }
                    },
                    onPreviewConsole = { line ->
                        val dir = previewProjectDir ?: projectDir
                        if (dir != null) {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        val folder = File(dir, ".preview")
                                        folder.mkdirs()
                                        val log = File(folder, "console.log")
                                        if (log.length() > 64_000) log.writeText("")
                                        log.appendText(line + "\n")
                                    }
                                }
                            }
                        }
                    },
                )
            }
            }
            }
            }
            // The notice bubbles belong to the Diff page: they sit on its top bar, below the status bar. Leaving the page
            // removes them (and their queue), so nothing stays on the screen of another page. Restore and fork keep
            // running in the background; their bubbles leave with the page.
            if (route == ROUTE_CHANGES) {
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                    NoticeBubbles(
                        notice = uiState.notice,
                        tone = uiState.noticeTone,
                        seq = uiState.noticeSeq,
                        progress = uiState.progress,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            } else if (route == ROUTE_CHAT && forkBubble.text.isNotEmpty()) {
                // The one bubble on a chat page: the notice of a fork that has just opened this chat.
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
                    NoticeBubbles(
                        notice = forkBubble.text,
                        tone = NoticeTone.SUCCESS,
                        seq = forkBubble.seq,
                        progress = "",
                        startWithNotice = true,
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }
        }
    }
}

/** v7: one spelling of "which route is that tab" for every tabbed surface. */
private fun routeForTab(tab: ProjectTab): String = when (tab) {
    ProjectTab.CHAT -> ROUTE_CHAT
    ProjectTab.FILES -> ROUTE_FILES
    ProjectTab.CHANGES -> ROUTE_CHANGES
    ProjectTab.TERMINAL -> ROUTE_TERMINAL
}

/** The picker's mime filter: any file the user can point at. */
private const val ANY_CONTENT = "*/*"

/**
 * How much of a file the in-app viewer renders. The point of the screen is to see
 * what the agent wrote, not to be an editor: a 4 MB bundle log would otherwise be
 * handed to one Text composable and stutter the UI. "Save a copy" gives the whole
 * file.
 */
/**
 * Turn a storage action's outcome into one sentence the user can act on. Every
 * branch says what happened to their projects - a move is never silent, and a
 * partial move never reads as success.
 */
/** A worktree request that failed: the server's own message, or a plain sentence with the technical text after it. */
private fun worktreeFailureText(context: Context, t: Throwable): String =
    if (t is OpenCodeApi.ApiException) worktreeNoticeOf(t)
    else context.getString(R.string.worktree_request_failed, t.message.orEmpty())

private fun storageMessageOf(context: Context, result: StorageController.ChangeResult): String =
    when (result.messageKey) {
        StorageController.MessageKey.MOVED ->
            context.resources.getQuantityString(R.plurals.files_storage_moved, result.moved, result.moved, result.from, result.to)
        StorageController.MessageKey.MOVED_SOME_FAILED ->
            context.resources.getQuantityString(R.plurals.files_storage_move_failed, result.moved, result.moved, result.failed)
        StorageController.MessageKey.NOTHING_TO_MOVE ->
            context.getString(R.string.files_storage_nothing_to_move)
        StorageController.MessageKey.FOLDER_UNUSABLE ->
            context.getString(R.string.files_storage_choose_failed, result.detail)
        StorageController.MessageKey.GRANT_NOT_APPLIED ->
            context.getString(R.string.files_storage_grant_not_applied)
    }

/**
 * Where a first run goes once the runtime is up (v4 item 4).
 *
 * A run with a project opens that chat; otherwise the workspace step comes first
 * (one folder, one action - confirming it creates the first project and lands in
 * that project's chat); the persisted answer "the step already ran" is the third
 * case, so an install that was set up once never sees the step again.
 *
 * Both the automatic advance and the Welcome screen's own button call this, because
 * two spellings of one rule is how a screen gets skipped.
 */
/** The shared Documents folder as a folder-picker start point, or null when it cannot be built. */
private fun documentsStartUri(): android.net.Uri? = runCatching {
    android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")
}.getOrNull()

private fun firstRunDestination(projectName: String, workspaceConfirmed: Boolean): String = when {
    projectName.isNotEmpty() -> ROUTE_CHAT
    !workspaceConfirmed -> ROUTE_WORKSPACE
    else -> ROUTE_PROJECTS
}

/** The active location, named the way the storage panel names it. */
private fun storageLabel(paths: RuntimePaths): String = when (paths.mode) {
    ai.opencode.android.runtime.StorageMode.PUBLIC -> RuntimePaths.PUBLIC_PROJECTS_DIR
    ai.opencode.android.runtime.StorageMode.CHOSEN -> paths.workspaces.absolutePath
    ai.opencode.android.runtime.StorageMode.APP_EXTERNAL,
    ai.opencode.android.runtime.StorageMode.INTERNAL -> paths.workspaces.absolutePath
}

private const val FILE_VIEW_LIMIT = 200_000

/** Copy diagnostics to the clipboard without leaving the composable tree. */
private fun copyToClipboard(context: Context, text: String) {
    if (text.isBlank()) return
    runCatching {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText("OpenCode diagnostics", text))
    }
}

/** What a pull request merge produced: the outcome, the pull request's detail afterwards, and the list afterwards. */
private data class MergeDone(
    val outcome: PullGit.MergeOutcome,
    val base: String,
    /** Null once merged: the page goes back to the list, which carries the notice. */
    val detail: PullDetail?,
    val list: List<LocalPulls.Pull>,
)
