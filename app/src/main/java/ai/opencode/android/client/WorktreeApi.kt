package ai.opencode.android.client

import org.json.JSONArray
import org.json.JSONObject

/**
 * Desktop parity, 1.4 / GIT-01 (docs/progress/DESKTOP-PARITY.md §1.4): the client side of the pinned OpenCode
 * engine's worktree routes (v2.4.5, `packages/protocol/src/groups/worktree.ts`):
 *
 *  - GET    /api/worktree?projectID=      the project's saved worktrees (inventory only, no discovery)
 *  - POST   /api/worktree                 create one with the project's strategy, then its setup script
 *  - DELETE /api/worktree                 remove one using its recorded strategy
 *  - POST   /api/worktree/refresh         reconcile the saved list with the checkouts on disk
 *
 * Pure: request bodies, response parsing, and error mapping. The HTTP calls are in [OpenCodeApi]. Nothing here picks
 * a worktree for the user, and nothing forces a removal: with uncommitted work the server refuses and reports
 * `forceRequired`, and only an explicit `force = true` from the caller removes it.
 */
object WorktreeApi {

    /** One worktree the server knows for a project. [strategy] is the server's name for how it was made, if given. */
    data class Entry(val directory: String, val strategy: String?)

    /** A refused worktree request. [forceRequired] is true when the server would only remove it with force. */
    data class Failure(val message: String, val forceRequired: Boolean)

    /** The list response: a bare JSON array of `{directory, strategy?}` (entries without a directory are skipped). */
    fun parseList(text: String): List<Entry> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val arr = JSONArray(trimmed)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val directory = o.optString("directory").trim()
            if (directory.isEmpty()) null else Entry(directory, o.optString("strategy").trim().ifBlank { null })
        }
    }

    /** The create response: `{directory}`. A response without a folder is an error, never a silent empty value. */
    fun parseCreated(text: String): String {
        val directory = JSONObject(text.trim()).optString("directory").trim()
        require(directory.isNotEmpty()) { "The server did not return the new worktree's folder." }
        return directory
    }

    fun createBody(
        projectID: String,
        from: String? = null,
        branch: String? = null,
        directory: String? = null,
        name: String? = null,
    ): String {
        val body = JSONObject().put("projectID", requireID(projectID))
        from?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("from", it) }
        branch?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("branch", it) }
        directory?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("directory", requireAbsolute(it)) }
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("name", it) }
        return body.toString()
    }

    fun removeBody(projectID: String, directory: String, force: Boolean): String =
        JSONObject()
            .put("projectID", requireID(projectID))
            .put("directory", requireAbsolute(directory))
            .put("force", force)
            .toString()

    fun refreshBody(projectID: String): String = JSONObject().put("projectID", requireID(projectID)).toString()

    /**
     * Maps a refused request to what the user is told. The server's error body is `{name, data: {message,
     * forceRequired}}`; any other body is shown as text, and [Failure.forceRequired] is then false.
     */
    fun failureOf(status: Int, body: String): Failure {
        val fallback = "Worktree request failed (HTTP $status)."
        val data = runCatching { JSONObject(body.trim()).optJSONObject("data") }.getOrNull()
        if (data != null) {
            return Failure(
                message = data.optString("message").trim().ifBlank { fallback },
                forceRequired = data.optBoolean("forceRequired", false),
            )
        }
        return Failure(body.trim().ifBlank { fallback }.take(300), forceRequired = false)
    }

    private fun requireID(projectID: String): String {
        val id = projectID.trim()
        require(id.isNotEmpty()) { "A worktree request needs the project's id." }
        return id
    }

    /** An absolute folder: `/...` or a Windows drive path, with no `..` segment that could leave it. */
    private fun requireAbsolute(directory: String): String {
        val d = directory.trim()
        require(d.startsWith("/") || Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(d)) {
            "A worktree folder must be absolute."
        }
        require(d.split('/', '\\').none { it == ".." }) { "A worktree folder must not contain '..'." }
        return d
    }
}
