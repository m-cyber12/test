package ai.opencode.android.workflow

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowAgentsTest {

    private val tester = Worker(name = "Tester", duty = "Write and run the unit tests", model = "anthropic/claude-x")
    private val writer = Worker(name = "Writer", duty = "Update the docs", model = "openrouter/some-model")

    @Test
    fun idsAreSlugsWithThePrefix() {
        assertEquals("wf-tester", WorkflowAgents.idFor("Tester"))
        assertEquals("wf-unit-tests", WorkflowAgents.idFor("  Unit Tests!! "))
        assertEquals("wf-worker", WorkflowAgents.idFor(""))
        assertEquals("wf-worker", WorkflowAgents.idFor("\u00e9\u00e9"))
    }

    @Test
    fun aGoodWorkerHasNoProblems() {
        assertTrue(WorkflowAgents.problems(listOf(tester, writer)).isEmpty())
    }

    @Test
    fun badWorkersAreRefused() {
        assertFalse(WorkflowAgents.problems(listOf(tester.copy(name = " "))).isEmpty())
        assertFalse(WorkflowAgents.problems(listOf(tester.copy(name = "A:B"))).isEmpty())
        assertFalse(WorkflowAgents.problems(listOf(tester.copy(duty = ""))).isEmpty())
        assertFalse(WorkflowAgents.problems(listOf(tester.copy(model = "no-slash"))).isEmpty())
        assertFalse(WorkflowAgents.problems(listOf(tester.copy(model = "a/b c"))).isEmpty())
        assertFalse(WorkflowAgents.problems(listOf(tester.copy(name = "x".repeat(41)))).isEmpty())
        // Two names that map to one id would overwrite each other.
        assertFalse(WorkflowAgents.problems(listOf(tester, tester.copy(name = "tester"))).isEmpty())
        val nine = (1..9).map { tester.copy(name = "w$it") }
        assertFalse(WorkflowAgents.problems(nine).isEmpty())
    }

    @Test
    fun additionsHaveOneSubagentPerWorkerAndNoManager() {
        val agents = WorkflowAgents.additions(listOf(tester, writer))
        assertFalse(agents.has("workflow"))
        val t = agents.getJSONObject("wf-tester")
        assertEquals("subagent", t.getString("mode"))
        assertEquals("Tester: Write and run the unit tests", t.getString("description"))
        assertEquals("anthropic/claude-x", t.getString("model"))
        assertEquals(0, WorkflowAgents.additions(emptyList()).length())
    }

    @Test
    fun theRulesNameEveryWorkerRunInParallelAndShowTheProposalBlock() {
        val rules = WorkflowAgents.managerRules(listOf(tester, writer), listOf("openrouter/some-model"))
        assertTrue(rules.contains("- Tester [wf-tester]: Write and run the unit tests"))
        assertTrue(rules.contains("- Writer [wf-writer]: Update the docs"))
        assertTrue(rules.contains("in the same reply"))
        assertTrue(rules.contains("<workers>"))
        assertTrue(rules.contains("openrouter/some-model"))
    }

    @Test
    fun withRulesPutsOneRulesBlockInFrontAndKeepsTheText() {
        val once = WorkflowAgents.withRules("fix the bug", listOf(tester), listOf("a/b"))
        assertTrue(once.startsWith(WorkflowAgents.RULES_OPEN))
        assertTrue(once.endsWith("fix the bug"))
        // Sending a retry must not stack a second rules block.
        val twice = WorkflowAgents.withRules(once, listOf(tester), listOf("a/b"))
        assertEquals(once, twice)
    }

    @Test
    fun stripBlocksHidesTheRulesAndAProposalFromTheChat() {
        val reply = "Done.\n<workers>[{\"name\":\"A\",\"duty\":\"B\",\"model\":\"x/y\"}]</workers>"
        assertEquals("Done.", WorkflowAgents.stripBlocks(reply))
        val withRules = WorkflowAgents.withRules("hello", listOf(tester), emptyList())
        assertEquals("hello", WorkflowAgents.stripBlocks(withRules))
    }

    @Test
    fun proposedWorkersAreReadFromTheLastBlockAndBadEntriesSkipped() {
        val reply = """
            Here is a plan.
            <workers>[{"name":"Reviewer","duty":"Review diffs","model":"a/b"},{"name":"","duty":"x","model":"a/b"},{"name":"NoModel","duty":"y"}]</workers>
        """.trimIndent()
        val got = WorkflowAgents.proposed(reply)
        assertEquals(listOf(Worker("Reviewer", "Review diffs", "a/b")), got)
        assertTrue(WorkflowAgents.proposed("no block here").isEmpty())
        assertTrue(WorkflowAgents.proposed("<workers>not json</workers>").isEmpty())
    }

    @Test
    fun mergeKeepsHandWrittenAgentsAndDropsOldWorkersAndTheOldManager() {
        val existing = JSONObject()
            .put("reviewer", JSONObject().put("mode", "subagent").put("description", "Reviews code"))
            .put("wf-old", JSONObject().put("mode", "subagent").put("description", "Old: gone"))
            .put("workflow", JSONObject().put("mode", "primary"))
        val merged = WorkflowAgents.mergeAgents(existing, WorkflowAgents.additions(listOf(tester)))
        assertTrue(merged.has("reviewer"))
        assertFalse(merged.has("wf-old"))
        assertFalse(merged.has("workflow"))
        assertTrue(merged.has("wf-tester"))
    }

    @Test
    fun theConfigReadsBackTheSameWorkers() {
        val config = WorkflowAgents.additions(listOf(writer, tester))
        assertEquals(listOf(tester, writer), WorkflowAgents.fromConfig(config))
    }

    @Test
    fun handWrittenAgentsAreNeverShownAsWorkers() {
        val config = JSONObject()
            .put("wf-hand", JSONObject().put("mode", "primary").put("description", "Hand: not a worker"))
            .put("other", JSONObject().put("mode", "subagent").put("description", "Other: not a worker"))
            .put("wf-nodesc", JSONObject().put("mode", "subagent"))
        assertTrue(WorkflowAgents.fromConfig(config).isEmpty())
        assertTrue(WorkflowAgents.fromConfig(null).isEmpty())
    }

    @Test
    fun aModelWrittenAsAnObjectIsStillRead() {
        val config = JSONObject().put(
            "wf-tester",
            JSONObject()
                .put("mode", "subagent")
                .put("description", "Tester: Run tests")
                .put("model", JSONObject().put("providerID", "anthropic").put("modelID", "claude-x")),
        )
        assertEquals("anthropic/claude-x", WorkflowAgents.fromConfig(config).single().model)
    }
}
