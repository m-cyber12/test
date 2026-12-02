package ai.opencode.android.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GlobalMemorySwitchTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun memory(): ProjectMemory = ProjectMemory(workspacesRoot = tmp.newFolder("ws"), globalRulesDir = tmp.newFolder("cfg"))

    @Test
    fun offKeepsTheFileAndOnRestoresIt() {
        val mem = memory()
        mem.writeGlobal("my name is Ana")
        assertTrue(mem.setGlobalActive(false))
        assertFalse(mem.hasGlobal())
        assertTrue(mem.hasParkedGlobal())
        assertEquals("", mem.readGlobal())
        assertTrue(mem.setGlobalActive(true))
        assertTrue(mem.hasGlobal())
        assertFalse(mem.hasParkedGlobal())
        assertEquals("my name is Ana", mem.readGlobal())
    }

    @Test
    fun repeatedCallsAreHarmless() {
        val mem = memory()
        mem.writeGlobal("rules")
        assertTrue(mem.setGlobalActive(true))
        assertTrue(mem.setGlobalActive(false))
        assertTrue(mem.setGlobalActive(false))
        assertTrue(mem.hasParkedGlobal())
        assertEquals("rules", mem.parkedGlobalFile().readText().trim())
    }

    @Test
    fun turningOffWithNoFileDoesNothing() {
        val mem = memory()
        assertTrue(mem.setGlobalActive(false))
        assertTrue(mem.setGlobalActive(true))
        assertFalse(mem.hasGlobal())
        assertFalse(mem.hasParkedGlobal())
    }

    @Test
    fun theLiveFileWinsOverAStaleParkedCopy() {
        val mem = memory()
        mem.writeGlobal("new")
        mem.parkedGlobalFile().writeText("old")
        assertTrue(mem.setGlobalActive(false))
        assertEquals("new", mem.parkedGlobalFile().readText().trim())
        assertFalse(mem.hasGlobal())
    }
}
