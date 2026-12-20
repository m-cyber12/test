package ai.opencode.android

import android.content.Context
import ai.opencode.android.client.OpenCodeRepository
import ai.opencode.android.memory.ProjectMemory
import ai.opencode.android.runtime.RuntimeEnv
import ai.opencode.android.runtime.RuntimePaths
import ai.opencode.android.security.SecretStore
import ai.opencode.android.client.LoopbackGuard

/**
 * Wires the pieces together for the UI (and nothing else).
 *
 * The client always points at the loopback address of the server this app owns
 * — [LoopbackGuard] refuses anything else — and reuses the same credential the
 * supervisor generated, so there is exactly one set of credentials and one
 * server. The repository instance is cached and rebuilt only when the workspace
 * or the (rotated) password changes.
 */
class AppContainer private constructor(private val context: Context) {

    private val paths: RuntimePaths = RuntimePaths.get(context)
    val secrets: SecretStore = SecretStore.get(context)
    private var cached: Pair<String, OpenCodeRepository>? = null

    /**
     * v6.1: the per-provider multi-key ring. Key VALUES live in [secrets]
     * (Keystore-encrypted, one blob per key); only labels/last-4/active-slot
     * metadata goes into this prefs file - no key material.
     */
    private val keyringPrefs = context.getSharedPreferences("provider_keyring", Context.MODE_PRIVATE)
    private val keyringInstance: ai.opencode.android.security.ProviderKeyring by lazy {
        ai.opencode.android.security.ProviderKeyring(
            loadMeta = { keyringPrefs.getString("meta", "") ?: "" },
            saveMeta = { keyringPrefs.edit().putString("meta", it).apply() },
            vault = object : ai.opencode.android.security.ProviderKeyring.Vault {
                override fun put(name: String, value: String) = secrets.put(name, value)
                override fun get(name: String): String? = runCatching { secrets.get(name) }.getOrNull()
                override fun delete(name: String): Boolean = secrets.delete(name)
                override fun contains(name: String): Boolean = secrets.contains(name)
            },
        )
    }

    fun keyring(): ai.opencode.android.security.ProviderKeyring = keyringInstance

    fun repositoryFor(workspaceDir: String?): OpenCodeRepository = synchronized(this) {
        val password = runCatching { secrets.get(SECRET_PASSWORD) }.getOrNull().orEmpty()
        val key = (workspaceDir ?: "") + "|" + password.hashCode()
        cached?.takeIf { it.first == key && password.isNotEmpty() }?.let { return it.second }
        cached?.let { runCatching { it.second.stopStream() } }
        cached = null
        // 2026-11-30: approved custom workflows are read before any chat can need them (after a restart).
        ai.opencode.android.workflow.CustomWorkflows.load(context)
        val repo = OpenCodeRepository(
            baseUrl = "http://${LoopbackGuard.SERVER_BIND_HOSTNAME}:${RuntimeEnv.SERVER_PORT}",
            username = RuntimeEnv.SERVER_USER,
            password = password,
            workspaceDir = workspaceDir,
            // The global config folder: the app edits opencode.json(c) there (v2 has no
            // comment-keeping write of its own for MCP and permissions).
            globalConfigDir = paths.xdgConfigOpencode,
            // The model the user last used and their starred quick-switch list live
            // in SharedPreferences, so a rebuilt repository (new project, new chat,
            // app restart) starts from the user's own choice instead of the first
            // model the server happens to list (v4 item 3).
            modelPreference = ai.opencode.android.client.PrefsModelPreference.get(context),
            // 2026-11-30: which chats were started as workflow chats (device-side, not on the server).
            workflowChats = ai.opencode.android.workflow.PrefsWorkflowChatStore.get(context),
            // 2026-12-01: the selected mode, and which sessions were started in Chat mode (device-side).
            appModes = ai.opencode.android.client.PrefsAppModeStore.get(context),
            // 2026-11-30: ids of Incognito Chats on the server, so a killed process's chat is deleted at the next start.
            incognitoMarks = ai.opencode.android.client.PrefsIncognitoMarks.get(context),
            sessionPins = ai.opencode.android.client.PrefsSessionPins.get(context),
            sessionSent = ai.opencode.android.client.PrefsSessionSentTimes.get(context),
            githubChatStore = ai.opencode.android.client.PrefsGitHubChats.get(context),
            sessionLocks = ai.opencode.android.client.PrefsSessionLocks.get(context),
            // 2026-12-02 (slice 5): custom modes and which chats run as one, on the device.
            customModeStore = ai.opencode.android.client.PrefsCustomModeStore.get(context),
            customModeSessions = ai.opencode.android.client.PrefsCustomModeSessionStore.get(context),
            // 2026-12-02 (slice 5, Phase B): proposals the user acted on, and the custom-mode change log.
            proposalStore = ai.opencode.android.client.PrefsHandledProposalStore.get(context),
            customModePatches = ai.opencode.android.client.CustomModePatchLog(
                ai.opencode.android.client.PrefsCustomModePatchStore.get(context),
            ),
            drafts = ai.opencode.android.client.PrefsDraftStore.get(context),
            // v9.41 (owner item 7): last provider catalog, on disk, seeds the UI.
            providersDisk = ai.opencode.android.client.PrefsProviderSnapshotDisk.get(context),
            // v9.42 (owner): last conversation, on disk, so the chat is not
            // empty while the server answers.
            transcriptDisk = ai.opencode.android.client.TranscriptDisk.get(context, workspaceDir),
            keyring = keyringInstance,
            // 2026-12-03 (desktop parity, REV-01): backups of reverted hunks, in the app's private storage.
            hunkBackupDir = java.io.File(context.filesDir, "hunk-backups"),
            hunkReviewDir = java.io.File(context.filesDir, "hunk-review"),
            // 2026-12-09: the device's own git, asked what it makes of a project folder the server calls "not git".
            gitProbe = { dir -> ai.opencode.android.runtime.GitProbe.revParse(paths, java.io.File(dir)) },
            gitRunner = ai.opencode.android.runtime.RuntimeManager.get(context).worktreeGit(),
            appLog = { tag, msg -> ai.opencode.android.runtime.RuntimeManager.get(context).note(tag, msg) },
            // 2026-12-11 (fork option 2): folders for a fork, and reads from the server's snapshot store (read-only).
            forkFolders = object : ai.opencode.android.client.ForkFolders {
                override fun make(name: String): String = ai.opencode.android.projects.ProjectStore.get(context).makeFolder(name).absolutePath
                override fun drop(path: String) {
                    val root = java.io.File(ai.opencode.android.projects.ProjectStore.get(context).rootPath()).canonicalFile
                    val dir = java.io.File(path).canonicalFile
                    // Only a folder made directly inside the project root can be removed here.
                    require(dir.parentFile == root && dir != root) { "not a project folder" }
                    dir.deleteRecursively()
                }
                override fun findSnapshot(tree: String): java.io.File? = ai.opencode.android.runtime.SnapshotReader.findRepo(
                    paths.gitBinary(), ai.opencode.android.runtime.SnapshotReader.env(paths), java.io.File(paths.xdgDataOpencode, "snapshot"), tree,
                )
                override fun treeFileCount(gitDir: java.io.File, tree: String): Int =
                    ai.opencode.android.runtime.SnapshotReader.treeFileCount(paths.gitBinary(), ai.opencode.android.runtime.SnapshotReader.env(paths), gitDir, tree)
                override fun folderFileCount(folder: java.io.File): Int = ai.opencode.android.runtime.SnapshotReader.folderFileCount(folder)
                override fun extract(gitDir: java.io.File, tree: String, into: java.io.File) {
                    ai.opencode.android.runtime.SnapshotReader.extract(
                        paths.gitBinary(), ai.opencode.android.runtime.SnapshotReader.env(paths), gitDir, tree, into,
                        java.io.File(paths.tmp, "fork-index-" + java.util.UUID.randomUUID().toString()),
                    )
                }
            },
        ).also {
            // 2026-12-05 (audit F2): review comments survive a process death.
            ai.opencode.android.client.ReviewComments.Store.attach(java.io.File(context.filesDir, "review-comments"))
            // 2026-12-05 (audit F9): the queued reviews of the chat draft survive a process death too.
            ai.opencode.android.client.ReviewComments.Queued.attach(java.io.File(context.filesDir, "review-comments"))
        }
        cached = key to repo
        repo
    }

