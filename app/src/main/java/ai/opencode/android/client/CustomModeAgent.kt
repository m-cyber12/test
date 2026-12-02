package ai.opencode.android.client

import org.json.JSONArray
import org.json.JSONObject

/**
 * Slice 5, Phase C (2026-12-02): the server config for a custom mode that has a step limit. Pure, so the value that
 * reaches the server is tested on the JVM.
 *
 * A new agent key starts from OpenCode's defaults, not from `build`. OpenCode 2.2.5 `plugin/agent.ts` gives `build`
 * the question permission, so the entry repeats that one rule. Nothing else of `build` is copied.
 */
object CustomModeAgentConfig {
    const val KEY_PREFIX = "arena-"

    fun agentKey(modeID: String): String = KEY_PREFIX + modeID

    /** The `agents` entry for one custom mode. [steps] must be in 1..200. */
    fun entry(steps: Int): JSONObject {
        require(steps in CustomModeCodec.MIN_STEPS..CustomModeCodec.MAX_STEPS) { "steps out of range: $steps" }
        val question = JSONObject().put("action", "question").put("resource", "*").put("effect", "allow")
        return JSONObject()
            .put("mode", "primary")
            .put("steps", steps)
            .put("permissions", JSONArray().put(question))
    }

    /** The patch sent to the global config for one custom mode. */
    fun patch(modeID: String, steps: Int): JSONObject =
        JSONObject().put("agents", JSONObject().put(agentKey(modeID), entry(steps)))
}
