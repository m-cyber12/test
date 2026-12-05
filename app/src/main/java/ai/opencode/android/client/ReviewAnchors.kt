package ai.opencode.android.client

/**
 * 2026-12-05 (owner: audit F6 and F7, option a): a review comment is anchored to the TEXT of its line, not only to its
 * number. When the review is sent, the file is read again and each comment is placed on its line's text:
 *
 *  * the line still holds the same text: the comment keeps its number;
 *  * the text is found elsewhere: the nearest match is used, and the comment is counted as moved;
 *  * the text is gone: the comment is kept with a note that its line is no longer in the file.
 *
 * A comment on a line that is blank cannot be anchored by its text, so its number is kept as it was.
 * Pure: the caller reads the file and passes its lines in.
 */
object ReviewAnchors {

    /** What [relocate] did: the comments to send, and how many moved or lost their line. */
    data class Placed(val comments: List<ReviewComments.Comment>, val moved: Int, val missing: Int)

    /** Note put before the review text when any comment was re-placed. Empty when nothing changed. */
    fun note(placed: Placed): String {
        if (placed.moved == 0 && placed.missing == 0) return ""
        val parts = ArrayList<String>()
        if (placed.moved > 0) parts.add("${placed.moved} comment(s) moved to the line's new number")
        if (placed.missing > 0) parts.add("${placed.missing} comment(s) point at a line that is no longer in the file")
        return "Note: " + parts.joinToString("; ") + "."
    }

    fun relocate(comments: List<ReviewComments.Comment>, lines: List<String>): Placed {
        var moved = 0
        var missing = 0
        val out = comments.map { c ->
            val want = c.lineText.trim()
            val at = c.line - 1
            when {
                want.isEmpty() -> c
                at in lines.indices && lines[at].trim() == want -> c
                else -> {
                    var best: Int? = null
                    for (i in lines.indices) {
                        if (lines[i].trim() != want) continue
                        if (best == null || kotlin.math.abs(i - at) < kotlin.math.abs(best - at)) best = i
                    }
                    when (best) {
                        null -> {
                            missing++
                            c.copy(text = "(this line is no longer in the file) " + c.text)
                        }
                        else -> {
                            moved++
                            c.copy(line = best + 1)
                        }
                    }
                }
            }
        }
        return Placed(out, moved, missing)
    }
}
