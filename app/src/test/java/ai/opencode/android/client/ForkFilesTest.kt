package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ForkFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** Records each server call. [failAt] names the call that throws; every call is still recorded first. */
    private class FakeServer(
        private val failAt: String?,
        private val worktree: File,
        private val committed: Boolean = true,
    ) : ForkFilesServer {
        val calls = mutableListOf<String>()

        private fun call(name: String, label: String) {
            calls += label
            if (failAt == name) throw IllegalStateException("$name failed")
        }

        override fun stageRevert(sessionID: String, messageID: String) = call("revert", "stage $messageID")
        override fun unstageRevert(sessionID: String) = call("back to latest", "unstage")
        override fun createWorktree(projectID: String, projectDir: File): String {
            call("worktree", "create")
            return worktree.path
        }
        override fun removeWorktree(projectID: String, directory: String, projectDir: File) = call("remove", "remove worktree")
        override fun forkSession(sessionID: String, beforeMessageID: String): String {
            call("fork", "fork $beforeMessageID")
            return "c1"
        }
        override fun deleteSession(sessionID: String) = call("delete", "delete $sessionID")
        override fun moveSession(sessionID: String, directory: String) = call("move", "move $sessionID")
        override fun hasCommit(projectDir: File): Boolean = committed
        override fun makeFirstCommit(projectDir: File) = call("first commit", "first commit")
    }

    private fun project(): File = tmp.newFolder("project").also {
        File(it, "numbers.txt").writeText("1\n2\n3\n")
        File(it, "sub").mkdirs()
        File(it, "sub/notes.txt").writeText("note\n")
        File(it, ".git").mkdirs()
        File(it, ".git/HEAD").writeText("ref: main\n")
    }

    @Test
    fun successMovesTheForkIntoTheWorktreeWithTheProjectFiles() {
        val source = project()
        val wt = tmp.newFolder("wt")
        File(wt, "old.txt").writeText("gone before the prompt\n")
        File(wt, ".git").writeText("gitdir: elsewhere\n")
        val server = FakeServer(failAt = null, worktree = wt)

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", source, "m2")

        assertEquals(
            listOf("stage m2", "create", "unstage", "fork m2", "move c1"),
            server.calls,
        )
        assertEquals(ForkFilesOutcome.Moved("c1", wt.path), outcome)
        assertEquals("1\n2\n3\n", File(wt, "numbers.txt").readText())
        assertEquals("note\n", File(wt, "sub/notes.txt").readText())
        assertFalse(File(wt, "old.txt").exists())
        assertEquals("gitdir: elsewhere\n", File(wt, ".git").readText())
    }

    @Test
    fun aFailedWorktreeLeavesTheOriginalAsItWasAndNothingMade() {
        val server = FakeServer(failAt = "worktree", worktree = tmp.newFolder("wt"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", project(), "m2")

        assertEquals(listOf("stage m2", "create", "unstage"), server.calls)
        assertEquals(ForkFilesOutcome.Failed("worktree", "worktree failed", originalStaged = false), outcome)
    }

    @Test
    fun aFailedCopyPutsBackTheOriginalAndRemovesTheWorktree() {
        val wt = tmp.newFolder("wt")
        val server = FakeServer(failAt = null, worktree = wt)

        val outcome = ForkFilesFlow(server, copyFiles = { _, _ -> error("disk full") })
            .forkBefore("s1", "p1", project(), "m2")

        assertEquals(listOf("stage m2", "create", "unstage", "remove worktree"), server.calls)
        assertEquals(ForkFilesOutcome.Failed("copy", "disk full", originalStaged = false), outcome)
    }

    @Test
    fun aFailedForkRemovesTheWorktreeAndKeepsTheOriginal() {
        val server = FakeServer(failAt = "fork", worktree = tmp.newFolder("wt"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", project(), "m2")

        assertEquals(
            listOf("stage m2", "create", "unstage", "fork m2", "remove worktree"),
            server.calls,
        )
        assertEquals(ForkFilesOutcome.Failed("fork", "fork failed", originalStaged = false), outcome)
    }

    @Test
    fun aFailedMoveKeepsTheForkInTheOriginalFolderWithTheReason() {
        val server = FakeServer(failAt = "move", worktree = tmp.newFolder("wt"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", project(), "m2")

        assertEquals(
            listOf("stage m2", "create", "unstage", "fork m2", "move c1", "remove worktree"),
            server.calls,
        )
        assertEquals(ForkFilesOutcome.KeptInOriginal("c1", "move failed"), outcome)
    }

    @Test
    fun aFailedBackToLatestIsReportedBecauseTheOriginalMayStillBeStaged() {
        val server = FakeServer(failAt = "back to latest", worktree = tmp.newFolder("wt"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", project(), "m2")

        assertEquals(
            listOf("stage m2", "create", "unstage", "unstage", "remove worktree"),
            server.calls,
        )
        assertEquals(
            ForkFilesOutcome.Failed("back to latest", "back to latest failed", originalStaged = true),
            outcome,
        )
    }

    @Test
    fun mirrorCopiesFoldersAndNeverTouchesGitOrOutsideTheWorktree() {
        val source = project()
        val wt = tmp.newFolder("wt2")
        WorkingFiles.mirror(source, wt)
        assertEquals("1\n2\n3\n", File(wt, "numbers.txt").readText())
        assertTrue(File(wt, "sub").isDirectory)
        assertFalse(File(wt, ".git/HEAD").exists())

        // A worktree inside the project folder is refused, so the copy cannot feed itself.
        try {
            WorkingFiles.mirror(source, File(source, "inside"))
            fail("expected the copy to be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("inside the project folder"))
        }
    }

    @Test
    fun aMissingCommitGetsAShortReasonNotTheServerError() {
        val notice = ForkFailureText.notice(
            "worktree",
            "HTTP 400 on POST /api/worktree: {\"data\":{\"message\":\"fatal: invalid reference: HEAD\"}}",
            originalStaged = false,
        )
        assertEquals("Fork not made: this project has no commit yet, and a fork needs one. No fork was kept.", notice)
        assertFalse(notice.contains("HTTP"))
    }

    @Test
    fun aStillStagedOriginalIsSaidInTheNotice() {
        val notice = ForkFailureText.notice("back to latest", "boom", originalStaged = true)
        assertTrue(notice.contains("use back to latest"))
    }

    @Test
    fun aProjectWithNoCommitGetsOneBeforeTheRevert() {
        val source = project()
        val wt = tmp.newFolder("wt")
        val server = FakeServer(failAt = null, worktree = wt, committed = false)

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", source, "m2")

        assertTrue(outcome is ForkFilesOutcome.Moved)
        assertEquals(
            listOf("first commit", "stage m2", "create", "unstage", "fork m2", "move c1"),
            server.calls,
        )
    }

    @Test
    fun aFailedFirstCommitChangesNothingAndSaysSo() {
        val source = project()
        val server = FakeServer(failAt = "first commit", worktree = tmp.newFolder("wt"), committed = false)

        val outcome = ForkFilesFlow(server).forkBefore("s1", "p1", source, "m2")

        assertTrue(outcome is ForkFilesOutcome.Failed)
        outcome as ForkFilesOutcome.Failed
        assertEquals("first commit", outcome.step)
        assertFalse(outcome.originalStaged)
        assertEquals(listOf("first commit"), server.calls)
        assertEquals(
            "Fork not made: the project could not get its first commit. No fork was kept.",
            ForkFailureText.notice(outcome.step, outcome.message, outcome.originalStaged),
        )
    }
}
