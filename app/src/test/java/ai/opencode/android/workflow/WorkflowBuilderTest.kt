package ai.opencode.android.workflow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * JVM tests for the Create Custom Workflow reply reader and the saved list (2026-11-30). The model's reply is
 * untrusted text: these tests pin what is accepted, what is refused, and that a saved workflow reads back equal.
 */
class WorkflowBuilderTest {

    private val good = """
        Here is the workflow:
        {"name":"Morning notes","category":"Notes","trigger":"Each morning",
         "description":"Reads the notes folder and lists open tasks.",
         "steps":["Read the notes folder","List the open tasks"],
         "expectedOutput":["A task list"],"requirements":[]}
    """.trimIndent()

    @Test
    fun readsAConfigurationWrappedInProse() {
        val t = WorkflowBuilder.parse(good, id = "custom-test")
        assertEquals("custom-test", t.id)
        assertEquals("Morning notes", t.name)
        assertEquals("Notes", t.category)
        assertEquals(listOf("Read the notes folder", "List the open tasks"), t.steps)
        assertEquals(listOf("A task list"), t.expectedOutput)
        assertTrue(t.requirements.isEmpty())
    }

    @Test
    fun refusesAReplyWithoutSteps() {
        val reply = """{"name":"Empty","description":"No steps here.","steps":[]}"""
        try {
            WorkflowBuilder.parse(reply)
            fail("a workflow without steps must be refused")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun refusesAReplyThatIsNotJson() {
        try {
            WorkflowBuilder.parse("I cannot help with that.")
            fail("a reply with no JSON object must be refused")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun capsStepsAndFillsTheExpectedOutputWhenMissing() {
        val steps = (1..12).joinToString(",") { "\"step $it\"" }
        val reply = """{"name":"Long","description":"Many steps.","steps":[$steps]}"""
        val t = WorkflowBuilder.parse(reply)
        assertEquals(10, t.steps.size)
        assertEquals(listOf("The result of the steps."), t.expectedOutput)
        assertEquals("Custom", t.category)
    }

    @Test
    fun savedWorkflowsReadBackEqual() {
        val t = WorkflowBuilder.parse(good, id = "custom-roundtrip")
        val back = CustomWorkflows.decode(CustomWorkflows.encode(listOf(t)))
        assertEquals(listOf(t), back)
    }

    @Test
    fun newIdsAreSlugged() {
        val id = CustomWorkflows.newId("Morning Notes!!")
        assertTrue(id, id.startsWith("custom-morning-notes-"))
    }
}
