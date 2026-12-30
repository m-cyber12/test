#!/usr/bin/env python3
"""Read-only diagnostics from an EXISTING UI-agent artifact; never request a model or drive Android.

Saved artifacts are untrusted data. Only sizes, numeric counters and allowlisted statuses leave this
reader; no response text, logs, source excerpts, commands or credentials are republished. A recovered
or parseable response is NOT an accepted judgment and cannot change the source run's result.
"""
from __future__ import annotations

import argparse
from collections import Counter
import json
import os
from pathlib import Path
import re
import subprocess
import sys

MAX_FILE_BYTES = 1_000_000
MAX_REPORT_CHARS = 18_000
USAGE_FIELDS = ("requests_attempted", "responses_with_usage", "responses_without_usage",
                "responses_with_total_tokens", "retry_wait_seconds", "http_errors", "network_errors",
                "request_seconds", "rotations", "prompt_tokens", "output_tokens", "thinking_tokens",
                "total_tokens", "cached_tokens")
STATUSES = {"passed", "failed", "blocked", "not_run", "incomplete", "error", "ready", "unavailable",
            "pending", "preparing", "in_progress", "accepted_scope", "rejected", "uncalibrated", "unverified"}
NOTICE = ("Read-only recovery of existing evidence, not another test or model request. No original "
          "result is changed; JSON parsing alone never accepts a critical judgment. Failed-request "
          "costs without usage remain unknown. Missing finish metadata cannot prove truncation.")


def existing_run_id(env):
    if env.get("GITHUB_EVENT_NAME") == "workflow_dispatch":
        value = env.get("SOURCE_RUN_ID", "")
    elif env.get("GITHUB_EVENT_NAME") == "push":
        matches = re.findall(r"\[ui-agent-evidence:([^\]]*)\]", env.get("COMMIT_MSG", ""))
        if len(matches) != 1:
            raise ValueError("Recovery needs exactly one explicit existing-run marker")
        value = matches[0]
    else:
        raise ValueError("Recovery is manual or explicitly marked push only")
    if not re.fullmatch(r"[1-9][0-9]{0,19}", value):
        raise ValueError("An explicit numeric existing source run ID is required")
    return value


def github_read(repo, endpoint):
    try:
        result = subprocess.run(["gh", "api", f"repos/{repo}/{endpoint}"], capture_output=True,
                                text=True, timeout=40, check=False)
    except subprocess.TimeoutExpired:
        raise RuntimeError("Read-only source lookup timed out; nothing was rerun") from None
    if result.returncode:
        # Raw stderr can carry a signed URL; never print it or response bodies.
        raise RuntimeError("Read-only GitHub source lookup failed; nothing was rerun")
    return json.loads(result.stdout)


def verify_source(env, out, github_output):
    run = existing_run_id(env)
    repo, branch = env.get("GITHUB_REPOSITORY", ""), env.get("GITHUB_REF_NAME", "")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo) or not branch:
        raise ValueError("Recovery requires its own explicit repository and current branch")
    source = github_read(repo, f"actions/runs/{run}")
    if (not isinstance(source, dict) or str(source.get("id")) != run or source.get("status") != "completed"
            or source.get("path") != ".github/workflows/ui-agent.yml" or source.get("head_branch") != branch
            or source.get("head_repository", {}).get("full_name") != repo
            or not re.fullmatch(r"[0-9a-f]{40,64}", str(source.get("head_sha", "")))):
        raise ValueError("Source must be a completed UI-agent run in this repository and current branch")
    index = github_read(repo, f"actions/runs/{run}/artifacts?per_page=100")
    matches = [item for item in index.get("artifacts", []) if isinstance(item, dict) and item.get("name") == "ui-agent-report"]
    if len(matches) != 1:
        raise ValueError("Source needs exactly one saved ui-agent-report artifact")
    artifact = matches[0]
    if (artifact.get("expired") is not False or type(artifact.get("id")) is not int or artifact["id"] <= 0
            or type(artifact.get("size_in_bytes")) is not int or not 0 < artifact["size_in_bytes"] <= 64_000_000):
        raise ValueError("Source artifact expired or exceeds the bounded recovery download")
    identity = {"source_run_id": run, "head_sha": source["head_sha"], "repository": repo,
                "artifact_id": artifact["id"], "artifact_bytes": artifact["size_in_bytes"],
                "source_conclusion": source.get("conclusion") if source.get("conclusion") in
                {"success", "failure", "cancelled", "timed_out", "neutral", "skipped", "action_required"} else "unknown"}
    write_json(out / "source-run.json", identity)
    with github_output.open("a", encoding="utf-8") as stream:
        stream.write(f"source_run_id={run}\nartifact_id={artifact['id']}\n")
    return identity


