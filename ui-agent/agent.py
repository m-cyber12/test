#!/usr/bin/env python3
"""UI bug agent for the OpenCode Android app (developer-only, not shipped).

The agent looks at the running debug app (a screenshot plus the list of
on-screen controls), taps or types through it with adb, and reads the app's
own runtime log and app-related logcat warnings after every action. A Gemini
model (AI Studio key) chooses each action and records the bugs it can point
to, with the steps that reproduce them.

Safety:
- Controls whose label or id matches a destructive word (merge, close,
  delete, remove, disconnect, sign out, reset, ...) are refused before any tap.
- Typed text is limited to 200 printable characters and only goes into text fields.
- API keys and token-looking strings are redacted before anything is sent to
  the model or written to the report.

Standard library only.
"""
from __future__ import annotations

import argparse
import base64
import json
import os
import re
import shlex
import signal
import subprocess
import sys
import time
import traceback
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

MODELS = ("gemini-helium", "gemini-4-hydrogen")   # Helium first; Hydrogen once every key is used up on Helium
MODEL = MODELS[0]
ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
DEBUG_PACKAGE = "io.github.NoxiferaDev.opencode.debug"
RUNTIME_LOG = "files/log/runtime.log"        # RuntimePaths.runtimeLog, relative to the app's data dir
BLOCKED = re.compile(
    r"\b(merge|close|delete|remove|disconnect|sign ?out|log ?out|revoke|reset|discard|forget|clear|wipe|uninstall|force)\b",
    re.I,
)
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
KEY_PATTERNS = [
    re.compile(p)
    for p in (
        r"AIza[0-9A-Za-z_\-]{20,}",
        r"gh[pousr]_[A-Za-z0-9]{20,}",
        r"github_pat_[A-Za-z0-9_]{20,}",
        r"sk-[A-Za-z0-9_\-]{20,}",
    )
]
DEVICE_ACTIONS = {"tap", "type_text", "type_saved_token", "press_back", "scroll", "wait"}
LOG_LINES = 40
LOG_CHARS = 4000
# Screen clips: one clip per minute of run. Short clips keep each video small enough for the model's
# free-tier token limits; the review sends a spread of them (see ai-review.yml max_clips).
CLIP_SECONDS = 60
CLIP_REMOTE = "/sdcard/ui-agent-clip.mp4"
CLIP_BITRATE = 4_000_000     # bits per second (was 1 Mbps, which blurred text)
CLIP_MAX_HEIGHT = 1920       # recorded at the device size, up to this height (was half size)
MIN_CLIP_BYTES = 20_000      # a clip smaller than this is flagged as wrong
# Speed (see ui-agent/README.md): the screen counts as settled when two screenshots in a row are equal.
IDLE_POLL_SECONDS = 0.1
IDLE_MIN_POLLS = 4           # at least 0.4 s after a tap, so the app has time to react
IDLE_MAX_POLLS = 30          # at most about 3 s; an animation that never stops does not hold the run
MAX_BATCH = 3                # most actions the model may chain in one turn
KEEP_STEPS = 5              # the last 5 steps are sent in full; each step is one user turn (results + new screen)
DEEP_EVERY = 10              # every Nth step thinks harder (the first step and steps after an error do too)
ERROR_LINE = re.compile(r"exception|error|fatal|crash|refus", re.I)
TAP_LIMIT = 2                # taps on one control on one unchanged screen; a third is refused
STALL_LIMIT = 8              # actions with no progress (new screen, ruling, finding or error) before the agent is told
STALL_GRACE = 4              # more actions after that warning before the run ends on its own
VERDICTS = ("pass", "fail", "not_reached")
CONFIDENCE = ("confirmed", "suspected")
SEVERITY_RANK = {"high": 0, "medium": 1, "low": 2}
# Thinking level per model (Helium: MINIMAL..XHIGH; Hydrogen: low..xhigh, cannot be turned off). thinkingBudget is
# deprecated on these models and must not be sent.
THINKING_LEVELS = {
    "gemini-helium": {"routine": "LOW", "deep": "HIGH"},
    "gemini-4-hydrogen": {"routine": "low", "deep": "high"},
}

SYSTEM = """You are the critical judge of a test run on an Android app. You are not a tester who explores for its own sake, and you are not a cheerleader. The run has numbered checks (given in the run goal). Your job is to rule on each check from what you see, and to record a problem only when a real user would really be stopped or misled.

Be extremely critical. Assume a screen has a defect until its design rules say otherwise. A pass claims that the screen breaks no rule, so make that claim only after you have checked every rule below.

Each turn you get a screenshot, a numbered list of the controls on screen, the text on screen, and the result of your last action with the app's log lines that appeared after it. Each turn, either act (up to three device actions when they need no look at the screen in between) or rule (judge_check) or record (critique or report_bug).

Method:
1. Take the lowest-numbered check that has no ruling. Reach its screen by the shortest route.
2. Rule on it with judge_check: pass (you saw it work and it breaks no design rule), fail (you saw it broken), or not_reached (you could not get there in a reasonable number of actions). A pass must name every design section you checked, §0 to §12 and the copy rules in §12, with a short note on each, and must quote what you saw: exact on-screen text or a log line. A fail must quote what you saw.
3. A ruling is final. Move on to the next check. Do not revisit a check you have ruled on.

Design rules: the full text of the app's design rules (docs/DESIGN.md) is appended below this prompt. It has sections 0 to 12, and section 12 holds the copy and notice rules. A rule you did not check is not a pass.

Critique runs: when the run goal asks for a UX critique, record each problem with critique instead of report_bug. A critique names the area, a severity, the problem, the evidence you saw, the specific change that fixes it, and the rule it breaks: a design section (§n) or a general UX rule you can name. Be blunt: say what is wrong, where, and what to change, with no praise and no hedging. Blunt does not mean invented. Every critique needs something you saw on screen and a rule you can name: text cut off, a primary action where the user does not look, a label that does not say what the control does, an inconsistent layout. Do not record taste you cannot tie to a screen or a rule. Rank by what a user would notice in normal use. A detail no user sees in normal use is not worth a critique.

Requests are limited, and each turn costs one model request. Batch: put the next device action together with the judge_check and critique calls that need no new look at the screen, in one turn. Do not re-read a screen you already have.

A bug (report_bug) needs all of these:
- A user doing something normal would hit it. Not a matter of taste, not a guess at what the developer meant, not a design you would have chosen differently.
- You saw it: on screen or in the log. The evidence is the exact text or log line.
- Confidence "confirmed" if you saw it happen twice or the log shows it. Otherwise "suspected".
Severity: high = data loss, a crash, a blocked flow, or a wrong state that stays; medium = misleading text, an action label cut off so it cannot be read, or a wrong state that recovers by itself; low = a small clipped or misaligned detail that does not change what the user can do.
Give each bug exact steps from the app's start, what you expected, and what happened. Record each bug once.

Do not repeat yourself. Tapping the same control twice on an unchanged screen is refused. If nothing changes for several actions, you are told to rule on what you have and finish. Finish as soon as every check has a ruling or cannot be reached: finishing early is the goal.

For a GitHub token field, use type_saved_token: you never see the token and must not type one yourself. Never tap a control that merges, closes, deletes, removes, disconnects, signs out, or resets anything; the app refuses those anyway."""

