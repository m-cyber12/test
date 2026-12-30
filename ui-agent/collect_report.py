#!/usr/bin/env python3
"""Recover published UI reports through gh/api.github.com, without artifact downloads or model calls.

Default: one snapshot. --wait-minutes enables a bounded monitor of an EXISTING run; this script
never dispatches/retries a workflow. Prefer the device job's report to offline validation summaries.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time

import agent
import ci

DEVICE_JOB = "Real runtime and focused UI exploration"
PROVIDER_JOB = "Provider readiness and distinct-token preflight"
EVIDENCE_JOB = "Read-only saved-evidence diagnostics"
STAGES = {"device": (DEVICE_JOB, "ui-agent-summary"), "provider": (PROVIDER_JOB, "provider-preflight"),
          "evidence": (EVIDENCE_JOB, "evidence-recovery")}


def gh_json(arguments, timeout=40):
    try:
        proc = subprocess.run(["gh", *arguments], capture_output=True, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        raise RuntimeError("GitHub API read timed out; no workflow was dispatched.") from None
    if proc.returncode:
        # gh's raw stderr can contain a signed download URL. Do not publish it.
        if re.search(r"HTTP 401|authentication failed|not logged", proc.stderr, re.I):
            raise RuntimeError("GitHub connection needs attention; reconnect GitHub in Arena.")
        raise RuntimeError(f"GitHub API read failed (exit {proc.returncode}); no workflow was dispatched.")
    text = proc.stdout.strip()
    pages = []
    decoder = json.JSONDecoder()
    while text:
        page, consumed = decoder.raw_decode(text)
        pages.append(page)
        text = text[consumed:].strip()
    if not pages:
        raise ValueError("GitHub API returned no JSON.")
    return sum(pages, []) if isinstance(pages[0], list) else pages[0]


def published_summary(annotations, prefix="ui-agent-summary"):
    """Never silently stitch a truncated/missing tail into a supposedly complete report."""
    chunks, manifest = {}, None
    for entry in annotations:
        title, message = entry.get("title", ""), entry.get("message", "")
        if title == prefix + "-manifest":
            manifest = json.loads(message)
            if not isinstance(manifest, dict):
                raise ValueError("Invalid summary manifest: expected an object.")
        match = re.fullmatch(re.escape(prefix) + r"-([1-9][0-9]*)", title)
        if match:
            chunks[int(match[1])] = message
    if not chunks:
        return "", "No published summary yet; no UI pass is claimed."
    count = manifest.get("parts") if manifest is not None else max(chunks)
    if type(count) is not int or not 1 <= count <= 1000:
        return "", "Invalid summary manifest; delivery could not be verified."
    if set(chunks) != set(range(1, count + 1)):
        return "", "Incomplete summary delivery: one or more published chunks are missing."
    text = "".join(chunks[index] for index in range(1, count + 1))
    if manifest is not None:
        if manifest.get("characters") != len(text):
            return "", "Incomplete summary delivery: published character count does not match."
        return text, "Complete published summary verified against its chunk manifest."
    return text, "Legacy summary recovered; this run has no manifest to verify a missing tail."


def render(repo, run, state, annotations, stage="device"):
    text, delivery = published_summary(annotations, STAGES[stage][1])
    title = {"provider": "# Critical-judge calibration report", "device": "# UI exploration report",
             "evidence": "# Read-only evidence recovery report"}[stage]
    commit_label = "Recovery reader commit" if stage == "evidence" else "Tested commit"
    lines = [title, "", f"[GitHub run {run}](https://github.com/{repo}/actions/runs/{run})", "",
             f"Workflow: **{state.get('status', 'unknown')} / {state.get('conclusion') or 'not final'}**. "
             f"{commit_label}: `{state.get('headSha', 'unknown')}`.", "", delivery, ""]
    if state.get("status") != "completed":
        lines += ["**Monitoring snapshot only. The run is not finished; no final pass is claimed.**", ""]
    if state.get("jobs"):
        lines += ["| CI job | Outcome |", "|---|---|"]
        lines += [f"| {ci.cell(job.get('name', 'unknown'))} | {ci.cell(job.get('conclusion') or job.get('status'))} |"
                  for job in state["jobs"]]
        lines.append("")
    if stage == "provider":
        lines += ["**Provider/injected-control evidence only. No Android/app coverage or product findings are inferred.**", ""]
    elif stage == "evidence":
        lines += ["**Recovery only: no new model requests or Android tests. A successful recovery cannot change the source run's verdict.**", ""]
    if text:
        lines += [text]
    else:
        phases = [entry for entry in annotations if entry.get("title", "").startswith("worktrees-phase-")]
        if phases:
            lines += ["## Available phase results (not a complete suite verdict)", ""]
            for entry in phases:
                lines += ["### " + entry["title"], "", "```json", entry.get("message", "").replace("```", "~~~"), "```", ""]
        else:
            missing = {
                "provider": "No provider/calibration report is available through the check API. Inspect failed offline prerequisites or "
                            "the provider stage; no availability or control discrimination was demonstrated.",
                "device": "No device report is available through the check API. Inspect the run's failed prerequisite/stage; "
                          "an offline validation success is not an exploratory UI pass.",
                "evidence": "No saved-evidence diagnostics are available through the check API. The source run is unchanged; "
                            "no new model request or Android test is authorized by recovery.",
            }[stage]
            lines += [missing, ""]
    return agent.redact("\n".join(lines)) + "\n"


def collect(repo, run, directory, wait_minutes=0, interval_seconds=45, clock=time.monotonic, sleep=time.sleep, stage="device"):
    deadline = clock() + wait_minutes * 60
    last_state, annotations = {}, []
    while True:
        if last_state and wait_minutes and clock() >= deadline:
            print(f"Run {run} is not complete. Saved the latest snapshot; monitoring stopped without dispatch.")
            return 3
        # Each read is bounded, including the single-snapshot path. No artifact/blob host is contacted.
        def timeout():
            return min(40, max(0.1, deadline - clock())) if wait_minutes else 40
        try:
            last_state = gh_json(["run", "view", run, "--repo", repo, "--json", "status,conclusion,headSha,jobs"], timeout())
            job_name = STAGES[stage][0]
            jobs = [job for job in last_state.get("jobs", []) if job.get("name") == job_name]
            annotations = []
            for job in jobs:
                if job.get("status") != "queued":
                    annotations.extend(gh_json(["api", f"repos/{repo}/check-runs/{job['databaseId']}/annotations?per_page=100",
                                                "--paginate"], timeout()))
            ci.write_json(directory / "run-state.json", last_state)
            ci.write_json(directory / "report-annotations.json", annotations)
            agent.atomic_text(directory / "latest-report.md", render(repo, run, last_state, annotations, stage))
        except (OSError, ValueError, RuntimeError) as exc:
            # Preserve the last usable report on an API outage, rather than retrying indefinitely.
            if not (directory / "latest-report.md").is_file():
                agent.atomic_text(directory / "latest-report.md", render(repo, run, last_state, annotations, stage)
                                  + "\nGitHub read failed; report delivery is unverified.\n")
            print(agent.redact(str(exc)), file=sys.stderr)
            return 2
        if last_state.get("status") == "completed":
            print(f"Existing run {run}: {last_state.get('conclusion')}; report: {directory / 'latest-report.md'}")
            return 0 if published_summary(annotations, STAGES[stage][1])[0] else 2
        remaining = deadline - clock()
        if remaining <= 0:
            print(f"Run {run} is not complete. Saved the latest snapshot; monitoring stopped without dispatch.")
            return 3
        sleep(min(interval_seconds, remaining))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", required=True, help="GitHub owner/name of the existing workflow run")
    parser.add_argument("--run", required=True, help="existing numeric GitHub Actions run ID")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--stage", choices=["device", "provider", "evidence"], default="device",
                        help="provider recovers calibration; evidence recovers read-only artifact diagnostics; neither is a device result")
    parser.add_argument("--wait-minutes", type=int, default=0, help="0 = one snapshot; otherwise stop monitoring after 1-360 minutes")
    parser.add_argument("--interval-seconds", type=int, default=45)
    args = parser.parse_args(argv)
    try:
        if not ci.validate_repo(args.repo) or not re.fullmatch(r"[1-9][0-9]*", args.run):
            raise ValueError("An explicit owner/name and existing numeric run ID are required.")
        if not 0 <= args.wait_minutes <= 360 or not 5 <= args.interval_seconds <= 300:
            raise ValueError("wait-minutes must be 0-360; interval-seconds must be 5-300.")
    except ValueError as exc:
        parser.error(str(exc))
    ci.register_secrets(os.environ)
    return collect(args.repo, args.run, args.out, args.wait_minutes, args.interval_seconds, stage=args.stage)


if __name__ == "__main__":
    raise SystemExit(main())
