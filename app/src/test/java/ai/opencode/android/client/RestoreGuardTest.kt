package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

class RestoreGuardTest {
    private val point = 1_000L

    @Test
    fun noOtherChatMeansNoWarning() {
        assertEquals(emptyList<String>(), RestoreGuard.conflicts(point, emptyList()))
    }

    @Test
    fun aChangeBeforeThePointIsNotOverwritten() {
        val other = RestoreGuard.OtherChat("fork", listOf(RestoreGuard.Prompt(500L, changesFiles = true)))
        assertEquals(emptyList<String>(), RestoreGuard.conflicts(point, listOf(other)))
    }

    @Test
    fun aChangeAfterThePointIsNamed() {
        val other = RestoreGuard.OtherChat("fork", listOf(RestoreGuard.Prompt(1_500L, changesFiles = true)))
        assertEquals(listOf("fork"), RestoreGuard.conflicts(point, listOf(other)))
    }

    @Test
    fun aPromptExactlyAtThePointCounts() {
        val other = RestoreGuard.OtherChat("fork", listOf(RestoreGuard.Prompt(point, changesFiles = true)))
        assertEquals(listOf("fork"), RestoreGuard.conflicts(point, listOf(other)))
    }

    @Test
    fun aLaterPromptWithoutFilesIsNotAConflict() {
        val other = RestoreGuard.OtherChat("fork", listOf(RestoreGuard.Prompt(1_500L, changesFiles = false)))
        assertEquals(emptyList<String>(), RestoreGuard.conflicts(point, listOf(other)))
    }

    @Test
    fun aMultiLineTitleBecomesOneShortLine() {
        val label = RestoreGuard.label("look at file output.txt\nadd this:\n5\n6, make a text file")
        assertEquals("look at file output.txt add this: 5 6, make a text file", label)
    }

    @Test
    fun aLongTitleIsCutAndAForkSuffixIsKept() {
        val long = "look at file output.txt add this 5 6 make a text file with this content and more words here (fork #1)"
        val label = RestoreGuard.label(long, max = 40)
        assertEquals(true, label.endsWith("… (fork #1)"))
        assertEquals(true, label.length <= 40)
    }

    @Test
    fun anEmptyTitleIsUntitled() {
        assertEquals("Untitled chat", RestoreGuard.label("  \n "))
    }
}