DESIGN_PATH = Path(__file__).resolve().parent.parent / "docs" / "DESIGN.md"


def design_rules_block() -> str:
    """The design rules the judge rules against, read from docs/DESIGN.md on each turn (the file is small)."""
    try:
        text = DESIGN_PATH.read_text(encoding="utf-8").strip()
    except OSError:
        return ("\n\nDesign rules: NOT AVAILABLE in this run (docs/DESIGN.md is missing). Say so in the evidence of "
                "every critique, and do not pass any screen.")
    return "\n\nDesign rules (docs/DESIGN.md):\n\n" + text


TOOLS = [
    {
        "functionDeclarations": [
            {
                "name": "tap",
                "description": "Tap an on-screen control by its number.",
                "parameters": {"type": "OBJECT", "properties": {"index": {"type": "INTEGER"}}, "required": ["index"]},
            },
            {
                "name": "type_text",
                "description": "Type short test text into a text field by its number. Use plain test values only.",
                "parameters": {
                    "type": "OBJECT",
                    "properties": {"index": {"type": "INTEGER"}, "text": {"type": "STRING"}},
                    "required": ["index", "text"],
                },
            },
            {
                "name": "type_saved_token",
                "description": "Type the saved GitHub test token into a text field by its number. You never see the value.",
                "parameters": {"type": "OBJECT", "properties": {"index": {"type": "INTEGER"}}, "required": ["index"]},
            },
            {
                "name": "scroll",
                "description": "Scroll the current screen up or down.",
                "parameters": {
                    "type": "OBJECT",
                    "properties": {"direction": {"type": "STRING", "enum": ["up", "down"]}},
                    "required": ["direction"],
                },
            },
            {"name": "press_back", "description": "Press the Android back button."},
            {
                "name": "wait",
                "description": "Wait for a loading state to finish, from 1 to 10 seconds.",
                "parameters": {"type": "OBJECT", "properties": {"seconds": {"type": "INTEGER"}}, "required": ["seconds"]},
            },
            {
                "name": "judge_check",
                "description": "Rule on one numbered check of the run goal: pass, fail, or not_reached. A ruling is final.",
                "parameters": {
                    "type": "OBJECT",
                    "properties": {
                        "check": {"type": "INTEGER", "description": "The check's number in the run goal."},
                        "verdict": {"type": "STRING", "enum": list(VERDICTS)},
                        "evidence": {"type": "STRING", "description": "What you saw: exact on-screen text or log line."},
                        "rules": {"type": "STRING", "description": "Required for a pass: every design section checked, §0 to §12, and the copy rules, each with a short note. A pass without all of them is refused."},
                    },
                    "required": ["check", "verdict", "evidence"],
                },
            },
            {
                "name": "critique",
                "description": "Record one UX problem in a UX critique run: where it is, what is wrong, the evidence you saw, and the specific change that fixes it. Record each problem once.",
                "parameters": {
                    "type": "OBJECT",
                    "properties": {
                        "area": {"type": "STRING", "description": "The screen or control, for example: Projects sheet, Send button."},
                        "severity": {"type": "STRING", "enum": ["high", "medium", "low"]},
                        "problem": {"type": "STRING", "description": "What is wrong, in one blunt sentence."},
                        "evidence": {"type": "STRING", "description": "What you saw on screen or in the log that shows it."},
                        "suggestion": {"type": "STRING", "description": "The specific change: what to move, rename, remove or add, and where."},
                        "rule": {"type": "STRING", "description": "The design section it breaks (§n), or the general UX rule by name."},
                    },
                    "required": ["area", "severity", "problem", "evidence", "suggestion", "rule"],
                },
            },
            {
                "name": "report_bug",
                "description": "Record one bug a user would hit, with the evidence you saw. Record each bug once.",
                "parameters": {
                    "type": "OBJECT",
                    "properties": {
                        "title": {"type": "STRING"},
                        "layer": {"type": "STRING", "enum": ["frontend", "backend", "both"]},
                        "severity": {"type": "STRING", "enum": ["high", "medium", "low"]},
                        "confidence": {"type": "STRING", "enum": list(CONFIDENCE),
                                       "description": "confirmed: seen twice or shown by the log. suspected: seen once."},
                        "screen": {"type": "STRING"},
                        "steps": {"type": "STRING", "description": "Numbered steps from the app's start."},
                        "expected": {"type": "STRING"},
                        "actual": {"type": "STRING"},
                        "evidence": {"type": "STRING", "description": "Exact log lines or on-screen text. Required."},
                    },
                    "required": ["title", "layer", "severity", "screen", "steps", "expected", "actual", "evidence"],
                },
            },
            {
                "name": "finish",
                "description": "Stop: the app has been explored or no useful action is left.",
                "parameters": {"type": "OBJECT", "properties": {"summary": {"type": "STRING"}}, "required": ["summary"]},
            },
        ]
    }
]


_secret_values: list = []


def set_secrets(values) -> None:
    """Exact values (the saved GitHub token) that must never leave this process."""
    _secret_values[:] = [v for v in values if v]


def redact(text: str) -> str:
    for value in _secret_values:
        text = text.replace(value, "[redacted]")
    for pattern in KEY_PATTERNS:
        text = pattern.sub("[redacted]", text)
    return text


# ---------------------------------------------------------------- screen model

@dataclass
class Element:
    index: int
    label: str
    resource_id: str
    cls: str
    bounds: tuple
    editable: bool

    @property
    def center(self):
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2

    @property
    def blocked(self) -> bool:
        short_id = self.resource_id.rsplit("/", 1)[-1].replace("_", " ")
        return bool(BLOCKED.search(self.label) or BLOCKED.search(short_id))


def _bounds(text):
    match = BOUNDS.match(text or "")
    return tuple(int(v) for v in match.groups()) if match else None


def _descendant_texts(node):
    found = []
    for child in node.iter("node"):
        if child is node:
            continue
        for value in (child.get("text") or "", child.get("content-desc") or ""):
            if value.strip():
                found.append(value.strip())
    return found