def saved_json(directory, name, optional=False):
    path = directory / name
    if not path.resolve().is_relative_to(directory.resolve()) or path.is_symlink():
        raise ValueError("Saved evidence escapes its input directory or is a symlink")
    if not path.exists() and optional:
        return {}, 0
    if not path.is_file() or path.stat().st_size > MAX_FILE_BYTES:
        raise ValueError("Required saved JSON is missing or exceeds the recovery size bound")
    data = path.read_bytes()
    value = json.loads(data)
    if not isinstance(value, dict):
        raise ValueError("Saved JSON must be an object")
    return value, len(data)


def numbers(value, fields):
    return {key: value[key] for key in fields if isinstance(value, dict)
            and type(value.get(key)) in (int, float) and 0 <= value[key] < 10**15}


def status(value):
    return value if isinstance(value, str) and value in STATUSES else "unknown"


def response_diagnostics(text):
    if not isinstance(text, str):
        raise ValueError("Saved judge response must contain a text response")
    result = {"characters": len(text), "utf8_bytes": len(text.encode()), "valid_json": False,
              "ends_with_closing_object": text.rstrip().endswith("}"), "judgment_accepted": False}
    try:
        parsed = json.loads(text)
    except json.JSONDecodeError as error:
        result["parse_error"] = {"message": error.msg, "position": error.pos, "line": error.lineno, "column": error.colno}
    else:
        result.update(valid_json=True, root_type=type(parsed).__name__)
        if isinstance(parsed, dict) and isinstance(parsed.get("cases"), list):
            result["case_count"] = len(parsed["cases"])
    return result


def diagnose(directory):
    root, _ = saved_json(directory, "ui-agent-result.json")
    judge, _ = saved_json(directory, "critical-judge.json")
    packet, packet_bytes = saved_json(directory, "judge-evidence.json")
    envelope, response_bytes = saved_json(directory, "judge-response.json")
    provider, _ = saved_json(directory, "provider-preflight.json", optional=True)
    cases = packet.get("cases")
    if not isinstance(cases, list) or not 1 <= len(cases) <= 16:
        raise ValueError("Saved judge packet needs a bounded case array")
    case_sizes = []
    for case in cases:
        if not isinstance(case, dict) or not isinstance(case.get("records"), list):
            raise ValueError("Saved judge case needs a record array")
        domains = Counter(record.get("domain") if record.get("domain") in {"ui", "action", "git"} else "other"
                          for record in case["records"] if isinstance(record, dict))
        case_sizes.append({"id": case.get("id") if re.fullmatch(r"case-[a-j]", str(case.get("id"))) else "withheld-id",
                           "bytes": len(json.dumps(case, ensure_ascii=False).encode()), "records": len(case["records"]),
                           "record_domains": dict(domains), "transactions": len(case.get("transactions", []))})
    request = judge.get("last_request", {})
    finish = request.get("finish_reason") if isinstance(request, dict) else None
    if finish not in {"STOP", "MAX_TOKENS", "SAFETY", "RECITATION", "OTHER", "BLOCKLIST", "PROHIBITED_CONTENT", "MALFORMED_FUNCTION_CALL"}:
        finish = None
    coverage = root.get("coverage", [])
    if not isinstance(coverage, list):
        raise ValueError("Saved root coverage must be an array")
    phases = []
    for phase in root.get("runs", []):
        if isinstance(phase, dict) and phase.get("project") in {"local", "github"} and phase.get("phase") in {"prepare", "review"}:
            phases.append({"project": phase["project"], "phase": phase["phase"], "status": status(phase.get("status")),
                           **numbers(phase, ("actions", "elapsed_seconds", "model_turns"))})
    return {"notice": NOTICE, "original_status": status(root.get("status")),
            "coverage_counts": dict(Counter(status(row.get("status")) for row in coverage if isinstance(row, dict))),
            "phases": phases, "provider_status": status(provider.get("status")), "judge_status": status(judge.get("status")),
            "usage": {"root": numbers(root.get("model_usage"), USAGE_FIELDS),
                      "provider": numbers(provider.get("model_usage"), USAGE_FIELDS),
                      "judge": numbers(judge.get("model_usage"), USAGE_FIELDS)},
            "judge_request": {**numbers(request, ("attempt", "timeout_seconds", "input_bytes", "seconds", "max_output_tokens")),
                              "finish_reason": finish, "finish_reason_saved": finish is not None},
            "saved_response": {"envelope_bytes": response_bytes, **response_diagnostics(envelope.get("response"))},
            "packet": {"file_bytes": packet_bytes, "compact_utf8_bytes": len(json.dumps(packet, ensure_ascii=False).encode()),
                       "case_count": len(cases), "cases": case_sizes,
                       "visual_count": len(packet.get("visual_evidence", [])),
                       "source_context_bytes": len(json.dumps(packet.get("source_context_not_runtime_evidence", {}), ensure_ascii=False).encode())}}


