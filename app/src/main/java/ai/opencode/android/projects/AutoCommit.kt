package ai.opencode.android.projects

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk
import java.io.File

/**
 * Owner, 2026-12-16 (option 1): after every prompt the last turn's changes are saved as a LOCAL commit on the checked-out
 * branch. The engine's snapshot cannot do this on its own: it lives in the app's data folder and never writes to the
 * project's `.git`. This never pushes, never creates a branch, and does nothing when there is no `.git` folder.
 * New files larger than [MAX_NEW_FILE_BYTES] are left out, so a stray build folder cannot become a commit.
 */
object AutoCommit {

    const val MAX_NEW_FILE_BYTES = 2L * 1024 * 1024
    const val FALLBACK_NAME = "Changes"

    /** The commit name for a prompt: its first line, trimmed to 60 characters. */
    fun nameFor(prompt: String?): String {
        val line = prompt.orEmpty().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            .replace(Regex("\\s+"), " ")
        return when {
            line.isEmpty() -> FALLBACK_NAME
            line.length > 60 -> line.take(59).trimEnd() + "…"
            else -> line
        }
    }

    /** Success is true when a commit was made, false when there was nothing to save. */
    fun commitPending(dir: File?, name: String = FALLBACK_NAME): Result<Boolean> = runCatching {
        // A linked worktree keeps its `.git` as a file, so either form counts.
        if (dir == null || !File(dir, ".git").exists()) return@runCatching false
        Git.open(dir).use { git ->
            val status = git.status().call()
            if (status.isClean) return@use false
            status.untracked
                .filter { File(dir, it).length() <= MAX_NEW_FILE_BYTES }
                .forEach { git.add().addFilepattern(it).call() }
            git.add().setUpdate(true).addFilepattern(".").call()
            val staged = git.status().call()
            if (staged.added.isEmpty() && staged.changed.isEmpty() && staged.removed.isEmpty()) return@use false
            git.commit().setMessage(name.ifBlank { FALLBACK_NAME }).call()
            true
        }
    }

    /** Debug (Diagnostics): the branch, HEAD and the pending changes of [dir]. */
    fun describe(dir: File?): String = runCatching {
        if (dir == null || !File(dir, ".git").exists()) return@runCatching "no git folder"
        Git.open(dir).use { git ->
            val st = git.status().call()
            "branch=${git.repository.branch} head=${git.repository.resolve("HEAD")?.name?.take(7) ?: "none"} " +
                "untracked=${st.untracked.size} modified=${st.modified.size + st.changed.size} " +
                "added=${st.added.size} removed=${st.removed.size + st.missing.size}"
        }
    }.getOrElse { "describe failed: ${it.javaClass.simpleName} ${it.message.orEmpty().take(120)}" }

    /** Debug: what [rev] (a branch or a commit) points at, and how many files its tree holds. */
    fun describeRef(dir: File, rev: String): String = runCatching {
        Git.open(dir).use { git ->
            val id = git.repository.resolve(rev) ?: return@use "$rev: does not resolve"
            val names = mutableListOf<String>()
            RevWalk(git.repository).use { walk ->
                val tree = walk.parseCommit(id).tree
                TreeWalk(git.repository).use { tw ->
                    tw.addTree(tree)
                    tw.isRecursive = true
                    while (tw.next()) names.add(tw.pathString)
                }
            }
            "$rev: commit ${id.name.take(7)} files=${names.size} ${names.take(6).joinToString(",")}"
        }
    }.getOrElse { "$rev: ${it.javaClass.simpleName} ${it.message.orEmpty().take(120)}" }

    /** Debug: how many files a working folder holds (its `.git` excluded), with a few names. */
    fun describeFolder(dir: File): String {
        val names = dir.walkTopDown().onEnter { it.name != ".git" }.filter { it.isFile }
            .map { it.relativeTo(dir).path }.take(200).toList()
        return "${dir.path}: files=${names.size} ${names.take(6).joinToString(",")}"
    }
}
