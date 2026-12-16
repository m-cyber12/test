package ai.opencode.android.runtime

import java.io.File

/**
 * The GitHub rules live in the environment brief now (the system prompt, wired through config `instructions`, and only
 * read while a GitHub project is active). Owner, 2026-12-16: a copy in the project's `AGENTS.md` was visible in the
 * user's folder, could be edited or deleted, and was not part of the system prompt. This object only RETIRES the block
 * an earlier build wrote there: the text between the markers is removed, the user's own text stays byte for byte, and
 * a file that held nothing but the app's text is deleted.
 */
object GithubWorkspaceNotes {

    internal const val BEGIN = "<!-- opencode:github-workspace (written by the app; edit freely OUTSIDE this block) -->"
    internal const val END = "<!-- opencode:github-workspace:end -->"

    /** The header an earlier build put above the block in a file it created. */
    internal const val APP_HEADER = "# Project notes (AGENTS.md)\n\n" +
        "This file is auto-loaded into the agent's context for this project."

    /**
     * Removes the app's block from [dir]/AGENTS.md. Returns true when the file changed. Safe to call from any thread;
     * every IO failure is swallowed (the notes are never a blocker).
     */
    fun retire(dir: File): Boolean {
        if (!dir.isDirectory) return false
        val file = File(dir, "AGENTS.md")
        if (!file.isFile) return false
        return runCatching {
            val existing = file.readText()
            val b = existing.indexOf(BEGIN)
            if (b < 0) return@runCatching false
            val e = existing.indexOf(END, b)
            if (e < 0) return@runCatching false
            val rest = (existing.substring(0, b) + existing.substring(e + END.length).removePrefix("\n")).trimEnd()
            if (rest.isEmpty() || rest == APP_HEADER) {
                file.delete()
            } else {
                file.writeText(rest + "\n")
            }
            true
        }.getOrDefault(false)
    }
}
