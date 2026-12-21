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
    fun aStateAndItsCloseTimeSurviveTheRoundTrip() {
        val closed = pull(2).copy(state = LocalPulls.State.CLOSED, closed = 500L)
        val merged = pull(3).copy(state = LocalPulls.State.MERGED, closed = 600L)
        val back = LocalPulls.parse(LocalPulls.format(listOf(pull(1), closed, merged)))
        assertEquals(listOf(LocalPulls.State.OPEN, LocalPulls.State.CLOSED, LocalPulls.State.MERGED), back.map { it.state })
        assertEquals(listOf(0L, 500L, 600L), back.map { it.closed })
    }

    @Test
    fun aMergedLineFromBeforeReadsAsMerged() {
        // Merged pull requests used to be removed; a line from then with its merge time still reads as merged.
        val text = LocalPulls.format(listOf(pull(1))) + "2\tMERGED\t100\t200\tabc123\tmaster\tfeature\told merged\n"
        val back = LocalPulls.parse(text).first { it.number == 2 }
        assertEquals(LocalPulls.State.MERGED, back.state)
        assertEquals(200L, back.closed)
    }

    @Test
    fun aClosedPullRequestLeavesTheListAfterNinetyDays() {
        val day = 24L * 60 * 60 * 1000
        val now = 100 * day
        val open = pull(1)
        val recent = pull(2).copy(state = LocalPulls.State.CLOSED, closed = now - 10 * day)
        val old = pull(3).copy(state = LocalPulls.State.MERGED, closed = now - 91 * day)
        val unknown = pull(4).copy(state = LocalPulls.State.CLOSED, closed = 0L)
        assertEquals(listOf(1, 2, 4), LocalPulls.keptAt(listOf(open, recent, old, unknown), now).map { it.number })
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
