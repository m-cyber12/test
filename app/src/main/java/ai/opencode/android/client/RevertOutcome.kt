package ai.opencode.android.client

/**
 * What a checkpoint restore did, read from the server's answer to `revert/stage` (REV-03, 2026-12-09). The server's
 * `snapshot` is the tree it saved before restoring. It is missing when the server saved none (for example, the project
 * is not a git repository); then no file was restored, whatever the chat shows, so the app must say so.
 */
object RevertOutcome {
    fun notice(snapshot: String, restoredFiles: Int): String = when {
        snapshot.isBlank() -> "files not restored: the server saved no file snapshot for this project"
        restoredFiles == 0 -> "no file changed after this prompt, so no file was restored"
        else -> "restored $restoredFiles file(s)"
    }
}
