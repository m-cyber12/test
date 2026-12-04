package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LineReviewTest {

    private val printLine = "print(\"Hello, World!\")"
    private val helloAfter = listOf(
        "print(\"Hello, World!\")",
        "",
        "# This is a comment",
        "# Another comment",
        "# Third comment",
        "",
        "# A variable assignment",
        "name = \"Python\"",
        "greeting = \"Hello, \" + name",
        "print(greeting)",
        "",
        "# A simple function",
        "def greet():",
        "    return \"Hello from a function!\"",
        "",
        "print(greet())",
    ).joinToString("\n")

    @Test
    fun `an edit that only adds lines after a file with no final newline shows only the additions`() {
        val model = assertNotNull(LineReview.build(printLine, helloAfter))!!
        assertEquals(1, model.patch.hunks.size)
        val hunk = model.patch.hunks[0]
        assertEquals("@@ -1,1 +1,16 @@", hunk.header)
        assertEquals(" print(\"Hello, World!\")", hunk.lines[0])
        assertTrue(hunk.lines.drop(1).all { it.startsWith("+") })
        assertEquals(15, hunk.additions)
        assertEquals(0, hunk.deletions)
    }

    @Test
    fun `accepting the hunk gives the edited file and rejecting it gives the file as it was`() {
        val model = assertNotNull(LineReview.build(printLine, helloAfter))!!
        assertEquals(helloAfter, model.compose(setOf(0)))
        assertEquals(printLine, model.compose(emptySet()))
    }

    @Test
    fun `two far apart edits are two hunks and each can be chosen alone`() {
        val before = "a\nb\nc\nd\ne\nf\ng\nh\ni\nj\nk\nl\n"
        val after = "A\nb\nc\nd\ne\nf\ng\nh\ni\nj\nk\nL\n"
        val model = assertNotNull(LineReview.build(before, after))!!
        assertEquals(2, model.patch.hunks.size)
        assertEquals("A\nb\nc\nd\ne\nf\ng\nh\ni\nj\nk\nl\n", model.compose(setOf(0)))
        assertEquals("a\nb\nc\nd\ne\nf\ng\nh\ni\nj\nk\nL\n", model.compose(setOf(1)))
        assertEquals(after, model.compose(setOf(0, 1)))
        assertEquals(before, model.compose(emptySet()))
    }

    @Test
    fun `edits close together share one hunk`() {
        val model = assertNotNull(LineReview.build("a\nb\nc\nd\n", "a\nB\nc\nD\n"))!!
        assertEquals(1, model.patch.hunks.size)
    }

    @Test
    fun `a change at the end decides the final newline`() {
        val model = assertNotNull(LineReview.build("a\nb", "a\nb\nc\n"))!!
        assertEquals("a\nb\nc\n", model.compose(setOf(0)))
        assertEquals("a\nb", model.compose(emptySet()))
    }

    @Test
    fun `identical texts have no hunks`() {
        val model = assertNotNull(LineReview.build("x\n", "x\n"))!!
        assertTrue(model.patch.hunks.isEmpty())
    }

    @Test
    fun `a deletion at the end is a hunk that can be rejected`() {
        val model = assertNotNull(LineReview.build("a\nb\nc\n", "a\nb\n"))!!
        assertEquals("a\nb\n", model.compose(setOf(0)))
        assertEquals("a\nb\nc\n", model.compose(emptySet()))
    }
}
