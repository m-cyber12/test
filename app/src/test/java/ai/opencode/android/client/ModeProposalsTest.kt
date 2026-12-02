package ai.opencode.android.client

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 5, Phase B (2026-12-02): a model proposal is read from a completed `propose_mode` call, shown for approval,
 * and kept out of the device config until the user saves it.
 */
class ModeProposalsTest {

    private fun mode(id: String, name: String) = CustomMode(
        id = id,
        name = name,
        base = AppMode.AGENT,
        instructions = "old",
        createdMs = 1L,
        updatedMs = 1L,
        steps = null,
        seniorEngineer = false,
    )

    private val existing = listOf(mode("cmode_aaa", "Reviewer"))

    private fun part(callID: String, tool: String, status: String, input: String) = Transcript.Part(
        id = "p_$callID",
        messageID = "m1",
        sessionID = "ses_1",
        type = "tool",
        text = "",
        tool = tool,
        callID = callID,
        status = status,
        input = input,
        output = "",
        title = "",
    )

    private fun message(vararg parts: Transcript.Part) = Transcript.Message(
        id = "m1",
        sessionID = "ses_1",
        role = "assistant",
        parts = parts.toList(),
        completed = true,
    )

    private fun input(vararg pairs: Pair<String, Any>): String {
        val o = JSONObject()
        for ((k, v) in pairs) o.put(k, v)
        return o.toString()
    }

    private fun parsedOk(input: String, existing: List<CustomMode> = this.existing): ModeProposal {
        val r = ModeProposals.parse("call_1", "ses_1", input, existing)
        assertTrue("expected Ok, got $r", r is ProposalParse.Ok)
        return (r as ProposalParse.Ok).proposal
    }

    private fun refusal(input: String, existing: List<CustomMode> = this.existing): CustomModeRefusal {
        val r = ModeProposals.parse("call_1", "ses_1", input, existing)
        assertTrue("expected Invalid, got $r", r is ProposalParse.Invalid)
        return (r as ProposalParse.Invalid).why
    }

    @Test
    fun `a new mode is read with its trimmed fields`() {
        val p = parsedOk(input("name" to "  Researcher  ", "instructions" to "Search first.", "reason" to "Sources"))
        assertEquals("Researcher", p.name)
        assertEquals("Search first.", p.instructions)
        assertNull(p.steps)
        assertFalse(p.seniorEngineer)
        assertNull(p.modeID)
        assertEquals("Sources", p.reason)
    }

    @Test
    fun `steps and the senior-engineer switch are read when given`() {
        val p = parsedOk(
            input("name" to "Careful", "instructions" to "x", "reason" to "r", "steps" to 50, "senior_engineer" to true),
        )
        assertEquals(50, p.steps)
        assertTrue(p.seniorEngineer)
    }

    @Test
    fun `an existing mode id makes the proposal a change`() {
        val p = parsedOk(input("name" to "Reviewer", "instructions" to "New rules", "reason" to "r", "mode_id" to "cmode_aaa"))
        assertEquals("cmode_aaa", p.modeID)
    }

    @Test
    fun `an unknown mode id is refused`() {
        assertEquals(
            CustomModeRefusal.NOT_FOUND,
            refusal(input("name" to "X", "instructions" to "x", "reason" to "r", "mode_id" to "cmode_zzz")),
        )
    }

    @Test
    fun `a name taken by another mode is refused, but that mode keeps its own name`() {
        assertEquals(
            CustomModeRefusal.NAME_TAKEN,
            refusal(input("name" to "reviewer", "instructions" to "x", "reason" to "r")),
        )
        parsedOk(input("name" to "Reviewer", "instructions" to "x", "reason" to "r", "mode_id" to "cmode_aaa"))
    }

    @Test
    fun `a reserved name is refused`() {
        assertEquals(
            CustomModeRefusal.NAME_RESERVED,
            refusal(input("name" to "Build", "instructions" to "x", "reason" to "r")),
        )
    }

    @Test
    fun `steps out of range or not a whole number are refused`() {
        assertEquals(
            CustomModeRefusal.STEPS_OUT_OF_RANGE,
            refusal(input("name" to "A", "instructions" to "x", "reason" to "r", "steps" to 0)),
        )
        assertEquals(
            CustomModeRefusal.STEPS_OUT_OF_RANGE,
            refusal(input("name" to "A", "instructions" to "x", "reason" to "r", "steps" to 201)),
        )
        assertEquals(
            CustomModeRefusal.STEPS_OUT_OF_RANGE,
            refusal(input("name" to "A", "instructions" to "x", "reason" to "r", "steps" to 2.5)),
        )
    }

    @Test
    fun `unreadable input is refused as unreadable`() {
        assertEquals(CustomModeRefusal.PROPOSAL_UNREADABLE, refusal("not json"))
    }

    @Test
    fun `a reason longer than the limit is cut, not refused`() {
        val long = "r".repeat(ModeProposals.MAX_REASON + 50)
        val p = parsedOk(input("name" to "A", "instructions" to "x", "reason" to long))
        assertEquals(ModeProposals.MAX_REASON, p.reason.length)
    }

    @Test
    fun `scan reads only completed propose_mode calls`() {
        val messages = listOf(
            message(
                part("c1", ModeProposals.TOOL, "completed", input("name" to "A", "instructions" to "x", "reason" to "r")),
                part("c2", ModeProposals.TOOL, "error", input("name" to "B", "instructions" to "x", "reason" to "r")),
                part("c3", ModeProposals.TOOL, "running", input("name" to "C", "instructions" to "x", "reason" to "r")),
                part("c4", "bash", "completed", "{}"),
            ),
        )
        val found = ModeProposals.scan(messages, emptySet(), existing)
        assertEquals(1, found.size)
        assertEquals("A", (found[0] as ProposalParse.Ok).proposal.name)
    }

    @Test
    fun `scan skips handled proposals and never lists one call twice`() {
        val same = part("c1", ModeProposals.TOOL, "completed", input("name" to "A", "instructions" to "x", "reason" to "r"))
        val messages = listOf(message(same), message(same))
        assertEquals(1, ModeProposals.scan(messages, emptySet(), existing).size)
        assertTrue(ModeProposals.scan(messages, setOf("c1"), existing).isEmpty())
    }

    @Test
    fun `an unsaveable proposal is still listed, with its reason`() {
        val messages = listOf(
            message(part("c9", ModeProposals.TOOL, "completed", input("name" to "Reviewer", "instructions" to "x", "reason" to "r"))),
        )
        val found = ModeProposals.scan(messages, emptySet(), existing)
        assertEquals(1, found.size)
        val invalid = found[0] as ProposalParse.Invalid
        assertEquals(CustomModeRefusal.NAME_TAKEN, invalid.why)
        assertEquals("c9", invalid.callID)
        assertEquals("c9", found[0].proposalCallID())
    }

    @Test
    fun `the memory handled store keeps ids and drops the oldest past the cap`() {
        val store = MemoryHandledProposalStore()
        store.add("a")
        store.add("a")
        assertEquals(setOf("a"), store.all())
        for (i in 0 until ModeProposals.MAX_HANDLED) store.add("x$i")
        assertFalse("a" in store.all())
        assertEquals(ModeProposals.MAX_HANDLED, store.all().size)
    }

    @Test
    fun `the tool name is the MCP-namespaced name the server exposes`() {
        assertEquals("arena_modes_propose_mode", ModeProposals.TOOL)
        assertEquals("arena_modes", ModeProposals.SERVER)
    }
}
