package ai.opencode.android.github

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The writer for the Remote tab: URL shapes, request bodies, and the reading of GitHub's answers. */
class GithubWriteTest {

    private val api = "https://api.example/"
    private val repo = "example-owner/example-repo"

    @Test
    fun theRefAndPullUrlsSitTheRepoPath() {
        assertEquals("https://api.example/repos/example-owner/example-repo/git/refs", GithubWrite.refsUrl(api, repo))
        assertEquals("https://api.example/repos/example-owner/example-repo/pulls", GithubWrite.pullsUrl(api, repo))
    }

    @Test
    fun aBranchBodyNamesTheFullRefAndItsCommit() {
        val body = JSONObject(GithubWrite.branchBody("feature/add-sheet", "abc123"))
        assertEquals("refs/heads/feature/add-sheet", body.getString("ref"))
        assertEquals("abc123", body.getString("sha"))
    }

    @Test
    fun aPullBodyCarriesTitleHeadAndBase() {
        val body = JSONObject(GithubWrite.pullBody("Add sheet", "feature/add-sheet", "main"))
        assertEquals("Add sheet", body.getString("title"))
        assertEquals("feature/add-sheet", body.getString("head"))
        assertEquals("main", body.getString("base"))
    }

    @Test
    fun aCreatedPullKeepsItsNumberAndPage() {
        val pull = GithubWrite.parsePull("""{"number":7,"html_url":"https://github.com/example-owner/example-repo/pull/7"}""")
        assertEquals(7, pull.number)
        assertEquals("https://github.com/example-owner/example-repo/pull/7", pull.url)
    }

    @Test
    fun aRefusalGivesGitHubsOwnSentence() {
        assertEquals("Reference already exists", GithubWrite.message("""{"message":"Reference already exists"}"""))
        assertEquals("", GithubWrite.message("not json"))
    }
}
