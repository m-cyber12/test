package ai.opencode.android.projects

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pure parts of the start list: numbering and parsing. The git reads are covered by the device check. */
class WorktreeSourcesTest {
    private fun c(id: String, merge: Boolean = false) = ProjectGit.Commit(id, "s-$id", merge)

    @Test
    fun promptsCountFromTheOldestPromptCommitAndSkipMerges() {
        // Newest first, as git log shows them: a, a merge, b, c. The oldest prompt is c.
        val numbered = WorktreeSources.numberPrompts(listOf(c("a"), c("m", merge = true), c("b"), c("c")))
        assertEquals(listOf(3, null, 2, 1), numbered.map { it.prompt })
    }

    @Test
    fun parseReadsIdParentsAndSubjectAndSkipsTheInitialCommit() {
        val text = "a1\u001f\u001fone\n" +
            "b2\u001fa1 x9\u001ftwo\n" +
            "c3\u001f\u001f${ProjectGit.INITIAL_MESSAGE}\n"
        val parsed = WorktreeSources.parse(text)
        assertEquals(listOf("a1", "b2"), parsed.map { it.id })
        assertEquals(listOf(false, true), parsed.map { it.merge })
        assertEquals(listOf("one", "two"), parsed.map { it.subject })
    }
}
