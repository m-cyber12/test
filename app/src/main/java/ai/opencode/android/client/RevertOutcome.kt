package ai.opencode.android.client

/**
 * Why the server saved no file snapshot, from two checks made after a restore that came back without one.
 *
 * The server records a snapshot only for a project it sees as a git repository (`vcs` set on the project), and each
 * turn records its start snapshot while it runs. Missing turn snapshots with git present means the capture failed or
 * was skipped during those turns.
 */
enum class SnapshotGap {
    /** The server's project list has the project and it has no `vcs`: the server does not see git. */
    NOT_GIT,

    /** The project is git, but none of the turns after the prompt recorded a start snapshot. */
    NO_TURN_SNAPSHOTS,

    /** The checks could not tell (no project match, the prompt is out of reach, or the turns recorded snapshots). */
    UNKNOWN,
}

/**
 * What a checkpoint restore did, read from the server's answer to `revert/stage` (REV-03, 2026-12-09). The server's
 * `snapshot` is the tree it saved before restoring. It is missing when the server saved none; then no file was
 * restored, whatever the chat shows, so the app must say so and say why when it can.
 */
object RevertOutcome {

    /** Decides the cause from the checks. [projectIsGit] is null when the project was not found in the server's list. */
    fun gap(projectIsGit: Boolean?, turnsAfter: Int, turnsWithSnapshot: Int): SnapshotGap = when {
        projectIsGit == false -> SnapshotGap.NOT_GIT
        projectIsGit == true && turnsAfter > 0 && turnsWithSnapshot == 0 -> SnapshotGap.NO_TURN_SNAPSHOTS
        else -> SnapshotGap.UNKNOWN
    }

    /**
     * [detail] is what the device's own git said about the project folder (see GitProbe); it is added to the
     * NOT_GIT line, so the reason shows on the page.
     */
    fun notice(
        snapshot: String,
        restoredFiles: Int,
        gap: SnapshotGap = SnapshotGap.UNKNOWN,
        detail: String = "",
    ): String = when {
        snapshot.isBlank() -> when (gap) {
            SnapshotGap.NOT_GIT -> {
                val base = "files not restored: the server does not see this project as a git repository"
                if (detail.isBlank()) base else "$base (on the device: $detail)"
            }
            SnapshotGap.NO_TURN_SNAPSHOTS ->
                "files not restored: the server recorded no file snapshot for the prompts after this one"
            SnapshotGap.UNKNOWN ->
                "files not restored: the server saved no file snapshot for this project"
        }
        restoredFiles == 0 -> "no file changed after this prompt, so no file was restored"
        else -> "restored $restoredFiles file(s)"
    }
}
