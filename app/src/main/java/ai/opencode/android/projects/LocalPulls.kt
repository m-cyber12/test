package ai.opencode.android.projects

import java.io.File

/**
 * 2026-12-18 (owner approved): the open pull requests of a local project, kept on the phone. A pull request asks to bring
 * the [Pull.compare] branch into [Pull.base]. The commits, files, mergeability and the merge itself come from git
 * ([PullGit]); this file keeps only what git cannot: the number, the title and the two branches.
 *
 * A merged pull request is removed from the file (2026-12-20, owner), so only open ones are kept. The file is plain
 * text, one pull request per line, tab separated, with a header line. The columns that once held the merged state and
 * merge commit stay in the line, so an older file still reads. A bad line is skipped, so a damaged file loses that
 * line and no more.
 */
object LocalPulls {

    data class Pull(
        val number: Int,
        val title: String,
        val base: String,
        val compare: String,
        val created: Long,
    )

    private const val HEADER = "opencode-pulls 1"
    private const val FIELDS = 8
    private const val OPEN = "OPEN"

    fun parse(text: String): List<Pull> =
        text.lineSequence().filter { it.isNotBlank() }.drop(1).mapNotNull { line ->
            val p = line.split('\t', limit = FIELDS)
            if (p.size < FIELDS) return@mapNotNull null
            val number = p[0].toIntOrNull() ?: return@mapNotNull null
            // Only open pull requests are read; a line from before merged ones were removed is skipped.
            if (p[1] != OPEN) return@mapNotNull null
            Pull(
                number = number,
                title = p[7],
                base = p[5],
                compare = p[6],
                created = p[2].toLongOrNull() ?: 0L,
            )
        }.toList()

    fun format(pulls: List<Pull>): String {
        val lines = listOf(HEADER) + pulls.map { p ->
            // Columns 3 and 4 are the old merge time and merge commit, kept empty so the line keeps its shape.
            listOf(p.number.toString(), OPEN, p.created.toString(), "0", "", p.base, p.compare, clean(p.title))
                .joinToString("\t")
        }
        return lines.joinToString("\n", postfix = "\n")
    }

    /** A tab or a line break in a title would break the line, so it becomes a space. */
    private fun clean(text: String): String =
        text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    fun read(file: File): List<Pull> = runCatching { parse(file.readText()) }.getOrDefault(emptyList())

    fun write(file: File, pulls: List<Pull>) {
        val folder = file.parentFile ?: return
        folder.mkdirs()
        // Written beside the file first, then renamed over it, so a cut-off write never leaves half a list.
        val tmp = File(folder, file.name + ".tmp")
        tmp.writeText(format(pulls))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    fun nextNumber(pulls: List<Pull>): Int = (pulls.maxOfOrNull { it.number } ?: 0) + 1

    /** The file for a project: under the app's files folder, named after the project with unsafe characters replaced. */
    fun fileFor(filesDir: File, project: String): File =
        File(File(filesDir, "pulls"), project.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".txt")
}
