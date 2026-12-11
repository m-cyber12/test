package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-12: the short text the user sees, and the full text kept in the log. */
class ErrorManagerTest {

    private fun api(status: Int, message: String) =
        OpenCodeApi.ApiException(status, message, "HTTP $status on POST /api/session/ses_x/revert/stage: $message")

    @Test
    fun theUserSeesOneShortLineWithAReferenceAndNoServerText() {
        val t = api(500, "{\"name\":\"UnknownError\",\"data\":{\"message\":\"x\".repeat(900)}}")
        val reported = ErrorManager.report("revert", t, null)
        assertEquals("Restore did not finish. The agent failed on the server. Try again. (ref ${reported.ref})", reported.text)
        assertTrue(reported.text.length < 140)
        assertFalse(reported.text.contains("UnknownError"))
        assertFalse(reported.text.contains("/api/"))
    }

    @Test
    fun theFullTextGoesToTheLogUnderTheSameReference() {
        val lines = mutableListOf<Pair<String, String>>()
        val t = api(500, "UnknownError at revert")
        val reported = ErrorManager.report("revert", t) { area, line -> lines += area to line }
        assertEquals(1, lines.size)
        assertEquals("error", lines[0].first)
        assertTrue(lines[0].second.startsWith("${reported.ref} revert: "))
        assertTrue(lines[0].second.contains("UnknownError at revert"))
    }

    @Test
    fun aTransportFailureSaysTheAgentDidNotAnswer() {
        val reported = ErrorManager.report("fork", java.io.IOException("connection refused"), null)
        assertEquals("Fork did not finish. The agent did not answer. Try again. (ref ${reported.ref})", reported.text)
    }

    @Test
    fun aRefusalSaysTheAgentRefusedTheRequest() {
        val text = ErrorManager.shortText("unrevert", api(404, "not found"))
        assertEquals(true, text.startsWith("Back to latest did not finish. The agent refused the request."))
    }

    @Test
    fun anUnknownStepNeverShowsItsInternalName() {
        val text = ErrorManager.shortText("some internal step", IllegalStateException("boom"))
        assertTrue(text.startsWith("Something did not work."))
        assertFalse(text.contains("internal"))
    }

    @Test
    fun theReferenceIsStableForTheSameFailure() {
        assertEquals(ErrorManager.reference("fork", "same"), ErrorManager.reference("fork", "same"))
        assertTrue(ErrorManager.reference("fork", "same") != ErrorManager.reference("fork", "other"))
        assertTrue(ErrorManager.reference("fork", "x").matches(Regex("err_[0-9a-f]{8}")))
    }
}
