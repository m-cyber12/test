package ai.opencode.android.client

import org.json.JSONObject

/**
 * v7: the read models behind the two new project surfaces.
 *
 *  * CHANGES - "what did the agent do to my files, stage by stage": every
 *    write/edit/patch tool call in the transcript, grouped by the assistant turn
 *    that made it, newest turn first, with the per-file +/- counts and the patch
 *    the server already computed ([ToolMeta]).
 *  * TERMINAL - "what did the agent run": every shell tool call as a console
 *    entry (command, captured output, exit), oldest first, because a terminal
 *    scrolls down.
 *
 * Both are PURE projections of [Transcript.SessionView] - no new state is kept
 * anywhere (the Phase 6 fence: the UI stays a thin client of the server, and a
 * pure function of server state is JVM-testable). Parsing uses org.json only,
 * exactly like [ToolMetaParser], and never throws on garbage input.
 */
object WorkLog {

    /** One file the agent touched in one tool call. */
    data class Change(
        val partId: String,
        val file: String,
        val tool: String,
        val status: String,
        val additions: Int,
        val deletions: Int,
        val patch: String,
        val atMs: Long,
    )

    /** All file changes made by one assistant turn, newest turn first. */
    data class TurnChanges(
        val messageID: String,
        val turnIndex: Int,
        val atMs: Long,
        val changes: List<Change>,
        /** The user message that started this stage's prompt (the REV-03 timeline goes back to it). */
        val userMessageID: String = "",
    ) {
        val additions: Int get() = changes.sumOf { it.additions }
        val deletions: Int get() = changes.sumOf { it.deletions }
    }

    /** One shell command the agent ran, as a console entry. */
    data class Command(
        val partId: String,
        val command: String,
        val description: String,
        val output: String,
        val status: String,
        val exit: Int?,
        val atMs: Long,
        val durationMs: Long,
    )

    /** One file's diff for a whole prompt, as the server computes it (`GET /api/session/:id/diff`). */
    data class ServerFile(
        val file: String,
        val patch: String,
        val status: String,
        val additions: Int,
        val deletions: Int,
    )

    /**
     * Row ids of changes the server reported for a whole prompt start with this. Such a diff is not one step of a file's
     * history, so it never takes part in [laterPatches].
     */
    const val SERVER_PREFIX = "srv:"

    private fun isServerRow(change: Change): Boolean = change.partId.startsWith(SERVER_PREFIX)

