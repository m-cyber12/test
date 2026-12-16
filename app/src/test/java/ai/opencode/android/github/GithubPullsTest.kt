package ai.opencode.android.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pull request reader for the worktree sheet: URL shape, the fields it keeps, and the states it reports. */
class GithubPullsTest {

    @Test
    fun listUrlIsTheRepositoryPullsOfAnyStateNewestFirst() {
        assertEquals(
            "https://api.example/repos/example-owner/example-repo/pulls?state=all&sort=updated&direction=desc&per_page=30",
            GithubPulls.listUrl("https://api.example/", "example-owner/example-repo"),
        )
    }

    @Test
    fun parseKeepsNumberTitleBranchStateAndLink() {
        val json = """
            [
              {"number": 7, "title": "Add sheet", "state": "open", "merged_at": null,
               "html_url": "https://github.example/o/r/pull/7", "head": {"ref": "feature-a"}},
              {"number": 6, "title": "Old fix", "state": "closed", "merged_at": "2026-12-01T10:00:00Z",
               "html_url": "https://github.example/o/r/pull/6", "head": {"ref": "fix-b"}},
              {"number": 5, "title": "Dropped", "state": "closed", "merged_at": null,
               "html_url": "https://github.example/o/r/pull/5", "head": {}}
            ]
        """.trimIndent()
        val prs = GithubPulls.parse(json)
        assertEquals(3, prs.size)
        assertEquals(PullRequest(7, "Add sheet", "feature-a", "open", false, "https://github.example/o/r/pull/7"), prs[0])
        assertTrue(prs[1].merged)
        assertEquals("fix-b", prs[1].head)
        assertFalse(prs[2].merged)
        assertEquals("", prs[2].head)
    }

    @Test
    fun parseOfAnEmptyListIsEmpty() {
        assertEquals(emptyList<PullRequest>(), GithubPulls.parse("[]"))
    }
}