def parse_elements(xml_text: str, width: int, height: int) -> list:
    """Clickable or editable, enabled, on-screen controls, numbered in order."""
    root = ET.fromstring(xml_text)
    elements = []
    for node in root.iter("node"):
        if node.get("enabled") != "true":
            continue
        bounds = _bounds(node.get("bounds"))
        if not bounds:
            continue
        x1, y1, x2, y2 = bounds
        if x2 <= x1 or y2 <= y1 or x2 <= 0 or y2 <= 0 or x1 >= width or y1 >= height:
            continue
        editable = "EditText" in (node.get("class") or "")
        if not (node.get("clickable") == "true" or editable):
            continue
        label = (node.get("text") or "").strip() or (node.get("content-desc") or "").strip()
        if not label:
            label = " ".join(_descendant_texts(node))[:120]
        elements.append(
            Element(len(elements), label, node.get("resource-id") or "", node.get("class") or "", bounds, editable)
        )
    return elements


def visible_text(xml_text: str, width: int, height: int, limit: int = 60) -> list:
    """Text of nodes that are at least partly on screen."""
    root = ET.fromstring(xml_text)
    texts = []
    for node in root.iter("node"):
        bounds = _bounds(node.get("bounds"))
        text = (node.get("text") or "").strip()
        if not text or not bounds:
            continue
        x1, y1, x2, y2 = bounds
        if x2 <= 0 or y2 <= 0 or x1 >= width or y1 >= height:
            continue
        texts.append(text)
    return texts[:limit]


def describe(elements, texts, step, max_steps, last) -> str:
    lines = [f"Action {step} (at most {max_steps}). Last action: {last}", "", "Controls on screen (use the number):"]
    if not elements:
        lines.append("(none)")
    for e in elements:
        kind = e.cls.rsplit(".", 1)[-1]
        suffix = " (text field)" if e.editable else ""
        lines.append(f"[{e.index}] {kind} '{e.label[:120]}'{suffix}")
    lines += ["", "Text on screen: " + " | ".join(texts)]
    return redact("\n".join(lines))


# ---------------------------------------------------------------- devices

def to_small_jpeg(png: bytes):
    """Smaller image for the model. Falls back to the PNG when ImageMagick is missing."""
    try:
        proc = subprocess.run(
            ["convert", "png:-", "-resize", "720x720>", "-quality", "70", "jpeg:-"],
            input=png, capture_output=True, timeout=60,
        )
        if proc.returncode == 0 and proc.stdout:
            return "image/jpeg", proc.stdout
    except (OSError, subprocess.TimeoutExpired):
        pass
    return "image/png", png


class Adb:
    def __init__(self, serial=None, package=DEBUG_PACKAGE, adb="adb"):
        self.base = [adb] + (["-s", serial] if serial else [])
        self.package = package
        self._log_offset = 0

    def run(self, *args, timeout=60) -> bytes:
        return subprocess.run(self.base + list(args), capture_output=True, timeout=timeout).stdout

    def shell(self, command: str, timeout=60) -> str:
        return self.run("shell", command, timeout=timeout).decode("utf-8", "replace").replace("\r", "")

    def screen_size(self):
        match = re.search(r"(\d+)x(\d+)", self.shell("wm size"))
        if not match:
            raise RuntimeError("could not read the screen size (is a device connected?)")
        return int(match.group(1)), int(match.group(2))

    def record_start(self, seconds: int, size):
        w, h = size
        cmd = self.base + ["shell", "screenrecord", "--time-limit", str(seconds), "--bit-rate", str(CLIP_BITRATE),
                           "--size", f"{w}x{h}", CLIP_REMOTE]
        return subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def record_stop(self, handle):
        # SIGINT lets screenrecord finish the file. If the time limit already ended it, this does nothing.
        self.shell("pkill -INT screenrecord || killall -INT screenrecord || true", timeout=20)
        try:
            handle.wait(timeout=30)
        except subprocess.TimeoutExpired:
            handle.kill()

    def pull(self, remote: str, local: Path):
        self.run("pull", remote, str(local), timeout=300)

    def rm(self, remote: str):
        self.shell(f"rm -f {remote}")

    def screenshot(self) -> bytes:
        for attempt in range(3):
            png = self.run("exec-out", "screencap", "-p", timeout=30)
            if png.startswith(b"\x89PNG"):
                return png
            time.sleep(1 + attempt)   # the screen can be busy for a moment
        raise RuntimeError("screencap returned no image three times")

    def ui_xml(self) -> str:
        """The UI hierarchy. A dump taken mid-animation can fail; retry, then return an empty screen."""
        for attempt in range(3):
            # One round trip; the old file is removed first, so a failed dump cannot return a stale screen.
            text = self.run("exec-out", "sh", "-c",
                            "rm -f /sdcard/ui-agent.xml; uiautomator dump /sdcard/ui-agent.xml >/dev/null 2>&1; "
                            "cat /sdcard/ui-agent.xml").decode("utf-8", "replace")
            try:
                ET.fromstring(text)
                return text
            except ET.ParseError:
                time.sleep(1 + attempt)
        return "<hierarchy/>"

    def tap(self, x: int, y: int):
        self.shell(f"input tap {x} {y}")

    def swipe(self, x1, y1, x2, y2, ms=300):
        self.shell(f"input swipe {x1} {y1} {x2} {y2} {ms}")

    def key_back(self):
        self.shell("input keyevent 4")

    def type_text(self, text: str):
        self.shell(f"input text {shlex.quote(text.replace(' ', '%s'))}")

    def _log_size(self) -> int:
        out = self.shell(f"run-as {self.package} stat -c %s {RUNTIME_LOG} 2>/dev/null || echo 0").strip()
        return int(out) if out.isdigit() else 0

    def reset_log_offset(self):
        self._log_offset = self._log_size()

    def app_log_delta(self) -> str:
        """New runtime.log text since the last call. The file rotates at 2 MiB."""
        size = self._log_size()
        if size < self._log_offset:
            self._log_offset = 0
        if size == self._log_offset:
            return ""
        text = self.shell(f"run-as {self.package} tail -c +{self._log_offset + 1} {RUNTIME_LOG}")
        self._log_offset = size
        return text

    def logcat_delta(self) -> str:
        out = self.shell("logcat -d -v brief *:W; logcat -c")   # read, then clear, in one round trip
        return "\n".join(l for l in out.splitlines() if re.search(r"opencode|AndroidRuntime", l, re.I))


class StepTimer:
    """Seconds spent in each part of one step, so a slow run shows where the time goes."""

    def __init__(self, clock=time.monotonic):
        self.clock = clock
        self.mark = clock()
        self.parts = {}

    def lap(self, name: str) -> None:
        now = self.clock()
        self.parts[name] = round(now - self.mark, 2)
        self.mark = now

    def total(self) -> float:
        return round(sum(self.parts.values()), 2)


