"""Bounded, redacted check-API evidence from saved Worktrees observations, not model judgments.

The complete transcript remains the artifact of record. Display limits never cap exploration.
This module makes actual Git/runtime evidence inspectable when artifact blob hosts are unavailable.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re

import agent
import ci

GIT_TOOLS = {"inspect_worktrees", "seed_local_history", "worktree_fixture"}
RUNTIME_LINE = re.compile(r"worktree|\[git\]|\[github\]", re.I)
MAX_CHARS = 18000


def report(directory: Path, project: str) -> dict:
    if project not in {"local", "github"}:
        raise ValueError("audit project must be local or github")
    review = directory / "projects" / project / "review"
    transcript_path = review / "ui-agent-transcript.json"
    if not transcript_path.is_file():
        return {"project": project, "status": "not_run", "reason": "No focused-review transcript exists; no Git pass is claimed."}
    transcript = json.loads(transcript_path.read_text())
    if not isinstance(transcript, list):
        raise ValueError("the saved review transcript must be an array")
    result = ci.read_json(review / "ui-agent-result.json")
    if not isinstance(result, dict):
        raise ValueError("the saved review result must be an object")
    observations, runtime = [], []
    for entry in transcript:
        if not isinstance(entry, dict) or not isinstance(entry.get("result"), dict):
            continue
        response = entry["result"]
        log = agent.redact(str(response.get("log", "")))
        prefix, _, tail = log.rpartition("\n")
        if entry.get("action") in GIT_TOOLS and not str(response.get("result", "")).startswith("Refused"):
            try:
                state = json.loads(tail or log)
            except ValueError:
                state = None
            if isinstance(state, dict) and state.get("project") == "ui-agent-" + project and isinstance(state.get("worktrees"), list):
                observations.append({"step": entry.get("step") if isinstance(entry.get("step"), int) else None, "tool": entry["action"],
                                     "operation": entry["args"].get("operation") if isinstance(entry.get("args"), dict) else None,
                                     "state": state, "runtime_tail": prefix[-1000:],
                                     "files": {str(key)[:40]: str(value)[:240] for key, value in
                                               (entry["observation"].items() if isinstance(entry.get("observation"), dict) else [])
                                               if key in {"screenshot", "screen", "hierarchy", "tree", "log", "controls"}}})
        lines = [line for line in log.splitlines() if RUNTIME_LINE.search(line) and not line.startswith('{"project":')]
        if lines:
            runtime.append({"step": entry.get("step") if isinstance(entry.get("step"), int) else None,
                            "action": str(entry.get("action", ""))[:80],
                            "result": agent.redact(str(response.get("result", "")))[:180], "log": "\n".join(lines)[-900:]})
    if result.get("focus") == "worktrees-functions" and not observations:
        raise ValueError("functional review recorded no successful actual-Git observations; backend coverage is unproven")
    # Preserve before/after context even in long unlimited runs; explicitly disclose omitted records.
    selected = observations[:1] + observations[-11:] if len(observations) > 12 else observations[:]
    selected_runtime = runtime[-8:]
    audit = {"project": project, "review_status": str(result.get("status", "unknown"))[:80],
             "notice": "Actual saved tool/log observations, not an independent coverage verdict. Full history is in the transcript artifact.",
             "git_observations_total": len(observations), "git_observations_omitted": len(observations) - len(selected),
             "runtime_events_total": len(runtime), "runtime_events_omitted": len(runtime) - len(selected_runtime),
             "git_observations": selected, "runtime_events": selected_runtime}
    while len(agent.redact(json.dumps(audit))) > MAX_CHARS:
        if selected_runtime:
            selected_runtime.pop(0)
            audit["runtime_events_omitted"] += 1
        elif len(selected) > 2:
            selected.pop(1)  # Always retain first and last real Git states.
            audit["git_observations_omitted"] += 1
        else:
            # One exceptionally large state stays in the full artifact; never publish broken/truncated JSON.
            audit["git_observations"] = [{"step": item["step"], "tool": item["tool"], "files": item["files"],
                                           "state_omitted": "State exceeds bounded annotation size; inspect the saved transcript."}
                                          for item in selected]
            audit["large_states_omitted"] = True
            break
    return json.loads(agent.redact(json.dumps(audit)))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--project", choices=["local", "github"], required=True)
    args = parser.parse_args(argv)
    ci.register_secrets(os.environ)
    try:
        text = json.dumps(report(args.out, args.project))
    except (OSError, ValueError) as exc:
        print("::error title=worktrees-audit::" + agent.annotation_text(agent.redact(str(exc))))
        return 1
    chunks, current, size = [], [], 0
    for char in text:
        width = len(agent.annotation_text(char))
        if size + width > 3000:
            chunks.append("".join(current))
            current, size = [], 0
        current.append(char)
        size += width
    if current:
        chunks.append("".join(current))
    for index, chunk in enumerate(chunks, 1):
        print(f"::notice title=worktrees-audit-{args.project}-{index}-{len(chunks)}::" + agent.annotation_text(chunk))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
