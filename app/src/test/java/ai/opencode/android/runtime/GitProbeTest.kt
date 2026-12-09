package ai.opencode.android.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class GitProbeTest {
    @Test
    fun aFolderWithoutDotGitSaysSo() {
        assertEquals(".git folder missing in the project", GitProbe.describe(dotGitPresent = false, exit = null, message = ""))
    }

    @Test
    fun aGitRefusalShowsItsFirstLine() {
        assertEquals(
            "git exit 128: fatal: detected dubious ownership in repository at '/x'",
            GitProbe.describe(
                dotGitPresent = true,
                exit = 128,
                message = "fatal: detected dubious ownership in repository at '/x'\n\nTo add an exception...\n",
            ),
        )
    }

    @Test
    fun aSuccessfulRevParseSaysGitReadsIt() {
        assertEquals("git reads the repository (exit 0)", GitProbe.describe(dotGitPresent = true, exit = 0, message = "/x/.git"))
    }

    @Test
    fun aGitThatDoesNotRunSaysWhy() {
        assertEquals("git did not start: boom", GitProbe.describe(dotGitPresent = true, exit = null, message = "git did not start: boom"))
        assertEquals("git did not run", GitProbe.describe(dotGitPresent = true, exit = null, message = ""))
    }
}
