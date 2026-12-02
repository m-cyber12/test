package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Slice 5 (2026-12-02): the per-prompt blocks for Chat and custom modes, and their removal from the chat view. */
class ModeBlocksTest {

    @Test
    fun chatPromptCarriesTheChatRulesAndStripsBackToTheUserText() {
        val sent = ModeBlocks.chat("Hello there")
        assertTrue(sent.startsWith(ModeBlocks.CHAT_OPEN))
        assertTrue(sent.contains(ModeBlocks.CHAT_NOTE))
        assertEquals("Hello there", ModeBlocks.strip(sent))
    }

    @Test
    fun resendingAChatPromptDoesNotStackTheBlock() {
        val once = ModeBlocks.chat("Again")
        assertEquals(once, ModeBlocks.chat(ModeBlocks.strip(once)))
    }

    @Test
    fun modeInstructionsAndSeniorEngineerShareOneBlock() {
        val sent = ModeBlocks.mode("Fix it", "Search first.", seniorEngineer = true)
        assertTrue(sent.startsWith(ModeBlocks.MODE_OPEN))
        assertTrue(sent.contains("Search first."))
        assertTrue(sent.contains(ModeBlocks.SENIOR_NOTE))
        assertEquals("Fix it", ModeBlocks.strip(sent))
    }

    @Test
    fun aModeWithNothingToAddSendsTheTextAlone() {
        assertEquals("Plain", ModeBlocks.mode("Plain", "   ", seniorEngineer = false))
    }

    @Test
    fun chatWrapperRemovesAModeBlockBeforeAddingItsOwn() {
        val mixed = ModeBlocks.chat(ModeBlocks.mode("Text", "Rule", seniorEngineer = false))
        assertEquals("Text", ModeBlocks.strip(mixed))
    }

    @Test
    fun textWithoutBlocksIsUnchanged() {
        assertEquals("No blocks here", ModeBlocks.strip("No blocks here"))
        assertFalse(ModeBlocks.strip("A <b>tag</b>").contains(ModeBlocks.CHAT_OPEN))
    }
}