def record_size(size, max_height=CLIP_MAX_HEIGHT):
    """Recording size: the device size, scaled down only when taller than max_height. Even numbers, as the encoder needs."""
    w, h = size
    if h > max_height:
        w, h = round(w * max_height / h), max_height
    return max(2, w - w % 2), max(2, h - h % 2)


def probe_seconds(path: Path):
    """Length of a media file in seconds (ffprobe), or None when ffprobe is missing or cannot read the file."""
    try:
        out = subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", str(path)],
                             capture_output=True, text=True, timeout=60).stdout.strip()
        return round(float(out), 2)
    except (OSError, ValueError, subprocess.TimeoutExpired):
        return None


class ScreenClips:
    """Records the screen in clips of about a minute while the agent works.

    A clip is cut only between actions, so each clip records the steps first_step..last_step.
    clips.json lists them; the review uses it to match a clip to the transcript.
    """

    def __init__(self, device, out_dir: Path, size, clip_seconds=CLIP_SECONDS, clock=time.monotonic,
                 probe=probe_seconds):
        self.device = device
        self.dir = out_dir / "clips"
        self.size = record_size(size)
        self.probe = probe
        self.clip_seconds = clip_seconds
        self.clock = clock
        self.clips = []
        self.notes = []
        self.handle = None
        self.t0 = 0.0
        self.first_step = 1

    def start(self, step: int):
        self.dir.mkdir(parents=True, exist_ok=True)
        self._open(step)

    def roll(self, step: int):
        """Call after each action: cut the clip once it is old enough."""
        if self.handle is not None and self.clock() - self.t0 >= self.clip_seconds:
            self._close(step)
            self._open(step + 1)

    def stop(self, step: int):
        if self.handle is not None:
            self._close(step)
        self._write()

    def _open(self, step: int):
        self.first_step = step
        self.t0 = self.clock()
        self.started = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        try:
            self.handle = self.device.record_start(self.clip_seconds, self.size)
        except Exception as exc:  # recording is optional: the run goes on without video
            self.handle = None
            self.notes.append(f"step {step}: could not start recording: {exc}")

    def _close(self, last_step: int):
        handle, self.handle = self.handle, None
        seconds = round(self.clock() - self.t0)
        try:
            self.device.record_stop(handle)
            name = f"clip-{len(self.clips) + 1:03d}.mp4"
            local = self.dir / name
            self.device.pull(CLIP_REMOTE, local)
            self.device.rm(CLIP_REMOTE)
            size = local.stat().st_size if local.is_file() else 0
            if size > 0:
                media = self.probe(local)
                valid = size >= MIN_CLIP_BYTES and (media is None or media >= 1.0)
                self.clips.append({"file": f"clips/{name}", "index": len(self.clips) + 1,
                                   "first_step": self.first_step, "last_step": last_step,
                                   "started_utc": self.started, "seconds": seconds,
                                   "media_seconds": media, "bytes": size, "valid": valid})
                if not valid:
                    self.notes.append(f"steps {self.first_step}-{last_step}: clip looks wrong "
                                      f"({media} s of video, {size} bytes)")
            else:
                self.notes.append(f"steps {self.first_step}-{last_step}: the clip is empty")
        except Exception as exc:
            self.notes.append(f"steps {self.first_step}-{last_step}: no clip ({exc})")

    def _write(self):
        self.dir.parent.mkdir(parents=True, exist_ok=True)
        (self.dir.parent / "clips.json").write_text(json.dumps(
            {"clip_seconds": self.clip_seconds, "size": list(self.size), "clips": self.clips,
             "notes": self.notes}, indent=2))


def parse_keys(raw: str) -> list:
    """Keys from the secret. Commas (also the Persian one), semicolons or new lines separate keys; quotes, spaces and
    invisible characters are dropped (the same rule as ai-review.yml). Duplicates are removed, order is kept."""
    text = (raw or "").replace("\u060c", ",").replace(";", ",").replace("\n", ",").replace("\r", ",")
    keys = []
    for part in text.split(","):
        clean = re.sub(r"[^A-Za-z0-9._\-]", "", part)
        if clean and clean not in keys:
            keys.append(clean)
    return keys


def screen_signature(elements) -> tuple:
    """What a batch needs to stay valid: the controls and where they are. Text typed into a field is left out."""
    return tuple((e.cls, "" if e.editable else e.label, e.bounds) for e in elements)


class Gemini:
    """Gemini calls with key rotation. Each key is tried in turn on the current model. A key that hits its limit
    (HTTP 429), is refused (401, 403, or an invalid key), or times out moves the call to the next key. When every key
    has failed on Helium, the calls move to Hydrogen and start again from the first key. Overload errors (500, 503)
    retry on the same key up to three times, then move on like any other failure. The conversation goes with every
    call, so a new key or model continues where the last one stopped."""

    def __init__(self, keys, sleep=time.sleep, models=MODELS):
        self.keys = parse_keys(keys) if isinstance(keys, str) else [k for k in keys if k]
        if not self.keys:
            raise ValueError("no Gemini key")
        self.models = tuple(models)
        self.model_index = 0
        self.key_index = 0
        self.sleep = sleep
        self.thinking_ok = True
        self.requests = 0          # HTTP calls made, retries included (the quota counts these)

    @property
    def model(self) -> str:
        """The model answering now (the report names it)."""
        return self.models[self.model_index]

    def _rotate(self, why: str) -> None:
        self.key_index += 1
        if self.key_index < len(self.keys):
            print(f"{self.model}: switching to key {self.key_index + 1} of {len(self.keys)} ({why})", flush=True)
            return
        self.key_index = 0
        self.model_index += 1
        if self.model_index >= len(self.models):
            raise RuntimeError("every Gemini key is used up or refused on " + " and ".join(self.models)
                               + "; wait for the quota to reset or enable billing in Google AI Studio")
        print(f"switching to {self.model} (every key reached its limit on the last model)", flush=True)

    def turn(self, contents, system, tools, thinking: str = "routine") -> dict:
        same_key_retries = 0
        while True:
            generation = {"temperature": 0.3, "maxOutputTokens": 16384}
            level = THINKING_LEVELS.get(self.model, {}).get(thinking)
            if level and self.thinking_ok:
                generation["thinkingConfig"] = {"thinkingLevel": level}
            if self.model_index > 0:
                # Thought signatures belong to the model that made them; this value tells the API to skip the check.
                for message in contents:
                    for part in message.get("parts", []):
                        if "thoughtSignature" in part:
                            part["thoughtSignature"] = "skip_thought_signature_validator"
            body = {
                "systemInstruction": {"parts": [{"text": system}]},
                "contents": contents,
                "tools": tools,
                "generationConfig": generation,
            }
            data = json.dumps(body).encode()
            request = urllib.request.Request(
                ENDPOINT.format(model=self.model),
                data=data,
                headers={"x-goog-api-key": self.keys[self.key_index], "Content-Type": "application/json"},
            )
            self.requests += 1
            try:
                with urllib.request.urlopen(request, timeout=300) as response:
                    payload = json.loads(response.read())
                break
            except urllib.error.HTTPError as err:
                raw = err.read().decode("utf-8", "replace")
                detail = raw[:300]
                if err.code == 400 and self.thinking_ok and "thinking" in raw.lower():
                    self.thinking_ok = False
                    print("the API refused the thinking setting; sending without it", flush=True)
                    continue
                if err.code in (500, 503) and same_key_retries < 3:
                    same_key_retries += 1
                    self.sleep(15 * same_key_retries)
                    continue
                if err.code in (429, 401, 403, 500, 503) or (err.code == 400 and "API_KEY_INVALID" in detail):
                    print(f"{self.model} key {self.key_index + 1}: HTTP {err.code} {redact(detail)}", flush=True)
                    self._rotate(f"HTTP {err.code}")
                    same_key_retries = 0
                    continue
                raise RuntimeError(f"model call failed with HTTP {err.code}: {redact(detail)}") from None
            except OSError as err:   # network error or timeout (HTTPError is handled above): try the next key
                print(f"{self.model} key {self.key_index + 1}: {type(err).__name__}", flush=True)
                self._rotate(type(err).__name__)
                same_key_retries = 0
                continue
        candidates = payload.get("candidates") or []
        if not candidates:
            feedback = json.dumps(payload.get("promptFeedback", {}))[:300]
            raise RuntimeError(f"model returned no candidates: {redact(feedback)}")
        return candidates[0].get("content") or {"role": "model", "parts": []}


