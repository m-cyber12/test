package ai.opencode.android.ui.chat

import androidx.compose.material.icons.filled.Search
import ai.opencode.android.client.CustomModeRefusal
import ai.opencode.android.client.ModeProposal
import ai.opencode.android.client.proposalCallID
import ai.opencode.android.client.CustomMode
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import ai.opencode.android.client.NO_CHAT_LOCKS
import ai.opencode.android.client.ChatLockActions
import ai.opencode.android.client.ChatMoveActions
import ai.opencode.android.client.NO_CHAT_MOVES
import ai.opencode.android.client.modeOfSession
import ai.opencode.android.client.AppMode
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Button
import ai.opencode.android.workflow.WorkflowAgents
import ai.opencode.android.workflow.Worker
import ai.opencode.android.R
import ai.opencode.android.client.AgentAvailability
import ai.opencode.android.client.OpenCodeRepository
import ai.opencode.android.client.Transcript
import ai.opencode.android.client.UiError
import ai.opencode.android.ui.common.AvailabilityBanner
import ai.opencode.android.ui.common.rememberLoadingPulse
import ai.opencode.android.ui.common.RedoGlyph
import ai.opencode.android.ui.common.ArrowUpGlyph
import ai.opencode.android.ui.common.AttachClipGlyph
import ai.opencode.android.ui.common.MicGlyph
import ai.opencode.android.ui.common.ProjectTab
import ai.opencode.android.ui.common.ProjectTabs
import ai.opencode.android.ui.common.RuntimeSummary
import ai.opencode.android.client.OpenCodeApi
import ai.opencode.android.client.TodoItem
import ai.opencode.android.client.TodoBoard
import ai.opencode.android.client.ZenPolicy
import ai.opencode.android.ui.projects.sameFolder
import ai.opencode.android.ui.theme.ChatTheme
import ai.opencode.android.ui.theme.MonoSmall
import ai.opencode.android.ui.theme.goldAccentBrush
import ai.opencode.android.ui.theme.goldenBackdrop
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.SolidColor
import kotlinx.coroutines.delay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.max
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.painter.Painter

/**
 * The conversation screen: the app's main surface.
 *
 * It is a pure function of [OpenCodeRepository.UiState] plus a [RuntimeSummary]
 * plus callbacks - no repository, no runtime singleton, no preferences (a static
 * check enforces that, and it is what lets the Phase 6 UI gates render a 300
 * message transcript, a failed turn, a tool call with a diff and a permission ask
 * without a device runtime, a model or a key).
 *
 * Layout decisions worth stating:
 *   * the transcript is a real [LazyColumn] with stable keys, so a long
 *     conversation composes only what is on screen;
 *   * blocking asks (permissions, questions) are pinned above the composer rather
 *     than dropped into the scroll: upstream blocks the turn on them, so hiding
 *     one behind a scroll position would strand the agent;
 *   * the list pins to the newest turn while the user is at the bottom and stops
 *     pinning the moment they scroll up, with a "N new" affordance to jump back;
 *   * the composer is disabled only when the LOCAL agent cannot take a prompt. A
 *     provider failure leaves it enabled on purpose: the app is fine, and the way
 *     out is another attempt or a fixed key.
 */
