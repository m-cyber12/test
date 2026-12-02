package ai.opencode.android.workflow

import org.json.JSONArray
import org.json.JSONObject

/**
 * Workflow mode (2026-11-27, owner): a switch that works with Build and Plan. When it is on,
 * every prompt carries the manager rules and the worker list (2026-11-28, owner: "rules added to
 * each message", and the manager runs several workers at one time). The workers themselves are
 * `agents` entries in the global OpenCode config - subagents with id `wf-<name>`, a description
 * `name: duty` and their own model - so OpenCode runs them through its `subagent` tool.
 *
 * The model may also propose workers: it ends a reply with a `<workers>` JSON list, and the app
 * saves them when the owner's "let the model add workers" option is on. Both blocks are hidden
 * from the chat view ([stripBlocks]).
 *
 * Pure Kotlin (org.json only) so the JVM tests can check every rule.
 */
/** One worker. [variant] is the thinking level of its model ("" = the model's default). */
data class Worker(val name: String, val duty: String, val model: String, val variant: String = "")

object WorkflowAgents {
    /** Worker agent ids are `wf-<slug of the name>`. */
    const val PREFIX = "wf-"

    /** Kept only so an older config's manager entry is removed the next time workers are saved. */
    const val LEGACY_MANAGER = "workflow"

    const val MAX_WORKERS = 8
    const val NAME_MAX = 40
    const val DUTY_MAX = 600

    const val RULES_OPEN = "<workflow-rules>"
    const val RULES_CLOSE = "</workflow-rules>"
    const val WORKERS_OPEN = "<workers>"
    const val WORKERS_CLOSE = "</workers>"

    private val rulesBlock = Regex("(?s)<workflow-rules>.*?</workflow-rules>\\s*")
    private val workersBlock = Regex("(?s)<workers>.*?</workers>")

    /** The agent id a worker is registered under. Two names that map to one id are refused. */
    fun idFor(name: String): String {
        val slug = name.trim().lowercase()
            .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
            .joinToString("")
            .split('-')
            .filter { it.isNotEmpty() }
            .joinToString("-")
            .take(32)
            .trimEnd('-')
        return PREFIX + slug.ifEmpty { "worker" }
    }

    /** Why these workers cannot be saved. Empty when they can. */
    fun problems(workers: List<Worker>): List<String> {
        val out = ArrayList<String>()
        if (workers.size > MAX_WORKERS) out.add("at most $MAX_WORKERS workers")
        val ids = HashSet<String>()
        for (w in workers) {
            val name = w.name.trim()
            if (name.isEmpty()) out.add("a worker has no name")
            if (name.length > NAME_MAX) out.add("a name is longer than $NAME_MAX characters")
            if (name.contains(':')) out.add("a name cannot contain ':' ($name)")
            if (w.duty.trim().isEmpty()) out.add("$name has no duty")
            if (w.duty.trim().length > DUTY_MAX) out.add("the duty of $name is longer than $DUTY_MAX characters")
            if (!validModel(w.model)) out.add("$name has no model")
            if (name.isNotEmpty() && !ids.add(idFor(name))) out.add("two workers would share the id of $name")
        }
        return out
    }

    /** `provider/model`: one slash, not at either end, no spaces. */
    fun validModel(model: String): Boolean =
        model.count { it == '/' } == 1 &&
            model.indexOf('/') > 0 &&
            !model.endsWith("/") &&
            model.none { it.isWhitespace() }

    /** What the manager reads in the subagent list: `name: duty`. */
    fun description(w: Worker): String = "${w.name.trim()}: ${w.duty.trim()}"

    /**
     * The rules sent with every prompt while workflow is on. [models] are the starred models a
     * proposed worker may use (the owner's model menu list).
     */
    fun managerRules(workers: List<Worker>, models: List<String>): String = buildString {
        appendLine("You are the manager of a team of workers. Split the request into parts and give each part")
        appendLine("to the worker whose duty fits. Use the subagent tool for that (the agent is the id in brackets).")
        appendLine("Several workers can run at one time: when parts do not depend on each other, start all of their")
        appendLine("workers in the same reply. Wait for the results only when one part needs another.")
        appendLine("Give each worker a complete task: the goal, the files, and what to report back. A worker starts")
        appendLine("with no memory of this chat. Check each result, send back what failed, then report one clear")
        appendLine("answer and say which worker did what.")
        appendLine()
        if (workers.isEmpty()) {
            appendLine("You have no workers yet. Do the work yourself.")
        } else {
            appendLine("Your workers:")
            for (w in workers) appendLine("- ${w.name.trim()} [${idFor(w.name)}]: ${w.duty.trim()}")
        }
        appendLine()
        // 2026-11-29 (owner): the model used the subagent tool to "create" a worker. Creating is
        // done only by the block below; the subagent tool runs only a worker that is listed.
        appendLine("Never use the subagent tool to create, change or remove a worker. The subagent tool only runs a worker listed above.")
        appendLine("To add a worker, end your reply with one block, and the app saves the workers:")
        appendLine("$WORKERS_OPEN[{\"name\": \"...\", \"duty\": \"...\", \"model\": \"provider/model\"}]$WORKERS_CLOSE")
        appendLine("Use a model from this list only: ${models.joinToString(", ").ifEmpty { "none (do not add workers)" }}.")
        appendLine("Add a worker only when a part of the work keeps coming back and no worker fits it.")
    }.trim()

