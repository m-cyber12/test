package ai.opencode.android.projects

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 2026-12-18 (owner approved): the local pull requests' git side, run against the real `git` (the CI runner has it).
 * The main checkout is on master; feature branches and a detached worktree are made the way the app makes them.
 */
class PullGitTest {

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

    private fun head(dir: File, rev: String = "HEAD"): String =
        runner.run(dir, listOf("rev-parse", rev)).out.trim()

    /** A main checkout on master with one commit (a.txt). */
    private fun repo(): File {
        val main = tmp.newFolder("main")
        git(main, "init", "-q")
        git(main, "symbolic-ref", "HEAD", "refs/heads/master")
        File(main, "a.txt").writeText("start\n")
        git(main, "add", "a.txt")
        git(main, "commit", "-q", "-m", "first")
        return main
    }

    @Test
    fun aCleanBranchShowsItsCommitsAndFiles() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        git(main, "checkout", "-q", "master")

        val c = PullGit.compare(runner, main, "master", "feature")
        assertEquals(PullGit.Mergeable.CLEAN, c.mergeable)
        assertEquals(listOf("add b"), c.commits.map { it.subject })
        assertEquals(listOf("b.txt"), c.files.map { it.path })
    }

    @Test
    fun aBranchWithNothingNewIsSaidSo() {
        val main = repo()
        git(main, "branch", "feature")
        assertEquals(PullGit.Mergeable.NOTHING_NEW, PullGit.compare(runner, main, "master", "feature").mergeable)
        assertEquals(PullGit.Status.NOTHING_NEW, PullGit.merge(runner, main, "master", "feature", "m").status)
    }

    @Test
    fun aConflictIsNamedAndNothingChanges() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "a.txt").writeText("from feature\n")
        git(main, "commit", "-q", "-am", "feature edit")
        git(main, "checkout", "-q", "master")
        File(main, "a.txt").writeText("from master\n")
        git(main, "commit", "-q", "-am", "master edit")
        val before = head(main)

        val c = PullGit.compare(runner, main, "master", "feature")
        assertEquals(PullGit.Mergeable.CONFLICTS, c.mergeable)
        assertEquals(listOf("a.txt"), c.conflicts)
        assertEquals(PullGit.Status.CONFLICTS, PullGit.merge(runner, main, "master", "feature", "m").status)
        assertEquals(before, head(main))
        assertFalse(File(main, ".git/MERGE_HEAD").exists())
    }

    @Test
    fun aMergeIntoTheCheckedOutMasterMakesAMergeCommit() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        git(main, "checkout", "-q", "master")

        val out = PullGit.merge(runner, main, "master", "feature", "Merge feature")
        assertEquals(PullGit.Status.MERGED, out.status)
        assertEquals(head(main), out.sha)
        assertTrue(File(main, "b.txt").exists())
        assertEquals(2, runner.run(main, listOf("rev-list", "--parents", "-n", "1", "HEAD")).out.trim().split(" ").size - 1)
    }

    @Test
    fun aMergeIntoAnUncheckedBranchMovesOnlyThatBranch() {
        val main = repo()
        git(main, "branch", "release")
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        git(main, "checkout", "-q", "master")
        val masterBefore = head(main)

        val out = PullGit.merge(runner, main, "release", "feature", "Merge feature")
        assertEquals(PullGit.Status.MERGED, out.status)
        assertEquals(out.sha, head(main, "refs/heads/release"))
        assertEquals(masterBefore, head(main))
        assertFalse(File(main, "b.txt").exists())
    }

    @Test
    fun aDirtyMainCheckoutIsNotMerged() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        git(main, "checkout", "-q", "master")
        File(main, "scratch.txt").writeText("not saved\n")

        assertEquals(PullGit.Status.MAIN_DIRTY, PullGit.merge(runner, main, "master", "feature", "m").status)
    }

    @Test
    fun aBaseCheckedOutInAWorktreeTakesTheMerge() {
        val main = repo()
        git(main, "branch", "dev")
        val wt = File(tmp.root, "wt-dev")
        git(main, "worktree", "add", wt.absolutePath, "dev")
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        git(main, "checkout", "-q", "master")

        // The merge runs in the worktree that has dev open, so that folder gets the feature's file (2026-12-20, owner).
        assertEquals(PullGit.Status.MERGED, PullGit.merge(runner, main, "dev", "feature", "m").status)
        assertTrue(File(wt, "b.txt").exists())
    }

    @Test
    fun aWorktreeGetsABranchNamedAfterItsFolderAndKeepsItsWork() {
        val main = repo()
        val wt = File(tmp.root, "wt-abc12345")
        git(main, "worktree", "add", "--detach", wt.absolutePath)
        File(wt, "b.txt").writeText("from the worktree\n")

        val name = PullGit.ensureBranch(runner, wt).getOrThrow()
        assertEquals("wt-abc12345", name)
        assertEquals(1, PullGit.compare(runner, main, "master", name).commits.size)
        assertEquals(listOf("b.txt"), PullGit.compare(runner, main, "master", name).files.map { it.path })
    }

    @Test
    fun theDiffOfOneFileShowsTheChange() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "a.txt").writeText("changed\n")
        git(main, "commit", "-q", "-am", "edit a")
        git(main, "checkout", "-q", "master")

        val diff = PullGit.fileDiff(runner, main, "master", "feature", "a.txt")
        assertTrue(diff.contains("+changed"))
        assertTrue(diff.contains("-start"))
    }

    @Test
    fun aBranchListsOnlyItsOwnCommitsAndACommitHasItsPatch() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        val commits = PullGit.branchCommits(runner, main).getOrThrow()
        assertEquals(listOf("add b"), commits.map { it.subject })
        git(main, "checkout", "-q", "master")
        // On master, the main branch's own history is its list (2026-12-21): the initial commit, not the feature's.
        assertEquals(listOf("first"), PullGit.branchCommits(runner, main).getOrThrow().map { it.subject })
        val patch = PullGit.commitPatch(runner, main, commits.first().sha)
        assertTrue(patch, patch.contains("+new"))
    }

    @Test
    fun aProjectWhoseMainBranchIsNotMasterCountsFromThatBranch() {
        // 2026-12-21 (owner): the details showed no commits where the main checkout is not named master.
        val main = repo()
        git(main, "branch", "-m", "master", "mobile-54")
        assertEquals("mobile-54", PullGit.mainBranch(runner, main))
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        assertEquals(listOf("add b"), PullGit.branchCommits(runner, main, "mobile-54").getOrThrow().map { it.subject })
    }

    @Test
    fun theMainBranchListsItsWholeHistory() {
        // 2026-12-21 (owner): the main branch showed zero commits. It has no base, so its own history is its list.
        val main = repo()
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "second")
        assertEquals(listOf("second", "first"), PullGit.branchCommits(runner, main, "master").getOrThrow().map { it.subject })
    }

    @Test
    fun aMergedBranchStillListsItsOwnCommits() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        git(main, "checkout", "-q", "master")
        git(main, "merge", "-q", "--no-ff", "feature", "-m", "merged")
        git(main, "checkout", "-q", "feature")
        assertEquals(listOf("add b"), PullGit.branchCommits(runner, main).getOrThrow().map { it.subject })
    }

    @Test
    fun aRemovedBranchIsSaidPlainlyNotAsGitsAmbiguousArgument() {
        val main = repo()
        val c = PullGit.compare(runner, main, "master", "wt-gone")
        assertEquals(PullGit.Mergeable.UNKNOWN, c.mergeable)
        assertTrue(c.problem.contains("no longer exists"))
        assertFalse(c.problem.contains("ambiguous"))
    }

    @Test
    fun aGitFailureIsReportedNotHiddenAsNothingNew() {
        val main = repo()
        val c = PullGit.compare(runner, main, "master", "no-such-branch")
        assertEquals(PullGit.Mergeable.UNKNOWN, c.mergeable)
        assertTrue(c.problem.isNotBlank())
        assertTrue(c.commits.isEmpty())
    }

    @Test
    fun aCommitIdComparesLikeABranch() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("new\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "add b")
        val sha = head(main, "feature")
        git(main, "checkout", "-q", "master")

        val c = PullGit.compare(runner, main, "master", sha)
        assertEquals(PullGit.Mergeable.CLEAN, c.mergeable)
        assertEquals(1, c.commits.size)
        assertEquals("", c.problem)
    }

    @Test
    fun aWorktreeHeadIsItsCommit() {
        val main = repo()
        val wt = File(tmp.root, "wt-head")
        git(main, "worktree", "add", "--detach", wt.absolutePath)
        assertEquals(head(main), PullGit.headOf(runner, wt))
    }

    /** 2026-12-19 (owner: Update branch). The branch is behind master; Update brings master in, with no checkout. */
    @Test
    fun updateBringsTheBaseIntoABranchThatIsBehind() {
        val main = repo()
        git(main, "branch", "feature")
        File(main, "b.txt").writeText("new on master\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "master moves on")

        assertEquals(1, PullGit.compare(runner, main, "master", "feature").behind)
        val out = PullGit.update(runner, main, "master", "feature", "update")
        assertEquals(PullGit.Status.MERGED, out.status)

        val after = PullGit.compare(runner, main, "master", "feature")
        assertEquals(0, after.behind)
        // The branch now holds master, so there is nothing of its own to merge.
        assertEquals(PullGit.Mergeable.NOTHING_NEW, after.mergeable)
        assertTrue(runner.run(main, listOf("cat-file", "-e", "feature:b.txt")).ok)
    }

    /** 2026-12-19 (owner): a pull request merged after Update must not ask for another Update when opened again. */
    @Test
    fun aMergedPullRequestIsNotBehindAfterward() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "b.txt").writeText("feature\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "feature work")
        git(main, "checkout", "-q", "master")
        File(main, "c.txt").writeText("master\n")
        git(main, "add", "c.txt")
        git(main, "commit", "-q", "-m", "master moves on")

        assertEquals(PullGit.Status.MERGED, PullGit.update(runner, main, "master", "feature", "update").status)
        assertEquals(PullGit.Status.MERGED, PullGit.merge(runner, main, "master", "feature", "Merge feature").status)

        assertEquals(0, PullGit.compare(runner, main, "master", "feature").behind)
        assertEquals(head(main), head(main, "refs/heads/feature"))
    }

    /** A branch with no commits of its own is brought up to date by moving it, not by a merge commit. */
    @Test
    fun updateOfABranchWithNothingOfItsOwnIsAFastForward() {
        val main = repo()
        git(main, "branch", "feature")
        File(main, "b.txt").writeText("new on master\n")
        git(main, "add", "b.txt")
        git(main, "commit", "-q", "-m", "master moves on")

        assertEquals(PullGit.Status.MERGED, PullGit.update(runner, main, "master", "feature", "update").status)
        assertEquals(head(main), head(main, "refs/heads/feature"))
        assertEquals(1, runner.run(main, listOf("rev-list", "--parents", "-n", "1", "feature")).out.trim().split(" ").size - 1)
    }

    /** A conflict changes nothing: the branch keeps its commit. */
    @Test
    fun updateLeavesTheBranchAloneOnAConflict() {
        val main = repo()
        git(main, "checkout", "-q", "-b", "feature")
        File(main, "a.txt").writeText("from feature\n")
        git(main, "commit", "-qam", "feature edit")
        val before = head(main, "feature")
        git(main, "checkout", "-q", "master")
        File(main, "a.txt").writeText("from master\n")
        git(main, "commit", "-qam", "master edit")

        assertEquals(PullGit.Status.CONFLICTS, PullGit.update(runner, main, "master", "feature", "update").status)
        assertEquals(before, head(main, "feature"))
    }
}
