package ai.opencode.android.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2026-12-16 (owner): the app no longer writes its GitHub rules into the project's AGENTS.md - they are in the system
 * prompt (the environment brief). [GithubWorkspaceNotes.retire] removes the block an earlier build wrote, and must never
 * touch the user's own text.
 */
class GithubWorkspaceNotesTest {

    private fun tmp(name: String = "proj"): File {
        val dir = createTempDir(name)
        dir.deleteOnExit()
        return dir
    }

    private fun withBlock(body: String): String =
        body + "\n" + GithubWorkspaceNotes.BEGIN + "\n## GitHub workspace rules\nold rules\n" + GithubWorkspaceNotes.END + "\n"

    @Test
    fun appOnlyFileIsDeleted() {
        val dir = tmp()
        val file = File(dir, "AGENTS.md")
        file.writeText(GithubWorkspaceNotes.APP_HEADER + "\n\n" + withBlock(""))
        assertTrue(GithubWorkspaceNotes.retire(dir))
        assertFalse("a file the app alone wrote goes away", file.exists())
    }

    @Test
    fun userTextSurvivesByteForByte() {
        val dir = tmp()
        val file = File(dir, "AGENTS.md")
        file.writeText("# Real project conventions\n\nDo the thing.\n\n" + withBlock(""))
        assertTrue(GithubWorkspaceNotes.retire(dir))
        assertEquals("# Real project conventions\n\nDo the thing.\n", file.readText())
    }

    @Test
    fun aFileWithoutTheBlockIsLeftAlone() {
        val dir = tmp()
        val file = File(dir, "AGENTS.md")
        file.writeText("# Mine\n\nkeep\n")
        assertFalse(GithubWorkspaceNotes.retire(dir))
        assertEquals("# Mine\n\nkeep\n", file.readText())
    }

    @Test
    fun missingFileAndMissingFolderAreQuietNoOps() {
        assertFalse(GithubWorkspaceNotes.retire(tmp()))
        assertFalse(GithubWorkspaceNotes.retire(File(tmp(), "not-here")))
    }
}
