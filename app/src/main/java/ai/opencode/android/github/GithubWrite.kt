package ai.opencode.android.github

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** A pull request GitHub has just created: its number and its page. */
data class CreatedPull(val number: Int, val url: String)

/**
 * Writes to a GitHub repository for the Remote tab (2026-12-24, owner): a branch cut from a commit, and a pull request
 * between two branches. The token rides in a header and never in a URL, as in the reads. A refused write fails with
 * GitHub's status code and GitHub's own sentence.
 */
object GithubWrite {
    fun refsUrl(apiBase: String, fullName: String): String = GithubBranches.repoUrl(apiBase, fullName) + "/git/refs"

    fun pullsUrl(apiBase: String, fullName: String): String = GithubBranches.repoUrl(apiBase, fullName) + "/pulls"

    fun branchBody(name: String, sha: String): String =
        JSONObject().put("ref", "refs/heads/$name").put("sha", sha).toString()

    fun pullBody(title: String, head: String, base: String): String =
        JSONObject().put("title", title).put("head", head).put("base", base).toString()

    fun parsePull(json: String): CreatedPull {
        val o = JSONObject(json)
        return CreatedPull(o.optInt("number"), o.optString("html_url"))
    }

    /** GitHub's own sentence for a refusal (for example "Reference already exists"), or "" when there is none. */
    fun message(text: String): String = runCatching { JSONObject(text).optString("message") }.getOrDefault("")

    /** Cuts branch [name] from commit [sha]. Fails with GitHub's status code and sentence when GitHub refuses. */
    fun createBranch(apiBase: String, fullName: String, token: String, name: String, sha: String) {
        post(refsUrl(apiBase, fullName), token, branchBody(name, sha))
    }

    /** Opens a pull request from [head] into [base]. Fails with GitHub's status code and sentence when GitHub refuses. */
    fun createPull(
        apiBase: String,
        fullName: String,
        token: String,
        title: String,
        head: String,
        base: String,
    ): CreatedPull = parsePull(post(pullsUrl(apiBase, fullName), token, pullBody(title, head, base)))

    private fun post(url: String, token: String, body: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            GithubRepos.headers(token).forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = message(text)
                error(if (detail.isEmpty()) "GitHub answered HTTP $code" else "GitHub answered HTTP $code: $detail")
            }
            return text
        } finally {
            conn.disconnect()
        }
    }
}