    /** The prompt text with the rules in front. Any rules block already in [text] is replaced. */
    fun withRules(text: String, workers: List<Worker>, models: List<String>): String =
        "$RULES_OPEN\n${managerRules(workers, models)}\n$RULES_CLOSE\n\n${stripBlocks(text)}"

    /** The text as the chat shows it: the rules and any worker block are removed. */
    fun stripBlocks(text: String): String =
        ai.opencode.android.client.ModeBlocks.strip(
            text.replace(rulesBlock, "").replace(workersBlock, "").replace(ai.opencode.android.client.GitHubAccess.block, ""),
        ).trim()

    /**
     * The workers a reply proposes, from its last `<workers>` block. Entries missing a name, a
     * duty or a model are skipped; the caller checks the rest with [problems].
     */
    fun proposed(text: String): List<Worker> {
        val open = text.lastIndexOf(WORKERS_OPEN)
        if (open < 0) return emptyList()
        val close = text.indexOf(WORKERS_CLOSE, open)
        if (close < 0) return emptyList()
        val array = runCatching { JSONArray(text.substring(open + WORKERS_OPEN.length, close).trim()) }
            .getOrNull() ?: return emptyList()
        val out = ArrayList<Worker>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            val duty = o.optString("duty").trim()
            val model = o.optString("model").trim()
            if (name.isEmpty() || duty.isEmpty() || model.isEmpty()) continue
            out.add(Worker(name, duty, model, o.optString("variant").trim()))
        }
        return out
    }

    /**
     * The `agents` entries the app writes for [workers]: one subagent per worker. Empty when there
     * are no workers.
     */
    fun additions(workers: List<Worker>): JSONObject {
        val out = JSONObject()
        for (w in workers) {
            out.put(
                idFor(w.name),
                JSONObject()
                    .put("mode", "subagent")
                    .put("description", description(w))
                    .put("model", w.model.trim())
                    .put("system", workerPrompt(w)),
            )
            if (w.variant.isNotBlank()) out.optJSONObject(idFor(w.name))?.put("variant", w.variant.trim())
        }
        return out
    }

    fun workerPrompt(w: Worker): String =
        "You are ${w.name.trim()}, one worker in a team. Your duty: ${w.duty.trim()}. " +
            "Do only this duty. Use the files and tools you have, then report in a few short sentences " +
            "what you did and what is left."

    /** True for the keys the app owns. */
    fun owned(key: String): Boolean = key == LEGACY_MANAGER || key.startsWith(PREFIX)

    /**
     * The new `agents` object: every entry the app does not own is kept as it was, then the
     * app's [additions] are added. Workers removed in the editor disappear this way.
     */
    fun mergeAgents(existing: JSONObject, additions: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = existing.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (!owned(k)) out.put(k, existing.get(k))
        }
        val add = additions.keys()
        while (add.hasNext()) {
            val k = add.next()
            out.put(k, additions.get(k))
        }
        return out
    }

    /**
     * The workers in the config, read back from `agents`. Only subagents with the app's prefix
     * and a `name: duty` description count, so a hand-written agent is never shown as a worker.
     * Sorted by name, because JSON keys carry no order.
     */
    fun fromConfig(agents: JSONObject?): List<Worker> {
        if (agents == null) return emptyList()
        val out = ArrayList<Worker>()
        val keys = agents.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (!k.startsWith(PREFIX)) continue
            val a = agents.optJSONObject(k) ?: continue
            if (a.optString("mode") != "subagent") continue
            val desc = a.optString("description")
            val split = desc.indexOf(": ")
            if (split <= 0) continue
            out.add(
                Worker(
                    name = desc.substring(0, split),
                    duty = desc.substring(split + 2),
                    model = modelOf(a),
                    variant = a.optString("variant").trim(),
                ),
            )
        }
        return out.sortedBy { it.name }
    }

    /** The model as `provider/model`, whether the config stores it as text or as an object. */
    private fun modelOf(a: JSONObject): String {
        // Check the object form first: optString on an object returns its JSON text, not "".
        a.optJSONObject("model")?.let { obj ->
            val p = obj.optString("providerID")
            val m = obj.optString("modelID")
            return if (p.isEmpty() || m.isEmpty()) "" else "$p/$m"
        }
        return a.optString("model")
    }
}
