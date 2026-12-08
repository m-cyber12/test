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
        assertEquals(listOf("u1", "a1"), ids(WorkLog.withoutUnsentStandIns(view, busy = false)))
    }

    @Test
    fun aPromptWithAReplyIsKept() {
        val view = listOf(msg("local-1", "user"), msg("a1", "assistant"))
        assertEquals(listOf("local-1", "a1"), ids(WorkLog.withoutUnsentStandIns(view, busy = false)))
    }

    @Test
    fun aPromptWaitingForItsFirstReplyStaysWhileTheSessionIsBusy() {
        val view = listOf(msg("u1", "user"), msg("a1", "assistant"), msg("local-2", "user"))
        assertEquals(ids(view), ids(WorkLog.withoutUnsentStandIns(view, busy = true)))
    }

    @Test
    fun serverPromptsWithoutReplyAreNeverTouched() {
        val view = listOf(msg("u1", "user"), msg("u2", "user"))
        assertEquals(listOf("u1", "u2"), ids(WorkLog.withoutUnsentStandIns(view, busy = false)))
    }
}
