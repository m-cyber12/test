package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-05 (owner): comments made in the sandbox viewer are sent as a file review, not as an edit review. */
class ReviewCommentsFilesTest {

    private val comment = ReviewComments.Comment(1L, "src/a.kt", 3, "val x = 1", "rename")

    @Test
    fun `sandbox review names the sandbox and not an edit`() {
        val text = ReviewComments.formatFiles(listOf(comment))
        assertTrue(text.startsWith("Review of files in the sandbox."))
        assertTrue(text.contains("File: src/a.kt"))
        assertTrue(text.contains("- line 3 (`val x = 1`): rename"))
        assertFalse(text.contains("last edit"))
    }

    @Test
    fun `edit review keeps its own header`() {
        val text = ReviewComments.format(listOf(comment))
        assertTrue(text.startsWith("Review of your last edit."))
    }

    @Test
    fun `sandbox key is separate from a change id`() {
        assertEquals("sandbox:5:/pj/x:src/a.kt", ReviewComments.sandboxKey("/pj/x", "src/a.kt"))
    }

    @Test
    fun `the same file in two projects has two keys`() {
        // 2026-12-07 (owner): a comment on script.py in one project showed in another project's script.py.
        assertNotEquals(ReviewComments.sandboxKey("/a/mobile-13", "script.py"), ReviewComments.sandboxKey("/b/mobile-13", "script.py"))
        assertEquals(ReviewComments.sandboxKey("/a/p", "x"), ReviewComments.sandboxKey("/a/p", "x"))
    }

    @Test
    fun `no comments give an empty review`() {
        assertEquals("", ReviewComments.formatFiles(emptyList()))
    }
}
