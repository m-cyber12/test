package ai.opencode.android.projects

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 2026-12-17 (owner approved): worktree review and merge, run against the real `git` (the CI runner has it).
 * Each test builds a main checkout on master and a detached worktree, the way the engine creates one.
 */
class WorktreeMergeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val runner = WorktreeMerge.Runner { dir, args ->
        val pb = ProcessBuilder(listOf("git") + args).directory(dir)
        pb.environment().putAll(
            mapOf(
                "GIT_AUTHOR_NAME" to "Test", "GIT_AUTHOR_EMAIL" to "test@localhost",
                "GIT_COMMITTER_NAME" to "Test", "GIT_COMMITTER_EMAIL" to "test@localhost",
            ),
        )
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        WorktreeMerge.Run(p.waitFor(), out, err)
    }

    private fun git(dir: File, vararg args: String) {
        val r = runner.run(dir, args.toList())
        assertTrue("git ${args.joinToString(" ")} failed: ${r.err}", r.ok)
    }

    /** A main checkout on master with one commit, and a detached worktree forked from it. */
    private fun setUp(): Pair<File, File> {
        val main = tmp.newFolder("main")
        git(main, "init", "-q")
        git(main, "symbolic-ref", "HEAD", "refs/heads/master")
        File(main, "a.txt").writeText("start\n")
        git(main, "add", "a.txt")
        git(main, "commit", "-q", "-m", "first")
        val wt = File(tmp.root, "wt-abc12345")
        git(main, "worktree", "add", "--detach", wt.absolutePath)
        return main to wt
    }

    @Test
    fun savedWorkOfAWorktreeMergesIntoMaster() {
        val (main, wt) = setUp()
        File(wt, "b.txt").writeText("from the worktree\n")
        git(wt, "add", "b.txt")
        git(wt, "commit", "-q", "-m", "work")
        assertEquals(1, WorktreeMerge.changedFiles(runner, wt))
        val out = WorktreeMerge.mergeWorktree(runner, main, wt)
        assertEquals(WorktreeMerge.Status.MERGED, out.status)
        assertEquals("wt-abc12345", out.branch)
        assertTrue(File(main, "b.txt").isFile)
        assertEquals(0, WorktreeMerge.changedFiles(runner, wt))
        assertEquals(WorktreeMerge.Status.UP_TO_DATE, WorktreeMerge.mergeWorktree(runner, main, wt).status)
    }

    @Test
    fun aNewFileNotYetSavedIsSavedAndMerged() {
        val (main, wt) = setUp()
        File(wt, "new.txt").writeText("never saved before\n")
        assertEquals(1, WorktreeMerge.changedFiles(runner, wt))
        assertEquals(WorktreeMerge.Status.MERGED, WorktreeMerge.mergeWorktree(runner, main, wt).status)
        assertEquals("never saved before\n", File(main, "new.txt").readText())
    }

    @Test
    fun aFileOverTheSizeLimitIsLeftOut() {
        val (main, wt) = setUp()
        File(wt, "big.bin").writeBytes(ByteArray((AutoCommit.MAX_NEW_FILE_BYTES + 1).toInt()))
        File(wt, "small.txt").writeText("small\n")
        assertEquals(WorktreeMerge.Status.MERGED, WorktreeMerge.mergeWorktree(runner, main, wt).status)
        assertTrue(File(main, "small.txt").isFile)
        assertFalse(File(main, "big.bin").exists())
    }

    @Test
    fun aConflictIsAbortedAndBothFoldersKeepTheirText() {
        val (main, wt) = setUp()
        File(wt, "a.txt").writeText("from the worktree\n")
        File(main, "a.txt").writeText("from master\n")
        git(main, "commit", "-qam", "master edit")
        val out = WorktreeMerge.mergeWorktree(runner, main, wt)
        assertEquals(WorktreeMerge.Status.CONFLICT, out.status)
        assertEquals("from master\n", File(main, "a.txt").readText())
        assertEquals("from the worktree\n", File(wt, "a.txt").readText())
        assertTrue(runner.run(main, listOf("status", "--porcelain")).out.isBlank())
    }

    @Test
    fun mainOffMasterIsRefusedAndNothingChanges() {
        val (main, wt) = setUp()
        File(wt, "b.txt").writeText("x\n")
        git(main, "checkout", "-q", "-b", "other")
        assertEquals(WorktreeMerge.Status.MAIN_NOT_ON_MASTER, WorktreeMerge.mergeWorktree(runner, main, wt).status)
        assertFalse(File(main, "b.txt").exists())
    }

    @Test
    fun aMainCheckoutWithUnsavedWorkIsRefused() {
        val (main, wt) = setUp()
        File(wt, "b.txt").writeText("x\n")
        File(main, "a.txt").writeText("unsaved edit\n")
        assertEquals(WorktreeMerge.Status.MAIN_DIRTY, WorktreeMerge.mergeWorktree(runner, main, wt).status)
        assertEquals("unsaved edit\n", File(main, "a.txt").readText())
    }

    @Test
    fun aWorktreeWithNoChangesCountsZero() {
        val (_, wt) = setUp()
        assertEquals(0, WorktreeMerge.changedFiles(runner, wt))
    }

    @Test
    fun branchNameComesFromTheFolderName() {
        assertEquals("wt-abc12345", WorktreeMerge.branchFor(File("/x/wt-abc12345")))
        assertEquals("my-folder", WorktreeMerge.branchFor(File("/x/my folder")))
    }
}
