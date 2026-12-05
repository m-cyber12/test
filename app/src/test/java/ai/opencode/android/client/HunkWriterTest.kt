package ai.opencode.android.client

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HunkWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val patch = listOf(
        "--- a/notes.txt",
        "+++ b/notes.txt",
        "@@ -1,3 +1,3 @@",
        " one",
        "-two",
        "+TWO",
        " three",
        "",
    ).joinToString("\n")

    private fun project(text: String): File {
        val root = tmp.newFolder("project")
        File(root, "notes.txt").writeText(text, Charsets.UTF_8)
        return root
    }

    @Test
    fun `an accepted hunk is written and the previous text is backed up`() {
        val root = project("one\ntwo\nthree\n")
        val backups = File(tmp.root, "backups")
        val outcome = HunkWriter.applyAccepted(root, "notes.txt", patch, setOf(0), backups)
        assertTrue(outcome is HunkWriter.Outcome.Written)
        assertEquals("one\nTWO\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        val backup = (outcome as HunkWriter.Outcome.Written).backup
        assertNotNull(backup)
        assertEquals("one\ntwo\nthree\n", backup!!.readText(Charsets.UTF_8))
        assertFalse(File(root, "notes.txt.arena-hunk-tmp").exists())
    }

    @Test
    fun `a conflict writes nothing and makes no backup`() {
        val root = project("one\n2\nthree\n")
        val backups = File(tmp.root, "backups")
        val outcome = HunkWriter.applyAccepted(root, "notes.txt", patch, setOf(0), backups)
        assertTrue(outcome is HunkWriter.Outcome.Conflict)
        assertEquals("one\n2\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertFalse(backups.exists())
    }

    @Test
    fun `a change with no file name is refused and writes nothing`() {
        val root = project("one\ntwo\nthree\n")
        val backups = File(tmp.root, "backups")
        val reverted = HunkWriter.revertRejected(root, "", patch, setOf(0), backups)
        assertTrue(reverted is HunkWriter.Outcome.Refused)
        assertEquals("one\ntwo\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        val undone = HunkWriter.undo(root, "", File(tmp.root, "missing"), "x")
        assertTrue(undone is HunkWriter.Outcome.Refused)
        assertFalse(backups.exists() && backups.listFiles().orEmpty().isNotEmpty())
    }

    @Test
    fun `a path that leaves the project is refused`() {
        val root = project("one\ntwo\nthree\n")
        val outcome = HunkWriter.applyAccepted(root, "../escape.txt", patch, setOf(0), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Refused)
        assertFalse(File(tmp.root, "escape.txt").exists())
    }

    @Test
    fun `an absolute path is refused`() {
        val root = project("one\ntwo\nthree\n")
        val outcome = HunkWriter.applyAccepted(root, "/etc/hosts", patch, setOf(0), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Refused)
    }

    @Test
    fun `accepting nothing is refused`() {
        val root = project("one\ntwo\nthree\n")
        val outcome = HunkWriter.applyAccepted(root, "notes.txt", patch, emptySet(), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Refused)
        assertEquals("one\ntwo\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `restore puts the backup back`() {
        val root = project("one\ntwo\nthree\n")
        val backups = File(tmp.root, "backups")
        val written = HunkWriter.applyAccepted(root, "notes.txt", patch, setOf(0), backups)
            as HunkWriter.Outcome.Written
        val restored = HunkWriter.undo(root, "notes.txt", written.backup!!, written.text)
        assertTrue(restored is HunkWriter.Outcome.Written)
        assertEquals("one\ntwo\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `reverting a rejected hunk restores its old text and keeps a backup of the new text`() {
        val root = project("one\nTWO\nthree\n")
        val backups = File(tmp.root, "backups")
        val outcome = HunkWriter.revertRejected(root, "notes.txt", patch, setOf(0), backups)
        assertTrue(outcome is HunkWriter.Outcome.Written)
        assertEquals("one\ntwo\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertEquals("one\nTWO\nthree\n", (outcome as HunkWriter.Outcome.Written).backup!!.readText(Charsets.UTF_8))
    }

    @Test
    fun `reverting when the file has changed since the agent edit is a conflict`() {
        val root = project("one\nTWO-EDITED\nthree\n")
        val outcome = HunkWriter.revertRejected(root, "notes.txt", patch, setOf(0), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Conflict)
        assertEquals("one\nTWO-EDITED\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `undo puts back the text from before the revert`() {
        val root = project("one\nTWO\nthree\n")
        val backups = File(tmp.root, "backups")
        val reverted = HunkWriter.revertRejected(root, "notes.txt", patch, setOf(0), backups)
            as HunkWriter.Outcome.Written
        val undone = HunkWriter.undo(root, "notes.txt", reverted.backup!!, reverted.text)
        assertTrue(undone is HunkWriter.Outcome.Written)
        assertEquals("one\nTWO\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `undo refuses to overwrite a file that changed after the revert`() {
        val root = project("one\nTWO\nthree\n")
        val backups = File(tmp.root, "backups")
        val reverted = HunkWriter.revertRejected(root, "notes.txt", patch, setOf(0), backups)
            as HunkWriter.Outcome.Written
        File(root, "notes.txt").writeText("edited by the user\n", Charsets.UTF_8)
        val undone = HunkWriter.undo(root, "notes.txt", reverted.backup!!, reverted.text)
        assertTrue(undone is HunkWriter.Outcome.Conflict)
        assertEquals("edited by the user\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `reverting a file the agent created is refused`() {
        val root = tmp.newFolder("created-project")
        File(root, "new.txt").writeText("hello\nworld\n", Charsets.UTF_8)
        val created = "--- /dev/null\n+++ b/new.txt\n@@ -0,0 +1,2 @@\n+hello\n+world\n"
        val outcome = HunkWriter.revertRejected(root, "new.txt", created, setOf(0), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Refused)
        assertEquals("hello\nworld\n", File(root, "new.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `an absolute path inside the project is accepted`() {
        val root = project("one\ntwo\nthree\n")
        val absolute = File(root, "notes.txt").absolutePath
        val outcome = HunkWriter.applyAccepted(root, absolute, patch, setOf(0), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Written)
        assertEquals("one\nTWO\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `a new file is created when the patch adds it`() {
        val root = tmp.newFolder("empty-project")
        val created = "--- /dev/null\n+++ b/new.txt\n@@ -0,0 +1,2 @@\n+hello\n+world\n"
        val outcome = HunkWriter.applyAccepted(root, "new.txt", created, setOf(0), File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Written)
        assertNull((outcome as HunkWriter.Outcome.Written).backup)
        assertEquals("hello\nworld\n", File(root, "new.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `reject then keep puts the agent edit back exactly`() {
        val agent = "one\nTWO\nthree\n"
        val root = project(agent)
        val backups = File(tmp.root, "backups")
        val (rejectOutcome, afterReject) = HunkWriter.toggle(root, "notes.txt", patch, null, 0, true, backups)
        assertTrue(rejectOutcome is HunkWriter.Outcome.Written)
        assertEquals("one\ntwo\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertEquals(setOf(0), afterReject!!.rejected)
        val (keepOutcome, afterKeep) = HunkWriter.toggle(root, "notes.txt", patch, afterReject, 0, false, backups)
        assertTrue(keepOutcome is HunkWriter.Outcome.Written)
        assertEquals(agent, File(root, "notes.txt").readText(Charsets.UTF_8))
        assertTrue(afterKeep!!.rejected.isEmpty())
    }

    @Test
    fun `each toggle keeps a backup of the text it replaced`() {
        val root = project("one\nTWO\nthree\n")
        val backups = File(tmp.root, "backups")
        HunkWriter.toggle(root, "notes.txt", patch, null, 0, true, backups)
        assertTrue(backups.listFiles().orEmpty().any { it.readText(Charsets.UTF_8) == "one\nTWO\nthree\n" })
    }

    @Test
    fun `a toggle does not overwrite an edit made since the last change`() {
        val root = project("one\nTWO\nthree\n")
        val backups = File(tmp.root, "backups")
        val (_, state) = HunkWriter.toggle(root, "notes.txt", patch, null, 0, true, backups)
        File(root, "notes.txt").writeText("one\nedited by hand\nthree\n", Charsets.UTF_8)
        val (outcome, unchanged) = HunkWriter.toggle(root, "notes.txt", patch, state, 0, false, backups)
        assertTrue(outcome is HunkWriter.Outcome.Conflict)
        assertEquals("one\nedited by hand\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertEquals(state, unchanged)
    }

    @Test
    fun `the first reject refuses when the file is not the agent edit`() {
        val root = project("one\nsomething else\nthree\n")
        val (outcome, state) = HunkWriter.toggle(root, "notes.txt", patch, null, 0, true, File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Conflict)
        assertNull(state)
        assertEquals("one\nsomething else\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `a new file is refused by the toggle too`() {
        val root = project("hello\nworld\n")
        val created = listOf("--- /dev/null", "+++ b/new.txt", "@@ -0,0 +1,2 @@", "+hello", "+world", "").joinToString("\n")
        val (outcome, _) = HunkWriter.toggle(root, "new.txt", created, null, 0, true, File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Refused)
    }

    @Test
    fun `a created file without a file header is refused by the toggle too`() {
        val root = project("hello\nworld\n")
        val created = "+++ b/new.txt\n@@ -0,0 +1,2 @@\n+hello\n+world\n"
        val (outcome, _) = HunkWriter.toggle(root, "new.txt", created, null, 0, true, File(tmp.root, "b"))
        assertTrue(outcome is HunkWriter.Outcome.Refused)
    }

    @Test
    fun `a file with no final newline shows the added lines and rejecting them restores the one line`() {
        val printLine = "print(\"Hello, World!\")"
        val after = printLine + "\n\n# comment\nprint(greet())"
        val root = project(after)
        val backups = File(tmp.root, "backups")
        val edit = listOf(
            "--- a/notes.txt",
            "+++ b/notes.txt",
            "@@ -1,1 +1,4 @@",
            "-$printLine",
            "\\ No newline at end of file",
            "+$printLine",
            "+",
            "+# comment",
            "+print(greet())",
            "\\ No newline at end of file",
            "",
        ).joinToString("\n")
        val (outcome, state) = HunkWriter.toggle(root, "notes.txt", edit, null, 0, true, backups)
        assertTrue(outcome is HunkWriter.Outcome.Written)
        assertEquals(printLine, File(root, "notes.txt").readText(Charsets.UTF_8))
        val (back, _) = HunkWriter.toggle(root, "notes.txt", edit, state, 0, false, backups)
        assertTrue(back is HunkWriter.Outcome.Written)
        assertEquals(after, File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun `an earlier edit is rejected while a later edit to the same file stays`() {
        val root = project("a\nB\nc\nD\ne\n")
        val backups = File(tmp.root, "backups")
        val first = listOf(
            "--- a/notes.txt",
            "+++ b/notes.txt",
            "@@ -1,5 +1,5 @@",
            " a",
            "-b",
            "+B",
            " c",
            " d",
            " e",
            "",
        ).joinToString("\n")
        val second = listOf(
            "--- a/notes.txt",
            "+++ b/notes.txt",
            "@@ -3,3 +3,3 @@",
            " c",
            "-d",
            "+D",
            " e",
            "",
        ).joinToString("\n")
        val (outcome, state) = HunkWriter.toggle(root, "notes.txt", first, null, 0, true, backups, listOf(second))
        assertTrue(outcome is HunkWriter.Outcome.Written)
        assertEquals("a\nb\nc\nD\ne\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertEquals(setOf(0), state!!.rejected)
    }
}
