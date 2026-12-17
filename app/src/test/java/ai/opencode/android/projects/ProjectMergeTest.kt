package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026-12-17 (owner, option 3): the one-time move of a local project's branch into master. Nothing is pushed. */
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
        assertEquals(ProjectMerge.Status.MERGED, ProjectMerge.intoMaster(dir, "ff").status)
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
        assertEquals(ProjectMerge.Status.MERGED, ProjectMerge.intoMaster(dir, "div").status)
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
        assertEquals(ProjectMerge.Status.CONFLICT, ProjectMerge.intoMaster(dir, "conflict").status)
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
        assertEquals(ProjectMerge.Status.UP_TO_DATE, ProjectMerge.intoMaster(dir, "same").status)
    }

    @Test
    fun aRepositoryWithoutMasterIsRefused() {
        val dir = tmp.newFolder("nomaster")
        Git.init().setDirectory(dir).call().use { git ->
            commit(git, dir, "a.txt", "a\n", "first")
            git.branchRename().setNewName("main").call()
        }
        assertEquals(ProjectMerge.Status.NO_MASTER, ProjectMerge.intoMaster(dir, "nomaster").status)
    }
}
