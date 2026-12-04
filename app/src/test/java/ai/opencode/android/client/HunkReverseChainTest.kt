package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Desktop parity, REV (audit F1, 2026-12-05): rebuilding the text from before the agent's edits, when the file has
 * changed since. Each case builds its patches with [LineReview], the same way the app builds the review.
 */
class HunkReverseChainTest {

    private fun patchOf(before: String, after: String): String {
        val model = LineReview.build(before, after)!!
        return HunkReview.render(model.patch, (0 until model.patch.hunks.size).toSet())
    }

    @Test
    fun stale_reject_after_a_line_is_inserted_above_the_change() {
        val patch = patchOf("a\nb\nc\n", "a\nB\nc\n")
        // The user later added a line at the top; the change must still be found and undone.
        assertEquals("x\na\nb\nc\n", HunkWriter.reverseChain("x\na\nB\nc\n", listOf(patch)))
    }

    @Test
    fun stale_reject_after_lines_are_added_above_and_below() {
        val patch = patchOf("a\nb\nc\n", "a\nB\nc\n")
        assertEquals("x\ny\na\nb\nc\nd\n", HunkWriter.reverseChain("x\ny\na\nB\nc\nd\n", listOf(patch)))
    }

    @Test
    fun change_edited_again_later_is_a_conflict_not_a_guess() {
        val patch = patchOf("a\nb\nc\n", "a\nB\nc\n")
        // The changed line itself was edited again: nothing can be undone safely.
        assertNull(HunkWriter.reverseChain("a\nD\nc\n", listOf(patch)))
    }

    @Test
    fun two_edits_in_one_turn_are_undone_newest_first() {
        val first = patchOf("a\nb\nc\n", "a\nB\nc\n")
        val second = patchOf("a\nB\nc\n", "a\nB\nC\n")
        assertEquals("a\nb\nc\n", HunkWriter.reverseChain("a\nB\nC\n", listOf(first, second)))
    }

    @Test
    fun created_file_in_a_turn_is_undone_to_empty_text() {
        val create = patchOf("", "hello\n")
        assertEquals("", HunkWriter.reverseChain("hello\n", listOf(create)))
    }
}
