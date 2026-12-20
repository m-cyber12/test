package ai.opencode.android.projects

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A restored prompt moves its branch to the state before the prompt (2026-12-20, owner). */
class PromptRestoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val runner = WorktreeMerge.Runner { dir, args ->
        val pb = ProcessBuilder(listOf("git") + args).directory(dir)
        pb.environment().putAll(identity())
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        WorktreeMerge.Run(p.waitFor(), out, err)
    }

    private fun identity() = mapOf(
        "GIT_AUTHOR_NAME" to "Test", "GIT_AUTHOR_EMAIL" to "test@localhost",
        "GIT_COMMITTER_NAME" to "Test", "GIT_COMMITTER_EMAIL" to "test@localhost",
    )

    /** An empty commit made at [seconds] since the epoch, so the test controls the time each commit was made. */
    private fun commitAt(dir: File, message: String, seconds: Long): String {
        val env = identity() + mapOf("GIT_AUTHOR_DATE" to "@$seconds +0000", "GIT_COMMITTER_DATE" to "@$seconds +0000")
        val pb = ProcessBuilder("git", "commit", "-q", "--allow-empty", "-m", message).directory(dir)
        pb.environment().putAll(env)
        check(pb.start().waitFor() == 0) { "commit $message failed" }
        return head(dir)
    }

    private fun head(dir: File, rev: String = "HEAD"): String =
        runner.run(dir, listOf("rev-parse", rev)).out.trim()

    /** Three turns: one at 1000 s, one at 2000 s, one at 3000 s, on master. */
    private fun turns(): Triple<File, String, String> {
        val main = tmp.newFolder("main")
        runner.run(main, listOf("init", "-q"))
        runner.run(main, listOf("symbolic-ref", "HEAD", "refs/heads/master"))
        commitAt(main, "one", 1000)
        val two = commitAt(main, "two", 2000)
        val three = commitAt(main, "three", 3000)
        return Triple(main, two, three)
    }

    @Test
    fun aRestoreMovesTheBranchBackAndBackToLatestReturnsIt() {
        val (main, two, three) = turns()
        // The prompt "three" was sent at 2500 s: the state before it is the commit "two".
        val moved = PromptRestore.restoreTo(runner, main, "ses_a", 2_500_000L, trim = false, staged = false)
        assertEquals(two, moved)
        assertEquals(two, head(main))
        assertEquals(three, head(main, PromptRestore.backupRef("ses_a")))

        PromptRestore.back(runner, main, "ses_a")
        assertEquals(three, head(main))
        assertNull(runner.run(main, listOf("rev-parse", "--verify", "-q", PromptRestore.backupRef("ses_a"))).out.trim().ifEmpty { null })
    }

    @Test
    fun aTrimRestoreDropsTheLaterCommitsWithoutABackup() {
        val (main, two, _) = turns()
        val moved = PromptRestore.restoreTo(runner, main, "ses_b", 2_500_000L, trim = true, staged = false)
        assertEquals(two, moved)
        assertEquals(two, head(main))
        assertNull(runner.run(main, listOf("rev-parse", "--verify", "-q", PromptRestore.backupRef("ses_b"))).out.trim().ifEmpty { null })
    }

    @Test
    fun aPromptSentBeforeAnyCommitLeavesTheBranchAlone() {
        val (main, _, three) = turns()
        assertNull(PromptRestore.restoreTo(runner, main, "ses_c", 500_000L, trim = false, staged = false))
        assertEquals(three, head(main))
    }
}
