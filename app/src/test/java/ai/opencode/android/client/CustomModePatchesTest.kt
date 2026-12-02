package ai.opencode.android.client

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 5, Phase B (2026-12-02): the custom-mode change log. Every change is kept with the values before it, so the
 * latest change can be undone, and an undo can itself be undone.
 */
class CustomModePatchesTest {

    private val before = ModeSnapshot("Reviewer", "Old rules", null, false)
    private val after = ModeSnapshot("Reviewer", "New rules", 40, true)

    private fun patch(modeID: String, at: Long, b: ModeSnapshot?, a: ModeSnapshot, source: String = "model") =
        ModePatch(modeID, at, source, "why $at", b, a)

    @Test
    fun `the log survives a round trip through its JSON`() {
        val log = CustomModePatchCodec.append(emptyMap(), patch("cmode_a", 5, before, after))
        val back = CustomModePatchCodec.decode(CustomModePatchCodec.encode(log))
        val entry = back.getValue("cmode_a").single()
        assertEquals(before, entry.before)
        assertEquals(after, entry.after)
        assertEquals("model", entry.source)
        assertEquals("why 5", entry.reason)
        assertEquals(5L, entry.atMs)
    }

    @Test
    fun `a create has no before, and nothing to undo`() {
        val list = listOf(patch("cmode_a", 1, null, after, source = "user"))
        assertNull(CustomModePatchCodec.undoTarget(list))
        val back = CustomModePatchCodec.decode(CustomModePatchCodec.encode(mapOf("cmode_a" to list)))
        assertNull(back.getValue("cmode_a").single().before)
    }

    @Test
    fun `undo target is the value before the latest change`() {
        val third = ModeSnapshot("Reviewer", "Third", 3, false)
        val list = listOf(
            patch("cmode_a", 1, null, before, source = "user"),
            patch("cmode_a", 2, before, after),
            patch("cmode_a", 3, after, third),
        )
        assertEquals(after, CustomModePatchCodec.undoTarget(list))
    }

    @Test
    fun `append adds at the end and keeps other modes apart`() {
        var log = CustomModePatchCodec.append(emptyMap(), patch("cmode_a", 1, before, after))
        log = CustomModePatchCodec.append(log, patch("cmode_b", 2, null, before, source = "user"))
        log = CustomModePatchCodec.append(log, patch("cmode_a", 3, after, before, source = "undo"))
        assertEquals(2, log.getValue("cmode_a").size)
        assertEquals(1, log.getValue("cmode_b").size)
        assertEquals("undo", log.getValue("cmode_a").last().source)
    }

    @Test
    fun `the log is capped per mode, and the oldest entries go first`() {
        var log: Map<String, List<ModePatch>> = emptyMap()
        for (i in 1..(CustomModePatchCodec.MAX_PER_MODE + 5)) {
            log = CustomModePatchCodec.append(log, patch("cmode_a", i.toLong(), before, after))
        }
        val list = log.getValue("cmode_a")
        assertEquals(CustomModePatchCodec.MAX_PER_MODE, list.size)
        assertEquals(6L, list.first().atMs)
        assertEquals((CustomModePatchCodec.MAX_PER_MODE + 5).toLong(), list.last().atMs)
    }

    @Test
    fun `an unreadable document gives an empty log, and a broken entry is skipped`() {
        assertTrue(CustomModePatchCodec.decode(null).isEmpty())
        assertTrue(CustomModePatchCodec.decode("not json").isEmpty())
        val raw = JSONObject()
            .put("version", 1)
            .put(
                "modes",
                JSONObject().put(
                    "cmode_a",
                    org.json.JSONArray()
                        .put(JSONObject().put("source", "model"))
                        .put(JSONObject().put("after", JSONObject().put("name", "Ok").put("instructions", "x"))),
                ),
            ).toString()
        val entries = CustomModePatchCodec.decode(raw).getValue("cmode_a")
        assertEquals(1, entries.size)
        assertEquals("Ok", entries.single().after.name)
    }

    @Test
    fun `an out-of-range step count in the log is read as no limit`() {
        val raw = JSONObject().put("version", 1).put(
            "modes",
            JSONObject().put(
                "cmode_a",
                org.json.JSONArray().put(
                    JSONObject().put(
                        "after",
                        JSONObject().put("name", "A").put("instructions", "x").put("steps", 9999),
                    ),
                ),
            ),
        ).toString()
        assertNull(CustomModePatchCodec.decode(raw).getValue("cmode_a").single().after.steps)
    }

    @Test
    fun `the log store writes and reads back through CustomModePatchLog`() {
        val log = CustomModePatchLog(MemoryCustomModePatchStore())
        assertTrue(log.forMode("cmode_a").isEmpty())
        log.append(patch("cmode_a", 7, before, after))
        assertEquals(before, CustomModePatchCodec.undoTarget(log.forMode("cmode_a")))
        assertEquals(1, log.forMode("cmode_a").size)
    }
}
