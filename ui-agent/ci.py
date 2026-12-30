#!/usr/bin/env python3
"""Offline CI input validation, log redaction, and honest Actions summaries."""
from __future__ import annotations

import argparse
from collections import Counter
import json
import os
from pathlib import Path
import re
import sys

import focus

REPO = re.compile(r"[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?/[A-Za-z0-9_.-]{1,100}\Z")


def validate_repo(value: str) -> str:
    if value and (not REPO.fullmatch(value) or value.rsplit("/", 1)[-1] in {".", ".."}):
        raise ValueError("test_repo must be empty or a GitHub owner/name, not a URL, path or shell expression")
    return value


def boolean(value: str, name: str) -> bool:
    if str(value).lower() in {"true", "1"}:
        return True
    if str(value).lower() in {"false", "0"}:
        return False
    raise ValueError(f"{name} must be true/false or 1/0")


def integer(value: str, name: str, minimum: int, maximum: int) -> int:
    if not re.fullmatch(r"[0-9]{1,4}", str(value)) or not minimum <= int(value) <= maximum:
        raise ValueError(f"{name} must be {minimum}-{maximum}")
    return int(value)


def build_plan(env) -> dict:
    event = env.get("GITHUB_EVENT_NAME", "local")
    message = env.get("COMMIT_MSG", "")
    run_device = event in {"workflow_dispatch", "local"} or (
        event == "push" and any(marker in message for marker in ("[ui-agent-run]", "[ui-agent-health]")))
    skip = boolean(env.get("SKIP_AGENT") or "0", "skip_agent")
    if event == "push":
        skip = "[ui-agent-run]" not in message
    threshold = env.get("FAIL_ON") or "none"
    if threshold not in {"none", "high", "medium", "low"}:
        raise ValueError("fail_on must be none, high, medium or low")
    focus_id = focus.resolve(env.get("FOCUS", ""), message)
    suite = focus_id in {"worktrees-ux", "worktrees-functions"}
    calibration_only = boolean(env.get("CALIBRATION_ONLY") or "false", "calibration_only")
    if calibration_only:
        if event not in {"workflow_dispatch", "local"} or skip or focus_id != "worktrees-functions":
            raise ValueError("calibration_only requires a manual worktrees-functions dispatch, with skip_agent=false")
        run_device = False
    run_calibration = calibration_only or (run_device and not skip and focus_id == "worktrees-functions")
    max_steps = integer(env.get("MAX_STEPS") or ("20" if event == "push" else "150"), "max_steps", 0, 300)
    max_actions = integer(env.get("MAX_ACTIONS") or str(max_steps), "max_actions", 0, 900)
    repo = validate_repo((env.get("TEST_REPO") or "").strip())
    if suite and run_device and (max_steps or max_actions or not repo):
        raise ValueError("Worktrees suites require explicit test_repo, max_steps=0 and max_actions=0 (no count limits)")
    return {
        "schema_version": 1,
        "run_device": run_device,
        "run_calibration": run_calibration,
        "calibration_only": calibration_only,
        "skip_agent": skip,
        "focus": focus_id,
        "test_repo": repo,
        "max_steps": 0 if calibration_only else max_steps,
        "max_actions": 0 if calibration_only else max_actions,
        "max_minutes": integer(env.get("MAX_MINUTES") or "20", "max_minutes", 1, 60),
        "fail_on": threshold,
        "record_video": boolean(env.get("RECORD_VIDEO") or "true", "record_video"),
        "require_coverage": boolean(env.get("REQUIRE_COVERAGE") or "false", "require_coverage"),
    }


def register_secrets(env):
    from agent import parse_keys, set_secrets
    keys = parse_keys(env.get("AI_STUDIO_API_KEY", ""))
    set_secrets([*keys, env.get("GH_TOKEN", ""), env.get("UI_AGENT_GH_TOKEN", "")])
    return keys


