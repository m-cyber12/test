package ai.opencode.android.client

/**
 * Desktop parity, REV-01: applies the accepted hunks of one file's patch to its current text. Pure: no file access.
 *
 * Every accepted hunk must match the text it expects at its position. If one does not (the file changed since the
 * review), the result is a [Result.Conflict] and no text is produced, so the caller writes nothing. Rejected and
 * untouched hunks keep the original lines. A patch that uses the "\ No newline at end of file" marker is refused
 * rather than guessed at.
 */
object HunkApply {

    sealed class Result {
        data class Applied(val content: String) : Result()
        data class Conflict(val hunk: Int, val reason: String) : Result()
    }

    private val OLD_RANGE = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+\\d+(?:,\\d+)? @@")

    fun apply(original: String, file: HunkReview.FilePatch, accepted: Set<Int>): Result {
        if (file.hunks.any { hunk -> hunk.lines.any { it.startsWith("\\") } }) {
            return Result.Conflict(-1, "the patch changes the end of the file; it is not applied automatically")
        }
        // A new file (empty original) takes the patch's own trailing newline; an existing one keeps its own.
        val trailing = if (original.isEmpty()) file.trailingNewline else original.endsWith("\n")
        val src: List<String> = when {
            original.isEmpty() -> emptyList()
            trailing -> original.dropLast(1).split("\n")
            else -> original.split("\n")
        }
        val out = ArrayList<String>()
        var pos = 0
        for (hunk in file.hunks) {
            val range = OLD_RANGE.find(hunk.header)
                ?: return Result.Conflict(hunk.index, "the hunk header is not understood")
            val oldStart = range.groupValues[1].toInt()
            val oldCount = range.groupValues[2].ifEmpty { "1" }.toInt()
            // A zero-length old range names the line after which the hunk inserts, so it is not shifted by one.
            val start = if (oldCount == 0) oldStart else oldStart - 1
            if (start < pos || start > src.size) {
                return Result.Conflict(hunk.index, "the hunk lies outside the file")
            }
            val oldLines = hunk.lines.filter { it.startsWith(" ") || it.startsWith("-") || it.isEmpty() }
                .map { if (it.isEmpty()) "" else it.substring(1) }
            if (oldLines.size != oldCount) {
                return Result.Conflict(hunk.index, "the hunk body does not match its header")
            }
            while (pos < start) {
                out.add(src[pos])
                pos++
            }
            if (start + oldCount > src.size) {
                return Result.Conflict(hunk.index, "the file is shorter than the review expected")
            }
            if (hunk.index !in accepted) {
                // Not accepted: keep the original lines of this hunk, whatever they are now.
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
            pos = start + oldCount
        }
        while (pos < src.size) {
            out.add(src[pos])
            pos++
        }
        val text = out.joinToString("\n")
        return Result.Applied(if (trailing && out.isNotEmpty()) text + "\n" else text)
    }
}
