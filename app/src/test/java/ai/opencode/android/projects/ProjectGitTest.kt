package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 2026-12-13: the first commit that worktrees start from (owner: "A, and old projects too"). */
class ProjectGitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun freshRepo(name: String): File {
        val dir = tmp.newFolder(name)
        Git.init().setDirectory(dir).call().use { }
        return dir
    }

    @Test
    fun aFreshRepositoryGetsItsFirstCommitOnce() {
        val dir = freshRepo("fresh")
        assertFalse(ProjectGit.hasCommits(dir).getOrThrow())
        assertTrue(ProjectGit.ensureInitialCommit(dir).getOrThrow())
        assertTrue(ProjectGit.hasCommits(dir).getOrThrow())
        assertFalse("a second call must not commit again", ProjectGit.ensureInitialCommit(dir).getOrThrow())
    }

    @Test
    fun refsListTheBranchesAndNewestCommitsForTheStartList() {
        val dir = freshRepo("refs")
        assertTrue(ProjectGit.refs(dir).getOrThrow().commits.isEmpty())
        ProjectGit.ensureInitialCommit(dir)
        val refs = ProjectGit.refs(dir).getOrThrow()
        assertTrue(refs.branches.isNotEmpty())
        assertEquals(1, refs.commits.size)
        assertEquals(40, refs.commits.single().id.length)
        assertEquals(refs.commits, refs.commitsByBranch.getValue(refs.branches.first()))
    }

    @Test
    fun theUsersFilesStayUntracked() {
        val dir = freshRepo("files")
        File(dir, "notes.txt").writeText("mine")
        ProjectGit.ensureInitialCommit(dir)
        Git.open(dir).use { git ->
            assertTrue(git.status().call().untracked.contains("notes.txt"))
        }
    }

    @Test
    fun aRepositoryWithARemoteIsLeftAlone() {
        val dir = freshRepo("remote")
        Git.open(dir).use { git ->
            git.repository.config.setString("remote", "origin", "url", "https://example.invalid/repo.git")
            git.repository.config.save()
        }
        assertFalse(ProjectGit.ensureInitialCommit(dir).getOrThrow())
        assertFalse(ProjectGit.hasCommits(dir).getOrThrow())
    }

    @Test
    fun aFolderThatIsNotARepositoryIsNotCommittedTo() {
        val dir = tmp.newFolder("plain")
        assertTrue("a folder that is not a repository reports why, not a commit", ProjectGit.ensureInitialCommit(dir).isFailure)
    }
}