def write_json(path: Path, value):
    from agent import atomic_text
    atomic_text(path, json.dumps(value, indent=2) + "\n")


def read_json(path: Path):
    return json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {}


def cell(value):
    return str(value).replace("|", r"\|").replace("\n", " ").replace("\r", " ")[:700]


def summary(directory: Path, result=None) -> str:
    plan = read_json(directory / "run-plan.json")
    state = read_json(directory / "ci-status.json")
    result = read_json(directory / "ui-agent-result.json") if result is None else result
    if not state and os.environ.get("WORKFLOW_JOB_STATUS") in {"failure", "cancelled"}:
        state = {"stage": "workflow step before the device runner", "exit_code": 1}
    lines = ["## UI agent", ""]
    if state and state.get("exit_code") != 0:
        lines += [f"**Run failed in `{cell(state.get('stage'))}` (exit {state.get('exit_code')}).**", ""]
    if result:
        method = "Core + critical-judge result" if result.get("focus") == "worktrees-functions" else "Exploratory result"
        lines += [f"Focus: **{cell(result.get('focus'))}**. {method}: **{cell(result.get('status'))}**.", "",
                  f"{result.get('actions', 0)} actions; {result.get('bugs', 0)} reported bugs; "
                  f"stop reason: `{cell(result.get('stop_reason'))}`.", ""]
        if result.get("partial"):
            lines += ["**Checkpoint only: review is still running or was interrupted. No final pass is claimed.**", ""]
        usage = result.get("model_usage", {})
        if usage:
            tokens = str(usage.get("total_tokens", 0)) if usage.get("total_tokens_available") else "unknown"
            lines += [f"Model requests started: **{usage.get('requests_attempted', 0)}**; "
                      f"provider-reported total tokens: **{tokens}**; "
                      f"responses without usage: **{usage.get('responses_without_usage', 0)}**; "
                      f"rotations: **{usage.get('rotations', 0)}**; "
                      f"request time: **{usage.get('request_seconds', 0)} s**.",
                      "Token counts include repeated inputs. Missing usage and failed requests have unknown cost, not zero cost; "
                      "no dollar estimate is inferred.", ""]
        if result.get("runs"):
            lines += ["### Phase stop diagnostics", "", "| Project | Phase | Outcome | Stop reason | Actions |",
                      "|---|---|---|---|---|"]
            for run in result["runs"]:
                lines.append(f"| {cell(run['project'])} | {cell(run['phase'])} | {cell(run.get('status'))} | "
                             f"{cell(run.get('stop_reason', 'not_recorded'))} | {run.get('actions', 0)} |")
            lines.append("")
            for run in result["runs"]:
                label = cell(run["project"] + "/" + run["phase"])
                if run.get("pending_checks"):
                    lines.append(f"- **{label} unrun**: " + cell(", ".join(run["pending_checks"])))
                if run.get("error"):
                    lines.append(f"- **{label} harness failure**: " + cell(run["error"]))
                if run.get("progress"):
                    progress = run["progress"]
                    lines.append(f"- {label} last checkpoint: step {progress.get('step', '?')}, "
                                 f"`{cell(progress.get('phase'))}`, {cell(progress.get('updated_at', 'time unavailable'))}; "
                                 f"elapsed {run.get('elapsed_seconds', '?')} s.")
                if run.get("last_request"):
                    request = run["last_request"]
                    lines.append(f"- {label} last request: #{request.get('attempt', '?')}, "
                                 f"`{cell(request.get('state'))}`, {request.get('seconds', '?')} s; "
                                 f"timeout {request.get('timeout_seconds', '?')} s.")
                if run.get("last_action"):
                    action = run["last_action"]
                    lines.append(f"- {label} last action: `{cell(action.get('action'))}` — {cell(action.get('result', ''))}")
            lines.append("")
        elif result.get("progress"):
            lines += ["Last checkpoint: `" + cell(json.dumps(result["progress"])) + "`.", ""]
        evidence_runs = result.get("runs") or [{"project": "current", "phase": "review", "functional_evidence": result.get("functional_evidence")}]
        for run in evidence_runs:
            proof = run.get("functional_evidence")
            if not proof:
                continue
            lines += [f"### Independent functional witnesses — {cell(run.get('project'))}", "",
                      f"Real Git/disk snapshots: **{proof.get('snapshots', 0)}**. "
                      f"Witness-complete checks: **{len(proof.get('verified_checks', []))}/6**.", ""]
            for check, missing in proof.get("missing", {}).items():
                lines.append(f"- {cell(check)} missing: {cell(', '.join(missing))}")
            for contradiction in proof.get("violations", []):
                lines.append("- **Independent contradiction:** " + cell(contradiction))
            for path, created in proof.get("created", {}).items():
                lines.append(f"- {cell(created.get('mode'))} checkout `{cell(path.rsplit('/', 1)[-1])}`: "
                             f"HEAD `{cell(created.get('HEAD'))}`, working-file blob `{cell(created.get('fixture_blob'))}`.")
            lines.append("")
        prerequisite = result.get("provider_preflight")
        if prerequisite:
            calibration = prerequisite.get("calibration", {})
            lines += ["### Independent provider prerequisite (not app coverage)", "",
                      f"Status: **{cell(prerequisite.get('status'))}**; availability: **{cell(prerequisite.get('availability'))}**; "
                      f"blind controls: **{calibration.get('passed', 0)}/{calibration.get('total', 'incomplete')}**.",
                      "Preflight request/token usage is included in the total above. A ready provider may still fail later; "
                      "neither stage can replace independent core witnesses.", ""]
        judgment = result.get("critical_judgment")
        if judgment:
            lines += ["### Critical product judgment (separate from core contracts)", "",
                      "Status: **" + cell(judgment.get("status")) + "**. " + cell(judgment.get("reason", "")), ""]
            request = judgment.get("last_request", {})
            usage = judgment.get("model_usage", {})
            manifest = judgment.get("request_manifest", {})
            if isinstance(request, dict) and type(request.get("max_output_tokens")) is int:
                from agent import FINISH_REASONS
                finish = request.get("finish_reason")
                finish = finish if isinstance(finish, str) and finish in FINISH_REASONS else "unknown/not saved"
                lines += [f"Judge combined thinking/output cap: **{request['max_output_tokens']}** tokens; "
                          f"provider finish: **{finish}**. A missing or non-STOP finish cannot authorize a verdict.", ""]
            if isinstance(usage, dict) and all(type(usage.get(key)) is int for key in ("thinking_tokens", "output_tokens")):
                lines += [f"Judge provider-reported thinking/output: **{usage['thinking_tokens']} / {usage['output_tokens']}** tokens. "
                          "These share the configured output budget; they are not independent allowances.", ""]
            if (isinstance(manifest, dict) and manifest.get("round_trip_verified") is True
                    and all(type(manifest.get(key)) is int for key in ("original_minified_bytes", "wire_text_bytes"))):
                lines += [f"Lossless evidence wire: **{manifest['wire_text_bytes']} bytes**, original minified evidence "
                          f"**{manifest['original_minified_bytes']} bytes**. Exact round trip verified; no facts/transactions omitted. "
                          "Bytes are not token estimates.", ""]
            if judgment.get("calibration"):
                calibration = judgment["calibration"]
                lines += [f"Blind calibration: **{calibration.get('passed')}/{calibration.get('total')}**. "
                          "Injected controls are not Dalki bugs.", ""]
            for case in judgment.get("cases", []):
                lines.append(f"- **{cell(case['id'])}: {cell(case['verdict'])}** — {cell(case.get('reason'))}")
                for citation in case.get("citations", []):
                    lines.append(f"  - Evidence `{cell(citation['record'])}`: {cell(citation['quote'])}")
                for contract in case.get("contracts", []):
                    lines.append(f"  - **{cell(contract['id'])}: {cell(contract['verdict'])}** — {cell(contract['reason'])}")
                    for citation in contract.get("citations", []):
                        lines.append(f"    - Evidence `{cell(citation['record'])}`: {cell(citation['quote'])}")
                for concern in case.get("concerns", []):
                    lines.append(f"  - {cell(concern['kind'])}: **{cell(concern['title'])}** — {cell(concern['impact'])}")
                    lines.append("    - Reproduce/investigate: " + cell(concern['reproduce']))
                    for citation in concern.get("citations", []):
                        lines.append(f"    - Evidence `{cell(citation['record'])}`: {cell(citation['quote'])}")
            for limitation in judgment.get("limitations", []):
                lines.append("- Untested boundary: " + cell(limitation))
            lines += [cell(judgment.get("note", "No model concerns are counted as confirmed app bugs without reproduction.")), ""]
        if result.get("artifact_warnings"):
            lines += ["Evidence warnings: " + cell("; ".join(result["artifact_warnings"])), ""]
        if result.get("prerequisites"):
            lines += ["### Preparation (not focused-test coverage)", "",
                      "| Project | Outcome | Details |", "|---|---|---|"]
            for prerequisite in result["prerequisites"]:
                lines.append(f"| {cell(prerequisite['project'])} | {cell(prerequisite['status'])} | {cell(prerequisite['reason'])} |")
            lines.append("")
        counts = Counter(c["status"] for c in result.get("coverage", []))
        lines += [" | ".join(f"{status}: **{counts[status]}**" for status in ("passed", "failed", "blocked", "not_run")), "",
                  "| Check | Outcome | Reason |", "|---|---|---|"]
        for check in result.get("coverage", []):
            lines.append(f"| {cell(check['id'])} | {cell(check['status'])} | {cell(check.get('reason', ''))} |")
        lines.append("")
        if result.get("error"):
            lines += [f"Harness failure (not an app bug): {cell(result['error'])}", ""]
        for finding in result.get("findings", []):
            lines.append(f"- **{cell(finding['severity'])} / {cell(finding['layer'])}**: {cell(finding['title'])}")
            for field in ("steps", "expected", "actual", "evidence"):
                if finding.get(field):
                    lines.append(f"  - {field}: {cell(finding[field])}")
    elif state.get("health") == "ok" and plan.get("skip_agent") and state.get("exit_code") == 0:
        lines += ["**Runtime health passed. UI exploration was skipped; no UI pass is claimed.**", ""]
    elif plan.get("calibration_only"):
        lines += ["**Provider/blind-control calibration only. No Android build, emulator or app exploration requested.**", "",
                  "See the independent provider preflight report. Passing injected controls is not app coverage.", ""]
    elif not plan.get("run_device"):
        lines += ["**Offline validation only. No emulator or model calls.**", "",
                  "Use workflow_dispatch, `[ui-agent-health]`, or `[ui-agent-run]` to request a device run.", ""]
    elif not state:
        lines += ["Inputs validated. Device execution has not produced a result yet.", ""]
    else:
        lines += ["**No UI result produced.** See the failed stage and diagnostic artifacts; this is not a UI pass.", ""]
    if plan.get("calibration_only"):
        lines += ["", "Provider gate: 60-second isolated wall-clock ceiling; no app actions or exploration window."]
    elif plan:
        lines += ["", f"Budget: {plan.get('max_actions', plan['max_steps']) or 'unlimited'} total actions / "
                  f"{plan['max_steps'] or 'unlimited'} model turns / {plan['max_minutes']} minutes. "
                  f"Finding gate: `{plan['fail_on']}`; require full passing coverage: `{plan['require_coverage']}`."]
        if plan["focus"] in {"worktrees-ux", "worktrees-functions"}:
            lines += ["For this two-project suite the time budget is per focused review; each separate preparation "
                      "has a 20-minute timeout. Native build time is not part of the exploration budget."]
    lines += ["", "Artifacts: `ui-agent-report` (report, JSON results, screenshots, UI trees and sanitized logs); "
              "`ui-agent-video` (optional clips). Blocked/untested checks are never counted as passed.", ""]
    return "\n".join(lines)


