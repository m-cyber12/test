package ai.opencode.android.ui

import ai.opencode.android.ui.chat.EmptyChatCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-01 (owner): Chat Mode's heading is a daily creative question, not a rotating phrase. */
class EmptyChatQuestionTest {

    @Test
    fun chatQuestionsAreThirtyDistinctQuestions() {
        assertEquals(30, EmptyChatCopy.CHAT_QUESTIONS.size)
        assertEquals(30, EmptyChatCopy.CHAT_QUESTIONS.toSet().size)
        assertTrue(EmptyChatCopy.CHAT_QUESTIONS.all { it.isNotBlank() && it.endsWith("?") })
        assertTrue(EmptyChatCopy.CHAT_QUESTIONS.contains("What do you want to ask today?"))
    }

    @Test
    fun questionChangesDailyAndWrapsAround() {
        assertEquals(EmptyChatCopy.CHAT_QUESTIONS[0], EmptyChatCopy.questionFor(0))
        assertEquals(EmptyChatCopy.CHAT_QUESTIONS[1], EmptyChatCopy.questionFor(1))
        assertEquals(EmptyChatCopy.CHAT_QUESTIONS[0], EmptyChatCopy.questionFor(30))
        assertEquals(EmptyChatCopy.CHAT_QUESTIONS[29], EmptyChatCopy.questionFor(-1))
    }
}
