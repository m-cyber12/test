package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 2026-12-05 (audit F9): a review queued into the chat draft is saved, so a process death between queuing it and sending
 * the draft does not lose the match that clears its comments.
 */
class ReviewQueuedPersistenceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun aQueuedReviewIsStillMatchedAfterARestart() {
        val dir = tmp.newFolder("saved")
        ReviewComments.Queued.attach(dir)
        ReviewComments.Queued.add("change-1", "Review of notes.txt\nline 4: rename it")

        // A new process: the saved file is read again.
        ReviewComments.Queued.attach(dir)
        assertEquals("Review of notes.txt\nline 4: rename it", ReviewComments.Queued.textOf("change-1"))
        assertEquals(listOf("change-1"), ReviewComments.Queued.sent("hello\nReview of notes.txt\nline 4: rename it"))
        assertNull(ReviewComments.Queued.textOf("change-1"))
    }

    @Test
    fun aSentReviewIsForgottenOnDisk() {
        val dir = tmp.newFolder("saved2")
        ReviewComments.Queued.attach(dir)
        ReviewComments.Queued.add("change-2", "review text")
        ReviewComments.Queued.sent("review text")

        ReviewComments.Queued.attach(dir)
        assertNull(ReviewComments.Queued.textOf("change-2"))
    }

    @Test
    fun aTabInTheTextDoesNotBreakTheRecord() {
        val dir = tmp.newFolder("saved3")
        ReviewComments.Queued.attach(dir)
        ReviewComments.Queued.add("k\tkey", "a\tb\nc")

        ReviewComments.Queued.attach(dir)
        assertEquals("a\tb\nc", ReviewComments.Queued.textOf("k\tkey"))
        assertTrue(ReviewComments.Queued.sent("a\tb\nc").contains("k\tkey"))
    }
}
