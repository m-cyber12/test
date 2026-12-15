package ai.opencode.android.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitTrustTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun newFolderIsWrittenOnceAndOldEntriesStay() {
        val home = File(tmp.root, "home")
        val a = File(tmp.root, "mobile-1").apply { mkdirs() }
        val b = File(tmp.root, "mobile-2").apply { mkdirs() }
        assertTrue(GitTrust.trust(home, a))
        assertTrue(GitTrust.trust(home, a))   // again: no duplicate
        assertTrue(GitTrust.trust(home, b))   // later project: still added, no restart needed
        val text = File(home, ".gitconfig").readText()
        assertEquals(1, Regex("directory = ${Regex.escape(a.canonicalPath)}\\n").findAll(text).count())
        assertTrue(text.contains("directory = ${b.canonicalPath}"))
    }

    @Test
    fun aProjectsTrustListCoversItsFolderAndItsDotGit() {
        // 2026-12-15: remove runs git from inside .git, so the list names that folder too.
        val dir = File(tmp.root, "mobile-45").apply { mkdirs() }
        val entries = GitTrust.entriesFor(dir)
        assertTrue(entries.contains(dir.absolutePath))
        assertTrue(entries.contains(File(dir, ".git").absolutePath))
    }

    @Test
    fun pathsThatCannotBeWrittenSafelyAreSkipped() {
        val home = File(tmp.root, "home")
        assertFalse(GitTrust.trust(home, File("/storage/emulated/0/a\"b")))
        assertFalse(File(home, ".gitconfig").exists())
    }
}
