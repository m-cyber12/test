package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewCommentsTest {

    private val patch = listOf(
        "--- a/notes.txt",
        "+++ b/notes.txt",
        "@@ -1,3 +1,3 @@",
        " one",
        "-two",
        "+TWO",
        " three",
        "@@ -10,2 +10,3 @@",
        " ten",
        "+inserted",
        " eleven",
        "",
    ).joinToString("\n")

    @Test
    fun `new line numbers skip removed lines and count context and added lines`() {
        val file = HunkReview.parse(patch)
        // Hunk 1 in the new file: one (1), TWO (2, added), three (3); "two" was removed.
        assertEquals(listOf(1, null, 2, 3), ReviewComments.newLineNumbers(file.hunks[0]))
        // Hunk 2: ten (10), inserted (11, added), eleven (12).
        assertEquals(listOf(10, 11, 12), ReviewComments.newLineNumbers(file.hunks[1]))
    }

    @Test
    fun `a removed line has no line number to comment on`() {
        val file = HunkReview.parse(patch)
        assertTrue(ReviewComments.newLineNumbers(file.hunks[0])[1] == null)
    }

    @Test
    fun `the format groups by file, orders by line, and asks for a revision`() {
        val comments = listOf(
            ReviewComments.Comment(2, "b.txt", 5, "  x  ", "rename it"),
            ReviewComments.Comment(1, "a.txt", 12, "ten", "second"),
            ReviewComments.Comment(3, "a.txt", 3, "three", "first"),
        )
        val text = ReviewComments.format(comments)
        assertTrue(text.startsWith("Review of your last edit."))
        val a = text.indexOf("File: a.txt")
        val b = text.indexOf("File: b.txt")
        assertTrue(a in 0 until b)
        assertTrue(text.indexOf("- line 3 (`three`): first") < text.indexOf("- line 12 (`ten`): second"))
        assertTrue(text.contains("- line 5 (`x`): rename it"))
    }

    @Test
    fun `no comments give an empty message`() {
        assertEquals("", ReviewComments.format(emptyList()))
    }

    @Test
    fun `the store keeps comments per key until they are removed`() {
        val key = "store-test-${System.nanoTime()}"
        val first = ReviewComments.Comment(1, "a.txt", 1, "one", "a")
        val second = ReviewComments.Comment(2, "a.txt", 2, "two", "b")
        ReviewComments.Store.add(key, first)
        ReviewComments.Store.add(key, second)
        assertEquals(2, ReviewComments.Store.all(key).size)
        assertEquals(listOf(second), ReviewComments.Store.remove(key, 1))
        ReviewComments.Store.clear(key)
        assertTrue(ReviewComments.Store.all(key).isEmpty())
    }
}
