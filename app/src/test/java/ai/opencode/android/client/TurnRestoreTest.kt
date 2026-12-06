package ai.opencode.android.client

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 2026-12-07 (timeline restore, app side): the files a restore writes, planned from the recorded edits and checked
 * against the file as it is. Each case builds its patches with [LineReview], the same way the app builds the review.
 */
class TurnRestoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun patchOf(path: String, before: String, after: String): String {
        val model = LineReview.build(before, after)!!
        return HunkReview.render(model.patch, (0 until model.patch.hunks.size).toSet())
    }

    private fun change(id: String, file: String, patch: String, partID: String = id) = WorkLog.Change(
        partId = partID,
        file = file,
        tool = "edit",
        status = "completed",
        additions = 1,
        deletions = 1,
        patch = patch,
        atMs = 0L,
    )

    private fun project(name: String, text: String?): File {
        val root = tmp.newFolder(name)
        if (text != null) File(root, "notes.txt").writeText(text, Charsets.UTF_8)
        return root
    }

    @Test
    fun undoing_only_the_newer_prompt_keeps_the_older_edit() {
        // Prompt 1 changed two -> TWO; prompt 2 changed three -> THREE. The file holds both.
        val root = project("p1", "one\nTWO\nTHREE\n")
        val second = patchOf("notes.txt", "one\nTWO\nthree\n", "one\nTWO\nTHREE\n")
        val steps = TurnRestore.plan(root, listOf(change("b", "notes.txt", second)))
        val applied = TurnRestore.apply(root, steps, File(tmp.root, "bak1"))
        assertEquals("one\nTWO\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertTrue(applied.problems.isEmpty())
        // Return to latest puts the newer edit back.
        assertTrue(TurnRestore.reapply(root, applied.records, File(tmp.root, "bak1")).isEmpty())
        assertEquals("one\nTWO\nTHREE\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun undoing_every_prompt_gives_back_the_text_before_the_first_edit() {
        val root = project("p2", "one\nTWO\nTHREE\n")
        val first = patchOf("notes.txt", "one\ntwo\nthree\n", "one\nTWO\nthree\n")
        val second = patchOf("notes.txt", "one\nTWO\nthree\n", "one\nTWO\nTHREE\n")
        val steps = TurnRestore.plan(root, listOf(change("a", "notes.txt", first), change("b", "notes.txt", second)))
        TurnRestore.apply(root, steps, File(tmp.root, "bak2"))
        assertEquals("one\ntwo\nthree\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun a_file_created_by_the_undone_edit_is_removed_and_comes_back_on_return() {
        val root = project("p3", "hello\n")
        val create = patchOf("notes.txt", "", "hello\n")
        val steps = TurnRestore.plan(root, listOf(change("a", "notes.txt", create)))
        val applied = TurnRestore.apply(root, steps, File(tmp.root, "bak3"))
        assertFalse(File(root, "notes.txt").exists())
        TurnRestore.reapply(root, applied.records, File(tmp.root, "bak3"))
        assertEquals("hello\n", File(root, "notes.txt").readText(Charsets.UTF_8))
    }

    @Test
    fun a_file_changed_after_the_plan_is_not_written() {
        val root = project("p4", "one\nTWO\nTHREE\n")
        val second = patchOf("notes.txt", "one\nTWO\nthree\n", "one\nTWO\nTHREE\n")
        val steps = TurnRestore.plan(root, listOf(change("b", "notes.txt", second)))
        File(root, "notes.txt").writeText("someone else\n", Charsets.UTF_8)
        val applied = TurnRestore.apply(root, steps, File(tmp.root, "bak4"))
        assertEquals("someone else\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertTrue(applied.records.isEmpty())
        assertEquals(1, applied.problems.size)
    }

    @Test
    fun a_file_a_shell_command_changed_is_reported_not_guessed() {
        val root = project("p5", "one\nTWO\nTHREE\n")
        val second = patchOf("notes.txt", "one\nTWO\nthree\n", "one\nTWO\nTHREE\n")
        val shell = change("srv:b", "notes.txt", second, partID = "srv:b")
        val steps = TurnRestore.plan(root, listOf(shell))
        val applied = TurnRestore.apply(root, steps, File(tmp.root, "bak5"))
        assertEquals("one\nTWO\nTHREE\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        assertEquals(1, applied.problems.size)
    }

    @Test
    fun the_records_survive_a_restart_and_put_the_latest_text_back() {
        val root = project("p6", "one\nTWO\nTHREE\n")
        val second = patchOf("notes.txt", "one\nTWO\nthree\n", "one\nTWO\nTHREE\n")
        val backups = File(tmp.root, "bak6")
        val dir = File(tmp.root, "records")
        val applied = TurnRestore.apply(root, TurnRestore.plan(root, listOf(change("b", "notes.txt", second))), backups)
        val all = applied.records + TurnRestore.Record("created.txt", "kept\n", null) + TurnRestore.Record("new.txt", null, "x\n")
        TurnRestore.save(dir, "ses_1/x", all)
        val loaded = TurnRestore.load(dir, "ses_1/x")
        assertEquals(all, loaded)
        assertTrue(TurnRestore.reapply(root, loaded.filter { it.file == "notes.txt" }, backups).isEmpty())
        assertEquals("one\nTWO\nTHREE\n", File(root, "notes.txt").readText(Charsets.UTF_8))
        TurnRestore.clear(dir, "ses_1/x")
        assertTrue(TurnRestore.load(dir, "ses_1/x").isEmpty())
    }
}
