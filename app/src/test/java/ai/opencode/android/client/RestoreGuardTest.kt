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
}
