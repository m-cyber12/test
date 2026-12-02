package ai.opencode.android.runtime

import ai.opencode.android.client.CustomModeAgentConfig
import ai.opencode.android.client.ModeProposals
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Slice 5, Phase B (2026-12-02): the modes MCP server is wired into the user's `config.json` without touching anything
 * else in it. A config the app cannot read is left byte for byte as it was.
 */
class ModesServerWiringTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val node = "/data/app/lib/libnode26.so"
    private val script = "/data/user/0/cfg/mcp/arena-modes.mjs"

    private fun config(text: String): File = File(tmp.root, "config.json").apply { writeText(text) }

    @Test
    fun `a missing config gets the server and a schema`() {
        val file = File(tmp.root, "config.json")
        assertTrue(EnvironmentBrief.wireMcp(file, script, node))
        val root = JSONObject(file.readText())
        assertTrue(root.has("\$schema"))
        val server = root.getJSONObject("mcp").getJSONObject(ModeProposals.SERVER)
        assertEquals("local", server.getString("type"))
        assertEquals(listOf(node, script), server.getJSONArray("command").let { a -> (0 until a.length()).map { a.getString(it) } })
        assertEquals(10_000, server.getInt("timeout"))
    }

    @Test
    fun `other keys and other mcp servers are kept`() {
        val file = config(
            """{"model":"x/y","mcp":{"notes":{"type":"local","command":["npx","notes"]}},"instructions":["a.md"]}""",
        )
        assertTrue(EnvironmentBrief.wireMcp(file, script, node))
        val root = JSONObject(file.readText())
        assertEquals("x/y", root.getString("model"))
        assertEquals("a.md", root.getJSONArray("instructions").getString(0))
        assertEquals("npx", root.getJSONObject("mcp").getJSONObject("notes").getJSONArray("command").getString(0))
        assertTrue(root.getJSONObject("mcp").has(ModeProposals.SERVER))
    }

    @Test
    fun `a second install changes nothing`() {
        val file = File(tmp.root, "config.json")
        assertTrue(EnvironmentBrief.wireMcp(file, script, node))
        val first = file.readText()
        assertTrue(EnvironmentBrief.wireMcp(file, script, node))
        assertEquals(first, file.readText())
    }

    @Test
    fun `a new script path is written in`() {
        val file = File(tmp.root, "config.json")
        EnvironmentBrief.wireMcp(file, script, node)
        EnvironmentBrief.wireMcp(file, "/elsewhere/arena-modes.mjs", node)
        val cmd = JSONObject(file.readText()).getJSONObject("mcp").getJSONObject(ModeProposals.SERVER).getJSONArray("command")
        assertEquals("/elsewhere/arena-modes.mjs", cmd.getString(1))
    }

    @Test
    fun `a config that is not strict JSON is left untouched`() {
        val original = """{"model": "x/y","""
        val file = config(original)
        assertFalse(EnvironmentBrief.wireMcp(file, script, node))
        assertEquals(original, file.readText())
    }

    @Test
    fun `an mcp value that is not an object is left untouched`() {
        val original = """{"mcp":["not","an","object"]}"""
        val file = config(original)
        assertFalse(EnvironmentBrief.wireMcp(file, script, node))
        assertEquals(original, file.readText())
    }

    @Test
    fun `install writes the script that the config points at`() {
        val dir = tmp.newFolder("cfg")
        assertTrue(EnvironmentBrief.installModesServer(dir, node))
        val written = File(File(dir, EnvironmentBrief.MODES_DIR), ModesMcpScript.FILE_NAME)
        assertEquals(ModesMcpScript.TEXT, written.readText())
        val cmd = JSONObject(File(dir, "config.json").readText())
            .getJSONObject("mcp").getJSONObject(ModeProposals.SERVER).getJSONArray("command")
        assertEquals(written.absolutePath, cmd.getString(1))
    }

    @Test
    fun `the script names the one tool and carries the limits`() {
        val text = ModesMcpScript.TEXT
        assertTrue(text.contains("name: \"propose_mode\""))
        // The schema reads these through LIMITS, so the rendered script carries the values in that object.
        assertTrue(text.contains("name: 40, instructions: 4000, reason: 300, steps_min: 1, steps_max: 200"))
        assertFalse("no unreplaced template marker", text.contains("\$MAX_"))
    }

    @Test
    fun `the step-limit entry has the shape OpenCode reads and grants only the question permission`() {
        val entry = CustomModeAgentConfig.entry(40)
        assertEquals("primary", entry.getString("mode"))
        assertEquals(40, entry.getInt("steps"))
        val perms = entry.getJSONArray("permissions")
        assertEquals(1, perms.length())
        assertEquals("question", perms.getJSONObject(0).getString("action"))
        assertEquals("allow", perms.getJSONObject(0).getString("effect"))
        assertEquals("arena-cmode_x", CustomModeAgentConfig.agentKey("cmode_x"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a step limit outside 1 to 200 is refused by the builder`() {
        CustomModeAgentConfig.entry(0)
    }
}
