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
    private class FakeServer(private val failAt: String?, private val folder: File) : ForkFilesServer {
        val calls = mutableListOf<String>()

        private fun call(name: String, label: String) {
            calls += label
            if (failAt == name) throw IllegalStateException("$name failed")
        }

        override fun stageRevert(sessionID: String, messageID: String) = call("revert", "stage $messageID")
        override fun unstageRevert(sessionID: String) = call("back to latest", "unstage")
        override fun makeFolder(name: String): String {
            call("folder", "create")
            return folder.path
        }
        override fun dropFolder(path: String) = call("drop", "drop folder")
        override fun commitFirst(dir: File) = call("first commit", "first commit")
        override fun forkSession(sessionID: String, beforeMessageID: String): String {
            call("fork", "fork $beforeMessageID")
            return "c1"
        }
        override fun deleteSession(sessionID: String) = call("delete", "delete $sessionID")
        override fun moveSession(sessionID: String, directory: String) = call("move", "move $sessionID")
    }

    private fun project(): File = tmp.newFolder("mobile-29").also {
        File(it, "numbers.txt").writeText("1\n2\n3\n")
        File(it, "sub").mkdirs()
        File(it, "sub/notes.txt").writeText("note\n")
        File(it, ".git").mkdirs()
        File(it, ".git/HEAD").writeText("ref: main\n")
    }

    @Test
    fun successCopiesTheFilesIntoTheNewFolderAndMovesTheForkThere() {
        val source = project()
        val folder = tmp.newFolder("mobile-29-fork")
        File(folder, "old.txt").writeText("not in the prompt's files\n")
        val server = FakeServer(failAt = null, folder = folder)

        val outcome = ForkFilesFlow(server).forkBefore("s1", source, "m2", "mobile-29-fork")

        assertEquals(
            listOf("stage m2", "create", "first commit", "unstage", "fork m2", "move c1"),
            server.calls,
        )
        assertEquals(ForkFilesOutcome.Moved("c1", folder.path), outcome)
        assertEquals("1\n2\n3\n", File(folder, "numbers.txt").readText())
        assertEquals("note\n", File(folder, "sub/notes.txt").readText())
        assertFalse(File(folder, "old.txt").exists())
        assertFalse(File(folder, ".git/HEAD").exists())
    }

    @Test
    fun aFailedStageChangesNothing() {
        val server = FakeServer(failAt = "revert", folder = tmp.newFolder("f"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", project(), "m2", "x")

        assertEquals(listOf("stage m2"), server.calls)
        assertEquals(ForkFilesOutcome.Failed("revert", "revert failed", originalStaged = false), outcome)
    }

    @Test
    fun aFailedFolderPutsBackTheOriginalAndMakesNothing() {
        val server = FakeServer(failAt = "folder", folder = tmp.newFolder("f"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", project(), "m2", "x")

        assertEquals(listOf("stage m2", "create", "unstage"), server.calls)
        assertEquals(ForkFilesOutcome.Failed("folder", "folder failed", originalStaged = false), outcome)
    }

    @Test
    fun aFailedCopyRemovesTheFolderAndPutsBackTheOriginal() {
        val folder = tmp.newFolder("f")
        val server = FakeServer(failAt = null, folder = folder)

        val outcome = ForkFilesFlow(server, copyFiles = { _, _ -> error("disk full") })
            .forkBefore("s1", project(), "m2", "x")

        assertEquals(listOf("stage m2", "create", "unstage", "drop folder"), server.calls)
        assertEquals(ForkFilesOutcome.Failed("copy", "disk full", originalStaged = false), outcome)
    }

    @Test
    fun aFailedFirstCommitRemovesTheFolderAndPutsBackTheOriginal() {
        val server = FakeServer(failAt = "first commit", folder = tmp.newFolder("f"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", project(), "m2", "x")

        assertEquals(listOf("stage m2", "create", "first commit", "unstage", "drop folder"), server.calls)
        assertEquals(ForkFilesOutcome.Failed("first commit", "first commit failed", originalStaged = false), outcome)
    }

    @Test
    fun aFailedForkRemovesTheFolderAndKeepsTheOriginal() {
        val server = FakeServer(failAt = "fork", folder = tmp.newFolder("f"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", project(), "m2", "x")

        assertEquals(
            listOf("stage m2", "create", "first commit", "unstage", "fork m2", "drop folder"),
            server.calls,
        )
        assertEquals(ForkFilesOutcome.Failed("fork", "fork failed", originalStaged = false), outcome)
    }

    @Test
    fun aFailedMoveKeepsTheForkInTheOriginalFolderWithTheReason() {
        val server = FakeServer(failAt = "move", folder = tmp.newFolder("f"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", project(), "m2", "x")

        assertEquals(
            listOf("stage m2", "create", "first commit", "unstage", "fork m2", "move c1", "drop folder"),
            server.calls,
        )
        assertEquals(ForkFilesOutcome.KeptInOriginal("c1", "move failed"), outcome)
    }

    @Test
    fun aFailedBackToLatestIsReportedBecauseTheOriginalMayStillBeStaged() {
        val server = FakeServer(failAt = "back to latest", folder = tmp.newFolder("f"))

        val outcome = ForkFilesFlow(server).forkBefore("s1", project(), "m2", "x")

        assertEquals(
            listOf("stage m2", "create", "first commit", "unstage", "unstage", "drop folder"),
            server.calls,
        )
        assertEquals(
            ForkFilesOutcome.Failed("back to latest", "back to latest failed", originalStaged = true),
            outcome,
        )
    }

    @Test
    fun mirrorCopiesFoldersAndNeverTouchesGit() {
        val source = project()
        val wt = tmp.newFolder("copy2")
        WorkingFiles.mirror(source, wt)
        assertEquals("1\n2\n3\n", File(wt, "numbers.txt").readText())
        assertTrue(File(wt, "sub").isDirectory)
        assertFalse(File(wt, ".git/HEAD").exists())

        // A copy inside the project folder is refused, so the copy cannot feed itself.
        try {
            WorkingFiles.mirror(source, File(source, "inside"))
            fail("expected the copy to be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("inside the project folder"))
        }
    }

    @Test
    fun aFailedFolderNoticeSaysWhatFailedAndThatNothingIsKept() {
        val notice = ForkFailureText.notice("folder", "project store refused", originalStaged = false)
        assertEquals("Fork not made: its new project folder could not be made. No fork was kept.", notice)
        assertFalse(notice.contains("refused"))
    }

    @Test
    fun aStillStagedOriginalIsSaidInTheNotice() {
        val notice = ForkFailureText.notice("back to latest", "boom", originalStaged = true)
        assertTrue(notice.contains("use back to latest"))
    }
}
