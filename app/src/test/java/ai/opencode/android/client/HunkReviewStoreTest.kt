package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HunkReviewStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `a saved review comes back after a restart with the same texts and rejected hunks`() {
        val dir = tmp.newFolder("reviews")
        val state = HunkWriter.ReviewState(
            before = "one\nline \"two\"\nthree\n",
            after = "one\nLINE\nthree\nfour\n",
            rejected = setOf(0, 2),
        )
        HunkReviewStore.save(dir, "ses_1#3", state)
        assertEquals(state, HunkReviewStore.load(dir, "ses_1#3"))
    }

    @Test
    fun `a change with no saved review loads as nothing`() {
        assertNull(HunkReviewStore.load(tmp.newFolder("empty"), "ses_9#0"))
    }

    @Test
    fun `a file from the earlier build without a before text is ignored`() {
        val dir = tmp.newFolder("old")
        File(dir, "ses_2_0.json").writeText("{\"baseline\":\"x\",\"rejected\":[0]}", Charsets.UTF_8)
        assertNull(HunkReviewStore.load(dir, "ses_2#0"))
    }
}
