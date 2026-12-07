package ai.opencode.android.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class V2StampTest {
    @Test
    fun theStampNamesTheEngineAndThePayload() {
        assertEquals(
            "opencode=2.4.5 payload=11",
            PayloadExtractor.v2Stamp("2.4.5", 11),
        )
    }

    @Test
    fun anOlderEngineOrPayloadNeverMatchesTheCurrentStamp() {
        val current = PayloadExtractor.v2Stamp(ServerEngine.V2_VERSION, RuntimeVersion.PAYLOAD_VERSION)
        // The pre-update marker was the bare text "ok"; a 2.2.5 bundle stamped at payload 10 must not match.
        assertNotEquals(current, "ok")
        assertNotEquals(current, PayloadExtractor.v2Stamp("2.2.5", 10))
        assertNotEquals(current, PayloadExtractor.v2Stamp("2.4.5", 10))
    }
}
