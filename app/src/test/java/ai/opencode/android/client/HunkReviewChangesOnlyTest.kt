package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 2026-12-05 (owner: Keep and Reject on earlier diffs): a hunk is matched by its changed lines alone, so a later edit
 * that moved the context lines does not stop the earlier hunk from being found.
 */
class HunkReviewChangesOnlyTest {

    private val patch = listOf(
        "--- a/notes.txt",
        "+++ b/notes.txt",
        "@@ -1,5 +1,5 @@",
        " a",
        "-b",
        "+B",
        " c",
        " d",
        " e",
        "",
    ).joinToString("\n")

    @Test
    fun theChangedLinesKeepTheirTextAndTheContextIsDropped() {
        val only = HunkReview.changesOnly(HunkReview.parse(patch))
        assertEquals(listOf("-b", "+B"), only.hunks[0].lines)
    }

    @Test
    fun theHeaderCountsOnlyTheChangedLines() {
        val only = HunkReview.changesOnly(HunkReview.parse(patch))
        assertEquals("@@ -2,1 +2,1 @@", only.hunks[0].header)
    }
}
