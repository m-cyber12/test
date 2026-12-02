package ai.opencode.android.client

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Slice 5, Phase B (2026-12-02): the model proposes a custom mode through a tool; the user approves it in the app.
 *
 * The tool is `propose_mode` on the app's local MCP server `arena_modes`, so OpenCode names it
 * `arena_modes_propose_mode`. The tool records nothing and changes nothing. The app reads the completed call from the
 * transcript and shows it as a proposal. The mode is saved only when the user presses Save.
 *
 * What a proposal may set: name, instructions, step limit, senior-engineer switch, and the id of an existing custom
 * mode to change. No permission, network or file key exists, so a proposal cannot widen what a mode may do.
 */
object ModeProposals {
    const val SERVER = "arena_modes"
    const val TOOL = "arena_modes_propose_mode"
    const val MAX_REASON = 300
    const val MAX_HANDLED = 500
    private const val STATUS_DONE = "completed"

    /** Reads one tool call. Pure, so it is tested on the JVM. */
    fun parse(callID: String, sessionID: String, input: String, existing: List<CustomMode>): ProposalParse {
        val obj = runCatching { JSONObject(input) }.getOrNull()
            ?: return ProposalParse.Invalid(callID, sessionID, CustomModeRefusal.PROPOSAL_UNREADABLE)
        val name = obj.optString("name", "").trim()
        val instructions = obj.optString("instructions", "")
        val modeID = obj.optString("mode_id", "").trim().ifEmpty { null }
        val reason = obj.optString("reason", "").trim().take(MAX_REASON)
        val steps: Int? = if (!obj.has("steps") || obj.isNull("steps")) {
            null
        } else {
            val n = (obj.opt("steps") as? Number)?.toDouble()
            if (n == null || n % 1.0 != 0.0 || n > Int.MAX_VALUE || n < Int.MIN_VALUE) {
                return ProposalParse.Invalid(callID, sessionID, CustomModeRefusal.STEPS_OUT_OF_RANGE)
            }
            n.toInt()
        }
        val senior = obj.optBoolean("senior_engineer", false)
        if (modeID != null && existing.none { it.id == modeID }) {
            return ProposalParse.Invalid(callID, sessionID, CustomModeRefusal.NOT_FOUND)
        }
        CustomModeCodec.checkName(name, existing, editing = modeID)?.let {
            return ProposalParse.Invalid(callID, sessionID, it)
        }
        CustomModeCodec.checkSettings(instructions, steps)?.let {
            return ProposalParse.Invalid(callID, sessionID, it)
        }
        return ProposalParse.Ok(
            ModeProposal(
                callID = callID,
                sessionID = sessionID,
                name = name,
                instructions = instructions.trim(),
                steps = steps,
                seniorEngineer = senior,
                modeID = modeID,
                reason = reason,
            ),
        )
    }

    /**
     * The proposals in one session's messages that the user has not handled yet, in order. A call counts only when it
     * has completed; a failed or running call is not shown. Each call id appears once.
     */
    fun scan(messages: List<Transcript.Message>, handled: Set<String>, existing: List<CustomMode>): List<ProposalParse> {
        val out = mutableListOf<ProposalParse>()
        val seen = HashSet<String>()
        for (message in messages) {
            for (part in message.parts) {
                if (part.tool != TOOL || part.status != STATUS_DONE) continue
                if (part.callID.isBlank() || part.callID in handled || !seen.add(part.callID)) continue
                out += parse(part.callID, part.sessionID, part.input, existing)
            }
        }
        return out
    }
}

/** A proposal the user can review. [modeID] is the custom mode it changes, or null for a new mode. */
data class ModeProposal(
    val callID: String,
    val sessionID: String,
    val name: String,
    val instructions: String,
    val steps: Int?,
    val seniorEngineer: Boolean,
    val modeID: String?,
    val reason: String,
)

sealed interface ProposalParse {
    data class Ok(val proposal: ModeProposal) : ProposalParse

    /** A proposal that cannot be saved. It is shown with its reason, so the user knows why nothing was created. */
    data class Invalid(val callID: String, val sessionID: String, val why: CustomModeRefusal) : ProposalParse
}

/** The tool call id of either kind of proposal. */
fun ProposalParse.proposalCallID(): String = when (this) {
    is ProposalParse.Ok -> proposal.callID
    is ProposalParse.Invalid -> callID
}

/** Call ids the user has acted on (saved or dismissed). A handled proposal is never shown again. */
interface HandledProposalStore {
    fun all(): Set<String>
    fun add(callID: String)
}

class MemoryHandledProposalStore : HandledProposalStore {
    private val ids = LinkedHashSet<String>()

    override fun all(): Set<String> = synchronized(ids) { ids.toSet() }

    override fun add(callID: String) {
        synchronized(ids) {
            ids.add(callID)
            while (ids.size > ModeProposals.MAX_HANDLED) ids.remove(ids.first())
        }
    }
}

/** The app's store: SharedPreferences `mode_proposals`, key `handled`, a JSON array of call ids. */
class PrefsHandledProposalStore private constructor(private val prefs: SharedPreferences) : HandledProposalStore {

    private fun list(): MutableList<String> {
        val arr = runCatching { JSONArray(prefs.getString(KEY, "[]")) }.getOrNull() ?: return mutableListOf()
        return (0 until arr.length()).mapNotNullTo(mutableListOf<String>()) { arr.optString(it).takeIf { s -> s.isNotEmpty() } }
    }

    override fun all(): Set<String> = list().toSet()

    override fun add(callID: String) {
        val ids = list()
        if (callID in ids) return
        ids.add(callID)
        while (ids.size > ModeProposals.MAX_HANDLED) ids.removeAt(0)
        prefs.edit().putString(KEY, JSONArray(ids).toString()).apply()
    }

    companion object {
        private const val PREFS = "mode_proposals"
        private const val KEY = "handled"

        @Volatile
        private var instance: PrefsHandledProposalStore? = null

        fun get(context: Context): PrefsHandledProposalStore =
            instance ?: synchronized(this) {
                instance ?: PrefsHandledProposalStore(
                    context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
                ).also { instance = it }
            }
    }
}
