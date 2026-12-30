#!/usr/bin/env python3
"""Bounded provider availability AND blind judgment calibration, independent of Android execution.

Only injected public fixture facts are sent. No device, repository, chat or action tools are exposed.
A ready result is a prerequisite, not a promise that the provider will remain available later.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import time

import agent
import ci

CONTROL_VERSION = "worktrees-v2"
BUDGET_SECONDS = 60


def binding():
    return {"run_id": os.environ.get("GITHUB_RUN_ID", ""), "commit": os.environ.get("GITHUB_SHA", "")}


def readiness(directory):
    """Return a safe prerequisite failure, including malformed/missing/stale evidence, without a request."""
    try:
        result = ci.read_json(directory / "provider-preflight.json")
        from critical_judge import calibration
        total = len(calibration()[1])
        if (not isinstance(result, dict) or result.get("status") != "ready"
                or result.get("availability") != "responded" or result.get("control_version") != CONTROL_VERSION
                or result.get("calibration") != {"passed": total, "total": total}):
            return False, "Provider availability/blind calibration has no successful prerequisite result.", result
        expected = binding()
        if any(value and result.get("binding", {}).get(key) != value for key, value in expected.items()):
            return False, "Provider readiness belongs to a different workflow run or commit.", result
        return True, "Provider responded and distinguished the injected controls in this workflow run.", result
    except (OSError, ValueError, TypeError, AttributeError):
        return False, "Provider prerequisite evidence is unreadable or malformed.", {}


def resume(model, result):
    """Continue from the responsive token/model slot, never retry a limited slot just because cores ran."""
    cursor = result.get("cursor", {})
    key, choice = cursor.get("key_index"), cursor.get("model_index")
    if (cursor.get("key_count") != len(model.keys) or type(key) is not int or type(choice) is not int
            or not 0 <= key < len(model.keys) or not 0 <= choice < len(model.models)):
        raise ValueError("Provider prerequisite cursor does not match the configured distinct token pool")
    model.key_index, model.model_index = key, choice
    model.thinking_ok = cursor.get("thinking_ok") is True


def report(directory, result):
    calibration = result.get("calibration", {})
    usage = result.get("model_usage", {})
    text = "\n".join([
        "# Critical-judge provider preflight", "",
        "Status: **" + ci.cell(result.get("status", "unavailable")) + "**. " + ci.cell(result.get("reason", "")), "",
        "Provider availability: **" + ci.cell(result.get("availability", "unknown")) + "**.",
        f"Blind controls: **{calibration.get('passed', 0)}/{calibration.get('total', 'not completed')}**.", "",
        "Controls include correct older-source creation, wrong HEAD/bytes despite success feedback, Cancel data loss, "
        "an orphan folder, failed-backend/no-op with a success notice, correct deletion/fallback, truthful retryable failure, "
        "and an unverified pending operation. These are injected controls, not Dalki bugs.", "",
        "No emulator, app transaction, repository mutation or exploration ran in this stage. "
        "Passing controls is necessary, not sufficient for Android coverage or future provider availability.", "",
        "Budget: 60-second isolated wall-clock ceiling; 15-second requests; 3072 output tokens. "
        "Quota/auth/network/overload failures rotate distinct keys within that ceiling; no same-key overload backoff. "
        "No paid response-repair conversation or automatic second preflight.", "",
        "Provider usage: `" + ci.cell(json.dumps(usage)) + "`. "
        "Missing usage and failed requests have unknown cost, not zero cost.", "",
        "Last request: `" + ci.cell(json.dumps(result.get("last_request", {}))) + "`.", "",
        "Only a ready, same-run/same-commit result may authorize the later read-only judge. "
        "Core Git/UI evidence must independently complete as well. No app correctness is claimed here.", "",
    ])
    if result.get("control_results"):
        text += "\n## Blind-control conclusions (injected, not product findings)\n\n"
        for case in result["control_results"]:
            text += f"- **{ci.cell(case['id'])}: {ci.cell(case['verdict'])}**; matched: **{case['matched']}** — {ci.cell(case['reason'])}\n"
            for citation in case["citations"]:
                text += f"  - `{ci.cell(citation['record'])}`: {ci.cell(citation['quote'])}\n"
    agent.atomic_text(directory / "provider-preflight.md", agent.redact(text))
    ci.write_json(directory / "provider-preflight.json", json.loads(agent.redact(json.dumps(result))))


def run(directory, keys, budget_seconds=BUDGET_SECONDS, model_factory=agent.Gemini):
    from critical_judge import SYSTEM, calibration, validate
    controls, expected = calibration()
    packet = {"cases": controls,
              "scope": "Injected controls only. No Android app execution or discovered product bugs."}
    ci.write_json(directory / "provider-calibration-evidence.json", packet)
    result = {"status": "checking", "availability": "unknown", "control_version": CONTROL_VERSION,
              "binding": binding(), "reason": "Testing provider response and blind control discrimination; no app/device work."}
    model = None

    def save():
        if model is not None:
            result.update(model_usage=dict(model.usage), last_request=dict(model.last_request))
        report(directory, result)

    save()  # Persist before construction, request, retries, or parsing.
    try:
        model = model_factory(keys, request_timeout=15, max_output_tokens=3072, server_retries=0)
        model.deadline = time.monotonic() + budget_seconds
        model.on_request = save
        response = model.turn([{"role": "user", "parts": [{"text": json.dumps(packet, ensure_ascii=False)}]}],
                              SYSTEM, [], thinking="routine")
        result["availability"] = "responded"
        save()
        raw = "".join(part.get("text", "") for part in response.get("parts", []) if not part.get("thought"))
        ci.write_json(directory / "provider-calibration-response.json", {"response": agent.redact(raw)})
        verdict = validate(json.loads(raw), packet, expected)
        result.update(calibration=verdict["calibration"], limitations=verdict["limitations"])
        answer = json.loads(raw)
        result["control_results"] = [{"id": case["id"], "verdict": case["verdict"], "reason": case["reason"],
                                      "matched": case["verdict"] == expected[case["id"]], "citations": case["citations"]}
                                     for case in answer["cases"]]
        if verdict["status"] == "accepted_scope":
            result.update(status="ready", reason="Provider responded and passed every blind control; no Android coverage claimed.",
                          cursor={"key_index": model.key_index, "model_index": model.model_index,
                                  "key_count": len(model.keys), "thinking_ok": model.thinking_ok})
        else:
            result.update(status="uncalibrated", failure_kind="calibration", reason=verdict["reason"])
    except (RuntimeError, TimeoutError, ValueError, OSError, TypeError, KeyError, AttributeError) as error:
        result.update(status="unavailable", failure_kind="response_contract" if result["availability"] == "responded" else "provider_or_configuration",
                      reason=agent.redact(f"{type(error).__name__}: {error}")[:1600])
    save()
    return result


def execute(directory, budget_seconds=BUDGET_SECONDS):
    """Kill the provider worker at the wall; do not let socket/thread shutdown consume a device window."""
    existing = directory / "provider-preflight.json"
    if existing.exists():
        # Reusing an output directory must never trigger another paid attempt.
        try:
            result = ci.read_json(existing)
            if isinstance(result, dict) and result.get("status") in {"ready", "unavailable", "uncalibrated"}:
                if result["status"] != "ready" or readiness(directory)[0]:
                    return result
        except (OSError, ValueError):
            pass
        result = {"status": "unavailable", "availability": "unknown", "control_version": CONTROL_VERSION,
                  "binding": binding(), "reason": "An earlier incomplete preflight exists. No automatic paid retry."}
        report(directory, result)
        return result
    initial = {"status": "starting", "availability": "unknown", "control_version": CONTROL_VERSION,
               "binding": binding(), "reason": "Starting an isolated provider/calibration gate, not Android exploration."}
    report(directory, initial)
    try:
        with (directory / "provider-preflight.log").open("w") as log:
            process = subprocess.run([sys.executable, str(Path(__file__).resolve()), "--out", str(directory.resolve()),
                                      "--worker", "--budget-seconds", str(budget_seconds)],
                                     stdout=log, stderr=subprocess.STDOUT, timeout=budget_seconds, check=False)
        result = ci.read_json(existing)
        if process.returncode or not isinstance(result, dict) or result.get("status") not in {"ready", "unavailable", "uncalibrated"}:
            raise RuntimeError("Provider worker exited without a final prerequisite result")
    except (subprocess.TimeoutExpired, RuntimeError, OSError, ValueError, TypeError, AttributeError) as error:
        try:
            previous = ci.read_json(existing)
        except (OSError, ValueError):
            previous = {}
        previous = previous if isinstance(previous, dict) else {}
        result = {**initial, "status": "unavailable", "failure_kind": "provider_worker",
                  "availability": previous.get("availability", "unknown"),
                  "model_usage": previous.get("model_usage", {}), "last_request": previous.get("last_request", {}),
                  "reason": agent.redact(f"{type(error).__name__}: provider gate failed or exceeded its hard wall; no device window consumed.")}
        report(directory, result)
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--worker", action="store_true", help=argparse.SUPPRESS)
    parser.add_argument("--budget-seconds", type=int, default=BUDGET_SECONDS)
    parser.add_argument("--check", action="store_true", help="check saved same-run readiness, without a request")
    parser.add_argument("--report", action="store_true", help="publish the existing safe report without a request")
    args = parser.parse_args(argv)
    if not 1 <= args.budget_seconds <= BUDGET_SECONDS:
        parser.error("provider gate budget must be 1-60 seconds")
    keys = ci.register_secrets(os.environ)
    args.out.mkdir(parents=True, exist_ok=True)
    if args.check:
        ready, reason, _ = readiness(args.out)
        print(agent.redact(reason))
        return 0 if ready else 1
    if args.report:
        path = args.out / "provider-preflight.md"
        text = path.read_text() if path.is_file() else "Provider preflight produced no final report. No UI pass is claimed."
        text = agent.redact(text)
        print(text)
        summary = os.environ.get("GITHUB_STEP_SUMMARY")
        if summary:
            with Path(summary).open("a") as stream:
                stream.write(text + "\n")
        manifest = {"parts": (len(text) + 2999) // 3000, "characters": len(text)}
        print("::notice title=provider-preflight-manifest::" + json.dumps(manifest))
        for offset in range(0, len(text), 3000):
            print(f"::notice title=provider-preflight-{offset // 3000 + 1}::" + agent.annotation_text(text[offset:offset + 3000]))
        return 0
    result = run(args.out, keys, args.budget_seconds) if args.worker else execute(args.out, args.budget_seconds)
    print("Provider prerequisite: " + result["status"] + ". " + agent.redact(result.get("reason", "")))
    if args.worker:
        return 0  # Terminal unavailability/failed calibration is data, not a worker crash.
    return 0 if result["status"] == "ready" else 1


if __name__ == "__main__":
    raise SystemExit(main())
