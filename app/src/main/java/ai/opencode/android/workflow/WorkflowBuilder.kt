package ai.opencode.android.workflow

import org.json.JSONArray
import org.json.JSONObject

/**
 * Builds an executable workflow configuration from the user's request (2026-11-30, owner: "the agent
 * generates an executable workflow configuration, not descriptive text").
 *
 * The model is asked for one JSON object. The reply is checked here and becomes the same structure the
 * library uses, so a custom workflow is applied and run exactly like a library workflow.
 */
object WorkflowBuilder {
    /** The title of the throwaway session the builder runs in. Lists hide it, and it is deleted after the reply. */
    const val SESSION_TITLE = "Workflow builder"

    /** Longest request the builder takes. */
    const val MAX_REQUEST = 1200

    /** The instructions for the builder session. They are never shown in a chat. */
    fun promptFor(request: String): String = buildString {
        append("You create workflow configurations for an AI coding assistant.\n")
        append("Turn the user's request below into ONE JSON object. Reply with the JSON only: no prose, no markdown fence.\n")
        append("The object has these keys:\n")
        append("- \"name\": a short title, at most 40 characters.\n")
        append("- \"category\": one or two words.\n")
        append("- \"trigger\": when the workflow starts, in one sentence.\n")
        append("- \"description\": what it does, in two or three sentences.\n")
        append("- \"steps\": an ordered array of 3 to 10 executable instructions. Each step is one action the assistant can carry out, and it names its input and its result.\n")
        append("- \"expectedOutput\": an array of 1 to 4 items, what the user receives.\n")
        append("- \"requirements\": an array of 0 to 5 items, what must be true or available first.\n")
        append("Each step must ask the user before any change that cannot be undone, and before deleting or moving files.\n")
        append("User request:\n")
        append(request.trim().take(MAX_REQUEST))
    }

    /**
     * Reads the model's reply. Throws [IllegalArgumentException] when the reply is not a usable
     * configuration. The message is for the log only: the user sees one plain sentence.
     */
    fun parse(reply: String, id: String? = null): WorkflowTemplate {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalArgumentException("no JSON object in the reply")
        val o = runCatching { JSONObject(reply.substring(start, end + 1)) }
            .getOrElse { throw IllegalArgumentException("reply is not JSON") }
        val name = o.optString("name").trim().take(40)
        val description = o.optString("description").trim().take(600)
        val steps = itemsOf(o.optJSONArray("steps"), max = 10, maxChars = 400)
        if (name.isEmpty() || description.isEmpty() || steps.isEmpty()) {
            throw IllegalArgumentException("name, description or steps missing")
        }
        val expected = itemsOf(o.optJSONArray("expectedOutput"), max = 4, maxChars = 200)
        return WorkflowTemplate(
            id = id ?: CustomWorkflows.newId(name),
            name = name,
            category = o.optString("category").trim().ifEmpty { "Custom" }.take(30),
            priority = "",
            trigger = o.optString("trigger").trim().ifEmpty { "When you start it." }.take(200),
            description = description,
            steps = steps,
            expectedOutput = expected.ifEmpty { listOf("The result of the steps.") },
            requirements = itemsOf(o.optJSONArray("requirements"), max = 5, maxChars = 200),
        )
    }

    private fun itemsOf(a: JSONArray?, max: Int, maxChars: Int): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length())
            .map { a.optString(it).trim().take(maxChars) }
            .filter { it.isNotEmpty() }
            .take(max)
    }
}
