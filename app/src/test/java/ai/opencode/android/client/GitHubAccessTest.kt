package ai.opencode.android.client

import ai.opencode.android.workflow.WorkflowAgents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-01 (owner, item 6): the GitHub access block is sent with the prompt and never shown in the chat. */
class GitHubAccessTest {

    @Test
    fun theChatViewShowsOnlyTheUsersWords() {
        val sent = GitHubAccess.withAccess("fix the build")
        assertTrue(sent.startsWith(GitHubAccess.OPEN))
        assertEquals("fix the build", WorkflowAgents.stripBlocks(sent))
    }

    @Test
    fun theBlockIsNotDoubled() {
        val once = GitHubAccess.withAccess("open a pull request")
        assertEquals(once, GitHubAccess.withAccess(once))
    }
}
