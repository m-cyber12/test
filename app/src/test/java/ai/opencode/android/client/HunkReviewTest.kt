package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HunkReviewTest {

    private val twoHunks = """
        --- a/notes.txt
        +++ b/notes.txt
        @@ -1,3 +1,3 @@
         one
        -two
        +TWO
         three
        @@ -10,2 +10,3 @@
         ten
        +inserted
         eleven
    """.trimIndent() + "\n"

    @Test
    fun `keeping every hunk renders back to the original patch`() {
        val file = HunkReview.parse(twoHunks)
        assertEquals(2, file.hunks.size)
        assertEquals(twoHunks, HunkReview.render(file, setOf(0, 1)))
    }

    @Test
    fun `rejecting one hunk keeps the header and the other hunk`() {
        val file = HunkReview.parse(twoHunks)
        val onlySecond = HunkReview.render(file, setOf(1))
        assertTrue(onlySecond.startsWith("--- a/notes.txt\n+++ b/notes.txt\n@@ -10,2 +10,3 @@"))
        assertTrue(!onlySecond.contains("-two"))
        assertTrue(onlySecond.contains("+inserted"))
    }

    @Test
    fun `accepting no hunk leaves only the file header`() {
        val file = HunkReview.parse(twoHunks)
        assertEquals("--- a/notes.txt\n+++ b/notes.txt\n", HunkReview.render(file, emptySet()))
    }

    @Test
    fun `per-hunk counts are the body lines only`() {
        val file = HunkReview.parse(twoHunks)
        assertEquals(1, file.hunks[0].additions)
        assertEquals(1, file.hunks[0].deletions)
        assertEquals(1, file.hunks[1].additions)
        assertEquals(0, file.hunks[1].deletions)
    }

    @Test
    fun `text with no hunk parses to no hunks and round-trips`() {
        val file = HunkReview.parse("")
        assertTrue(file.hunks.isEmpty())
        assertEquals("", HunkReview.render(file, emptySet()))
    }

    @Test
    fun `a patch without a trailing newline keeps that shape`() {
        val text = twoHunks.removeSuffix("\n")
        val file = HunkReview.parse(text)
        assertEquals(text, HunkReview.render(file, setOf(0, 1)))
    }

    @Test
    fun `a patch that starts at line zero is a new file, an edit is not`() {
        val created = HunkReview.parse("+++ b/new.txt\n@@ -0,0 +1,2 @@\n+hello\n+world\n")
        assertTrue(HunkReview.isNewFile(created))
        val devNull = HunkReview.parse("--- /dev/null\n+++ b/new.txt\n@@ -0,0 +1,2 @@\n+hello\n+world\n")
        assertTrue(HunkReview.isNewFile(devNull))
        val edit = HunkReview.parse("--- a/notes.txt\n+++ b/notes.txt\n@@ -1,3 +1,3 @@\n one\n-two\n+TWO\n three\n")
        assertFalse(HunkReview.isNewFile(edit))
    }

    @Test
    fun `an edit that inserts at the top of a file is not a new file`() {
        val insertTop = HunkReview.parse("--- a/notes.txt\n+++ b/notes.txt\n@@ -0,0 +1,2 @@\n+title\n+\n")
        assertFalse(HunkReview.isNewFile(insertTop))
    }
}
