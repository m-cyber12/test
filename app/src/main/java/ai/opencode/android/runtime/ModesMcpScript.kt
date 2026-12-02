package ai.opencode.android.runtime

/**
 * Slice 5, Phase B (2026-12-02): the local MCP server that gives the model the `propose_mode` tool.
 *
 * The app writes this script into the global config folder at each start, and wires it into `config.json` as the MCP
 * server `arena_modes` (see [EnvironmentBrief]). It has no dependencies and no network access. It records nothing: the
 * tool answers that the proposal is with the user, and the app shows it for approval. A mode changes only when the user
 * presses Save.
 *
 * Plain JavaScript, newline-delimited JSON-RPC over stdio (MCP stdio transport). Keep it free of dollar signs and of
 * triple quotes: it is a Kotlin raw string.
 */
object ModesMcpScript {
    const val FILE_NAME = "arena-modes.mjs"

    /** Limits the app enforces again on save. The tool checks them first, so the model can fix a call. */
    const val MAX_NAME = 40
    const val MAX_INSTRUCTIONS = 4000
    const val MAX_REASON = 300
    const val MIN_STEPS = 1
    const val MAX_STEPS = 200

    val TEXT: String = """
// Arena modes MCP server. Written by the OpenCode Android app at every start: do not edit.
// One tool, propose_mode. It records nothing and changes nothing. The app shows the proposal to the
// user, and a mode is saved only when the user presses Save in the app.
import { createInterface } from "node:readline";

const SUPPORTED_VERSIONS = ["2025-06-18", "2025-03-26", "2024-11-05"];
const LIMITS = { name: $MAX_NAME, instructions: $MAX_INSTRUCTIONS, reason: $MAX_REASON, steps_min: $MIN_STEPS, steps_max: $MAX_STEPS };

const TOOL = {
  name: "propose_mode",
  description:
    "Propose a custom mode for the user to approve. Nothing is created or changed until the user presses Save in the app. " +
    "Call it only when the user asks for a new mode or for a change to one. Give a short name, the full instructions, " +
    "and one sentence of reason. To change an existing custom mode, pass its mode_id.",
  inputSchema: {
    type: "object",
    properties: {
      name: { type: "string", maxLength: LIMITS.name, description: "Short name, unique among the user's modes." },
      instructions: {
        type: "string",
        maxLength: LIMITS.instructions,
        description: "Instructions added to every message in this mode.",
      },
      steps: {
        type: "integer",
        minimum: LIMITS.steps_min,
        maximum: LIMITS.steps_max,
        description: "Optional step limit for the mode's turns. Leave out for the default.",
      },
      senior_engineer: {
        type: "boolean",
        description: "Optional. Adds the senior-engineer working rules to every message in this mode.",
      },
      mode_id: {
        type: "string",
        description: "Optional. The id of an existing custom mode to change. Leave out to propose a new mode.",
      },
      reason: { type: "string", maxLength: LIMITS.reason, description: "Why this mode helps, in one sentence." },
    },
    required: ["name", "instructions", "reason"],
    additionalProperties: false,
  },
};

function send(message) {
  process.stdout.write(JSON.stringify(message) + "\n");
}

function reply(id, result) {
  send({ jsonrpc: "2.0", id, result });
}

function fail(id, code, message) {
  send({ jsonrpc: "2.0", id, error: { code, message } });
}

function textResult(text, isError) {
  return { content: [{ type: "text", text }], isError };
}

function checkCall(args) {
  const problems = [];
  if (typeof args.name !== "string" || args.name.trim() === "") {
    problems.push("name is required");
  } else if (args.name.trim().length > LIMITS.name) {
    problems.push("name is longer than " + LIMITS.name + " characters");
  }
  if (typeof args.instructions !== "string") {
    problems.push("instructions is required");
  } else if (args.instructions.length > LIMITS.instructions) {
    problems.push("instructions is longer than " + LIMITS.instructions + " characters");
  }
  if (typeof args.reason !== "string") {
    problems.push("reason is required");
  } else if (args.reason.length > LIMITS.reason) {
    problems.push("reason is longer than " + LIMITS.reason + " characters");
  }
  if (args.steps !== undefined && !(Number.isInteger(args.steps) && args.steps >= LIMITS.steps_min && args.steps <= LIMITS.steps_max)) {
    problems.push("steps must be a whole number from " + LIMITS.steps_min + " to " + LIMITS.steps_max);
  }
  if (args.senior_engineer !== undefined && typeof args.senior_engineer !== "boolean") {
    problems.push("senior_engineer must be true or false");
  }
  if (args.mode_id !== undefined && (typeof args.mode_id !== "string" || args.mode_id.trim() === "")) {
    problems.push("mode_id must be the id of an existing custom mode");
  }
  return problems;
}

function callTool(args) {
  const problems = checkCall(args);
  if (problems.length > 0) {
    return textResult("Not sent. Fix these and call again: " + problems.join("; ") + ".", true);
  }
  return textResult(
    "Sent to the user for approval. The mode is not active yet: the user must press Save in the app. " +
      "Do not say that the mode exists until the user confirms it.",
    false,
  );
}

const lines = createInterface({ input: process.stdin });
lines.on("line", (line) => {
  if (line.trim() === "") return;
  let message;
  try {
    message = JSON.parse(line);
  } catch {
    fail(null, -32700, "Parse error");
    return;
  }
  // Notifications carry no id and get no reply. Responses from the client are not expected.
  if (typeof message.method !== "string") return;
  const isRequest = message.id !== undefined;
  switch (message.method) {
    case "initialize": {
      const asked = message.params && message.params.protocolVersion;
      const version = SUPPORTED_VERSIONS.includes(asked) ? asked : SUPPORTED_VERSIONS[0];
      if (isRequest) {
        reply(message.id, {
          protocolVersion: version,
          capabilities: { tools: {} },
          serverInfo: { name: "arena_modes", version: "1" },
        });
      }
      break;
    }
    case "ping":
      if (isRequest) reply(message.id, {});
      break;
    case "tools/list":
      if (isRequest) reply(message.id, { tools: [TOOL] });
      break;
    case "tools/call": {
      if (!isRequest) break;
      const params = message.params || {};
      if (params.name !== TOOL.name) {
        reply(message.id, textResult("Unknown tool: " + String(params.name), true));
        break;
      }
      reply(message.id, callTool(params.arguments || {}));
      break;
    }
    default:
      if (isRequest) fail(message.id, -32601, "Method not found: " + message.method);
  }
});
""".trimIndent() + "\n"
}
