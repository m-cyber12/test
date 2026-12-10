package ai.opencode.android.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Reads a snapshot tree with a real git (host git; skipped when none is installed). */
class SnapshotReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun git(dir: File, vararg args: String): String {
        val p = ProcessBuilder(listOf("git") + args.toList()).directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")} failed: $out" }
        return out.trim()
    }

    @Test
    fun extractWritesTheTreeAndLeavesTheSnapshotRepoAlone() {
        assumeTrue(File("/usr/bin/git").exists() || File("/usr/local/bin/git").exists())
        val gitBin = File(if (File("/usr/bin/git").exists()) "/usr/bin/git" else "/usr/local/bin/git")
        val work = tmp.newFolder("work")
        File(work, "a.txt").writeText("one")
        File(work, "sub").mkdirs()
        File(work, "sub/b.txt").writeText("two")
        // A snapshot-like store: <base>/<project>/<repo>, with the work tree's files as one tree.
        val repo = File(tmp.root, "snapshot/proj/wt").apply { mkdirs() }
        git(repo, "init", "-q", "--bare", ".")
        git(work, "--git-dir=${repo.absolutePath}", "--work-tree=${work.absolutePath}", "add", "-A")
        val tree = git(work, "--git-dir=${repo.absolutePath}", "--work-tree=${work.absolutePath}", "write-tree")
        val before = File(repo, "index").let { if (it.exists()) it.readBytes().size else -1 }

        val base = File(tmp.root, "snapshot")
        val found = SnapshotReader.findRepo(gitBin, emptyMap(), base, tree)
        assertNotNull(found)
        assertNull(SnapshotReader.findRepo(gitBin, emptyMap(), base, "0".repeat(40)))

        val into = tmp.newFolder("fork")
        SnapshotReader.extract(gitBin, emptyMap(), repo, tree, into, File(tmp.root, "idx-test"))
        assertEquals("one", File(into, "a.txt").readText())
        assertEquals("two", File(into, "sub/b.txt").readText())
        // The store's own index file is not written by a read.
        assertEquals(before, File(repo, "index").let { if (it.exists()) it.readBytes().size else -1 })
    }
}
