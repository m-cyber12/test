package ai.opencode.android.client

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Slice 5, Phase A: the custom mode store, the clone rules and the JSON codec. */
class CustomModesTest {

    private fun ok(result: CustomModeResult): CustomMode {
        assertTrue("expected Ok, got $result", result is CustomModeResult.Ok)
        return (result as CustomModeResult.Ok).mode
    }

    private fun refused(result: CustomModeResult): CustomModeRefusal {
        assertTrue("expected Refused, got $result", result is CustomModeResult.Refused)
        return (result as CustomModeResult.Refused).why
    }

    @Test
    fun cloneOfAgentIsStoredWithTrimmedNameAndOriginalIdsStayReserved() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        val made = ok(reg.create(AppMode.AGENT, "  Researcher  ", now = 100L))
        assertEquals("Researcher", made.name)
        assertEquals(AppMode.AGENT, made.base)
        assertEquals("", made.instructions)
        assertTrue(made.id.startsWith("cmode_"))
        assertEquals(listOf(made), reg.all())
    }

    @Test
    fun chatAndWorkflowCannotBeClonedYet() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        assertEquals(CustomModeRefusal.NOT_CLONEABLE, refused(reg.create(AppMode.CHAT, "Notes", 1L)))
        assertEquals(CustomModeRefusal.NOT_CLONEABLE, refused(reg.create(AppMode.WORKFLOW, "Flows", 1L)))
        assertTrue(reg.all().isEmpty())
    }

    @Test
    fun nameRulesRefuseEmptyLongReservedAndDuplicateNames() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        assertEquals(CustomModeRefusal.NAME_EMPTY, refused(reg.create(AppMode.AGENT, "   ", 1L)))
        assertEquals(
            CustomModeRefusal.NAME_TOO_LONG,
            refused(reg.create(AppMode.AGENT, "x".repeat(CustomModeCodec.MAX_NAME + 1), 1L)),
        )
        assertEquals(CustomModeRefusal.NAME_RESERVED, refused(reg.create(AppMode.AGENT, "Agent", 1L)))
        assertEquals(CustomModeRefusal.NAME_RESERVED, refused(reg.create(AppMode.AGENT, "plan", 1L)))
        ok(reg.create(AppMode.AGENT, "Researcher", 1L))
        assertEquals(CustomModeRefusal.NAME_TAKEN, refused(reg.create(AppMode.AGENT, "researcher", 2L)))
        assertEquals(1, reg.all().size)
    }

    @Test
    fun renameKeepsItsOwnNameAndIdButRefusesAnotherModesName() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        val first = ok(reg.create(AppMode.AGENT, "First", 1L))
        ok(reg.create(AppMode.AGENT, "Second", 1L))
        val kept = ok(reg.edit(first, "First", "Look it up first.", now = 5L))
        assertEquals(first.id, kept.id)
        assertEquals("Look it up first.", kept.instructions)
        assertEquals(5L, kept.updatedMs)
        assertEquals(CustomModeRefusal.NAME_TAKEN, refused(reg.edit(first, "Second", "", now = 6L)))
    }

    @Test
    fun instructionsAboveTheLimitAreRefused() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        val made = ok(reg.create(AppMode.AGENT, "Long", 1L))
        val tooLong = "a".repeat(CustomModeCodec.MAX_INSTRUCTIONS + 1)
        assertEquals(CustomModeRefusal.INSTRUCTIONS_TOO_LONG, refused(reg.edit(made, "Long", tooLong, 2L)))
        assertEquals("", reg.all().single().instructions)
    }

    @Test
    fun idsAreUniqueAcrossManyClones() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        for (i in 1..200) ok(reg.create(AppMode.AGENT, "mode $i", i.toLong()))
        val ids = reg.all().map { it.id }
        assertEquals(200, ids.toSet().size)
    }

    @Test
    fun aCloneIdThatCollidesIsRetriedWithAFreshOne() {
        val existing = listOf(
            CustomMode("cmode_x", "Taken", AppMode.AGENT, "", 1L, 1L),
        )
        var calls = 0
        val result = CustomModeCodec.clone(
            AppMode.AGENT,
            "Fresh",
            existing,
            now = 2L,
            newId = { if (calls++ == 0) "cmode_x" else "cmode_y" },
        )
        assertEquals("cmode_y", ok(result).id)
    }

    @Test
    fun aCloneIdThatNeverFreesUpIsRefusedNotLooped() {
        val existing = listOf(CustomMode("cmode_x", "Taken", AppMode.AGENT, "", 1L, 1L))
        val result = CustomModeCodec.clone(AppMode.AGENT, "Fresh", existing, now = 2L, newId = { "cmode_x" })
        assertEquals(CustomModeRefusal.ID_EXHAUSTED, refused(result))
    }

    @Test
    fun deleteRemovesOnlyThatMode() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        val a = ok(reg.create(AppMode.AGENT, "A", 1L))
        val b = ok(reg.create(AppMode.AGENT, "B", 1L))
        reg.delete(a.id)
        assertEquals(listOf(b), reg.all())
        reg.delete("cmode_missing")
        assertEquals(listOf(b), reg.all())
    }

    @Test
    fun roundTripKeepsEveryField() {
        val mode = CustomMode(
            id = "cmode_round",
            name = "Round",
            base = AppMode.AGENT,
            instructions = "Line one\nLine two \"quoted\"",
            createdMs = 11L,
            updatedMs = 22L,
        )
        val decoded = CustomModeCodec.decode(CustomModeCodec.encode(listOf(mode), emptyList()))
        assertEquals(listOf(mode), decoded.modes)
        assertTrue(decoded.foreign.isEmpty())
        assertTrue(!decoded.unreadable)
    }

    @Test
    fun unknownKeysOfAModeSurviveASaveFromThisBuild() {
        val store = MemoryCustomModeStore()
        store.write(
            """{"version":1,"modes":[{"id":"cmode_f","name":"Future","base":"AGENT",""" +
                """"instructions":"","created_ms":1,"updated_ms":1,"future_field":{"k":1}}]}""",
        )
        val reg = CustomModeRegistry(store)
        ok(reg.create(AppMode.AGENT, "Another", 2L))
        val entry = JSONObject(store.read()!!).getJSONArray("modes").getJSONObject(0)
        assertEquals(1, entry.getJSONObject("future_field").getInt("k"))
    }

    @Test
    fun entriesFromANewerBuildAreWrittenBackUnchanged() {
        val store = MemoryCustomModeStore()
        store.write(
            """{"version":1,"modes":[{"id":"cmode_g","name":"Newer","base":"SUPER_AGENT","created_ms":1}]}""",
        )
        val reg = CustomModeRegistry(store)
        ok(reg.create(AppMode.AGENT, "Local", 2L))
        val arr = JSONObject(store.read()!!).getJSONArray("modes")
        assertEquals(2, arr.length())
        val newer = (0 until arr.length()).map { arr.getJSONObject(it) }.first { it.getString("id") == "cmode_g" }
        assertEquals("SUPER_AGENT", newer.getString("base"))
    }

    @Test
    fun corruptStoreIsSetAsideNotDeleted() {
        val store = MemoryCustomModeStore()
        store.write("{not json")
        val reg = CustomModeRegistry(store)
        val made = ok(reg.create(AppMode.AGENT, "Fresh", 1L))
        assertEquals("{not json", store.asideRaw)
        assertEquals(listOf(made), reg.all())
    }

    @Test
    fun blankStoreReadsAsNoModesAndIsNotUnreadable() {
        assertTrue(CustomModeCodec.decode(null).modes.isEmpty())
        assertTrue(!CustomModeCodec.decode("").unreadable)
        assertNull(MemoryCustomModeStore().asideRaw)
    }

    @Test
    fun stepRangeIsOneToTwoHundredInclusiveAndEmptyMeansDefault() {
        assertNull(CustomModeCodec.checkSettings("", null))
        assertNull(CustomModeCodec.checkSettings("", 1))
        assertNull(CustomModeCodec.checkSettings("", 200))
        assertEquals(CustomModeRefusal.STEPS_OUT_OF_RANGE, CustomModeCodec.checkSettings("", 0))
        assertEquals(CustomModeRefusal.STEPS_OUT_OF_RANGE, CustomModeCodec.checkSettings("", 201))
    }

    @Test
    fun createAndEditRefuseAStepLimitOutsideTheRange() {
        val reg = CustomModeRegistry(MemoryCustomModeStore())
        val made = ok(reg.create(AppMode.AGENT, "Long run", 1L, steps = 200))
        assertEquals(200, made.steps)
        assertEquals(CustomModeRefusal.STEPS_OUT_OF_RANGE, refused(reg.create(AppMode.AGENT, "Zero", 1L, steps = 0)))
        assertEquals(CustomModeRefusal.STEPS_OUT_OF_RANGE, refused(reg.create(AppMode.AGENT, "Many", 1L, steps = 201)))
        assertEquals(CustomModeRefusal.STEPS_OUT_OF_RANGE, refused(reg.edit(made, "Long run", "", 2L, steps = 0)))
        assertEquals(listOf(made), reg.all())
    }

    @Test
    fun clearingTheStepLimitRemovesTheKeyAndSeniorEngineerCanBeSet() {
        val store = MemoryCustomModeStore()
        val reg = CustomModeRegistry(store)
        val made = ok(reg.create(AppMode.AGENT, "Tuned", 1L, steps = 50, seniorEngineer = false))
        val changed = ok(reg.edit(made, "Tuned", "", now = 2L, steps = null, seniorEngineer = true))
        assertNull(changed.steps)
        assertTrue(changed.seniorEngineer)
        assertEquals(listOf(changed), reg.all())
        val entry = JSONObject(store.read()!!).getJSONArray("modes").getJSONObject(0)
        assertTrue(!entry.has("steps"))
        assertTrue(entry.getBoolean("senior_engineer"))
    }

    @Test
    fun stepsAndSeniorEngineerRoundTripThroughTheDocument() {
        val mode = CustomMode("cmode_r", "R", AppMode.AGENT, "x", 1L, 2L, steps = 7, seniorEngineer = true)
        val decoded = CustomModeCodec.decode(CustomModeCodec.encode(listOf(mode), emptyList())).modes.single()
        assertEquals(mode, decoded)
    }

    @Test
    fun aStoredStepLimitOutsideTheRangeReadsAsTheDefault() {
        val store = MemoryCustomModeStore()
        store.write(
            """{"version":1,"modes":[{"id":"cmode_s","name":"Big","base":"AGENT","instructions":"",""" +
                """"created_ms":1,"updated_ms":1,"steps":500,"senior_engineer":true}]}""",
        )
        val mode = CustomModeRegistry(store).all().single()
        assertNull(mode.steps)
        assertTrue(mode.seniorEngineer)
    }

    @Test
    fun unknownKeysOfTheNewFieldsAreKeptWhenTheModeIsEdited() {
        val store = MemoryCustomModeStore()
        store.write(
            """{"version":1,"modes":[{"id":"cmode_k","name":"Keep","base":"AGENT","instructions":"",""" +
                """"created_ms":1,"updated_ms":1,"steps":3,"tools_v2":["a"]}]}""",
        )
        val reg = CustomModeRegistry(store)
        val mode = reg.all().single()
        ok(reg.edit(mode, "Keep", "New text", now = 5L))
        val entry = JSONObject(store.read()!!).getJSONArray("modes").getJSONObject(0)
        assertEquals("[\"a\"]", entry.getJSONArray("tools_v2").toString())
        assertEquals("New text", entry.getString("instructions"))
    }

    @Test
    fun sessionStoreRemembersWhichModeEachChatRunsAs() {
        val sessions = MemoryCustomModeSessionStore()
        sessions.put("ses_1", "cmode_a")
        sessions.put("ses_2", "cmode_b")
        sessions.put("ses_1", "cmode_c")
        assertEquals(mapOf("ses_1" to "cmode_c", "ses_2" to "cmode_b"), sessions.all())
    }
}