    /**
     * File changes grouped by assistant turn, NEWEST first - the page answers
     * "what just happened", so the latest stage leads. A turn with no file
     * changes is omitted entirely rather than shown empty.
     *
     * 2026-12-05 (owner: Bash edits in the Diff): a shell command can change files without any edit tool reporting it.
     * [serverFiles] is the server's diff of each prompt, keyed by the prompt's user message. A file that no tool call of
     * that prompt reported is added once, to the prompt's last stage, with the tool name `bash`.
     */
    fun changes(
        view: Transcript.SessionView?,
        serverFiles: Map<String, List<ServerFile>> = emptyMap(),
    ): List<TurnChanges> {
        if (view == null) return emptyList()
        class Stage(val message: Transcript.Message, val userID: String, val turnIndex: Int, val rows: ArrayList<Change>)
        val stages = ArrayList<Stage>()
        var userID = ""
        var turnIndex = 0
        for (message in view.messages) {
            if (message.role == "user") {
                userID = message.id
                continue
            }
            if (message.role != "assistant") continue
            turnIndex++
            val rows = ArrayList<Change>()
            for (part in message.parts) {
                if (part.type != "tool") continue
                val kind = ToolKinds.of(part.tool)
                val meta = ToolMetaParser.parse(part.metadata)
                val writes = kind == ToolKind.FILE_WRITE || kind == ToolKind.FILE_EDIT
                if (!writes && !meta.hasDiff) continue
                // apply_patch touches several files in one call: one row per file,
                // each with its own patch and counts (owner, B.108).
                if (meta.files.isNotEmpty()) {
                    meta.files.forEachIndexed { i, f ->
                        rows.add(
                            Change(
                                partId = "${part.id}#$i",
                                file = f.path.ifBlank { f.movePath }.ifBlank { changedPath(part.input, f.patch) }.ifBlank { part.title },
                                tool = part.tool,
                                status = part.status,
                                additions = f.additions,
                                deletions = f.deletions,
                                patch = f.patch,
                                atMs = if (part.timeStart > 0) part.timeStart else message.createdMs,
                            ),
                        )
                    }
                    continue
                }
                val file = meta.diffFile.ifBlank { changedPath(part.input, meta.diff) }
                // v9.35 (owner): a brand-new file written by the `write` tool
                // carried no server-side diff metadata, so the Diff page framed
                // the file with "+0 -0" and nothing inside - a created file IS
                // its whole content added. When the server gave us no patch,
                // synthesize one from the write input: every line of `content`
                // is an addition.
                var additions = meta.additions
                var deletions = meta.deletions
                var patch = meta.diff
                if (kind == ToolKind.FILE_WRITE && patch.isBlank()) {
                    val content = inputField(part.input, "content")
                    if (content.isNotEmpty()) {
                        val lines = content.split("\n")
                        additions = lines.size
                        deletions = 0
                        patch = "@@ -0,0 +1,${lines.size} @@\n" +
                            lines.joinToString("\n") { "+$it" }
                    }
                }
                rows.add(
                    Change(
                        partId = part.id,
                        file = file.ifBlank { part.title },
                        tool = part.tool,
                        status = part.status,
                        additions = additions,
                        deletions = deletions,
                        patch = patch,
                        atMs = if (part.timeStart > 0) part.timeStart else message.createdMs,
                    ),
                )
            }
            stages.add(Stage(message, userID, turnIndex, rows))
        }
        for (i in stages.indices) {
            val stage = stages[i]
            val last = i == stages.lastIndex || stages[i + 1].userID != stage.userID
            if (!last || stage.userID.isEmpty()) continue
            val files = serverFiles[stage.userID] ?: continue
            val covered = HashSet<String>()
            for (other in stages) if (other.userID == stage.userID) other.rows.forEach { covered.add(it.file) }
            for (f in files) {
                if (f.file.isBlank() || f.patch.isBlank() || f.file in covered) continue
                stage.rows.add(
                    Change(
                        partId = "$SERVER_PREFIX${stage.userID}:${f.file}",
                        file = f.file,
                        tool = "bash",
                        status = "completed",
                        additions = f.additions,
                        deletions = f.deletions,
                        patch = f.patch,
                        atMs = stage.message.createdMs,
                    ),
                )
            }
        }
        val out = ArrayList<TurnChanges>()
        for (stage in stages) {
            if (stage.rows.isEmpty()) continue
            out.add(
                TurnChanges(
                    messageID = stage.message.id,
                    turnIndex = stage.turnIndex,
                    atMs = stage.message.createdMs,
                    changes = stage.rows.toList(),
                    userMessageID = stage.userID,
                ),
            )
        }
        out.reverse()
        return out
    }

    /**
     * 2026-12-05 (owner: Keep and Reject work on earlier diffs): for each change, the patches of the LATER edits to the
     * same file, oldest first - the order [HunkWriter.reverseChain] undoes them in. Keyed by the change's row id.
     */
    fun laterPatches(turns: List<TurnChanges>): Map<String, List<String>> {
        val chronological = turns.asReversed().flatMap { it.changes }.filter { it.patch.isNotBlank() }
        val out = HashMap<String, List<String>>()
        for (edits in chronological.groupBy { it.file.ifBlank { it.partId } }.values) {
            for (i in edits.indices) {
                out[edits[i].partId] = edits.subList(i + 1, edits.size).filterNot { isServerRow(it) }.map { it.patch }
            }
        }
        return out
    }

    /**
     * 2026-12-05 (owner: a vertical timeline, go back anywhere): one point in the session where the user can go back to.
     * It is a prompt: [index] counts the prompts from the first, [prompt] is the start of its text, and [stages] are the
     * changes its replies made, newest first (empty when the prompt changed no file).
     */
    data class Checkpoint(
        val userMessageID: String,
        val index: Int,
        val atMs: Long,
        val prompt: String,
        val stages: List<TurnChanges>,
    )

    /**
     * The one rule for which prompts are checkpoints (bug report, 2026-12-08). Used by the live timeline AND the hidden
     * tail after a restore, so the two can never disagree.
     *
     * A user prompt stays only if the agent answered it: an assistant message comes before the next user prompt. A
     * prompt that never got an answer went back into the input, so it was never sent and is not on the timeline. The
     * one exception is the prompt still waiting for its first answer while the session is busy; it stays.
     */
    internal fun <T> keepCheckpointPrompts(
        items: List<T>,
        role: (T) -> String,
        busy: Boolean,
    ): List<T> {
        val drop = HashSet<Int>()
        val lastUser = items.indexOfLast { role(it) == "user" }
        for (i in items.indices) {
            if (role(items[i]) != "user") continue
            if (busy && i == lastUser) continue
            var j = i + 1
            var replied = false
            while (j < items.size && role(items[j]) != "user") {
                if (role(items[j]) == "assistant") replied = true
                j++
            }
            if (!replied) drop.add(i)
        }
        return if (drop.isEmpty()) items else items.filterIndexed { i, _ -> i !in drop }
    }

