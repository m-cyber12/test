package ai.opencode.android.client

/**
 * Desktop parity, REV-01: applies the accepted hunks of one file's patch to its current text. Pure: no file access.
 *
 * A hunk is found by its own text, nearest to the line its header names. A later edit above a change moves that
 * change's lines, and the review must still find them (audit F1, 2026-12-04). Only when the hunk's text is gone is an
 * accepted hunk a [Result.Conflict]; then no text is produced, so the caller writes nothing. Rejected and untouched
 * hunks keep the lines they now have, at the place they are found. The no-newline marker is understood only at the end
 * of the file, and only when it agrees with the file; otherwise the apply is refused rather than guessed at.
 */
object HunkApply {

    sealed class Result {
        data class Applied(val content: String) : Result()
        data class Conflict(val hunk: Int, val reason: String) : Result()
    }

    private val OLD_RANGE = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+\\d+(?:,\\d+)? @@")

    fun apply(original: String, file: HunkReview.FilePatch, accepted: Set<Int>): Result {
        // A new file (empty original) takes the patch's own trailing newline; an existing one keeps its own.
        val trailing = if (original.isEmpty()) file.trailingNewline else original.endsWith("\n")
        val src: List<String> = when {
            original.isEmpty() -> emptyList()
            trailing -> original.dropLast(1).split("\n")
            else -> original.split("\n")
        }
        // 2026-12-03 (owner: edits in the Diff must be revertable): the "\ No newline at end of file" marker is
        // understood only where a hunk ends the file, and only when it agrees with the file's real ending.
        var outTrailing = trailing
        val out = ArrayList<String>()
        var pos = 0
        for (hunk in file.hunks) {
            val range = OLD_RANGE.find(hunk.header)
                ?: return Result.Conflict(hunk.index, "the hunk header is not understood")
            val oldStart = range.groupValues[1].toInt()
            val oldCount = range.groupValues[2].ifEmpty { "1" }.toInt()
            // A zero-length old range names the line after which the hunk inserts, so it is not shifted by one.
            val expected = if (oldCount == 0) oldStart else oldStart - 1
            val oldLines = hunk.lines.filter { it.startsWith(" ") || it.startsWith("-") || it.isEmpty() }
                .map { if (it.isEmpty()) "" else it.substring(1) }
            if (oldLines.size != oldCount) {
                return Result.Conflict(hunk.index, "the hunk body does not match its header")
            }
            val accept = hunk.index in accepted
            val found = if (oldCount == 0) {
                expected.takeIf { it >= pos && it <= src.size }
            } else {
                locate(src, oldLines, expected, pos)
            }
            val start = when {
                found != null -> found
                accept -> return Result.Conflict(hunk.index, "the file changed since the review")
                // Not accepted and its text is gone: keep the lines at the expected place, whatever they are now.
                else -> expected
            }
            if (start < pos || start > src.size) {
                return Result.Conflict(hunk.index, "the hunk lies outside the file")
            }
            if (start + oldCount > src.size) {
                return Result.Conflict(hunk.index, "the file is shorter than the review expected")
            }
            val marks = marksOf(hunk)
            val atEnd = oldCount > 0 && start + oldCount == src.size
            if (marks.any && !atEnd) {
                return Result.Conflict(hunk.index, "the change with no newline at the end does not reach the end of the file")
            }
            // The old side of a hunk at the end must lack a newline exactly when the file lacks one.
            if (atEnd && marks.fromNoNewline == trailing) {
                return Result.Conflict(hunk.index, "the end of the file changed since the review")
            }
            while (pos < start) {
                out.add(src[pos])
                pos++
            }
            if (!accept) {
                for (i in 0 until oldCount) out.add(src[start + i])
                pos = start + oldCount
                continue
            }
            if (src.subList(start, start + oldCount) != oldLines) {
                return Result.Conflict(hunk.index, "the file changed since the review")
            }
            for (line in hunk.lines) {
                when {
                    line.isEmpty() -> out.add("")
                    line.startsWith(" ") || line.startsWith("+") -> out.add(line.substring(1))
                    // A removed line is simply not copied.
                    else -> Unit
                }
            }
            // An accepted change at the end decides how the new text ends.
            if (atEnd) outTrailing = !marks.toNoNewline
            pos = start + oldCount
        }
        while (pos < src.size) {
            out.add(src[pos])
            pos++
        }
        val text = out.joinToString("\n")
        return Result.Applied(if (outTrailing && out.isNotEmpty()) text + "\n" else text)
    }

    /**
     * Where [want] lines occur in [src] at or after [from]: the position [expected] when the text is there, else the
     * nearest other position. Null when the text is not there at all.
     */
    internal fun locate(src: List<String>, want: List<String>, expected: Int, from: Int): Int? {
        val last = src.size - want.size
        if (last < from) return null
        if (expected in from..last && src.subList(expected, expected + want.size) == want) return expected
        var best: Int? = null
        for (s in from..last) {
            if (src.subList(s, s + want.size) != want) continue
            if (best == null || kotlin.math.abs(s - expected) < kotlin.math.abs(best - expected)) best = s
        }
        return best
    }

    /**
     * Which sides lack a newline at their end, read from the line before each marker: a removed line marks the old
     * side, an added line the new side, and a context or blank line both.
     */
    private class Marks(val any: Boolean, val fromNoNewline: Boolean, val toNoNewline: Boolean)

    private fun marksOf(hunk: HunkReview.Hunk): Marks {
        var any = false
        var from = false
        var to = false
        for (i in hunk.lines.indices) {
            if (!hunk.lines[i].startsWith("\\")) continue
            any = true
            val before = if (i > 0) hunk.lines[i - 1] else ""
            if (before.startsWith("-")) {
                from = true
            } else if (before.startsWith("+")) {
                to = true
            } else {
                from = true
                to = true
            }
        }
        return Marks(any, from, to)
    }
}
