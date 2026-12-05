package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-05 (owner: Bash edits in the Diff, Keep and Reject on earlier diffs, a timeline to go back anywhere): the
 * server-diff rows, the later edits to a file, and the prompts of a session.
 */
class WorkLogServerDiffTest {

    private fun part(
        id: String,
        tool: String,
        metadata: String = "",
        type: String = "tool",
        text: String = "",
    ) = Transcript.Part(
        id = id, messageID = "m", sessionID = "s", type = type, text = text,
        tool = tool, callID = "c_$id", status = "completed", input = "",
        output = "", title = "", metadata = metadata,
        timeStart = 0L, timeEnd = 0L,
    )

    private fun message(id: String, parts: List<Transcript.Part>, role: String = "assistant", created: Long = 1000L) =
        Transcript.Message(
            id = id, sessionID = "s", role = role, parts = parts,
            completed = true, createdMs = created,
        )

    private fun view(vararg messages: Transcript.Message) = Transcript.SessionView(
        sessionID = "s", busy = false, messages = messages.toList(), pending = emptyList(),
    )

    private fun editMeta(file: String, body: String) =
        "{\"filediff\":{\"file\":\"$file\",\"patch\":\"--- a\\n+++ b\\n$body\",\"additions\":1,\"deletions\":0}}"

    private val serverPatch = "--- a/notes.txt\n+++ b/notes.txt\n@@ -1 +1 @@\n-a\n+b"

    // ---- server rows ----

    @Test
    fun aBashOnlyPromptShowsItsServerDiffAsABashRow() {
        val v = view(
            message("u1", listOf(part("t1", "text", type = "text", text = "rename it")), role = "user"),
            message("a1", listOf(part("p1", "bash"))),
        )
        val server = mapOf("u1" to listOf(WorkLog.ServerFile("notes.txt", serverPatch, "modified", 1, 1)))
        val stages = WorkLog.changes(v, server)
        assertEquals(1, stages.size)
        val change = stages[0].changes.single()
        assertEquals("notes.txt", change.file)
        assertEquals("bash", change.tool)
        assertEquals("srv:u1:notes.txt", change.partId)
        assertEquals("u1", stages[0].userMessageID)
    }

    @Test
    fun aFileAlreadyReportedByAnEditToolIsNotAddedTwice() {
        val v = view(
            message("u1", listOf(part("t1", "text", type = "text", text = "edit it")), role = "user"),
            message("a1", listOf(part("p1", "edit", metadata = editMeta("src/App.kt", "+new line")), part("p2", "bash"))),
        )
        val server = mapOf(
            "u1" to listOf(
                WorkLog.ServerFile("src/App.kt", serverPatch, "modified", 1, 1),
                WorkLog.ServerFile("notes.txt", serverPatch, "modified", 1, 1),
            ),
        )
        val changes = WorkLog.changes(v, server).flatMap { it.changes }
        assertEquals(listOf("src/App.kt", "notes.txt"), changes.map { it.file })
        assertEquals("p1", changes[0].partId)
        assertEquals("bash", changes[1].tool)
    }

    @Test
    fun withoutServerDiffsTheStagesAreUnchanged() {
        val v = view(
            message("u1", listOf(part("t1", "text", type = "text", text = "go")), role = "user"),
            message("a1", listOf(part("p1", "bash"))),
        )
        assertTrue(WorkLog.changes(v).isEmpty())
    }

    // ---- later edits ----

    @Test
    fun anEarlierEditSeesTheLaterEditsOfTheSameFile() {
        val v = view(
            message("u1", listOf(part("t1", "text", type = "text", text = "one")), role = "user"),
            message("a1", listOf(part("p1", "edit", metadata = editMeta("src/App.kt", "+first line")))),
            message("u2", listOf(part("t2", "text", type = "text", text = "two")), role = "user", created = 2000L),
            message("a2", listOf(part("p2", "edit", metadata = editMeta("src/App.kt", "+second line")))),
        )
        val turns = WorkLog.changes(v)
        val later = WorkLog.laterPatches(turns)
        assertEquals(1, later["p1"]!!.size)
        assertTrue(later["p1"]!!.single().contains("+second line"))
        assertTrue(later["p2"].orEmpty().isEmpty())
    }

    @Test
    fun aLaterEditToAnotherFileIsNotALaterPatch() {
        val v = view(
            message("u1", listOf(part("p1", "edit", metadata = editMeta("src/App.kt", "+first line")))),
            message("u2", listOf(part("p2", "edit", metadata = editMeta("src/Other.kt", "+other line")))),
        )
        val later = WorkLog.laterPatches(WorkLog.changes(v))
        assertTrue(later["p1"].orEmpty().isEmpty())
    }

    // ---- prompts ----

    @Test
    fun checkpointsAreThePromptsNewestFirstWithTheirStages() {
        val v = view(
            message("u1", listOf(part("t1", "text", type = "text", text = "first   prompt")), role = "user", created = 1000L),
            message("a1", listOf(part("p1", "edit", metadata = editMeta("src/App.kt", "+new line")))),
            message("u2", listOf(part("t2", "text", type = "text", text = "second prompt")), role = "user", created = 2000L),
            message("a2", listOf(part("p2", "read"))),
        )
        val points = WorkLog.checkpoints(v)
        assertEquals(2, points.size)
        assertEquals("u2", points[0].userMessageID)
        assertEquals(2, points[0].index)
        assertTrue(points[0].stages.isEmpty())
        assertEquals("u1", points[1].userMessageID)
        assertEquals(1, points[1].index)
        assertEquals("first prompt", points[1].prompt)
        assertEquals(1, points[1].stages.size)
    }

    @Test
    fun checkpointsOfNothingIsEmpty() {
        assertTrue(WorkLog.checkpoints(null).isEmpty())
    }
}
