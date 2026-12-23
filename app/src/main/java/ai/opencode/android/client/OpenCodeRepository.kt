package ai.opencode.android.client

import ai.opencode.android.workflow.Worker
import ai.opencode.android.workflow.WorkflowAgents
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * The Android side of "the app is an OpenCode client".
 *
 * It owns no agent logic. Everything user-visible comes from two upstream
 * mechanisms and nothing else:
 *   * the REST API ([OpenCodeApi]) for lists, prompts, replies, MCP and config;
 *   * the SSE event stream ([OpenCodeEventStream]) for live progress, reduced by
 *     [Transcript].
 *
 * One repository instance is shared by the UI and by the on-device instrumented
 * tests, so the tests exercise the same client code the app runs (no parallel
 * test-only implementation).
 *
 * Phase 6 adds presentation-facing plumbing only: the server's own per-session
 * status (so a turn that is already running is visible right after a restart),
 * upstream's `revert`/`unrevert` (its undo/redo, which is how "retry the last
 * turn" is done - upstream has no regenerate endpoint), question replies, MCP
 * status objects kept whole, staged prompt attachments, and [UiError]
 * classification of every failure. No state here is a substitute for a server
 * fact; `draft` and `attachments` are the only two things the client owns, and
 * they exist because a composer has to hold text before the server has it.
 */
/** A workflow chat re-admits its instructions this often (prompts), so they stay in force (2026-11-30). */
internal const val WORKFLOW_NOTE_EVERY = 6

/** How long the workflow builder may take to answer (Create Custom Workflow, 2026-11-30). */
private const val BUILDER_TIMEOUT_MS = 240_000L

