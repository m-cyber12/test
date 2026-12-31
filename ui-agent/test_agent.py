"""Offline tests for agent.py: no emulator, no network. Run: python3 -m unittest -v test_agent"""
import contextlib
import io
import json
import re
import unittest.mock
import tempfile
import unittest
from pathlib import Path

import agent

SAMPLE = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
<node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="p" content-desc="" clickable="false" enabled="true" bounds="[0,0][1080,1920]">
 <node index="0" text="Worktrees" class="android.widget.TextView" clickable="false" enabled="true" bounds="[40,100][400,160]" resource-id="" content-desc=""/>
 <node index="1" text="" class="android.widget.FrameLayout" clickable="true" enabled="true" bounds="[900,80][1040,220]" resource-id="io.github.NoxiferaDev.opencode.debug:id/refresh" content-desc="">
   <node index="0" text="" class="android.widget.ImageView" clickable="false" enabled="true" bounds="[920,100][1020,200]" resource-id="" content-desc="Refresh"/>
 </node>
 <node index="2" text="" class="android.widget.EditText" clickable="true" enabled="true" bounds="[40,300][1040,400]" resource-id="" content-desc=""/>
 <node index="3" text="Delete" class="android.widget.Button" clickable="true" enabled="true" bounds="[40,500][400,600]" resource-id="" content-desc=""/>
 <node index="4" text="Hidden" class="android.widget.Button" clickable="true" enabled="false" bounds="[40,700][400,800]" resource-id="" content-desc=""/>
 <node index="5" text="Offscreen" class="android.widget.Button" clickable="true" enabled="true" bounds="[40,2000][400,2100]" resource-id="" content-desc=""/>
 <node index="6" text="" class="android.widget.Button" clickable="true" enabled="true" bounds="[40,700][400,800]" resource-id="io.github.NoxiferaDev.opencode.debug:id/close_button" content-desc=""/>
