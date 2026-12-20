package ai.opencode.android.projects

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pure parts of the start list: parsing and numbering. The git reads are covered by the device check. */
class WorktreeSourcesTest {
    private fun c(id: String) = ProjectGit.Commit(id, "s-$id")

    @Test
    fun promptsCountFromTheOldestPrompt() {
        // Newest first, as git log shows them. The oldest prompt is c.
        val numbered = WorktreeSources.numberPrompts(listOf(c("a"), c("b"), c("c")))
        assertEquals(listOf(3, 2, 1), numbered.map { it.prompt })
    }

    @Test
    fun parseReadsIdParentsAndSubjectAndKeepsOnlyPrompts() {
        val text = "a1\u001f\u001fone\n" +
            "b2\u001fa1\u001ftwo\n" +
            "m4\u001fb2 c3\u001fUpdate x with y (pull request #1)\n" +
            "c3\u001fb2\u001f${AutoCommit.FALLBACK_NAME}\n" +
            "d5\u001f\u001f${ProjectGit.INITIAL_MESSAGE}\n"
        val parsed = WorktreeSources.parse(text)
        assertEquals(listOf("a1", "b2"), parsed.map { it.id })
        assertEquals(listOf("one", "two"), parsed.map { it.subject })
    }

    @Test
    fun everyKeepsAnAppCommitForTheLatestFallback() {
        // A source with no prompt of its own offers its head even when the head is an app commit (2026-12-20, owner).
        val parsed = WorktreeSources.parse("c3\u001fb2\u001f${AutoCommit.FALLBACK_NAME}\n", every = true)
        assertEquals(listOf("c3"), parsed.map { it.id })
    }

    @Test
    fun appCommitsTakeNoPromptNumber() {
        // An app merge sits between the two prompts: it is left out and takes no number.
        val parsed = WorktreeSources.parse("b2\u001fa1\u001ftwo\nm3\u001fa1 b2\u001fUpdate x with y\na1\u001f\u001fone\n")
        assertEquals(listOf(2, 1), WorktreeSources.numberPrompts(parsed).map { it.prompt })
    }
}
