package ai.opencode.android.runtime

import java.io.File

/**
 * 2026-12-11 (owner: restore works in old projects, not in a new one). The server's git refuses a project folder whose
 * owner is not the app ("dubious ownership"). The server's git trusts the folders listed when the server STARTS
 * ([RuntimeEnv.gitTrustEnv]), so a project created while the server runs is refused until the next start, and its
 * restore fails with HTTP 500.
 *
 * This writes the same entries into the server's own git config file, `<HOME>/.gitconfig`. git reads that file on every
 * command, so a new project is trusted at once, with no server restart. Still only project folders, by name; nothing
 * else on shared storage is listed. The entries are added once each, and the file is only appended to.
 */
object GitTrust {
    /** Adds [folder] (as given and as its real path) to `safe.directory` in [home]'s `.gitconfig`. Returns false if skipped. */
    @Synchronized
    fun trust(home: File, folder: File): Boolean {
        val paths = listOf(folder.absolutePath, runCatching { folder.canonicalPath }.getOrDefault(folder.absolutePath))
            .distinct()
            .filter { it.isNotBlank() && !it.any { c -> c == '"' || c == '\\' || c == '\n' || c == '\r' } }
        if (paths.isEmpty()) return false
        home.mkdirs()
        val cfg = File(home, ".gitconfig")
        val existing = if (cfg.exists()) cfg.readText() else ""
        val known = existing.lines().map { it.trim() }.toSet()
        val missing = paths.filterNot { known.contains("directory = $it") }
        if (missing.isEmpty()) return true
        val block = buildString {
            if (existing.isNotEmpty() && !existing.endsWith("\n")) append('\n')
            append("[safe]\n")
            missing.forEach { append("\tdirectory = ").append(it).append('\n') }
        }
        cfg.appendText(block)
        return true
    }
}
