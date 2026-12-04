package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertEquals("sandbox:src/a.kt", ReviewComments.sandboxKey("src/a.kt"))
    }

    @Test
    fun `no comments give an empty review`() {
        assertEquals("", ReviewComments.formatFiles(emptyList()))
    }
}
