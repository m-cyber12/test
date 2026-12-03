package ai.opencode.android.client

import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop parity, REV-02 (docs/progress/DESKTOP-PARITY.md §10): comments on lines of the agent's edit, turned into
 * structured feedback for the next prompt. Pure apart from [Store], which keeps comments while the screen is
 * recomposed or its rows are recycled (they are not kept across a process death).
 */
object ReviewComments {

    /** One comment on one line of the file after the agent's edit. */
    data class Comment(
        val id: Long,
        val file: String,
        /** The line number in the file after the edit (removed lines have none, so they cannot be commented). */
        val line: Int,
        val lineText: String,
        val text: String,
    )

    private val NEW_START = Regex("^@@ -\\d+(?:,\\d+)? \\+(\\d+)")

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
     * The comments as one structured message, grouped by file and ordered by line. Empty when there are none.
     * The agent is asked to revise the change for these comments and to keep the rest.
     */
    fun format(comments: List<Comment>): String {
        if (comments.isEmpty()) return ""
        val out = StringBuilder()
        out.append("Review of your last edit. Please revise the change for these comments and keep the other changes.\n")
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

    /** Comments per change (keyed by the change's part id), in memory. */
    object Store {
        private val byKey = ConcurrentHashMap<String, List<Comment>>()

        fun all(key: String): List<Comment> = byKey[key].orEmpty()

        fun add(key: String, comment: Comment): List<Comment> {
            val next = all(key) + comment
            byKey[key] = next
            return next
        }

        fun remove(key: String, id: Long): List<Comment> {
            val next = all(key).filterNot { it.id == id }
            if (next.isEmpty()) byKey.remove(key) else byKey[key] = next
            return next
        }

        fun clear(key: String) {
            byKey.remove(key)
        }
    }
}
