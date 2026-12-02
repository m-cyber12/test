package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftStoreTest {
    @Test
    fun putKeepsTextAndEmptyTextRemovesIt() {
        val store = MemoryDraftStore()
        store.put("ses_a", "half a sentence")
        assertEquals("half a sentence", store.get("ses_a"))
        assertEquals(mapOf("ses_a" to "half a sentence"), store.all())
        store.put("ses_a", "")
        assertEquals("", store.get("ses_a"))
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun blankChatHasOneDraftPerMode() {
        val store = MemoryDraftStore()
        store.put(newChatDraftKey(AppMode.AGENT), "for agent")
        assertEquals("", store.get(newChatDraftKey(AppMode.CHAT)))
        assertEquals("for agent", store.get(newChatDraftKey(AppMode.AGENT)))
    }

    @Test
    fun blankChatKeysAreRecognisedAndSessionIdsAreNot() {
        assertTrue(isNewChatDraftKey(newChatDraftKey(AppMode.CHAT)))
        assertFalse(isNewChatDraftKey("ses_0123abcd"))
    }
}
