package ai.opencode.android.runtime

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 2026-12-09 (owner: the server does not see the project as a git repository): runs the bundled git the way the
 * server's discovery does (`git rev-parse --git-dir --git-common-dir --show-toplevel` in the project folder) and reports
 * git's own answer. The server discards git's error text when that call fails, so this is the only place the reason is
 * visible. It runs as the app's own user, which is the user the server's git runs as.
 */
object GitProbe {
    private const val TIMEOUT_SECONDS = 10L
    private const val MAX_CHARS = 240

    /** Runs the probe in [dir]. Returns one line that says what git made of the folder. */
    fun revParse(paths: RuntimePaths, dir: File, extraEnv: Map<String, String> = emptyMap()): String {
        if (!File(dir, ".git").exists()) return describe(dotGitPresent = false, exit = null, message = "")
        val git = paths.gitBinary()
        if (!git.exists()) return describe(dotGitPresent = true, exit = null, message = "bundled git is missing")
        return try {
            val pb = ProcessBuilder(
                git.absolutePath,
                "rev-parse",
                "--git-dir",
                "--git-common-dir",
                "--show-toplevel",
            ).directory(dir)
            pb.environment().apply {
                put("HOME", paths.home.absolutePath)
                put("TMPDIR", paths.tmp.absolutePath)
                put("GIT_EXEC_PATH", paths.binDir.absolutePath)
                put("PATH", paths.binDir.absolutePath + ":/system/bin")
                // 2026-12-13: the server's own git settings (safe.directory trust, identity), so the answer is the server's.
                putAll(extraEnv)
            }
            val proc = pb.start()
            val exited = proc.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!exited) {
                proc.destroyForcibly()
                return describe(dotGitPresent = true, exit = null, message = "git did not finish in time")
            }
            val stdout = proc.inputStream.bufferedReader().use { it.readText() }
            val stderr = proc.errorStream.bufferedReader().use { it.readText() }
            describe(dotGitPresent = true, exit = proc.exitValue(), message = stderr.ifBlank { stdout })
        } catch (e: Exception) {
            describe(dotGitPresent = true, exit = null, message = "git did not start: ${e.message}")
        }
    }

    /**
     * 2026-12-13: what git itself registers for the project folder: `git worktree list --porcelain`, run the way the
     * server runs it. One line: the folders git lists, or git's own message when the call fails.
     */
    fun worktreeList(paths: RuntimePaths, dir: File, extraEnv: Map<String, String> = emptyMap()): String {
        val git = paths.gitBinary()
        if (!git.exists()) return "bundled git is missing"
        return try {
            val pb = ProcessBuilder(git.absolutePath, "worktree", "list", "--porcelain").directory(dir)
            pb.environment().apply {
                put("HOME", paths.home.absolutePath)
                put("TMPDIR", paths.tmp.absolutePath)
                put("GIT_EXEC_PATH", paths.binDir.absolutePath)
                put("PATH", paths.binDir.absolutePath + ":/system/bin")
                putAll(extraEnv)
            }
            val proc = pb.start()
            if (!proc.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                proc.destroyForcibly()
                return "git worktree list did not finish in time"
            }
            val stdout = proc.inputStream.bufferedReader().use { it.readText() }
            val stderr = proc.errorStream.bufferedReader().use { it.readText() }
            if (proc.exitValue() != 0) return "git worktree list exit ${proc.exitValue()}: ${stderr.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(MAX_CHARS)}"
            val folders = stdout.lineSequence().filter { it.startsWith("worktree ") }.map { it.removePrefix("worktree ").trim() }.toList()
            "git lists ${folders.size}: ${folders.joinToString(" | ").take(MAX_CHARS)}"
        } catch (e: Exception) {
            "git worktree list did not start: ${e.message}"
        }
    }

    /** The one-line answer, with the first line of git's own message. Pure, so the wording is tested without a device. */
    fun describe(dotGitPresent: Boolean, exit: Int?, message: String): String {
        if (!dotGitPresent) return ".git folder missing in the project"
        if (exit == null) return message.ifBlank { "git did not run" }.take(MAX_CHARS)
        if (exit == 0) return "git reads the repository (exit 0)"
        val first = message.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return if (first.isEmpty()) "git exit $exit" else "git exit $exit: ${first.take(MAX_CHARS)}"
    }
}
