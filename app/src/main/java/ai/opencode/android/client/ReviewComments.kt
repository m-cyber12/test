package ai.opencode.android.client

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop parity, REV-02 (docs/progress/DESKTOP-PARITY.md §10): comments on lines of the agent's edit, turned into
 * structured feedback for the next prompt.
 *
 * 2026-12-05 (audit F2, F3, F4):
 *  - F2: [Store] is kept on disk once [Store.attach] runs, so comments survive a process death.
 *  - F3: the line numbers are those of the edited text shown in the review; the message says so.
 *  - F4: a review queued in the chat draft keeps its comments until that message is actually sent ([Queued.sent]).
 */
object ReviewComments {

    /** One comment on one line of the file after the agent's edit. */
    data class Comment(
        val id: Long,
        val file: String,
        /** The line number in the edited text (removed lines have none, so they cannot be commented). */
        val line: Int,
        val lineText: String,
        val text: String,
    )

    private val NEW_START = Regex("^@@ -\\d+(?:,\\d+)? \\+(\\d+)")
    private val OLD_START = Regex("^@@ -(\\d+)")

    /**
     * For each body line of [hunk], its line number in the new file, or null for a removed line and the
     * "\ No newline" marker. Context and added lines are counted from the header's new start.
     */
    fun newLineNumbers(hunk: HunkReview.Hunk): List<Int?> {
        val start = NEW_START.find(hunk.header)?.groupValues?.get(1)?.toIntOrNull()
            ?: return hunk.lines.map { null }
        var next = start
        return hunk.lines.map { line ->
            if (line.startsWith("-") || line.startsWith("\\")) {
                null
            } else {
                val number = next
                next++
                number
            }
        }
    }

    /**
     * For each body line of [hunk], its line number in the old file, or null for an added line and the "\ No newline"
     * marker. Context and removed lines are counted from the header's old start (2026-12-19, owner: a diff shows both).
     */
    fun oldLineNumbers(hunk: HunkReview.Hunk): List<Int?> {
        val start = OLD_START.find(hunk.header)?.groupValues?.get(1)?.toIntOrNull()
            ?: return hunk.lines.map { null }
        var next = start
        return hunk.lines.map { line ->
            if (line.startsWith("+") || line.startsWith("\\")) null else next++
        }
    }

    /**
     * The comments as one structured message, grouped by file and ordered by line. Empty when there are none.
     * The agent is asked to revise the change for these comments and to keep the rest.
     */
    fun format(comments: List<Comment>): String = render(
        comments,
        "Review of your last edit. Please revise the change for these comments and keep the other changes.\n" +
            "Line numbers are those of the edited text shown in the review.\n",
    )

    /**
     * 2026-12-05 (owner, sandbox): comments on a file opened in the sandbox viewer. The file is not an edit, so the
     * message says so; the line numbers are those of the file as the viewer showed it.
     */
    fun formatFiles(comments: List<Comment>): String = render(
        comments,
        "Review of files in the sandbox. Please revise the files for these comments and keep the rest.\n" +
            "Line numbers are those of the file as shown in the viewer.\n",
    )

    /**
     * The key under which the sandbox viewer keeps the comments of one file. 2026-12-07 (owner: a comment showed up in
     * another project's file with the same name): the key includes the project's folder, so two projects with a file of
     * the same path never share comments. The folder length goes first, so the key cannot be split in two ways.
     * Keys written before this change ("sandbox:<path>") match nothing now; their lines stay in the file, unshown.
     */
    fun sandboxKey(projectPath: String, path: String): String =
        "sandbox:${projectPath.length}:$projectPath:$path"

    /** True for a key made by [sandboxKey]: the review then uses the sandbox header. */
    fun isSandboxKey(key: String): Boolean = key.startsWith("sandbox:")

    /**
     * The review text for [key] (the Changes page's diff key, or a sandbox key). [note] is put first when comments
     * were re-placed on send (see [ReviewAnchors.note]).
     */
    fun formatFor(key: String, comments: List<Comment>, note: String = ""): String {
        val body = if (isSandboxKey(key)) formatFiles(comments) else format(comments)
        if (note.isBlank() || body.isEmpty()) return body
        return note + "\n" + body
    }

    private fun render(comments: List<Comment>, header: String): String {
        if (comments.isEmpty()) return ""
        val out = StringBuilder(header)
        for (file in comments.map { it.file }.distinct().sorted()) {
            out.append("\nFile: ").append(file).append('\n')
            for (c in comments.filter { it.file == file }.sortedBy { it.line }) {
                out.append("- line ").append(c.line)
                    .append(" (`").append(c.lineText.trim().take(120)).append("`): ")
                    .append(c.text.trim()).append('\n')
            }
        }
        return out.toString().trimEnd()
    }

