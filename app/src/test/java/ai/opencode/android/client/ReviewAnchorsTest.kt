package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewAnchorsTest {

    private fun comment(line: Int, text: String) = ReviewComments.Comment(1L, "notes.txt", line, text, "fix")

    @Test
    fun `a comment on a line that did not move keeps its number and sends no note`() {
        val placed = ReviewAnchors.relocate(listOf(comment(2, "two")), listOf("one", "two", "three"))
        assertEquals(2, placed.comments[0].line)
        assertEquals(0, placed.moved)
        assertEquals(0, placed.missing)
        assertEquals("", ReviewAnchors.note(placed))
    }

    @Test
    fun `a comment follows its line when lines are added above it`() {
        val placed = ReviewAnchors.relocate(listOf(comment(2, "two")), listOf("new", "one", "two", "three"))
        assertEquals(3, placed.comments[0].line)
        assertEquals(1, placed.moved)
        assertTrue(ReviewAnchors.note(placed).startsWith("Note: 1 comment(s) moved"))
    }

    @Test
    fun `a line that is gone keeps its comment and says so`() {
        val placed = ReviewAnchors.relocate(listOf(comment(2, "two")), listOf("one", "three"))
        assertEquals(1, placed.missing)
        assertTrue(placed.comments[0].text.startsWith("(this line is no longer in the file)"))
        assertEquals(
            "Note: 1 comment(s) point at a line that is no longer in the file.",
            ReviewAnchors.note(placed),
        )
    }

    @Test
    fun `with repeated lines the match nearest to the old number is used`() {
        val placed = ReviewAnchors.relocate(listOf(comment(5, "x")), listOf("x", "y", "x"))
        assertEquals(3, placed.comments[0].line)
    }

    @Test
    fun `a blank line is not moved by its text`() {
        val placed = ReviewAnchors.relocate(listOf(comment(4, "")), listOf("x", "y"))
        assertEquals(4, placed.comments[0].line)
        assertEquals(0, placed.missing)
    }
}
