package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026-12-16 (owner, option 1): the last prompt's changes become a local commit; nothing is pushed. */
class AutoCommitTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun repo(): File {
        val dir = tmp.newFolder("proj")
        Git.init().setDirectory(dir).call().use { git ->
            File(dir, "seed.txt").writeText("seed\n")
            git.add().addFilepattern("seed.txt").call()
            git.commit().setMessage("seed").call()
        }
        return dir
    }

    private fun commitCount(dir: File): Int = Git.open(dir).use { git ->
        git.log().call().count()
    }

    @Test
    fun savesChangesOnceThenHasNothingToSave() {
        val dir = repo()
        File(dir, "app.kt").writeText("fun main() {}\n")
        File(dir, "seed.txt").writeText("changed\n")
        assertTrue(AutoCommit.commitPending(dir).getOrThrow())
        assertEquals(2, commitCount(dir))
        assertFalse(AutoCommit.commitPending(dir).getOrThrow())
        assertEquals(2, commitCount(dir))
    }

    @Test
    fun skipsNewFilesOverTheLimit() {
        val dir = repo()
        File(dir, "big.bin").writeBytes(ByteArray((AutoCommit.MAX_NEW_FILE_BYTES + 1).toInt()))
        assertFalse("an oversized new file alone is not saved", AutoCommit.commitPending(dir).getOrThrow())
        assertEquals(1, commitCount(dir))
    }

    @Test
    fun ignoresAFolderWithoutGit() {
        val dir = tmp.newFolder("plain")
        File(dir, "a.txt").writeText("x")
        assertFalse(AutoCommit.commitPending(dir).getOrThrow())
        assertFalse(AutoCommit.commitPending(null).getOrThrow())
    }

    @Test
    fun debugLinesNameTheBranchTheCommitAndTheFiles() {
        val dir = repo()
        val ref = AutoCommit.describeRef(dir, "HEAD")
        assertTrue(ref, ref.contains("files=1") && ref.contains("seed.txt"))
        assertTrue(AutoCommit.describe(dir), AutoCommit.describe(dir).contains("untracked=0"))
        File(dir, "new.txt").writeText("x")
        assertTrue(AutoCommit.describe(dir), AutoCommit.describe(dir).contains("untracked=1"))
        assertEquals("no git folder", AutoCommit.describe(tmp.newFolder("plain2")))
    }

    @Test
    fun aCommitIsNamedAfterItsPrompt() {
        assertEquals("Make the button blue", AutoCommit.nameFor("  Make the button   blue\nand round it"))
        assertEquals("Changes", AutoCommit.nameFor("   \n  "))
        assertEquals("Changes", AutoCommit.nameFor(null))
        val long = AutoCommit.nameFor("word ".repeat(40))
        assertTrue(long, long.endsWith("…") && long.length <= 60)
        val dir = repo()
        File(dir, "x.txt").writeText("x")
        AutoCommit.commitPending(dir, AutoCommit.nameFor("Add the x file"))
        Git.open(dir).use { git -> assertEquals("Add the x file", git.log().setMaxCount(1).call().single().shortMessage) }
    }
}