def write_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, allow_nan=False) + "\n", encoding="utf-8")


def publish(result, out, github_summary=None):
    text = "# Existing-run evidence diagnostics\n\n" + NOTICE + "\n\n```json\n" + json.dumps(result, indent=2, allow_nan=False) + "\n```\n"
    if len(text) > MAX_REPORT_CHARS:
        raise ValueError("Recovery diagnostics exceed the annotation bound; no silent truncation")
    write_json(out / "evidence-recovery.json", result)
    (out / "evidence-recovery.md").write_text(text, encoding="utf-8")
    if github_summary:
        with github_summary.open("a", encoding="utf-8") as stream:
            stream.write(text)
    # Budget escaped characters, not just source characters, below Actions' 4096-character cap.
    chunks, current, width = [], [], 0
    for char in text:
        size = 3 if char in "%\r\n" else 1
        if width + size > 3000:
            chunks.append("".join(current))
            current, width = [], 0
        current.append(char)
        width += size
    if current:
        chunks.append("".join(current))
    print("::notice title=evidence-recovery-manifest::" + json.dumps({"parts": len(chunks), "characters": len(text)}))
    for index, chunk in enumerate(chunks, 1):
        escaped = chunk.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
        print(f"::notice title=evidence-recovery-{index}::" + escaped)
    return text


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    p = commands.add_parser("source", help="validate the explicit completed run using read-only GitHub metadata")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--github-output", type=Path, required=True)
    p = commands.add_parser("diagnose", help="read downloaded saved JSON only; no network/subprocess/model/device")
    p.add_argument("--directory", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--github-summary", type=Path)
    args = parser.parse_args(argv)
    try:
        if args.command == "source":
            verify_source(os.environ, args.out, args.github_output)
        else:
            if args.out.resolve().is_relative_to(args.directory.resolve()):
                raise ValueError("Recovery output must be outside the immutable input directory")
            result = diagnose(args.directory)
            identity = args.out / "source-run.json"
            if identity.exists():
                source, _ = saved_json(args.out, "source-run.json")
                result["source"] = {key: source[key] for key in ("source_run_id", "head_sha", "artifact_id", "artifact_bytes") if key in source}
            publish(result, args.out, args.github_summary)
    except (OSError, ValueError, RuntimeError, TypeError, AttributeError) as error:
        # Exception text might contain artifact content; publish only the error class.
        print(f"Read-only evidence recovery blocked ({type(error).__name__}); original result unchanged.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
