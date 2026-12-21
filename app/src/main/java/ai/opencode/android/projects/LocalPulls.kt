package ai.opencode.android.projects

import java.io.File

/**
 * 2026-12-18 (owner approved): the open pull requests of a local project, kept on the phone. A pull request asks to bring
 * the [Pull.compare] branch into [Pull.base]. The commits, files, mergeability and the merge itself come from git
 * ([PullGit]); this file keeps only what git cannot: the number, the title and the two branches.
 *
 * A pull request is open, closed or merged (2026-12-21, owner): closing keeps it, and a closed or merged one leaves
 * the list by itself [KEEP_CLOSED_MS] after it was closed, or when the owner removes it from history. The file is plain
 * text, one pull request per line, tab separated, with a header line. A bad line is skipped, so a damaged file loses
 * that line and no more.
 */
object LocalPulls {

    enum class State { OPEN, CLOSED, MERGED }

    /** [closed] is when the pull request was closed or merged, 0 when it is open or that time is not known. */
    data class Pull(
        val number: Int,
        val title: String,
        val base: String,
        val compare: String,
        val created: Long,
        val state: State = State.OPEN,
        val closed: Long = 0L,
    )

    /** A closed or merged pull request leaves the list this long after it was closed (owner, 2026-12-21: 90 days). */
    const val KEEP_CLOSED_MS = 90L * 24 * 60 * 60 * 1000

    private const val HEADER = "opencode-pulls 1"
    private const val FIELDS = 8

    fun parse(text: String): List<Pull> =
        text.lineSequence().filter { it.isNotBlank() }.drop(1).mapNotNull { line ->
            val p = line.split('\t', limit = FIELDS)
            if (p.size < FIELDS) return@mapNotNull null
            val number = p[0].toIntOrNull() ?: return@mapNotNull null
            val state = State.values().firstOrNull { it.name == p[1] } ?: return@mapNotNull null
            Pull(
                number = number,
                title = p[7],
                base = p[5],
                compare = p[6],
                created = p[2].toLongOrNull() ?: 0L,
                state = state,
                closed = p[3].toLongOrNull() ?: 0L,
            )
        }.toList()

    fun format(pulls: List<Pull>): String {
        val lines = listOf(HEADER) + pulls.map { p ->
            // Column 4 is kept empty, so the line keeps the shape older files had.
            listOf(p.number.toString(), p.state.name, p.created.toString(), p.closed.toString(), "", p.base, p.compare, clean(p.title))
                .joinToString("\t")
        }
        return lines.joinToString("\n", postfix = "\n")
    }

    /** The pull requests that stay: every open one, and each closed or merged one not yet [KEEP_CLOSED_MS] old. */
    fun keptAt(pulls: List<Pull>, now: Long): List<Pull> =
        pulls.filterNot { it.state != State.OPEN && it.closed > 0 && now - it.closed > KEEP_CLOSED_MS }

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
