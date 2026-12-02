package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionPinsTest {
    @Test
    fun pinAndUnpinKeepOnlyTheRestingIds() {
        val pins = MemorySessionPins()
        pins.set("a", true)
        pins.set("b", true)
        pins.set("a", false)
        assertEquals(setOf("b"), pins.all())
    }

    @Test
    fun pinningTwiceIsOnce() {
        val pins = MemorySessionPins()
        pins.set("a", true)
        pins.set("a", true)
        assertEquals(setOf("a"), pins.all())
    }
}