    /** Stop the cached repository's event stream and forget it (storage change). */
    private fun releaseCaches() {
        cached?.let { runCatching { it.second.stopStream() } }
        cached = null
    }

    /** True once the supervisor has a Keystore-held password (i.e. runtime usable). */
    fun serverPasswordAvailable(): Boolean =
        runCatching { secrets.get(SECRET_PASSWORD) }.getOrNull()?.isNotEmpty() == true

    fun workspacesRoot(): java.io.File = paths.workspaces

    /**
     * Can a file manager (Files app, third-party, MTP folder browse) open the live
     * project folder right now? Phase 10 continuation v3 makes this the default
     * answer rather than a caveat: projects live in `Documents/OpenCode` and are
     * visible from creation. It is still derived from the platform (the All files
     * access grant, the chosen folder) instead of assumed, because the fallback
     * locations genuinely are not visible and the UI must not claim otherwise.
     */
    fun workspacesVisibleToFileManagers(): Boolean = paths.fileManagerVisible

    /** Which of the storage locations is in effect, for the UI's storage panel. */
    fun storageMode(): ai.opencode.android.runtime.StorageMode = paths.mode

    /** Where projects live, in the app's own words (diagnostics also use this). */
    fun workspacesLocationLabel(): String = paths.workspaces.absolutePath

    /**
     * OpenCode's own persistent-memory files: a per-project `AGENTS.md` at the
     * workspace root, and the global `AGENTS.md` in OpenCode's global config dir.
     * The app reads/writes these exact files (upstream `session/instruction.ts`
     * loads both); it never invents a second memory store.
     */
    fun memory(): ProjectMemory = ProjectMemory(
        workspacesRoot = paths.workspaces,
        globalRulesDir = paths.xdgConfigOpencode,
    )

    /** Names only — never values (this string ends up on screen and in logs). */
    fun storedProviderIdsLabel(): String =
        ai.opencode.android.runtime.Secrets.storedProviderIds(context).joinToString(", ").ifEmpty { "(none)" }

    /** The provider ids with a Keystore-held key, for the setup classifier. */
    fun storedProviderIds(): List<String> =
        ai.opencode.android.runtime.Secrets.storedProviderIds(context)

    fun hardwareBackedLabel(): String = runCatching { secrets.isHardwareBacked().toString() }.getOrDefault("unknown")

    companion object {
        private const val SECRET_PASSWORD = ai.opencode.android.runtime.Secrets.SERVER_PASSWORD

        @Volatile private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }

        /**
         * Drop the cached container and its cached repository, because it resolved
         * the project root at construction time. Called when the storage mode changes
         * (All files access granted, folder chosen) - otherwise the app would keep
         * handing the server the old root while the UI showed the new one.
         */
        fun refresh() {
            synchronized(this) {
                instance?.releaseCaches()
                instance = null
            }
        }
    }
}
