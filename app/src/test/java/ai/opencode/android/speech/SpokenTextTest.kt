package ai.opencode.android.speech

import ai.opencode.android.client.Transcript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTextTest {

    private fun part(type: String, text: String = "", synthetic: Boolean = false) = Transcript.Part(
        id = "p-$type-${text.hashCode()}", messageID = "m", sessionID = "s", type = type, text = text,
        tool = "", callID = "", status = "", input = "", output = "", title = "", synthetic = synthetic,
    )

    @Test
    fun `reasoning and tool calls are never spoken`() {
        val parts = listOf(
            part("reasoning", "I should check the file first."),
            part("tool", "bash ls -la"),
            part("text", "The project has three modules."),
        )
        assertEquals("The project has three modules.", SpokenText.fromParts(parts))
    }

    @Test
    fun `synthetic text is not spoken`() {
        val parts = listOf(part("text", "Workflow rules for the agent.", synthetic = true), part("text", "Done."))
        assertEquals("Done.", SpokenText.fromParts(parts))
    }

    @Test
    fun `markdown marks are removed and links keep their label`() {
        val spoken = SpokenText.plain("## Title\n**Bold** and _soft_ with a [docs page](https://example.com).")
        assertEquals("Title Bold and soft with a docs page.", spoken)
    }

    @Test
    fun `fenced code is skipped and the explanation is kept`() {
        val spoken = SpokenText.plain("Run this:\n```kotlin\nval x = 1\n```\nThen check the result.")
        assertFalse(spoken.contains("val x"))
        assertTrue(spoken.startsWith("Run this:"))
        assertTrue(spoken.endsWith("Then check the result."))
    }

    @Test
    fun `blank text speaks nothing`() {
        assertEquals("", SpokenText.fromParts(listOf(part("text", "   "))))
    }

    @Test
    fun `voice names are unique for many voices`() {
        val names = (0 until 30).map { VoiceNames.nameFor(it) }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `each voice gets its own sample sentence`() {
        val sentences = (0 until 12).map { VoiceNames.sentenceFor(VoiceNames.nameFor(it)) }
        assertEquals(sentences.size, sentences.toSet().size)
        assertNotEquals(VoiceNames.sentenceFor("Amber"), VoiceNames.sentenceFor("Nova"))
        assertTrue(VoiceNames.sentenceFor("Amber").contains("Amber"))
    }
}
