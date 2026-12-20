package ai.opencode.android.projects

import java.io.File

/**
 * Owner, 2026-12-20: a restored prompt restores its commit too. Each turn's changes are a local commit ([AutoCommit]),
 * so the state before a prompt is the last commit made before that prompt was sent. A restore moves the chat folder's
 * branch there, and "back to latest" moves it forward again. Nothing is pushed, and no file is written: the engine
 * restores the files itself.
 */
object PromptRestore {

    private const val LOG_LIMIT = 1000

    /** Where a chat's branch was before its restore. It is kept while the restore is staged, so back to latest can return. */
    fun backupRef(sessionId: String): String = "refs/opencode/restore/$sessionId"

    /**
     * Moves the folder's branch to the state before a prompt sent at [sentMs] (epoch milliseconds). A restore that is
     * already [staged] searches from the backup, which holds the latest state, not from HEAD. Trim drops the later commits
     * and the backup; a restore without trim keeps them in the backup. Returns the commit the branch moved to, or null.
     */
    fun restoreTo(
        runner: WorktreeMerge.Runner,
        folder: File,
        sessionId: String,
        sentMs: Long,
        trim: Boolean,
        staged: Boolean,
    ): String? {
        val backup = resolve(runner, folder, backupRef(sessionId))
        val keepBackup = staged && backup != null
        val target = commitBefore(runner, folder, sentMs, backup?.takeIf { staged } ?: "HEAD") ?: return null
        if (trim) {
            if (backup != null) runner.run(folder, listOf("update-ref", "-d", backupRef(sessionId)))
        } else if (!keepBackup) {
            runner.run(folder, listOf("update-ref", backupRef(sessionId), "HEAD"))
        }
        return target.takeIf { runner.run(folder, listOf("reset", "-q", target)).ok }
    }

    /** Moves the folder's branch back to where it was before the restore, and drops the backup. */
    fun back(runner: WorktreeMerge.Runner, folder: File, sessionId: String) {
        val backup = resolve(runner, folder, backupRef(sessionId)) ?: return
        if (runner.run(folder, listOf("reset", "-q", backup)).ok) {
            runner.run(folder, listOf("update-ref", "-d", backupRef(sessionId)))
        }
    }

    /** The newest commit of the history of [from] made at or before [sentMs]; null when there is none. */
    fun commitBefore(runner: WorktreeMerge.Runner, folder: File, sentMs: Long, from: String): String? {
        val r = runner.run(folder, listOf("log", "-n", "$LOG_LIMIT", "--format=%H %ct", from))
        if (!r.ok) return null
        return r.out.lineSequence().map { it.trim().split(' ') }
            .firstOrNull { it.size == 2 && it[1].toLongOrNull()?.let { seconds -> seconds * 1000 <= sentMs } == true }
            ?.first()
    }

    private fun resolve(runner: WorktreeMerge.Runner, folder: File, ref: String): String? {
        val r = runner.run(folder, listOf("rev-parse", "--verify", "-q", ref))
        return if (r.ok) r.out.trim().ifEmpty { null } else null
    }
}