@Composable
fun ChatScreen(
    state: OpenCodeRepository.UiState,
    /** 2026-12-01 (item 11): pin or unpin a chat from the drawer. */
    onTogglePin: (String) -> Unit = {},
    /** 2026-12-01 (item 11): chat locks; unlocking the open chat; leaving the chat screen (locks again). */
    lockActions: ChatLockActions = NO_CHAT_LOCKS,
    moveActions: ChatMoveActions = NO_CHAT_MOVES,
    onUnlockChat: (String, String) -> Boolean = { _, _ -> true },
    onLeaveChat: () -> Unit = {},
    runtime: RuntimeSummary,
    availability: AgentAvailability,
    projectName: String,
    onSend: (String) -> Unit,
    onDraftChange: (String) -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    /**
     * v9.42 (owner): the message the user already sent while the agent is
     * still starting. It is IN the conversation - their own words, on screen -
     * and reaches the model the moment the app is ready. Submission has to
     * feel like a fully initialized app, not a disabled one.
     */
    pendingMessage: String? = null,
    onNewSession: () -> Unit,
    onOpenSessions: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenSettings: () -> Unit,
    /** v9.1: providers manage themselves on their own surface; defaulted so the gates' call sites stay valid. */
    onOpenProviders: () -> Unit = onOpenSettings,
    onOpenFiles: () -> Unit = {},
    /** v7 redesign: the Changes and Terminal tabs under the project header. */
    onOpenChanges: () -> Unit = {},
    onOpenTerminal: () -> Unit = {},
    // v9.41 (owner item 15): the conversation drawer switches/renames/deletes
    // sessions itself - the same callbacks the full-page panel gets, wired to
    // the same repository calls. Defaults keep every existing call site (and
    // gate) compiling untouched.
    onSelectSession: (String) -> Unit = {},
    onRenameSession: (String, String) -> Unit = { _, _ -> },
    onDeleteSession: (String) -> Unit = {},
    // v9.41 (owner item 16): the `+` opens a three-button menu first; Camera
    // and Pictures get their own launchers, Files keeps the old `onAttach`.
    onAttachCamera: () -> Unit = {},
    onAttachPictures: () -> Unit = {},
    // v9.41 (owner items 3+6): one quiet line while a send waits behind the
    // agent boot or a GitHub refresh. Empty string = no line at all.
    sendWaitLabel: String = "",
    // v9.41 (owner item 20): null keeps the built-in rule ("first chat of the
    // project"); AppRoot overrides it with the install-first-launch decision.
    emptyChatSubtitle: Boolean? = null,
    /** v4 item 3: pick one of the starred models without a trip to Settings. */
    onPickModel: (String, String) -> Unit = { _, _ -> },
    /** Build/plan: which built-in agent the next prompt runs as. */
    onPickMode: (String) -> Unit = {},
    /** Workflow: opens the Workers page (2026-11-29, owner). */
    onOpenWorkers: () -> Unit = {},
    /** 2026-12-01 (owner): the mode menu at the top of the drawer. */
    onPickAppMode: (AppMode) -> Unit = {},
    /** 2026-12-02 (slice 5): custom modes, and the one a new chat starts in (null = plain Agent). */
    customModes: List<CustomMode> = emptyList(),
    activeCustomMode: String? = null,
    onPickCustomMode: (String?) -> Unit = {},
    onSaveCustomMode: (String?, String, String, Int?, Boolean) -> CustomModeRefusal? = { _, _, _, _, _ -> null },
    onDeleteCustomMode: (String) -> Unit = {},
    /** 2026-12-02 (slice 5, Phase B): the model's proposed mode waits for Save. Nothing changes before it. */
    onSaveModeProposal: (ModeProposal) -> CustomModeRefusal? = { null },
    onDismissModeProposal: (String) -> Unit = {},
    undoableCustomModes: Set<String> = emptySet(),
    onUndoCustomMode: (String) -> CustomModeRefusal? = { null },
    /** 2026-11-30 (owner): New offers Conversation or Workflow; the map says which chats are workflow chats. */
    onNewWorkflow: () -> Unit = {},
    onNewIncognito: () -> Unit = {},
    workflowChats: Map<String, ai.opencode.android.workflow.WorkflowChatRef> = emptyMap(),
    /** Subagent cards: asks for the token totals of these child sessions (once each). */
    onNeedSubagentTokens: (List<String>) -> Unit = {},
    onSetWorkflow: (Boolean) -> Unit = {},
    onSetAutoAdd: (Boolean) -> Unit = {},
    /** 2026-12-01 (owner, item 6): GitHub access on for this chat (temporary, per chat). */
    githubOn: Boolean = false,
    onSetGithub: (Boolean) -> Unit = {},
    /** 2026-12-03 (owner, item 6): whether GitHub is connected; when not, Plan/Build shows Connect. */
    githubConnected: Boolean = false,
    onConnectGithub: () -> Unit = {},
    /** The reasoning-variant id for the next prompt; "" = model default. */
    onPickThinking: (String) -> Unit = {},
    /** v9.19 token saver: upstream /compact - summarize the history server-side. */
    onPermissionReply: (String, String) -> Unit,
    onQuestionSubmit: (String, List<List<String>>) -> Unit,
    onQuestionSkip: (String) -> Unit,
    /** v9.31 (owner): GitHub projects carry the mark in the menu tile too. */
    githubProject: Boolean = false,
    onAttach: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onDismissBanner: () -> Unit,
    /**
     * v9.35 (owner): the live preview moved into the chat - a console card
     * directly below the TODO panel (port visible, Reload/Close, the door
     * while closed) and a full-screen morph overlay above everything.
     */
    preview: PreviewUi = PreviewUi(),
    livePorts: List<Int> = emptyList(),
    onOpenPreviewPort: (Int) -> Unit = {},
    onPreviewClose: () -> Unit = {},
    onPreviewReload: () -> Unit = {},
    /** v9.38 (owner): stop THIS project's preview server from the overlay. */
    onPreviewStop: () -> Unit = {},
    onPreviewBrowser: () -> Unit = {},
    onPreviewCapture: (android.graphics.Bitmap) -> Unit = {},
    onPreviewConsole: (String) -> Unit = {},
    /** v9.35.4: tapping the live console bar re-opens the preview morph. */
    onPreviewShow: () -> Unit = {},
    modifier: Modifier = Modifier,
    now: Long = System.currentTimeMillis(),
    listState: LazyListState = rememberLazyListState(),
    /** 2026-12-19 (owner): the folder whose chats the drawer lists, and the branch's name for its title. */
    scopeFolder: String = "",
    scopeLabel: String = "",
) {
    val messages = state.messages
    // 2026-12-01 (owner): the drawer lists only this mode's sessions.
    val modeSessions = remember(state.sessions, state.workflowChats, state.chatSessions, state.appMode) {
        state.sessions.filter { modeOfSession(it.id, state.workflowChats, state.chatSessions) == state.appMode }
    }
    val sessionTitle = state.selectedInfo?.title?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.chat_untitled)
    val projectLabel = projectName.ifEmpty { stringResource(R.string.projects_title) }
    val projectsDescription = stringResource(R.string.chat_open_projects)

    // v9.35.6 (owner): the circle morph is gone - the preview page arrives
    // with one simple finite fade. The console only hides while the overlay
    // owns the screen.

    // v9.41 (owner item 15): the hamburger opens a ChatGPT-style side drawer -
    // it covers part of the screen with the current project's conversations in
    // it; it is not a popup. State lives here (not in the header) because the
    // header only holds the button that opens it.
    var drawerOpen by remember { mutableStateOf(false) }
    // 2026-12-02 (owner, item 9): where the last prompt and the input sit, for the capsule's flight.
    val promptFlight = remember { PromptFlightAnchors() }
    // v10 (owner): the drawer is full-screen now, so the system back gesture is
    // its close control (the scrim it used to tap is covered).
    BackHandler(enabled = drawerOpen) { drawerOpen = false }

    // v9.35: root is a Box now - the conversation column underneath, the
    // preview page overlay on top of EVERYTHING (header, tabs included).
    Box(
        modifier = modifier
            .fillMaxSize()
            // v9: the whole conversation floats over true black that settles
            // into a faint golden bloom at the base (a static brush - the
            // glow never animates). Header, composer and tab bar are
            // transparent so the one backdrop runs edge to edge.
            .background(goldenBackdrop())
            .semantics { testTag = "chat_screen" },
    ) {
    Column(Modifier.fillMaxSize()) {
        // v9 premium pass, after the Gemini reference: ONE header row - the
        // hamburger leads, the model capsule sits beside it, the status orb
        // holds the far right. The project/session identity moved INSIDE the
        // hamburger menu (glass card at its very top), so the row above the
        // conversation carries exactly three quiet controls and nothing else.
        // v9.41 (owner item 22): every Zen model belongs to the quick switch's
        // "Free Models" group - free needs no starring to be reachable. The
        // variants lookup answers for ANY listed model from the same catalog
        // snapshot the repository already holds.
        // ZenPolicy: while Zen is "coming soon" the quick switch lists no Zen model.
        // 2026-11-30: the lists come from quickCatalogOf, shared with Create Custom Workflow.
        val quick = remember(state.providers) { quickCatalogOf(state.providers) }
        val freeQuick = quick.free
        val providerGroups = quick.groups
        val variantsOf = quick.variantsOf
        ChatHeader(
            onOpenMenu = { drawerOpen = true },
            busy = state.agentRunning && !turnFailed(state.turnError),
            availability = availability,
            model = state.model,
            starred = state.starredModels.filterNot { ZenPolicy.hidden(it.providerID) },
            thinkingVariants = state.providers?.variantsOf(state.model) ?: emptyList(),
            thinkingVariant = state.thinkingVariant,
            agentMode = state.agentMode,
            appMode = state.appMode,
            onPickModel = onPickModel,
            onPickMode = onPickMode,
            workflowWorkers = state.workflowWorkers,
            workflowOn = state.workflowOn,
            workflowAutoAdd = state.workflowAutoAdd,
            onSetWorkflow = onSetWorkflow,
            onSetAutoAdd = onSetAutoAdd,
            githubOn = githubOn,
            onSetGithub = onSetGithub,
            githubConnected = githubConnected,
            onConnectGithub = onConnectGithub,
            githubAvailable = !githubProject,
            onOpenWorkers = onOpenWorkers,
            onPickThinking = onPickThinking,
            onOpenProjects = onOpenProjects,
            onNewSession = onNewSession,
            onOpenSettings = onOpenSettings,
            onOpenProviders = onOpenProviders,
            modelsLoading = state.providers == null,
            freeModels = freeQuick,
            providerGroups = providerGroups,
            variantsOf = variantsOf,
        )

        StatusArea(state = state, runtime = runtime, availability = availability, onDismissBanner = onDismissBanner)

        // 2026-12-02 (slice 5, Phase B): one proposed mode at a time, above the conversation.
        val modeProposal = remember(state.selected, state.handledProposals, state.customModes, state.appMode) {
            state.modeProposals.firstOrNull()
        }
        modeProposal?.let { proposal ->
            key(proposal.proposalCallID()) {
                ModeProposalBanner(
                    proposal = proposal,
                    onSave = onSaveModeProposal,
                    onDismiss = onDismissModeProposal,
                )
            }
        }

        // v9.41 (owner items 3+6): the "waiting" line - shown while a send
        // waits behind the agent boot or a repo refresh. One finite, quiet
        // label; the composer stays usable.
        if (sendWaitLabel.isNotEmpty()) {
            Text(
                text = sendWaitLabel,
                style = MaterialTheme.typography.labelMedium,
                color = ChatTheme.chat.muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 2.dp)
                    .semantics { testTag = "send_wait_note" },
            )
        }

        // v9.35 (owner): the preview console sits DIRECTLY below the TODO
        // panel - a clone of its rounded container, asking "See What You've
        // Made" (v9.37); the door while nothing is live. While the overlay
        // owns the screen the console hides.
        LivePreviewConsole(
            preview = preview,
            livePorts = livePorts,
            onOpenPort = onOpenPreviewPort,
            onShow = onPreviewShow,
            modifier = Modifier
                .alpha(if (preview.phase == PreviewState.CLOSED) 1f else 0f),
        )

        // v9.32 (owner): questions render INLINE in the chat - a small card at
        // the tail of the transcript, right below whatever the agent just said.
        // For a plan that means directly below the plan text, so the user can
        // read the whole plan and then decide (the old sheet pinned the card
        // over the composer and HID the plan it asked about). Permissions stay
        // in the AskArea sheet - they are interruptions, not conversation.
        //
        // v9.34 (owner: "when the user approves, the model sees the answer and
        // CONTINUES working - don't stop it, don't send a prompt"). The plan
        // approval is upstream's own `plan_exit` tool now (experimental plan
        // mode): the plan agent calls it, plan_exit asks the Yes/No question
        // rendered here, and a "Yes" makes the SERVER append a synthetic
        // build-agent message so the same turn keeps running with build
        // permissions. The app's only job left is cosmetic: flip the visible
        // mode chip to Build so the next prompt the USER types also builds.
        val pendingQuestion = state.pendingQuestions.firstOrNull()
        val subagentIDs = remember(messages) {
            messages.flatMap { it.parts }
                .filter { it.tool == "subagent" && (it.status == "completed" || it.status == "error") }
                .mapNotNull { subagentSessionID(it) }
                .distinct()
        }
        LaunchedEffect(subagentIDs) {
            if (subagentIDs.isNotEmpty()) onNeedSubagentTokens(subagentIDs)
        }
        CompositionLocalProvider(LocalSubagentInfo provides SubagentInfo(state.workflowWorkers, state.subagentTokens)) {
        if (state.selectedSession.isNotEmpty() && state.selectedSession in state.incognitoSessions) IncognitoNotice()
        TranscriptPane(
            messages = messages,
            promptFlight = promptFlight,
            orphanError = orphanTurnError(state),
            // v9.35 (owner): the typed subtitle belongs ONLY to the first chat
            // of a freshly created project - later chats go straight to tips.
            chatMode = state.appMode == AppMode.CHAT,
            workflowName = if (state.appMode == AppMode.WORKFLOW) state.workflowChats[state.selectedSession]?.name else null,
            // 2026-12-01 (owner, item 2): the current model's catalog name beside the icon, as the header shows it.
            fallbackModel = state.model?.let { ref ->
                (freeQuick + providerGroups.flatMap { it.models }).firstOrNull { it.ref == ref }?.label
            }.orEmpty().ifEmpty { state.model?.let { "${it.providerID}/${it.bareModelID}" }.orEmpty() },
            modeGlyph = if (state.appMode != AppMode.AGENT) modeGlyphRes(state.appMode) else null,
            firstChatOfProject = emptyChatSubtitle ?: (state.sessions.size <= 1),
            busy = state.agentRunning && !turnFailed(state.turnError),
            now = now,
            listState = listState,
            onRetry = if (state.canRetryTurn) onRetry else null,
            question = pendingQuestion,
            onQuestionSubmit = { id, answers ->
                onQuestionSubmit(id, answers)
                val q = pendingQuestion
                if (state.agentMode == OpenCodeRepository.AGENT_PLAN &&
                    q != null && q.id == id && isPlanExitQuestion(q) &&
                    answers.any { group -> group.any { it.equals("Yes", ignoreCase = true) } }
                ) {
                    onPickMode(OpenCodeRepository.AGENT_BUILD)
                }
            },
            onQuestionSkip = onQuestionSkip,
            modifier = Modifier.weight(1f),
        )
        }

        AskArea(
            asks = state.pendingAsks,
            onPermissionReply = onPermissionReply,
        )

        Composer(
            pending = pendingMessage.orEmpty(),
            // 2026-12-01 (owner, item 10): files and images can be sent with no text.
            hasAttachments = state.attachments.isNotEmpty(),
            // 2026-12-03 (owner, item 5): the attachments sit inside the input, above the prompt text.
            attachments = state.attachments,
            onRemoveAttachment = onRemoveAttachment,
            draft = state.draft,
            onDraftChange = onDraftChange,
            onSend = { onSend(state.draft) },
            onStop = onStop,
            onAttach = onAttach,
            onAttachCamera = onAttachCamera,
            onAttachPictures = onAttachPictures,
            // 2026-11-20 (owner, bug): Send becomes Stop whenever the server reports the agent
            // working. A failure of an earlier turn must not hide it (the turn-error guard only
            // covers the working indicators above).
            // 2026-11-23 (owner): while a prompt is not yet with the server, the same control
            // is Pause (it takes the prompt back into the composer).
            busy = state.busy || state.awaitingAccept,
            canSend = UiError.canSend(availability),
            // 2026-11-21 (owner): no model selected (a fresh install) means no send. The button is
            // disabled; no text is shown (owner, 2026-11-22).
            hasModel = state.model != null,
            promptFlight = promptFlight,
        )

        // v8: the project surfaces live in a bottom bar now (owner's decision:
        // thumb-reachable). Same tags, same callbacks as the v7 top strip.
        if (state.appMode != AppMode.CHAT) ProjectTabs(
            current = ProjectTab.CHAT,
            onSelect = { tab ->
                when (tab) {
                    ProjectTab.FILES -> onOpenFiles()
                    ProjectTab.CHANGES -> onOpenChanges()
                    ProjectTab.TERMINAL -> onOpenTerminal()
                    ProjectTab.CHAT -> Unit
                }
            },
        )
    }
    // 2026-12-02 (owner, item 9): the capsule of a restored prompt flies from the chat into the input.
    PromptFlightLayer(anchors = promptFlight, seq = state.promptFlightSeq, text = state.promptFlightText)
    // 2026-12-01 (item 11): a locked chat shows only its lock until the password is given.
    DisposableEffect(Unit) { onDispose { onLeaveChat() } }
    if (state.selectedSession.isNotEmpty() && state.selectedSession in state.locked && state.selectedSession !in state.unlocked) {
        ChatLockGate(key = state.selectedSession, onUnlock = { pw -> onUnlockChat(state.selectedSession, pw) })
    }
    // v9.41 (owner item 15): the conversation drawer, above everything.
    ChatConversationDrawer(
        open = drawerOpen,
        pinned = state.pinned,
        draftChats = state.draftChats,
        onTogglePin = onTogglePin,
        lockActions = lockActions,
        moveActions = moveActions,
        onDismiss = { drawerOpen = false },
        projectLabel = projectLabel,
        projectsDescription = projectsDescription,
        githubProject = githubProject,
        sessionTitle = sessionTitle,
        sessions = modeSessions,
        scopeFolder = scopeFolder,
        scopeLabel = scopeLabel,
        appMode = state.appMode,
        onPickAppMode = { mode -> drawerOpen = false; onPickAppMode(mode) },
        customModes = customModes,
        activeCustomMode = activeCustomMode,
        onPickCustomMode = { id -> drawerOpen = false; onPickCustomMode(id) },
        onSaveCustomMode = onSaveCustomMode,
        onDeleteCustomMode = onDeleteCustomMode,
        undoableCustomModes = undoableCustomModes,
        onUndoCustomMode = onUndoCustomMode,
        selectedSession = state.selectedSession,
        transcript = state.transcript,
        now = now,
        ready = runtime.ready,
        sessionsLoaded = state.sessionsLoaded,
        onOpenProjects = { drawerOpen = false; onOpenProjects() },
        onNewSession = { drawerOpen = false; onNewSession() },
        onNewWorkflow = { drawerOpen = false; onNewWorkflow() },
        onNewIncognito = { drawerOpen = false; onNewIncognito() },
        workflowChats = workflowChats,
        onOpenProviders = { drawerOpen = false; onOpenProviders() },
        onOpenSettings = { drawerOpen = false; onOpenSettings() },
        onSelect = { id -> drawerOpen = false; onSelectSession(id) },
        onRename = onRenameSession,
        onDelete = onDeleteSession,
    )

    // v9.35: the morph overlay composes last, above the whole column.
    if (preview.phase != PreviewState.CLOSED) {
        ChatPreviewOverlay(
            preview = preview,
            onClose = onPreviewClose,
            onBrowser = onPreviewBrowser,
            onReload = onPreviewReload,
            onCapture = onPreviewCapture,
            onConsole = onPreviewConsole,
            onStop = onPreviewStop,
        )
    }
    }
}

// ---- header -----------------------------------------------------------------