</node></hierarchy>
"""

SECRET = "AIzaSyDUMMYKEY0123456789ABCDE"


class FakeDevice:
    def __init__(self, log_chunks):
        self.actions = []
        self.log_chunks = list(log_chunks)

    def screen_size(self):
        return 1080, 1920

    def reset_log_offset(self):
        self.actions.append(("reset",))

    def screenshot(self):
        return b"\x89PNG fake"

    def ui_xml(self):
        return SAMPLE

    def tap(self, x, y):
        self.actions.append(("tap", x, y))

    def swipe(self, *a):
        self.actions.append(("swipe",) + a)

    def key_back(self):
        self.actions.append(("back",))

    def type_text(self, text):
        self.actions.append(("type", text))

    def app_log_delta(self):
        return self.log_chunks.pop(0) if self.log_chunks else ""

    def logcat_delta(self):
        return ""


class ScriptedModel:
    def __init__(self, turns):
        self.model = "fake-model"
        self.turns = list(turns)
        self.image_counts = []
        self.sent = []
        self.requests = 0

    def turn(self, contents, system, tools, thinking="routine"):
        self.thinking = getattr(self, "thinking", []) + [thinking]
        self.requests += 1
        # The API rejects a part with no field set (HTTP 400), so every part must carry exactly one field.
        for turn in contents:
            for part in turn.get("parts", []):
                assert len(part) == 1, f"malformed part sent to the model: {part.keys()}"
        roles = [c.get("role") for c in contents]
        assert all(a != b for a, b in zip(roles, roles[1:])), f"turns do not alternate: {roles}"
        self.image_counts.append(sum(1 for c in contents for p in c.get("parts", []) if "inlineData" in p))
        self.sent.append(json.dumps(contents))
        return self.turns.pop(0)


def call(name, **args):
    return {"role": "model", "parts": [{"functionCall": {"name": name, "args": args}}]}


ALL_RULES = "§0 ok, §1 ok, §2 ok, §3 ok, §4 ok, §5 ok, §6 ok, §7 ok, §8 ok, §9 ok, §10 ok, §11 ok, §12 ok, copy rules ok"


class BatchTests(unittest.TestCase):
    """Up to three actions per turn; a changed screen or a refusal skips the rest."""

    def run_agent(self, turns, device=None, max_steps=5):
        out = Path(tempfile.mkdtemp())
        device = device or FakeDevice(log_chunks=[""] * 20)
        model = ScriptedModel(turns)
        result = agent.Agent(device, model, out, max_steps=max_steps, sleep=lambda _s: None,
                             to_image=lambda png: ("image/png", png)).run()
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        return result, transcript, model, device

    def test_actions_in_one_turn_run_in_order_when_the_screen_holds(self):
        turn = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 1}}},
            {"functionCall": {"name": "tap", "args": {"index": 1}}},
            {"functionCall": {"name": "finish", "args": {"summary": "ok"}}},
        ]}
        result, transcript, model, device = self.run_agent([turn])
        self.assertEqual([t["action"] for t in transcript], ["tap", "tap", "finish"])
        self.assertTrue(result["finished"])
        self.assertEqual(len(model.turns), 0)

    def test_batch_is_capped_at_three(self):
        # Two safe controls, a back press, then a fourth action: the fourth is skipped by the batch cap.
        turn = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
            {"functionCall": {"name": "tap", "args": {"index": 1}}},
            {"functionCall": {"name": "press_back", "args": {}}},
            {"functionCall": {"name": "press_back", "args": {}}},
        ]}
        result, transcript, model, device = self.run_agent([turn, call("finish", summary="done")])
        self.assertEqual([t["action"] for t in transcript][:3], ["tap", "tap", "press_back"])
        sent = model.sent[1]
        self.assertIn("only 3 actions run in one turn", sent)

    def test_refused_action_skips_the_rest_of_the_turn(self):
        turn = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 999}}},
            {"functionCall": {"name": "tap", "args": {"index": 1}}},
        ]}
        result, transcript, model, device = self.run_agent([turn, call("finish", summary="done")])
        self.assertEqual([t["action"] for t in transcript], ["tap", "finish"])
        self.assertIn("an earlier action was refused", model.sent[1])

    def test_screen_change_skips_the_rest_of_the_turn(self):
        changing = FakeDevice(log_chunks=[""] * 20)
        # The controls the model chose from come first; after the tap they change (a new screen).
        xmls = iter([SAMPLE] + ["<hierarchy></hierarchy>"] * 40)
        changing.ui_xml = lambda: next(xmls)
        turn = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 1}}},
            {"functionCall": {"name": "tap", "args": {"index": 1}}},
        ]}
        result, transcript, model, device = self.run_agent([turn, call("finish", summary="done")], device=changing)
        self.assertEqual([t["action"] for t in transcript], ["tap", "finish"])
        self.assertIn("the screen changed after the earlier action", model.sent[1])

    def test_settle_stops_as_soon_as_two_frames_match(self):
        device = FakeDevice(log_chunks=[""] * 20)
        frames = iter([b"A", b"A"] + [b"A"] * 40)
        device.screenshot = lambda: next(frames)
        turn = call("tap", index=1)
        _, transcript, _, _ = self.run_agent([turn, call("finish", summary="done")], device=device)
        self.assertTrue(transcript[0]["settled"])

    def test_settle_gives_up_after_the_maximum(self):
        device = FakeDevice(log_chunks=[""] * 20)
        counter = iter(range(10_000))
        device.screenshot = lambda: bytes([next(counter) % 251])
        _, transcript, _, _ = self.run_agent([call("tap", index=1), call("finish", summary="done")], device=device)
        self.assertFalse(transcript[0]["settled"])

    def test_thinking_is_deep_on_step_one_and_after_a_refusal(self):
        _, _, model, _ = self.run_agent([call("tap", index=999), call("finish", summary="done")])
        self.assertEqual(model.thinking, ["deep", "deep"])
        _, _, model, _ = self.run_agent([call("tap", index=1), call("finish", summary="done")], max_steps=5)
        self.assertEqual(model.thinking[0], "deep")

    def test_routine_steps_use_routine_thinking(self):
        turns = [call("tap", index=1) for _ in range(3)] + [call("finish", summary="done")]
        _, _, model, _ = self.run_agent(turns)
        self.assertEqual(model.thinking[1:3], ["routine", "routine"])


class PruneTests(unittest.TestCase):
    def build(self, steps):
        contents = []
        for step in range(steps):
            agent.Agent._add_user(contents, [{"text": f"screen listing {step}"}])
            contents.append({"role": "model", "parts": [{"functionCall": {"name": "tap", "args": {"index": 1}}}]})
            agent.Agent._add_user(contents, [{"functionResponse": {
                "name": "tap", "response": {"result": f"Tapped {step}", "log": f"log {step}"}}}])
        return contents

    def test_only_the_last_five_steps_keep_their_screen_text_and_logs(self):
        contents = self.build(9)
        agent.Agent._prune(contents)
        users = [t for t in contents if t["role"] == "user"]
        for old in users[:-5]:
            self.assertFalse(any("text" in p and p["text"].startswith("screen listing") for p in old["parts"]))
            self.assertFalse(any("log" in p.get("functionResponse", {}).get("response", {}) for p in old["parts"]))
            self.assertTrue(old["parts"])
        for recent in users[-5:]:
            self.assertTrue(any("log" in p.get("functionResponse", {}).get("response", {}) for p in recent["parts"]))
        roles = [c["role"] for c in contents]
        self.assertTrue(all(a != b for a, b in zip(roles, roles[1:])))

    def test_pruning_never_leaves_an_empty_turn(self):
        contents = [{"role": "user", "parts": [{"text": "x"}]}, {"role": "model", "parts": [{"text": "y"}]}] * 10
        agent.Agent._prune(contents, keep=2)
        self.assertTrue(all(c["parts"] for c in contents))


class ParseTests(unittest.TestCase):
    def setUp(self):
        self.elements = agent.parse_elements(SAMPLE, 1080, 1920)

    def test_keeps_only_enabled_visible_controls(self):
        labels = [e.label for e in self.elements]
        self.assertEqual(labels, ["Refresh", "", "Delete", ""])  # Hidden (disabled) and Offscreen are dropped

    def test_edit_text_is_editable(self):
        self.assertTrue(self.elements[1].editable)
        self.assertFalse(self.elements[0].editable)

    def test_destructive_labels_and_ids_are_blocked(self):
        self.assertTrue(self.elements[2].blocked)   # "Delete"
        self.assertTrue(self.elements[3].blocked)   # resource id ends in close_button
        self.assertFalse(self.elements[0].blocked)  # "Refresh"

    def test_center_is_inside_bounds(self):
        self.assertEqual(self.elements[2].center, (220, 550))

    def test_visible_text(self):
        self.assertEqual(agent.visible_text(SAMPLE, 1080, 1920), ["Worktrees", "Delete", "Hidden"])  # Offscreen is dropped

    def test_redact(self):
        self.assertNotIn(SECRET, agent.redact(f"key={SECRET} end"))


class LoopTests(unittest.TestCase):
    def run_agent(self, turns, log_chunks, max_steps=10):
        out = Path(tempfile.mkdtemp())
        device = FakeDevice(log_chunks)
        model = ScriptedModel(turns)
        result = agent.Agent(device, model, out, max_steps=max_steps, sleep=lambda _s: None,
                             to_image=lambda png: ("image/png", png)).run()
        return result, device, model, out

    def test_blocked_tap_is_refused_and_good_tap_runs(self):
        turns = [
            call("tap", index=2),                       # "Delete": refused, no tap
            call("tap", index=0),                       # Refresh: tapped at its centre (970, 150)
            call("report_bug", title="Refresh does nothing", layer="frontend", severity="low", confidence="confirmed",
                 screen="Worktrees", steps="1. Tap Refresh", expected="List reloads", actual="Nothing changes",
                 evidence="E/OpenCode: none"),
            call("finish", summary="Looked at the list."),
        ]
        result, device, _model, out = self.run_agent(turns, ["", f"I/OpenCode: server up {SECRET}\n"])
        self.assertNotIn(("tap", 220, 550), device.actions)
        self.assertIn(("tap", 970, 150), device.actions)
        self.assertEqual({k: result[k] for k in ("actions", "bugs", "finished")}, {"actions": 4, "bugs": 1, "finished": True})
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("Refused", transcript[0]["result"]["result"])
        self.assertIn("server up", transcript[1]["result"]["log"])  # log lines came back after the tap
        report = (out / "ui-agent-report.md").read_text()
        self.assertIn("## 1. Refresh does nothing", report)
        self.assertIn("Looked at the list.", report)

    def test_secrets_never_reach_the_report_or_transcript(self):
        turns = [call("tap", index=0), call("finish", summary=f"done {SECRET}")]
        _result, _device, _model, out = self.run_agent(turns, [f"token {SECRET}\n"])
        for name in ("ui-agent-report.md", "ui-agent-transcript.json"):
            self.assertNotIn(SECRET, (out / name).read_text())

    def test_only_the_latest_screenshot_is_sent(self):
        turns = [call("tap", index=0), call("tap", index=0), call("finish", summary="ok")]
        _result, _device, model, _out = self.run_agent(turns, [])
        self.assertEqual(model.image_counts, [1, 1, 1])

    def test_batch_runs_both_taps_when_the_controls_hold_and_unknown_tool_is_reported(self):
        two = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
        ]}
        turns = [two, call("launch_rockets"), call("finish", summary="ok")]
        _result, device, _model, out = self.run_agent(turns, [])
        self.assertEqual(device.actions.count(("tap", 970, 150)), 2)
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("Unknown tool", transcript[2]["result"]["result"])

    def test_saved_token_is_typed_but_never_shown_to_the_model(self):
        token = "github_pat_TESTTOKEN0123456789abcdef"
        turns = [call("type_saved_token", index=1), call("finish", summary="ok")]
        out = Path(tempfile.mkdtemp())
        device = FakeDevice([])
        model = ScriptedModel(turns)
        agent.Agent(device, model, out, max_steps=5, sleep=lambda _s: None,
                    to_image=lambda png: ("image/png", png), secret=token).run()
        self.assertIn(("type", token), device.actions)
        for sent in model.sent:
            self.assertNotIn(token, sent)
        for name in ("ui-agent-report.md", "ui-agent-transcript.json"):
            self.assertNotIn(token, (out / name).read_text())
        agent.set_secrets([])

    def test_saved_token_refuses_when_unset_or_not_a_field(self):
        turns = [call("type_saved_token", index=1), call("type_saved_token", index=0), call("finish", summary="ok")]
        _result, device, _model, out = self.run_agent(turns, [])
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("No saved token", transcript[0]["result"]["result"])
        self.assertIn("No saved token", transcript[1]["result"]["result"])
        self.assertFalse(any(a and a[0] == "type" for a in device.actions))

        turns = [call("type_saved_token", index=0), call("finish", summary="ok")]
        out = Path(tempfile.mkdtemp())
        device = FakeDevice([])
        agent.Agent(device, ScriptedModel(turns), out, max_steps=5, sleep=lambda _s: None,
                    to_image=lambda png: ("image/png", png), secret="github_pat_TESTTOKEN0123456789abcdef").run()
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("not a text field", transcript[0]["result"]["result"])
        self.assertFalse(any(a and a[0] == "type" for a in device.actions))
        agent.set_secrets([])

    def test_step_limit_without_finish(self):
        result, _device, _model, out = self.run_agent([call("press_back")] * 2, [], max_steps=2)
        self.assertEqual({k: result[k] for k in ("actions", "bugs", "finished")}, {"actions": 2, "bugs": 0, "finished": False})
        self.assertIn("Stopped at the step limit", (out / "ui-agent-report.md").read_text())

    def test_bad_index_and_text_limits(self):
        turns = [call("tap", index=99), call("type_text", index=1, text="x" * 300), call("finish", summary="ok")]
        _result, device, _model, out = self.run_agent(turns, [])
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("no control number 99", transcript[0]["result"]["result"])
        self.assertIn("1 to 200", transcript[1]["result"]["result"])
        self.assertFalse(any(a and a[0] == "type" for a in device.actions))


class RecordingDevice(FakeDevice):
    """Fake device with the four screen-recording calls ScreenClips uses."""
    def __init__(self, log_chunks=(), fail_start=False, empty=False):
        super().__init__(log_chunks)
        self.starts = []
        self.stops = 0
        self.pulled = []
        self.removed = []
        self.fail_start = fail_start
        self.empty = empty

    def record_start(self, seconds, size):
        if self.fail_start:
            raise RuntimeError("no screenrecord")
        self.starts.append((seconds, size))
        return object()

    def record_stop(self, handle):
        self.stops += 1

    def pull(self, remote, local):
        self.pulled.append(remote)
        local.write_bytes(b"" if self.empty else b"mp4-bytes")

    def rm(self, remote):
        self.removed.append(remote)


class ClipTests(unittest.TestCase):
    def clock(self):
        now = [0.0]
        return now, (lambda: now[0])

    def test_clips_are_cut_between_actions_and_cover_their_steps(self):
        out = Path(tempfile.mkdtemp())
        device = RecordingDevice()
        now, clock = self.clock()
        clips = agent.ScreenClips(device, out, (1080, 2400), clip_seconds=60, clock=clock)
        now[0] = 0; clips.start(1)
        now[0] = 30; clips.roll(1)          # 30 s old: no cut yet
        now[0] = 61; clips.roll(2)          # 61 s old: cut, steps 1-2
        now[0] = 100; clips.stop(3)         # second clip, steps 3-3
        self.assertEqual(device.starts, [(60, (864, 1920)), (60, (864, 1920))])
        index = json.loads((out / "clips.json").read_text())
        self.assertEqual([(c["first_step"], c["last_step"]) for c in index["clips"]], [(1, 2), (3, 3)])
        self.assertTrue((out / "clips" / "clip-001.mp4").is_file())
        self.assertTrue((out / "clips" / "clip-002.mp4").is_file())
        self.assertEqual(device.stops, 2)
        self.assertEqual(device.removed, [agent.CLIP_REMOTE, agent.CLIP_REMOTE])

    def test_empty_clip_is_noted_not_listed(self):
        out = Path(tempfile.mkdtemp())
        device = RecordingDevice(empty=True)
        now, clock = self.clock()
        clips = agent.ScreenClips(device, out, (1080, 2400), clock=clock)
        clips.start(1); now[0] = 5; clips.stop(1)
        index = json.loads((out / "clips.json").read_text())
        self.assertEqual(index["clips"], [])
        self.assertTrue(any("empty" in n for n in index["notes"]))

    def test_recording_that_cannot_start_does_not_stop_the_run(self):
        out = Path(tempfile.mkdtemp())
        device = RecordingDevice(log_chunks=[""], fail_start=True)
        model = ScriptedModel([call("finish", summary="ok")])
        clips = agent.ScreenClips(device, out, (1080, 2400))
        result = agent.Agent(device, model, out, max_steps=5, sleep=lambda _s: None,
                             to_image=lambda png: ("image/png", png), clips=clips).run()
        self.assertTrue(result["finished"])
        index = json.loads((out / "clips.json").read_text())
        self.assertEqual(index["clips"], [])
        self.assertTrue(any("could not start" in n for n in index["notes"]))

    def test_agent_without_a_recorder_writes_no_clips(self):
        result, _device, _model, out = LoopTests().run_agent([call("finish", summary="ok")], [""])
        self.assertTrue(result["finished"])
        self.assertFalse((out / "clips.json").exists())



class GeminiTests(unittest.TestCase):
    """Key rotation and the Helium -> Hydrogen switch. Network calls are replaced by a scripted fake."""

    def setUp(self):
        import io
        import urllib.error
        self.io = io
        self.urllib_error = urllib.error
        self.calls = []        # (model, key) for each request
        self.script = []       # per call: an int (HTTP status), a dict (ok payload), or an exception
        self.sleeps = []

    def _fake_urlopen(self, request, timeout=None):
        model = request.full_url.rsplit("/", 1)[1].split(":")[0]
        key = request.get_header("X-goog-api-key")
        self.calls.append((model, key))
        step = self.script.pop(0)
        if isinstance(step, int):
            detail = b'{"error": {"message": "quota"}}' if step == 429 else b'{"error": {"message": "nope"}}'
            raise self.urllib_error.HTTPError(request.full_url, step, "err", {}, self.io.BytesIO(detail))
        if isinstance(step, BaseException):
            raise step
        return _Resp(json.dumps(step).encode())

    def _ok(self, text="ok"):
        return {"candidates": [{"content": {"role": "model", "parts": [{"text": text}]}}]}

    def _gemini(self, keys):
        from unittest import mock
        g = agent.Gemini(keys, sleep=self.sleeps.append)
        patcher = mock.patch("urllib.request.urlopen", self._fake_urlopen)
        patcher.start()
        self.addCleanup(patcher.stop)
        return g

    def test_parse_keys_cleans_and_dedupes(self):
        self.assertEqual(agent.parse_keys(' "AIzaOne", AIzaTwo;\nAIzaThree \u060c AIzaOne'), ["AIzaOne", "AIzaTwo", "AIzaThree"])
        self.assertEqual(agent.parse_keys(""), [])

    def test_next_key_after_quota_on_same_model(self):
        g = self._gemini(["K1", "K2"])
        self.script = [429, self._ok("second key")]
        content = g.turn([{"role": "user", "parts": [{"text": "hi"}]}], "sys", [])
        self.assertEqual(content["parts"][0]["text"], "second key")
        self.assertEqual(self.calls, [("gemini-helium", "K1"), ("gemini-helium", "K2")])
        self.assertEqual(g.model, "gemini-helium")

    def test_hydrogen_after_every_key_failed_on_helium(self):
        g = self._gemini(["K1", "K2"])
        self.script = [429, 429, self._ok("from hydrogen")]
        msg = {"role": "user", "parts": [{"text": "hi", "thoughtSignature": "abc"}]}
        content = g.turn([msg], "sys", [])
        self.assertEqual(content["parts"][0]["text"], "from hydrogen")
        self.assertEqual(self.calls, [("gemini-helium", "K1"), ("gemini-helium", "K2"), ("gemini-4-hydrogen", "K1")])
        self.assertEqual(g.model, "gemini-4-hydrogen")
        self.assertEqual(msg["parts"][0]["thoughtSignature"], "skip_thought_signature_validator")

    def test_refused_key_is_skipped(self):
        g = self._gemini(["K1", "K2"])
        self.script = [401, self._ok()]
        g.turn([], "sys", [])
        self.assertEqual(self.calls[-1], ("gemini-helium", "K2"))

    def test_all_keys_on_both_models_stop_with_a_clear_message(self):
        g = self._gemini(["K1"])
        self.script = [429, 429]
        with self.assertRaises(RuntimeError) as ctx:
            g.turn([], "sys", [])
        self.assertIn("used up", str(ctx.exception))
        self.assertEqual(len(self.calls), 2)

    def test_bad_request_is_not_rotated(self):
        g = self._gemini(["K1", "K2"])
        self.script = [400]
        with self.assertRaises(RuntimeError):
            g.turn([], "sys", [])
        self.assertEqual(self.calls, [("gemini-helium", "K1")])

    def test_overload_retries_same_key(self):
        g = self._gemini(["K1", "K2"])
        self.script = [503, self._ok()]
        g.turn([], "sys", [])
        self.assertEqual(self.calls, [("gemini-helium", "K1"), ("gemini-helium", "K1")])
        self.assertEqual(len(self.sleeps), 1)

    def test_timeout_moves_to_next_key(self):
        g = self._gemini(["K1", "K2"])
        self.script = [TimeoutError("slow"), self._ok()]
        g.turn([], "sys", [])
        self.assertEqual(self.calls, [("gemini-helium", "K1"), ("gemini-helium", "K2")])

    def test_overload_that_persists_moves_to_next_key(self):
        g = self._gemini(["K1", "K2"])
        self.script = [503, 503, 503, 503, self._ok()]
        g.turn([], "sys", [])
        self.assertEqual(self.calls[-1], ("gemini-helium", "K2"))
        self.assertEqual(len(self.sleeps), 3)

    def test_request_shape(self):
        g = self._gemini("K1")
        self.script = [self._ok()]
        g.turn([{"role": "user", "parts": [{"text": "hi"}]}], "sys", [{"functionDeclarations": []}])
        self.assertEqual(self.calls, [("gemini-helium", "K1")])


class QualityAndCheckTests(unittest.TestCase):
    def test_record_size_keeps_aspect_and_caps_height(self):
        self.assertEqual(agent.record_size((1080, 2400)), (864, 1920))
        self.assertEqual(agent.record_size((720, 1280)), (720, 1280))
        self.assertEqual(agent.record_size((1081, 2401)), (864, 1920))

    def test_bitrate_is_4_mbps(self):
        device = agent.Adb.__new__(agent.Adb)
        device.base = ["adb"]
        captured = {}
        with unittest.mock.patch.object(agent.subprocess, "Popen") as popen:
            device.record_start(60, (864, 1920))
            captured["cmd"] = popen.call_args[0][0]
        self.assertIn("4000000", captured["cmd"])

    def test_wrong_clip_is_flagged_not_silently_listed(self):
        out = Path(tempfile.mkdtemp())
        device = RecordingDevice()
        now = [0.0]
        clips = agent.ScreenClips(device, out, (1080, 2400), clock=lambda: now[0], probe=lambda p: 0.2)
        clips.start(1); now[0] = 3; clips.stop(1)
        index = json.loads((out / "clips.json").read_text())
        self.assertEqual(len(index["clips"]), 1)
        self.assertFalse(index["clips"][0]["valid"])
        self.assertTrue(any("looks wrong" in n for n in index["notes"]))

    def test_good_clip_is_valid_and_records_media_length(self):
        out = Path(tempfile.mkdtemp())
        device = RecordingDevice()
        device.pull = lambda remote, local: local.write_bytes(b"x" * 50_000)   # a realistic clip size
        now = [0.0]
        clips = agent.ScreenClips(device, out, (1080, 2400), clock=lambda: now[0], probe=lambda p: 12.5)
        clips.start(1); now[0] = 12; clips.stop(1)
        clip = json.loads((out / "clips.json").read_text())["clips"][0]
        self.assertTrue(clip["valid"])
        self.assertEqual(clip["media_seconds"], 12.5)

    def test_timing_is_recorded_per_step(self):
        out = Path(tempfile.mkdtemp())
        device = RecordingDevice(log_chunks=[""])
        model = ScriptedModel([call("finish", summary="ok")])
        result = agent.Agent(device, model, out, max_steps=5, sleep=lambda _s: None,
                             to_image=lambda png: ("image/png", png)).run()
        self.assertEqual(result["seconds_per_action"], 0.0)
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertEqual(set(transcript[0]["seconds"]), {"image", "model", "action"})

    def test_step_line_is_a_maximum_not_a_target(self):
        text = agent.describe([], [], 3, 20, "tap")
        self.assertIn("at most 20", text)
        self.assertNotIn(" of 20", text)


class FocusTests(unittest.TestCase):
    def setUp(self):
        import focus
        self.focus = focus
        self.data = focus.load()

    def test_list_ids_are_unique_and_default_exists(self):
        ids = self.focus.ids(self.data)
        self.assertEqual(len(ids), len(set(ids)))
        self.assertIn(self.data["default"], ids)
        for feature in self.data["features"]:
            self.assertTrue(feature["goal"].strip())

    def test_explicit_beats_commit_marker_beats_default(self):
        self.assertEqual(self.focus.resolve("chat", "[focus:worktrees]", self.data), "chat")
        self.assertEqual(self.focus.resolve("", "fix [focus:worktrees] now", self.data), "worktrees")
        self.assertEqual(self.focus.resolve("", "plain message", self.data), self.data["default"])

    def test_unknown_focus_is_refused(self):
        with self.assertRaises(ValueError):
            self.focus.resolve("nope", "", self.data)

    def test_every_feature_has_two_to_four_checks(self):
        for feature in self.data["features"]:
            checks = feature.get("checks", [])
            self.assertTrue(2 <= len(checks) <= 4, feature["id"])
            self.assertTrue(all(c.strip().endswith(".") for c in checks), feature["id"])

    def test_brief_numbers_the_checks_the_agent_rules_on(self):
        brief = self.focus.brief("restore", self.data)
        self.assertIn("1. " + self.focus.checks("restore", self.data)[0], brief)
        self.assertIn("judge_check", brief)
        self.assertTrue(self.focus.checks("restore", self.data)[1].startswith("Cancelling"))

    def test_workflow_choices_match_the_list(self):
        text = (Path(__file__).resolve().parents[1] / ".github" / "workflows" / "ui-agent.yml").read_text(encoding="utf-8")
        block = re.search(r"\n      focus:\n(?:        .*\n)*?        options:\n((?:          - \S+\n)+)", text)
        self.assertIsNotNone(block, "the focus input must list its options")
        choices = [line.strip()[2:] for line in block.group(1).splitlines()]
        self.assertEqual(choices, self.focus.ids(self.data))


class JudgeTests(unittest.TestCase):
    """The critical-judge rules: rulings are final and need evidence, bugs need evidence, taps and stalls are bounded."""

    def run_agent(self, turns, checks=(), max_steps=30, log_chunks=()):
        out = Path(tempfile.mkdtemp())
        device = FakeDevice(list(log_chunks))
        model = ScriptedModel(turns)
        result = agent.Agent(device, model, out, max_steps=max_steps, sleep=lambda _s: None,
                             to_image=lambda png: ("image/png", png), checks=checks).run()
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        return result, transcript, model, device, out

    def test_rulings_need_evidence_and_are_final(self):
        turns = [
            call("judge_check", check=1, verdict="pass", rules=ALL_RULES, evidence=""),              # refused: no evidence
            call("judge_check", check=1, verdict="pass", rules=ALL_RULES, evidence="Title reads 'Open'"),
            call("judge_check", check=1, verdict="fail", evidence="changed my mind"),  # refused: already ruled
            call("judge_check", check=2, verdict="not_reached", evidence=""),        # allowed without evidence
            call("judge_check", check=3, verdict="pass", rules=ALL_RULES, evidence="x"),              # refused: no check 3
            call("judge_check", check=2, verdict="pass", rules=ALL_RULES, evidence="reached it at last"),  # replaces not_reached
            call("finish", summary="done"),
        ]
        result, transcript, _m, _d, _o = self.run_agent(turns, checks=["First", "Second"])
        results = [t["result"]["result"] for t in transcript]
        self.assertIn("needs the evidence", results[0])
        self.assertIn("check 1 is pass", results[1])
        self.assertIn("Already ruled", results[2])
        self.assertIn("check 2 is not_reached", results[3])
        self.assertIn("no check 3", results[4])
        self.assertEqual(result["verdicts"], {1: "pass", 2: "pass"})

    def test_run_without_checks_refuses_rulings(self):
        _r, transcript, _m, _d, _o = self.run_agent([call("judge_check", check=1, verdict="pass", rules=ALL_RULES, evidence="x"),
                                                    call("finish", summary="ok")])
        self.assertIn("no numbered checks", transcript[0]["result"]["result"])

    def test_bug_needs_evidence_and_confidence_defaults_to_suspected(self):
        turns = [
            call("report_bug", title="No evidence", layer="frontend", severity="high", screen="A",
                 steps="1. x", expected="a", actual="b", evidence=""),
            call("report_bug", title="Cut-off label", layer="frontend", severity="medium", screen="Projects",
                 steps="1. open", expected="full label", actual="'Allo'", evidence="text 'Allo'"),
            call("report_bug", title="Blink?", layer="frontend", severity="low", confidence="confirmed",
                 screen="Projects", steps="1. open", expected="steady", actual="flickers", evidence="one frame"),
            call("finish", summary="done"),
        ]
        result, transcript, _m, _d, out = self.run_agent(turns, checks=["Labels are readable"])
        self.assertIn("give the evidence", transcript[0]["result"]["result"])
        self.assertEqual((result["bugs"], result["confirmed"]), (2, 1))
        report = (out / "ui-agent-report.md").read_text()
        self.assertIn("## 1. Blink?", report)            # confirmed, now the only numbered bug
        self.assertIn("## Suspected", report)
        self.assertIn("**Cut-off label**", report)
        self.assertNotIn("No evidence", report)

    def test_report_leads_with_one_verdict_per_check(self):
        turns = [
            call("judge_check", check=1, verdict="fail", evidence="'Allo' on the permission button"),
            call("judge_check", check=2, verdict="pass", rules=ALL_RULES, evidence="Back returned to Welcome"),
            call("finish", summary="done"),
        ]
        _r, _t, _m, _d, out = self.run_agent(turns, checks=["Labels fully visible", "Back works", "Wording is clear"])
        report = (out / "ui-agent-report.md").read_text()
        self.assertIn("1. **FAIL.** Labels fully visible", report)
        self.assertIn("2. **PASS.** Back works", report)
        self.assertIn("3. **NOT JUDGED.** Wording is clear", report)
        self.assertLess(report.index("## Checks"), report.index("No confirmed bugs"))

    def test_same_control_on_an_unchanged_screen_is_refused_after_two_taps(self):
        turns = [call("tap", index=0), call("tap", index=0), call("tap", index=0), call("finish", summary="ok")]
        _r, transcript, _m, device, _o = self.run_agent(turns)
        self.assertEqual(device.actions.count(("tap", 970, 150)), 2)
        self.assertIn("tapped 2 times on this screen", transcript[2]["result"]["result"])

    def test_stall_is_announced_then_the_run_stops(self):
        turns = [call("press_back") for _ in range(20)]
        result, transcript, model, _d, out = self.run_agent(turns, max_steps=30)
        self.assertFalse(result["finished"])
        self.assertEqual(result["actions"], agent.STALL_LIMIT + agent.STALL_GRACE)
        self.assertTrue(any("No progress for 8 actions" in sent for sent in model.sent))
        self.assertIn("Stopped without finishing", (out / "ui-agent-report.md").read_text())

    def test_a_new_ruling_counts_as_progress_and_resets_the_stall(self):
        turns = [call("press_back") for _ in range(agent.STALL_LIMIT - 1)]
        turns.append(call("judge_check", check=1, verdict="pass", rules=ALL_RULES, evidence="saw it"))
        turns += [call("press_back") for _ in range(agent.STALL_LIMIT - 1)]
        turns.append(call("finish", summary="done"))
        result, _t, _m, _d, _o = self.run_agent(turns, checks=["Thing works"], max_steps=40)
        self.assertTrue(result["finished"])


class WorkflowWiringTests(unittest.TestCase):
    """The CI wiring that makes a run readable and bounded (static: the workflow is not run here)."""

    def setUp(self):
        root = Path(__file__).resolve().parents[1]
        self.yml = (root / ".github" / "workflows" / "ui-agent.yml").read_text(encoding="utf-8")
        self.script = (root / "ui-agent" / "scripts" / "ci-run.sh").read_text(encoding="utf-8")

    def test_workflow_has_no_duplicate_keys(self):
        """GitHub rejects a workflow with a repeated key (HTTP 422, 'already defined'); PyYAML silently keeps the last
        one, so this check reads the file with a loader that refuses duplicates."""
        try:
            import yaml
        except ImportError:
            self.skipTest("pyyaml is not installed")

        class Strict(yaml.SafeLoader):
            pass

        def mapping(loader, node, deep=False):
            seen = set()
            for key_node, _value in node.value:
                key = loader.construct_object(key_node, deep=deep)
                if key in seen:
                    raise AssertionError(f"duplicate key {key!r} at line {key_node.start_mark.line + 1}")
                seen.add(key)
            return loader.construct_mapping(node, deep=deep)

        Strict.add_constructor(yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG, mapping)
        yaml.load(self.yml, Loader=Strict)

    def test_verdicts_are_written_to_the_job_summary(self):
        self.assertIn("GITHUB_STEP_SUMMARY", self.yml)
        self.assertIn("ui-agent-out/ui-agent-report.md", self.yml)

    def test_runs_on_this_branch_are_queued_not_run_in_parallel(self):
        self.assertIn("concurrency:", self.yml)
        self.assertIn("cancel-in-progress: false", self.yml)

    def test_request_cap_is_an_input_and_reaches_the_agent(self):
        self.assertIn("max_requests:", self.yml)
        self.assertIn("MAX_REQUESTS:", self.yml)
        self.assertIn('--max-requests "${MAX_REQUESTS:-0}"', self.script)

    def test_ci_passes_the_focus_so_the_checks_come_from_features_json(self):
        self.assertIn('--focus "$FOCUS_ID"', self.script)
        self.assertNotIn("focus.py\" goal", self.script)


class CritiqueTests(unittest.TestCase):
    """UX critique runs: critiques need evidence and a fix, the report sorts them, the request cap stops the run, and
    the report exists after every step (so an interrupted run still has its steps)."""

    def run_agent(self, turns, checks=(), max_steps=30, request_budget=0, model=None, out=None):
        out = out or Path(tempfile.mkdtemp())
        device = FakeDevice([])
        model = model or ScriptedModel(turns)
        result = None
        try:
            result = agent.Agent(device, model, out, max_steps=max_steps, sleep=lambda _s: None,
                                 to_image=lambda png: ("image/png", png), checks=checks,
                                 request_budget=request_budget).run()
        except Exception:
            pass
        return result, model, out

    def test_critique_needs_area_evidence_and_a_change(self):
        turns = [
            call("critique", rule="§1", area="Projects", severity="high", problem="Path is cut", evidence="", suggestion="Wrap it"),
            call("critique", rule="§1", area="Projects", severity="high", problem="Path is cut", evidence="'/…' on the card",
                 suggestion="Show the last two folder names"),
            call("critique", rule="§1", area="Projects", severity="high", problem="path is CUT", evidence="again",
                 suggestion="x"),                                   # same problem, refused as already recorded
            call("critique", rule="§1", area="Permissions", severity="extreme", problem="p", evidence="e", suggestion="s"),
            call("critique", rule="§1", area="", severity="low", problem="p", evidence="e", suggestion="s"),
            call("finish", summary="done"),
        ]
        result, _m, out = self.run_agent(turns)
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        results = [t["result"]["result"] for t in transcript]
        self.assertIn("give the evidence", results[0])          # empty evidence is refused first
        self.assertEqual(results[1], "Recorded.")
        self.assertEqual(results[2], "Already recorded.")
        self.assertIn("severity must be", results[3])
        self.assertIn("needs its area", results[4])
        self.assertEqual(result["critiques"], 1)

    def test_report_sorts_critiques_by_severity_and_names_the_change(self):
        turns = [
            call("critique", rule="§1", area="Settings", severity="low", problem="Divider too thin", evidence="1 px line",
                 suggestion="Use the card border"),
            call("critique", rule="§1", area="Chat", severity="high", problem="Send is hidden under the keyboard",
                 evidence="Send at y=1900 behind the IME", suggestion="Lift the composer above the keyboard"),
            call("finish", summary="done"),
        ]
        _r, _m, out = self.run_agent(turns)
        report = (out / "ui-agent-report.md").read_text()
        self.assertIn("## UX critique (2)", report)
        self.assertLess(report.index("[high] Chat"), report.index("[low] Settings"))
        self.assertIn("Change: Lift the composer above the keyboard", report)
        self.assertIn("UX critiques: 2", report)

    def test_request_budget_stops_the_run_with_a_clear_reason(self):
        turns = [call("press_back") for _ in range(10)]
        result, model, out = self.run_agent(turns, max_steps=30, request_budget=3)
        self.assertEqual(model.requests, 3)
        self.assertFalse(result["finished"])
        report = (out / "ui-agent-report.md").read_text()
        self.assertIn("request budget (3 model requests) ran out", report)

    def test_no_budget_means_no_cap(self):
        turns = [call("press_back") for _ in range(4)] + [call("finish", summary="done")]
        result, model, _out = self.run_agent(turns, max_steps=30, request_budget=0)
        self.assertTrue(result["finished"])
        self.assertEqual(model.requests, 5)

    def test_report_is_on_disk_before_the_next_request(self):
        out = Path(tempfile.mkdtemp())

        class Peek(ScriptedModel):
            seen = None

            def turn(self, contents, system, tools, thinking="routine"):
                if self.requests == 1:       # about to send the second request: the first step must be saved
                    Peek.seen = json.loads((out / "ui-agent-transcript.json").read_text())
                    Peek.report_exists = (out / "ui-agent-report.md").exists()
                return super().turn(contents, system, tools, thinking)

        model = Peek([call("press_back"), call("finish", summary="done")])
        self.run_agent([], model=model, out=out)
        self.assertEqual(len(Peek.seen), 1)
        self.assertTrue(Peek.report_exists)

    def test_a_crash_keeps_the_steps_already_done(self):
        out = Path(tempfile.mkdtemp())

        class Crash(ScriptedModel):
            def turn(self, contents, system, tools, thinking="routine"):
                if self.requests == 1:       # the counter moves in super(): one request done, this is the second
                    raise RuntimeError("network fell over")
                return super().turn(contents, system, tools, thinking)

        with self.assertRaises(RuntimeError):
            agent.Agent(FakeDevice([]), Crash([call("press_back")]), out, max_steps=5, sleep=lambda _s: None,
                        to_image=lambda png: ("image/png", png)).run()
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertEqual([t["action"] for t in transcript], ["press_back"])
        report = (out / "ui-agent-report.md").read_text()
        self.assertIn("Actions taken: 1", report)

    def test_annotation_titles_survive_commas_and_colons(self):
        self.assertEqual(agent._prop("critique (medium, Projects: card)"), "critique (medium%2C Projects%3A card)")
        turns = [call("critique", rule="§1", area="Projects, card", severity="medium", problem="Path: cut", evidence="x",
                      suggestion="y"), call("finish", summary="done")]
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            self.run_agent(turns)
        lines = [l for l in buf.getvalue().splitlines() if l.startswith("::notice title=critique")]
        self.assertEqual(len(lines), 1)
        self.assertTrue(lines[0].startswith("::notice title=critique (medium%2C Projects%2C card)::"), lines[0])
        self.assertTrue(lines[0].endswith("Path: cut"), lines[0])

    def test_sigterm_leaves_through_the_normal_path(self):
        with self.assertRaises(SystemExit) as caught:
            agent._terminate(15, None)
        self.assertEqual(caught.exception.code, 143)

    def test_failed_writes_never_leave_a_half_report(self):
        out = Path(tempfile.mkdtemp())
        target = out / "ui-agent-report.md"
        target.write_text("old report")
        agent._atomic_write(target, "new report")
        self.assertEqual(target.read_text(), "new report")
        self.assertFalse((out / "ui-agent-report.md.tmp").exists())


class _Resp:
    def __init__(self, data):
        self._data = data

    def read(self):
        return self._data

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


class ExtremelyCriticalJudgeTest(unittest.TestCase):
    """The judge reads the design rules, passes only after a full design pass, and names the rule behind a critique."""

    def run_judge(self, turns, checks=("First",)):
        out = Path(tempfile.mkdtemp())
        device = FakeDevice([])
        model = ScriptedModel(turns)
        agent.Agent(device, model, out, max_steps=30, sleep=lambda _s: None,
                    to_image=lambda png: ("image/png", png), checks=list(checks)).run()
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        return [t["result"]["result"] for t in transcript], out

    def test_a_pass_must_name_every_design_section_and_the_copy_rules(self):
        turns = [
            call("judge_check", check=1, verdict="pass", evidence="Title reads 'Open'", rules="§0 §1 copy"),
            call("judge_check", check=1, verdict="pass", evidence="Title reads 'Open'",
                 rules="§0 §1 §2 §3 §4 §5 §6 §7 §8 §9 §10 §11 §12"),   # every section, but no copy rules
            call("judge_check", check=1, verdict="pass", evidence="Title reads 'Open'", rules=ALL_RULES),
            call("finish", summary="done"),
        ]
        results, _out = self.run_judge(turns)
        self.assertIn("Missing: §2, §3, §4, §5, §6, §7, §8, §9, §10, §11, §12", results[0])
        self.assertIn("Missing: the copy rules", results[1])
        self.assertEqual(results[2], "Recorded: check 1 is pass.")

    def test_a_fail_needs_no_design_pass(self):
        turns = [
            call("judge_check", check=1, verdict="fail", evidence="'Allo' on the permission button"),
            call("finish", summary="done"),
        ]
        results, _out = self.run_judge(turns)
        self.assertEqual(results[0], "Recorded: check 1 is fail.")

    def test_a_critique_names_the_rule_it_breaks(self):
        turns = [
            call("critique", area="Projects", severity="high", problem="Path is cut", evidence="'/...' on the card",
                 suggestion="Wrap it"),                                    # refused: no rule
            call("critique", area="Projects", severity="high", problem="Path is cut", evidence="'/...' on the card",
                 suggestion="Wrap it", rule="§5"),
            call("finish", summary="done"),
        ]
        results, _out = self.run_judge(turns)
        self.assertIn("name the rule it breaks", results[0])
        self.assertEqual(results[1], "Recorded.")

    def test_the_report_prints_the_rule_under_each_critique(self):
        turns = [
            call("critique", area="Settings", severity="low", problem="Divider too thin", evidence="1 px line",
                 suggestion="Use 2 px", rule="§3"),
            call("finish", summary="done"),
        ]
        _results, out = self.run_judge(turns)
        report = (out / "ui-agent-report.md").read_text(encoding="utf-8")
        self.assertIn("Rule: §3", report)

    def test_the_design_rules_reach_the_judge(self):
        block = agent.design_rules_block()
        self.assertIn("Design rules (docs/DESIGN.md)", block)
        self.assertIn("## 0.", block)
        self.assertIn("## 12.", block)
        self.assertIn("Be extremely critical", agent.SYSTEM)

    def test_a_missing_design_file_is_said_out_loud(self):
        with unittest.mock.patch.object(agent, "DESIGN_PATH", Path("/nonexistent/DESIGN.md")):
            block = agent.design_rules_block()
        self.assertIn("NOT AVAILABLE", block)


if __name__ == "__main__":
    unittest.main()
