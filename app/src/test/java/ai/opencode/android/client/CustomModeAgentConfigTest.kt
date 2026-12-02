package ai.opencode.android.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 5, Phase C exit check: the step limit of a custom mode reaches the server config. The patch is what
 * `OpenCodeRepository` sends to `patchGlobalConfig`, so these tests read the patch itself, not the entry alone.
 */
class CustomModeAgentConfigTest {

    @Test
    fun `the patch writes the steps value under the agent key of the mode`() {
        val patch = CustomModeAgentConfig.patch("cmode_abc", 40)
        val agents = patch.getJSONObject("agents")
        assertEquals(1, agents.length())
        val entry = agents.getJSONObject("arena-cmode_abc")
        assertEquals(40, entry.getInt("steps"))
        assertEquals("primary", entry.getString("mode"))
    }

    @Test
    fun `the patch touches only the agents key, never the other config keys`() {
        val patch = CustomModeAgentConfig.patch("cmode_abc", 12)
        assertEquals(1, patch.length())
        assertTrue(patch.has("agents"))
    }

    @Test
    fun `the bounds 1 and 200 are accepted and reach the config unchanged`() {
        assertEquals(1, CustomModeAgentConfig.patch("cmode_a", 1).getJSONObject("agents")
            .getJSONObject("arena-cmode_a").getInt("steps"))
        assertEquals(200, CustomModeAgentConfig.patch("cmode_a", 200).getJSONObject("agents")
            .getJSONObject("arena-cmode_a").getInt("steps"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a patch above 200 steps is refused before anything is sent`() {
        CustomModeAgentConfig.patch("cmode_a", 201)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a patch below 1 step is refused before anything is sent`() {
        CustomModeAgentConfig.patch("cmode_a", 0)
    }

    @Test
    fun `the entry grants only the question permission, never a widening key`() {
        val perms = CustomModeAgentConfig.entry(5).getJSONArray("permissions")
        assertEquals(1, perms.length())
        val rule = perms.getJSONObject(0)
        assertEquals("question", rule.getString("action"))
        assertEquals("allow", rule.getString("effect"))
    }
}