/**
 * The v9 chat header, after the Gemini reference: one row. The hamburger menu
 * leads on the left; the model capsule sits beside it; the status orb holds
 * the far right. The project/session identity (the code-glyph tile and both
 * names) lives INSIDE the menu now, as a glass card at its very top - tapping
 * it opens the project list, exactly as the old header block did. Every tag,
 * label and callback the gates and the driver navigate by is the v8 set:
 * `chat_menu`, `new_session`, `open_settings`, `model_quick_switch`,
 * `chat_status_pill` - plus the mode switch (`mode_switch`) to the left of
 * the status orb.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ChatHeader(
    busy: Boolean,
    /** v9.41 (owner item 15): opens the conversation drawer. */
    onOpenMenu: () -> Unit,
    availability: AgentAvailability,
    model: OpenCodeApi.ModelRef?,
    starred: List<OpenCodeApi.ModelRef>,
    thinkingVariants: List<String>,
    thinkingVariant: String,
    agentMode: String,
    onPickModel: (String, String) -> Unit,
    onPickMode: (String) -> Unit,
    /** 2026-12-01: Agent, Chat or Workflow. Chat has no Plan/Build or Super agent; Workflow has no Super agent. */
    appMode: AppMode = AppMode.AGENT,
    workflowWorkers: List<Worker> = emptyList(),
    workflowOn: Boolean = false,
    workflowAutoAdd: Boolean = false,
    onOpenWorkers: () -> Unit = {},
    onSetWorkflow: (Boolean) -> Unit = {},
    onSetAutoAdd: (Boolean) -> Unit = {},
    githubOn: Boolean = false,
    onSetGithub: (Boolean) -> Unit = {},
    githubConnected: Boolean = false,
    onConnectGithub: () -> Unit = {},
    /** False in GitHub projects (they already work on GitHub) and in Chat. */
    githubAvailable: Boolean = false,
    onPickThinking: (String) -> Unit,
    // v9.41 (owner item 22): the quick switch also lists the FREE models (Zen)
    // and knows each listed model's thinking variants for its inline picker.
    freeModels: List<QuickModel> = emptyList(),
    /** v11: connected providers (pinned under Zen) and the rest, folded. */
    providerGroups: List<QuickProvider> = emptyList(),
    variantsOf: (String, String) -> List<String> = { _, _ -> emptyList() },
    onOpenProjects: () -> Unit,
    onNewSession: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProviders: () -> Unit,
    /** v9.42 (owner): the catalog has not arrived yet - the capsule says so. */
    modelsLoading: Boolean = false,
) {
    val chat = ChatTheme.chat
    // One sheet for the header: the model capsule opens its Model tab, the Build/Plan capsule its Setup tab.
    val sheet = rememberModelSetupSheetState()
    val newLabel = stringResource(R.string.chat_new_conversation)
    // The catalog's display name for the current model (the capsule shows only this).
    val currentName = remember(model, freeModels, providerGroups) {
        model?.let { ref ->
            (freeModels + providerGroups.flatMap { it.models }).firstOrNull { it.ref == ref }?.label
        }.orEmpty()
    }
    val settingsLabel = stringResource(R.string.chat_open_settings)
    val providersLabel = stringResource(R.string.chat_open_providers)
    val menuLabel = stringResource(R.string.chat_open_menu)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // v9.41 (owner item 15): the hamburger no longer pops a dropdown - it
        // opens the conversation drawer hosted by the screen root. The identity
        // card and every action that lived in this menu moved into the drawer,
        // tag for tag. The circle itself is byte-identical (v9.6 size rule).
        Surface(
            onClick = onOpenMenu,
            color = chat.toolContainer,
            shape = CircleShape,
            border = BorderStroke(1.dp, chat.toolBorder),
            modifier = Modifier
                .size(36.dp)
                .semantics { testTag = "chat_menu" },
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    Icons.Filled.Menu,
                    contentDescription = menuLabel,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        // v9.41 (owner item 9): one gap everywhere - the old row mixed 6dp and
        // 8dp, which is what made the pieces read as uneven.
        Spacer(Modifier.width(8.dp))
        // Models are starred on the Providers surface now, so the quick
        // switch's manage entry leads there (in the gates the two callbacks
        // are the same lambda, which keeps the U10 contract meaningful).
        // v9.4 (owner's bug 5): the capsule owns the flexible middle of the
        // row and shrinks FIRST - a long model name ellipsizes inside it
        // instead of shoving the mode switch and the status orb off screen.
        // Nothing left the header; the fixed-size pieces are simply laid out
        // after the only elastic one.
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            ModelQuickSwitch(
                current = model,
                currentName = currentName,
                starred = starred,
                onPick = onPickModel,
                onOpenSettings = onOpenProviders,
                variants = thinkingVariants,
                activeVariant = thinkingVariant,
                onPickVariant = onPickThinking,
            
                freeModels = freeModels,
                variantsOf = variantsOf,
                modelsLoading = modelsLoading,
                providerGroups = providerGroups,
                sheet = sheet,
            )
        }
        if (appMode != AppMode.CHAT) {
            Spacer(Modifier.width(8.dp))
            ModeSwitch(agentMode = agentMode, sheet = sheet)
            Spacer(Modifier.width(8.dp))
        }
        // The one sheet of the header. Chat has no Build/Plan, so its sheet has only the Model tab.
        ModelSetupSheet(
            state = sheet,
            hasSetup = appMode != AppMode.CHAT,
            modelContent = { close ->
                ModelListSheetBody(
                    current = model,
                    modelsLoading = modelsLoading,
                    starred = starred,
                    freeModels = freeModels,
                    allModels = freeModels + providerGroups.flatMap { it.models },
                    variantsOf = variantsOf,
                    variants = thinkingVariants,
                    activeVariant = thinkingVariant,
                    onPickVariant = onPickThinking,
                    onPick = onPickModel,
                    onOpenSettings = onOpenProviders,
                    close = close,
                )
            },
            setupContent = { close ->
                ModeSetupBody(
                    agentMode = agentMode,
                    workers = workflowWorkers,
                    workflowOn = workflowOn,
                    autoAdd = workflowAutoAdd,
                    showSuper = appMode == AppMode.AGENT,
                    onPickMode = onPickMode,
                    onSetWorkflow = onSetWorkflow,
                    onSetAutoAdd = onSetAutoAdd,
                    onOpenWorkers = onOpenWorkers,
                    githubOn = githubOn,
                    onSetGithub = onSetGithub,
                    githubConnected = githubConnected,
                    onConnectGithub = onConnectGithub,
                    showGithub = githubAvailable && appMode != AppMode.CHAT,
                    close = close,
                )
            },
        )
        StatusOrb(busy = busy, availability = availability)
    }
}

// v9.31 (owner): PlanApproveBar REMOVED - it appeared after any first
// plan-mode reply even when no plan existed. The confirmation is the model's
// own question-tool ask now; see the AskArea wiring above.

/**
 * The build/plan switch: a glass capsule to the LEFT of the status orb, one word - Build or Plan.
 * Tapping opens the sheet: Build and Plan, then the Workflow switch (2026-11-28, owner: a switch
 * that works with Build and Plan). When Workflow is on (2026-11-29, owner) the sheet shows the
 * workers as plain name cards, a Configure button to the Workers page, and the auto-add option.
 */
@Composable
private fun ModeSwitch(
    agentMode: String,
    sheet: ModelSetupSheetState,
) {
    val chat = ChatTheme.chat
    val plan = agentMode == OpenCodeRepository.AGENT_PLAN
    val currentLabel = stringResource(if (plan) R.string.chat_mode_plan else R.string.chat_mode_build)
    val switchLabel = stringResource(R.string.chat_mode_switch, currentLabel)
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(chat.toolContainer)
                .border(1.dp, chat.toolBorder, RoundedCornerShape(50))
                .clickable { sheet.show(ModelSetupSheetState.SETUP_TAB) }
                .heightIn(min = 36.dp)
                .padding(horizontal = 13.dp)
                .semantics {
                    testTag = "mode_switch"
                    role = Role.Button
                    contentDescription = switchLabel
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 2026-12-02 (owner, item 5): the Agent mode icon sits beside its label.
            Icon(
                painter = painterResource(modeIconRes(AppMode.AGENT)),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(16.dp).clearAndSetSemantics { },
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

/**
 * The Setup tab of the one sheet (the tabbed design): Mode (Build and Plan), Integrations (GitHub, where it
 * applies) and Advanced (Super agent, with its workers and auto-add in Agent mode). The rows are the ones the
 * Build/Plan sheet already had; their function is unchanged.
 */
@Composable
internal fun ModeSetupBody(
    agentMode: String,
    workers: List<Worker>,
    workflowOn: Boolean,
    autoAdd: Boolean,
    showSuper: Boolean,
    onPickMode: (String) -> Unit,
    onSetWorkflow: (Boolean) -> Unit,
    onSetAutoAdd: (Boolean) -> Unit,
    onOpenWorkers: () -> Unit,
    githubOn: Boolean,
    onSetGithub: (Boolean) -> Unit,
    githubConnected: Boolean,
    onConnectGithub: () -> Unit,
    showGithub: Boolean,
    close: () -> Unit,
) {
    val chat = ChatTheme.chat
    val plan = agentMode == OpenCodeRepository.AGENT_PLAN
    val buildTitle = stringResource(R.string.chat_mode_build)
    val planTitle = stringResource(R.string.chat_mode_plan)
    val divider = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(top = 8.dp, bottom = 16.dp),
    ) {
        SetupSectionLabel(stringResource(R.string.chat_setup_mode))
        ModeCard(
            icon = Icons.Filled.Build,
            title = buildTitle,
            body = stringResource(R.string.chat_mode_build_body),
            active = !plan,
            onClick = {
                close()
                onPickMode(OpenCodeRepository.AGENT_BUILD)
            },
            modifier = Modifier.semantics {
                testTag = "mode_pick_build"
                contentDescription = buildTitle
            },
        )
        ModeCard(
            icon = Icons.Filled.Create,
            title = planTitle,
            body = stringResource(R.string.chat_mode_plan_body),
            active = plan,
            onClick = {
                close()
                onPickMode(OpenCodeRepository.AGENT_PLAN)
            },
            modifier = Modifier.semantics {
                testTag = "mode_pick_plan"
                contentDescription = planTitle
            },
        )
        if (showGithub) {
            SetupSectionLabel(stringResource(R.string.chat_setup_integrations))
            GitHubModeRow(
                connected = githubConnected,
                on = githubOn,
                onSet = onSetGithub,
                onConnect = {
                    close()
                    onConnectGithub()
                },
            )
        }
        if (showSuper) {
            SetupSectionLabel(stringResource(R.string.chat_setup_advanced))
            SwitchRow(
                title = stringResource(R.string.chat_mode_workflow),
                body = stringResource(R.string.chat_mode_workflow_body),
                checked = workflowOn,
                onCheckedChange = onSetWorkflow,
                tagName = "workflow_switch",
            )
            if (workflowOn) {
                WorkersStrip(
                    workers = workers,
                    onConfigure = {
                        close()
                        onOpenWorkers()
                    },
                )
                HorizontalDivider(divider, color = chat.toolBorder)
                SwitchRow(
                    title = stringResource(R.string.chat_mode_auto_add_title),
                    body = stringResource(R.string.chat_mode_auto_add_body),
                    checked = autoAdd,
                    onCheckedChange = onSetAutoAdd,
                    tagName = "workflow_auto_add",
                )
            }
        }
    }
}

/** A small muted heading over a group of rows in the Setup tab. */
@Composable
private fun SetupSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = ChatTheme.chat.muted,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

/** A title, a line of body text and a switch on the right (the Workflow and auto-add rows). */
@Composable
private fun SwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tagName: String,
) {
    val chat = ChatTheme.chat
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = chat.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { testTag = tagName },
        )
    }
}

/**
 * GitHub in Plan/Build (2026-12-03, owner, item 6): the GitHub mark, then a Connect button while GitHub is not
 * connected, or the per-chat switch once it is. The switch's state is saved per chat by the repository.
 */
@Composable
private fun GitHubModeRow(
    connected: Boolean,
    on: Boolean,
    onSet: (Boolean) -> Unit,
    onConnect: () -> Unit,
) {
    val chat = ChatTheme.chat
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .semantics { testTag = "github_row" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_github_mark),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp).clearAndSetSemantics { },
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.chat_mode_github), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(
                    if (connected) R.string.chat_mode_github_body else R.string.chat_mode_github_connect_body,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
            )
        }
        Spacer(Modifier.width(12.dp))
        if (connected) {
            Switch(
                checked = on,
                onCheckedChange = onSet,
                modifier = Modifier.semantics { testTag = "github_switch" },
            )
        } else {
            OutlinedButton(
                onClick = onConnect,
                modifier = Modifier.heightIn(min = 40.dp).semantics { testTag = "github_connect" },
            ) {
                Text(stringResource(R.string.chat_mode_github_connect))
            }
        }
    }
}

/**
 * The workers under the Workflow switch (2026-11-29, owner): rectangular cards with the name only,
 * laid out two to a row, and a small Configure button that opens the Workers page.
 */
