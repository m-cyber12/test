package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HunkReviewStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `a saved review comes back after a restart with the same rejected hunks and baseline`() {
        val dir = tmp.newFolder("reviews")
        val state = HunkWriter.ReviewState(baseline = "one\nline \"two\"\nthree\n", rejected = setOf(0, 2))
        HunkReviewStore.save(dir, "ses_1#3", state)
        assertEquals(state, HunkReviewStore.load(dir, "ses_1#3"))
    }

    @Test
    fun `a change with no saved review loads as nothing`() {
        assertNull(HunkReviewStore.load(tmp.newFolder("empty"), "ses_9#0"))
    }
}
