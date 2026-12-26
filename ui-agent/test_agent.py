"""Offline tests for agent.py: no emulator, no network. Run: python3 -m unittest -v test_agent"""
import json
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

    def turn(self, contents, system, tools):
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
                 evidence="E/OpenCode: none"),
            call("finish", summary="Looked at the list."),
        ]
        result, device, _model, out = self.run_agent(turns, ["", f"I/OpenCode: server up {SECRET}\n"])
        self.assertNotIn(("tap", 220, 550), device.actions)
        self.assertIn(("tap", 970, 150), device.actions)
        self.assertEqual(result, {"actions": 4, "bugs": 1, "finished": True})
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

    def test_one_action_per_step_and_unknown_tool(self):
        two = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
        ]}
        turns = [two, call("launch_rockets"), call("finish", summary="ok")]
        _result, device, _model, out = self.run_agent(turns, [])
        self.assertEqual(device.actions.count(("tap", 970, 150)), 1)
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("Unknown tool", transcript[1]["result"]["result"])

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
        self.assertEqual(result, {"actions": 2, "bugs": 0, "finished": False})
        self.assertIn("Stopped at the step limit", (out / "ui-agent-report.md").read_text())

    def test_bad_index_and_text_limits(self):
        turns = [call("tap", index=99), call("type_text", index=1, text="x" * 300), call("finish", summary="ok")]
        _result, device, _model, out = self.run_agent(turns, [])
        transcript = json.loads((out / "ui-agent-transcript.json").read_text())
        self.assertIn("no control number 99", transcript[0]["result"]["result"])
        self.assertIn("1 to 200", transcript[1]["result"]["result"])
        self.assertFalse(any(a and a[0] == "type" for a in device.actions))


if __name__ == "__main__":
    unittest.main()
