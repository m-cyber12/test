package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Option 2 fork flow (2026-12-11), with fakes for the server and the folders. */
class ForkFilesTest {
    private fun turn(id: String, user: Boolean, start: String = "") =
        OpenCodeApi.TurnSnapshot(id = id, isUser = user, snapshotStart = start)

    // Newest first, as the server lists them: P1 (older), r1 (its reply), P2 (newer), r2 (its reply).
    private val turns = listOf(
        turn("r2", false, "tree-r2"),
        turn("P2", true),
        turn("r1", false, "tree-r1"),
        turn("P1", true),
    )

    @Test
    fun stateBeforeIsTheSnapshotOfTheEarliestReplyAfterThePrompt() {
        assertEquals("tree-r1", ForkFilesFlow.stateBefore(turns, "P1"))
        assertEquals("tree-r2", ForkFilesFlow.stateBefore(turns, "P2"))
    }

    @Test
    fun stateBeforeIsNullWhenThereIsNoLaterReplyOrNoSnapshot() {
        assertNull(ForkFilesFlow.stateBefore(turns, "r2"))                    // newest item: no reply after it
        assertNull(ForkFilesFlow.stateBefore(turns, "missing"))
        val noSnap = listOf(turn("r1", false, ""), turn("P1", true))
        assertNull(ForkFilesFlow.stateBefore(noSnap, "P1"))
    }

    @Test
    fun successMovesTheForkIntoItsFolderAndNeverCallsRevert() {
        val server = FakeServer()
        val folders = FakeFolders()
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "mobile-1-fork")
        assertEquals(ForkFilesOutcome.Moved("child", "/projects/mobile-1-fork", 2), out)
        assertEquals(listOf("fork:S:P1", "move:child:/projects/mobile-1-fork"), server.calls)
        assertEquals(listOf("find:tree-r1", "make:mobile-1-fork", "extract:tree-r1"), folders.calls)
    }

    @Test
    fun aFolderThatIsNotFullyWrittenFails() {
        val server = FakeServer()
        val folders = FakeFolders(written = 1, expected = 2)
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertTrue(out is ForkFilesOutcome.Failed && out.step == "files")
        assertEquals(emptyList<String>(), server.calls)
        assertTrue(folders.calls.contains("drop:/projects/x-fork"))
    }

    @Test
    fun aFailedMoveThatTheServerConfirmsIsStillMoved() {
        // The call failed after the server had moved the fork: the folder must not be deleted under it.
        val server = FakeServer(failMove = true, listsInFolder = true)
        val folders = FakeFolders()
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertEquals(ForkFilesOutcome.Moved("child", "/projects/x-fork", 2), out)
        assertTrue(folders.calls.none { it.startsWith("drop:") })
    }

    @Test
    fun aMoveThatTheServerDoesNotListInTheFolderIsKeptInOriginal() {
        val server = FakeServer(failMove = true, listsInFolder = false)
        val folders = FakeFolders()
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertTrue(out is ForkFilesOutcome.KeptInOriginal)
        assertTrue(folders.calls.contains("drop:/projects/x-fork"))
    }

    @Test
    fun aMoveThatCannotBeConfirmedKeepsTheFolder() {
        // The move call succeeded but the listing is not there: the fork may be elsewhere, so nothing is deleted.
        val server = FakeServer(listsInFolder = false)
        val folders = FakeFolders()
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertTrue(out is ForkFilesOutcome.Unconfirmed)
        assertTrue(folders.calls.none { it.startsWith("drop:") })
    }

    @Test
    fun aMissingSnapshotMakesNothing() {
        val server = FakeServer()
        val folders = FakeFolders(snapshot = null)
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertTrue(out is ForkFilesOutcome.Failed && out.step == "snapshot store")
        assertEquals(emptyList<String>(), server.calls)
        assertEquals(listOf("find:tree-r1"), folders.calls)
    }

    @Test
    fun aFailedExtractRemovesTheFolderAndForksNothing() {
        val server = FakeServer()
        val folders = FakeFolders(failExtract = true)
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertTrue(out is ForkFilesOutcome.Failed && out.step == "files")
        assertEquals(emptyList<String>(), server.calls)
        assertTrue(folders.calls.contains("drop:/projects/x-fork"))
    }

    @Test
    fun aFailedMoveKeepsTheForkInTheOriginalAndDropsTheFolder() {
        val server = FakeServer(failMove = true, listsInFolder = false)
        val folders = FakeFolders()
        val out = ForkFilesFlow(server, folders).forkBefore("S", turns, "P1", "x-fork")
        assertEquals(ForkFilesOutcome.KeptInOriginal("child", "move refused"), out)
        assertTrue(folders.calls.contains("drop:/projects/x-fork"))
    }

    private class FakeServer(private val failMove: Boolean = false, private val listsInFolder: Boolean = true) : ForkFilesServer {
        val calls = mutableListOf<String>()
        override fun listedIn(sessionID: String, folder: String): Boolean = listsInFolder
        override fun forkSession(sessionID: String, beforeMessageID: String): String {
            calls += "fork:$sessionID:$beforeMessageID"
            return "child"
        }
        override fun moveSession(sessionID: String, directory: String) {
            calls += "move:$sessionID:$directory"
            if (failMove) error("move refused")
        }
        override fun deleteSession(sessionID: String) {
            calls += "delete:$sessionID"
        }
    }

    private class FakeFolders(
        private val snapshot: File? = File("/snap/repo"),
        private val failExtract: Boolean = false,
        private val written: Int = 2,
        private val expected: Int = 2,
    ) : ForkFolders {
        override fun treeFileCount(gitDir: File, tree: String): Int = expected
        override fun folderFileCount(folder: File): Int = written
        val calls = mutableListOf<String>()
        override fun make(name: String): String {
            calls += "make:$name"
            return "/projects/$name"
        }
        override fun drop(path: String) {
            calls += "drop:$path"
        }
        override fun findSnapshot(tree: String): File? {
            calls += "find:$tree"
            return snapshot
        }
        override fun extract(gitDir: File, tree: String, into: File) {
            calls += "extract:$tree"
            if (failExtract) error("write refused")
        }
    }
}
