package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

class RevertOutcomeTest {
    @Test
    fun noSnapshotMeansNoFileWasRestoredAndTheUserIsTold() {
        assertEquals(
            "files not restored: the server saved no file snapshot for this project",
            RevertOutcome.notice(snapshot = "", restoredFiles = 0),
        )
    }

    @Test
    fun aSnapshotWithNoChangedFileSaysSo() {
        assertEquals("no file changed after this prompt, so no file was restored", RevertOutcome.notice("tree1", 0))
    }

    @Test
    fun aRestoreReportsTheFileCount() {
        assertEquals("restored 2 file(s)", RevertOutcome.notice("tree1", 2))
    }
}