# ---------------------------------------------------------------- agent

@dataclass
class Finding:
    title: str
    layer: str
    severity: str
    screen: str
    steps: str
    expected: str
    actual: str
    evidence: str
    step: int
    confidence: str = "suspected"


class Agent:
    def __init__(self, device, model, out_dir: Path, max_steps=150, sleep=time.sleep,
                 to_image=to_small_jpeg, secret=None, goal="", clips=None, checks=(), request_budget=0):
        set_secrets([secret] if secret else [])
        self.goal = goal.strip()
        self.checks = [str(c) for c in checks]     # the numbered checks the verdicts refer to
        self.request_budget = request_budget       # model requests allowed for the run (0 = no cap)
        self.critiques = []
        self.stop_reason = ""
        self.verdicts = {}
        self.tap_counts = {}
        self.secret = secret or ""
        self.device = device
        self.model = model
        self.out_dir = out_dir
        self.max_steps = max_steps
        self.sleep = sleep
        self.to_image = to_image
        self.size = (0, 0)
        self.clips = clips

    def run(self) -> dict:
        findings, transcript, contents = [], [], []
        summary = None
        finished = False
        seconds = []
        self.verdicts, self.tap_counts = {}, {}
        self.critiques, self.stop_reason = [], ""
        self.size = self.device.screen_size()
        self.device.reset_log_offset()
        last = "none yet: the app is open on its first screen."
        last_step = 0
        trouble = False            # the last turn had a refusal or an error: the next step thinks harder
        idle = 0                   # actions in a row with no progress (see _progressed)
        if self.clips is not None:
            self.clips.start(1)
        pool = ThreadPoolExecutor(max_workers=3)
        try:
            shot_future = pool.submit(self.device.screenshot)
            xml = self.device.ui_xml()
            png = shot_future.result()
            self._save(findings, transcript, summary)     # a report exists even if the first request fails
            for step in range(1, self.max_steps + 1):
                last_step = step
                if self.request_budget and getattr(self.model, "requests", 0) >= self.request_budget:
                    self.stop_reason = (f"Stopped: the request budget ({self.request_budget} model requests) ran out "
                                        "before the agent finished. Run again with a higher max_requests to continue.")
                    break
                timer = StepTimer()
                mime, image = self.to_image(png)
                timer.lap("image")
                elements = parse_elements(xml, *self.size)
                texts = visible_text(xml, *self.size)
                self._drop_old_images(contents)
                self._prune(contents)
                prompt = describe(elements, texts, step, self.max_steps, last)
                self._add_user(contents, [
                    {"inlineData": {"mimeType": mime, "data": base64.b64encode(image).decode()}},
                    {"text": prompt},
                ])
                system = SYSTEM + design_rules_block() + (f"\n\nRun goal:\n{self.goal}" if self.goal else "")
                thinking = "deep" if step == 1 or step % DEEP_EVERY == 0 or trouble else "routine"
                turn = self.model.turn(contents, system, TOOLS, thinking=thinking)
                timer.lap("model")
                contents.append(turn)
                calls = [p["functionCall"] for p in turn.get("parts", []) if "functionCall" in p]
                if not calls:
                    self._add_user(contents, [{"text": "No tool was called. Call exactly one tool."}])
                    last = "the model did not call a tool; asked again."
                    trouble = True
                    continue
                trouble = False
                base = screen_signature(elements)     # the controls the model chose from
                current = elements
                halt = ""                             # why the rest of this turn is skipped
                responses, executed, first = [], [], True
                for position, call in enumerate(calls):
                    name = call.get("name", "")
                    args = call.get("args") or {}
                    if not halt and position >= MAX_BATCH:
                        halt = f"only {MAX_BATCH} actions run in one turn; ask again for this one."
                    if not halt and position and screen_signature(current) != base:
                        halt = "the screen changed after the earlier action; look at the new screen first."
                    if halt:
                        responses.append(self._skipped(name, halt))
                        continue
                    before = screen_signature(current)
                    atimer = StepTimer()
                    result = self._act(name, args, current, findings, step)
                    atimer.lap("action")
                    settled = None
                    if name in DEVICE_ACTIONS:
                        png, xml, result["log"], settled = self._after_device(pool, png)
                        atimer.lap("settle")
                        current = parse_elements(xml, *self.size)
                    idle = 0 if self._progressed(name, before, current, result) else idle + 1
                    responses.append({"functionResponse": {"name": name, "response": result}})
                    entry_seconds = {**timer.parts, **atimer.parts} if first else dict(atimer.parts)
                    first = False
                    transcript.append({"step": step, "action": name, "args": args, "result": result,
                                       "settled": settled, "seconds": entry_seconds})
                    seconds.append(round(sum(entry_seconds.values()), 2))
                    executed.append(f"{name} {json.dumps(args)} -> {result.get('result', '')}")
                    if self._failed(result):
                        trouble = True
                        halt = "an earlier action was refused or failed; look at the screen before acting again."
                    if idle >= STALL_LIMIT + STALL_GRACE:
                        summary = f"Stopped without finishing: no progress for {idle} actions."
                        halt = "the run has stopped: no progress."
                    if name == "finish":
                        summary = str(args.get("summary", ""))
                        finished = True
                        halt = "the run has finished."
                self._add_user(contents, responses)
                last = "; ".join(executed)
                if idle >= STALL_LIMIT and not finished:
                    last += (f" | No progress for {idle} actions: no new screen, ruling, or finding. Rule on the checks "
                             "you can now, or finish.")
                if self.clips is not None:
                    self.clips.roll(step)
                print(f"step {step}: " + ", ".join(f"{k} {v}s" for k, v in timer.parts.items())
                      + "; " + ", ".join(call.get("name", "") for call in calls), flush=True)
                self._save(findings, transcript, summary)
                if summary is not None:
                    break
            else:
                self.stop_reason = f"Stopped at the step limit ({self.max_steps}) before the agent finished."
        finally:
            pool.shutdown(wait=True)
            if self.clips is not None:
                self.clips.stop(last_step)
            self._write(findings, transcript, summary, finished=finished)
            self._notices(transcript)
        return {"actions": len(transcript), "bugs": len(findings),
                "confirmed": sum(1 for f in findings if f.confidence == "confirmed"),
                "critiques": len(self.critiques),
                "finished": finished,
                "verdicts": {n: v["verdict"] for n, v in sorted(self.verdicts.items())},
                "seconds_per_action": round(sum(seconds) / len(seconds), 1) if seconds else 0}

    @staticmethod
    def _progressed(name, before, current, result) -> bool:
        """Progress is new information: the screen changed, a check was ruled, a bug was recorded, or the log shows
        an error the run has not seen. Repeated taps on the same screen are not progress."""
        text = str(result.get("result", ""))
        if name in ("judge_check", "report_bug", "critique") and text.startswith("Recorded"):
            return True
        if screen_signature(current) != before:
            return True
        return bool(ERROR_LINE.search(str(result.get("log", ""))))

    def _after_device(self, pool, before_png):
        """Wait until the screen stops changing (two screenshots in a row match), then read the controls and the logs
        in parallel. Returns (screenshot, ui xml, log text, whether the screen settled before the limit)."""
        previous = before_png
        settled = False
        for poll in range(1, IDLE_MAX_POLLS + 1):
            self.sleep(IDLE_POLL_SECONDS)
            current = self.device.screenshot()
            if poll >= IDLE_MIN_POLLS and current == previous:
                settled = True
                previous = current
                break
            previous = current
        xml_future = pool.submit(self.device.ui_xml)
        logs = self._logs()
        return previous, xml_future.result(), logs, settled

    @staticmethod
    def _failed(result: dict) -> bool:
        """A refusal, a bad control number, or an error in the new logs: the rest of the turn is skipped."""
        text = str(result.get("result", ""))
        if text.startswith(("Refused", "There is no control", "Control ", "No saved token")):
            return True
        return bool(ERROR_LINE.search(str(result.get("log", ""))))

    @staticmethod
    def _skipped(name: str, halt: str) -> dict:
        return {"functionResponse": {"name": name, "response": {"result": f"Skipped: {halt}"}}}

    def _notices(self, transcript) -> None:
        """Run annotations (also on a failed run): clip checks and the time per action."""
        if self.clips is not None:
            good = sum(1 for c in self.clips.clips if c.get("valid"))
            print(f"::notice title=clips::{len(self.clips.clips)} clips, {good} valid, {len(self.clips.notes)} notes")
        seconds = [sum(entry.get("seconds", {}).values()) for entry in transcript]
        if seconds:
            print(f"::notice title=timing::{len(seconds)} actions, {round(sum(seconds) / len(seconds), 1)} s per action")

    def _logs(self) -> str:
        lines = (self.device.app_log_delta() + "\n" + self.device.logcat_delta()).splitlines()
        lines = [l for l in lines if l.strip()][-LOG_LINES:]
        return redact("\n".join(lines))[-LOG_CHARS:]

    @staticmethod
    def _add_user(contents, parts):
        """Append to the last user turn when there is one, so turns alternate user/model as the API expects."""
        if contents and contents[-1].get("role") == "user":
            contents[-1]["parts"].extend(parts)
        else:
            contents.append({"role": "user", "parts": list(parts)})

    @staticmethod
    def _prune(contents, keep=KEEP_STEPS):
        """Older turns keep only the action results: their screen listings and log text are dropped, which keeps
        the input small on long runs. Every turn keeps at least one part, and turns still alternate."""
        users = [t for t in contents if t.get("role") == "user"]
        for turn in users[:-keep] if keep else users:
            parts = []
            for part in turn.get("parts", []):
                if "text" in part or "inlineData" in part:
                    continue
                if "functionResponse" in part:
                    fr = part["functionResponse"]
                    response = {k: v for k, v in (fr.get("response") or {}).items() if k != "log"}
                    part = {"functionResponse": {**fr, "response": response}}
                parts.append(part)
            turn["parts"] = parts or [{"text": "(earlier step)"}]

    @staticmethod
    def _drop_old_images(contents):
        """Keep only the newest screenshot. Removing the part entirely: an empty part is rejected by the API."""
        for turn in contents:
            if "parts" in turn:
                turn["parts"] = [p for p in turn["parts"] if "inlineData" not in p]

    def _element(self, index, elements):
        try:
            i = int(index)
        except (TypeError, ValueError):
            return None
        return elements[i] if 0 <= i < len(elements) else None

    def _act(self, name, args, elements, findings, step) -> dict:
        width, height = self.size
        if name in ("tap", "type_text"):
            el = self._element(args.get("index"), elements)
            if el is None:
                return {"result": f"There is no control number {args.get('index')}. Use a number from the list."}
            if el.blocked:
                return {"result": f"Refused: '{el.label or el.resource_id}' is a destructive control. Choose another."}
            if name == "tap":
                key = (screen_signature(elements), el.bounds)
                if self.tap_counts.get(key, 0) >= TAP_LIMIT:
                    return {"result": f"Refused: '{el.label or el.index}' was tapped {TAP_LIMIT} times on this screen "
                                      "with no change. Rule on the check it belongs to, or choose another control."}
                self.tap_counts[key] = self.tap_counts.get(key, 0) + 1
                self.device.tap(*el.center)
                return {"result": f"Tapped {el.index} '{el.label}'."}
            if not el.editable:
                return {"result": f"Control {el.index} is not a text field."}
            text = str(args.get("text", ""))
            if not text or len(text) > 200 or not text.isprintable():
                return {"result": "Refused: text must be 1 to 200 printable characters."}
            self.device.tap(*el.center)
            self.sleep(0.3)
            self.device.type_text(text)
            return {"result": f"Typed into {el.index} '{el.label}'."}
        if name == "type_saved_token":
            el = self._element(args.get("index"), elements)
            if el is None:
                return {"result": f"There is no control number {args.get('index')}. Use a number from the list."}
            if not self.secret:
                return {"result": "No saved token is set on this computer (GH_TOKEN is empty)."}
            if not el.editable:
                return {"result": f"Control {el.index} is not a text field."}
            self.device.tap(*el.center)
            self.sleep(0.3)
            self.device.type_text(self.secret)
            return {"result": f"Typed the saved token into {el.index} '{el.label}'."}
        if name == "press_back":
            self.device.key_back()
            return {"result": "Pressed back."}
        if name == "scroll":
            direction = args.get("direction")
            if direction not in ("up", "down"):
                return {"result": "Refused: direction must be up or down."}
            x = width // 2
            if direction == "down":
                self.device.swipe(x, int(height * 0.75), x, int(height * 0.3))
            else:
                self.device.swipe(x, int(height * 0.3), x, int(height * 0.75))
            return {"result": f"Scrolled {direction}."}
        if name == "wait":
            seconds = max(1, min(10, int(args.get("seconds", 2) or 2)))
            self.sleep(seconds)
            return {"result": f"Waited {seconds} s."}
        if name == "critique":
            return self._critique(args, step)
        if name == "judge_check":
            return self._rule(args, step)
        if name == "report_bug":
            title = str(args.get("title", "")).strip()
            if not title:
                return {"result": "Refused: a bug needs a title."}
            evidence = str(args.get("evidence", "")).strip()
            if not evidence:
                return {"result": "Refused: give the evidence you saw: the exact on-screen text or log line."}
            if any(f.title.lower() == title.lower() for f in findings):
                return {"result": "Already recorded."}
            confidence = str(args.get("confidence", "suspected"))
            findings.append(Finding(
                title=title,
                layer=str(args.get("layer", "")),
                severity=str(args.get("severity", "")),
                screen=str(args.get("screen", "")),
                steps=str(args.get("steps", "")),
                expected=str(args.get("expected", "")),
                actual=str(args.get("actual", "")),
                evidence=evidence,
                step=step,
                confidence=confidence if confidence in CONFIDENCE else "suspected",
            ))
            return {"result": "Recorded."}
        if name == "finish":
            return {"result": "Finished."}
        return {"result": f"Unknown tool '{name}'."}

    def _critique(self, args, step) -> dict:
        """critique: one UX problem, the evidence for it, and the specific change that fixes it."""
        fields = {k: str(args.get(k, "")).strip() for k in ("area", "problem", "evidence", "suggestion", "rule")}
        for key in ("area", "problem", "suggestion"):
            if not fields[key]:
                return {"result": f"Refused: a critique needs its {key}."}
        if not fields["rule"]:
            return {"result": "Refused: name the rule it breaks: a design section (§n) or a general UX rule."}
        if not fields["evidence"]:
            return {"result": "Refused: give the evidence you saw: what is on screen that shows the problem."}
        severity = str(args.get("severity", ""))
        if severity not in SEVERITY_RANK:
            return {"result": "Refused: severity must be high, medium, or low."}
        key = (fields["area"].lower(), fields["problem"].lower()[:80])
        if any((c["area"].lower(), c["problem"].lower()[:80]) == key for c in self.critiques):
            return {"result": "Already recorded."}
        self.critiques.append({**fields, "severity": severity, "step": step})
        return {"result": "Recorded."}

    def _rule(self, args, step) -> dict:
        """judge_check: one ruling per check, final once given (only not_reached can be replaced)."""
        if not self.checks:
            return {"result": "Refused: this run has no numbered checks. Record bugs instead."}
        try:
            number = int(args.get("check"))
        except (TypeError, ValueError):
            return {"result": f"Refused: check must be a number from 1 to {len(self.checks)}."}
        if not 1 <= number <= len(self.checks):
            return {"result": f"Refused: there is no check {number}. The checks run from 1 to {len(self.checks)}."}
        verdict = str(args.get("verdict", ""))
        if verdict not in VERDICTS:
            return {"result": "Refused: verdict must be pass, fail, or not_reached."}
        evidence = str(args.get("evidence", "")).strip()
        if verdict != "not_reached" and not evidence:
            return {"result": "Refused: a pass or fail needs the evidence you saw."}
        if verdict == "pass":
            rules = str(args.get("rules", "")).strip()
            cited = {int(n) for n in re.findall(r"§\s*(\d+)", rules)}
            missing = [f"§{n}" for n in range(13) if n not in cited]
            if not rules or missing or "copy" not in rules.lower():
                gaps = missing + ([] if "copy" in rules.lower() else ["the copy rules"])
                return {"result": "Refused: before a pass, check the screen against every design section, §0 to §12, "
                                  "and the copy rules, and name each one you checked. Missing: " + ", ".join(gaps or ["all"]) + "."}
        previous = self.verdicts.get(number)
        if previous and previous["verdict"] != "not_reached":
            return {"result": f"Already ruled: check {number} is {previous['verdict']}. A ruling is final."}
        self.verdicts[number] = {"check": self.checks[number - 1], "verdict": verdict,
                                 "evidence": evidence, "step": step}
        return {"result": f"Recorded: check {number} is {verdict}."}

    def _write(self, findings, transcript, summary, finished=True):
        # Run annotations (readable through the GitHub API), so a result is visible without the artifact.
        confirmed = sum(1 for f in findings if f.confidence == "confirmed")
        counts = {v: sum(1 for r in self.verdicts.values() if r["verdict"] == v) for v in VERDICTS}
        unjudged = len(self.checks) - len(self.verdicts)
        print(f"::notice title=ui-agent::{len(transcript)} actions, {len(self.critiques)} critiques, "
              f"{confirmed} confirmed bugs, {len(findings) - confirmed} suspected; checks: {counts['pass']} pass, "
              f"{counts['fail']} fail, {counts['not_reached']} not reached, {unjudged} unjudged"
              + ("" if finished else " (did not finish)"))
        # GitHub reads a comma or a colon inside a title as the end of the title, so titles are escaped.
        for c in self.critiques:
            title = _prop(f"critique ({c['severity']}, {c['area']})")
            print(f"::notice title={title}::" + redact(c["problem"]).replace("\n", " "))
        for f in findings:
            title = _prop(f"bug ({f.confidence}, {f.severity}, {f.layer})")
            print(f"::notice title={title}::" + redact(f"{f.title} - {f.screen}").replace("\n", " "))
        self._save(findings, transcript, summary)

    def _save(self, findings, transcript, summary):
        """Write the report and the transcript now. Called after every step, so an interrupted run keeps its steps."""
        self.out_dir.mkdir(parents=True, exist_ok=True)
        text = build_report(findings, transcript, summary or self.stop_reason or None, self.model.model,
                            checks=self.checks, verdicts=self.verdicts, critiques=self.critiques)
        _atomic_write(self.out_dir / "ui-agent-report.md", text)
        _atomic_write(self.out_dir / "ui-agent-transcript.json",
                      redact(json.dumps(transcript, indent=2, ensure_ascii=False)))