class OpenCodeRepository(
    baseUrl: String,
    private val username: String,
    private val password: String,
    workspaceDir: String?,
    /**
     * Where "the model the user last used" and their starred shortlist live.
     *
     * Phase 10 continuation v4 (item 3): the repository is rebuilt per project (the
     * instance directory changes), so anything remembered only in [UiState] is lost
     * exactly when the user opens a new chat or project - which is the reported
     * defect. Null is allowed so tests and one-off callers keep the old in-memory
     * behaviour; the app always passes the real store (AppContainer).
     */
    private val modelPreference: ModelPreference? = null,
    // v6.1: the app-side multi-key ring (upstream auth.json holds ONE credential
    // per provider, so several keys live here; the active one is pushed upstream).
    private val keyring: ai.opencode.android.security.ProviderKeyring? = null,
    /** 2026-12-03 (desktop parity, REV-01): where the backups of hunk reverts are kept (outside the project). */
    private val hunkBackupDir: java.io.File? = null,
    private val hunkReviewDir: java.io.File? = null,
    /** 2026-12-09: asks the device's git about a project folder (GitProbe); null leaves the restore notice without it. */
    private val gitProbe: ((String) -> String)? = null,
    /** 2026-12-10: writes a line to the runtime log (Settings > Diagnostics); null falls back to logcat. */
    private val appLog: ((String, String) -> Unit)? = null,
    /** 2026-12-20: the device's git, which moves a chat folder's branch with a restored prompt; null leaves the branch alone. */
    private val gitRunner: ai.opencode.android.projects.WorktreeMerge.Runner? = null,
    /** 2026-12-11 (fork option 2): new project folders and snapshot reads for a fork; null means a fork is not possible. */
    private val forkFolders: ForkFolders? = null,
    /**
     * v9.41 (owner item 7): the last successful provider snapshot, on disk.
     * A fresh process starts from yesterday's catalog instead of an empty
     * "loading models" surface, then swaps in the server's answer silently.
     */
    private val providersDisk: ProviderSnapshotDisk? = null,
    /**
     * v9.42 (owner): the last transcript, on disk, so opening the app paints
     * the conversation the user was reading instead of an empty chat screen
     * while the network answers. See [TranscriptDisk].
     */
    private val transcriptDisk: TranscriptDisk? = null,
    /** OpenCode's global config folder on this device; the app writes the config file there. */
    private val globalConfigDir: java.io.File? = null,
    /**
     * Which chats were started as workflow chats (2026-11-30). Null-safe default: the app passes the
     * device store; tests and one-off callers keep it in memory.
     */
    private val workflowChats: ai.opencode.android.workflow.WorkflowChatStore =
        ai.opencode.android.workflow.MemoryWorkflowChatStore(),
    /** Incognito Chats still on the server (2026-11-30). A chat a killed process left is deleted at the next start. */
    private val incognitoMarks: IncognitoMarks = MemoryIncognitoMarks(),
    /** The selected top-level mode and the Chat-mode sessions, kept on the device (2026-12-01). */
    private val appModes: AppModeStore = MemoryAppModeStore(),
    /** 2026-12-01 (item 11): pinned chats, kept on the device. */
    private val sessionPins: SessionPins = MemorySessionPins(),
    /** 2026-12-03 (owner, item 7): when each chat last got a sent message; orders the chat list. */
    private val sessionSent: SessionSentTimes = MemorySessionSentTimes(),
    /** 2026-12-03 (owner, item 6): the chats with GitHub on, kept across restarts. */
    private val githubChatStore: GitHubChatStore = MemoryGitHubChats(),
    /** 2026-12-01 (item 11): per-chat lock hashes, kept on the device. */
    private val sessionLocks: SessionLocks = MemorySessionLocks(),
    /** 2026-12-02 (slice 5): custom modes, and which chats run as one, kept on the device. */
    private val customModeStore: CustomModeStore = MemoryCustomModeStore(),
    private val customModeSessions: CustomModeSessionStore = MemoryCustomModeSessionStore(),
    /** 2026-12-02 (slice 5, Phase B): model proposals the user has saved or dismissed, and the custom-mode change log. */
    private val proposalStore: HandledProposalStore = MemoryHandledProposalStore(),
    private val customModePatches: CustomModePatchLog = CustomModePatchLog(MemoryCustomModePatchStore()),
    /** 2026-12-01 (item 12): unsent text per chat, kept on the device until it is sent or deleted. */
    private val drafts: DraftStore = MemoryDraftStore(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {

    /**
     * v11 (owner, B.108 follow-up): while a turn runs, the todo bar re-reads the
     * server's own list every few seconds, so a missed `todo.updated` frame cannot
     * pin the bar on an old step. One GET per tick; the first failure ends the poll
     * for that turn (one attempt, then report - no retry loop); an idle frame or a
     * session switch ends it too; a hard cap bounds it if no idle frame ever comes.
     */
    private var todoPoll: Job? = null


    data class UiState(
        val streaming: Boolean = false,
        val streamStatus: String = "idle",
        val serverVersion: String = "",
        val sessions: List<OpenCodeApi.SessionInfo> = emptyList(),
        val selectedSession: String = "",
        /**
         * The folder a new chat will be created in when no chat is selected: the worktree the user continued in.
         * Empty = the main checkout. Nothing is created until the first prompt, so switching never leaves an
         * empty "Untitled" chat behind.
         */
        val draftFolder: String = "",
        val transcript: Transcript.Snapshot = Transcript.Snapshot(emptyList()),
        /** Upstream's `MCP.Status` per server name - the `error` text is kept. */
        val mcp: Map<String, OpenCodeApi.McpEntry> = emptyMap(),
        val providers: OpenCodeApi.ProviderSnapshot? = null,
        /**
         * 2026-11-20 (owner): providers whose key is being checked after Save. The row shows
         * "Connecting" (yellow) between Not Ready and Ready while this holds the id.
         */
        val connectingProviders: Set<String> = emptySet(),
        /**
         * 2026-11-20 (owner): true once the session list has come back from the server. Until
         * then the chat menu shows a loading row, so an empty list never looks like deleted chats.
         */
        val sessionsLoaded: Boolean = false,
        val model: OpenCodeApi.ModelRef? = null,
    /**
     * Phase 10 continuation v4, item 3: the models the user starred in Settings,
     * in star order. Only these appear in the chat header's quick switch; the full
     * catalog stays in Settings.
     */
    val starredModels: List<OpenCodeApi.ModelRef> = emptyList(),
    /** Token totals of each subagent's own session (child session id -> input + output), for the subagent card. */
    val subagentTokens: Map<String, Long> = emptyMap(),
        val busy: Boolean = false,
        /**
         * The agent is working as the SERVER reports it (the stream or the running list), not the
         * optimistic Pause flag. The dots, the "Agent" header and the working bar follow this, so
         * they appear only once the prompt has really reached the agent (2026-12-01, owner).
         */
        val agentRunning: Boolean = false,
        /** Steering notes the agent has not read yet: they wait in the input and join the chat when read. */
        val pendingSteer: String = "",
        /** Raw upstream text of the last failed call, verbatim. */
        val error: String = "",
        /** What kind of "not working" that is; the UI maps it onto copy. */
        val errorKind: AgentAvailability = AgentAvailability.UNKNOWN,
        /** True once GET /global/health answered (the local agent is reachable). */
        val serverReachable: Boolean = false,
        val notice: String = "",
        /** 2026-12-12: what kind of notice [notice] is (green, yellow, red, plain). */
        val noticeTone: NoticeTone = NoticeTone.INFO,
        /** 2026-12-12: counts every notice set, so the same text twice still shows as a new bubble. */
        val noticeSeq: Int = 0,
        /** 2026-12-12: what is running that needs time (a restore, a return, a fork); empty when nothing is. */
        val progress: String = "",
        /** A restore paused because another chat in this folder changed files it would overwrite (see [RestoreGuard]). */
        val restoreWarning: RestoreWarning? = null,
        /** Result of the custom-provider form, shown under the form (empty when nothing was tried). */
        val customProviderStatus: String = "",
        /** The custom providers in the config file (the ones the user added), for edit and remove. */
        val customProviders: List<CustomProviderConfig.Saved> = emptyList(),
        /** Files staged for the next prompt, as upstream `FilePartInput`s. */
        val attachments: List<OpenCodeApi.Attachment> = emptyList(),
        /** Composer text. Owned by the client; the server has no draft concept. */
        val draft: String = "",
        /** 2026-12-02 (owner, item 9): counts each restore of an untouched prompt; the chat flies the capsule on a change. */
        val promptFlightSeq: Int = 0,
        val promptFlightText: String = "",
        /** True from the moment a prompt leaves the composer until the server accepts it (or it is taken back). */
        val awaitingAccept: Boolean = false,
        /** The text of that unaccepted prompt; the chat shows it as waiting. */
        val unacceptedPrompt: String = "",
        /** The workflow waiting to start with the next prompt; empty when none is used (2026-11-29). */
        /** Session id to the workflow it was started from; a missing id is an ordinary conversation. */
        val workflowChats: Map<String, ai.opencode.android.workflow.WorkflowChatRef> = emptyMap(),
        /** Incognito Chats open on this device (2026-11-30). Never listed, saved, or kept after they end. */
        val incognitoSessions: Set<String> = emptySet(),
        /** The top-level mode (2026-12-01): Agent, Chat or Workflow. Each mode shows only its own sessions. */
        val appMode: AppMode = AppMode.AGENT,
        /** Sessions started in Chat mode (device-side). */
        val chatSessions: Set<String> = emptySet(),
        /** 2026-12-01 (item 11): pinned chat ids. Pinned chats list first. */
        val pinned: Set<String> = emptySet(),
        /** 2026-12-01 (item 11): locked chat ids, and those unlocked for this visit. */
        val locked: Set<String> = emptySet(),
        val unlocked: Set<String> = emptySet(),
        /** 2026-12-01 (item 12): the chat (or blank-chat key) the composer text belongs to; null when none is kept. */
        val draftKey: String? = null,
        /** 2026-12-01 (item 12): chats with an unsent draft (the pencil marker). */
        val draftChats: Set<String> = emptySet(),
        /**
         * 2026-12-05 (owner: Bash edits in the Diff): the server's per-file diff of each completed prompt that ran a shell
         * command, keyed by the prompt's user message. Filled by [refreshTurnDiffs].
         */
        val turnDiffs: Map<String, List<WorkLog.ServerFile>> = emptyMap(),
        /** The session the waiting prompt was sent from; the chat shows the waiting prompt only there. */
        val unacceptedSession: String = "",
        /** Upstream's `GET /session/status` map (idle/busy/retry per session). */
        val sessionStatus: Map<String, OpenCodeApi.SessionStatusInfo> = emptyMap(),
        /**
         * OpenCode's permission policy as read from the global config
         * (`permission.<key> = ask|allow|deny`). Kept verbatim; an absent key is
         * upstream's own "ask" default and is not invented here.
         */
        val permissionPolicy: Map<String, String> = emptyMap(),
        /** 2026-11-20 (owner): permission keys whose change is still being applied (dispose + re-read). */
        val pendingPermissionKeys: Set<String> = emptySet(),
        /**
         * Which of upstream's two built-in agents the next prompt runs as:
         * [AGENT_BUILD] (the default) or [AGENT_PLAN]. Sent verbatim as
         * `PromptInput.agent`.
         */
        val agentMode: String = AGENT_BUILD,
        /** Workflow mode's workers, read from the global config's `agents` (see WorkflowAgents). */
        val workflowWorkers: List<Worker> = emptyList(),
        /** Workflow switch (2026-11-28, owner): on = every prompt carries the manager rules and the workers. */
        val workflowOn: Boolean = false,
        /** Owner option: the model may add workers itself, and the app saves them without asking. */
        val workflowAutoAdd: Boolean = false,
        /** 2026-12-01 (owner, item 6): chats with GitHub access on, in memory only. "" = the chat not yet created. */
        val githubChats: Set<String> = emptySet(),
        /** 2026-12-02 (slice 5): the device's custom modes, and the one a new chat starts in (null = plain Agent). */
        val customModes: List<CustomMode> = emptyList(),
        val activeCustomMode: String? = null,
        /** 2026-12-02 (slice 5, Phase B): proposal call ids the user has saved or dismissed. */
        val handledProposals: Set<String> = emptySet(),
        /** 2026-12-02 (slice 5, Phase B): custom modes whose latest change can be undone. */
        val undoableCustomModes: Set<String> = emptySet(),
        /**
         * The reasoning-variant id for the next prompt ("" = the model's own
         * default). Only sent when the current model's catalog row actually
         * lists it - `Model.variants` is per model, and the ids differ
         * (gpt-5 says low/medium/high/xhigh, others say none/high/max).
         */
        val thinkingVariant: String = "",
    ) {
        /** The selected session as the event stream/history reduced it. */
        val selected: Transcript.SessionView? get() = transcript.session(selectedSession)
        val selectedInfo: OpenCodeApi.SessionInfo? get() = sessions.firstOrNull { it.id == selectedSession }
        val messages: List<Transcript.Message> get() = selected?.messages ?: emptyList()
        /** 2026-12-02 (slice 5, Phase B): model proposals in the selected chat. Shown in Agent chats only. */
        val modeProposals: List<ProposalParse>
            get() = if (appMode != AppMode.AGENT) emptyList() else ModeProposals.scan(messages, handledProposals, customModes)
        /** The server's todo list for the selected session (see [Transcript.SessionView.todos]). */
        val todos: List<TodoItem> get() = selected?.todos ?: emptyList()
        val pendingAsks: List<Transcript.Prompt> get() = selected?.pending ?: emptyList()
        val pendingQuestions: List<Transcript.Question> get() = selected?.questions ?: emptyList()

        /**
         * Upstream's own retry state when the server is retrying a provider call
         * (`session.status` type `retry`, `{attempt, message, next}`). The event
         * stream is preferred; the REST map covers a client that joined late.
         */
        val retry: Transcript.RetryInfo?
            get() = selected?.retry
                ?: sessionStatus[selectedSession]?.takeIf { it.type == "retry" }?.let {
                    Transcript.RetryInfo(it.attempt, it.message, it.nextMs)
                }

        /** The error the SERVER reported for the selected session's last turn. */
        val turnError: Transcript.TurnError? get() = selected?.error

        /** Undo/retry needs a user message to revert to (upstream's own rule). */
        val canRetryTurn: Boolean get() = messages.any { it.role == "user" }

    }

    val api = OpenCodeApi(
        baseUrl = baseUrl,
        username = username,
        password = password,
        directory = workspaceDir,
        globalConfigDir = globalConfigDir,
    )

    var workspaceDir: String? = workspaceDir
        private set

    private val transcript = Transcript()
    /** 2026-12-02 (slice 5): the custom-mode records, read and written through the store. */
    private val customModeRegistry = CustomModeRegistry(customModeStore)

    private val _state = MutableStateFlow(
        UiState(
            workflowChats = workflowChats.all(),
            appMode = appModes.mode(),
            chatSessions = appModes.chatSessions(),
            pinned = sessionPins.all(),
            githubChats = githubChatStore.all(),
            locked = sessionLocks.lockedIds(),
            customModes = customModeRegistry.all(),
            handledProposals = proposalStore.all(),
            undoableCustomModes = undoableModes(),
        ),
    )
    /** v9.40: last successful provider snapshot - seeds the next refresh instantly. */
    private var providersCache: OpenCodeApi.ProviderSnapshot? = null

    /** Bumped after every key or provider change (see [applyCredentialChange]); guards stale reads in [refresh]. */
    @Volatile private var credentialEpoch = 0L

    /**
     * 2026-12-15 (owner: the selected branch snaps back to the main folder): the server lists a session only under its own
     * folder, so the app folder's list never holds a worktree chat. The chats this process opened in a worktree are
     * remembered here, so the list keeps them and their selection survives a refresh.
     */
    private val folderSessions: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    init {
        // v9.41 (owner item 7): a rebuilt repository (new project, restart) is
        // still the same app - the catalog on disk is its first frame.
        providersCache = runCatching { providersDisk?.load() }.getOrNull() ?: providersCache
        // 2026-12-01 (item 12): one place keeps every draft in step with the chat on screen.
        scope.launch { _state.collect { reconcileDrafts(it) } }
    }
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val stream = OpenCodeEventStream(
        baseUrl = baseUrl,
        username = username,
        password = password,
        directory = workspaceDir,
        onEvent = { ev ->
            transcript.apply(ev.type, ev.properties)
            // v9.34 (owner: the Stop key stayed stuck until leaving the page).
            // `publishTranscript` ORs in `sessionStatus[...]?.busy`, but that
            // map was only ever written by the bootstrap `refresh()` - a
            // snapshot taken while a turn ran said busy FOREVER, because
            // `session.idle` only cleared the transcript's own busy flag.
            // Live frames are newer truth than any snapshot: mirror them into
            // the map so both sources agree.
            reconcileSessionStatus(ev.type, ev.properties)
            if ((EventFrame.isSessionIdle(ev.type) || ev.type == "session.error") &&
                ev.properties.optString("sessionID") == _state.value.selectedSession
            ) {
                optimisticBusy = false
            }
            publishTranscript("event ${ev.type}")
            // The transcript is built from live frames, so a frame that was emitted
            // before this client subscribed is lost for good - and a prompt can be
            // run within a second of the app starting (the UI gates drive it exactly
            // that way). A turn that ENDS is therefore also a repair point: fetch the
            // authoritative messages for the selected session, which is cheap and
            // bounded (one request per turn, single-flight).
            // A turn that ends in an error sends no idle frame, so the todo poll stops on either.
            if (EventFrame.isSessionIdle(ev.type)) stopTodoPoll()
            if (EventFrame.isSessionIdle(ev.type)) {
                refreshMessages("turn ended", force = true)
            } else if (ev.type == "session.error") {
                // 2026-11-21: fetch the history once, so the error sits on its own message.
                // 2026-11-23: the turn may still be running (see confirmErrorEnded).
                refreshMessages("turn failed", force = true)
                confirmErrorEnded(ev.properties.optString("sessionID"))
            } else if (EventFrame.isSessionStatus(ev.type) &&
                !hasRows(_state.value.selectedSession)
            ) {
                // A status frame arrived for a turn this client is showing but has no
                // messages for: frames were missed upstream of it, so fetch once.
                refreshMessages("transcript after status")
            }
        },
        onStatus = { line -> _state.value = _state.value.copy(streamStatus = line) },
    )

    // ---- lifecycle ---------------------------------------------------------

    /** Subscribe to the server stream (the only source of live progress). */
    fun startStream() {
        if (!_state.value.streaming) {
            _state.value = _state.value.copy(streaming = true)
            stream.start()
        }
        refresh()
    }

    fun stopStream() {
        AgentActivity.release(this)
        stream.stop()
        _state.value = _state.value.copy(streaming = false, streamStatus = "stopped")
    }

    /**
     * Set by the screen. Called on the main thread after a fork has moved into its own project folder: the screen opens
     * that project and the fork's chat there. (folder, forked chat id, notice)
     */
    @Volatile
    var onForkMoved: ((String, String, String) -> Unit)? = null

    /**
     * 2026-12-12: the yellow "in progress" line of a restore, a return or a fork. Counted, so two overlapping pieces of work
     * keep it up until the last one ends (a plain set would clear it when the first one finished).
     */
    private val workCount = java.util.concurrent.atomic.AtomicInteger(0)

    /** A count with its noun: "1 file" or "2 files". The repository has no Android context, so it cannot use <plurals>. */
    private fun countOf(n: Int, one: String, many: String): String = "$n " + if (n == 1) one else many

    private fun beginWork(text: String) {
        workCount.incrementAndGet()
        _state.value = _state.value.copy(progress = text)
    }

    private fun endWork() {
        val left = workCount.updateAndGet { if (it > 0) it - 1 else 0 }
        if (left == 0) _state.value = _state.value.copy(progress = "")
    }

    /** Puts a notice on screen (used when the open project changes under a fork). */
    fun showNotice(text: String, tone: NoticeTone = NoticeTone.SUCCESS) {
        _state.value = _state.value.copy(noticeTone = tone, noticeSeq = _state.value.noticeSeq + 1, notice = text)
    }

    /** Point the client at another workspace (server-side instance scope). */
    fun setWorkspace(dir: String?) {
        workspaceDir = dir
        api.directory = dir
        refresh()
    }

    @Volatile
    private var messagesFetchInFlight = false

    /** One-shot guard for [enforceAskDefaults]; see that function's contract. */
    @Volatile
    private var askDefaultsEnforced = false

    /** Does the transcript already hold rows for [sid]? (`Snapshot` is per-session.) */
    private fun hasRows(sid: String): Boolean =
        _state.value.transcript.session(sid)?.messages?.isNotEmpty() == true

    /**
     * v9.42 (owner: cold open showed an empty chat): paint what the app ALREADY
     * has before the network is asked for anything. Returns true when it put
     * rows on screen. Only ever fills an empty transcript - a live turn is
     * never briefly replaced by an older copy.
     */
    private fun paintCachedSession(sid: String): Boolean {
        if (sid.isEmpty() || hasRows(sid) || sid in _state.value.incognitoSessions) return false
        val cached = runCatching { transcriptDisk?.load(sid) }.getOrNull()
        if (cached.isNullOrEmpty()) return false
        transcript.loadMessages(sid, cached)
        publishTranscript("transcript from cache")
        return true
    }

    /**
     * v9.42: one transcript fetch, used by the boot refresh and by a session
     * switch: paint the cache first ([paintCachedSession]), then ask the server,
     * then keep the disk copy current for the next cold start.
     */
    /**
     * 2026-12-06 (owner bug: restoring to the first prompt removed every diff): the messages a restore hides from the chat,
     * from its restore point on, per session. The Changes timeline still shows them, as prompts that were undone.
     */
    private val revertedTails = ConcurrentHashMap<String, List<OpenCodeApi.MessageInfo>>()

    /**
     * The messages the chat shows: everything before the session's restore point. The rest is kept in [revertedTails].
     * Without a restore point, or when the point is not in the list, nothing is hidden.
     */
    private fun visibleMessages(sid: String, all: List<OpenCodeApi.MessageInfo>): List<OpenCodeApi.MessageInfo> {
        val reverted = _state.value.sessions.firstOrNull { it.id == sid }?.revertMessageID.orEmpty()
        val at = if (reverted.isEmpty()) -1 else all.indexOfFirst { it.id == reverted }
        if (at < 0) {
            revertedTails.remove(sid)
            return all
        }
        revertedTails[sid] = dropUnsentPrompts(all.subList(at, all.size).toList())
        return all.subList(0, at).toList()
    }

    /**
     * 2026-12-08 (owner): a prompt stopped before any reply went back into the input. It was never sent, so it is not a
     * prompt on the timeline or in the diff. A prompt that got a reply stays, even if a later restore undid it.
     */
    private fun dropUnsentPrompts(tail: List<OpenCodeApi.MessageInfo>): List<OpenCodeApi.MessageInfo> =
        WorkLog.keepCheckpointPrompts(tail, { it.role }, busy = false)

    /**
     * 2026-12-06: the session as the Changes timeline shows it - the chat's messages plus the hidden tail from a restore
     * point, so the prompts a restore undid stay on the timeline, greyed out, with their diffs.
     */
    fun timelineView(sessionID: String): Transcript.SessionView? {
        // The same rule as the hidden tail (WorkLog.keepCheckpointPrompts): a prompt the agent never answered is not a checkpoint.
        val live = transcript.snapshot().session(sessionID)?.let { it.copy(messages = WorkLog.withoutUnsentPrompts(it.messages, it.busy)) }
        val tail = revertedTails[sessionID].orEmpty()
        if (tail.isEmpty()) return live
        val hidden = Transcript().also { it.loadMessages(sessionID, tail) }.snapshot().session(sessionID)?.messages.orEmpty()
        val base = live ?: Transcript.SessionView(sessionID = sessionID, busy = false, messages = emptyList(), pending = emptyList())
        // A message already in the live list is never repeated from the hidden tail (a repeat crashed the Diff list).
        val seen = base.messages.mapTo(HashSet()) { it.id }
        return base.copy(messages = base.messages + hidden.filter { it.id !in seen })
    }

    private suspend fun fetchMessages(sid: String, status: String, quiet: Boolean = false) {
        runCatching { api.messages(sid) }
            .onSuccess { all ->
                // 2026-12-03 (owner, item 3): a reverted turn leaves the transcript. Everything from the revert point on
                // is hidden, so a chat whose only turn was undone is blank again, as it was before the prompt.
                val list = visibleMessages(sid, all)
                transcript.loadMessages(sid, list)
                // Only the SELECTED session's fetch repaints the screen - a
                // late answer for a session the user left must not yank the
                // conversation they are reading.
                if (_state.value.selectedSession == sid) publishTranscript(status)
                if (sid !in _state.value.incognitoSessions) withContext(Dispatchers.IO) { runCatching { transcriptDisk?.save(sid, list) } }
            }
            .onFailure { t ->
                // v9.42 (owner): a cold-open fetch happens while the agent may
                // still be starting - that is loading, not failure, so it must
                // never paint a red banner. An explicit switch (quiet=false)
                // still reports, because there the user asked for it.
                if (quiet) Log.d("OpenCode/repo", "transcript fetch pending: ${t.message}")
                else fail("messages", t)
            }
    }

    /**
     * Re-read the selected session's messages from the server.
     *
     * Normally the transcript is fed by the event stream, which is live and cheap.
     * This exists for the two cases where the stream cannot be enough:
     *  - a turn just ended, so the server holds the final state regardless of which
     *    frames this client was subscribed for ([force] = true, one call per turn);
     *  - the app believes a turn is running for the selected session but its
     *    transcript has no messages at all, which means frames were missed.
     *
     * Single-flight, and never throws: a repair that fails must not disturb the UI.
     */
    private fun refreshMessages(status: String, force: Boolean = false) {
        val sid = _state.value.selectedSession
        if (sid.isEmpty()) return
        if (messagesFetchInFlight) return
        if (!force && hasRows(sid)) return
        messagesFetchInFlight = true
        scope.launch {
            try {
                val list = visibleMessages(sid, api.messages(sid))
                // The todo list is repaired with the messages: a missed
                // `todo.updated` frame must not leave the bar on an old step.
                val todos = runCatching { api.todos(sid) }.getOrNull()
                if (_state.value.selectedSession == sid) {
                    transcript.loadMessages(sid, list)
                    if (todos != null) transcript.setTodos(sid, todos)
                    publishTranscript(status)
                    // v9.42: the finished turn is what a cold restart should
                    // paint first, so the disk copy follows every turn end.
                    if (sid !in _state.value.incognitoSessions) withContext(Dispatchers.IO) { runCatching { transcriptDisk?.save(sid, list) } }
                }
            } catch (t: Throwable) {
                // Keep it quiet: the stream is the primary path and will report a real
                // failure on its own. A repair that could not run is not an error.
                Log.d("OpenCode/repo", "transcript repair failed: ${t.message}")
            } finally {
                messagesFetchInFlight = false
            }
        }
    }

    /** Pull the authoritative lists from the server (never fabricated locally).
     *
     * v9.40 (owner: "loading the model list and providers takes too long"):
     * this used to be ONE sequential chain - health, sessions, status, mcp,
     * the (slow) provider table, config, asks. Every section waited behind
     * `GET /provider`, whose cost upstream drives (auth read + catalog +
     * npm resolution). Now the independent sections run concurrently, each
     * landing in the UI as it answers, while everything that mutates the
     * transcript stays in ONE ordered stream (sessions -> messages -> status
     * -> permissions -> questions - the relative order they had before).
     * A cached provider snapshot also seeds the UI instantly on the first
     * refresh after a restart/project switch, then the fresh answer
     * replaces it (stale-while-revalidate; never invented by the client).
     */
    fun refresh() {
        clearLeftoverIncognito()
        scope.launch {
            providersCache?.let { cached ->
                _state.update { st ->
                    if (st.providers != null) st else st.copy(
                        providers = cached,
                        model = st.model ?: defaultModelHint(cached, persisted = modelPreference?.lastModel()),
                        starredModels = modelPreference?.starred() ?: st.starredModels,
                    )
                }
            }
            val errors = java.util.Collections.synchronizedList(ArrayList<String>())
            coroutineScope {
                launch {
                    runCatching { api.health() }.onSuccess { h ->
                        _state.update { st ->
                            st.copy(
                                serverVersion = h.optString("version"),
                                serverReachable = true,
                                error = "",
                                errorKind = AgentAvailability.READY,
                            )
                        }
                    }.onFailure {
                        errors.add("health: ${it.message}")
                        noteCallFailure(it)
                    }
                }
                launch {
                    runCatching { api.mcpEntries() }.onSuccess { m ->
                        _state.update { st -> st.copy(mcp = m) }
                    }.onFailure { errors.add("mcp: ${it.message}") }
                }
                launch {
                    val epoch = credentialEpoch
                    runCatching { api.providers() }.onSuccess { p ->
                        // 2026-11-22 (owner): a key or provider changed while this read was in flight,
                        // so the read may be stale (it would put back a removed key as "Ready").
                        if (epoch != credentialEpoch) return@onSuccess
                        providersCache = p
                        // v9.41 (owner item 7): through to disk (cheap; a
                        // failure here never affects the live state).
                        runCatching { providersDisk?.save(p) }
                        // OpenCode's own `default` map (providerID -> modelID);
                        // used as the model hint, never invented by the client.
                        // When this client instance has no choice in memory yet
                        // (new chat, new project, fresh process), the PERSISTED
                        // last-used model is the answer - not "the first
                        // connected provider" (Phase 10 v4, item 3).
                        _state.update { st ->
                            st.copy(
                                providers = p,
                                model = st.model ?: defaultModelHint(p, persisted = modelPreference?.lastModel()),
                                starredModels = modelPreference?.starred() ?: st.starredModels,
                            )
                        }
                    }.onFailure { errors.add("providers: ${it.message}") }
                }
                launch {
                    runCatching { api.globalConfig() }.onSuccess { cfg ->
                        val effective = enforceAskDefaults(cfg)
                        _state.update { st ->
                            st.copy(
                                permissionPolicy = parsePermissionPolicy(effective) + pendingPermission,
                                workflowWorkers = WorkflowAgents.fromConfig(cfg.optJSONObject("agents")),
                            )
                        }
                    }.onFailure { errors.add("config: ${it.message}") }
                }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    runCatching { sessionsAcrossWorktrees() }.onSuccess { list ->
                        val sel = _state.value.selectedSession
                        // 2026-11-20 (owner): a cold start opens a BLANK chat, not the most recent
                        // one. Only a chat already selected in this process is kept. The first
                        // prompt creates the session, and it then shows in the list.
                        val keep = if (sel.isNotEmpty() && (list.any { it.id == sel } || sel in folderSessions)) sel else ""
                        _state.update { st ->
                            st.copy(sessions = listedWithFolderChats(list, st.sessions), selectedSession = keep, sessionsLoaded = true)
                        }
                        // v9.42 (owner): the conversation shows FIRST from the
                        // disk cache (cold open) and is then confirmed by the
                        // server - an empty chat screen is no longer the first
                        // thing the user sees while the messages load.
                        val painted = paintCachedSession(keep)
                        if (keep.isNotEmpty() && (keep != sel || !painted)) {
                            launch {
                                runCatching { fetchMessages(keep, "transcript loaded", quiet = true) }
                                    .onFailure { errors.add("messages: ${it.message}") }
                            }
                        }
                        if (!painted && keep.isEmpty()) {
                            publishTranscript("sessions refreshed")
                        }
                    }.onFailure { errors.add("sessions: ${it.message}") }

                    runCatching { api.sessionStatus() }.onSuccess { m ->
                        _state.update { st -> st.copy(sessionStatus = m) }
                        publishTranscript("session status refreshed")
                    }.onFailure { errors.add("session status: ${it.message}") }

                    runCatching { api.pendingPermissions() }.onSuccess { list ->
                        transcript.replacePrompts(list.map { it.asPrompt() })
                        publishTranscript("permissions refreshed")
                    }.onFailure { errors.add("permissions: ${it.message}") }

                    runCatching { api.pendingQuestions() }.onSuccess { list ->
                        transcript.replaceQuestions(
                            list.map {
                                Transcript.Question(
                                    id = it.id,
                                    sessionID = it.sessionID,
                                    items = it.items.map { q ->
                                        Transcript.QuestionItem(
                                            header = q.header,
                                            question = q.question,
                                            options = q.options.map { o -> Transcript.QuestionOption(o.label, o.description) },
                                            multiple = q.multiple,
                                            custom = q.custom,
                                        )
                                    },
                                )
                            },
                        )
                        publishTranscript("questions refreshed")
                    }.onFailure { errors.add("questions: ${it.message}") }
                }
            }
            if (errors.isNotEmpty()) {
                val joined = synchronized(errors) { errors.joinToString("; ") }.take(400)
                _state.update { st -> st.copy(error = joined) }
            }
        }
    }

    /** Re-read only the session list (titles, revert markers, ordering). */
    fun refreshSessions() {
        scope.launch {
            runCatching { sessionsAcrossWorktrees() }.onSuccess { list ->
                val sel = _state.value.selectedSession
                _state.value = _state.value.copy(
                    sessions = listedWithFolderChats(list, _state.value.sessions),
                    sessionsLoaded = true,
                    selectedSession = if (sel.isNotEmpty() && (list.any { it.id == sel } || sel in folderSessions)) sel else _state.value.selectedSession,
                )
            }.onFailure { fail("sessions", it) }
        }
    }

    /** 2026-12-01 (item 12): the draft's owner: the session id, the blank chat's key for its mode, or null (Incognito). */
    private fun draftKeyOf(st: UiState): String? = when {
        st.selectedSession.isNotEmpty() && st.selectedSession in st.incognitoSessions -> null
        st.selectedSession.isNotEmpty() -> st.selectedSession
        else -> newChatDraftKey(st.appMode)
    }

    private fun draftChatIds(): Set<String> =
        drafts.all().filter { (key, text) -> !isNewChatDraftKey(key) && text.isNotBlank() }.keys

    /**
     * 2026-12-01 (item 12). The composer text belongs to [UiState.draftKey]. When the chat changes, the text on screen
     * is saved to the chat it was typed in, and the new chat's draft is loaded. Otherwise a changed text is saved.
     * Incognito Chats keep no draft.
     */
    private fun reconcileDrafts(st: UiState) {
        val current = draftKeyOf(st)
        if (st.draftKey != current) {
            val owner = st.draftKey
            if (owner != null) {
                val carried = current != null && isNewChatDraftKey(owner) && st.unacceptedSession == current
                if (carried) {
                    // The blank chat was just created by its own send: the text goes with it.
                    drafts.put(current!!, st.draft)
                    drafts.put(owner, "")
                } else {
                    drafts.put(owner, st.draft)
                }
            }
            val next = if (current == null) "" else drafts.get(current)
            _state.update { it.copy(draftKey = current, draft = next, draftChats = draftChatIds()) }
            return
        }
        if (current != null && drafts.get(current) != st.draft) {
            drafts.put(current, st.draft)
            _state.update { it.copy(draftChats = draftChatIds()) }
        }
    }

    fun selectSession(sessionID: String) {
        if (sessionID.isEmpty()) return
        if (sessionID != _state.value.selectedSession) endIncognito(_state.value.selectedSession)
        // v9.42 (owner: switching sessions showed an empty chat first): the
        // transcript already holds every session this process has seen, and
        // the disk holds yesterday's - either is on screen in the same frame
        // as the switch, and the server corrects it a moment later.
        // 2026-12-01 (item 11): only the chat being opened may stay unlocked; every other locked chat is locked again.
        _state.value = _state.value.copy(
            selectedSession = sessionID,
            draftFolder = "",
            transcript = transcript.snapshot(),
            unlocked = _state.value.unlocked.filter { it == sessionID }.toSet(),
        )
        paintCachedSession(sessionID)
        scope.launch { fetchMessages(sessionID, "transcript loaded") }
    }

    /**
     * 2026-12-01 (item 12): New shows a blank chat and creates nothing on the server. The chat exists from its first
     * send (see [sendPrompt]), so a blank chat that is never sent does not appear in Chats. [title] is no longer used:
     * a chat is titled from its first prompt. The blank chat's draft is kept under its mode.
     */
    @Suppress("UNUSED_PARAMETER")
    /**
     * 1.4 (GIT-01): the server's id for the open project, matched by its canonical folder (the same match the
     * revert gap check uses). Null when the server does not list the project yet.
     */
    suspend fun worktreeProjectID(projectPath: String): String? = withContext(Dispatchers.IO) {
        runCatching { api.projects() }.getOrDefault(emptyList()).firstOrNull { p ->
            p.optString("canonical") == projectPath
        }?.optString("id")?.takeIf { it.isNotEmpty() }
    }

    /**
     * 2026-12-14 (owner: "server does not know this project" on existing projects): what the server's project list
     * holds, for the runtime log when [worktreeProjectID] finds nothing. Separates "the list request failed" (server not
     * up) from "the list has no entry with this path" (and shows the paths it does hold).
     */
    suspend fun projectLookupReport(projectPath: String): String = withContext(Dispatchers.IO) {
        runCatching { api.projects() }.fold(
            onSuccess = { list ->
                val held = list.joinToString(" | ") { p -> "${p.optString("id")}@${p.optString("canonical")}" }
                "server lists ${list.size} project(s), none with canonical=$projectPath; held: ${held.take(800)}"
            },
            onFailure = { t ->
                "server project list failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(200)}"
            },
        )
    }

    /** The server's list for this folder, with this process's worktree chats added back (see [folderSessions]). */
    private fun listedWithFolderChats(
        list: List<OpenCodeApi.SessionInfo>,
        current: List<OpenCodeApi.SessionInfo>,
    ): List<OpenCodeApi.SessionInfo> =
        listed(list + current.filter { s -> s.id in folderSessions && list.none { it.id == s.id } })

    /**
     * The main folder's sessions plus each linked worktree's own. The server lists sessions per folder, so a
     * worktree chat was missing from every refresh: after one, the open chat fell back to the main folder and the
     * sheet marked master Active. Each worktree keeps its own chats, as Claude Code keeps sessions per worktree.
     */
    private suspend fun sessionsAcrossWorktrees(): List<OpenCodeApi.SessionInfo> {
        val main = api.listSessions()
        val root = api.directory ?: workspaceDir ?: return main
        val canonicalRoot = runCatching { java.io.File(root).canonicalPath }.getOrDefault(root)
        val pid = worktreeProjectID(canonicalRoot) ?: return main
        val folders = withContext(Dispatchers.IO) { runCatching { api.worktrees(pid) }.getOrDefault(emptyList()) }
            .map { it.directory }
            .filter { it.isNotEmpty() && !sameFolderPath(it, root) }
            .distinct()
        val extra = folders.flatMap { f ->
            withContext(Dispatchers.IO) { runCatching { api.listSessions(directory = f) }.getOrDefault(emptyList()) }
        }
        return (main + extra).distinctBy { it.id }
    }

    /** True when both paths name the same folder (trailing slashes and symlinks ignored). */
    private fun sameFolderPath(a: String, b: String): Boolean {
        if (a.trimEnd('/') == b.trimEnd('/')) return true
        return runCatching { java.io.File(a).canonicalPath == java.io.File(b).canonicalPath }.getOrDefault(false)
    }

    /**
     * Continue on a folder: a worktree, or the main checkout (empty = main). A blank chat opens there, as the draft of
     * that folder (2026-12-22, owner: moving between worktrees opens a blank chat, not an existing one). The first prompt
     * creates the chat. Switching itself creates nothing.
     */
    fun continueInWorktree(folder: String) {
        endIncognito(_state.value.selectedSession)
        val main = workspaceDir.orEmpty()
        val isMain = folder.isEmpty() || main.isEmpty() || sameFolderPath(folder, main)
        _state.update { st -> st.copy(selectedSession = "", draftFolder = if (isMain) "" else folder) }
        transcript.loadMessages("", emptyList())
        publishTranscript("continue in folder")
    }

    fun newSession(title: String?) {
        endIncognito(_state.value.selectedSession)
        _state.update { st -> st.copy(selectedSession = "") }
        transcript.loadMessages("", emptyList())
        publishTranscript("new chat")
    }

    /** Incognito Chat (2026-11-30, owner): a chat that is never saved, listed, or kept after it ends. */
    fun newIncognitoChat() {
        endIncognito(_state.value.selectedSession)
        scope.launch {
            runCatching { api.createSession(INCOGNITO_SESSION_TITLE) }.onSuccess { s ->
                incognitoMarks.add(s.id)
                _state.update { st ->
                    st.copy(incognitoSessions = st.incognitoSessions + s.id, selectedSession = s.id)
                }
                transcript.loadMessages(s.id, emptyList())
                publishTranscript("incognito chat created")
            }.onFailure { fail("create incognito chat", it) }
        }
    }

    /**
     * Ends an Incognito Chat: its data leaves the app now, and the server copy is deleted. If that delete
     * fails, the id stays marked and the next start deletes it.
     */
    private fun endIncognito(sessionID: String) {
        if (sessionID.isEmpty() || sessionID !in _state.value.incognitoSessions) return
        transcript.forget(sessionID)
        _state.update { st -> st.copy(incognitoSessions = st.incognitoSessions - sessionID) }
        scope.launch {
            // The local copy goes first and whatever the server says: an Incognito Chat keeps nothing on the device.
            withContext(Dispatchers.IO) { runCatching { transcriptDisk?.delete(sessionID) } }
            runCatching { api.deleteSession(sessionID) }.onSuccess { incognitoMarks.remove(sessionID) }
        }
    }

    /** Incognito Chats a killed process left on the server are deleted at the next start. */
    private fun clearLeftoverIncognito() {
        val left = incognitoMarks.all() - _state.value.incognitoSessions
        for (id in left) {
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { transcriptDisk?.delete(id) } }
                runCatching { api.deleteSession(id) }.onSuccess { incognitoMarks.remove(id) }
            }
        }
    }

    /** The chats the list shows: every server chat except the Incognito Chats, which are never listed. */
    private fun listed(list: List<OpenCodeApi.SessionInfo>): List<OpenCodeApi.SessionInfo> {
        val hidden = incognitoMarks.all()
        return ordered(list.filterNot { it.id in hidden || it.title == ai.opencode.android.workflow.WorkflowBuilder.SESSION_TITLE })
    }

    /**
     * 2026-12-03 (owner, item 7): newest sent message first. Opening a chat does not reorder it; only a sent
     * message does. A chat with no sent message on this device uses its creation time.
     */
    private fun ordered(list: List<OpenCodeApi.SessionInfo>): List<OpenCodeApi.SessionInfo> {
        val sent = sessionSent.all()
        return list.sortedByDescending { sent[it.id] ?: it.createdMs.takeIf { ms -> ms > 0L } ?: it.updatedAt }
    }

    /** Marks a chat as just sent to, and moves it to its place at the top of the list. */
    private fun markSent(sid: String) {
        if (sid.isEmpty()) return
        sessionSent.mark(sid, System.currentTimeMillis())
        _state.update { st -> st.copy(sessions = ordered(st.sessions)) }
    }

    /**
     * Create Custom Workflow (2026-11-30, owner): the model turns the user's request into an executable workflow
     * configuration. It runs in a throwaway session, hidden from the list, which is deleted after the reply. The
     * reply is checked by [ai.opencode.android.workflow.WorkflowBuilder.parse]. A failure throws, and the page says so.
     */
    suspend fun generateWorkflow(request: String, model: OpenCodeApi.ModelRef): ai.opencode.android.workflow.WorkflowTemplate =
        withContext(Dispatchers.IO) {
            val sid = api.createSession(ai.opencode.android.workflow.WorkflowBuilder.SESSION_TITLE).id
            try {
                api.promptAsync(sid, ai.opencode.android.workflow.WorkflowBuilder.promptFor(request), model = model)
                ai.opencode.android.workflow.WorkflowBuilder.parse(awaitBuilderReply(sid))
            } finally {
                runCatching { api.deleteSession(sid) }
            }
        }

    /** The builder's answer: the first completed assistant reply. Waits up to [BUILDER_TIMEOUT_MS]. */
    private suspend fun awaitBuilderReply(sid: String): String {
        val deadline = System.currentTimeMillis() + BUILDER_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val reply = api.messages(sid, limit = 10).lastOrNull { it.role == "assistant" }
            if (reply != null) {
                val info = reply.info
                if (info?.optJSONObject("error") != null) throw IllegalStateException("the builder model reported an error")
                if (info?.optJSONObject("time")?.has("completed") == true) {
                    return reply.parts
                        .filter { it.optString("type") == "text" }
                        .joinToString("\n") { it.optString("text") }
                }
            }
            delay(1500)
        }
        throw IllegalStateException("the builder model did not answer in time")
    }

    /**
     * Live steering (2026-11-30, owner): an instruction sent while the agent works. The running turn takes it at
     * its next step; nothing is stopped. It shows in the chat in the order it was sent. If the server refuses it,
     * the note leaves the chat and the text goes back into the composer.
     */
    fun steer(text: String) {
        val trimmed = text.trim()
        val sid = _state.value.selectedSession
        if (trimmed.isEmpty() || sid.isEmpty()) return
        // 2026-11-30 (owner): the note's id is the inbox id the server echoes in `session.inbox.delivered`,
        // so the note is marked "reached" exactly when the agent takes it.
        val inbox = "msg_" + java.util.UUID.randomUUID().toString().replace("-", "")
        val id = "steer-$inbox"
        transcript.addSteer(sid, id, trimmed, System.currentTimeMillis())
        markSent(sid)
        _state.update { st -> st.copy(draft = "") }
        publishTranscript("steer sent")
        scope.launch {
            runCatching { api.steer(sid, trimmed, inbox) }.onSuccess { watchSteers(sid) }.onFailure { t ->
                transcript.removeSteer(sid, id)
                _state.update { st ->
                    st.copy(draft = if (st.draft.isBlank()) trimmed else trimmed + "\n" + st.draft)
                }
                publishTranscript("steer refused")
                fail("steer", t)
            }
        }
    }

