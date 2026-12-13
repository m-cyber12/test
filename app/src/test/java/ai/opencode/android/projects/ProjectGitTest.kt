package ai.opencode.android.projects

import java.io.File
import org.eclipse.jgit.api.Git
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
        assertFalse(ProjectGit.hasCommits(dir))
        assertTrue(ProjectGit.ensureInitialCommit(dir))
        assertTrue(ProjectGit.hasCommits(dir))
        assertFalse("a second call must not commit again", ProjectGit.ensureInitialCommit(dir))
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
        assertFalse(ProjectGit.ensureInitialCommit(dir))
        assertFalse(ProjectGit.hasCommits(dir))
    }

    @Test
    fun aFolderThatIsNotARepositoryIsNotCommittedTo() {
        val dir = tmp.newFolder("plain")
        assertFalse(ProjectGit.ensureInitialCommit(dir))
    }
}
