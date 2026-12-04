package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

/** 2026-12-05 (owner): hunks are offered only for the latest diff of each file. */
class LatestDiffTest {

    private fun change(id: String, file: String) =
        WorkLog.Change(partId = id, file = file, tool = "edit", status = "completed", additions = 1, deletions = 0, patch = "", atMs = 0L)

    private fun turn(index: Int, vararg changes: WorkLog.Change) =
        WorkLog.TurnChanges(messageID = "m$index", turnIndex = index, atMs = 0L, changes = changes.toList())

    @Test
    fun `the newest turn that touched a file holds its latest diff`() {
        // Newest turn first, as WorkLog.changes returns them.
        val turns = listOf(
            turn(2, change("c3", "a.kt"), change("c4", "b.kt")),
            turn(1, change("c1", "a.kt"), change("c2", "a.kt")),
        )
        assertEquals(setOf("c3", "c4"), WorkLog.latestDiffIds(turns))
    }

    @Test
    fun `within one turn the last edit of a file is its latest diff`() {
        val turns = listOf(turn(1, change("e1", "x.kt"), change("e2", "x.kt"), change("e3", "y.kt")))
        assertEquals(setOf("e2", "e3"), WorkLog.latestDiffIds(turns))
    }

    @Test
    fun `unnamed changes never share one slot`() {
        val turns = listOf(turn(1, change("u1", ""), change("u2", "")))
        assertEquals(setOf("u1", "u2"), WorkLog.latestDiffIds(turns))
    }

    @Test
    fun `no turns give no latest diffs`() {
        assertEquals(emptySet<String>(), WorkLog.latestDiffIds(emptyList()))
    }
}