/** DELETE /session/:id — the server deletes; the client only asks. */
    fun deleteSession(sessionID: String) {
        scope.launch {
            runCatching { api.deleteSession(sessionID) }.onSuccess {
                // 2026-12-01 (item 11): a deleted chat leaves no pin, lock or unlock behind.
                drafts.put(sessionID, "")
                sessionPins.set(sessionID, false)
                githubChatStore.set(sessionID, false)
                sessionLocks.put(sessionID, null)
                val rest = _state.value.sessions.filterNot { it.id == sessionID }
                _state.value = _state.value.copy(pinned = sessionPins.all(), locked = sessionLocks.lockedIds(), unlocked = _state.value.unlocked - sessionID, draftChats = draftChatIds())
                _state.value = _state.value.copy(
                    sessions = rest,
                    selectedSession = if (_state.value.selectedSession == sessionID) (rest.firstOrNull()?.id ?: "") else _state.value.selectedSession,
                    noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Session deleted.",
                )
                publishTranscript("session deleted")
            }.onFailure { fail("delete session", it) }
        }
    }

    /**
     * Delete every session the server has for a project's directory. OpenCode's
     * `GET /session` takes a `directory` filter (the same field the client pins
     * per instance), so this is the server's own list scoped by workspace; each
     * id then goes through the normal DELETE endpoint.
     *
     * Used when a project is deleted so its history does not linger in the
     * session panel of another project.
     */
    fun deleteSessionsForDirectory(dir: String) {
        if (dir.isBlank()) return
        scope.launch {
            runCatching { api.listSessions(directory = dir) }.onSuccess { list ->
                list.forEach { s -> runCatching { api.deleteSession(s.id) } }
                refreshSessions()
            }.onFailure { fail("delete project sessions", it) }
        }
    }

    /** PATCH /session/:id — rename through the server (it owns titles). */
    fun renameSession(sessionID: String, title: String) {
        if (title.isBlank()) return
        scope.launch {
            runCatching { api.updateSessionTitle(sessionID, title.trim()) }.onSuccess { s ->
                _state.value = _state.value.copy(
                    sessions = _state.value.sessions.map { if (it.id == s.id) s else it },
                )
            }.onFailure { fail("rename session", it) }
        }
    }

    // ---- composer ----------------------------------------------------------

    fun setDraft(text: String) {
        _state.value = _state.value.copy(draft = text)
    }

    /** Stage a file for the next prompt (already copied into app-private storage). */
    fun attach(a: OpenCodeApi.Attachment) {
        _state.value = _state.value.copy(
            attachments = _state.value.attachments.filterNot { it.url == a.url } + a,
        )
    }

    fun detach(url: String) {
        _state.value = _state.value.copy(attachments = _state.value.attachments.filterNot { it.url == url })
    }

    fun clearAttachments() {
        _state.value = _state.value.copy(attachments = emptyList())
    }

    /**
     * Queue a prompt (server-side agent turn). Creates the session first when
     * none is selected, exactly like the TUI does. Attachments go in the same
     * `parts` array as upstream `FilePartInput`s; the server reads the file.
     */
    // ---- the prompt the server has not accepted yet (owner, 2026-11-23) -------------------
    // The user's text leaves the composer and waits in the chat until the server accepts it.
    // Pause in that window takes the text back into the composer and nothing reaches the
    // model. Once the server has accepted the prompt, Pause stops the turn as before.
    // [promptLock] makes "take it back" and "the request is going out" mutually exclusive.
    private val promptLock = Any()
    private var promptSeq = 0L
    private var cancelledSeq = -1L
    private var sendingSeq = -1L
    /**
     * The app's own word that a turn is running, from Send until the server says otherwise. The stream alone
     * is late: a prompt that is accepted but whose busy frame has not arrived yet must keep the Pause button.
     */
    @Volatile private var optimisticBusy = false
    /** One read-back loop per session: it watches the inbox for a steer the stream did not report. */
    private val steerWatch = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    /** 2026-11-29 (owner: Pause left the agent Running): a Pause that arrives while the prompt POST is in flight. */
    private var stopAfterSend = false

    /** Reads and clears [stopAfterSend]. */
    private fun takeStopAfterSend(): Boolean = synchronized(promptLock) {
        val f = stopAfterSend
        stopAfterSend = false
        f
    }

    /**
     * Workflow chats (2026-11-30, owner): a new conversation whose workflow is system-level
     * configuration. The instructions go to the new session as a synthetic note that is admitted
     * without starting a turn. They never go into the input field or into a user message.
     */
    private val workflowSetup = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.CompletableDeferred<Unit>>()
    private val promptsSinceNote = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun startWorkflowChat(t: ai.opencode.android.workflow.WorkflowTemplate) {
        endIncognito(_state.value.selectedSession)
        scope.launch {
            runCatching { api.createSession(t.name) }.onSuccess { s ->
                val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
                workflowSetup[s.id] = gate
                workflowChats.put(s.id, ai.opencode.android.workflow.WorkflowChatRef(t.id, t.name))
                _state.value = _state.value.copy(
                    sessions = listOf(s) + _state.value.sessions.filterNot { it.id == s.id },
                    selectedSession = s.id,
                    // The draft is kept: the workflow never writes to the input, and the user's text stays.
                    workflowChats = workflowChats.all(),
                )
                transcript.loadMessages(s.id, emptyList())
                publishTranscript("workflow chat created")
                runCatching {
                    api.sendInternalNote(
                        s.id,
                        ai.opencode.android.workflow.WorkflowTemplates.instructionsFor(t),
                        t.name,
                        delivery = "queue",
                        resume = false,
                    )
                }.onSuccess {
                    promptsSinceNote[s.id] = 0
                    gate.complete(Unit)
                    workflowSetup.remove(s.id)
                }.onFailure {
                    // The first send waits on this gate and fails with it; later sends re-send the note.
                    gate.completeExceptionally(it)
                    workflowSetup.remove(s.id)
                }
            }.onFailure { fail("create workflow chat", it) }
        }
    }

    /** Moves [text] out of the composer into the chat as waiting. Returns the prompt's sequence number. */
    fun beginPrompt(text: String): Long {
        val seq = synchronized(promptLock) { ++promptSeq }
        _state.update { st -> st.copy(awaitingAccept = true, unacceptedPrompt = text.trim(), draft = "", unacceptedSession = st.selectedSession) }
        return seq
    }

    /**
     * Pause before the server has the prompt: it is dropped and its text goes back into the
     * composer. Returns false when there is nothing to take back (the server already has it,
     * or the request is on its way), and the caller stops the turn instead.
     */
    fun cancelUnacceptedPrompt(): Boolean {
        if (!_state.value.awaitingAccept) return false
        val seq = synchronized(promptLock) {
            if (sendingSeq == promptSeq) return false
            cancelledSeq = promptSeq
            promptSeq
        }
        releaseUnaccepted(seq, restoreText = true)
        return true
    }

    /** Ends the waiting state of prompt [seq]; [restoreText] puts its text back into the composer. */
    private fun releaseUnaccepted(seq: Long, restoreText: Boolean) {
        val current = synchronized(promptLock) { seq == promptSeq }
        if (!current) return
        _state.update { cur ->
            // The composer takes back only what the user typed: never the workflow rules that
            // promptText() adds for the server.
            val back = if (restoreText) WorkflowAgents.stripBlocks(cur.unacceptedPrompt) else ""
            val draft = when {
                back.isBlank() -> cur.draft
                cur.draft.isBlank() -> back
                else -> back + "\n" + cur.draft
            }
            cur.copy(awaitingAccept = false, unacceptedPrompt = "", draft = draft)
        }
    }

    /** Sends prompt [seq] (from [beginPrompt]). A Pause taken before the request goes out wins. */
    fun sendPrompt(text: String, seq: Long) {
        val trimmed = text.trim()
        val files = _state.value.attachments
        if (trimmed.isEmpty() && files.isEmpty()) {
            releaseUnaccepted(seq, restoreText = false)
            return
        }
        scope.launch {
            // A Pause taken before this point wins: nothing is created, nothing is sent.
            val go = synchronized(promptLock) {
                if (cancelledSeq == seq) {
                    false
                } else {
                    sendingSeq = seq
                    true
                }
            }
            if (!go) return@launch
            setBusy(true)
            var accepted = false
            var sid = _state.value.selectedSession
            try {
                if (sid.isEmpty()) {
                    // The chat is created in the folder it was continued in (a worktree), or the main checkout.
                    val s = api.createSession(titleFor(trimmed, files), _state.value.draftFolder.takeIf { it.isNotEmpty() })
                    sid = s.id
                    // 2026-12-01 (item 12): the chat exists from its first send, in the mode it was started in.
                    val createdIn = _state.value.appMode
                    if (createdIn == AppMode.CHAT) appModes.addChatSession(sid)
                    // A GitHub switch turned on before this chat existed now belongs to it, and is kept.
                    if ("" in _state.value.githubChats) githubChatStore.set(sid, true)
                    // 2026-12-02 (slice 5): a chat started in a custom mode keeps that mode.
                    val customFor = _state.value.activeCustomMode
                    if (createdIn == AppMode.AGENT && customFor != null) customModeSessions.put(sid, customFor)
                    _state.value = _state.value.copy(
                        sessions = listOf(s) + _state.value.sessions,
                        selectedSession = sid,
                        draftFolder = "",
                        unacceptedSession = sid,
                        chatSessions = if (createdIn == AppMode.CHAT) _state.value.chatSessions + sid else _state.value.chatSessions,
                        // A GitHub switch turned on before the chat existed belongs to the chat that was just created.
                        githubChats = if ("" in _state.value.githubChats) _state.value.githubChats - "" + sid else _state.value.githubChats,
                    )
                }
                markSent(sid)
                val used = _state.value.model
                // v2 commits a staged revert when a prompt runs, which clears the marker on the
                // server. Remember whether one was set, so the session list can drop it below.
                val hadRevert = _state.value.sessions.firstOrNull { it.id == sid }?.revertMessageID.orEmpty().isNotEmpty()
                // Workflow chat: the instructions stay in force. The first send waits for the setup note,
                // the note is re-admitted every WORKFLOW_NOTE_EVERY prompts, and the first prompt after a
                // restart re-admits it too (the server may have dropped older notes from its context).
                val workflowRef = workflowChats.all()[sid]
                if (workflowRef != null) {
                    // A setup note that failed is not shown to the user: the send path re-admits it instead.
                    val setup = workflowSetup[sid]
                    val setupOk = setup == null || runCatching { setup.await() }.isSuccess
                    val since = promptsSinceNote[sid]
                    if (!setupOk || since == null || since >= WORKFLOW_NOTE_EVERY) {
                        ai.opencode.android.workflow.WorkflowTemplates.byId(workflowRef.templateId)?.let { t ->
                            // runCatching: a note that will not go must not block the user's prompt (internal, never shown).
                            runCatching {
                                api.sendInternalNote(
                                    sid,
                                    ai.opencode.android.workflow.WorkflowTemplates.instructionsFor(t),
                                    t.name,
                                    delivery = "queue",
                                    resume = false,
                                )
                            }.onSuccess { promptsSinceNote[sid] = 0 }
                        }
                    }
                    promptsSinceNote[sid] = (promptsSinceNote[sid] ?: 0) + 1
                }
                api.promptAsync(
                    sid,
                    promptText(trimmed, sid),
                    used,
                    agent = agentFor(sid),
                    variant = variantFor(used),
                    attachments = files,
                )
                accepted = true
                // Accepted (2026-11-30): the prompt stays in the chat until the server's own copy replaces it.
                if (trimmed.isNotEmpty()) transcript.addLocalPrompt(sid, "local-$seq", trimmed, System.currentTimeMillis())
                rememberUsedModel(used)
                _state.update { st ->
                    st.copy(
                        attachments = emptyList(),
                        error = "",
                        errorKind = AgentAvailability.READY,
                        notice = "",
                        awaitingAccept = false,
                        unacceptedPrompt = "",
                    )
                }
                publishTranscript("prompt accepted")
                if (takeStopAfterSend()) {
                    stopTurns()
                    return@launch
                }
                if (hadRevert) refreshSessionList(sid)
                // The user's own turn is on the server now; take it from there rather
                // than waiting for a frame that may have been emitted before this
                // client subscribed (run #16: the transcript stayed empty for 120s
                // while the server had the answer, and the screen is what the user
                // sees).
                refreshMessages("transcript after prompt", force = true)
                startTodoPoll(sid)
            } catch (t: Throwable) {
                // The server never got it: the text goes back into the composer, nothing is lost.
                takeStopAfterSend()
                releaseUnaccepted(seq, restoreText = true)
                fail("prompt_async", t)
            } finally {
                // Accepted: the turn is starting, so Pause stays. The optimistic flag gives way to the
                // server's own status once it is read (settleAccepted). Not accepted: nothing is running
                // on our account, so only the stream's word counts.
                if (accepted) settleAccepted(sid, seq) else setBusy(_state.value.transcript.busySessions().isNotEmpty())
            }
        }
    }

    /**
     * After the server accepted a prompt: read the server's running list for a few seconds. Once it shows the
     * session running, the server's status keeps Pause on; if it never does, the optimistic flag is dropped.
     */
    private fun settleAccepted(sid: String, seq: Long) {
        scope.launch {
            for (attempt in 1..8) {
                delay(500)
                if (synchronized(promptLock) { promptSeq != seq } || !optimisticBusy) return@launch
                val status = runCatching { api.sessionStatus() }.getOrNull() ?: continue
                _state.update { cur -> cur.copy(sessionStatus = status) }
                if (status.containsKey(sid)) break
            }
            if (synchronized(promptLock) { promptSeq != seq }) return@launch
            optimisticBusy = false
            publishTranscript("prompt started")
        }
    }

    /**
     * Watches the inbox for the steers of [sid] that the stream has not reported as taken. An item that has
     * left the server's pending list was taken. Stops when nothing is waiting, or after ten minutes.
     */
    private fun watchSteers(sid: String) {
        if (steerWatch[sid]?.isActive == true) return
        steerWatch[sid] = scope.launch {
            repeat(400) {
                delay(1_500)
                val waiting = transcript.unreachedSteers(sid)
                if (waiting.isEmpty()) return@launch
                val pending = runCatching { api.inboxPending(sid) }.getOrNull() ?: return@repeat
                var changed = false
                for (inbox in waiting) {
                    if (inbox !in pending && transcript.markSteerDelivered(inbox)) changed = true
                }
                if (changed) publishTranscript("steer taken")
            }
        }
    }

    /**
     * Pause (2026-12-01, owner): a steer the agent has not taken yet goes back into the composer, so nothing
     * the user wrote is lost. A steer that was already taken stays in the chat as reached.
     */
    private fun takeBackUndeliveredSteers() {
        val sid = _state.value.selectedSession
        val waiting = transcript.unreachedSteers(sid)
        if (sid.isEmpty() || waiting.isEmpty()) return
        scope.launch {
            val pending = runCatching { api.inboxPending(sid) }.getOrNull() ?: return@launch
            val texts = ArrayList<String>()
            for (inbox in waiting) {
                if (inbox !in pending) {
                    transcript.markSteerDelivered(inbox)
                    continue
                }
                // The server answers the cancel even for an item it has just taken, so read the list back.
                val cancelled = runCatching { api.cancelInbox(sid, inbox) }.isSuccess &&
                    runCatching { api.inboxPending(sid) }.getOrNull()?.let { inbox !in it } == true
                if (!cancelled) continue
                val text = transcript.steerText("steer-$inbox")
                transcript.removeSteer(sid, "steer-$inbox")
                if (text.isNotBlank()) texts.add(text)
            }
            if (texts.isNotEmpty()) {
                val back = texts.joinToString("\n")
                _state.update { st -> st.copy(draft = if (st.draft.isBlank()) back else back + "\n" + st.draft) }
            }
            publishTranscript("steer taken back")
        }
    }

    /** Run a shell command through OpenCode's own shell endpoint. */
    fun runShell(command: String) {
        val sid = _state.value.selectedSession
        if (sid.isEmpty()) {
            _state.value = _state.value.copy(error = "select or create a session first")
            return
        }
        scope.launch {
            setBusy(true)
            runCatching { api.shell(sid, command, SHELL_AGENT) }
                .onSuccess { publishTranscript("shell accepted ($it)") }
                .onFailure { fail("shell", it) }
            setBusy(_state.value.transcript.busySessions().isNotEmpty())
        }
    }

    /** POST /session/:id/abort — upstream's stop. Stops every running turn (see [stopTurns]). */
    fun abort() = stopTurns()

    /**
     * Pause (2026-11-29, owner: "Pause stops working; the agent stays Running"). Interrupts every
     * busy session, the selected one and any subagent child included. The server does not always
     * send an idle frame after a failed or stopped turn, so the status is read back and a session
     * the server still reports busy is settled here, so the chat leaves Running.
     */
    fun stopTurns() {
        // A Pause during the POST: the turn may not exist yet, so the stop is repeated right after the POST.
        synchronized(promptLock) { if (_state.value.awaitingAccept && sendingSeq == promptSeq) stopAfterSend = true }
        takeBackUndeliveredSteers()
        val st = _state.value
        val stoppedSid = st.selectedSession
        val sids = (
            st.transcript.busySessions() +
                st.sessionStatus.filterValues { it.busy }.keys +
                listOf(st.selectedSession)
            ).filter { it.isNotEmpty() }.distinct()
        if (sids.isEmpty()) return
        scope.launch {
            for (sid in sids) {
                runCatching { api.abortSession(sid) }.onFailure { fail("abort", it) }
            }
            var stillBusy = sids
            for (waitMs in listOf(1_000L, 2_000L)) {
                delay(waitMs)
                val status = runCatching { api.sessionStatus() }.getOrNull() ?: continue
                _state.update { cur -> cur.copy(sessionStatus = status) }
                stillBusy = sids.filter { status[it]?.busy == true }
                if (stillBusy.isEmpty()) break
            }
            for (sid in stillBusy) {
                transcript.markIdle(sid)
                _state.update { cur -> cur.copy(sessionStatus = cur.sessionStatus - sid) }
            }
            // 2026-12-01 (owner): a turn stopped before the model received or produced anything is not kept in the chat.
            // Its prompt goes back into the input, and the turn is reverted the way Undo reverts it.
            if (stoppedSid.isNotEmpty() && untouchedTurn(stoppedSid)) revertUntouchedTurn(stoppedSid)
            stopTodoPoll()
            setBusy(_state.value.transcript.busySessions().isNotEmpty())
            publishTranscript("stopped")
        }
    }

    /**
     * v9.19 token saver — upstream's `/compact` over POST /session/:id/summarize.
     * The server has the CURRENT model write a short summary of the history;
     * every later turn then resends that summary instead of the whole
     * transcript, which is where the per-step input tokens actually go. The
     * compaction itself streams like a normal turn (the event stream keeps the
     * transcript and busy state honest while it runs).
     */
    // ---- undo / retry (upstream's own revert choreography) -----------------

    /**
     * Checkpoint restores and return-to-latest run one at a time (bug report, phase 2): two of them on the same session
     * must never interleave, or the server marker, the restored files and the timeline disagree.
     */
    private val restoreLock = Mutex()

    /** The user's answer to the warning: go back anyway. */
    fun confirmRestoreAnyway() {
        val w = _state.value.restoreWarning ?: return
        _state.value = _state.value.copy(restoreWarning = null)
        if (w.userMessageID.isEmpty()) returnToLatestTurn(confirmed = true)
        else revertToTurn(w.userMessageID, w.trim, confirmed = true)
    }

    /** The user's answer to the warning: keep the files as they are. */
    fun dismissRestoreWarning() {
        _state.value = _state.value.copy(restoreWarning = null, noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Restore canceled. No files were changed.")
    }

    /** When a prompt of this chat (or its hidden tail) was sent, in ms; 0 when it is not known. */
    /** The chat folder, when it is a git folder the restore can move a branch in. */
    private fun gitFolder(sid: String): java.io.File? {
        val directory = _state.value.sessions.firstOrNull { it.id == sid }?.directory.orEmpty()
        if (directory.isBlank()) return null
        return java.io.File(directory).takeIf { java.io.File(it, ".git").exists() }
    }

    /** 2026-12-20 (owner): a restored prompt restores its commit too: the branch moves to the state before the prompt. */
    private suspend fun moveBranchToPrompt(sid: String, userMessageID: String, trim: Boolean) {
        val runner = gitRunner ?: return
        val folder = gitFolder(sid) ?: return
        val sentMs = messageCreatedMs(sid, userMessageID)
        val staged = _state.value.sessions.firstOrNull { it.id == sid }?.revertMessageID?.isNotEmpty() == true
        val moved = withContext(Dispatchers.IO) { ai.opencode.android.projects.PromptRestore.restoreTo(runner, folder, sid, sentMs, trim, staged) }
        appLog?.invoke("restore", if (moved != null) "branch moved to ${moved.take(7)}" else "branch not moved: no commit before the prompt")
    }

    /** Back to latest: the branch returns to where it was before the restore. */
    private suspend fun moveBranchBackToLatest(sid: String) {
        val runner = gitRunner ?: return
        val folder = gitFolder(sid) ?: return
        withContext(Dispatchers.IO) { ai.opencode.android.projects.PromptRestore.back(runner, folder, sid) }
    }

    private fun messageCreatedMs(sid: String, messageID: String): Long {
        transcript.snapshot().session(sid)?.messages?.firstOrNull { it.id == messageID }?.let { return it.createdMs }
        return revertedTails[sid]?.firstOrNull { it.id == messageID }?.info?.optJSONObject("time")?.optLong("created") ?: 0L
    }

    /**
     * The other chats in this chat's project folder whose prompts, sent at or after [sinceMs], changed files. A chat whose
     * list or diff cannot be read is not named: the guard warns only on what it can see.
     */
    private suspend fun otherChatsChangedSince(sid: String, sinceMs: Long): List<String> {
        val dir = _state.value.sessions.firstOrNull { it.id == sid }?.directory.orEmpty()
        if (dir.isEmpty()) return emptyList()
        val others = runCatching { api.listSessions(directory = dir) }.getOrNull().orEmpty().filter { it.id != sid }
        val chats = others.map { other ->
            val prompts = runCatching { api.messages(other.id) }.getOrNull().orEmpty()
                .filter { it.role == "user" }
                .map { m ->
                    val created = m.info?.optJSONObject("time")?.optLong("created") ?: 0L
                    val changes = created >= sinceMs &&
                        runCatching { api.sessionDiff(other.id, m.id) }.getOrNull().orEmpty().isNotEmpty()
                    RestoreGuard.Prompt(created, changes)
                }
            RestoreGuard.OtherChat(RestoreGuard.label(other.title), prompts)
        }
        return RestoreGuard.conflicts(sinceMs, chats)
    }

    private fun launchRestore(block: suspend () -> Unit) {
        scope.launch { restoreLock.withLock { block() } }
    }

    /**
     * "Retry the last turn": upstream's revert to the last user message, then the
     * same prompt queued again. The server clears its own staged revert when a new
     * prompt runs (`session/prompt.ts`: `if (session.revert) revert.cleanup(...)`),
     * so the client does not have to.
     */
    fun retryLastTurn() {
        val sid = _state.value.selectedSession
        if (sid.isEmpty()) return
        scope.launch {
            setBusy(true)
            try {
                abortUnlessIdle(sid)
                val target = lastUserBeforeRevert(sid) ?: return@launch
                if (WorkLog.isServerMessageId(target.id)) api.revert(sid, target.id)
                val text = userText(target)
                val files = userFiles(target)
                _state.value = _state.value.copy(draft = "", attachments = emptyList())
                if (text.isBlank() && files.isEmpty()) return@launch
                val used = _state.value.model
                api.promptAsync(
                    sid,
                    promptText(text, sid),
                    used,
                    agent = agentFor(sid),
                    variant = variantFor(used),
                    attachments = files,
                )
                rememberUsedModel(used)
                refreshSessionList(sid)
                publishTranscript("retry accepted")
            } catch (t: Throwable) {
                fail("retry", t)
            } finally {
                setBusy(_state.value.transcript.busySessions().isNotEmpty())
            }
        }
    }

    // ---- blocking asks -----------------------------------------------------

    /** The three upstream replies; the server decides what "always" means. */
    fun replyPermission(requestID: String, reply: String) {
        // v2 replies through the owning session, which the pending ask carries.
        val sid = transcript.prompt(requestID)?.sessionID.orEmpty()
        scope.launch {
            runCatching {
                check(sid.isNotEmpty()) { "unknown permission request $requestID" }
                api.replyPermission(sid, requestID, reply)
            }
                .onSuccess { _state.value = _state.value.copy(noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "Permission response “$reply” sent for request $requestID.") }
                .onFailure { fail("permission reply", it) }
        }
    }

    /**
     * Answer a question request: one array of selected labels per question, in the
     * order the server listed them (`QuestionV1.Reply`).
     */
    fun replyQuestion(requestID: String, answers: List<List<String>>) {
        val sid = transcript.question(requestID)?.sessionID.orEmpty()
        scope.launch {
            runCatching {
                check(sid.isNotEmpty()) { "unknown question $requestID" }
                api.replyQuestion(sid, requestID, answers)
            }
                .onSuccess { _state.value = _state.value.copy(noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "Answer sent.") }
                .onFailure { fail("question reply", it) }
        }
    }

    fun rejectQuestion(requestID: String) {
        val sid = transcript.question(requestID)?.sessionID.orEmpty()
        scope.launch {
            runCatching {
                check(sid.isNotEmpty()) { "unknown question $requestID" }
                api.rejectQuestion(sid, requestID)
            }
                .onSuccess { _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Question declined.") }
                .onFailure { fail("question reject", it) }
        }
    }

    // ---- MCP / providers / policy -----------------------------------------

    /**
     * Connect an MCP server through OpenCode's own `POST /mcp` (live, instance
     * state) and, when [persist], into `opencode.jsonc` via
     * `PATCH /global/config` so it survives a restart. Both are upstream
     * mechanisms; the app defines no MCP config format of its own.
     */
    fun addMcp(name: String, config: JSONObject, persist: Boolean) {
        scope.launch {
            runCatching { api.addMcp(name, config) }
                .onSuccess {
                    _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "$name: ${it.optString("status")}.")
                    runCatching { api.mcpEntries() }.onSuccess { m -> _state.value = _state.value.copy(mcp = m) }
                }
                .onFailure { fail("mcp add", it) }
            if (persist) {
                val patch = JSONObject().put("mcp", JSONObject().put(name, config))
                runCatching { api.patchGlobalConfig(patch) }
                    .onSuccess { _state.value = _state.value.copy(noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "$name saved to the global settings.") }
                    .onFailure { fail("mcp persist", it) }
            }
        }
    }

    fun disconnectMcp(name: String) {
        scope.launch { runCatching { api.disconnectMcp(name) }.onFailure { fail("mcp disconnect", it) } }
    }

    fun connectMcp(name: String) {
        scope.launch { runCatching { api.connectMcp(name) }.onFailure { fail("mcp connect", it) } }
    }

    /**
     * Refresh the MCP statuses. A server that the agent (or a person) wrote into
     * `opencode.json` is only loaded when OpenCode builds its instance, and that
     * happens once per instance: a plain re-read keeps showing the old list
     * (owner report 2026-10-30, the rea and context7 setups). So when no turn is
     * running, dispose the loaded instances first, the same remedy the permission
     * policy uses, and then read again. While a turn runs, dispose is skipped
     * because it would tear down the live turn; the notice asks for a refresh
     * after the turn ends.
     */
    fun refreshMcp() {
        scope.launch {
            if (_state.value.busy) {
                _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Wait for the current reply to finish, then refresh the MCP status.")
                runCatching { api.mcpEntries() }
                    .onSuccess { _state.value = _state.value.copy(mcp = it) }
                return@launch
            }
            runCatching { api.dispose() }
            runCatching { api.mcpEntries() }
                .onSuccess { _state.value = _state.value.copy(mcp = it) }
                .onFailure { fail("mcp", it) }
            connectDeclaredMcp()
        }
    }

    /**
     * Fallback for D1/D4 (2026-10-31): on the device a server the agent wrote into
     * the project's opencode.json did not appear after Refresh, while a server
     * added through [OpenCodeApi.addMcp] (POST /mcp) did. So Refresh also reads the
     * project file and connects, through POST /mcp, each declared server that the
     * runtime does not list yet. Nothing is persisted here; the file stays the
     * source of truth, and a server the runtime refuses is reported by name.
     */
    private fun connectDeclaredMcp() {
        val text = runCatching { api.fileContent("opencode.json") }.getOrNull()
        if (text.isNullOrBlank()) return
        val mcp = runCatching { JSONObject(text).optJSONObject("mcp") }.getOrNull() ?: return
        // 2026-11-29 (MCP audit): upstream v2 keeps servers under `mcp.servers`, and a v1 file lists
        // them directly under `mcp` beside `timeout`. Both are read, and upstream's own `disabled`
        // flag is honoured (`enabled: false` still counts, from v1 files).
        val declared = LinkedHashMap<String, JSONObject>()
        mcp.optJSONObject("servers")?.let { servers ->
            for (name in servers.keys()) servers.optJSONObject(name)?.let { declared[name] = it }
        }
        for (name in mcp.keys()) {
            if (name == "servers" || name == "timeout") continue
            mcp.optJSONObject(name)?.let { declared.putIfAbsent(name, it) }
        }
        val present = _state.value.mcp.keys
        var connected = 0
        val refused = mutableListOf<String>()
        for ((name, cfg) in declared) {
            if (name in present) continue
            if (cfg.optBoolean("disabled", false) || !cfg.optBoolean("enabled", true)) continue
            val body = JSONObject(cfg.toString())
            if (!body.has("type") && body.has("command")) body.put("type", "local")
            runCatching { api.addMcp(name, body) }
                .onSuccess { connected++ }
                .onFailure { refused += "$name: " + AccountRedaction.scrub(it.message.orEmpty()).take(120) }
        }
        if (connected > 0) {
            runCatching { api.mcpEntries() }.onSuccess { _state.value = _state.value.copy(mcp = it) }
        }
        if (connected > 0 || refused.isNotEmpty()) {
            val tail = if (refused.isEmpty()) "" else " Refused: " + refused.joinToString(", ") + "."
            _state.value = _state.value.copy(noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "Connected ${countOf(connected, "MCP server", "MCP servers")} from opencode.json.$tail")
        }
    }

    /**
     * Store a provider key in the Keystore-backed store and hand it to
     * OpenCode's own auth store over `PUT /auth/:providerID` (upstream
     * mechanism). The key is never written to a plaintext app file by us.
     */
    fun provisionProvider(
        providerID: String,
        apiKey: String,
        store: ai.opencode.android.security.SecretStore,
        answers: Map<String, String> = emptyMap(),
    ) {
        scope.launch {
            _state.value = _state.value.copy(connectingProviders = _state.value.connectingProviders + providerID)
            try {
                // 2026-11-22 (owner): no checks here. The server takes the key and the answers and
                // says what is wrong; a key the server accepts is then kept on the device.
                api.setProviderAuth(providerID, apiKey, answers)
                if (keyring != null) {
                    // v6.1: saving a key no longer destroys the previous one - the ring keeps them all.
                    keyring.add(providerID, apiKey)
                } else {
                    store.put(ai.opencode.android.security.SecretNames.providerSecretName(providerID), apiKey)
                }
                val p = applyCredentialChange(providerID)
                // The user just connected this provider: make it the model the
                // composer sends unless they already pinned one on it. Without
                // this, the hint stays on whatever provider the catalog listed
                // first (Phase 8: a `subconscious/...` id nobody had a key for).
                val cur = _state.value.model
                val next = if (cur?.providerID == providerID) cur else defaultModelHint(p, prefer = providerID) ?: cur
                _state.value = _state.value.copy(
                    providers = p,
                    model = next,
                    noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "API key for $providerID saved on this phone. Connected: " +
                        (if (p.connected.contains(providerID)) "yes" else "no") + "." +
                        (if (next != null && next != cur) " Model changed to ${next.providerID}/${next.modelID}." else ""),
                    error = "",
                    errorKind = AgentAvailability.READY,
                )
            } catch (t: Throwable) {
                providerFailed("connect $providerID", t)
            } finally {
                _state.value = _state.value.copy(connectingProviders = _state.value.connectingProviders - providerID)
            }
        }
    }

    fun revokeProvider(providerID: String, store: ai.opencode.android.security.SecretStore) {
        setProviderStatus("Removing the key for $providerID...")
        scope.launch {
            val problems = ArrayList<String>()
            // The agent first: if it refuses, the device keys stay, so the user can try again.
            runCatching { api.deleteProviderAuth(providerID) }.onFailure { problems.add("agent: ${it.message}") }
            if (problems.isEmpty()) {
                runCatching { keyring?.removeAll(providerID) }.onFailure { problems.add("device keys: ${it.message}") }
                runCatching { store.delete(ai.opencode.android.security.SecretNames.providerSecretName(providerID)) }
                    .onFailure { problems.add("device copy: ${it.message}") }
            }
            val p = runCatching { applyCredentialChange(providerID) }.getOrElse {
                problems.add("provider list: ${it.message}")
                null
            }
            val st = _state.value
            val cur = st.model
            _state.value = st.copy(
                providers = p ?: st.providers,
                model = if (p != null && cur?.providerID == providerID) defaultModelHint(p) else cur,
                noticeTone = if (problems.isEmpty()) NoticeTone.SUCCESS else NoticeTone.ERROR, noticeSeq = _state.value.noticeSeq + 1, notice = if (problems.isEmpty()) "API key for $providerID removed." else "Couldn’t fully remove the key for $providerID: ${problems.joinToString("; ")}.",
                customProviderStatus = if (problems.isEmpty()) {
                    "Removed the key for $providerID."
                } else {
                    scrubbed("Could not remove the key for $providerID: ${problems.joinToString("; ")}")
                },
            )
        }
    }

    /**
     * v6.1: make a SAVED key the active one (Settings, the per-key "Use" action).
     * Same upstream mechanism as provisioning: `PUT /auth/:id` + instance reset.
     */
    fun activateProviderKey(providerID: String, slot: String) {
        scope.launch {
            try {
                val ring = keyring ?: return@launch
                val value = ring.activate(providerID, slot)
                if (value == null) {
                    _state.value = _state.value.copy(error = "stored key could not be read; it was not activated", errorKind = AgentAvailability.UNKNOWN)
                    return@launch
                }
                api.setProviderAuth(providerID, value)
                val p = applyCredentialChange(providerID)
                val label = ring.active(providerID)?.label ?: slot
                _state.value = _state.value.copy(providers = p, noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "Now using “$label” for $providerID.", error = "")
            } catch (t: Throwable) {
                fail("activate key", t)
            }
        }
    }

    /**
     * v6.1: delete ONE saved key. Deleting the active key promotes the next saved
     * one (pushed upstream); deleting the last key disconnects the provider - the
     * same upstream DELETE the provider-level revoke uses. Never silent: every
     * branch says what the provider is now running on.
     */
    fun removeProviderKey(providerID: String, slot: String) {
        scope.launch {
            val ring = keyring
            if (ring == null) {
                setProviderStatus("Keys cannot be changed on this device.")
                return@launch
            }
            val r = runCatching { ring.remove(providerID, slot) }.getOrElse {
                providerFailed("remove key", it)
                return@launch
            }
            if (!r.removed) {
                setProviderStatus("That key is no longer stored on this device.")
                return@launch
            }
            // The device copy is already gone. Push the change to the agent, then re-read it either
            // way, so the status shows what the agent is really running on.
            val push = runCatching {
                when {
                    r.promotedKey != null -> api.setProviderAuth(providerID, r.promotedKey)
                    r.empty -> api.deleteProviderAuth(providerID)
                    else -> Unit
                }
            }
            val message = push.fold(
                onSuccess = {
                    when {
                        r.promotedKey != null -> "key deleted; $providerID now uses '${r.promoted?.label}'"
                        r.empty -> "last key deleted; $providerID is disconnected"
                        else -> "key deleted for $providerID"
                    }
                },
                onFailure = { "key deleted on this device, but the agent was not updated for $providerID: ${it.message}" },
            )
            val p = runCatching { applyCredentialChange(providerID) }.getOrNull()
            _state.value = _state.value.copy(
                providers = p ?: _state.value.providers,
                noticeTone = if (push.isSuccess) NoticeTone.SUCCESS else NoticeTone.ERROR, noticeSeq = _state.value.noticeSeq + 1, notice = message,
                customProviderStatus = scrubbed(message),
            )
        }
    }

    /**
     * Phase 10 continuation v4, item 2 (manual path): register a provider the
     * server's catalog does not know - the user's own OpenAI-compatible endpoint.
     *
     * Two upstream mechanisms, in this order:
     *
     *  1. `PATCH /global/config` writes the `provider.<id>` block (npm, baseURL,
     *     models) - the same document a hand-written `opencode.json` would carry;
     *  2. `PUT /auth/:id` stores the key in OpenCode's own auth store (the Keystore
     *     copy is kept for the app's own listing/revocation, exactly as the
     *     catalog path does).
     *
     * Then the instance is reset and re-read ([applyCredentialChange]), because a
     * config change - like a credential change - is only visible to the running
     * instance after upstream rebuilds it.
     *
     * The model hint follows the user's own input: the first model id they listed
     * becomes the current model when they do not have one on this provider. That is
     * the honest default for a provider the server has no `default` entry for.
     */
    fun addCustomProvider(
        providerID: String,
        displayName: String,
        baseUrl: String,
        models: List<String>,
        apiKey: String,
        store: ai.opencode.android.security.SecretStore,
    ) {
        val id = providerID.trim()
        val secretName = ai.opencode.android.security.SecretNames.providerSecretName(id)
        // 2026-11-22 (owner): no checks on what the user typed. The one refusal is a blank id,
        // because an empty key in the agent's config could stop the agent from loading. Everything
        // else goes to the server, and any problem it reports shows in the chat.
        if (CustomProviderConfig.patchFor(id, displayName, baseUrl, models) == null) {
            _state.value = _state.value.copy(
                customProviderStatus = "",
                error = "Add provider: the provider id is empty.",
                errorKind = AgentAvailability.UNKNOWN,
            )
            return
        }
        // A blank key on Edit keeps the key already stored for this id (the form never shows it).
        val keepKey = apiKey.isBlank() && runCatching { store.get(secretName) }.getOrNull() != null
        _state.value = _state.value.copy(customProviderStatus = "Adding $id...")
        scope.launch {
            try {
                val patch = CustomProviderConfig.patchFor(id, displayName, baseUrl, models)
                    ?: error("the provider id is empty")
                api.patchGlobalConfig(patch)
                // The server makes the provider an integration only after the reload that
                // patchGlobalConfig started. Wait for it (up to 10 s), then send the key whatever the
                // result: if the server still does not know the provider, it says so in the chat.
                var waited = 0
                while (waited < 20 && !api.integrationLoaded(id)) {
                    delay(500)
                    waited++
                }
                if (!keepKey) {
                    api.setProviderAuth(id, apiKey)
                    store.put(secretName, apiKey)
                }
                val p = applyCredentialChange(id)
                val firstModel = models.firstOrNull()
                val cur = _state.value.model
                val next = if (cur?.providerID == id) cur
                else if (firstModel != null) OpenCodeApi.ModelRef(id, firstModel)
                else defaultModelHint(p, prefer = id) ?: cur
                if (next != null) runCatching { modelPreference?.rememberModel(next) }
                val listed = p.allIds.contains(id)
                _state.value = _state.value.copy(
                    providers = p,
                    model = next,
                    noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "Custom provider $id saved. In the agent’s model list: " + (if (listed) "yes" else "no") + ".",
                    error = "",
                    errorKind = AgentAvailability.READY,
                    customProviderStatus = if (listed) {
                        "Added $id with ${models.size} model${if (models.size == 1) "" else "s"}. It is in the provider list."
                    } else {
                        "Saved $id. The agent does not list it yet; a problem, if any, is in the chat."
                    },
                )
                refreshCustomProviders()
            } catch (t: Throwable) {
                _state.value = _state.value.copy(customProviderStatus = "")
                providerFailed("add provider $id", t)
            }
        }
    }

    /**
     * A problem with a provider (a key or config the server refused, an unknown provider). It
     * goes to the chat banner with the server's own words. It is not a server outage, so it
     * does not set the "agent refused" headline. A call that never reached the agent is still
     * reported as unreachable.
     */
    private fun providerFailed(what: String, t: Throwable) {
        val status = (t as? OpenCodeApi.ApiException)?.status ?: -1
        setProviderStatus("$what failed: ${t.message}")
        if (status == -1) {
            fail(what, t)
            return
        }
        _state.value = _state.value.copy(
            error = AccountRedaction.scrub("$what failed: ${t.message}").take(500),
            errorKind = AgentAvailability.UNKNOWN,
        )
    }

    /** Shows a provider outcome on the Providers screen (the chat banner is not visible there). */
    private fun setProviderStatus(text: String) {
        _state.value = _state.value.copy(customProviderStatus = scrubbed(text))
    }

    private fun scrubbed(text: String): String = AccountRedaction.scrub(text).take(500)

    /** Re-reads the custom providers from the config file into [UiState.customProviders]. */
    fun refreshCustomProviders() {
        scope.launch {
            val list = runCatching { api.customProviders() }.getOrDefault(emptyList())
            _state.value = _state.value.copy(customProviders = list)
        }
    }

    /** Clears the form's last result. Called when the form opens, so an old result does not come back. */
    fun clearCustomProviderStatus() {
        if (_state.value.customProviderStatus.isNotEmpty()) {
            _state.value = _state.value.copy(customProviderStatus = "")
        }
    }

    /**
     * Removes a custom provider: its credentials first (they are found through the integration,
     * which the config removal would make disappear), then the config block, the Keystore copy,
     * and a refresh of the provider list. Asked for by the user (owner, 2026-11-21).
     */
    fun removeCustomProvider(providerID: String, store: ai.opencode.android.security.SecretStore) {
        val id = providerID.trim()
        setProviderStatus("Removing $id...")
        scope.launch {
            // Each step runs on its own: one failing must not leave the others undone, and the
            // list is re-read in every case, so the screen shows what is really there.
            val problems = ArrayList<String>()
            runCatching { api.deleteProviderAuth(id) }.onFailure { problems.add("keys: ${it.message}") }
            runCatching { api.removeProviderConfig(id) }.onFailure { problems.add("config: ${it.message}") }
            runCatching { store.delete(ai.opencode.android.security.SecretNames.providerSecretName(id)) }
                .onFailure { problems.add("device copy: ${it.message}") }
            val list = runCatching { api.customProviders() }.getOrElse {
                problems.add("config read: ${it.message}")
                _state.value.customProviders
            }
            val p = runCatching { applyCredentialChange(id) }.getOrElse {
                problems.add("agent list: ${it.message}")
                null
            }
            val st = _state.value
            val current = st.model
            _state.value = st.copy(
                providers = p ?: st.providers,
                model = if (p != null && current?.providerID == id) defaultModelHint(p) else current,
                customProviders = list,
                customProviderStatus = if (problems.isEmpty()) {
                    "Removed $id."
                } else {
                    scrubbed("Could not fully remove $id: ${problems.joinToString("; ")}")
                },
            )
        }
    }

    /**
     * PHASE 9 FIX (carried Phase 8 defect: "turns silently use the bundled
     * `opencode` provider instead of the configured one").
     *
     * Root cause, traced in upstream `provider/provider.ts` at the pinned
     * commit: the provider table is an `InstanceState` built ONCE per loaded
     * instance, and it reads `auth.json` (`auth.all()`) while being built.
     * `PUT /auth/:providerID` (`ControlHttpApi.authSet`) only writes that file;
     * it does not invalidate the instance. So after provisioning, the running
     * instance still has no `openrouter`/`google` entry:
     *  - a prompt naming that provider dies with `ProviderModelNotFoundError`
     *    (published only as `session.error`, no assistant message - the
     *    "silent empty turn" of Phase 8 rounds 6-18), and
     *  - a prompt without an explicit model falls to `Provider.defaultModel()`
     *    -> the only provider present, `opencode/big-pickle` (every
     *    `llm.provider=opencode` line in the Phase 8 evidence).
     * Upstream's own desktop client knows this: after `auth.set` it calls
     * `instance.dispose()` (packages/app/src/utils/server-compat.ts) so the
     * next request rebuilds the instance with the credential. This client
     * skipped that step. The fix is the same call, through the public API:
     * `POST /global/dispose` (upstream's "provider list changed" reset), then
     * re-read `GET /provider` - which is what forces the rebuild.
     */
    private fun applyCredentialChange(providerID: String): OpenCodeApi.ProviderSnapshot {
        // A failed dispose is not fatal for the credential write, but it means
        // the running instance may still be stale - say so instead of hiding it.
        runCatching { api.dispose() }.onFailure {
            _state.value = _state.value.copy(noticeTone = NoticeTone.ERROR, noticeSeq = _state.value.noticeSeq + 1, notice = "The key for $providerID changed, but the agent couldn’t reset. ${it.message.orEmpty()}")
        }
        // Reads started before this point may describe the old credentials; refresh() drops them.
        credentialEpoch++
        return api.providers()
    }

    /**
     * The hint the composer sends: the user's remembered model when this snapshot
     * still knows its provider, otherwise the Phase 9 rule. [persisted] is passed
     * explicitly by [refresh] (which reads the store once per refresh) and defaults
     * to the store's own value for the other callers.
     */
    private fun defaultModelHint(
        p: OpenCodeApi.ProviderSnapshot,
        prefer: String? = null,
        persisted: OpenCodeApi.ModelRef? = modelPreference?.lastModel(),
    ): OpenCodeApi.ModelRef? = DefaultModelHint.resolve(persisted, p, prefer)

    /**
     * Pin the model the client sends with each prompt. Defaults to OpenCode's
     * own `default` map from GET /provider; this only records the user's choice
     * in the request payload - resolution/validation stays server-side.
     */
    fun setModel(providerID: String, modelID: String) {
        val ref = OpenCodeApi.ModelRef(providerID, modelID)
        // Persist the choice: this is "the model the user last used", and it has to
        // survive the repository being rebuilt for another project (item 3).
        runCatching { modelPreference?.rememberModel(ref) }
        // Variant ids are PER MODEL (upstream `Model.variants`); a level picked
        // for the old model must not silently ride along to one that does not
        // list it, so it is kept only when the new model's row lists the same id.
        val current = _state.value.thinkingVariant
        val keep = current.isNotEmpty() &&
            _state.value.providers?.variantsOf(ref)?.contains(current) == true
        _state.value = _state.value.copy(
            model = ref,
            thinkingVariant = if (keep) current else "",
            noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Model changed to $providerID/$modelID.",
        )
    }

    /**
     * Switch between upstream's two built-in primary agents for the NEXT prompt.
     * Anything other than the two known names is refused rather than forwarded:
     * `PromptInput.agent` with an unknown name is a server-side error event
     * ("Agent not found"), and the switch must not be able to cause one.
     */
    fun setAgentMode(mode: String) {
        if (mode != AGENT_BUILD && mode != AGENT_PLAN) return
        _state.value = _state.value.copy(agentMode = mode)
    }

    /**
     * Workflow on/off (2026-11-28, owner): a switch next to Build and Plan, not a mode of its own.
     * It may be on with no workers (2026-11-29, owner); the manager then does the work itself.
     */
    /**
     * Switches the top-level mode (2026-12-01, owner). The chat that opens belongs to the new mode: the most recent
     * one of that mode, or a new one when there is none. Super agent is off outside Agent mode, so a Chat or
     * Workflow turn never carries Agent workers.
     */
    /**
     * Switch the mode. Returns true when a chat of that mode was selected. Otherwise nothing is created:
     * Agent and Chat start a new chat (their New), and Workflow shows its own Discovery (2026-12-01, slice 3 gap:
     * Workflow used to create an Agent session here).
     */
    fun setAppMode(mode: AppMode): Boolean {
        // 2026-12-02 (slice 5): a mode pick leaves any custom mode; selectCustomMode sets one again after this.
        if (_state.value.activeCustomMode != null) _state.update { it.copy(activeCustomMode = null) }
        if (_state.value.appMode == mode) return false
        appModes.saveMode(mode)
        _state.update { st ->
            st.copy(appMode = mode, workflowOn = if (mode == AppMode.AGENT) st.workflowOn else false)
        }
        val st = _state.value
        val existing = st.sessions.firstOrNull { modeOfSession(it.id, st.workflowChats, st.chatSessions) == mode }
        if (existing != null) {
            selectSession(existing.id)
            return true
        }
        if (mode == AppMode.WORKFLOW) {
            // The Agent chat on screen must not stay selected inside Workflow.
            _state.update { it.copy(selectedSession = "") }
        } else {
            newSession(null)
        }
        return false
    }

    /** 2026-12-02 (slice 5): the `agents` key of a custom mode that has a step limit. */
    private fun customAgentKey(modeID: String): String = CustomModeAgentConfig.agentKey(modeID)

    /** 2026-12-02 (slice 5): the agent a prompt runs as. A custom mode with a step limit has its own agent entry. */
    private fun agentFor(sid: String): String {
        val st = _state.value
        val id = customModeSessions.all()[sid]
        val mode = if (id == null) null else st.customModes.firstOrNull { it.id == id }
        return if (mode != null && mode.steps != null) customAgentKey(mode.id) else st.agentMode
    }

    private fun publishCustomModes() {
        _state.update { it.copy(customModes = customModeRegistry.all(), undoableCustomModes = undoableModes()) }
    }

    /** 2026-12-02 (slice 5, Phase B): the custom modes whose latest change has an earlier value to restore. */
    private fun undoableModes(): Set<String> =
        customModePatches.all().filterValues { CustomModePatchCodec.undoTarget(it) != null }.keys

    /**
     * 2026-12-02 (slice 5): create (id null) or change a custom mode, as the user. Returns why it was refused, or null
     * when it is saved. A step limit is written to the server's `agents` config, so the mode's chats run with it.
     */
    fun saveCustomMode(
        id: String?,
        name: String,
        instructions: String,
        steps: Int?,
        seniorEngineer: Boolean,
    ): CustomModeRefusal? = applyCustomMode(
        id, name, instructions, steps, seniorEngineer, CustomModePatchCodec.SOURCE_USER, reason = "",
    )

    /**
     * 2026-12-02 (slice 5, Phase B): one change to a custom mode, logged so it can be undone. Every change goes
     * through here, so "Undo last change" never drops a change the user made by hand.
     */
    private fun applyCustomMode(
        id: String?,
        name: String,
        instructions: String,
        steps: Int?,
        seniorEngineer: Boolean,
        source: String,
        reason: String,
    ): CustomModeRefusal? {
        val now = System.currentTimeMillis()
        val before = if (id == null) null else customModeRegistry.all().firstOrNull { it.id == id }
        if (id != null && before == null) return CustomModeRefusal.NOT_FOUND
        val result: CustomModeResult = if (before == null) {
            customModeRegistry.create(AppMode.AGENT, name, now, instructions, steps, seniorEngineer)
        } else {
            customModeRegistry.edit(before, name, instructions, now, steps, seniorEngineer)
        }
        return when (result) {
            is CustomModeResult.Refused -> result.why
            is CustomModeResult.Ok -> {
                val after = ModeSnapshot.of(result.mode)
                val prior = before?.let { ModeSnapshot.of(it) }
                if (prior != after) {
                    customModePatches.append(
                        ModePatch(result.mode.id, now, source, reason, before = prior, after = after),
                    )
                }
                publishCustomModes()
                writeCustomAgent(result.mode)
                null
            }
        }
    }

    /**
     * Writes the step limit of a custom mode to the server config (see [CustomModeAgentConfig]). Whether a running
     * server picks this up without a restart is unverified.
     */
    private fun writeCustomAgent(mode: CustomMode) {
        val steps = mode.steps ?: return
        scope.launch {
            runCatching { api.patchGlobalConfig(CustomModeAgentConfig.patch(mode.id, steps)) }
                .onFailure { fail("save custom mode", it) }
        }
    }

    /** 2026-12-02 (slice 5, Phase B): the user saved a model proposal. Returns why it was refused, or null when saved. */
    fun approveModeProposal(p: ModeProposal): CustomModeRefusal? {
        val refusal = applyCustomMode(
            p.modeID, p.name, p.instructions, p.steps, p.seniorEngineer, CustomModePatchCodec.SOURCE_MODEL, p.reason,
        )
        if (refusal == null) markProposalHandled(p.callID)
        return refusal
    }

    /** 2026-12-02 (slice 5, Phase B): the user dismissed a proposal, or it could not be read. It is not shown again. */
    fun dismissModeProposal(callID: String) = markProposalHandled(callID)

    private fun markProposalHandled(callID: String) {
        proposalStore.add(callID)
        _state.update { it.copy(handledProposals = proposalStore.all()) }
    }

    /**
     * 2026-12-02 (slice 5, Phase B): "Undo last change". Restores the values from before the mode's latest change, and
     * logs the undo as a change of its own, so undoing an undo is also possible.
     */
    fun undoCustomMode(id: String): CustomModeRefusal? {
        val target = CustomModePatchCodec.undoTarget(customModePatches.forMode(id))
            ?: return CustomModeRefusal.NOTHING_TO_UNDO
        return applyCustomMode(
            id, target.name, target.instructions, target.steps, target.seniorEngineer,
            CustomModePatchCodec.SOURCE_UNDO, reason = "",
        )
    }

    /** 2026-12-02 (slice 5): delete a custom mode. Its chats stay and run as plain Agent. */
    fun deleteCustomMode(id: String) {
        customModeRegistry.delete(id)
        _state.update { st ->
            st.copy(
                customModes = customModeRegistry.all(),
                activeCustomMode = if (st.activeCustomMode == id) null else st.activeCustomMode,
            )
        }
    }

    /** 2026-12-02 (slice 5): start a new chat that runs as [id], or as plain Agent when null. */
    fun selectCustomMode(id: String?) {
        if (id != null && _state.value.customModes.none { it.id == id }) return
        if (_state.value.appMode != AppMode.AGENT) setAppMode(AppMode.AGENT)
        _state.update { it.copy(activeCustomMode = id) }
        newSession(null)
    }

    fun setWorkflowOn(on: Boolean) {
        _state.value = _state.value.copy(workflowOn = on)
    }

    /** 2026-12-01 (item 11): lock a chat with a password. */
    fun setChatLock(sessionID: String, password: String) {
        if (password.isEmpty()) return
        sessionLocks.put(sessionID, ChatLock.make(password))
        _state.update { it.copy(locked = sessionLocks.lockedIds()) }
    }

    /** Remove a chat's lock. Needs the current password; false when it does not match. */
    fun removeChatLock(sessionID: String, password: String): Boolean {
        val stored = sessionLocks.hashOf(sessionID) ?: return true
        if (!ChatLock.verify(password, stored)) return false
        sessionLocks.put(sessionID, null)
        _state.update { it.copy(locked = sessionLocks.lockedIds(), unlocked = it.unlocked - sessionID) }
        return true
    }

    /** Open a locked chat for this visit. False for a wrong password. */
    fun unlockChat(sessionID: String, password: String): Boolean {
        val stored = sessionLocks.hashOf(sessionID) ?: return true
        if (!ChatLock.verify(password, stored)) return false
        _state.update { it.copy(unlocked = it.unlocked + sessionID) }
        return true
    }

    /** A locked chat is locked again the next time it is opened (called when the chat screen is left). */
    fun relockChats() {
        _state.update { if (it.unlocked.isEmpty()) it else it.copy(unlocked = emptySet()) }
    }

    /** 2026-12-01 (item 11): the mode a chat moves to (Chat <-> Agent); null for Workflow chats. */
    fun moveTargetOf(sessionID: String): AppMode? {
        val st = _state.value
        // A locked chat cannot be copied out of its lock: it must be unlocked first.
        if (sessionID in st.locked && sessionID !in st.unlocked) return null
        return when (modeOfSession(sessionID, st.workflowChats, st.chatSessions)) {
            AppMode.CHAT -> AppMode.AGENT
            AppMode.AGENT -> AppMode.CHAT
            AppMode.WORKFLOW -> null
        }
    }

    /**
     * 2026-12-01 (item 11): Move copies a chat with its history, attachments, pin, lock and GitHub setting, checks the
     * copy, and only then removes the original. If a step fails, the original stays and a partial copy is removed.
     * Chat <-> Agent: the copy stays in the same project; the mode stores decide where it is listed.
     */
    fun moveChat(sessionID: String, target: AppMode, options: MoveOptions = MoveOptions()) {
        val st = _state.value
        val source = modeOfSession(sessionID, st.workflowChats, st.chatSessions)
        if (target == source || source == AppMode.WORKFLOW || target == AppMode.WORKFLOW) return
        if (!moveAllowed(sessionID)) return
        copyAndRemove(sessionID, target, directory = null, options = options)
    }

    /**
     * 2026-12-03 (desktop parity, REV-01): reverts the hunks the user rejected in one file change. The file is written
     * off the UI thread; [onDone] receives the outcome (written, conflict, refused or failed) on the main thread.
     */
    /**
     * 2026-12-04 (desktop parity, REV-01): Keep or Reject for one hunk, written to the file at once. [onDone] gets the
     * outcome and the rejected hunks the file now reflects, so the screen shows what is really in the file.
     */
    fun setHunkRejected(
        change: WorkLog.Change,
        later: List<String>,
        hunk: Int,
        reject: Boolean,
        onDone: (HunkWriter.Outcome, Set<Int>) -> Unit,
    ) {
        scope.launch {
            val root = workspaceDir
            val backups = hunkBackupDir
            val reviews = hunkReviewDir
            val saved = reviews?.let { dir -> runCatching { HunkReviewStore.load(dir, change.partId) }.getOrNull() }
            val result: Pair<HunkWriter.Outcome, HunkWriter.ReviewState?> = when {
                root.isNullOrBlank() -> HunkWriter.Outcome.Refused("no project folder is open") to saved
                backups == null || reviews == null -> HunkWriter.Outcome.Refused("reviews are not available on this device") to saved
                else -> HunkWriter.toggle(
                    java.io.File(root.orEmpty()),
                    change.file,
                    change.patch,
                    saved,
                    hunk,
                    reject,
                    backups,
                    later,
                )
            }
            val (outcome, next) = result
            if (reviews != null && next != null && next != saved) {
                runCatching { HunkReviewStore.save(reviews, change.partId, next) }
            }
            val shown = next?.rejected ?: emptySet()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onDone(outcome, shown) }
        }
    }

    /**
     * 2026-12-04 (desktop parity, REV-01): the hunks to show for one change. They come from the review's own line diff
     * of the text before and after the edit, so a line that was only extended is not shown as rewritten. When that is
     * not possible (a new file, the file no longer matches the edit, or nothing to review), the server's patch is shown.
     */
    fun reviewOf(change: WorkLog.Change, later: List<String>, onDone: (HunkReview.FilePatch) -> Unit) {
        scope.launch {
            val server = HunkReview.parse(change.patch)
            val shown = runCatching {
                val root = workspaceDir
                val reviews = hunkReviewDir
                if (root.isNullOrBlank() || reviews == null || HunkReview.isNewFile(server)) return@runCatching null
                // 2026-12-05 (audit F1): the first view keeps the text before the edit, so a later edit to the file
                // cannot move the change out of reach. Reject uses this saved text.
                val base = HunkReviewStore.load(reviews, change.partId)
                    ?: HunkWriter.reviewStateOf(java.io.File(root), change.file, change.patch, later)?.also { fresh ->
                        runCatching { HunkReviewStore.save(reviews, change.partId, fresh) }
                    }
                    ?: return@runCatching null
                LineReview.build(base.before, base.after)?.patch?.takeIf { it.hunks.isNotEmpty() }
            }.getOrNull()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onDone(shown ?: server) }
        }
    }

    // 2026-12-12 (REV-02 F1, plan docs/progress/REV-F1-PLAN.md): the text before and after each edit is kept the first
    // time the app sees that edit completed, while the file still holds the state right after it. A later edit that
    // lands above an earlier one then cannot break Reject, because the earlier edit's text is already stored.
    private val reviewCaptureLock = Any()
    private val reviewCaptured: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val reviewCaptureAttempts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Runs on every transcript publish. Takes its own snapshot of the selected session's edits (cheap on the main thread),
     * then stores the missing review texts on the IO thread. Jobs are serialised by [reviewCaptureLock], so the last
     * frame's snapshot is always captured.
     */
    private fun captureReviews() {
        val dir = hunkReviewDir ?: return
        val root = workspaceDir?.takeIf { it.isNotBlank() } ?: return
        val sid = _state.value.selectedSession
        if (sid.isEmpty()) return
        val view = timelineView(sid) ?: return
        val turns = WorkLog.changes(view, _state.value.turnDiffs)
        scope.launch(Dispatchers.IO) {
            synchronized(reviewCaptureLock) { captureEdits(java.io.File(root), dir, turns) }
        }
    }

    /**
     * Stores the review text of every completed edit that has none yet. A success is remembered, so later frames do not
     * read the file again. A failure is retried on later frames, up to a limit: the file may hold a later edit this
     * snapshot did not show yet.
     */
    private fun captureEdits(root: java.io.File, dir: java.io.File, turns: List<WorkLog.TurnChanges>) {
        val chronological = turns.asReversed().flatMap { it.changes }.filter {
            it.patch.isNotBlank() && it.status == "completed" && !it.partId.startsWith(WorkLog.SERVER_PREFIX)
        }
        for (edits in chronological.groupBy { it.file.ifBlank { it.partId } }.values) {
            for (i in edits.indices) {
                val edit = edits[i]
                if (edit.partId in reviewCaptured) continue
                val tries = (reviewCaptureAttempts[edit.partId] ?: 0) + 1
                reviewCaptureAttempts[edit.partId] = tries
                if (tries > 20) continue
                runCatching {
                    if (HunkReviewStore.load(dir, edit.partId) != null) {
                        reviewCaptured.add(edit.partId)
                        return@runCatching
                    }
                    val later = edits.subList(i + 1, edits.size).map { it.patch }
                    val fresh = HunkWriter.reviewStateOf(root, edit.file, edit.patch, later) ?: return@runCatching
                    HunkReviewStore.save(dir, edit.partId, fresh)
                    reviewCaptured.add(edit.partId)
                }
            }
        }
    }

    /**
     * 2026-12-05 (owner: Bash edits in the Diff): fetches the server's diff of each completed prompt that ran a shell
     * command, once per prompt. Only those prompts can change files outside the edit tools, so the others are not asked.
     */
    fun refreshTurnDiffs(sessionID: String) {
        if (sessionID.isEmpty()) return
        val view = timelineView(sessionID) ?: return
        val known = _state.value.turnDiffs
        val wanted = LinkedHashSet<String>()
        // Group the messages by the prompt they answer; the prompt is done when its last reply is complete.
        var user = ""
        val ranShell = HashSet<String>()
        val lastReply = HashMap<String, Transcript.Message>()
        for (m in view.messages) {
            if (m.role == "user") {
                user = m.id
                continue
            }
            if (m.role != "assistant" || user.isEmpty()) continue
            lastReply[user] = m
            if (m.parts.any { it.type == "tool" && ToolKinds.of(it.tool) == ToolKind.SHELL }) ranShell.add(user)
        }
        for (u in ranShell) {
            if (u in known) continue
            if (lastReply[u]?.completed != true) continue
            wanted.add(u)
        }
        if (wanted.isEmpty()) return
        scope.launch {
            val fetched = LinkedHashMap<String, List<WorkLog.ServerFile>>()
            for (u in wanted) {
                val files = runCatching { api.sessionDiff(sessionID, u) }.getOrNull() ?: continue
                fetched[u] = files
            }
            if (fetched.isEmpty()) return@launch
            _state.value = _state.value.copy(turnDiffs = _state.value.turnDiffs + fetched)
        }
    }

    /**
     * REV-03 (server only, 2026-12-09): going back to a prompt is the server's staged revert,
     * `POST /api/session/:id/revert/stage`. The server restores the files from its snapshots and moves the boundary; a
     * revert already staged is moved by the server too, so nothing is cleared first. Trim also commits the staged revert
     * (`POST .../revert/commit`), which removes the later prompts. Refused while a turn runs.
     */
    fun revertToTurn(userMessageID: String, trim: Boolean = false, confirmed: Boolean = false) {
        val sid = _state.value.selectedSession
        if (sid.isEmpty() || userMessageID.isEmpty()) return
        if (_state.value.agentRunning) {
            _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Wait for the agent to finish, then restore.")
            return
        }
        beginWork("Restoring files…")
        launchRestore {
            try {
                // The confirmation is for trim prompts only: a restore without trim keeps the later prompts, so it asks nothing.
                if (!confirmed && trim) {
                    val others = otherChatsChangedSince(sid, messageCreatedMs(sid, userMessageID))
                    if (others.isNotEmpty()) {
                        _state.value = _state.value.copy(restoreWarning = RestoreWarning(others, userMessageID, trim))
                        return@launchRestore
                    }
                }
                val started = System.currentTimeMillis()
                val staged = api.revert(sid, userMessageID)
                Log.i("OpenCode/restore", "revert staged in ${System.currentTimeMillis() - started} ms")
                moveBranchToPrompt(sid, userMessageID, trim)
                if (trim) api.commitRevert(sid)
                // The checkpoint is shown from the restore point itself, so the screen does not wait for the session list.
                // Trim removes the later prompts on the server, so it refreshes the list first.
                if (trim) {
                    refreshSessionList(sid)
                } else {
                    _state.value = _state.value.copy(
                        sessions = _state.value.sessions.map { if (it.id == sid) it.copy(revertMessageID = userMessageID) else it },
                    )
                }
                fetchMessages(sid, "reverted to $userMessageID", quiet = true)
                publishTranscript("reverted to $userMessageID")
                Log.i("OpenCode/restore", "checkpoint shown after ${System.currentTimeMillis() - started} ms")
                // 2026-12-09: say what the server did. A missing snapshot means no file was restored at all.
                val restored = staged.optJSONArray("files")?.length() ?: 0
                val snapshot = staged.optString("snapshot")
                val (gap, detail) = if (snapshot.isBlank()) snapshotGap(sid, userMessageID) else (SnapshotGap.UNKNOWN to "")
                _state.value = _state.value.copy(noticeTone = if (restored > 0) NoticeTone.SUCCESS else NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = RevertOutcome.notice(snapshot, restored, gap, detail))
                // Sync the session list after the screen is up (trim already did it above).
                if (!trim) refreshSessionList(sid)
            } catch (t: Throwable) {
                fail("revert", t)
            } finally {
                endWork()
            }
        }
    }

    /**
     * 2026-12-09 (owner: files do not change): called only when the server saved no snapshot. Asks the server two things:
     * is this project a git repository on its side, and did the turns after the prompt record a snapshot. A read that
     * fails leaves that part unknown; nothing is guessed.
     */
    private fun snapshotGap(sid: String, userMessageID: String): Pair<SnapshotGap, String> {
        val dir = _state.value.sessions.firstOrNull { it.id == sid }?.directory.orEmpty()
        val project = runCatching {
            api.projects().firstOrNull { p ->
                val canonical = p.optString("canonical")
                canonical.isNotEmpty() && (dir == canonical || dir.startsWith("$canonical/"))
            }
        }.getOrNull()
        val projectIsGit: Boolean? = project?.let { it.optJSONObject("vcs") != null }
        // Only when the server says "not git" is the device's own git asked what it makes of the folder.
        val detail = if (projectIsGit == false) {
            runCatching { gitProbe?.invoke(project!!.optString("canonical")) ?: "" }.getOrDefault("")
        } else {
            ""
        }
        val turns = runCatching { api.turnSnapshots(sid) }.getOrNull()
            ?: return (RevertOutcome.gap(projectIsGit, 0, 0) to detail)
        // Newest first: the replies newer than the boundary prompt are the ones before it in the list.
        val boundary = turns.indexOfFirst { it.id == userMessageID }
        if (boundary <= 0) return (RevertOutcome.gap(projectIsGit, 0, 0) to detail)
        val replies = turns.subList(0, boundary).filter { !it.isUser }
        val gap = RevertOutcome.gap(projectIsGit, replies.size, replies.count { it.snapshotStart.isNotEmpty() })
        return (gap to detail)
    }

    /**
     * 2026-12-09 (REV-03, desktop parity): fork the selected session before a prompt. The server makes a child session
     * with the history before that prompt; the original is kept. The child is then opened. Refused while a turn runs.
     */
    /**
     * 2026-12-11 (fork option 2, owner-approved): the fork gets the files as they were before this prompt, in a new project
     * folder next to the original, read from the server's snapshot store. The original folder and its revert state are not
     * touched (see [ForkFilesFlow]). The chat is forked before the prompt, then moved into the new folder.
     */
    fun forkBefore(userMessageID: String) {
        val sid = _state.value.selectedSession
        if (sid.isEmpty() || userMessageID.isEmpty()) return
        if (_state.value.agentRunning) {
            _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Wait for the agent to finish, then fork.")
            return
        }
        beginWork("Creating the fork…")
        scope.launch {
            try {
                val session = _state.value.sessions.firstOrNull { it.id == sid }
                val dir = session?.directory.orEmpty()
                if (dir.isEmpty()) error("the chat's project folder is not known yet")
                val folders = forkFolders ?: error("the project store is not connected")
                val turns = api.turnSnapshots(sid)
                val folderName = java.io.File(dir).name + "-fork"
                val server = object : ForkFilesServer {
                    override fun forkSession(sessionID: String, beforeMessageID: String): String =
                        api.forkSession(sessionID, beforeMessageID).id
                    override fun moveSession(sessionID: String, directory: String) = api.moveSession(sessionID, directory)
                    override fun deleteSession(sessionID: String) = api.deleteSession(sessionID)
                    // The folder-scoped list, not getSession: getSession is scoped to the OPEN project and cannot see a
                    // session that has been moved into another folder.
                    override fun listedIn(sessionID: String, folder: String): Boolean =
                        api.listSessions(directory = folder).any { it.id == sessionID }
                }
                when (val outcome = ForkFilesFlow(server, folders).forkBefore(sid, turns, userMessageID, folderName)) {
                    is ForkFilesOutcome.Moved -> {
                        val folderLabel = java.io.File(outcome.folder).name
                        val notice = "Forked from before this prompt into project $folderLabel. " +
                            "${countOf(outcome.files, "file", "files")} written, matching their state before the prompt. " +
                            "Undo isn’t available in this fork yet."
                        appLog?.invoke("fork", "fork made in ${outcome.folder}: ${outcome.files} file(s) written, moved to the new folder")
                        refreshSessionList(sid)
                        // The open project follows the fork: the screen switches to the fork's folder and opens its chat there.
                        // It runs on the main thread, where the screen's state is changed.
                        withContext(Dispatchers.Main) { onForkMoved?.invoke(outcome.folder, outcome.childID, notice) }
                    }
                    is ForkFilesOutcome.KeptInOriginal -> {
                        appLog?.invoke("fork", "fork kept in the original folder: ${outcome.reason}")
                        refreshSessionList(sid)
                        selectSession(outcome.childID)
                        _state.value = _state.value.copy(
                            noticeTone = NoticeTone.ERROR, noticeSeq = _state.value.noticeSeq + 1, notice = "Forked from before this prompt, but the fork couldn’t move to its own folder. " +
                                "It still uses the current files, which were not rolled back.",
                        )
                    }
                    is ForkFilesOutcome.Unconfirmed -> {
                        appLog?.invoke("fork", "fork not confirmed in ${outcome.folder}: ${outcome.reason}")
                        refreshSessionList(sid)
                        _state.value = _state.value.copy(
                            noticeTone = NoticeTone.ERROR, noticeSeq = _state.value.noticeSeq + 1, notice = "Forked from before this prompt into ${java.io.File(outcome.folder).name}, but the app couldn’t " +
                                "confirm the folder is there. The chat wasn’t opened. Check the Projects page.",
                        )
                    }
                    is ForkFilesOutcome.Failed -> {
                        val line = "fork not made at '${outcome.step}': ${outcome.message}"
                        if (appLog != null) appLog.invoke("fork", line) else Log.w("OpenCode/fork", line)
                        refreshSessionList(sid)
                        _state.value = _state.value.copy(noticeTone = NoticeTone.ERROR, noticeSeq = _state.value.noticeSeq + 1, notice = ForkFailureText.notice(outcome.step))
                    }
                }
            } catch (t: Throwable) {
                fail("fork", t)
            } finally {
                endWork()
            }
        }
    }

    /**
     * REV-03 (server only): back to the newest state is the server's clear of the staged revert,
     * `DELETE /api/session/:id/revert`. The server puts the files back from its snapshots.
     */
    fun returnToLatestTurn(confirmed: Boolean = false) {
        val sid = _state.value.selectedSession
        if (sid.isEmpty()) return
        if (_state.value.agentRunning) {
            _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Wait for the agent to finish, then return to the latest version.")
            return
        }
        beginWork("Returning to the latest version…")
        launchRestore {
            try {
                // No other-chat confirmation here: back to latest only exists after a restore that did not trim, and the
                // owner's rule is that the confirmation appears only with trim prompts on.
                api.unrevert(sid)
                moveBranchBackToLatest(sid)
                revertedTails.remove(sid)
                // The server answered 204: the staged revert is gone. Clear the marker now, so the button does not wait
                // for the next list refresh.
                _state.value = _state.value.copy(
                    sessions = _state.value.sessions.map { if (it.id == sid) it.copy(revertMessageID = "") else it },
                )
                refreshSessionList(sid)
                fetchMessages(sid, "returned to latest", quiet = true)
                publishTranscript("returned to latest")
                _state.value = _state.value.copy(noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "You’re back on the latest version.")
            } catch (t: Throwable) {
                fail("unrevert", t)
            } finally {
                endWork()
            }
        }
    }

    /** The one-line result of a restore: how many files changed, and why any did not. */
    /**
     * 2026-12-05 (owner, audit F6 and F7): puts a review's comments into text for the chat. Each file is read again
     * from the project, and every comment is placed on its line's text (see [ReviewAnchors]); [onDone] gets the review
     * text, with a note first when a line moved, on the main thread.
     */
    fun prepareReview(
        key: String,
        comments: List<ReviewComments.Comment>,
        onDone: (String) -> Unit,
    ) {
        scope.launch {
            val root = workspaceDir
            val placed = ArrayList<ReviewComments.Comment>()
            var moved = 0
            var missing = 0
            for (file in comments.map { it.file }.distinct()) {
                val mine = comments.filter { it.file == file }
                val target = if (root.isNullOrBlank()) null else HunkWriter.resolveInside(java.io.File(root), file)
                val lines = target?.takeIf { it.isFile }
                    ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
                    ?.split("\n")
                    ?.map { it.trimEnd('\r') }
                    ?: emptyList()
                val result = ReviewAnchors.relocate(mine, lines)
                placed.addAll(result.comments)
                moved += result.moved
                missing += result.missing
            }
            val note = ReviewAnchors.note(ReviewAnchors.Placed(placed, moved, missing))
            val text = ReviewComments.formatFor(key, placed, note)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { onDone(text) }
        }
    }

    /** The hunks the review has rejected for this change, as saved on disk. */
    fun rejectedHunks(change: WorkLog.Change): Set<Int> {
        val dir = hunkReviewDir ?: return emptySet()
        return runCatching { HunkReviewStore.load(dir, change.partId)?.rejected }.getOrNull().orEmpty()
    }

    /** 2026-12-01 (item 11): Move an Agent chat into another project (its own workspace directory). */
    fun moveChatToProject(sessionID: String, directory: String, options: MoveOptions = MoveOptions()) {
        val st = _state.value
        if (directory.isBlank() || directory == api.directory) return
        if (modeOfSession(sessionID, st.workflowChats, st.chatSessions) != AppMode.AGENT) return
        if (!moveAllowed(sessionID)) return
        copyAndRemove(sessionID, AppMode.AGENT, directory, options)
    }

    /** A chat that is running, or locked and not unlocked, is not moved. */
    private fun moveAllowed(sessionID: String): Boolean {
        val st = _state.value
        if (sessionID == st.selectedSession && st.agentRunning) return false
        return !(sessionID in st.locked && sessionID !in st.unlocked)
    }

    /**
     * 2026-12-03 (owner, item 1): the copy keeps the chat's history, attachments and context, and the original is
     * removed last, after the copy is checked. The copy gets fresh ids in upstream's format: the copied messages used
     * to keep their old ids, which the server can refuse, and the random tail was not the server's shape. A failure is
     * logged with its class and the start of its message, and any partial copy is removed while the original exists.
     * [MoveOptions.keepOriginal] leaves the original in place.
     */
    private fun copyAndRemove(sessionID: String, target: AppMode, directory: String?, options: MoveOptions) {
        val wasChat = modeOfSession(sessionID, _state.value.workflowChats, _state.value.chatSessions) == AppMode.CHAT
        val keep = options.keepOriginal
        val contextOn = options.context
        scope.launch {
            // candidateID: the id asked of the server. copyID: the id the server confirmed. Either may be a leftover.
            var candidateID: String? = null
            var copyID: String? = null
            runCatching {
                val exported = api.exportSession(sessionID)
                val info = exported.getJSONObject("info")
                val messages = org.json.JSONArray(exported.getJSONArray("messages").toString())
                val candidate = newSessionID()
                candidateID = candidate
                info.put("id", candidate)
                ChatCopy.renumber(messages, sessionID, candidate)
                if (!options.attachments) ChatCopy.dropAttachments(messages)
                val importedID = api.importSession(info, messages, directory)
                copyID = importedID
                val copied = api.exportSession(importedID, directory).getJSONArray("messages").length()
                check(copied == messages.length()) { "copy incomplete: $copied of ${messages.length()}" }
                // The copy's getSession is skipped for another project: this instance cannot read that directory.
                // The export count above is the check there.
                val copySession = if (directory == null) api.getSession(importedID) else null
                if (!keep) api.removeSession(sessionID) // the only step that removes data, and it comes last; a refusal throws
                importedID to copySession
            }.onSuccess { (newID, copySession) ->
                val github = sessionID in _state.value.githubChats
                if (target == AppMode.CHAT) appModes.addChatSession(newID)
                if (wasChat && !keep) appModes.removeChatSession(sessionID)
                if (keep) {
                    // The original keeps its pin, lock and GitHub switch. The copy takes the context if asked.
                    if (contextOn && github) githubChatStore.set(newID, true)
                    if (contextOn) sessionLocks.hashOf(sessionID)?.let { hash -> sessionLocks.put(newID, hash) }
                } else {
                    if (github) {
                        githubChatStore.set(sessionID, false)
                        githubChatStore.set(newID, true)
                    }
                    if (sessionID in _state.value.pinned) {
                        sessionPins.set(newID, true)
                        sessionPins.set(sessionID, false)
                    }
                    sessionLocks.hashOf(sessionID)?.let { hash ->
                        sessionLocks.put(newID, hash)
                        sessionLocks.put(sessionID, null)
                    }
                }
                // A custom mode is part of the chat's context. An Agent copy keeps it when the context is carried.
                if (contextOn && target == AppMode.AGENT) {
                    customModeSessions.all()[sessionID]?.let { customModeSessions.put(newID, it) }
                }
                // The copy keeps the place the original had in the list.
                sessionSent.all()[sessionID]?.let { sessionSent.mark(newID, it) }
                val now = _state.value
                val chats = appModes.chatSessions()
                val rest = ordered(
                    listOfNotNull(copySession) +
                        now.sessions.filterNot { (it.id == sessionID && !keep) || it.id == newID },
                )
                val selected = when {
                    now.selectedSession != sessionID -> now.selectedSession
                    copySession != null && target == now.appMode -> newID
                    else -> rest.firstOrNull { modeOfSession(it.id, now.workflowChats, chats) == now.appMode }?.id.orEmpty()
                }
                val githubAfter = when {
                    keep -> if (contextOn && github) now.githubChats + newID else now.githubChats
                    github -> now.githubChats - sessionID + newID
                    else -> now.githubChats
                }
                _state.value = now.copy(
                    sessions = rest,
                    selectedSession = selected,
                    chatSessions = chats,
                    pinned = sessionPins.all(),
                    locked = sessionLocks.lockedIds(),
                    unlocked = if (keep) now.unlocked else now.unlocked - sessionID,
                    githubChats = githubAfter,
                )
                if (selected.isNotEmpty() && selected != now.selectedSession) selectSession(selected)
            }.onFailure { t ->
                // Logged for the device: the class and the start of the message. The chat's text is not logged.
                android.util.Log.w("ChatMove", "move failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(300)}")
                // Remove a partial copy only while the original still exists. If the original is gone, the copy is the
                // only one left, so it is kept. A candidate the server never created answers 404, which counts as removed.
                val leftover = copyID ?: candidateID
                val originalGone = runCatching { api.getSession(sessionID) }.isFailure
                if (leftover != null && !originalGone) runCatching { api.removeSession(leftover, directory) }
                fail("move chat", t)
            }
        }
    }

    private fun newSessionID(): String = UpstreamIds.create("ses_", System.currentTimeMillis(), 0L)

    /** 2026-12-01 (item 11): pin or unpin a chat. */
    fun setPinned(sessionID: String, pinned: Boolean) {
        sessionPins.set(sessionID, pinned)
        _state.update { it.copy(pinned = sessionPins.all()) }
    }

    fun setWorkflowAutoAdd(on: Boolean) {
        _state.value = _state.value.copy(workflowAutoAdd = on)
    }

    /** 2026-12-01 (owner, item 6): GitHub access for the selected chat. Temporary: it is not saved. */
    fun setGithubChat(on: Boolean) {
        val key = _state.value.selectedSession
        val set = _state.value.githubChats
        // 2026-12-03 (owner, item 6): saved per chat. It stays on until the user turns it off.
        if (key.isNotEmpty()) githubChatStore.set(key, on)
        _state.value = _state.value.copy(githubChats = if (on) set + key else set - key)
    }

    /**
     * The prompt text as sent: the manager rules in front while workflow is on, and the GitHub access block
     * while GitHub is on for [sid]. Never in Chat (Chat has no Plan/Build, no GitHub).
     */
    private fun promptText(text: String, sid: String): String {
        val st = _state.value
        val base = if (!st.workflowOn) {
            text
        } else {
            val models = st.starredModels.filterNot { ZenPolicy.hidden(it.providerID) }.map { "${it.providerID}/${it.modelID}" }
            WorkflowAgents.withRules(text, st.workflowWorkers, models)
        }
        // 2026-12-02 (slice 5): a Chat conversation gets the Chat rules; a chat in a custom mode gets that mode's text.
        val sessionMode = modeOfSession(sid, st.workflowChats, st.chatSessions)
        val withMode = when (sessionMode) {
            AppMode.CHAT -> ModeBlocks.chat(base)
            AppMode.AGENT -> {
                val id = customModeSessions.all()[sid]
                val mode = if (id == null) null else st.customModes.firstOrNull { it.id == id }
                if (mode == null) base else ModeBlocks.mode(base, mode.instructions, mode.seniorEngineer)
            }
            AppMode.WORKFLOW -> base
        }
        // Every Agent prompt tells the model how to change files (the edit tool first). Chat has no file changes.
        val withRules = if (sessionMode == AppMode.CHAT) withMode else ModeBlocks.withFileRules(withMode)
        return if (st.appMode != AppMode.CHAT && sid in st.githubChats) GitHubAccess.withAccess(withRules) else withRules
    }

    /** Subagent calls this app saw running (live), and the ones whose error was already forwarded. */
    private val liveSubagentCalls = HashSet<String>()
    private val forwardedSubagentCalls = HashSet<String>()

    /**
     * 2026-11-29 (owner): when a subagent card turns red, the exact error goes to the manager
     * through an internal note (`/synthetic`), never as a user message, so it cannot appear in
     * the chat or the composer. The note steers a running turn, or resumes an idle one, so the
     * workflow carries on unless the manager itself decides to stop. Only a call this app watched
     * run is forwarded, once, so old history is never replayed.
     */
    private fun forwardSubagentFailures(snap: Transcript.Snapshot) {
        val sid = _state.value.selectedSession
        val session = snap.sessions.firstOrNull { it.sessionID == sid } ?: return
        val calls = session.messages.flatMap { it.parts }.filter { it.tool == "subagent" && it.callID.isNotEmpty() }
        for (p in calls) if (p.status == "running" || p.status == "pending") liveSubagentCalls.add(p.callID)
        val fresh = calls.filter {
            it.status == "error" && it.callID in liveSubagentCalls && forwardedSubagentCalls.add(it.callID)
        }
        if (fresh.isEmpty()) return
        val workers = _state.value.workflowWorkers
        for (p in fresh) {
            val input = runCatching { org.json.JSONObject(p.input) }.getOrNull()
            val agentID = input?.optString("agent").orEmpty()
            val name = workers.firstOrNull { WorkflowAgents.idFor(it.name) == agentID }?.name
                ?: p.title.ifBlank { "subagent" }
            val error = p.error.ifBlank { p.output }.ifBlank { "unknown error" }
            val note = "A subagent \"$name\" failed with this error:\n$error\n" +
                "The Super agent run continues. Fix the cause, retry, use another worker, or tell the user what blocks the work."
            scope.launch(Dispatchers.IO) {
                runCatching { api.sendInternalNote(sid, note, "subagent error: $name") }
                    .onFailure { fail("forward subagent error", it) }
            }
        }
    }

    private val proposalsApplied = HashSet<String>()
    private var proposalsSeeded = false

    /**
     * 2026-11-28 (owner): the model adds workers itself. A reply that finished after the first
     * look may end with a `<workers>` block; with the option on, its workers are saved at once.
     * Messages already in the history when the app first looks are never applied.
     */
    private fun applyProposedWorkers(snap: Transcript.Snapshot) {
        val messages = snap.sessions.flatMap { it.messages }
        if (!proposalsSeeded) {
            messages.filter { it.completed }.forEach { proposalsApplied.add(it.id) }
            proposalsSeeded = true
            return
        }
        for (m in messages) {
            if (m.role != "assistant" || !m.completed || !proposalsApplied.add(m.id)) continue
            val text = m.parts.filter { it.type == "text" }.joinToString("") { it.text }
            val proposed = WorkflowAgents.proposed(text)
            if (proposed.isEmpty()) continue
            if (!_state.value.workflowAutoAdd) {
                // Not saved without the owner's option: say so, so the missing worker is explained.
                _state.value = _state.value.copy(
                    noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Super agent suggested ${countOf(proposed.size, "worker", "workers")}. Turn on “Let the model add workers” to save them.",
                )
                continue
            }
            val current = _state.value.workflowWorkers
            val known = current.map { WorkflowAgents.idFor(it.name) }.toSet()
            val added = proposed.filter { WorkflowAgents.idFor(it.name) !in known }.distinctBy { WorkflowAgents.idFor(it.name) }
            if (added.isEmpty()) continue
            saveWorkers(current + added)
            _state.value = _state.value.copy(noticeTone = NoticeTone.SUCCESS, noticeSeq = _state.value.noticeSeq + 1, notice = "Super agent added ${countOf(added.size, "worker", "workers")}.")
        }
    }

    private val subagentUsageAsked = HashSet<String>()

    // ---- live subagent text (2026-11-29, owner) ----------------------------------
    private var childPoll: kotlinx.coroutines.Job? = null

    /**
     * A subagent streams its own text in its child session. While a subagent call runs, the child's
     * messages are read again about once a second and merged into the transcript, so the Subagents
     * page shows the text as it is written, even when a delta frame was missed. The loop stops by
     * itself when no subagent call is running.
     */
    private fun ensureChildPoll() {
        if (childPoll?.isActive == true) return
        childPoll = scope.launch {
            while (true) {
                val running = runningChildIDs()
                if (running.isEmpty()) break
                for (child in running.take(4)) {
                    val list = withContext(Dispatchers.IO) { runCatching { api.messages(child) }.getOrNull() } ?: continue
                    transcript.loadMessages(child, list)
                }
                publishTranscript("subagent live")
                delay(1_000L)
            }
        }
    }

    private fun runningChildIDs(): List<String> {
        val sid = _state.value.selectedSession
        val messages = transcript.snapshot().session(sid)?.messages.orEmpty()
        return messages.flatMap { it.parts }
            .filter { it.tool == "subagent" && (it.status == "running" || it.status == "pending") }
            .mapNotNull { ai.opencode.android.client.SubagentCalls.childSessionID(it) }
            .distinct()
    }

    /**
     * 2026-11-28 (owner): the subagent card shows tokens. A subagent's tokens live in its own
     * session, so each child session is read once, in the background, and its total is kept.
     */
    fun ensureSubagentTokens(childIDs: List<String>) {
        val fresh = childIDs.filter { it.isNotEmpty() && subagentUsageAsked.add(it) }
        if (fresh.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            for (id in fresh) {
                runCatching { api.messages(id) }.onSuccess { list ->
                    // 2026-11-29 (owner): a child read before its first assistant reply has no
                    // tokens yet. Caching that zero would show 0 for good, so such a child is asked again.
                    val assistants = list.filter { it.role == "assistant" }
                    if (assistants.isEmpty()) {
                        subagentUsageAsked.remove(id)
                        return@onSuccess
                    }
                    val total = assistants.sumOf { m ->
                        val tokens = m.info?.optJSONObject("tokens")
                        (tokens?.optLong("input") ?: 0L) + (tokens?.optLong("output") ?: 0L)
                    }
                    _state.update { st -> st.copy(subagentTokens = st.subagentTokens + (id to total)) }
                }.onFailure { subagentUsageAsked.remove(id) }
            }
        }
    }

    /**
     * Workflow mode (2026-11-27, owner): save the workers. They are checked first, then written
     * to the global config's `agents` and the server reloads, so the manager and the workers
     * exist before the next prompt. Removing the last worker also leaves workflow mode.
     */
    fun saveWorkers(workers: List<Worker>) {
        val problems = WorkflowAgents.problems(workers)
        if (problems.isNotEmpty()) {
            _state.value = _state.value.copy(noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Super agent ran into a problem: ${problems.first()}")
            return
        }
        // 2026-11-28 (owner): the list changes at once. The config write and the server reload run
        // behind it; if the write fails, the list goes back to what it was.
        val before = _state.value.workflowWorkers
        _state.update { st -> st.copy(workflowWorkers = workers) }
        scope.launch {
            runCatching {
                api.patchGlobalConfig(org.json.JSONObject().put("agents", WorkflowAgents.additions(workers)))
                api.dispose()
                api.globalConfig()
            }.onSuccess { cfg ->
                _state.update { st ->
                    st.copy(
                        // 2026-11-29 (owner): a saved worker must show. If the read-back is empty right
                        // after a save, keep the list that was just written rather than drop it.
                        workflowWorkers = WorkflowAgents.fromConfig(cfg.optJSONObject("agents")).ifEmpty { workers },
                    )
                }
            }.onFailure {
                _state.update { st -> st.copy(workflowWorkers = before) }
                fail("Super agent save", it)
            }
        }
    }

    /**
     * Pick the reasoning-variant id for the next prompt; "" returns to the
     * model's default. Stored as given - [sendPrompt] checks the id against the
     * current model's own `variants` row at send time, which is also what keeps
     * a stale pick from being sent after the catalog changed underneath it.
     */
    fun setThinkingVariant(variant: String) {
        _state.value = _state.value.copy(thinkingVariant = variant)
    }

    /** The variant id to send with [model], or null when none applies. */
    private fun variantFor(model: OpenCodeApi.ModelRef?): String? {
        val v = _state.value.thinkingVariant
        if (v.isEmpty()) return null
        if (_state.value.providers?.variantsOf(model)?.contains(v) != true) return null
        return v
    }

    /**
     * Remember the model a turn was actually sent with. Covers the implicit case:
     * on a first run the hint comes from the heuristic, and once that model has
     * served a real turn it IS the model the user was using - which is what a new
     * chat should start from.
     */
    private fun rememberUsedModel(ref: OpenCodeApi.ModelRef?) {
        if (ref == null) return
        runCatching { modelPreference?.rememberModel(ref) }
    }

    /**
     * Star/unstar one model. The result is published in [UiState.starredModels], so
     * the chat header's quick switch and the Settings list both re-render from the
     * same value instead of each keeping its own copy of the shortlist.
     */
    fun setStarred(ref: OpenCodeApi.ModelRef, starred: Boolean) {
        // `runCatching` over the nullable store infers Result<List<ModelRef>?>, so the
        // fallback has to be the state we already publish (a Keystore/prefs failure must
        // not wipe the shortlist on screen).
        val list = runCatching { modelPreference?.setStarred(ref, starred) }
            .getOrNull() ?: _state.value.starredModels
        _state.value = _state.value.copy(starredModels = list)
    }

    // 2026-11-29 (owner): Zen models are never starred automatically. The old one-time seed of the
    // Zen free models was removed; a star is only what the user sets.

    /** Clear the client-side model hint so the server applies its own default. */
    fun clearModel() {
        _state.value = _state.value.copy(model = null, noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Using the server’s default model.")
    }

    /**
     * Permission choices the server has not confirmed yet, by key. A config re-read keeps
     * them, so a read that lands mid-write cannot undo a tap.
     */
    private val pendingPermission = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Permission writes run one at a time, in the order they were tapped. */
    private val permissionWrites = Mutex()

    /**
     * Set one permission key's policy (`permission.<key> = ask|allow|deny`).
     *
     * 2026-11-21 (owner): the tapped value shows at once and nothing waits for the server.
     * The write runs in the background. If the server does not take it, the table goes back
     * to what the config stores, and the error says so.
     */
    fun setPermissionPolicy(key: String, action: String) {
        pendingPermission[key] = action
        _state.update { st ->
            st.copy(
                permissionPolicy = st.permissionPolicy + (key to action),
                // 2026-11-20 (owner): a toggle takes seconds - Settings shows it is being applied.
                pendingPermissionKeys = st.pendingPermissionKeys + key,
            )
        }
        scope.launch {
            permissionWrites.withLock {
                val wanted = pendingPermission[key] ?: return@withLock
                try {
                    val patch = JSONObject().put("permission", JSONObject().put(key, wanted))
                    runCatching { api.patchGlobalConfig(patch) }
                        .onSuccess {
                            pendingPermission.remove(key, wanted)
                            // v8 fix round (owner's issue 4): a loaded instance keeps the
                            // config it booted with, so a patched policy only governed
                            // the NEXT project the server loaded - the running one kept
                            // acting on the old rules and the table looked decorative.
                            // Disposing the loaded instances (the same remedy Phase 9
                            // proved for stale credentials) makes the new policy real
                            // from the next turn onward.
                            runCatching { api.dispose() }
                            refreshPermissionPolicy(notice = "Permission “$key” set to $wanted.")
                        }
                        .onFailure {
                            pendingPermission.remove(key, wanted)
                            refreshPermissionPolicy(notice = "")
                            fail("permission policy", it)
                        }
                } finally {
                    _state.update { st -> st.copy(pendingPermissionKeys = st.pendingPermissionKeys - key) }
                }
            }
        }
    }

    /** Re-read the stored policy, keeping any choice that is still being written. */
    private fun refreshPermissionPolicy(notice: String) {
        runCatching { api.globalConfig() }.onSuccess { cfg ->
            _state.update { st ->
                st.copy(
                    permissionPolicy = parsePermissionPolicy(cfg) + pendingPermission,
                    noticeSeq = if (notice.isEmpty()) st.noticeSeq else st.noticeSeq + 1,
                    notice = if (notice.isEmpty()) st.notice else notice,
                )
            }
        }
    }

    /** Drop the last client-side notice/error banner (the user dismissed it). */
    fun clearBanner() {
        _state.value = _state.value.copy(error = "", notice = "")
    }

    // ---- internals ---------------------------------------------------------

    /**
     * Read `permission.<key>` from the global config. Only string-valued keys are
     * surfaced (the settings table edits flat `ask|allow|deny` policies); the
     * upstream object form (per-subtool rules) is left untouched and still wins
     * server-side.
     */
    /**
     * v8 fix round (owner's issue 4). The Settings table has always SAID "Asking
     * is the default", but an empty `permission` block does not mean ask to the
     * server - upstream's own defaults allow most tools, which is exactly what
     * the owner saw on his phone: every policy read "Now: Ask" while commands
     * ran without a single prompt. The promise is made real here: any of the
     * five UI-managed keys that has no explicit value in the global config is
     * written as `ask` once, and the loaded instances are disposed so the rule
     * governs the very next turn. Keys that already carry a value - including
     * upstream's object form for per-subtool rules - are never touched, and the
     * write happens at most once per process so a server that refuses to
     * persist cannot cause a patch loop.
     */
    private fun enforceAskDefaults(cfg: JSONObject): JSONObject {
        if (askDefaultsEnforced) return cfg
        askDefaultsEnforced = true
        val perm = cfg.optJSONObject("permission")
        val missing = MANAGED_PERMISSION_KEYS.filter { perm == null || !perm.has(it) }
        if (missing.isEmpty()) return cfg
        val block = JSONObject()
        for (key in missing) block.put(key, "ask")
        return runCatching {
            api.patchGlobalConfig(JSONObject().put("permission", block))
            runCatching { api.dispose() }
            api.globalConfig()
        }.getOrDefault(cfg)
    }

    private fun parsePermissionPolicy(cfg: JSONObject): Map<String, String> {
        val perm = cfg.optJSONObject("permission") ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (key in perm.keys()) {
            val value = perm.opt(key)
            if (value is String) out[key] = value
        }
        return out
    }

    private fun OpenCodeApi.PermissionRequest.asPrompt() = Transcript.Prompt(
        id = id,
        sessionID = sessionID,
        permission = permission,
        patterns = patterns,
        metadata = metadata?.toString() ?: "",
        always = always,
        toolCallID = toolCallID,
    )

    /** Upstream aborts before reverting unless the session is already idle. */
    private suspend fun abortUnlessIdle(sessionID: String) {
        val status = runCatching { api.sessionStatus()[sessionID] }.getOrNull()
        if (status == null || status.type != "idle") {
            runCatching { api.abortSession(sessionID) }
        }
    }

    private suspend fun refreshSessionList(sessionID: String) {
        runCatching { sessionsAcrossWorktrees() }.onSuccess { list ->
            _state.value = _state.value.copy(
                sessions = listedWithFolderChats(list, _state.value.sessions),
                selectedSession = if (list.any { it.id == sessionID } || sessionID in folderSessions) sessionID else _state.value.selectedSession,
            )
        }
    }

    /** The last user message upstream would revert to (`messagesBeforeRevert`). */
    private fun lastUserBeforeRevert(sessionID: String): Transcript.Message? {
        val marker = _state.value.sessions.firstOrNull { it.id == sessionID }?.revertMessageID ?: ""
        val all = transcript.snapshot().session(sessionID)?.messages ?: return null
        return all.lastOrNull { it.role == "user" && (marker.isEmpty() || it.id < marker) }
    }

    /** Upstream skips `synthetic` text parts when refilling the composer. */
    private fun userText(m: Transcript.Message): String =
        WorkflowAgents.stripBlocks(m.parts.filter { it.type == "text" && !it.synthetic }.joinToString("") { it.text }).trim()

    private fun userFiles(m: Transcript.Message): List<OpenCodeApi.Attachment> =
        m.parts.filter { it.type == "file" && it.url.isNotEmpty() }.map {
            OpenCodeApi.Attachment(
                filename = it.filename.ifEmpty { it.url.substringAfterLast('/') },
                mime = it.mime,
                url = it.url,
                sizeBytes = 0L,
            )
        }

    private fun restoreComposer(m: Transcript.Message) {
        _state.value = _state.value.copy(draft = userText(m), attachments = userFiles(m))
    }

    /**
     * True when nothing reached the model in the newest turn: no text, reasoning or tool output, and no tokens.
     * A turn that began with a steering note is never restored, because the note was already part of a running turn.
     */
    private fun untouchedTurn(sessionID: String): Boolean {
        val all = transcript.snapshot().session(sessionID)?.messages ?: return false
        val lastUser = all.lastOrNull { it.role == "user" } ?: return false
        if (lastUser.id.startsWith("steer-")) return false
        val after = all.dropWhile { it.id != lastUser.id }.drop(1)
        return after.all { m ->
            m.role != "assistant" ||
                (m.tokensInput == 0L && m.tokensOutput == 0L && m.parts.none { p ->
                    p.text.isNotBlank() || p.tool.isNotBlank() || p.url.isNotEmpty()
                })
        }
    }

    /**
     * Reverts the untouched turn (as Undo does) and puts its prompt back into the input. The text joins whatever
     * the user has already typed, so nothing is overwritten.
     */
    private suspend fun revertUntouchedTurn(sessionID: String) {
        val target = lastUserBeforeRevert(sessionID) ?: return
        val text = userText(target)
        val files = userFiles(target)
        abortUnlessIdle(sessionID)
        // An app-only copy (`local-`) was never on the server, so there is nothing to revert on the server.
        if (WorkLog.isServerMessageId(target.id)) {
            runCatching { api.revert(sessionID, target.id) }.onFailure { fail("revert", it); return }
        }
        // 2026-12-01 (owner, item 9): the prompt leaves the chat at once; it is back in the input.
        transcript.dropStandInsFor(sessionID, text)
        _state.update { st ->
            st.copy(
                draft = when {
                    text.isBlank() -> st.draft
                    st.draft.isBlank() -> text
                    else -> text + "\n" + st.draft
                },
                    attachments = files + st.attachments,
                    promptFlightSeq = st.promptFlightSeq + 1,
                    promptFlightText = text,
            )
        }
        refreshSessionList(sessionID)
        fetchMessages(sessionID, "stopped before the model: prompt restored", quiet = true)
        publishTranscript("stopped before the model: prompt restored")
    }

    private fun titleFor(text: String, files: List<OpenCodeApi.Attachment>): String? = when {
        text.isNotBlank() -> text.take(40)
        files.isNotEmpty() -> files.first().filename.take(40)
        else -> null
    }

    private fun setBusy(b: Boolean) {
        optimisticBusy = b
        // Same rule as publishTranscript: the server's own busy status counts, so a
        // turn the stream already reports as running is never cleared here.
        _state.update { st -> st.copy(busy = b || st.sessionStatus[st.selectedSession]?.busy == true) }
        reportBusy()
    }

    /** The notification follows the same busy flag the chat shows. */
    private fun reportBusy() {
        AgentActivity.report(this, _state.value.busy) { pauseAgentTurns() }
    }

    /**
     * Stops every running chat turn (POST /session/:id/abort on each busy session).
     * The sessions are kept, so the user can send again. Used by the notification's Pause.
     */
    fun pauseAgentTurns() {
        // Same rule as the chat's Pause: a prompt the server does not have yet goes back to the composer.
        if (!cancelUnacceptedPrompt()) stopTurns()
    }

    private fun fail(what: String, t: Throwable) {
        // 2026-12-12 (owner: the error is too big to show): the full text goes to the log under a reference (ErrorManager);
        // the screen gets one short line. The same line is the red notice bubble.
        val reported = ErrorManager.report(what, t) { area, line ->
            if (appLog != null) appLog.invoke(area, line) else Log.w("OpenCode/$area", line)
        }
        _state.value = _state.value.copy(
            error = reported.text,
            noticeTone = NoticeTone.ERROR,
            noticeSeq = _state.value.noticeSeq + 1,
            notice = reported.text,
        )
        noteCallFailure(t)
    }

    /**
     * Classify a failed call to the loopback server. A transport failure (-1) means
     * the agent is not answering at all; a 4xx means it answered and refused. Both
     * are kept as raw text too - the headline never replaces the upstream message.
     */
    private fun noteCallFailure(t: Throwable) {
        val status = (t as? OpenCodeApi.ApiException)?.status ?: -1
        _state.value = _state.value.copy(
            errorKind = UiError.classifyServerCall(status, t.message ?: ""),
            serverReachable = status != -1,
        )
    }

    /**
     * v9.34: keep the polled `sessionStatus` snapshot in step with the live
     * stream. The snapshot exists so a turn already running at startup is
     * visible immediately; once frames flow, `session.status`/`session.idle`
     * are the authoritative state and must overwrite the stale entry -
     * otherwise `busy` (an OR of both sources) can never fall back to false
     * and the composer shows Stop until the screen is rebuilt.
     */
    /**
     * 2026-11-23 (owner): a model error can arrive in the middle of a reply, and the reply
     * keeps streaming - so the error must not end the turn by itself. After an error, ask the
     * server for the session status a few times. Idle (or no entry) ends the turn here; busy
     * or retrying keeps it running until the real `session.idle` arrives. A final error sends
     * no idle frame, so this check is what ends it then.
     */
    private fun confirmErrorEnded(sid: String) {
        if (sid.isEmpty()) return
        scope.launch {
            // Extra checks after 21 s: a final error that leaves the server busy is settled here
            // instead of leaving the chat in Running.
            for (waitMs in listOf(3_000L, 6_000L, 12_000L, 30_000L, 60_000L)) {
                delay(waitMs)
                val status = runCatching { api.sessionStatus() }.getOrNull() ?: continue
                _state.update { st -> st.copy(sessionStatus = status) }
                if (status[sid]?.busy != true) {
                    transcript.markIdle(sid)
                    stopTodoPoll()
                    publishTranscript("error confirmed: session idle")
                    return@launch
                }
            }
        }
    }

    private fun reconcileSessionStatus(type: String, props: JSONObject) {
        val sid = props.optString("sessionID")
        if (sid.isEmpty()) return
        val st = _state.value
        when {
            // 2026-11-21: an error ends the turn as an idle does (no idle frame follows it).
            EventFrame.isSessionIdle(type) -> {
                if (st.sessionStatus.containsKey(sid)) {
                    _state.value = st.copy(sessionStatus = st.sessionStatus - sid)
                }
            }
            EventFrame.isSessionStatus(type) -> {
                val status = props.optJSONObject("status") ?: return
                _state.value = st.copy(
                    sessionStatus = st.sessionStatus + (
                        sid to OpenCodeApi.SessionStatusInfo(
                            type = status.optString("type"),
                            attempt = status.optInt("attempt"),
                            message = status.optString("message"),
                            nextMs = status.optLong("next"),
                        )
                        ),
                )
            }
        }
    }

    private fun startTodoPoll(sid: String) {
        // No todo route on v2 (see V2_HAS_TODO_ROUTE): polling would only republish the transcript.
        if (!V2_HAS_TODO_ROUTE) return
        todoPoll?.cancel()
        todoPoll = scope.launch {
            for (tick in 0 until TODO_POLL_MAX_TICKS) {
                delay(TODO_POLL_MS)
                if (_state.value.selectedSession != sid) break
                val todos = try {
                    api.todos(sid)
                } catch (t: Throwable) {
                    Log.d("OpenCode/repo", "todo poll ended for this turn: ${t.message}")
                    break
                }
                if (_state.value.selectedSession == sid) {
                    transcript.setTodos(sid, todos)
                    publishTranscript("todo poll")
                }
            }
        }
    }

    private fun stopTodoPoll() {
        todoPoll?.cancel()
        todoPoll = null
    }

    private fun publishTranscript(status: String) {
        val snap = transcript.snapshot()
        applyProposedWorkers(snap)
        forwardSubagentFailures(snap)
        // v9.40: refresh() now runs its sections concurrently, so this write
        // is CAS-atomic (the old read-value-then-assign could drop a sibling's
        // update outright). `prev` captures the state immediately before the
        // winning compare-and-set - what the failover check has always seen.
        var prev = _state.value
        _state.update { st ->
            prev = st
            val busyFromServer = st.sessionStatus[st.selectedSession]?.busy == true
            val serverBusy = snap.busySessions().isNotEmpty() || busyFromServer
            st.copy(
                transcript = snap,
                busy = serverBusy || optimisticBusy,
                agentRunning = serverBusy,
                pendingSteer = transcript.pendingSteerText(st.selectedSession),
                streamStatus = status,
            )
        }
        reportBusy()
        maybeFailoverKey(snap, prev)
        maybeAutoCompact(snap)
        ensureChildPoll()
        captureReviews()
    }

    /**
     * v9.20 (owner: "normal chat tokens [should be] more controlled and
     * calculated ... not too high" - nothing special to tap): the automatic
     * token regulator. When a turn COMPLETES having re-sent a heavy context
     * (its real input-token count, the same number the message footer
     * shows), the app triggers upstream's auto-compaction by itself: the
     * history becomes a short summary and the next turns stop paying for
     * the whole transcript. Same one-shot-marker shape as the key failover
     * above. Guards, each load-bearing:
     *  - never while the session is busy (the count is still growing);
     *  - never off a summary message (upstream marks compaction output with
     *    `summary: true` - without this the regulator would chase its own
     *    tail, because the summarize turn itself reads the full transcript);
     *  - once per message id (a re-published snapshot must not re-fire);
     *  - only a COMPLETED turn (completedMs set), so a mid-stream token
     *    update cannot trigger on a number that is still moving.
     */
    private var lastAutoCompactMarker: String = ""

    private fun maybeAutoCompact(snap: Transcript.Snapshot) {
        val st = _state.value
        val sid = st.selectedSession
        val model = st.model
        if (sid.isEmpty() || model == null || st.busy) return
        val last = snap.session(sid)?.messages?.lastOrNull { it.role != "user" } ?: return
        if (last.summary || last.completedMs <= 0L || last.tokensInput < AUTO_COMPACT_TOKENS) return
        val marker = "$sid|${last.id}"
        if (marker == lastAutoCompactMarker) return
        lastAutoCompactMarker = marker
        val kTokens = last.tokensInput / 1000L
        scope.launch {
            runCatching { api.summarizeSession(sid, model.providerID, model.modelID, auto = true) }
                .onSuccess {
                    _state.value = _state.value.copy(
                        noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "The last turn re-sent about ${kTokens}k tokens. Compacting the chat to lower the cost of future turns…",
                    )
                }
                .onFailure { fail("auto-compact", it) }
        }
    }

    /**
     * v6.1 (owner decision): when a turn dies on a rate/usage/credit limit and the
     * keyring holds another key for the CURRENT provider, switch to the next key
     * automatically and say so. The trigger is [UiError.isKeyLimitError] - narrower
     * than "provider unreachable" on purpose (a dead network is not a key problem).
     * One hop per distinct error: the marker below stops a re-published transcript
     * from advancing the ring again for the same failure. The turn itself is NOT
     * re-sent - the notice tells the user the next attempt runs on the new key,
     * and Settings keeps full manual override.
     */
    private var lastFailoverMarker: String = ""

    private fun maybeFailoverKey(snap: Transcript.Snapshot, st: UiState) {
        val ring = keyring ?: return
        val err = snap.session(st.selectedSession)?.error ?: return
        if (!UiError.isKeyLimitError(err.name, err.message, err.statusCode)) return
        val marker = st.selectedSession + "|" + err.name + "|" + err.message + "|" + err.statusCode + "|" + err.atMs
        if (marker == lastFailoverMarker) return
        lastFailoverMarker = marker
        val pid = st.model?.providerID ?: return
        val hop = runCatching { ring.failover(pid) }.getOrNull() ?: return
        scope.launch {
            runCatching {
                api.setProviderAuth(pid, hop.second)
                val p = applyCredentialChange(pid)
                _state.value = _state.value.copy(
                    providers = p,
                    noticeTone = NoticeTone.INFO, noticeSeq = _state.value.noticeSeq + 1, notice = "Key limit reached for $pid. Switched to “${hop.first.label}”. Send your message again, or choose another key in Settings > $pid.",
                )
            }.onFailure { fail("key failover", it) }
        }
    }

    companion object {
        /** The todo poll during a turn: every 3 s, capped at 30 minutes of ticks. */
        private const val TODO_POLL_MS = 3_000L
        private const val TODO_POLL_MAX_TICKS = 600
        /** OpenCode's default coding agent; the shell endpoint requires one. */
        const val SHELL_AGENT = "build"

        /**
         * v9.20: where the automatic token regulator kicks in, per completed
         * turn's input tokens. Balance, stated honestly: the compaction turn
         * itself reads the full transcript ONCE at this size, so a low
         * threshold would compact often and summarize away working context,
         * while a high one lets the owner's scary numbers (112k in the
         * FocusList run) build up first. 40k fires at roughly a third of
         * that runaway and about never in a normal short session.
         */
        const val AUTO_COMPACT_TOKENS = 40_000L

        /**
         * Upstream's two built-in primary agents (`agent/agent.ts`): `build`
         * "executes tools based on configured permissions" and is the default;
         * `plan` "disallows all edit tools". The chat header's mode switch
         * chooses between exactly these two - the names go verbatim into
         * `PromptInput.agent`, so an invented mode would be a server error.
         */
        const val AGENT_BUILD = "build"
        const val AGENT_PLAN = "plan"
        /** Workflow mode: the manager agent WorkflowAgents writes to the config. */

        /**
         * The permission keys the Settings table edits. Must stay in sync with
         * `PERMISSION_KEYS` in SettingsScreen.kt (the UI list); these are the
         * keys [enforceAskDefaults] writes to `ask` when the config is silent.
         */
        val MANAGED_PERMISSION_KEYS = listOf("bash", "edit", "read", "webfetch", "external_directory")
    }
}
