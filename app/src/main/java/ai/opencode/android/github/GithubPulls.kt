package ai.opencode.android.github

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/** One pull request of a GitHub repository, as the worktree sheet shows it. */
data class PullRequest(
    val number: Int,
    val title: String,
    /** The branch the pull request comes from (`head.ref`). */
    val head: String,
    /** GitHub's state: "open" or "closed". */
    val state: String,
    val merged: Boolean,
    /** The pull request's page on GitHub (`html_url`). */
    val url: String,
)

/**
 * Read-only pull request status for the worktree sheet (owner: "PR status first"). The token is the connector token
 * the app already keeps; it rides in a header and never in a URL.
 */
object GithubPulls {

    /** The newest 30 pull requests of any state, most recently updated first. */
    fun listUrl(apiBase: String, fullName: String): String =
        apiBase.trimEnd('/') + "/repos/" + fullName + "/pulls?state=all&sort=updated&direction=desc&per_page=30"

    fun parse(json: String): List<PullRequest> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PullRequest(
                number = o.optInt("number"),
                title = o.optString("title"),
                head = o.optJSONObject("head")?.optString("ref") ?: "",
                state = o.optString("state"),
                // GitHub sends merged_at as JSON null until the merge; optString would read that as the text "null".
                merged = !o.isNull("merged_at") && o.optString("merged_at").isNotEmpty(),
                url = o.optString("html_url"),
            )
        }
    }

    /** Fetches the repository's recent pull requests. Fails with GitHub's status code when the request is refused. */
    fun fetch(apiBase: String, fullName: String, token: String): List<PullRequest> {
        val conn = (URL(listUrl(apiBase, fullName)).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            GithubRepos.headers(token).forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            if (code != 200) error("GitHub answered HTTP $code")
            return parse(conn.inputStream.bufferedReader().readText())
        } finally {
            conn.disconnect()
        }
    }
}
