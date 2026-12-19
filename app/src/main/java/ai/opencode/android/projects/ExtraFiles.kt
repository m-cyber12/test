package ai.opencode.android.projects

import java.io.File

/**
 * Files in the main folder that no commit holds (2026-12-19, owner: "the user added files by hand; an older commit cannot
 * know about them").
 *
 * Analysis. Before a worktree is made, the snapshot commits every change to the checked-out branch, so a commit already
 * holds the whole folder, with two exceptions the snapshot skips on purpose: files git ignores (build output, caches,
 * dependencies) and files over 2 MB. Those, and only those, are what a worktree made from a commit cannot have. The
 * owner's toggle therefore carries exactly these files, and it appears only when there are some. Tracked files always
 * come from the commit, so an old commit is never mixed with today's versions of its files, and the toggle never
 * overwrites a file the worktree already has.
 *
 * Large projects: the search lists folders, not every file, and sizes are measured with a cap. Above
 * [MAX_COPY_BYTES] the toggle is shown but cannot be used, so a phone never copies a dependency folder by accident.
 */
object ExtraFiles {
    /** Above this total the copy is refused: the toggle shows the size and stays off. */
    const val MAX_COPY_BYTES: Long = 200L * 1024L * 1024L

    /**
     * The entries that no commit holds: a file's path, or a folder's path ending in "/", both relative to the main folder.
     * [bytes] is the total size, measured up to just past [MAX_COPY_BYTES]; [tooLarge] says the copy is refused.
     */
    data class Found(val entries: List<String>, val bytes: Long) {
        val count: Int get() = entries.size
        val empty: Boolean get() = entries.isEmpty()
        val tooLarge: Boolean get() = bytes > MAX_COPY_BYTES
    }

    /** The result of a copy: how many files were written, and how many could not be (a file the worktree already has is kept). */
    data class Copied(val copied: Int, val failed: Int)

    /** Finds the ignored and untracked entries of [dir]. A git failure is returned, never read as "nothing extra". */
    fun find(runner: WorktreeMerge.Runner, dir: File): Result<Found> {
        val ignored = runner.run(
            dir,
            listOf("ls-files", "-z", "-o", "-i", "--exclude-standard", "--directory", "--no-empty-directory"),
        )
        if (!ignored.ok) return Result.failure(IllegalStateException(problemOf(ignored)))
        val untracked = runner.run(
            dir,
            listOf("ls-files", "-z", "-o", "--exclude-standard", "--directory", "--no-empty-directory"),
        )
        if (!untracked.ok) return Result.failure(IllegalStateException(problemOf(untracked)))
        val entries = (names(ignored.out) + names(untracked.out)).distinct().sorted()
        var total = 0L
        for (entry in entries) {
            total += sizeOf(File(dir, entry), cap = MAX_COPY_BYTES - total)
            if (total > MAX_COPY_BYTES) break
        }
        return Result.success(Found(entries, total))
    }

    /**
     * Copies [entries] from [from] into [to]. A file the target already has is kept, never replaced, so a file that the
     * chosen commit tracks always keeps the commit's version. Folders are copied file by file.
     */
    fun copy(from: File, to: File, entries: List<String>): Copied {
        var copied = 0
        var failed = 0
        for (entry in entries) {
            val source = File(from, entry)
            if (entry.endsWith("/")) {
                if (!source.isDirectory) continue
                for (file in source.walkTopDown()) {
                    if (!file.isFile) continue
                    val rel = file.relativeTo(from).path
                    if (copyOne(file, File(to, rel))) copied++ else failed++
                }
            } else if (source.isFile) {
                if (copyOne(source, File(to, entry))) copied++ else failed++
            }
        }
        return Copied(copied, failed)
    }

    /** One file. False when the target exists or the copy fails; the reason is not needed by the caller. */
    private fun copyOne(source: File, target: File): Boolean = runCatching {
        if (target.exists()) return@runCatching false
        target.parentFile?.mkdirs()
        source.copyTo(target, overwrite = false)
        true
    }.getOrDefault(false)

    /** The size of a file, or of a folder's files up to [cap]: the walk stops once the total passes the cap. */
    private fun sizeOf(file: File, cap: Long): Long {
        if (file.isFile) return file.length()
        if (!file.isDirectory) return 0L
        var total = 0L
        for (f in file.walkTopDown()) {
            if (f.isFile) total += f.length()
            if (total > cap) break
        }
        return total
    }

    /** The NUL-separated names of `git ls-files -z`. */
    private fun names(text: String): List<String> = text.split('\u0000').filter { it.isNotEmpty() }

    private fun problemOf(r: WorktreeMerge.Run): String = r.err.ifBlank { r.out }.trim().ifEmpty { "git exit ${r.code}" }.take(240)
}