@Composable
private fun WorkersStrip(
    workers: List<Worker>,
    onConfigure: () -> Unit,
) {
    val chat = ChatTheme.chat
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.workflow_workers_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onConfigure,
                modifier = Modifier.semantics { testTag = "workers_configure" },
            ) {
                Text(stringResource(R.string.workers_configure), style = MaterialTheme.typography.labelLarge)
            }
        }
        if (workers.isEmpty()) {
            Text(
                text = stringResource(R.string.workflow_workers_empty),
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
            )
        } else {
            workers.chunked(2).forEach { pair ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { worker ->
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(chat.toolContainer)
                                .border(1.dp, chat.toolBorder, shape)
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = worker.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = chat.onToolContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * One mode as a card (the design's Build and Plan cards): an icon tile, the name, a line of what the mode does,
 * and a gold check or an open ring. The active card has the raised fill and the gold edge.
 */
@Composable
private fun ModeCard(
    icon: ImageVector,
    title: String,
    body: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chat = ChatTheme.chat
    val gold = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(20.dp)
    val goldGradient = Brush.verticalGradient(listOf(chat.goldBright, chat.goldDeep))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .clip(shape)
            .background(if (active) chat.toolContainer else MaterialTheme.colorScheme.surface)
            .border(1.dp, if (active) gold.copy(alpha = 0.4f) else chat.toolBorder, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp)
            .then(modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (active) goldGradient else Brush.verticalGradient(listOf(chat.toolContainer, chat.toolContainer))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else chat.muted,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = chat.muted)
        }
        if (active) {
            Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(goldGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(14.dp).clearAndSetSemantics { },
                )
            }
        } else {
            Box(Modifier.size(22.dp).border(1.5.dp, chat.muted.copy(alpha = 0.4f), CircleShape))
        }
    }
}

/**
 * The one-glance status, as a glass orb (owner's v9 brief): collapsed it is a
 * small circle holding only the coloured dot - gold while the agent works,
 * green when ready, amber while the runtime starts, red when something is
 * down. A tap (or any status change) expands it into a capsule with the dot
 * on the left and the status word beside it, and ~2.6 s later it settles back
 * to the orb on its own. Finite animations only: one delay, one contentSize
 * tween, one visibility tween per change - nothing loops. The banners and the
 * busy bar below stay the detailed record; this is a summary, never the only
 * signal.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusOrb(
    busy: Boolean,
    availability: AgentAvailability,
    modifier: Modifier = Modifier,
) {
    val chat = ChatTheme.chat
    val text: String
    val color: Color
    when {
        busy -> {
            text = stringResource(R.string.chat_status_working)
            color = MaterialTheme.colorScheme.primary
        }
        availability == AgentAvailability.READY -> {
            text = stringResource(R.string.chat_status_ready)
            color = chat.success
        }
        availability == AgentAvailability.RUNTIME_STARTING -> {
            text = stringResource(R.string.chat_status_starting)
            color = chat.attention
        }
        // v10 (owner): no catch-all "Needs attention" - the orb names the state.
        availability == AgentAvailability.SERVER_UNREACHABLE -> {
            text = stringResource(R.string.chat_status_offline)
            color = MaterialTheme.colorScheme.error
        }
        availability == AgentAvailability.PROVIDER_UNREACHABLE -> {
            text = stringResource(R.string.chat_status_model_unreachable)
            color = MaterialTheme.colorScheme.error
        }
        // 2026-11-20 (owner): Error is for server-side issues only. A provider or turn failure
        // is shown on that turn's card; the agent itself is still ready for the next prompt.
        availability == AgentAvailability.RUNTIME_STOPPED -> {
            text = stringResource(R.string.chat_status_stopped)
            color = chat.muted
        }
        UiError.isServerError(availability) -> {
            text = stringResource(R.string.chat_status_error)
            color = MaterialTheme.colorScheme.error
        }
        else -> {
            text = stringResource(R.string.chat_status_ready)
            color = chat.success
        }
    }
    var pulse by remember { mutableStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    // v9.42 (owner): "the status circle should have an animation to show the
    // user that the app is loading in the background". While the agent boots
    // the dot breathes and a ring expands out of it - the one thing in the
    // header that tells the user work is happening behind the first frame.
    val loading = availability == AgentAvailability.RUNTIME_STARTING
    // Four frames, stepped by the shared pulse; the ring walks outwards while
    // the dot breathes. Bounded by composition - see rememberLoadingPulse.
    val pulseTick = if (loading) rememberLoadingPulse(380) else 0
    // Re-runs when the status text changes OR the user taps: expand, hold,
    // settle back. A change mid-hold restarts the effect (the old one is
    // cancelled), so the capsule simply stays open showing the new word.
    val readyText = stringResource(R.string.chat_status_ready)
    LaunchedEffect(text, pulse) {
        // UI review #12: Ready is the normal state. Opening it after every change crowded the model name in the top
        // bar, so it opens only when the user taps. Every other state still opens.
        if (pulse == 0 && text == readyText) return@LaunchedEffect
        expanded = true
        delay(2600)
        expanded = false
    }
    Surface(
        onClick = { pulse++ },
        color = chat.toolContainer,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = modifier.semantics {
            testTag = "chat_status_pill"
            contentDescription = text
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(36.dp)
                .animateContentSize(animationSpec = tween(240))
                .padding(horizontal = 13.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (loading) {
                    // The expanding ring: each beat is a wider, fainter circle,
                    // so it reads as one pulse leaving the dot.
                    val step = pulseTick % 4
                    val ringSize = (12 + step * 3).dp
                    Box(
                        Modifier
                            .size(ringSize)
                            .alpha(0.55f - step * 0.11f)
                            .background(color.copy(alpha = 0.5f), CircleShape)
                            .clearAndSetSemantics { },
                    )
                }
                val breath = if (loading) BREATH_FRAMES[pulseTick % BREATH_FRAMES.size] else 1f
                Box(
                    Modifier
                        .size(10.dp)
                        .background(color.copy(alpha = breath), CircleShape)
                        .clearAndSetSemantics { },
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(160)) + expandHorizontally(tween(240)),
                exit = fadeOut(tween(140)) + shrinkHorizontally(tween(220)),
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

// v9.42 (owner): the dot's four brightness frames while the agent boots.
private val BREATH_FRAMES = floatArrayOf(0.35f, 0.62f, 1f, 0.62f)

// ---- status ----------------------------------------------------------------

/**
 * v9.42 (owner): the boot state, AS a loading state. No red, no error copy -
 * one quiet line naming what is happening and a dot that moves, because "the
 * app is working in the background" is the message, not "something is wrong".
 * The word stays `Starting the agent` so every surface agrees on it.
 */
@Composable
private fun StartingRow(modifier: Modifier = Modifier) {
    val chat = ChatTheme.chat
    val label = stringResource(R.string.availability_runtime_starting)
    // v9.42: four beats - one dot, two, three, then none - stepped by the
    // shared pulse (bounded by composition, see rememberLoadingPulse).
    val phase = rememberLoadingPulse(420) % 4
    Surface(
        color = chat.toolContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = modifier.fillMaxWidth().semantics { testTag = "chat_loading_row" },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = chat.muted,
            )
            Spacer(Modifier.width(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.clearAndSetSemantics { },
            ) {
                for (i in 0 until 3) {
                    val lit = phase < 3 && i <= phase
                    Box(
                        Modifier
                            .size(5.dp)
                            .alpha(if (lit) 1f else 0.28f)
                            .background(
                                if (lit) MaterialTheme.colorScheme.primary else chat.muted,
                                CircleShape,
                            ),
                    )
                }
            }
        }
    }
}

/**
 * Everything that can make the agent unusable or merely busy, in one place, in a
 * fixed order of seriousness: a local problem outranks a provider problem, which
 * outranks "working".
 */
/** True when an assistant row of the current turn already carries the turn's failure (MessageRow draws it). */
private fun rowCarriesTurnError(messages: List<Transcript.Message>): Boolean {
    val turnStart = messages.indexOfLast { it.role == "user" }
    val inTurn = if (turnStart >= 0) messages.subList(turnStart + 1, messages.size) else messages
    return inTurn.any { m -> m.error?.let { !it.isBlank } == true }
}

/**
 * 2026-11-20 (owner): a failed turn is not working. The server can keep the session busy after
 * the reply has errored, and the dots, the Working bar, the orb and the Stop button then sat under
 * the error. A tool failure is not final - the agent keeps going - so it does not count here.
 */
private fun turnFailed(error: Transcript.TurnError?): Boolean =
    error != null && !error.isBlank && error.kind != AgentAvailability.ABORTED &&
        error.kind != AgentAvailability.TOOL_FAILED

/**
 * The turn's failure, when no row of the turn carries it (for example the provider refused
 * before any reply existed). Aborts never get a card: a Stop is not a failure.
 */
private fun orphanTurnError(state: OpenCodeRepository.UiState): Transcript.TurnError? {
    val error = state.turnError ?: return null
    if (error.isBlank || error.kind == AgentAvailability.ABORTED) return null
    return if (rowCarriesTurnError(state.messages)) null else error
}

