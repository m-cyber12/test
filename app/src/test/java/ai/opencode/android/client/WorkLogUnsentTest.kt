package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkLogUnsentTest {
    private fun msg(id: String, role: String) =
        Transcript.Message(id = id, sessionID = "s", role = role, parts = emptyList(), completed = true)

    private fun ids(list: List<Transcript.Message>) = list.map { it.id }

    @Test
    fun aStoppedPromptWithNoReplyIsDropped() {
        val view = listOf(msg("u1", "user"), msg("a1", "assistant"), msg("local-2", "user"))
        assertEquals(listOf("u1", "a1"), ids(WorkLog.withoutUnsentPrompts(view, busy = false)))
    }

    @Test
    fun aPromptWithAReplyIsKept() {
        val view = listOf(msg("local-1", "user"), msg("a1", "assistant"))
        assertEquals(listOf("local-1", "a1"), ids(WorkLog.withoutUnsentPrompts(view, busy = false)))
    }

    @Test
    fun aPromptWaitingForItsFirstReplyStaysWhileTheSessionIsBusy() {
        val view = listOf(msg("u1", "user"), msg("a1", "assistant"), msg("local-2", "user"))
        assertEquals(ids(view), ids(WorkLog.withoutUnsentPrompts(view, busy = true)))
    }

    @Test
    fun aServerPromptWithoutAnswerIsDroppedWhenIdle() {
        // The bug report's rule: a prompt with no assistant reply before the next prompt is not a checkpoint.
        val view = listOf(msg("u1", "user"), msg("u2", "user"), msg("a2", "assistant"))
        assertEquals(listOf("u2", "a2"), ids(WorkLog.withoutUnsentPrompts(view, busy = false)))
    }

    @Test
    fun aPromptWithAnEmptyAnswerStillCounts() {
        // An assistant message with zero tokens or an error is still an answer, so the prompt stays.
        val view = listOf(msg("u1", "user"), msg("a1", "assistant"))
        assertEquals(listOf("u1", "a1"), ids(WorkLog.withoutUnsentPrompts(view, busy = false)))
    }

    @Test
    fun aStandInIsNeverAServerIdAndAServerIdIsNeverAStandIn() {
        // Only a server id may go to the server's revert endpoint: an app-only copy has no server message behind it.
        assertEquals(false, WorkLog.isServerMessageId("local-4"))
        assertEquals(false, WorkLog.isServerMessageId("steer-2"))
        assertEquals(true, WorkLog.isServerMessageId("msg_3"))
    }

    @Test
    fun aBusySessionKeepsOnlyItsLatestUnansweredPrompt() {
        val view = listOf(msg("u1", "user"), msg("u2", "user"))
        assertEquals(listOf("u2"), ids(WorkLog.withoutUnsentPrompts(view, busy = true)))
    }
}
