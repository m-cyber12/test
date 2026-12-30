"""Offline tests for agent.py: no emulator, no network. Run: python3 -m unittest -v test_agent"""
import json
import re
import unittest.mock
import tempfile
import unittest
from pathlib import Path

import agent

SAMPLE = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
<node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="io.github.NoxiferaDev.opencode.debug" content-desc="" clickable="false" enabled="true" bounds="[0,0][1080,1920]">
 <node index="0" text="Worktrees" class="android.widget.TextView" clickable="false" enabled="true" bounds="[40,100][400,160]" resource-id="" content-desc=""/>
 <node index="1" text="" class="android.widget.FrameLayout" clickable="true" enabled="true" bounds="[900,80][1040,220]" resource-id="io.github.NoxiferaDev.opencode.debug:id/refresh" content-desc="">
   <node index="0" text="" class="android.widget.ImageView" clickable="false" enabled="true" bounds="[920,100][1020,200]" resource-id="" content-desc="Refresh"/>
 </node>
 <node index="2" text="" class="android.widget.EditText" clickable="true" enabled="true" bounds="[40,300][1040,400]" resource-id="github_token_field" password="true" content-desc=""/>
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

    def turn(self, contents, system, tools, thinking="routine"):
        self.thinking = getattr(self, "thinking", []) + [thinking]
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
        turn = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 1}}} for _ in range(4)
        ]}
        turn["parts"][-1] = {"functionCall": {"name": "finish", "args": {"summary": "ok"}}}
        result, transcript, model, device = self.run_agent([turn, call("finish", summary="done")])
        self.assertEqual([t["action"] for t in transcript][:3], ["tap", "tap", "tap"])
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
            call("report_bug", title="Refresh does nothing", layer="frontend", severity="low",
                 screen="Worktrees", steps="1. Tap Refresh", expected="List reloads", actual="Nothing changes",
                 evidence="I/OpenCode: server up"),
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

    def test_nine_tokens_parse_without_concatenation_in_supported_secret_formats(self):
        keys = [f"token-{number}" for number in range(1, 10)]
        for raw in (json.dumps(keys), " ".join(keys), "\n".join(keys), "\r\n".join(keys),
                    "; ".join(keys), "، ".join(keys), "\\n".join(keys), "\t".join(keys), "\\r\\n".join(keys),
                    "\ufeff" + ",".join(keys)):
            with self.subTest(format=repr(raw[:12])):
                self.assertEqual(agent.parse_keys(raw), keys)
        self.assertEqual(agent.parse_keys("token-one\u200b, token-two,token-one"), ["token-one", "token-two"])

    def test_concatenated_complete_google_keys_are_not_mistaken_for_one_token(self):
        keys = ["AIza" + str(number) * 35 for number in range(1, 10)]
        for delimiter in ("", "\u200b", "\ufeff"):
            with self.subTest(delimiter=repr(delimiter)):
                self.assertEqual(agent.parse_keys(delimiter.join(keys)), keys)
        self.assertEqual(len(agent.key_entries(" ".join(keys + [keys[0]]))), 10)
        self.assertEqual(len(agent.parse_keys(" ".join(keys + [keys[0]]))), 9)

    def test_all_nine_tokens_are_tried_before_model_fallback_and_selected_token_is_kept(self):
        keys = [f"token-{number}" for number in range(1, 10)]
        g = self._gemini(" ".join(keys))
        self.script = [429] * 8 + [self._ok("ninth token"), self._ok("continued")]
        contents = [{"role": "user", "parts": [{"text": "same saved screen"}]}]
        sent = []
        original = self._fake_urlopen

        def record(request, timeout=None):
            sent.append(json.loads(request.data))
            return original(request, timeout)

        with unittest.mock.patch("urllib.request.urlopen", side_effect=record), \
                unittest.mock.patch("builtins.print") as output:
            self.assertEqual(g.turn(contents, "same goal", [])["parts"][0]["text"], "ninth token")
            g.turn(contents, "same goal", [])
        self.assertEqual([key for _, key in self.calls], keys + [keys[-1]])
        self.assertTrue(all(model == agent.MODELS[0] for model, _ in self.calls))
        self.assertTrue(all(body == sent[0] for body in sent))
        notices = "\n".join(str(c.args[0]) for c in output.call_args_list)
        self.assertIn("switching to token 9/9 after HTTP 429", notices)
        self.assertTrue(all(key not in notices for key in keys))
        self.assertEqual(self.sleeps, [], "quota must rotate immediately, not retry the same limited token")

    def test_exhausted_shared_pool_does_not_restart_from_token_one_in_next_project(self):
        g = self._gemini([f"token-{number}" for number in range(1, 10)])
        self.script = [429] * 18
        with self.assertRaisesRegex(RuntimeError, "used up"):
            g.turn([], "sys", [])
        with self.assertRaisesRegex(RuntimeError, "used up"):
            g.turn([], "fresh reviewer", [])
        self.assertEqual(self.calls, [(model, f"token-{number}") for model in agent.MODELS for number in range(1, 10)])
        self.assertTrue(g.exhausted)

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

    def test_invalid_or_expired_keys_rotate_and_server_echoes_are_redacted_before_truncation(self):
        keys = ["echoed-secret-first-" + "x" * 50, "echoed-secret-second-" + "y" * 50]
        g = self._gemini(keys)
        # Do not rely on Agent's global redaction registration for this API adapter.
        agent.set_secrets([])
        self.addCleanup(agent.set_secrets, [])
        for reason in ("API_KEY_INVALID", "API_KEY_EXPIRED", "API key not valid. Please pass a valid API key."):
            g.key_index = 0
            raw = json.dumps({"message": " " * 280 + keys[0], "reason": reason}).encode()
            self.script = [self.urllib_error.HTTPError("https://example.invalid", 400, "err", {}, self.io.BytesIO(raw)), self._ok()]
            with self.subTest(reason=reason), unittest.mock.patch("builtins.print") as output:
                g.turn([], "sys", [])
            self.assertEqual(g.key_index, 1)
            self.assertTrue(all("echoed-secret-" not in str(c) for c in output.call_args_list))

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

    def test_workflow_choices_match_the_list(self):
        text = (Path(__file__).resolve().parents[1] / ".github" / "workflows" / "ui-agent.yml").read_text(encoding="utf-8")
        block = re.search(r"\n      focus:\n(?:        .*\n)*?        options:\n((?:          - \S+\n)+)", text)
        self.assertIsNotNone(block, "the focus input must list its options")
        choices = [line.strip()[2:] for line in block.group(1).splitlines()]
        self.assertEqual(choices, self.focus.ids(self.data))


class _Resp:
    def __init__(self, data):
        self._data = data

    def read(self):
        return self._data

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


if __name__ == "__main__":
    unittest.main()
