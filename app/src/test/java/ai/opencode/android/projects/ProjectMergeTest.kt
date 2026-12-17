package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026-12-17 (owner, option 3): merging into master for a local project. Nothing is pushed by these merges. */
class ProjectMergeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun commit(git: Git, dir: File, file: String, text: String, message: String) {
        File(dir, file).writeText(text)
        git.add().addFilepattern(file).call()
        git.commit().setMessage(message).call()
    }

    @Test
    fun theProjectBranchMovesIntoMasterAndTheCheckoutEndsOnMaster() {
        val dir = tmp.newFolder("ff")
        Git.init().setDirectory(dir).call().use { git ->
            commit(git, dir, "a.txt", "a\n", "first")
            git.checkout().setCreateBranch(true).setName("opencode/ff").call()
            commit(git, dir, "b.txt", "b\n", "made on the project branch")
        }
        val out = ProjectMerge.intoMaster(dir, null, "ff")
        assertEquals(ProjectMerge.Status.MERGED, out.status)
        Git.open(dir).use { git ->
            assertEquals("master", git.repository.branch)
            assertTrue("the branch's file reaches master", File(dir, "b.txt").isFile)
        }
    }

    @Test
    fun divergedHistoriesMergeCleanly() {
        val dir = tmp.newFolder("div")
        Git.init().setDirectory(dir).call().use { git ->
            commit(git, dir, "a.txt", "a\n", "first")
            git.checkout().setCreateBranch(true).setName("opencode/div").call()
            commit(git, dir, "b.txt", "b\n", "on the branch")
            git.checkout().setName("master").call()
            commit(git, dir, "c.txt", "c\n", "on master")
            git.checkout().setName("opencode/div").call()
        }
        assertEquals(ProjectMerge.Status.MERGED, ProjectMerge.intoMaster(dir, null, "div").status)
        Git.open(dir).use { git ->
            assertEquals("master", git.repository.branch)
            assertTrue(File(dir, "b.txt").isFile)
            assertTrue(File(dir, "c.txt").isFile)
            assertFalse(File(dir, ".git/MERGE_HEAD").exists())
        }
    }

    @Test
    fun aConflictIsUndoneAndMasterKeepsItsOwnText() {
        val dir = tmp.newFolder("conflict")
        Git.init().setDirectory(dir).call().use { git ->
            commit(git, dir, "a.txt", "start\n", "first")
            git.checkout().setCreateBranch(true).setName("opencode/conflict").call()
            commit(git, dir, "a.txt", "from the branch\n", "branch edit")
            git.checkout().setName("master").call()
            commit(git, dir, "a.txt", "from master\n", "master edit")
            git.checkout().setName("opencode/conflict").call()
        }
        val out = ProjectMerge.intoMaster(dir, null, "conflict")
        assertEquals(ProjectMerge.Status.CONFLICT, out.status)
        Git.open(dir).use { git ->
            assertEquals("master", git.repository.branch)
            assertEquals("from master\n", File(dir, "a.txt").readText())
            assertFalse(File(dir, ".git/MERGE_HEAD").exists())
            assertTrue(git.status().call().isClean)
        }
    }

    @Test
    fun masterAlreadyHoldingEverythingIsUpToDate() {
        val dir = tmp.newFolder("same")
        Git.init().setDirectory(dir).call().use { git -> commit(git, dir, "a.txt", "a\n", "first") }
        assertEquals(ProjectMerge.Status.UP_TO_DATE, ProjectMerge.intoMaster(dir, null, "same").status)
    }

    @Test
    fun aRepositoryWithoutMasterIsRefused() {
        val dir = tmp.newFolder("nomaster")
        Git.init().setDirectory(dir).call().use { git ->
            commit(git, dir, "a.txt", "a\n", "first")
            git.branchRename().setNewName("main").call()
        }
        assertEquals(ProjectMerge.Status.NO_MASTER, ProjectMerge.intoMaster(dir, null, "nomaster").status)
    }

    @Test
    fun aWorktreeWorkIsSavedAndMergedIntoMaster() {
        assumeTrue("needs the git command", gitInstalled())
        val dir = tmp.newFolder("wt")
        Git.init().setDirectory(dir).call().use { git -> commit(git, dir, "a.txt", "a\n", "first") }
        val worktree = File(tmp.root, "wt-linked")
        cli(dir, "worktree", "add", "--detach", worktree.absolutePath)
        File(worktree, "from-worktree.txt").writeText("saved by the merge\n")
        val out = ProjectMerge.intoMaster(dir, worktree, "wt")
        assertEquals(ProjectMerge.Status.MERGED, out.status)
        Git.open(dir).use { git ->
            assertEquals("master", git.repository.branch)
            assertEquals("saved by the merge\n", File(dir, "from-worktree.txt").readText())
        }
    }

    private fun gitInstalled(): Boolean = runCatching {
        ProcessBuilder("git", "--version").redirectErrorStream(true).start().waitFor() == 0
    }.getOrDefault(false)

    private fun cli(cwd: File, vararg args: String) {
        val p = ProcessBuilder(listOf("git") + args).directory(cwd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertEquals(out, 0, p.waitFor())
    }
}