@Composable
private fun StatusArea(
    state: OpenCodeRepository.UiState,
    runtime: RuntimeSummary,
    availability: AgentAvailability,
    onDismissBanner: () -> Unit,
) {
    // A turn can die server-side while the agent itself stays perfectly healthy:
    // run 34142798659's live turn failed inside upstream's own prompt_async with
    // ProviderModelNotFoundError, and the conversation showed nothing at all - no
    // banner (availability was READY, and the banner below only renders for a
    // non-READY state) and no card (TurnErrorCard only renders a message-level
    // error). The session-level error is not an availability state, so it must not
    // wait for one to become visible: upstream's own name and message, on screen.
    // v9.40 (owner): "the screen becomes too cluttered - a single error
    // message below the user message is sufficient". One rule for the whole
    // area: the failure's verbatim text shows in EXACTLY one place. The
    // failed turn's own row carries it whenever a row exists (MessageRow
    // renders it) - then NOTHING floats and no banner repeats it. An error
    // no row shows (upstream dying before the assistant message exists -
    // ProviderModelNotFoundError) keeps the compact inline card here, since
    // the raw text must stay visible and never hide inside a collapsed
    // disclosure. The availability banner stays for every degraded state
    // (its headline is the human context - runtime down, server silent,
    // starting up) but never restates the turn's text.
    val turnError = state.turnError
    // v11 (owner, 2026-11-19): the failure belongs where it happened - under the user's
    // message, in the reply's place - and nowhere else. It is no longer drawn at the top
    // of the page. TranscriptPane places it (see orphanTurnError); here it only decides
    // whether the availability banner would say the same thing twice.
    val turnErrorShownByRow = rowCarriesTurnError(state.messages)
    // v9.38 (owner): "that yellow Stop indicator is unnecessary and
    // misleading - just show the word Stopped under the token count". A user
    // stopping a turn is not a degraded agent: no banner, no card - the tiny
    // footer note on the turn itself is the whole signal.
    // v9.42 (owner): "it looks much more like an error than a loading state"
    // - the red banner is GONE from the boot path. Starting is loading: a
    // quiet neutral row with a moving dot, and the status orb animating.
    // Everything else here is unchanged - a real failure still says so, once.
    if (availability == AgentAvailability.RUNTIME_STARTING) {
        StartingRow(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        return
    }
    // v10 (owner): losing the connection is shown by the status orb ("Offline"),
    // once, and nothing more - no banner box stacked under the conversation.
    if (availability == AgentAvailability.SERVER_UNREACHABLE || availability == AgentAvailability.PROVIDER_UNREACHABLE) {
        return
    }
    // v11 (owner, 2026-11-18): "renders two errors". When the degraded state IS the turn's
    // own failure, its card already says it (headline, advice, raw text), so the banner
    // stays out. 2026-11-19 (owner): "good, just remove that one" - the banner repeated the
    // turn card whenever the two kinds differed (the banner's provider-other headline beside
    // the card's no-provider text). So a turn-level failure now hides the banner whatever its
    // kind, as long as the card is drawn under the user's prompt (orphanTurnError or a row).
    // Runtime and server states keep the banner: they are about the agent, not this turn.
    val runtimeLevel = availability == AgentAvailability.RUNTIME_UNAVAILABLE ||
        availability == AgentAvailability.SERVER_AUTH ||
        availability == AgentAvailability.SERVER_UNREACHABLE ||
        availability == AgentAvailability.RUNTIME_STOPPED
    val hasPrompt = state.messages.any { it.role == "user" }
    val turnCardShowsIt = turnError != null && !turnError.isBlank &&
        turnError.kind != AgentAvailability.ABORTED && !runtimeLevel && hasPrompt
    if (availability != AgentAvailability.READY && availability != AgentAvailability.ABORTED && !turnCardShowsIt) {
        if (!turnErrorShownByRow || state.error.isNotBlank()) {
            // Deliberately no `extra`: the supervisor's own detail line carries the
            // loopback bind address once the runtime is healthy ("healthy on
            // <host>:<port>"), and the conversation surface never shows a host, a port
            // or a command line. That detail belongs to Settings > Runtime and to the
            // diagnostics bundle, where a user goes looking for it.
            AvailabilityBanner(
                availability = availability,
                rawDetail = state.error,
                extra = "",
                onDismiss = if (state.error.isNotBlank()) onDismissBanner else null,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        return
    }
    val retry = state.retry
    if (retry != null) {
        RetryBanner(retry)
        return
    }
    if (state.agentRunning && !turnFailed(state.turnError)) {
        // v9.31 (owner): the working bar names the task actually running.
        // Source of truth: the CURRENT turn's latest `todowrite` call -
        // messages after the last user prompt, newest tool part first -
        // parsed by the same TodoParser the tool card uses. Nothing from
        // older turns (a finished task list must not haunt the next one).
        // v9.32 (owner): while a NEW todowrite call is still streaming, its
        // input is non-blank but PARTIAL JSON - parsing it yields an empty
        // list, and picking merely the newest non-blank input made the bar
        // fall back to "The agent is working" for seconds between phases.
        // So: walk ALL of the turn's todo calls newest-first and keep the
        // first one whose PARSE is non-empty - the previous complete list
        // stays on the bar until the new one has fully arrived.
        // v11 (owner, B.108): the server's own todo list first (todo.updated and
        // the repair read keep it current). The part-based parse stays as the
        // fallback for a session whose list has not arrived yet.
        val todos = remember(state.todos, state.messages) {
          if (state.todos.isNotEmpty()) {
            state.todos
          } else {
              val msgs = state.messages
              val turnStart = msgs.indexOfLast { it.role == "user" }
              val turn = if (turnStart >= 0) msgs.subList(turnStart + 1, msgs.size) else emptyList()
              // v11 (owner, 2026-11-19: "nothing gets checked off"): the newest call
              // that applied, not the newest call. See TodoBoard.latestApplied.
              TodoBoard.latestApplied(
                  turn.asReversed().asSequence().flatMap { m -> m.parts.asReversed().asSequence() },
              )
          }
        }
        BusyBar(todos)
    }
}

/**
 * v9.31 (owner): "turn the working bar into a collapsible TODO panel". While
 * the agent runs with a task list, the bar shows the task in progress and a
 * done-counter; tapping unfolds the full list - done tasks checked off,
 * the current one marked, pending ones waiting. Without todos it is the v8
 * bar, word for word. The task hand-off is a [Crossfade] and the unfold an
 * [animateContentSize] - both FINITE, the standing UI-gate animation rule.
 */
@Composable
private fun BusyBar(todos: List<TodoItem> = emptyList()) {
    val chat = ChatTheme.chat
    val label = stringResource(R.string.chat_working)
    val done = todos.count { it.status == "completed" }
    // v9.41 (owner item 10): the pending FALLBACK is gone. Marking the first
    // unfinished item as "the current task" is what pinned the gold dot to
    // item one for the rest of a turn whenever the model forgot to post an
    // in_progress marker - "stays on the first item, does not move". Only a
    // real in_progress gets the headline; otherwise the generic label does.
    val current = todos.firstOrNull { it.status == "in_progress" }
    val headline = current?.content?.takeIf { it.isNotBlank() } ?: label
    var expanded by remember { mutableStateOf(false) }

    // v9.32 (owner): a finished phase deserves its moment. When the named task
    // changes and the OLD task is now marked completed, the bar holds
    // "✓ old task" in the success colour for a beat before crossfading to the
    // next task - a FINITE delay inside a LaunchedEffect, not an animation
    // loop, so the gates' test clock stays idle. rememberUpdatedState lets the
    // running effect read the freshest todo list without restarting.
    val latestTodos by rememberUpdatedState(todos)
    var shown by remember { mutableStateOf(headline) }
    var showingDone by remember { mutableStateOf(false) }
    LaunchedEffect(headline) {
        if (shown != headline) {
            val old = shown
            val oldCompleted = old != label &&
                latestTodos.any { it.content == old && it.status == "completed" }
            if (oldCompleted) {
                showingDone = true
                delay(900L)
                showingDone = false
            }
            shown = headline
        }
    }
    val displayText = if (showingDone) "\u2713 $shown" else shown
    Surface(
        color = chat.toolContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, chat.toolBorder),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .let { if (todos.isEmpty()) it else it.clickable { expanded = !expanded } }
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .animateContentSize()
                .semantics {
                    testTag = "busy_bar"
                    contentDescription = label
                    if (todos.isNotEmpty()) role = Role.Button
                },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(
                            if (showingDone) chat.success else MaterialTheme.colorScheme.primary,
                            CircleShape,
                        ),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    Crossfade(targetState = displayText, label = "busy_task") { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelMedium,
                            // The colour is read off the text being drawn (both
                            // sides compose during the crossfade): the ✓ frame is
                            // success-green, every other frame is plain.
                            color = if (text.startsWith("\u2713 ")) chat.success else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (todos.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.chat_todo_count, done, todos.size),
                        style = MonoSmall,
                        color = chat.muted,
                    )
                    Spacer(Modifier.width(6.dp))
                    // Decorative fold marker; the Column row itself carries the
                    // accessible name and the Button role.
                    Text(
                        text = if (expanded) "\u25B4" else "\u25BE",
                        style = MonoSmall,
                        color = chat.muted,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (expanded && todos.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(Modifier.semantics { testTag = "busy_todo_list" }) {
                    for (todo in todos) {
                        Row(
                            modifier = Modifier.padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val glyph = when (todo.status) {
                                "completed" -> "\u2713"
                                "in_progress" -> "\u25CF"
                                "cancelled" -> "\u00D7"
                                else -> "\u25CB"
                            }
                            Text(
                                text = glyph,
                                style = MonoSmall,
                                color = when (todo.status) {
                                    "completed" -> chat.success
                                    "in_progress" -> MaterialTheme.colorScheme.primary
                                    else -> chat.muted
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = todo.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = when (todo.status) {
                                    "in_progress" -> MaterialTheme.colorScheme.onSurface
                                    else -> chat.muted
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Upstream retries on its own and says so; the UI shows that instead of a spinner. */
@Composable
private fun RetryBanner(retry: Transcript.RetryInfo) {
    val chat = ChatTheme.chat
    val headline = stringResource(R.string.chat_retrying, retry.attempt)
    val detail = retry.message
    Surface(
        color = chat.attentionContainer,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { testTag = "retry_banner" },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = chat.attention,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = headline,
                    style = MaterialTheme.typography.labelMedium,
                    color = chat.onAttentionContainer,
                )
            }
            if (detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = detail, style = MonoSmall, color = chat.onAttentionContainer)
            }
        }
    }
}

/**
 * v9.34: recognise upstream `plan_exit`'s own approval ask (tool/plan.ts at
 * the pinned commit: header "Build Agent", question "... switch to the build
 * agent and start implementing?"). Only THIS question's "Yes" flips the
 * visible mode chip to Build - any other Yes/No the model asks in plan mode
 * must leave the mode alone.
 */
internal fun isPlanExitQuestion(question: Transcript.Question): Boolean =
    question.items.any { item ->
        item.header.equals("Build Agent", ignoreCase = true) ||
            item.question.contains("switch to the build agent", ignoreCase = true)
    }

// ---- transcript ------------------------------------------------------------

/**
 * Test seam for the empty-state typewriter: the deterministic UI gates flip
 * [animate] off so the line renders fully and instantly (a character-by-
 * character coroutine would leave the on-screen text mid-word at assert
 * time). The real app never touches this.
 */
object TypewriterConfig {
    @Volatile
    var animate: Boolean = true
}

/**
 * v9.35 (owner): the line under the empty-chat headline is ALIVE now.
 *
 *  * First chat of a freshly created project: the polished subtitle types in
 *    character by character, stays for 15 seconds ONCE FULLY TYPED (the
 *    typing and deleting time does not count against the hold - the owner
 *    was explicit), then deletes itself the same way.
 *  * Then - and immediately, in every later chat - the tip carousel: one of
 *    the 30 short tips types in, holds for 7.5 seconds fully displayed,
 *    deletes, and the next one follows. The day picks where the carousel
 *    starts so it does not always open on tip one.
 *
 * Deliberately NOT a Compose animation API: a plain coroutine mutating a
 * string state. The repo-wide static check forbids new infinite animation
 * primitives (they spin the test clock forever); a delay-driven loop never
 * touches the animation clock, and the gates switch it off entirely via
 * [TypewriterConfig].
 */
/**
 * Process-static anchor for the empty-chat line (v9.41, owner item 20): the
 * typewriter's phase is a pure function of wall-clock time since app start,
 * so leaving the chat and coming back CONTINUES the line mid-cycle instead of
 * replaying the typing animation from zero.
 */
private val EMPTY_CHAT_ANCHOR_MS = System.currentTimeMillis()

/**
 * v9.35 (owner): the line under the empty-chat headline is ALIVE now.
 *
 *  * First chat of a freshly created project (and, from v9.41 on, only the
 *    first launch after install): the polished subtitle types in character by
 *    character, stays for 15 seconds ONCE FULLY TYPED, then deletes itself.
 *  * Then - and immediately, in every later chat - the tip carousel: one of
 *    the 30 short tips types in, holds for 7.5 seconds fully displayed,
 *    deletes, and the next one follows. The day picks where the carousel
 *    starts so it does not always open on tip one.
 *
 * v9.41 (owner item 20): the cycle itself moved into [EmptyChatCopy.frameAt]
 * - pure and unit-tested - and this composable just samples it against the
 * wall clock. Deliberately NOT a Compose animation API: a delay-driven sampler
 * never touches the animation clock, and the gates switch the whole line off
 * (fully-typed, no motion) via [TypewriterConfig].
 */
@Composable
private fun EmptyChatTypewriter(firstChat: Boolean) {
    val animate = TypewriterConfig.animate
    val dayStart = remember {
        ((java.time.LocalDate.now().toEpochDay() % EmptyChatCopy.TIPS.size).toInt() + EmptyChatCopy.TIPS.size) % EmptyChatCopy.TIPS.size
    }
    var frame by remember { mutableStateOf(EmptyChatCopy.Frame(EmptyChatCopy.SUBTITLE, caret = false)) }
    if (animate) {
        LaunchedEffect(firstChat, dayStart) {
            while (true) {
                frame = EmptyChatCopy.frameAt(
                    elapsedMs = System.currentTimeMillis() - EMPTY_CHAT_ANCHOR_MS,
                    firstChat = firstChat,
                    tipStart = dayStart,
                )
                delay(90L)
            }
        }
    }
    Text(
        text = if (frame.caret) frame.text + "\u258D" else frame.text,
        style = MaterialTheme.typography.bodyMedium,
        color = ChatTheme.chat.muted,
        textAlign = TextAlign.Center,
        // Three lines of air reserved up front, so the glyph and headline do
        // not bounce while the line grows and shrinks underneath them.
        modifier = Modifier
            .heightIn(min = 60.dp)
            .semantics { testTag = "chat_empty_hint" },
    )
}

/**
 * The scrolling transcript, with pin-to-bottom while streaming and a "N new"
 * affordance once the user has scrolled away.
 */
@Composable
private fun TranscriptPane(
    messages: List<Transcript.Message>,
    firstChatOfProject: Boolean,
    /** 2026-12-01 (owner): the workflow's name, for the Workflow heading. Null outside a workflow chat. */
    workflowName: String? = null,
    /** 2026-12-01 (owner): the current model's name, shown when a reply reports no model. */
    fallbackModel: String = "",
    /** 2026-12-03 (owner, item 10): the mode's icon for Chat and Workflow; null keeps the code glyph. */
    modeGlyph: Int? = null,
    busy: Boolean,
    now: Long,
    /** 2026-12-02 (owner, item 9): where the last prompt and the input sit, for the capsule's flight. */
    promptFlight: PromptFlightAnchors = PromptFlightAnchors(),
    listState: LazyListState,
    onRetry: (() -> Unit)?,
    /** v9.32 (owner): the pending question renders as the transcript's tail. */
    question: Transcript.Question? = null,
    /** The turn's failure when no message row carries it: drawn right under the user's prompt that caused it. */
    orphanError: Transcript.TurnError? = null,
    onQuestionSubmit: (String, List<List<String>>) -> Unit = { _, _ -> },
    onQuestionSkip: (String) -> Unit = {},
    /** 2026-12-01 (owner): Chat mode shows web search as a subtle line, not as cards. */
    chatMode: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val jumpLabel = stringResource(R.string.chat_jump_to_latest)
    // 2026-12-01 (owner): Chat mode runs web search in the background. Its results are not shown as cards, and a
    // subtle line says so while the search is running.
    val webSearching = chatMode && messages.any { m ->
        m.parts.any { it.tool == "websearch" && (it.status == "running" || it.status == "pending") }
    }
    val displayMessages = if (!chatMode) messages else messages.map { m ->
        if (m.parts.any { it.tool == "websearch" }) m.copy(parts = m.parts.filterNot { it.tool == "websearch" }) else m
    }

    // 2026-11-30 (owner): playback never outlives its bubble. A reply that leaves the transcript (Regenerate,
    // Undo, a removed message, another chat) stops its reading; leaving the chat stops it; leaving the app pauses it.
    val replyKeys = remember(messages) { messages.map { "reply-${it.id}" }.toSet() }
    LaunchedEffect(replyKeys) { ai.opencode.android.speech.ReadAloud.keepOnly(replyKeys) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) ai.opencode.android.speech.ReadAloud.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ai.opencode.android.speech.ReadAloud.stop()
        }
    }

    val scope = rememberCoroutineScope()
    var pinned by rememberSaveable { mutableStateOf(true) }
    var seenCount by remember { mutableStateOf(messages.size) }
    val count = messages.size
    // v9.33: scrolling to the conversation's tail means the BOTTOM of the last
    // item, not its top. scrollToItem(last) aligns the item's TOP with the
    // viewport - mid-stream that "jumped back up" to the start of a long
    // reply every time new text arrived (the owner's report). A large item
    // offset lands at the end instead; the lazy list clamps it to the real
    // bounds. Bounded well below Int overflow in layout arithmetic.
    val tailOffsetPx = 1 shl 20

    // v9.33 (owner): "at the bottom" now means the last item's bottom EDGE is
    // inside the viewport (with a little slack), not merely "the last item is
    // visible". During a long streaming reply the last item fills the whole
    // screen, so the old test stayed true even when the reader had scrolled
    // up inside it - and every delta yanked the view back. Reading mid-reply
    // now unpins; returning to the true bottom re-pins.
    val bottomSlackPx = with(LocalDensity.current) { 48.dp.toPx() }.toInt()
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            info.totalItemsCount == 0 || (
                last != null && last.index >= info.totalItemsCount - 1 &&
                    last.offset + last.size <= info.viewportEndOffset + bottomSlackPx
                )
        }
    }

    // Streaming text grows the LAST part of the LAST message without changing the
    // message count, so the scroll key includes it: the view follows the reply as
    // it arrives, and only while the user is at the bottom.
    val streamKey = remember(messages, question) {
        val last = messages.lastOrNull()
        val tail = last?.parts?.lastOrNull()
        // v9.32: the inline question card is part of the key, so a question
        // arriving scrolls into view exactly like a streaming part would.
        "${last?.id ?: ""}|${last?.parts?.size ?: 0}|${tail?.text?.length ?: 0}|${tail?.status ?: ""}|q=${question?.id ?: ""}"
    }

    // v9.33 (owner): entering the chat lands on the LATEST messages, always.
    // The old behaviour relied on `pinned` still being true when the initial
    // scroll effect ran - but the pin observer could read "not at bottom"
    // from the first layout (index 0 of a long list) and falsify it first,
    // so navigating back to a long conversation opened at the very top.
    // This one-shot does not depend on that race: first time content exists
    // after entering the screen, jump to the tail and re-arm the pin.
    var openedAtBottom by remember { mutableStateOf(false) }
    LaunchedEffect(count) {
        if (!openedAtBottom && count > 0) {
            openedAtBottom = true
            pinned = true
            seenCount = count
            listState.scrollToItem(count - 1 + (if (question != null) 1 else 0), tailOffsetPx)
        }
    }

    LaunchedEffect(atBottom) {
        pinned = atBottom
        if (atBottom) seenCount = count
    }

    LaunchedEffect(streamKey, count) {
        // The question card is one extra trailing item beyond the messages.
        val lastIndex = count - 1 + (if (question != null) 1 else 0)
        if (count > 0 && pinned) listState.scrollToItem(lastIndex, tailOffsetPx)
    }

    val unseen = if (pinned) 0 else (count - seenCount).coerceAtLeast(0)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // 2026-11-30 (owner, text size): a fixed fraction clipped the empty state at the larger sizes.
        // It is now a minimum, so the block grows with the text and is never cut off.
        // 2026-12-01 (owner): a live clock while a turn runs, so the elapsed time counts up.
        var liveTick by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(busy) {
            while (busy) {
                liveTick = System.currentTimeMillis()
                delay(250L)
            }
        }
        val emptyMinHeight = maxHeight * 0.68f
        // 2026-12-02 (owner, item 9): the user prompt that the flight starts from is the last one in the chat.
        val lastUserID = remember(messages) { messages.lastOrNull { it.role == "user" }?.id }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .semantics { testTag = TAG_TRANSCRIPT },
            // Phase 10 polish: a little more air between turns and at the edges.
            // Bounded (14->16 dp padding, 14->18 dp between turns) so the number of
            // rows a viewport composes stays in the same range U1 asserts on.
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (messages.isEmpty()) {
                // v9.1: an intentional idle state - a golden glyph and copy
                // centred in the viewport. v9.35 (owner): the headline is one
                // of the owner's 30 messages, rotating once per day, and under
                // it a typewriter line - the polished subtitle in a brand-new
                // project's first chat (held 15s once fully typed), then the
                // tip carousel. The driver never depended on this copy: it
                // navigates by the `chat_screen`/`composer_input` tags.
                item(key = "empty") {
                    Box(
                        modifier = Modifier.heightIn(min = emptyMinHeight).fillMaxWidth().blankChatReturn(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.widthIn(max = 420.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .background(goldAccentBrush(), RoundedCornerShape(15.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (modeGlyph != null) {
                                    Icon(
                                        painter = painterResource(modeGlyph),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(28.dp).clearAndSetSemantics { },
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.project_glyph),
                                        style = MonoSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            val emptyDay = remember { java.time.LocalDate.now().toEpochDay() }
                            Text(
                                text = when {
                                    workflowName != null -> stringResource(R.string.chat_empty_workflow_headline, workflowName)
                                    chatMode -> EmptyChatCopy.questionFor(emptyDay)
                                    else -> EmptyChatCopy.headlineFor(emptyDay)
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.semantics { testTag = "chat_empty_headline" },
                            )
                            // 2026-12-01 (owner): Chat and Workflow show no rotating line under the heading.
                            if (!chatMode && workflowName == null) {
                                Spacer(Modifier.height(8.dp))
                                EmptyChatTypewriter(firstChat = firstChatOfProject)
                            }
                        }
                    }
                }
            }
            itemsIndexed(items = displayMessages, key = { _, m -> m.id }, contentType = { _, m -> m.role }) { index, message ->
                val isLast = message.id == messages.lastOrNull()?.id
                // v8 beauty pass: consecutive assistant messages from the same
                // model read as ONE turn - the model name appears once above the
                // group and the token/cost footer once below it (summed over the
                // group, so the number is the turn's real total).
                val prev = if (index > 0) messages[index - 1] else null
                val next = if (index < messages.size - 1) messages[index + 1] else null
                val assistant = message.role != "user"
                // 2026-11-20 (owner): a failed turn shows only its error card - no "Agent" header,
                // no time, no footer timing, no like/dislike. A Stop is not a failure and keeps its
                // "Stopped" note, so ABORTED does not count here.
                val failedTurn = assistant && message.error?.let { !it.isBlank && it.kind != AgentAvailability.ABORTED } == true
                val headerShown = !assistant || prev == null || prev.role == "user" ||
                    prev.providerID != message.providerID || prev.modelID != message.modelID
                val footerShown = !assistant || next == null || next.role == "user" ||
                    next.providerID != message.providerID || next.modelID != message.modelID
                var tokensIn = -1L
                var tokensOut = -1L
                var cost = -1.0
                if (assistant && footerShown) {
                    tokensIn = 0L; tokensOut = 0L; cost = 0.0
                    var i = index
                    while (i >= 0) {
                        val m = messages[i]
                        if (m.role == "user" || m.providerID != message.providerID || m.modelID != message.modelID) break
                        tokensIn += m.tokensInput
                        tokensOut += m.tokensOutput
                        cost += m.cost
                        i--
                    }
                }
                // v9.1 (owner): under the COMPLETE response, the true wall-clock
                // span of the turn - from the moment the user's message was
                // created to the moment the final assistant message finished.
                // Only at the real end of a turn (the next row is the user or
                // nothing), and only once the response is complete.
                var elapsedMs = -1L
                // 2026-12-01 (owner): the elapsed time shows while the turn runs too, on the live clock.
                val endMs = if (message.completedMs > 0L) message.completedMs else if (busy && isLast) liveTick else 0L
                if (assistant && footerShown && (next == null || next.role == "user") && endMs > 0L) {
                    var j = index
                    while (j >= 0 && messages[j].role != "user") j--
                    val askedMs = if (j >= 0) messages[j].createdMs else 0L
                    if (askedMs in 1 until endMs) elapsedMs = endMs - askedMs
                }
                // v9.1: the conversation lives in a centred column with a
                // comfortable maximum width - unchanged on phones, intentional
                // on wide screens.
                // The failure of the turn that this prompt started, when no reply row carries
                // it: drawn directly under that prompt, where the reply would have been. It stays
                // there as later messages arrive; it is not moved to the end of the list.
                val failureUnderPrompt = orphanError != null && message.role == "user" &&
                    index == messages.indexOfLast { it.role == "user" }
                Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    MessageRow(
                        message = message,
                        now = now,
                        streaming = busy && isLast,
                        onRetry = if (isLast && message.role != "user") onRetry else null,
                        // v9.4 (owner's bug 3): Copy/Like/Dislike live under EVERY
                        // completed agent turn (once per turn, at the group's last
                        // message), not only the newest one. Retry/Undo stay on
                        // the newest turn - they act on "the last turn" by
                        // definition. v9.5 (owner): the row waits for the server's
                        // OWN completion stamp (`time.completed` -> message.completed),
                        // not the busy flag - the busy signal can lag around a
                        // turn's edges, and the buttons must never precede the
                        // finished response.
                        showActions = assistant && footerShown && !failedTurn &&
                            (next == null || next.role == "user") &&
                            message.completed && !(busy && isLast),
                        showHeader = headerShown && !failedTurn,
                        showFooter = footerShown && !failedTurn,
                        groupTokensIn = tokensIn,
                        groupTokensOut = tokensOut,
                        groupCost = cost,
                        groupElapsedMs = elapsedMs,
                        showUsage = !chatMode,
                        fallbackModel = fallbackModel,
                        modeGlyph = modeGlyph,
                        modifier = if (message.id == lastUserID) {
                            Modifier.widthIn(max = 760.dp).promptFlightBubble(promptFlight)
                        } else {
                            Modifier.widthIn(max = 760.dp)
                        },
                    )
                }
                if (webSearching && isLast) {
                    Text(
                        text = stringResource(R.string.chat_searching_web),
                        style = MaterialTheme.typography.labelSmall,
                        color = ChatTheme.chat.muted.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                orphanError?.takeIf { failureUnderPrompt }?.let { err ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        TurnErrorCard(
                            error = err,
                            modifier = Modifier.widthIn(max = 760.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                }
            }
            // v9.32 (owner): the pending question is the transcript's tail -
            // a small card right below whatever the agent just said (for a
            // plan, directly below the plan), so the whole context stays
            // readable above the ask.
            if (question != null) {
                item(key = "question_${question.id}") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        QuestionAsk(
                            question = question,
                            onSubmit = onQuestionSubmit,
                            onReject = onQuestionSkip,
                            modifier = Modifier.widthIn(max = 760.dp),
                        )
                    }
                }
            }
        }

        if (unseen > 0) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.large,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
            ) {
                TextButton(
                    onClick = {
                        pinned = true
                        seenCount = count
                        scope.launch {
                            if (count > 0) {
                                listState.scrollToItem(count - 1 + (if (question != null) 1 else 0), tailOffsetPx)
                            }
                        }
                    },
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .semantics {
                            testTag = "jump_to_latest"
                            contentDescription = jumpLabel
                        },
                ) {
                    Text(
                        text = stringResource(R.string.chat_new_messages, unseen),
                        style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                }
            }
        }
    }
}


// ---- conversation drawer (v9.41, owner item 15) ----------------------------

/**
 * The ChatGPT-style side panel the hamburger opens: it slides in from the
 * start, covers a stable fraction of the screen (not a popup), and holds the
 * CURRENT project's conversations - grouped by date, with a search field, and
 * each opening a long-press menu (in [SessionRow]) - plus the identity card and
 * the actions that used to live in the old dropdown: `open_projects` (the
 * identity card), `mode_switcher`, `new_session`, `drawer_session_list`,
 * `open_providers`, `open_settings`. Entering/leaving is finite (190/160 ms), matching the
 * sheet rule; the scrim closes it, the system back closes it.
 */
@Composable
private fun ChatConversationDrawer(
    customModes: List<CustomMode> = emptyList(),
    activeCustomMode: String? = null,
    onPickCustomMode: (String?) -> Unit = {},
    onSaveCustomMode: (String?, String, String, Int?, Boolean) -> CustomModeRefusal? = { _, _, _, _, _ -> null },
    onDeleteCustomMode: (String) -> Unit = {},
    undoableCustomModes: Set<String> = emptySet(),
    onUndoCustomMode: (String) -> CustomModeRefusal? = { null },
    open: Boolean,
    /** 2026-12-01 (item 11): pinned chat ids, and the toggle. */
    pinned: Set<String> = emptySet(),
    onTogglePin: (String) -> Unit = {},
    lockActions: ChatLockActions = NO_CHAT_LOCKS,
    moveActions: ChatMoveActions = NO_CHAT_MOVES,
    draftChats: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    projectLabel: String,
    sessionTitle: String,
    projectsDescription: String,
    githubProject: Boolean,
    sessions: List<ai.opencode.android.client.OpenCodeApi.SessionInfo>,
    /** The folder whose chats are listed ("" lists every chat), and the branch's name for the title. */
    scopeFolder: String,
    scopeLabel: String,
    selectedSession: String,
    transcript: Transcript.Snapshot,
    now: Long,
    ready: Boolean,
    /** 2026-11-20 (owner): false until the server's session list has come back. */
    sessionsLoaded: Boolean = true,
    onOpenProjects: () -> Unit,
    onNewSession: () -> Unit,
    onNewWorkflow: () -> Unit = {},
    onNewIncognito: () -> Unit = {},
    workflowChats: Map<String, ai.opencode.android.workflow.WorkflowChatRef> = emptyMap(),
    appMode: AppMode = AppMode.AGENT,
    onPickAppMode: (AppMode) -> Unit = {},
    onOpenProviders: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelect: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    AnimatedVisibility(
        visible = open,
        enter = slideInHorizontally(tween(190)) { full -> -(full * 0.30f).toInt() } + fadeIn(tween(160)),
        exit = slideOutHorizontally(tween(160)) { full -> -(full * 0.30f).toInt() } + fadeOut(tween(130)),
    ) {
        val chat = ChatTheme.chat
        Box(Modifier.fillMaxSize().semantics { testTag = "conversation_drawer" }) {
            // Scrim: taps outside close the panel (ChatGPT behavior). No
            // elevation games - a plain dim layer over the conversation.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = onDismiss),
            )
            Surface(
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp),
                border = BorderStroke(1.dp, chat.toolBorder),
                // 2026-12-12 (owner): the drawer is 20% narrower than the screen was.
                modifier = Modifier.fillMaxHeight().fillMaxWidth(0.8f),
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    // 2026-12-01 (owner): the mode menu sits above the project card and uses the same dropdown as New.
                    var modeMenuOpen by remember { mutableStateOf(false) }
                    Box {
                        DrawerModeCard(appMode = appMode, onClick = { modeMenuOpen = true })
                        AppModeMenu(
                            expanded = modeMenuOpen,
                            onDismiss = { modeMenuOpen = false },
                            current = appMode,
                            onPick = { mode ->
                                modeMenuOpen = false
                                onPickAppMode(mode)
                            },
                            customModes = customModes,
                            activeCustomMode = activeCustomMode,
                            onPickCustom = { id -> modeMenuOpen = false; onPickCustomMode(id) },
                            onSaveCustom = onSaveCustomMode,
                            onDeleteCustom = onDeleteCustomMode,
                            undoableCustomModes = undoableCustomModes,
                            onUndoCustom = onUndoCustomMode,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    // Chat mode has no projects (2026-12-01, owner): the project card is left out there.
                    if (appMode != AppMode.CHAT) {
                    // The identity card, moved verbatim from the old dropdown
                    // header of the menu - same glass, same gold tile, one tap
                    // = the project list.
                    Surface(
                        onClick = onOpenProjects,
                        color = chat.toolContainer,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, chat.toolBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { testTag = "open_projects"; contentDescription = projectsDescription },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(goldAccentBrush(), RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (githubProject) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_github_mark),
                                        contentDescription = stringResource(R.string.projects_github_label),
                                        modifier = Modifier.size(22.dp),
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.project_glyph),
                                        style = MonoSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.chat_project_overline),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chat.muted,
                                    maxLines = 1,
                                )
                                Text(
                                    text = projectLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = sessionTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chat.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            // The chevron says the card opens the project list (UI review 2, item 20).
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = chat.muted,
                                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
                            )
                        }
                    }
                    }
                    Spacer(Modifier.height(6.dp))
                    var newMenuOpen by remember { mutableStateOf(false) }
                    Box {
                        DrawerNewCard(
                            onClick = {
                                // 2026-12-01 (owner): New follows the mode. Agent starts a chat, Chat offers two
                                // options, Workflow goes straight to Workflow Discovery.
                                if (appMode == AppMode.CHAT) {
                                    newMenuOpen = true
                                } else if (appMode == AppMode.WORKFLOW) {
                                    onNewWorkflow()
                                } else {
                                    onNewSession()
                                }
                            },
                        )
                        NewChatMenu(
                            expanded = newMenuOpen,
                            onDismiss = { newMenuOpen = false },
                            onConversation = {
                                newMenuOpen = false
                                onNewSession()
                            },
                            onIncognito = {
                                newMenuOpen = false
                                onNewIncognito()
                            },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (scopeLabel.isEmpty()) {
                            stringResource(R.string.sessions_title)
                        } else {
                            stringResource(R.string.drawer_chats_on, scopeLabel)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = chat.muted,
                        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
                    )
                    // 2026-12-12 (owner): a search over the chat titles, under the Chats label.
                    var chatQuery by rememberSaveable { mutableStateOf("") }
                    DrawerSearch(query = chatQuery, onQuery = { chatQuery = it })
                    Spacer(Modifier.height(4.dp))
                    // The chats of one folder only: a branch's chats never show under another (2026-12-19, owner).
                    val folderSessions = remember(sessions, scopeFolder) {
                        if (scopeFolder.isEmpty()) sessions else sessions.filter { sameFolder(it.directory, scopeFolder) }
                    }
                    val shownSessions = remember(folderSessions, chatQuery) {
                        val q = chatQuery.trim()
                        if (q.isEmpty()) folderSessions else folderSessions.filter { it.title.contains(q, ignoreCase = true) }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!ready || !sessionsLoaded) {
                        // 2026-11-20 (owner): while the agent starts the chats are not gone - show
                        // a spinner and say what is happening, never an empty list.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(8.dp).semantics { testTag = "drawer_sessions_pending" },
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(
                                    if (!ready) R.string.drawer_sessions_starting else R.string.drawer_sessions_loading,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = chat.muted,
                            )
                        }
                    } else if (folderSessions.isEmpty()) {
                        Text(
                            text = stringResource(R.string.sessions_empty_title),
                            style = MaterialTheme.typography.bodySmall,
                            color = chat.muted,
                            modifier = Modifier.padding(8.dp),
                        )
                    } else if (shownSessions.isEmpty()) {
                        Text(
                            text = stringResource(R.string.drawer_search_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = chat.muted,
                            modifier = Modifier.padding(8.dp),
                        )
                    } else {
                        SessionList(
                            sessions = shownSessions,
                            pinned = pinned,
                            draftChats = draftChats,
                            onTogglePin = onTogglePin,
                            lockActions = lockActions,
                            moveActions = moveActions,
                            selectedSession = selectedSession,
                            transcript = transcript,
                            now = now,
                            onSelect = onSelect,
                            onRename = onRename,
                            onDelete = onDelete,
                            workflowChats = workflowChats,
                            listTag = "drawer_session_list",
                            modifier = Modifier.fillMaxSize(),
                            bottomInset = 76.dp,
                        )
                    }
                    // 2026-12-12 (owner): the two icon circles float over the list, with no background behind them.
                    Row(
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 4.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        DockCircle(
                            tag = "open_providers",
                            label = stringResource(R.string.chat_open_providers),
                            painter = painterResource(R.drawable.ic_provider_key),
                            onClick = onOpenProviders,
                        )
                        DockCircle(
                            tag = "open_settings",
                            label = stringResource(R.string.chat_open_settings),
                            icon = Icons.Filled.Settings,
                            onClick = onOpenSettings,
                        )
                    }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerModeCard(appMode: AppMode, onClick: () -> Unit) {
    val chat = ChatTheme.chat
    val label = stringResource(R.string.app_mode_menu_label, appModeLabel(appMode))
    Surface(
        onClick = onClick,
        color = chat.toolContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { testTag = "mode_switcher"; role = Role.Button; contentDescription = label },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(modeIconRes(appMode)),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp).clearAndSetSemantics {},
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.drawer_mode_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = chat.muted,
                )
                Text(
                    text = appModeLabel(appMode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = chat.muted,
                modifier = Modifier.size(20.dp).clearAndSetSemantics {},
            )
        }
    }
}

/** The New button: a larger gold-tinted rounded rectangle. */
@Composable
private fun DrawerNewCard(onClick: () -> Unit) {
    val gold = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        color = gold.copy(alpha = 0.10f),
        contentColor = gold,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, gold.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics { testTag = "new_session"; role = Role.Button },
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(22.dp).clearAndSetSemantics {})
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.chat_new_action),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** The drawer's search line over the chat titles. */
@Composable
private fun DrawerSearch(query: String, onQuery: (String) -> Unit) {
    val chat = ChatTheme.chat
    val placeholder = stringResource(R.string.drawer_search_placeholder)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(chat.toolContainer)
            .border(1.dp, chat.toolBorder, RoundedCornerShape(50))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = chat.muted,
            modifier = Modifier.size(18.dp).clearAndSetSemantics {},
        )
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = chat.muted)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth().semantics { testTag = "drawer_search" },
            )
        }
    }
}

/** An icon-only circle for the drawer's bottom dock: a thin ring, no fill. */
@Composable
private fun DockCircle(
    tag: String,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    painter: androidx.compose.ui.graphics.painter.Painter? = null,
    onClick: () -> Unit,
) {
    val chat = ChatTheme.chat
    // UI review #7 and #19: the dock buttons carry a visible name, so a glyph is never read alone.
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            color = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = chat.muted,
            shape = CircleShape,
            border = BorderStroke(1.dp, chat.toolBorder),
            modifier = Modifier
                .size(48.dp)
                .semantics { testTag = tag; role = Role.Button; contentDescription = label },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (painter != null) {
                    Icon(painter = painter, contentDescription = null, modifier = Modifier.size(22.dp).clearAndSetSemantics {})
                } else if (icon != null) {
                    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(22.dp).clearAndSetSemantics {})
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = chat.muted,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun AttachTile(
    kind: AttachGlyphKind,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    val chat = ChatTheme.chat
    // v9.41 (owner item 16): the Claude-style square icon buttons - one tile
    // per source, side by side, before any system picker is asked for. The
    // glyphs are app-drawn (the StopGlyph precedent): the camera/pictures/
    // files icons are not in material-icons-core, and the extended artifact
    // stays off the classpath on purpose.
    Surface(
        onClick = onClick,
        color = chat.toolContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, chat.toolBorder),
        modifier = Modifier
            .size(56.dp)
            .semantics {
                testTag = tag
                role = Role.Button
                contentDescription = label
            },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            AttachGlyph(kind, Modifier.size(24.dp).clearAndSetSemantics { })
        }
    }
}

