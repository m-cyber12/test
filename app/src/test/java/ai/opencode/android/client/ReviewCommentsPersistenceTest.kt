package ai.opencode.android.client

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Desktop parity, REV-02 (2026-12-05, audit F2 and F4): comments kept on disk, and cleared only once the chat sends
 * the review.
 */
class ReviewCommentsPersistenceTest {

    @Test
    fun a_record_with_tabs_newlines_and_backslashes_round_trips_on_one_line() {
        val c = ReviewComments.Comment(42, "dir\\a.txt", 7, "a\tb", "first line\nsecond \\n line\r")
        val line = ReviewComments.encodeRecord("part-1", c)
        assertTrue(!line.contains("\n") && !line.contains("\r"))
        assertEquals("part-1" to c, ReviewComments.decodeRecord(line))
    }

    @Test
    fun a_line_that_is_not_a_record_is_skipped() {
        assertNull(ReviewComments.decodeRecord(""))
        assertNull(ReviewComments.decodeRecord("only\tthree\tfields"))
    }

    @Test
    fun comments_are_still_there_after_the_store_is_loaded_again_from_disk() {
        val dir = File.createTempFile("review", "dir").apply { delete(); mkdirs() }
        ReviewComments.Store.attach(dir)
        val key = "persist-${System.nanoTime()}"
        ReviewComments.Store.add(key, ReviewComments.Comment(1, "a.txt", 3, "three", "keep this\nand this"))
        // A new process starts: the in-memory map is empty, and attach reads the file back.
        ReviewComments.Store.attach(dir)
        val back = ReviewComments.Store.all(key)
        assertEquals(1, back.size)
        assertEquals("keep this\nand this", back[0].text)
        ReviewComments.Store.clear(key)
        ReviewComments.Store.attach(dir)
        assertTrue(ReviewComments.Store.all(key).isEmpty())
        ReviewComments.Store.attach(File(dir, "not-there-${System.nanoTime()}"))
    }

    @Test
    fun a_queued_review_keeps_its_comments_until_the_chat_sends_it() {
        val key = "queued-${System.nanoTime()}"
        ReviewComments.Store.add(key, ReviewComments.Comment(9, "a.txt", 1, "one", "rename"))
        val text = ReviewComments.format(ReviewComments.Store.all(key))
        ReviewComments.Queued.add(key, text)
        // Nothing sent yet: the comments are still there.
        assertEquals(1, ReviewComments.Store.all(key).size)
        // The chat sends an unrelated message: still there.
        assertTrue(ReviewComments.Queued.sent("hello").isEmpty())
        assertEquals(1, ReviewComments.Store.all(key).size)
        // The chat sends the review, possibly with the user's own words around it: cleared.
        assertEquals(listOf(key), ReviewComments.Queued.sent("please look\n$text"))
        assertTrue(ReviewComments.Store.all(key).isEmpty())
    }

    @Test
    fun the_format_says_which_line_numbers_it_uses() {
        val text = ReviewComments.format(listOf(ReviewComments.Comment(1, "a.txt", 2, "two", "x")))
        assertTrue(text.contains("Line numbers are those of the edited text shown in the review."))
    }
}
