package ai.opencode.android.client

/** Reads the subagent tool's call part: the child session the call ran in. */
object SubagentCalls {

    /** The child session a subagent call ran in: from the tool metadata, else from the output tag. */
    fun childSessionID(part: Transcript.Part): String? {
        val fromMeta = runCatching { org.json.JSONObject(part.metadata).optString("sessionID") }.getOrDefault("")
        if (fromMeta.isNotEmpty()) return fromMeta
        return Regex("sessionID=\"([^\"]+)\"").find(part.output)?.groupValues?.get(1)
    }
}