private enum class AttachGlyphKind { Camera, Pictures, Files }

@Composable
private fun AttachGlyph(kind: AttachGlyphKind, modifier: Modifier = Modifier) {
    val tint = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 1.6.dp.toPx()
        when (kind) {
            AttachGlyphKind.Camera -> {
                drawRoundRect(tint, topLeft = androidx.compose.ui.geometry.Offset(1f, h * 0.30f),
                    size = androidx.compose.ui.geometry.Size(w - 2f, h * 0.56f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(stroke, stroke),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                // the little viewfinder bump
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.34f, h * 0.30f),
                    androidx.compose.ui.geometry.Offset(w * 0.34f, h * 0.16f), strokeWidth = stroke)
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.34f, h * 0.16f),
                    androidx.compose.ui.geometry.Offset(w * 0.62f, h * 0.16f), strokeWidth = stroke)
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.62f, h * 0.16f),
                    androidx.compose.ui.geometry.Offset(w * 0.62f, h * 0.30f), strokeWidth = stroke)
                drawCircle(tint, radius = w * 0.16f,
                    center = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.58f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
            }
            AttachGlyphKind.Pictures -> {
                drawRoundRect(tint, topLeft = androidx.compose.ui.geometry.Offset(1f, 2f),
                    size = androidx.compose.ui.geometry.Size(w - 2f, h - 4f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(stroke, stroke),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                val mountain = Path().apply {
                    moveTo(w * 0.14f, h * 0.78f)
                    lineTo(w * 0.40f, h * 0.46f)
                    lineTo(w * 0.60f, h * 0.68f)
                    lineTo(w * 0.74f, h * 0.54f)
                    lineTo(w * 0.88f, h * 0.78f)
                }
                drawPath(mountain, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                drawCircle(tint, radius = w * 0.09f,
                    center = androidx.compose.ui.geometry.Offset(w * 0.30f, h * 0.30f))
            }
            AttachGlyphKind.Files -> {
                val fold = w * 0.28f
                val doc = Path().apply {
                    moveTo(2f, 2f)
                    lineTo(w - fold, 2f)
                    lineTo(w - 2f, 2f + fold)
                    lineTo(w - 2f, h - 2f)
                    lineTo(2f, h - 2f)
                    close()
                }
                drawPath(doc, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                val corner = Path().apply {
                    moveTo(w - fold, 2f)
                    lineTo(w - fold, 2f + fold)
                    lineTo(w - 2f, 2f + fold)
                }
                drawPath(corner, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke))
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.55f),
                    androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.55f), strokeWidth = stroke)
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.74f),
                    androidx.compose.ui.geometry.Offset(w * 0.60f, h * 0.74f), strokeWidth = stroke)
            }
        }
    }
}


