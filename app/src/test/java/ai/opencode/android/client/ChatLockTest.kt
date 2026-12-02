package ai.opencode.android.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLockTest {
    @Test
    fun rightPasswordOpensWrongOneDoesNot() {
        val stored = ChatLock.make("secret-1")
        assertTrue(ChatLock.verify("secret-1", stored))
        assertFalse(ChatLock.verify("secret-2", stored))
        assertFalse(ChatLock.verify("", stored))
    }

    @Test
    fun theHashIsNotThePassword() {
        val stored = ChatLock.make("secret-1")
        assertFalse(stored.contains("secret-1"))
    }

    @Test
    fun aGarbageHashNeverVerifies() {
        assertFalse(ChatLock.verify("x", "not-a-hash"))
        assertFalse(ChatLock.verify("x", "v1:!!:!!"))
    }
}