    /** Escapes one field so that a record fits on one line: tab, newline, carriage return and backslash. */
    internal fun escapeField(s: String): String {
        val out = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '\\' -> out.append("\\\\")
                '\t' -> out.append("\\t")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    internal fun unescapeField(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    '\\' -> out.append('\\')
                    else -> out.append(s[i + 1])
                }
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    /** One record: the change key, then the comment. Always one line. */
    internal fun encodeRecord(key: String, c: Comment): String = listOf(
        key,
        c.id.toString(),
        c.file,
        c.line.toString(),
        c.lineText,
        c.text,
    ).joinToString("\t") { escapeField(it) }

    /** The key and comment of one record, or null when the line is not a record. */
    internal fun decodeRecord(line: String): Pair<String, Comment>? {
        if (line.isEmpty()) return null
        val parts = line.split("\t")
        if (parts.size != 6) return null
        val fields = parts.map { unescapeField(it) }
        val id = fields[1].toLongOrNull() ?: return null
        val number = fields[3].toIntOrNull() ?: return null
        return fields[0] to Comment(id, fields[2], number, fields[4], fields[5])
    }

    /**
     * Comments per change (keyed by the change's part id). In memory; once [attach] runs they are also written to a
     * file in the app's private storage after every change, and loaded again at the next start (audit F2).
     */
    object Store {
        private const val FILE = "review-comments.txt"
        private val byKey = ConcurrentHashMap<String, List<Comment>>()
        @Volatile private var dir: File? = null

        /** Loads the saved comments from [directory] and keeps the file up to date from now on. */
        @Synchronized
        fun attach(directory: File) {
            dir = directory
            byKey.clear()
            val text = runCatching { File(directory, FILE).readText(Charsets.UTF_8) }.getOrNull() ?: return
            for (line in text.split("\n")) {
                val (key, c) = decodeRecord(line) ?: continue
                byKey[key] = byKey[key].orEmpty() + c
            }
        }

        fun all(key: String): List<Comment> = byKey[key].orEmpty()

        @Synchronized
        fun add(key: String, comment: Comment): List<Comment> {
            val next = all(key) + comment
            byKey[key] = next
            save()
            return next
        }

        @Synchronized
        fun remove(key: String, id: Long): List<Comment> {
            val next = all(key).filterNot { it.id == id }
            if (next.isEmpty()) byKey.remove(key) else byKey[key] = next
            save()
            return next
        }

        /** 2026-12-07 (owner: tap a comment to edit it): the same comment with new text. */
        @Synchronized
        fun update(key: String, id: Long, text: String): List<Comment> {
            val next = all(key).map { if (it.id == id) it.copy(text = text) else it }
            byKey[key] = next
            save()
            return next
        }

        @Synchronized
        fun clear(key: String) {
            byKey.remove(key)
            save()
        }

        /** Writes every record, through a temporary file, so a crash never leaves a half-written file. */
        private fun save() {
            val d = dir ?: return
            val lines = byKey.entries.sortedBy { it.key }.flatMap { (key, list) ->
                list.map { encodeRecord(key, it) }
            }
            runCatching {
                d.mkdirs()
                val target = File(d, FILE)
                val tmp = File(d, "$FILE.tmp")
                tmp.writeText(lines.joinToString("\n", postfix = if (lines.isEmpty()) "" else "\n"), Charsets.UTF_8)
                if (!tmp.renameTo(target)) tmp.delete()
            }
        }
    }

    /**
     * Reviews queued into the chat draft (audit F4). The comments of a review are cleared only when the chat sends a
     * message that contains that review's text. 2026-12-05 (audit F9): saved next to the comments, so a review queued
     * before a process death is still matched when the restored draft is sent.
     */
    object Queued {
        private const val FILE = "review-queued.txt"
        private val byKey = ConcurrentHashMap<String, String>()
        @Volatile private var dir: File? = null

        /** Loads the queued reviews saved by an earlier run from [directory] and keeps the file up to date from now on. */
        @Synchronized
        fun attach(directory: File) {
            dir = directory
            byKey.clear()
            val text = runCatching { File(directory, FILE).readText(Charsets.UTF_8) }.getOrNull() ?: return
            for (line in text.split("\n")) {
                val parts = line.split("\t")
                if (parts.size != 2) continue
                val key = unescapeField(parts[0])
                val body = unescapeField(parts[1])
                if (key.isNotEmpty() && body.isNotBlank()) byKey[key] = body
            }
        }

        @Synchronized
        fun add(key: String, text: String) {
            if (text.isBlank()) return
            byKey[key] = text
            save()
        }

        /** The review text queued for [key], or null. */
        fun textOf(key: String): String? = byKey[key]

        /** Clears the comments of every queued review that [sent] contains. Returns the keys cleared. */
        @Synchronized
        fun sent(sent: String): List<String> {
            val done = byKey.entries.filter { sent.contains(it.value) }.map { it.key }
            for (key in done) {
                byKey.remove(key)
                Store.clear(key)
            }
            if (done.isNotEmpty()) save()
            return done
        }

        /** Writes every queued review, through a temporary file, so a crash never leaves a half-written file. */
        private fun save() {
            val d = dir ?: return
            val lines = byKey.entries.sortedBy { it.key }.map { (key, text) ->
                listOf(key, text).joinToString("\t") { escapeField(it) }
            }
            runCatching {
                d.mkdirs()
                val target = File(d, FILE)
                val tmp = File(d, "$FILE.tmp")
                tmp.writeText(lines.joinToString("\n", postfix = if (lines.isEmpty()) "" else "\n"), Charsets.UTF_8)
                if (!tmp.renameTo(target)) tmp.delete()
            }
        }
    }
}