// ---- blocking asks ---------------------------------------------------------

/**
 * Permissions the agent is waiting on.
 *
 * v9.32 (owner): QUESTIONS left this area - they render inline in the
 * transcript now (see [TranscriptPane]), because a question is part of the
 * conversation and must sit below the text it asks about.
 *
 * v9.41 (owner item 18): the ModalBottomSheet is GONE. A separate sheet
 * window drifted downward with the IME, and being non-dismissible it could
 * hold an orphaned transparent frame until a restart - the exact stuck card
 * of the owner's screenshot. The ask is a plain, opaque inline surface
 * between transcript and composer now: it cannot drift, nothing transparent
 * remains, and it shows ONE ask at a time with a quiet count of the rest
 * (upstream blocks the turn on the first answer anyway, so queueing them is
 * exactly what the agent is waiting for). The three permission replies are
 * unchanged; OpenCode's permission model is fully preserved.
 */
@Composable
private fun AskArea(
    asks: List<Transcript.Prompt>,
    onPermissionReply: (String, String) -> Unit,
) {
    if (asks.isEmpty()) return
    val chat = ChatTheme.chat
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, chat.attention),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { testTag = "ask_area" },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 4.dp, vertical = 4.dp),
        ) {
            PermissionAsk(prompt = asks.first(), onReply = onPermissionReply)
            if (asks.size > 1) {
                Text(
                    text = stringResource(R.string.chat_asks_waiting, asks.size - 1),
                    style = MaterialTheme.typography.labelSmall,
                    color = chat.muted,
                    modifier = Modifier
                        .padding(start = 12.dp, bottom = 6.dp)
                        .semantics { testTag = "ask_more_waiting" },
                )
            }
        }
    }
}

// ---- composer --------------------------------------------------------------