def previews(directory: Path, only="all"):
    """Small safe evidence previews readable through the check API, not a replacement for artifacts."""
    import base64
    import subprocess
    # Prefer the latest UX reproduction if reached; earlier header assertions
    # retain their own evidence if the UX regression class never ran.
    component = next((directory / "worktree-screenshots" / name for name in
                      ("ux-regression.png", "header-1.8.png", "header-1.0.png")
                      if (directory / "worktree-screenshots" / name).is_file()),
                     directory / "worktree-screenshots/header-1.0.png")
    selected = [("permissions", directory / "permission-screenshots/settings-deny.png"), ("worktrees", component)]
    for kind in ("local", "github"):
        review = directory / "projects" / kind / "review"
        if not review.is_dir():
            review = directory / "projects" / kind / "prepare"
        result = read_json(review / "ui-agent-result.json")
        candidates = sorted((review / "evidence").glob("step-*.png"))
        fallback = str(candidates[-1].relative_to(review)) if candidates else "evidence/step-001.png"
        image = next((f.get("files", {}).get("screenshot") for f in result.get("findings", [])
                      if f.get("files", {}).get("screenshot")), fallback)
        candidate = (review / image).resolve()
        if candidate.is_relative_to(review.resolve()):
            selected.append((kind, candidate))
    for label, image in selected:
        if (only != "all" and label != only) or not image.is_file():
            continue
        payload = ""
        # Text-heavy onboarding screens can exceed the annotation budget at the first
        # quality. Retry smaller previews rather than silently dropping blocker evidence.
        for width, height, quality, qv in ((480, 854, 55, 7), (400, 712, 40, 10), (320, 570, 30, 14)):
            commands = [["convert", str(image), "-resize", f"{width}x{height}>", "-quality", str(quality), "jpeg:-"],
                        ["ffmpeg", "-hide_banner", "-loglevel", "error", "-i", str(image), "-vf",
                         f"scale={width}:{height}:force_original_aspect_ratio=decrease", "-frames:v", "1", "-q:v", str(qv),
                         "-c:v", "mjpeg", "-f", "image2pipe", "-"]]
            for command in commands:
                try:
                    proc = subprocess.run(command, capture_output=True, timeout=20)
                    if not proc.returncode and proc.stdout.startswith(bytes.fromhex("ffd8")):
                        candidate = base64.b64encode(proc.stdout).decode("ascii")
                        if len(candidate) <= 18000:
                            payload = candidate
                        break
                except (OSError, subprocess.TimeoutExpired):
                    continue
            if payload:
                break
        if not payload:
            print(f"::notice title=ui-preview-{label}-unavailable::No bounded JPEG preview; inspect the original artifact.")
            continue
        chunks = [payload[i:i + 3000] for i in range(0, len(payload), 3000)]
        for index, chunk in enumerate(chunks, 1):
            print(f"::notice title=ui-preview-{label}-{index}-{len(chunks)}::" + chunk)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("plan")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--github-output", type=Path)
    p.add_argument("--check-secrets", action="store_true")
    p = sub.add_parser("sanitize", help="redact known keys and token patterns from stdin")
    p = sub.add_parser("previews", help="publish small existing non-sensitive UI evidence previews")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--only", choices=["all", "permissions", "worktrees", "local", "github"], default="all")
    p = sub.add_parser("annotate", help="publish a bounded redacted log tail through the check API")
    p.add_argument("--title", default="ui-agent-diagnostics")
    p = sub.add_parser("status")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--stage", required=True)
    p.add_argument("--health", required=True)
    p.add_argument("--exit-code", type=int, required=True)
    p = sub.add_parser("summary")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--github-summary", type=Path)
    args = parser.parse_args(argv)
    try:
        keys = register_secrets(os.environ)
        from agent import redact
        if args.command == "plan":
            plan = build_plan(os.environ)
            write_json(args.out, plan)
            if os.environ.get("GITHUB_ACTIONS") == "true":
                for key in keys:
                    print("::add-mask::" + key)
            needs_model = (plan["run_device"] and not plan["skip_agent"]) or plan["run_calibration"]
            if args.check_secrets and needs_model and not keys:
                raise ValueError("AI_STUDIO_API_KEY is required for a model-backed run (not for health/offline checks)")
            if (args.check_secrets and plan["run_device"] and plan["focus"] in {"worktrees-ux", "worktrees-functions"}
                    and not os.environ.get("GH_TOKEN")):
                raise ValueError("GH_TOKEN is required for both-project Worktrees suites")
            if args.check_secrets and needs_model:
                from agent import key_entries
                entries = key_entries(os.environ.get("AI_STUDIO_API_KEY", ""))
                duplicates = len(entries) - len(keys)
                print(f"::notice title=model-key-pool::Parsed {len(keys)} distinct configured model tokens "
                      f"from {len(entries)} supplied entries; duplicates: {duplicates}. "
                      "HTTP 429/auth failures rotate to the next distinct token; values are never logged.")
                if duplicates:
                    print(f"::warning title=model-key-duplicates::Duplicate entries: {duplicates}; repeated values do not add "
                          "independent capacity. Rotation uses each distinct value once per model.")
            if args.github_output:
                with args.github_output.open("a", encoding="utf-8") as stream:
                    for key, value in plan.items():
                        stream.write(f"{key}={json.dumps(value) if isinstance(value, bool) else value}\n")
            print(f"focus={plan['focus']}; device={plan['run_device']}; skip_agent={plan['skip_agent']}; "
                  f"budget={plan['max_actions'] or 'unlimited'} actions/{plan['max_steps'] or 'unlimited'} turns/{plan['max_minutes']} min")
        elif args.command == "sanitize":
            sys.stdout.write(redact(sys.stdin.read()))
        elif args.command == "previews":
            previews(args.out, args.only)
        elif args.command == "annotate":
            from agent import annotation_text
            text = redact(sys.stdin.read())[-12000:]
            title = re.sub(r"[^a-zA-Z0-9_-]", "-", args.title)[:70]
            for offset in range(0, len(text), 3000):
                print(f"::notice title={title}-{offset // 3000 + 1}::" + annotation_text(text[offset:offset + 3000]))
        elif args.command == "status":
            write_json(args.out / "ci-status.json", {"stage": args.stage, "health": args.health, "exit_code": args.exit_code})
        elif args.command == "summary":
            from agent import atomic_text
            text = redact(summary(args.out))
            atomic_text(args.out / "ui-agent-summary.md", text)
            print(text)
            if args.github_summary:
                with args.github_summary.open("a", encoding="utf-8") as stream:
                    stream.write(text)
                if os.environ.get("GITHUB_ACTIONS") == "true":
                    # Check annotations are also readable through api.github.com when log/artifact
                    # download hosts are unavailable. Keep below GitHub's 4096-character cap.
                    from agent import annotation_text
                    print("::notice title=ui-agent-summary-manifest::" + json.dumps(
                        {"parts": (len(text) + 2999) // 3000, "characters": len(text)}))
                    for offset in range(0, len(text), 3000):
                        print(f"::notice title=ui-agent-summary-{offset // 3000 + 1}::"
                              + annotation_text(text[offset:offset + 3000]))
    except (ValueError, OSError) as exc:
        from agent import redact
        print(redact(str(exc)), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