def _atomic_write(path: Path, text: str) -> None:
    """Write through a temp file, so an interrupted write never leaves a half-written file."""
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(text, encoding="utf-8")
    os.replace(tmp, path)


def _prop(text: str) -> str:
    """Escape a value of a workflow command property (title=...), as GitHub reads it."""
    return (text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
            .replace(":", "%3A").replace(",", "%2C"))


def _terminate(signum, _frame):
    """SIGTERM (for example a cancelled CI job): leave through the normal path, so the report is saved first."""
    print(f"::error title=agent::stopped by signal {signum}; the report holds the steps finished so far.", flush=True)
    raise SystemExit(128 + signum)


def build_report(findings, transcript, summary, model_name, checks=(), verdicts=None, critiques=()) -> str:
    """Verdicts first (one line per check), then the UX critique, then confirmed bugs by severity, then suspected."""
    verdicts = verdicts or {}
    ordered_critiques = sorted(critiques, key=lambda c: (SEVERITY_RANK.get(c["severity"], 3), c["step"]))
    confirmed = sorted((f for f in findings if f.confidence == "confirmed"),
                       key=lambda f: (SEVERITY_RANK.get(f.severity, 3), f.step))
    suspected = sorted((f for f in findings if f.confidence != "confirmed"),
                       key=lambda f: (SEVERITY_RANK.get(f.severity, 3), f.step))
    lines = [
        "# AI UI review",
        "",
        f"Model: `{model_name}`. Actions taken: {len(transcript)}. UX critiques: {len(critiques)}. "
        f"Confirmed bugs: {len(confirmed)}. Suspected: {len(suspected)}.",
        "",
        f"Result: {summary or 'Not finished: the run stopped before the agent finished.'}",
        "",
    ]
    if checks:
        lines += ["## Checks", ""]
        for number, text in enumerate(checks, 1):
            record = verdicts.get(number)
            if record is None:
                lines.append(f"{number}. **NOT JUDGED.** {text}")
            else:
                lines.append(f"{number}. **{record['verdict'].upper().replace('_', ' ')}.** {text}")
                if record["evidence"]:
                    lines.append(f"   Evidence: {record['evidence']} (step {record['step']})")
            lines.append("")
    if critiques:
        lines += [f"## UX critique ({len(critiques)})", ""]
        for number, c in enumerate(ordered_critiques, 1):
            lines += [
                f"{number}. **[{c['severity']}] {c['area']}.** {c['problem']}",
                f"   Evidence: {c['evidence']} (step {c['step']})",
                f"   Change: {c['suggestion']}",
                f"   Rule: {c.get('rule', '')}",
                "",
            ]
    if not confirmed:
        lines += ["No confirmed bugs in this run.", ""]
    for number, f in enumerate(confirmed, 1):
        lines += [
            f"## {number}. {f.title}",
            "",
            f"Layer: {f.layer}. Severity: {f.severity}. Screen: {f.screen}. Found at step {f.step}.",
            "",
            "Steps to reproduce:",
            f.steps,
            "",
            f"Expected: {f.expected}",
            "",
            f"Actual: {f.actual}",
            "",
        ]
        if f.evidence:
            lines += ["Evidence:", "```text", f.evidence.replace("```", "'''"), "```", ""]
    if suspected:
        lines += ["## Suspected (seen once; check before acting on them)", ""]
        for f in suspected:
            first = f.evidence.splitlines()[0] if f.evidence else "-"
            lines.append(f"- **{f.title}** ({f.severity}, {f.layer}, {f.screen}, step {f.step}). Evidence: {first}")
        lines.append("")
    return redact("\n".join(lines)) + "\n"


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="Developer-only UI bug agent for the OpenCode Android app.")
    parser.add_argument("--out", required=True, help="directory for the report and transcript")
    parser.add_argument("--max-steps", type=int, default=150)
    parser.add_argument("--serial", help="adb serial of the emulator or phone")
    parser.add_argument("--package", default=DEBUG_PACKAGE)
    parser.add_argument("--api-key-env", default="AI_STUDIO_API_KEY")
    parser.add_argument("--token-env", default="GH_TOKEN", help="env var holding the test GitHub token (optional)")
    parser.add_argument("--focus", default="", help="a feature id from features.json: its goal and numbered checks")
    parser.add_argument("--goal", default="", help="extra note for this run, in plain words (for example the test repo)")
    parser.add_argument("--no-video", action="store_true", help="do not record screen clips")
    parser.add_argument("--max-requests", type=int, default=0,
                        help="most model requests for the run, retries included (0 = no cap)")
    args = parser.parse_args(argv)
    keys = parse_keys(os.environ.get(args.api_key_env, ""))
    if not keys:
        print(f"{args.api_key_env} is not set (or holds no key).", file=sys.stderr)
        return 2
    if not 1 <= args.max_steps <= 300:
        print("--max-steps must be between 1 and 300.", file=sys.stderr)
        return 2
    goal, checks = args.goal, []
    if args.focus:
        import focus    # ui-agent/focus.py, next to this file
        try:
            brief = focus.brief(args.focus)
            checks = focus.checks(args.focus)
        except ValueError as exc:
            print(str(exc), file=sys.stderr)
            return 2
        goal = brief + ("\n" + args.goal if args.goal else "")
    if args.max_requests < 0:
        print("--max-requests must be 0 or more.", file=sys.stderr)
        return 2
    signal.signal(signal.SIGTERM, _terminate)
    device = Adb(args.serial, args.package)
    clips = None if args.no_video else ScreenClips(device, Path(args.out), device.screen_size())
    agent = Agent(device, Gemini(keys), Path(args.out), args.max_steps,
                  secret=os.environ.get(args.token_env, "") or None, goal=goal, clips=clips, checks=checks,
                  request_budget=args.max_requests)
    try:
        result = agent.run()
    except Exception:
        # Also shown as run annotations (readable through the GitHub API), with secrets redacted.
        for line in traceback.format_exc().strip().splitlines()[-8:]:
            print("::error title=agent::" + redact(line).replace("\r", " "))
        raise
    print(json.dumps(result))
    return 0


if __name__ == "__main__":
    sys.exit(main())