@Composable
private fun Composer(
    pending: String,
    hasAttachments: Boolean = false,
    attachments: List<OpenCodeApi.Attachment> = emptyList(),
    onRemoveAttachment: (String) -> Unit = {},
    /** 2026-12-02 (owner, item 9): the composer's place is the target of the capsule's flight. */
    promptFlight: PromptFlightAnchors = PromptFlightAnchors(),
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onAttachCamera: () -> Unit = {},
    onAttachPictures: () -> Unit = {},
    busy: Boolean,
    canSend: Boolean,
    hasModel: Boolean = true,
) {
    // 2026-11-30 (owner, Claude reference): the input is a pill while idle and a rounded rectangle
    // once it is focused or holds text. The controls move with it (ComposerBar). The trailing slot
    // is one circle: the microphone while the draft is empty, the up arrow once there is text, and
    // Pause while a turn runs. The mic records in the app (VoicePanel) and fills the draft.
    val chat = ChatTheme.chat
    val blockedHint = stringResource(R.string.availability_composer_blocked)
    val voiceLabel = stringResource(R.string.chat_voice_label)
    var focused by remember { mutableStateOf(false) }
    // 2026-11-30 (owner): closing the keyboard returns the input to its pill, and the caret goes.
    // The field keeps focus when the keyboard is dismissed with Back, so focus is cleared here
    // whenever the keyboard is down. The shape follows focus alone, not the text.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    val imeOpen = imeBottom > 0
    // 2026-12-01 (owner): the rectangle-to-capsule change runs exactly while the keyboard closes. The shape
    // follows the keyboard's own height, frame for frame, instead of a timer. The largest height seen so far
    // is the full keyboard; a keyboard that is still sliding gives a share of it.
    // 2026-12-01 (owner, bug): the full keyboard height lives for the whole app run (ImeHeight), not in this
    // composition. A remembered value started at zero on every visit to Chat, so the first open after navigating
    // there had nothing to measure against and the shape never moved. Before the keyboard has ever been seen,
    // 40% of the screen stands in for it, so the rise is still followed frame for frame.
    if (imeBottom > ImeHeight.fullPx) ImeHeight.fullPx = imeBottom
    val screenPx = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
    val fullKeyboard = max(if (ImeHeight.fullPx > 0) ImeHeight.fullPx else (screenPx * 0.4f).toInt(), imeBottom)
        .coerceAtLeast(1)
    // Focus goes as soon as the keyboard is gone, so a later tap on the field opens it again.
    LaunchedEffect(imeOpen) {
        if (!imeOpen) focusManager.clearFocus()
    }
    val keyboardShare = (imeBottom.toFloat() / fullKeyboard).coerceIn(0f, 1f)
    // 0 is the pill; 1 is the rectangle. Text keeps the rectangle (2026-12-01, owner: with text and the keyboard
    // closed the controls stay at the bottom of the rectangle). Otherwise focus decides, and the keyboard drives it.
    val expansion = when {
        draft.isNotBlank() -> 1f
        focused -> keyboardShare
        else -> 0f
    }
    val voice = rememberVoiceRecorder(onText = { spoken ->
        val before = draft.trimEnd()
        onDraftChange(if (before.isEmpty()) spoken else "$before $spoken")
    })
    val corner = 28.dp + (22.dp - 28.dp) * expansion
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
        ) {
            if (!canSend) {
                Text(
                    text = blockedHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = chat.muted,
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 4.dp),
                )
            }
            Surface(
                color = chat.toolContainer,
                shape = RoundedCornerShape(corner),
                border = BorderStroke(1.dp, chat.toolBorder),
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth().promptFlightInput(promptFlight),
            ) {
                if (voice.active) {
                    VoicePanel(recorder = voice)
                } else {
                    Column {
                    if (attachments.isNotEmpty()) {
                        AttachmentTray(attachments = attachments, onRemove = onRemoveAttachment)
                    }
                    PendingInInput(text = pending)
                    ComposerBar(
                        progress = expansion,
                        attach = {
                            ComposerAttach(
                                enabled = canSend,
                                onCamera = onAttachCamera,
                                onPictures = onAttachPictures,
                                onFiles = onAttach,
                            )
                        },
                        field = {
                            ComposerField(
                                draft = draft,
                                onDraftChange = onDraftChange,
                                enabled = canSend,
                                onFocusChange = { focused = it },
                                showPlaceholder = pending.isBlank(),
                                busy = busy,
                            )
                        },
                        trailing = {
                            ComposerTrailing(
                                busy = busy,
                                // 2026-12-01 (owner, item 9): a sub-message is being processed while the prompt sits in the input.
                                processing = busy && pending.isNotBlank(),
                                draft = draft,
                                sendEnabled = canSend && hasModel && (draft.isNotBlank() || hasAttachments),
                                hasAttachments = hasAttachments,
                                voiceEnabled = canSend,
                                voiceLabel = voiceLabel,
                                onSend = onSend,
                                onStop = onStop,
                                onVoice = { voice.start() },
                            )
                        },
                    )
                    }
                }
            }
        }
    }
}

/** The tallest keyboard seen in this app run, in pixels (0 until the keyboard has been shown). */
private object ImeHeight {
    @Volatile var fullPx: Int = 0
}

/** What the trailing circle shows (2026-11-30, owner: mic when empty, arrow when typing, Pause while busy). */
private enum class ComposerSlot { Voice, Send, Pause }

/** The attach control: a ghost button that opens the three source tiles. */
@Composable
private fun ComposerAttach(
    enabled: Boolean,
    onCamera: () -> Unit,
    onPictures: () -> Unit,
    onFiles: () -> Unit,
) {
    val attachLabel = stringResource(R.string.chat_attach)
    var attachOpen by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { attachOpen = true },
            enabled = enabled,
            // 2026-12-01 (owner): 2 dp larger than the 36 dp it was.
            modifier = Modifier.size(38.dp).semantics {
                testTag = TAG_COMPOSER_ATTACH
                contentDescription = attachLabel
            },
        ) {
            Icon(
                imageVector = AttachClipGlyph,
                contentDescription = null,
                tint = ChatTheme.chat.muted,
                modifier = Modifier.size(20.dp).clearAndSetSemantics { },
            )
        }
        MaterialTheme(
            shapes = MaterialTheme.shapes.copy(extraSmall = RoundedCornerShape(18.dp)),
        ) {
            DropdownMenu(expanded = attachOpen, onDismissRequest = { attachOpen = false }) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AttachTile(
                        kind = AttachGlyphKind.Camera,
                        label = stringResource(R.string.chat_attach_camera),
                        tag = "attach_camera",
                    ) {
                        attachOpen = false
                        onCamera()
                    }
                    AttachTile(
                        kind = AttachGlyphKind.Pictures,
                        label = stringResource(R.string.chat_attach_pictures),
                        tag = "attach_pictures",
                    ) {
                        attachOpen = false
                        onPictures()
                    }
                    AttachTile(
                        kind = AttachGlyphKind.Files,
                        label = stringResource(R.string.chat_attach_files),
                        tag = "attach_files",
                    ) {
                        attachOpen = false
                        onFiles()
                    }
                }
            }
        }
    }
}

/** The prompt waiting inside the input while the agent starts (2026-11-30). */
@Composable
private fun PendingInInput(text: String) {
    // 2026-11-30 (owner): the prompt waits inside the input, in the input's own shape and background. It eases
    // in when sent and out when the server accepts it or Pause takes it back. The last text stays while it leaves.
    var shown by remember { mutableStateOf("") }
    if (text.isNotBlank() && text != shown) shown = text
    AnimatedVisibility(
        visible = text.isNotBlank(),
        enter = fadeIn(tween(220)) + expandVertically(tween(220)),
        exit = fadeOut(tween(220)) + shrinkVertically(tween(220)),
    ) {
        Text(
            text = shown,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 2.dp)
                .semantics { testTag = TAG_COMPOSER_PENDING },
        )
    }
}

/** The text field: borderless, with the placeholder drawn under the text. */
@Composable
private fun ComposerField(
    draft: String,
    onDraftChange: (String) -> Unit,
    enabled: Boolean,
    onFocusChange: (Boolean) -> Unit,
    showPlaceholder: Boolean = true,
    busy: Boolean = false,
) {
    // 2026-12-01 (owner): while the agent runs and the field is empty, the placeholder says a message can be sent
    // without stopping it.
    val placeholder = stringResource(
        if (busy) R.string.chat_composer_placeholder_running else R.string.chat_composer_placeholder,
    )
    val label = stringResource(R.string.chat_composer_label)
    val muted = ChatTheme.chat.muted
    BasicTextField(
        value = draft,
        onValueChange = onDraftChange,
        enabled = enabled,
        maxLines = 6,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .heightIn(min = 40.dp)
            // 2026-12-01 (owner): a subtle transparency on the upper area of the text. The top 14 dp fade from
            // 45% to full, so a line of text stays readable and only the top edge softens.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.45f), Color.Black),
                        startY = 0f,
                        endY = 14.dp.toPx(),
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
            .onFocusChanged { onFocusChange(it.isFocused) }
            .semantics {
                testTag = TAG_COMPOSER_INPUT
                contentDescription = label
            },
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty() && showPlaceholder) {
                    Text(text = placeholder, style = MaterialTheme.typography.bodyLarge, color = muted)
                }
                inner()
            }
        },
    )
}

/**
 * The trailing control (2026-11-30, owner: the microphone becomes the arrow on the first character
 * and returns to the microphone when the input is empty; Pause while a turn runs).
 *
 * One fixed box and one circle for all three states. Only the gold fill fades and the icon
 * cross-fades, so the control never turns into a square or changes size on the way. The circle and the
 * tap target are both 32 dp (2026-12-01, owner), clipped to a circle so the ripple stays round; the
 * glyphs keep their proportion to it.
 */
@Composable
private fun ComposerTrailing(
    busy: Boolean,
    processing: Boolean = false,
    hasAttachments: Boolean = false,
    draft: String,
    sendEnabled: Boolean,
    voiceEnabled: Boolean,
    voiceLabel: String,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoice: () -> Unit,
) {
    val slot = when {
        // 2026-11-30 (owner, live steering): typed text is sent while the agent works, without a Stop.
        draft.isNotBlank() || hasAttachments -> ComposerSlot.Send
        busy -> ComposerSlot.Pause
        else -> ComposerSlot.Voice
    }
    val haptic = LocalHapticFeedback.current
    val gradient = goldAccentBrush()
    val pauseLabel = stringResource(R.string.task_action_pause)
    val sendLabel = stringResource(R.string.chat_send)
    val gold by animateFloatAsState(
        targetValue = if (slot == ComposerSlot.Voice) 0f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "trailingGold",
    )
    // 2026-12-01 (owner, item 9): while a sub-message is processed with the prompt in the input, the Pause mark
    // turns a little, back and forth. Delay-driven with finite tweens (no infinite animation), so the UI gates
    // still reach idle.
    val pausing = processing && slot == ComposerSlot.Pause
    var tilt by remember { mutableStateOf(false) }
    LaunchedEffect(pausing) {
        while (pausing) {
            delay(700L)
            tilt = !tilt
        }
        tilt = false
    }
    val pauseTurn by animateFloatAsState(
        targetValue = if (pausing && tilt) 12f else 0f,
        animationSpec = tween(durationMillis = 600),
        label = "pauseTurn",
    )
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val muted = ChatTheme.chat.muted
    val enabled = when (slot) {
        ComposerSlot.Send -> sendEnabled
        ComposerSlot.Voice -> voiceEnabled
        ComposerSlot.Pause -> true
    }
    val tag = when (slot) {
        ComposerSlot.Pause -> TAG_COMPOSER_STOP
        ComposerSlot.Send -> TAG_COMPOSER_SEND
        ComposerSlot.Voice -> TAG_COMPOSER_VOICE
    }
    val label = when (slot) {
        ComposerSlot.Pause -> pauseLabel
        ComposerSlot.Send -> sendLabel
        ComposerSlot.Voice -> voiceLabel
    }
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button) {
                when (slot) {
                    ComposerSlot.Pause -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStop()
                    }
                    ComposerSlot.Send -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSend()
                    }
                    ComposerSlot.Voice -> onVoice()
                }
            }
            .semantics {
                testTag = tag
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .alpha(if (enabled) 1f else 0.4f)
                .drawBehind { drawCircle(brush = gradient, alpha = gold) },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(targetState = slot, animationSpec = tween(durationMillis = 180), label = "trailingIcon") { current ->
                when (current) {
                    ComposerSlot.Pause -> PauseMark(
                        color = onPrimary,
                        size = 16.dp,
                        modifier = Modifier.graphicsLayer { rotationZ = pauseTurn },
                    )
                    ComposerSlot.Send -> Icon(
                        imageVector = ArrowUpGlyph,
                        contentDescription = null,
                        tint = onPrimary,
                        modifier = Modifier.size(17.dp).clearAndSetSemantics { },
                    )
                    ComposerSlot.Voice -> Icon(
                        imageVector = MicGlyph,
                        contentDescription = null,
                        tint = muted,
                        modifier = Modifier.size(22.dp).clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}

/** 2026-12-01 (item 11): the cover of a locked chat. Nothing of the chat is drawn under it. */
@Composable
private fun ChatLockGate(key: String, onUnlock: (String) -> Boolean) {
    var password by remember(key) { mutableStateOf("") }
    var wrong by remember(key) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp)
            .semantics { testTag = "chat_lock_gate" },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.chat_lock_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                wrong = false
            },
            singleLine = true,
            isError = wrong,
            label = { Text(stringResource(R.string.chat_lock_password)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().semantics { testTag = "chat_lock_password" },
        )
        if (wrong) {
            Text(
                stringResource(R.string.chat_lock_wrong),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { if (!onUnlock(password)) wrong = true },
            enabled = password.isNotEmpty(),
            modifier = Modifier.semantics { testTag = "chat_lock_unlock" },
        ) { Text(stringResource(R.string.chat_lock_unlock)) }
    }
}