    internal fun withoutUnsentPrompts(messages: List<Transcript.Message>, busy: Boolean): List<Transcript.Message> =
        keepCheckpointPrompts(messages, { it.role }, busy)

    /** A message id the server issued. The app's own copies (`local-`, `steer-`) are not, and never a restore point. */
    internal fun isServerMessageId(id: String): Boolean = !id.startsWith("local-") && !id.startsWith("steer-")

    /** Every prompt of the session, NEWEST first, with the stages it changed files in. */
    fun checkpoints(
        view: Transcript.SessionView?,
        serverFiles: Map<String, List<ServerFile>> = emptyMap(),
    ): List<Checkpoint> {
        if (view == null) return emptyList()
        val byPrompt = changes(view, serverFiles).groupBy { it.userMessageID }
        val out = ArrayList<Checkpoint>()
        var index = 0
        for (message in view.messages) {
            if (message.role != "user") continue
            index++
            val text = message.parts.filter { it.type == "text" }.joinToString(" ") { it.text }
                .trim()
                .replace(Regex("\\s+"), " ")
            out.add(Checkpoint(message.id, index, message.createdMs, text.take(120), byPrompt[message.id].orEmpty()))
        }
        // One row per prompt: the timeline keys its rows by prompt id, and a repeated id crashes the list.
        return out.distinctBy { it.userMessageID }.reversed()
    }

    /**
     * Shell commands in transcript order, OLDEST first - a console reads
     * top-down. Includes running and failed commands: a terminal that hid
     * failures would be lying about what the agent did.
     */
    fun commands(view: Transcript.SessionView?): List<Command> {
        if (view == null) return emptyList()
        val out = ArrayList<Command>()
        for (message in view.messages) {
            if (message.role != "assistant") continue
            for (part in message.parts) {
                if (part.type != "tool") continue
                if (ToolKinds.of(part.tool) != ToolKind.SHELL) continue
                val meta = ToolMetaParser.parse(part.metadata)
                val command = inputField(part.input, "command")
                out.add(
                    Command(
                        partId = part.id,
                        command = command.ifBlank { part.title },
                        description = inputField(part.input, "description"),
                        output = meta.output.ifBlank { part.output },
                        status = part.status,
                        exit = meta.exit,
                        atMs = if (part.timeStart > 0) part.timeStart else message.createdMs,
                        durationMs = if (part.timeEnd > part.timeStart && part.timeStart > 0) {
                            part.timeEnd - part.timeStart
                        } else {
                            0L
                        },
                    ),
                )
            }
        }
        return out
    }

    /**
     * The file a single-file write/edit changed. Four sources, first hit wins:
     * the complete tool input (`filePath` or `path`); the same keys read from UNFINISHED
     * JSON, which is what a call still being generated looks like; and the file header
     * of the patch the server computed (`+++ b/<path>`, or `--- a/<path>` for a delete).
     * Without this, a call whose input is still partial or was never stored showed
     * "unnamed file" on the Diff page.
     */
    internal fun changedPath(input: String, patch: String): String {
        val complete = inputField(input, "filePath", "path")
        if (complete.isNotBlank()) return complete
        val partial = ToolInputPreview.stringField(input, "filePath")
            ?: ToolInputPreview.stringField(input, "path")
        if (!partial.isNullOrBlank()) return partial
        return pathFromPatch(patch)
    }

    /** The path named by a unified diff's `+++ b/…` (or `--- a/…`) header, or "". */
    internal fun pathFromPatch(patch: String): String {
        var fallback = ""
        for (line in patch.lineSequence()) {
            if (line.startsWith("+++ ")) {
                val p = headerPath(line.removePrefix("+++ "))
                if (p.isNotEmpty()) return p
            } else if (line.startsWith("--- ") && fallback.isEmpty()) {
                fallback = headerPath(line.removePrefix("--- "))
            }
        }
        return fallback
    }

    private fun headerPath(raw: String): String {
        val p = raw.trim().substringBefore('\t').trim()
        if (p.isEmpty() || p == "/dev/null") return ""
        return if (p.startsWith("a/") || p.startsWith("b/")) p.substring(2) else p
    }

    /** First non-blank of the named string fields in a tool-input JSON blob. */
    private fun inputField(input: String, vararg keys: String): String {
        if (input.isBlank()) return ""
        val o = runCatching { JSONObject(input) }.getOrNull() ?: return ""
        for (key in keys) {
            val v = o.optString(key)
            if (v.isNotBlank()) return v
        }
        return ""
    }
}
