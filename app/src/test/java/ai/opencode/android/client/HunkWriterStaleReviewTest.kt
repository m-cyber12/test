package ai.opencode.android.client

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * REV-02 F1 (docs/progress/REV-AUDIT-2026-12-04.md, plan docs/progress/REV-F1-PLAN.md): Reject on an earlier edit after a
 * later edit landed above it. The reproduction is `docs/progress/rev-audit/Stale.kt.txt`.
 *
 * With the earlier edit's text stored when the edit was first seen, Reject does not rebuild that text from the file. The
 * hunk is found by its own lines, and the later edit stays. (Not run locally: no JDK in this sandbox; CI runs it.)
 */
class HunkWriterStaleReviewTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val original = (1..12).map { "line $it" }.joinToString("\n") + "\n"

    // The agent's edit E1: line 2 changes.
    private val patchE1 = listOf(
        "--- a/f.txt",
        "+++ b/f.txt",
        "@@ -1,5 +1,5 @@",
        " line 1",
        "-line 2",
        "+EDITED-1",
        " line 3",
        " line 4",
        " line 5",
        "",
    ).joinToString("\n")

    private val afterE1 = original.replace("line 2\n", "EDITED-1\n")

    // The later edit E2 inserts three lines at the top of the file.
    private val afterE2 = "NEW-A\nNEW-B\nNEW-C\n" + afterE1

    @Test
    fun rejectWorksAfterALaterEditAboveWhenTheEarlierTextWasStored() {
        val root = tmp.newFolder("project")
        File(root, "f.txt").writeText(afterE2, Charsets.UTF_8)
        val stored = HunkWriter.ReviewState(before = original, after = afterE1, rejected = emptySet())

        val (outcome, next) = HunkWriter.toggle(
            root, "f.txt", patchE1, stored, 0, true, File(tmp.root, "backups"),
        )

        assertTrue("expected Written, got $outcome", outcome is HunkWriter.Outcome.Written)
        assertEquals("NEW-A\nNEW-B\nNEW-C\n" + original, File(root, "f.txt").readText(Charsets.UTF_8))
        assertEquals(setOf(0), next?.rejected)
    }
}
