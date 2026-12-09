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

    @Test
    fun aProjectWithoutVcsOnTheServerIsNotGit() {
        assertEquals(SnapshotGap.NOT_GIT, RevertOutcome.gap(projectIsGit = false, turnsAfter = 3, turnsWithSnapshot = 0))
        assertEquals(
            "files not restored: the server does not see this project as a git repository",
            RevertOutcome.notice("", 0, SnapshotGap.NOT_GIT),
        )
    }

    @Test
    fun aGitProjectWhoseTurnsRecordedNoSnapshotSaysThat() {
        assertEquals(
            SnapshotGap.NO_TURN_SNAPSHOTS,
            RevertOutcome.gap(projectIsGit = true, turnsAfter = 2, turnsWithSnapshot = 0),
        )
        assertEquals(
            "files not restored: the server recorded no file snapshot for the prompts after this one",
            RevertOutcome.notice("", 0, SnapshotGap.NO_TURN_SNAPSHOTS),
        )
    }

    @Test
    fun theCauseIsUnknownWhenTheChecksCannotTell() {
        // The project is not in the server's list: no guess.
        assertEquals(SnapshotGap.UNKNOWN, RevertOutcome.gap(projectIsGit = null, turnsAfter = 2, turnsWithSnapshot = 0))
        // Git, and the turns did record snapshots: the gap is not in the turns.
        assertEquals(SnapshotGap.UNKNOWN, RevertOutcome.gap(projectIsGit = true, turnsAfter = 2, turnsWithSnapshot = 1))
        // No turns after the prompt at all.
        assertEquals(SnapshotGap.UNKNOWN, RevertOutcome.gap(projectIsGit = true, turnsAfter = 0, turnsWithSnapshot = 0))
        assertEquals(
            "files not restored: the server saved no file snapshot for this project",
            RevertOutcome.notice("", 0, SnapshotGap.UNKNOWN),
        )
    }

    @Test
    fun theDevicesOwnGitAnswerIsAddedToTheNotCitLine() {
        assertEquals(
            "files not restored: the server does not see this project as a git repository " +
                "(on the device: git exit 128: fatal: detected dubious ownership)",
            RevertOutcome.notice("", 0, SnapshotGap.NOT_GIT, "git exit 128: fatal: detected dubious ownership"),
        )
    }
}
