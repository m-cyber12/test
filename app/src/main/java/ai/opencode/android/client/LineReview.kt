package ai.opencode.android.client

/**
 * Desktop parity, REV-01 (2026-12-04, owner: "edit mode deletes the existing lines and rewrites everything").
 *
 * The server's patch compares lines including their newline. A file that did not end with a newline therefore shows
 * its last line as removed and added again as soon as lines are added after it, so one addition looked like a rewrite
 * of the whole file. This model compares the text of the file before the agent's edit with the text after it, line by
 * line, by content only. The hunks it produces are the real additions, deletions and changes. Whether the file ends
 * with a newline is decided by the chosen hunks in [Model.compose].
 *
 * Pure: no file access.
 */
object LineReview {

    private const val CONTEXT = 3
    private const val MERGE_GAP = 2 * CONTEXT
    private const val MAX_CELLS = 2_000_000

    internal enum class Kind { SAME, GONE, NEW }

    internal class Op(val kind: Kind, val text: String)

    /** A file's lines, and whether its text ends with a newline. */
    internal class Text(val lines: List<String>, val trailing: Boolean)

    internal fun split(text: String): Text {
        if (text.isEmpty()) return Text(emptyList(), false)
        val trailing = text.endsWith("\n")
        val body = if (trailing) text.dropLast(1) else text
        return Text(body.split("\n"), trailing)
    }

    /**
     * The review of one edit: its hunks, and the means to rebuild the file with any set of hunks accepted. Accepted
     * hunks take the text after the edit; the others keep the text from before it.
     */
    class Model internal constructor(
        private val before: Text,
        private val after: Text,
        private val ops: List<Op>,
        /** For each op, the index of the hunk it belongs to, or -1 for a line that is the same on both sides. */
        private val hunkOf: IntArray,
        val patch: HunkReview.FilePatch,
    ) {
        /** The file's text with the accepted hunks applied and every other hunk kept as it was before the edit. */
        fun compose(accepted: Set<Int>): String {
            val out = ArrayList<String>()
            for (i in ops.indices) {
                val op = ops[i]
                val h = hunkOf[i]
                val take = when (op.kind) {
                    Kind.SAME -> true
                    Kind.GONE -> !(h >= 0 && h in accepted)
                    Kind.NEW -> h >= 0 && h in accepted
                }
                if (take) out.add(op.text)
            }
            // The newline at the very end comes from the side the file ends on: the text after the edit once any
            // hunk is accepted, the text before it otherwise. It only matters when the two sides differ.
            val anyAccepted = accepted.any { it >= 0 && it < patch.hunks.size }
            val trailing = when {
                before.trailing == after.trailing -> before.trailing
                anyAccepted -> after.trailing
                else -> before.trailing
            }
            if (out.isEmpty()) return ""
            return out.joinToString("\n") + (if (trailing) "\n" else "")
        }
    }

    /** The review of an edit from [beforeText] to [afterText], or null when the files are too large to compare here. */
    fun build(beforeText: String, afterText: String): Model? {
        val b = split(beforeText)
        val a = split(afterText)
        val ops = diff(b.lines, a.lines) ?: return null
        val n = ops.size

        // Maximal runs of changed lines, then runs close enough together share one hunk.
        val runs = ArrayList<IntArray>()
        var i = 0
        while (i < n) {
            if (ops[i].kind == Kind.SAME) {
                i++
                continue
            }
            val start = i
            while (i < n && ops[i].kind != Kind.SAME) i++
            runs.add(intArrayOf(start, i))
        }
        val groups = ArrayList<IntArray>()
        for (run in runs) {
            val last = groups.lastOrNull()
            if (last != null && run[0] - last[1] <= MERGE_GAP) {
                last[1] = run[1]
            } else {
                groups.add(intArrayOf(run[0], run[1]))
            }
        }

        // Running counts of the old and new lines before each op, for the hunk headers.
        val preOld = IntArray(n + 1)
        val preNew = IntArray(n + 1)
        for (k in 0 until n) {
            preOld[k + 1] = preOld[k] + (if (ops[k].kind != Kind.NEW) 1 else 0)
            preNew[k + 1] = preNew[k] + (if (ops[k].kind != Kind.GONE) 1 else 0)
        }

        val hunkOf = IntArray(n) { -1 }
        val hunks = ArrayList<HunkReview.Hunk>()
        for ((index, group) in groups.withIndex()) {
            val start = maxOf(0, group[0] - CONTEXT)
            val end = minOf(n, group[1] + CONTEXT)
            for (k in group[0] until group[1]) hunkOf[k] = index
            val oldCount = preOld[end] - preOld[start]
            val newCount = preNew[end] - preNew[start]
            val oldStart = if (oldCount == 0) preOld[start] else preOld[start] + 1
            val newStart = if (newCount == 0) preNew[start] else preNew[start] + 1
            val lines = ArrayList<String>(end - start)
            for (k in start until end) {
                val op = ops[k]
                lines.add(
                    when (op.kind) {
                        Kind.SAME -> " " + op.text
                        Kind.GONE -> "-" + op.text
                        Kind.NEW -> "+" + op.text
                    },
                )
            }
            hunks.add(HunkReview.Hunk(index, "@@ -$oldStart,$oldCount +$newStart,$newCount @@", lines))
        }
        val patch = HunkReview.FilePatch(header = emptyList(), hunks = hunks, trailingNewline = a.trailing)
        return Model(b, a, ops, hunkOf, patch)
    }

    /** Longest-common-subsequence diff of two line lists; null when the table would be too large. */
    private fun diff(a: List<String>, b: List<String>): List<Op>? {
        val n = a.size
        val m = b.size
        if ((n + 1).toLong() * (m + 1) > MAX_CELLS) return null
        val w = m + 1
        // lcs[i * w + j] = length of the longest common subsequence of a[i..] and b[j..].
        val lcs = IntArray((n + 1) * w)
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                lcs[i * w + j] = if (a[i] == b[j]) {
                    lcs[(i + 1) * w + j + 1] + 1
                } else {
                    maxOf(lcs[(i + 1) * w + j], lcs[i * w + j + 1])
                }
            }
        }
        val ops = ArrayList<Op>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> {
                    ops.add(Op(Kind.SAME, a[i]))
                    i++
                    j++
                }
                lcs[(i + 1) * w + j] >= lcs[i * w + j + 1] -> {
                    ops.add(Op(Kind.GONE, a[i]))
                    i++
                }
                else -> {
                    ops.add(Op(Kind.NEW, b[j]))
                    j++
                }
            }
        }
        while (i < n) {
            ops.add(Op(Kind.GONE, a[i]))
            i++
        }
        while (j < m) {
            ops.add(Op(Kind.NEW, b[j]))
            j++
        }
        return ops
    }
}
