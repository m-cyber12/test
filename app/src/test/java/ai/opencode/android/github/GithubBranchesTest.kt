package ai.opencode.android.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/** The branch reader for the Remote tab: URL shapes, the fields it keeps, and the empty cases. */
class GithubBranchesTest {

    private val api = "https://api.example/"
    private val repo = "example-owner/example-repo"

    @Test
    fun listUrlIsOnePageOfBranches() {
        assertEquals(
            "https://api.example/repos/example-owner/example-repo/branches?per_page=100",
            GithubBranches.listUrl(api, repo),
        )
    }

    @Test
    fun compareUrlKeepsTheSlashesOfBranchNames() {
        assertEquals(
            "https://api.example/repos/example-owner/example-repo/compare/master...feature/add-sheet",
            GithubBranches.compareUrl(api, repo, "master", "feature/add-sheet"),
        )
    }

    @Test
    fun lastCommitUrlEncodesTheBranchInTheQuery() {
        assertEquals(
            "https://api.example/repos/example-owner/example-repo/commits?sha=feature%2Fadd-sheet&per_page=1",
            GithubBranches.lastCommitUrl(api, repo, "feature/add-sheet"),
        )
    }

    @Test
    fun parseBranchesKeepsNameAndCommit() {
        val json = """
            [
              {"name": "master", "commit": {"sha": "aaa1111"}, "protected": true},
              {"name": "feature/add-sheet", "commit": {"sha": "bbb2222"}, "protected": false}
            ]
        """.trimIndent()
        assertEquals(
            listOf(RemoteBranch("master", "aaa1111"), RemoteBranch("feature/add-sheet", "bbb2222")),
            GithubBranches.parseBranches(json),
        )
    }

    @Test
    fun parseDefaultBranchReadsTheRepository() {
        assertEquals("main", GithubBranches.parseDefaultBranch("""{"full_name": "a/b", "default_branch": "main"}"""))
    }

    @Test
    fun parseCompareReadsAheadAndBehind() {
        assertEquals(3 to 1, GithubBranches.parseCompare("""{"status": "diverged", "ahead_by": 3, "behind_by": 1}"""))
    }

    @Test
    fun parseLastCommitTakesTheFirstMessageLineAndTheAuthorTime() {
        val json = """
            [
              {"sha": "ccc3333",
               "commit": {
                 "message": "Add the remote tab\n\nLonger body",
                 "author": {"name": "Example Author", "date": "2026-12-20T10:00:00Z"}
               }}
            ]
        """.trimIndent()
        val commit = GithubBranches.parseLastCommit(json)
        assertEquals("ccc3333", commit?.sha)
        assertEquals("Add the remote tab", commit?.message)
        assertEquals("Example Author", commit?.author)
        assertEquals(Instant.parse("2026-12-20T10:00:00Z").epochSecond, commit?.date ?: -1L)
    }

    @Test
    fun parseLastCommitOfAnEmptyHistoryIsNull() {
        assertNull(GithubBranches.parseLastCommit("[]"))
    }

    @Test
    fun parseDateOfGarbageIsZero() {
        assertEquals(0L, GithubBranches.parseDate("not a date"))
    }
}
