package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

/** Desktop parity, REV-01 (audit F5, 2026-12-05): a change that only adds or removes the final newline. */
class LineReviewNewlineTest {

    @Test
    fun removing_only_the_final_newline_is_one_hunk_that_can_be_chosen() {
        val model = LineReview.build("a\nb\n", "a\nb")!!
        assertEquals(1, model.patch.hunks.size)
        assertEquals("a\nb", model.compose(setOf(0)))
        assertEquals("a\nb\n", model.compose(emptySet()))
    }

    @Test
    fun adding_only_the_final_newline_is_one_hunk_that_can_be_chosen() {
        val model = LineReview.build("a\nb", "a\nb\n")!!
        assertEquals(1, model.patch.hunks.size)
        assertEquals("a\nb\n", model.compose(setOf(0)))
        assertEquals("a\nb", model.compose(emptySet()))
    }

    @Test
    fun a_newline_change_with_a_line_change_can_be_chosen_apart() {
        // Line b is replaced and the newline at the end is removed: two separate choices.
        val model = LineReview.build("a\nb\nc\n", "a\nB\nc")!!
        val all = (0 until model.patch.hunks.size).toSet()
        assertEquals("a\nB\nc", model.compose(all))
        assertEquals("a\nb\nc\n", model.compose(emptySet()))
    }
}
