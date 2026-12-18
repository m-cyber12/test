package ai.opencode.android.projects

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 2026-12-17 (owner approved): the worktree helpers, run against the real `git` (the CI runner has it). Each test builds a
 * main checkout on master and a detached worktree, the way the engine creates one.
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
    fun aWorktreeWithNoChangesCountsZero() {
        val (_, wt) = setUp()
        assertEquals(0, WorktreeMerge.changedFiles(runner, wt))
    }

    @Test
    fun anUnsavedNewFileIsCounted() {
        val (_, wt) = setUp()
        File(wt, "b.txt").writeText("new\n")
        assertEquals(1, WorktreeMerge.changedFiles(runner, wt))
    }

    @Test
    fun savingTheWorktreeCommitsItsWork() {
        val (_, wt) = setUp()
        File(wt, "b.txt").writeText("new\n")
        assertEquals(null, WorktreeMerge.save(runner, wt))
        // Saved: nothing is left unsaved, and the one file is the worktree's commit since it forked from master.
        assertTrue(runner.run(wt, listOf("status", "--porcelain")).out.isBlank())
        assertEquals(1, WorktreeMerge.changedFiles(runner, wt))
    }

    @Test
    fun branchNameComesFromTheFolderName() {
        assertEquals("wt-abc12345", WorktreeMerge.branchFor(File("/x/wt-abc12345")))
        assertEquals("my-folder", WorktreeMerge.branchFor(File("/x/my folder")))
    }

    @Test
    fun theChangedFilesListAgreesWithTheCount() {
        val (_, wt) = setUp()
        File(wt, "a.txt").writeText("start\nmore\n")
        File(wt, "b.txt").writeText("new\n")
        val list = WorktreeMerge.changes(runner, wt).getOrThrow()
        assertEquals(WorktreeMerge.changedFiles(runner, wt), list.size)
        assertEquals(listOf("a.txt", "b.txt"), list.map { it.path })
        assertEquals(1, list.first { it.path == "a.txt" }.added)
        assertEquals(0, list.first { it.path == "a.txt" }.removed)
    }

    @Test
    fun theDiffOfOneChangedFileShowsTheLine() {
        val (_, wt) = setUp()
        File(wt, "a.txt").writeText("start\nmore\n")
        val diff = WorktreeMerge.changeDiff(runner, wt, "a.txt").getOrThrow()
        assertTrue(diff, diff.contains("+more"))
    }
}
