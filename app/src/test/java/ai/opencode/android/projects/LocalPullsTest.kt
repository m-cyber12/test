package ai.opencode.android.projects

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026-12-18 (owner approved): the local pull request record: its text round-trip and how a damaged line is handled. */
class LocalPullsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun pull(number: Int) = LocalPulls.Pull(
        number = number,
        title = "Add b\tand c",
        base = "master",
        compare = "feature",
        created = 100L,
    )

    @Test
    fun aListSurvivesTheTextRoundTrip() {
        val back = LocalPulls.parse(LocalPulls.format(listOf(pull(1), pull(2))))
        assertEquals(2, back.size)
        assertEquals("Add b and c", back[0].title)
        assertEquals("feature", back[1].compare)
        assertEquals(100L, back[1].created)
    }

    @Test
    fun aMergedLineFromBeforeIsSkipped() {
        // Merged pull requests are no longer kept (2026-12-20, owner): an old MERGED line reads as nothing.
        val text = LocalPulls.format(listOf(pull(1))) + "2\tMERGED\t100\t200\tabc123\tmaster\tfeature\told merged\n"
        assertEquals(listOf(1), LocalPulls.parse(text).map { it.number })
    }

    @Test
    fun aDamagedLineIsSkippedAndTheRestKept() {
        val text = LocalPulls.format(listOf(pull(1))) + "not a record\n" + "3\tNOPE\t0\t0\t\tmaster\tx\tbad state\n"
        val back = LocalPulls.parse(text)
        assertEquals(listOf(1), back.map { it.number })
    }

    @Test
    fun aMissingFileReadsAsNoPullRequests() {
        assertTrue(LocalPulls.read(File(tmp.root, "none.txt")).isEmpty())
    }

    @Test
    fun theNextNumberFollowsTheHighest() {
        assertEquals(1, LocalPulls.nextNumber(emptyList()))
        assertEquals(4, LocalPulls.nextNumber(listOf(pull(1), pull(3))))
    }

    @Test
    fun aWrittenFileIsReadBack() {
        val file = LocalPulls.fileFor(tmp.root, "my project")
        LocalPulls.write(file, listOf(pull(7)))
        assertEquals(listOf(7), LocalPulls.read(file).map { it.number })
        assertEquals("my_project.txt", file.name)
    }
}
