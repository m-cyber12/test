package ai.opencode.android.client

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 1.4 / GIT-01: the worktree request bodies, responses and refusals of the pinned engine (v2.4.5). */
class WorktreeApiTest {

    @Test
    fun createBodyCarriesOnlyTheFieldsGiven() {
        val json = JSONObject(WorktreeApi.createBody(projectID = " prj_1 ", branch = "feature/x"))
        assertEquals("prj_1", json.getString("projectID"))
        assertEquals("feature/x", json.getString("branch"))
        assertFalse(json.has("from"))
        assertFalse(json.has("directory"))
        assertFalse(json.has("name"))
    }

    @Test
    fun createBodyRefusesARelativeFolder() {
        assertRefused { WorktreeApi.createBody("prj_1", directory = "worktrees/a") }
    }

    @Test
    fun createBodyRefusesAFolderThatCanLeaveItsParent() {
        assertRefused { WorktreeApi.createBody("prj_1", directory = "/data/../etc") }
    }

    @Test
    fun createBodyAcceptsAWindowsDriveFolder() {
        val json = JSONObject(WorktreeApi.createBody("prj_1", directory = "C:\\work\\wt"))
        assertEquals("C:\\work\\wt", json.getString("directory"))
    }

    @Test
    fun removeNeverForcesUnlessAskedTo() {
        val json = JSONObject(WorktreeApi.removeBody("prj_1", "/data/worktree/abc", force = false))
        assertFalse(json.getBoolean("force"))
        assertEquals("/data/worktree/abc", json.getString("directory"))
        assertTrue(JSONObject(WorktreeApi.removeBody("prj_1", "/data/worktree/abc", force = true)).getBoolean("force"))
    }

    @Test
    fun aBlankProjectIsRefused() {
        assertRefused { WorktreeApi.refreshBody("   ") }
        assertRefused { WorktreeApi.removeBody("", "/data/wt", force = false) }
    }

    @Test
    fun listKeepsEntriesWithAFolderAndSkipsTheRest() {
        val entries = WorktreeApi.parseList(
            """[{"directory":"/data/root","type":"root"},{"directory":"/data/wt1","strategy":"git"},{"strategy":"git"},{"directory":"  "}]""",
        )
        assertEquals(2, entries.size)
        assertEquals(WorktreeApi.Entry("/data/root", null), entries[0])
        assertEquals(WorktreeApi.Entry("/data/wt1", "git"), entries[1])
    }

    @Test
    fun anEmptyListIsEmpty() {
        assertTrue(WorktreeApi.parseList("  ").isEmpty())
        assertTrue(WorktreeApi.parseList("[]").isEmpty())
    }

    @Test
    fun createdFolderIsRead() {
        assertEquals("/data/worktree/abc", WorktreeApi.parseCreated("""{"directory":"/data/worktree/abc"}"""))
    }

    @Test
    fun aCreateAnswerWithoutAFolderIsAnError() {
        assertRefused { WorktreeApi.parseCreated("{}") }
    }

    @Test
    fun aRefusalWithForceRequiredSaysSo() {
        val failure = WorktreeApi.failureOf(
            400,
            """{"name":"WorktreeError","data":{"message":"Worktree has uncommitted changes","forceRequired":true}}""",
        )
        assertEquals("Worktree has uncommitted changes", failure.message)
        assertTrue(failure.forceRequired)
    }

    @Test
    fun aRefusalWithoutTheFlagDoesNotAskForForce() {
        val failure = WorktreeApi.failureOf(400, """{"name":"WorktreeError","data":{"message":"Invalid worktree directory: /x"}}""")
        assertEquals("Invalid worktree directory: /x", failure.message)
        assertFalse(failure.forceRequired)
    }

    @Test
    fun aPlainTextRefusalIsShownAsText() {
        val failure = WorktreeApi.failureOf(500, "upstream exploded")
        assertEquals("upstream exploded", failure.message)
        assertFalse(failure.forceRequired)
    }

    @Test
    fun anEmptyRefusalGetsAStatusMessage() {
        val failure = WorktreeApi.failureOf(404, "")
        assertEquals("Worktree request failed (HTTP 404).", failure.message)
    }

    private fun assertRefused(block: () -> Unit) {
        try {
            block()
        } catch (expected: IllegalArgumentException) {
            return
        }
        fail("expected IllegalArgumentException")
    }
}
