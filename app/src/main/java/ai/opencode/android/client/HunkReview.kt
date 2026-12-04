package ai.opencode.android.client

/**
 * Desktop parity, REV-01 (docs/progress/DESKTOP-PARITY.md §10): the pure model behind hunk-by-hunk review.
 *
 * A file's unified patch is split into its header and its hunks. Rendering keeps the header and only the hunks
 * the reviewer accepted, so a patch with every hunk accepted renders back to exactly the original text. This file
 * never touches the project: applying a rendered patch is a separate, later step with its own safety checks.
 */
object HunkReview {

    /** One `@@ ... @@` hunk, with its header line and every following line up to the next hunk. */
    data class Hunk(val index: Int, val header: String, val lines: List<String>) {
        /** Added and removed line counts of this hunk (the `+`/`-` body lines, not the file headers). */
        val additions: Int get() = lines.count { it.startsWith("+") }
        val deletions: Int get() = lines.count { it.startsWith("-") }
    }

    /**
     * A parsed file patch. [header] holds the lines before the first hunk (the `---`/`+++` file lines and any
     * `diff`/`index` lines). [trailingNewline] keeps whether the original text ended with a newline.
     */
    data class FilePatch(val header: List<String>, val hunks: List<Hunk>, val trailingNewline: Boolean)

    private val HUNK_START = Regex("^@@ -\\d+(,\\d+)? \\+\\d+(,\\d+)? @@.*")

    /** Splits [patch] into header and hunks. Text with no hunk parses to an empty hunk list, never an error. */
    fun parse(patch: String): FilePatch {
        val trailing = patch.endsWith("\n")
        val lines = patch.removeSuffix("\n").split("\n").let { if (patch.isEmpty()) emptyList() else it }
        val header = ArrayList<String>()
        val hunks = ArrayList<Hunk>()
        var current: MutableList<String>? = null
        var currentHeader = ""
        for (line in lines) {
            if (HUNK_START.matches(line)) {
                current?.let { hunks.add(Hunk(hunks.size, currentHeader, it)) }
                currentHeader = line
                current = ArrayList()
            } else if (current != null) {
                current.add(line)
            } else {
                header.add(line)
            }
        }
        current?.let { hunks.add(Hunk(hunks.size, currentHeader, it)) }
        return FilePatch(header, hunks, trailing)
    }

    private val HUNK_RANGES = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@(.*)$")

    /**
     * True when the patch creates a file: its old side is `/dev/null`, or it has no `---` file line at all (the
     * synthesized patch of a `write`) and a hunk starts at line 0 with nothing removed. A patch with a `---` line is an
     * edit, even if its first hunk inserts at the top of the file (2026-12-04: that insertion is not a new file).
     */
    fun isNewFile(file: FilePatch): Boolean {
        if (file.header.any { it.startsWith("--- /dev/null") }) return true
        val hasOldFileLine = file.header.any { it.startsWith("--- ") }
        return !hasOldFileLine && file.hunks.any { it.header.startsWith("@@ -0,0 ") }
    }

    /**
     * The same patch read backwards: each hunk's old and new ranges swap, and every `+` line becomes `-` and the
     * reverse. Applying the reversed hunks to the NEW text gives back the OLD text. Context lines are unchanged.
     */
    fun reverse(file: FilePatch): FilePatch = file.copy(
        hunks = file.hunks.map { hunk ->
            val m = HUNK_RANGES.find(hunk.header)
            val header = if (m == null) {
                hunk.header
            } else {
                val oldStart = m.groupValues[1]
                val oldCount = m.groupValues[2].ifEmpty { "1" }
                val newStart = m.groupValues[3]
                val newCount = m.groupValues[4].ifEmpty { "1" }
                "@@ -$newStart,$newCount +$oldStart,$oldCount @@${m.groupValues[5]}"
            }
            val lines = hunk.lines.map { line ->
                when {
                    line.startsWith("+") -> "-" + line.substring(1)
                    line.startsWith("-") -> "+" + line.substring(1)
                    else -> line
                }
            }
            Hunk(hunk.index, header, lines)
        },
    )

    /**
     * Rebuilds the patch with only the hunks whose index is in [accepted]. Order is preserved. With every hunk
     * accepted the result equals the original patch text.
     */
    fun render(file: FilePatch, accepted: Set<Int>): String {
        val out = ArrayList<String>()
        out.addAll(file.header)
        for (hunk in file.hunks) {
            if (hunk.index !in accepted) continue
            out.add(hunk.header)
            out.addAll(hunk.lines)
        }
        val text = out.joinToString("\n")
        return if (file.trailingNewline && text.isNotEmpty()) text + "\n" else text
    }
}
