package ai.opencode.android.github

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

/** One branch of a GitHub repository, as the Remote tab lists it. [sha] is the commit the branch points at. */
data class RemoteBranch(val name: String, val sha: String)

/** A branch's newest commit: its first message line, its author, and when it was made (epoch seconds, 0 if unknown). */
data class RemoteCommit(val sha: String, val message: String, val author: String, val date: Long)

/** The branches of a repository, and the branch GitHub makes the default. */
data class RemoteListing(val defaultBranch: String, val branches: List<RemoteBranch>)

/** A branch measured against the default branch, with its newest commit. [lastCommit] is null when GitHub has none. */
data class RemoteDetail(val lastCommit: RemoteCommit?, val ahead: Int, val behind: Int)

/**
 * Read-only branch data for the Remote tab (2026-12-24, owner). The same rules as [GithubPulls]: the token rides in a
 * header and never in a URL, and a refused request fails with GitHub's status code.
 */
object GithubBranches {

    /** GitHub's largest page; a shorter page is the last one. */
    private const val PAGE_SIZE = 100
    /** A safety stop: 50 pages, 5,000 branches. */
    private const val MAX_PAGES = 50

    private fun root(apiBase: String): String = apiBase.trimEnd('/')

    fun repoUrl(apiBase: String, fullName: String): String = root(apiBase) + "/repos/" + fullName

    /** The repository's branches, one page of [PAGE_SIZE] at a time (see [fetch]). */
    fun listUrl(apiBase: String, fullName: String): String = repoUrl(apiBase, fullName) + "/branches?per_page=100"

    /** How far [headBranch] is ahead of and behind [baseBranch]. Slashes in branch names stay as they are. */
    fun compareUrl(apiBase: String, fullName: String, baseBranch: String, headBranch: String): String =
        repoUrl(apiBase, fullName) + "/compare/" + segment(baseBranch) + "..." + segment(headBranch)

    /** The newest commit of [branch]: the first entry of its history. */
    fun lastCommitUrl(apiBase: String, fullName: String, branch: String): String =
        repoUrl(apiBase, fullName) + "/commits?sha=" + encode(branch) + "&per_page=1"

    private fun encode(name: String): String = URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    private fun segment(name: String): String = encode(name).replace("%2F", "/")

    fun parseDefaultBranch(json: String): String = JSONObject(json).optString("default_branch")

    fun parseBranches(json: String): List<RemoteBranch> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            RemoteBranch(
                name = o.optString("name"),
                sha = o.optJSONObject("commit")?.optString("sha").orEmpty(),
            )
        }
    }

    /** Ahead and behind counts from a compare reply, as (ahead, behind). */
    fun parseCompare(json: String): Pair<Int, Int> {
        val o = JSONObject(json)
        return o.optInt("ahead_by") to o.optInt("behind_by")
    }

    /** The newest commit from a commits reply, or null when the list is empty. */
    fun parseLastCommit(json: String): RemoteCommit? {
        val o = JSONArray(json).optJSONObject(0) ?: return null
        val commit = o.optJSONObject("commit") ?: return null
        val author = commit.optJSONObject("author")
        return RemoteCommit(
            sha = o.optString("sha"),
            message = commit.optString("message").lineSequence().firstOrNull().orEmpty(),
            author = author?.optString("name").orEmpty(),
            date = parseDate(author?.optString("date").orEmpty()),
        )
    }

    /** An ISO 8601 time from GitHub as epoch seconds; 0 when it cannot be read. */
    fun parseDate(text: String): Long = runCatching { Instant.parse(text).epochSecond }.getOrDefault(0L)

    /** The repository's default branch and its branches. */
    fun fetch(apiBase: String, fullName: String, token: String): RemoteListing {
        val defaultBranch = parseDefaultBranch(get(repoUrl(apiBase, fullName), token))
        // Every page is read, so the branch picker lists every branch of the repository.
        val branches = mutableListOf<RemoteBranch>()
        for (page in 1..MAX_PAGES) {
            val batch = parseBranches(get(listUrl(apiBase, fullName) + "&page=$page", token))
            branches += batch
            if (batch.size < PAGE_SIZE) break
        }
        return RemoteListing(defaultBranch, branches)
    }

    /** One branch against the default branch: its newest commit and how far it is ahead and behind. */
    fun detail(apiBase: String, fullName: String, token: String, defaultBranch: String, branch: String): RemoteDetail {
        val (ahead, behind) = parseCompare(get(compareUrl(apiBase, fullName, defaultBranch, branch), token))
        val last = parseLastCommit(get(lastCommitUrl(apiBase, fullName, branch), token))
        return RemoteDetail(last, ahead, behind)
    }

    private fun get(url: String, token: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            GithubRepos.headers(token).forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            if (code != 200) error("GitHub answered HTTP $code")
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }
}
