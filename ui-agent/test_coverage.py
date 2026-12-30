"""Evidence, coverage and action-boundary regression tests; no device, keys or API calls."""
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

import agent
from test_agent import FakeDevice, RecordingDevice, SAMPLE, ScriptedModel, SECRET, call


FEATURE = {"id": "fixture", "title": "Fixture plan", "sources": [], "checks": [
    {"id": "screen", "title": "Read the worktree screen"},
    {"id": "reply", "title": "Observe a live reply", "requires": ["app provider"]},
]}


class CoverageTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.out = Path(self.directory.name)
        self.addCleanup(agent.set_secrets, [])

    def run_agent(self, turns, feature=FEATURE, device=None, **kwargs):
        self.device = device or FakeDevice([])
        self.model = ScriptedModel(turns)
        self.agent = agent.Agent(self.device, self.model, self.out, max_steps=len(turns) or 1,
                                 sleep=lambda _: None, to_image=lambda png: ("image/png", png),
                                 feature=feature, **kwargs)
        return self.agent.run()

    def test_failed_preparation_publishes_bounded_redacted_actions_and_actual_node_geometry(self):
        runner = agent.Agent(FakeDevice([]), ScriptedModel([]), self.out, secret=SECRET,
                             metadata={"phase": "prepare"})
        runner.current_xml = SAMPLE
        runner.result = {"status": "blocked"}
        transcript = [{"step": i, "action": "type_text", "args": {"text": SECRET},
                       "result": {"result": "Refused " + SECRET}} for i in range(1, 21)]
        with mock.patch("builtins.print") as output:
            runner._notices(transcript)
        annotations = [call.args[0] for call in output.call_args_list if call.args]
        text = "\n".join(annotations)
        self.assertIn("worktrees-setup-actions-", text)
        self.assertIn("worktrees-setup-nodes-", text)
        self.assertIn('"step": 9', text)
        self.assertNotIn('"step": 8,', text)
        self.assertIn('"bounds"', text)
        self.assertIn("[redacted]", text)
        self.assertNotIn(SECRET, text)
        self.assertTrue(all(len(annotation) < 4096 for annotation in annotations))

    def test_finish_requires_every_check_and_blocked_never_becomes_passed(self):
        result = self.run_agent([
            call("finish", summary="Nothing wrong"),
            call("record_check", check_id="screen", status="passed", evidence="Worktrees", reason="Title visible"),
            call("record_check", check_id="reply", status="blocked", reason="No app provider configured"),
            call("finish", summary="Screen inspected; live reply blocked"),
        ])
        self.assertEqual(result["status"], "blocked")
        self.assertTrue(result["finished"])
        self.assertIn("Refused: record outcomes", self.model.sent[1])
        self.assertEqual([c["status"] for c in result["coverage"]], ["passed", "blocked"])
        self.assertEqual(agent.exit_code(result), 0)
        self.assertEqual(agent.exit_code(result, require_coverage=True), 1)
        report = (self.out / "ui-agent-report.md").read_text()
        self.assertIn("No app provider configured", report)
        self.assertIn("not evidence that blocked or untested paths work", report)

    def test_pass_and_fail_require_an_exact_observed_quote(self):
        result = self.run_agent([
            call("record_check", check_id="screen", status="passed", evidence="A made-up title", reason="Looks fine"),
            call("record_check", check_id="screen", status="failed", evidence="Worktrees", evidence_step=999, reason="Wrong"),
            call("record_check", check_id="screen", status="passed", evidence="Worktrees", reason="Observed"),
        ])
        self.assertEqual(result["status"], "incomplete")
        self.assertEqual(result["coverage"][0]["status"], "passed")
        self.assertEqual(result["coverage"][1]["status"], "not_run")
        transcript = json.loads((self.out / "ui-agent-transcript.json").read_text())
        self.assertTrue(all(t["result"]["result"].startswith("Refused") for t in transcript[:2]))
        self.assertEqual(agent.exit_code(result), 3)

    def test_unknown_checks_and_unspecified_blockers_are_refused(self):
        self.run_agent([
            call("record_check", check_id="not-a-check", status="passed", evidence="Worktrees", reason="Yes"),
            call("record_check", check_id="screen", status="blocked", reason=""),
            call("record_check", check_id="screen", status=["passed"], reason="Invalid type"),
        ])
        self.assertTrue(all(c["status"] == "not_run" for c in self.agent.result["coverage"]))

    def test_all_recorded_passes_produce_a_passing_result(self):
        result = self.run_agent([
            call("record_check", check_id="screen", status="passed", evidence="Worktrees", reason="Seen"),
            call("record_check", check_id="reply", status="passed", evidence="Refresh", reason="Fixture assertion only"),
            call("finish", summary="Fixture complete"),
        ])
        self.assertEqual(result["status"], "passed")
        self.assertEqual(agent.exit_code(result, require_coverage=True), 0)
        self.assertEqual(json.loads((self.out / "ui-agent-result.json").read_text())["status"], "passed")

    def test_bug_rejects_invented_evidence_then_attaches_real_saved_files(self):
        fields = {"title": "Fixture issue", "layer": "frontend", "severity": "medium", "screen": "Worktrees",
                  "steps": "1. Open worktrees", "expected": "Readable title", "actual": "Fixture-only failure"}
        result = self.run_agent([
            call("report_bug", **fields, evidence="never observed"),
            call("report_bug", **fields, evidence="Worktrees", evidence_step=1),
            call("finish", summary="Observed fixture"),
        ], feature=None)
        self.assertEqual(result["bugs"], 1)
        finding = result["findings"][0]
        self.assertEqual(finding["evidence_step"], 1)
        for path in finding["files"].values():
            self.assertTrue((self.out / path).is_file())
        self.assertIn("evidence/step-001.png", (self.out / "ui-agent-report.md").read_text())
        self.assertEqual(agent.exit_code(result, fail_on="high"), 0)
        self.assertEqual(agent.exit_code(result, fail_on="medium"), 1)
        self.assertEqual(agent.exit_code(result, fail_on="low"), 1)

    def test_checklist_failures_have_medium_gate_severity(self):
        result = self.run_agent([
            call("record_check", check_id="screen", status="failed", evidence="Worktrees", reason="Fixture failed"),
            call("record_check", check_id="reply", status="blocked", reason="No provider"),
            call("finish", summary="One failed, one blocked"),
        ])
        self.assertEqual(result["status"], "findings")
        self.assertEqual(agent.exit_code(result, "high"), 0)
        self.assertEqual(agent.exit_code(result, "medium"), 1)

    def test_visible_secrets_withhold_images_and_are_redacted_from_all_text_artifacts(self):
        device = FakeDevice([])
        device.ui_xml = lambda: SAMPLE.replace('text="Worktrees"', f'text="Worktrees {SECRET}"')
        result = self.run_agent([call("finish", summary="Stopped safely")], feature=None, device=device)
        self.assertTrue(result["finished"])
        self.assertEqual(self.model.image_counts, [0])
        self.assertFalse(list((self.out / "evidence").glob("*.png")))
        for path in self.out.rglob("*"):
            if path.is_file():
                self.assertNotIn(SECRET, path.read_text(), str(path))
        self.assertNotIn(SECRET, self.model.sent[0])

    def test_visible_secrets_discard_and_disable_video(self):
        device = RecordingDevice()
        clips = agent.ScreenClips(device, self.out, (1080, 1920))
        clips.start(1)
        device.ui_xml = lambda: SAMPLE.replace('text="Worktrees"', f'text="{SECRET}"')
        self.run_agent([call("finish", summary="Stopped safely")], feature=None, device=device, clips=clips)
        self.assertFalse(list((self.out / "clips").glob("*.mp4")))
        self.assertEqual(json.loads((self.out / "clips.json").read_text())["clips"], [])
        self.assertTrue(any("credential" in note for note in clips.notes))

    def test_harness_error_keeps_partial_results_and_does_not_become_an_app_bug(self):
        model = ScriptedModel([])
        model.turn = mock.Mock(side_effect=RuntimeError(f"API refused {SECRET}"))
        runner = agent.Agent(FakeDevice([]), model, self.out, to_image=lambda png: ("image/png", png))
        with self.assertRaises(RuntimeError):
            runner.run()
        result = json.loads((self.out / "ui-agent-result.json").read_text())
        self.assertEqual(result["status"], "error")
        self.assertEqual(result["bugs"], 0)
        self.assertNotIn(SECRET, result["error"])
        self.assertEqual(agent.exit_code(result), 2)
        self.assertTrue((self.out / "evidence/step-001.png").is_file())

    def test_time_budget_cannot_be_mistaken_for_a_completed_run(self):
        clock = mock.Mock(side_effect=[0, 61])
        result = self.run_agent([], max_minutes=1, clock=clock)
        self.assertFalse(result["finished"])
        self.assertEqual(result["stop_reason"], "time_limit")
        self.assertEqual(result["status"], "incomplete")

    def test_prompt_headings_are_not_accepted_as_screen_evidence(self):
        result = self.run_agent([
            call("record_check", check_id="screen", status="passed", evidence="saved observation", reason="Invented evidence"),
        ])
        self.assertEqual(result["coverage"][0]["status"], "not_run")

    def test_last_device_action_keeps_post_action_evidence(self):
        self.run_agent([call("tap", index=0)], feature=None)
        transcript = json.loads((self.out / "ui-agent-transcript.json").read_text())
        files = transcript[0]["result"]["after"]
        self.assertIn("-after-1.png", files["screenshot"])
        self.assertTrue(all((self.out / name).is_file() for name in files.values()))

    def test_credential_exposed_after_the_last_action_still_disables_video(self):
        device = RecordingDevice()
        screens = iter([SAMPLE, SAMPLE.replace('text="Worktrees"', f'text="{SECRET}"')])
        device.ui_xml = lambda: next(screens)
        clips = agent.ScreenClips(device, self.out, (1080, 1920))
        self.run_agent([call("tap", index=0)], feature=None, device=device, clips=clips)
        transcript = json.loads((self.out / "ui-agent-transcript.json").read_text())
        self.assertNotIn("screenshot", transcript[0]["result"]["after"])
        self.assertFalse(list((self.out / "clips").glob("*.mp4")))
        self.assertNotIn(SECRET, (self.out / "evidence/step-001-after-1.xml").read_text())

    def test_model_exhaustion_does_not_break_partial_report_writing(self):
        model = agent.Gemini(["fixture-key"], sleep=lambda _: None)
        runner = agent.Agent(FakeDevice([]), model, self.out, to_image=lambda png: ("image/png", png))
        with mock.patch.object(agent.urllib.request, "urlopen", side_effect=OSError("fixture offline")):
            with self.assertRaisesRegex(RuntimeError, "every Gemini key"):
                runner.run()
        result = json.loads((self.out / "ui-agent-result.json").read_text())
        self.assertEqual(result["status"], "error")
        self.assertEqual(result["bugs"], 0)
        self.assertTrue((self.out / "ui-agent-report.md").is_file())

    def test_cli_refuses_to_mix_previous_evidence_and_does_not_delete_it(self):
        old = self.out / "evidence"
        old.mkdir()
        (old / "existing.txt").write_text("do not overwrite")
        with mock.patch.object(agent.urllib.request, "urlopen") as request:
            with self.assertRaises(SystemExit) as caught:
                agent.main(["--out", str(self.out), "--no-video"])
        self.assertEqual(caught.exception.code, 2)
        request.assert_not_called()
        self.assertEqual((old / "existing.txt").read_text(), "do not overwrite")

    def test_total_action_cap_stops_inside_a_batch_without_another_model_call(self):
        turn = {"role": "model", "parts": [
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
            {"functionCall": {"name": "tap", "args": {"index": 0}}},
            {"functionCall": {"name": "finish", "args": {"summary": "Must not execute past the cap"}}},
        ]}
        result = self.run_agent([turn, call("finish", summary="Must not call model again")], feature=None, max_actions=2)
        self.assertEqual(result["actions"], 2)
        self.assertEqual(len(self.model.sent), 1)
        self.assertEqual(result["stop_reason"], "action_limit")
        self.assertEqual(result["status"], "incomplete")
        self.assertEqual(result["limits"]["max_actions"], 2)

    def test_finish_on_last_allowed_action_is_completed(self):
        result = self.run_agent([call("finish", summary="Complete")], feature=None, max_actions=1)
        self.assertTrue(result["finished"])
        self.assertEqual(result["stop_reason"], "finished")
        self.assertEqual(result["actions"], 1)


class SafetyBoundaryTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.device = FakeDevice([])
        self.runner = agent.Agent(self.device, ScriptedModel([]), Path(self.directory.name),
                                  secret="github_pat_TESTTOKEN0123456789abcdef", sleep=lambda _: None)
        self.runner.size = (1080, 1920)
        self.addCleanup(agent.set_secrets, [])

    def element(self, label="", resource_id="", package=agent.DEBUG_PACKAGE, editable=False, password=False):
        return agent.Element(0, label, resource_id, "android.widget.EditText" if editable else "android.widget.Button",
                             (0, 0, 100, 100), editable, password, package)

    def act(self, name, element, **kwargs):
        return self.runner._act(name, {"index": 0, **kwargs}, [element], [], 1)["result"]

    def test_only_exact_known_sheet_dismissals_bypass_the_close_guard(self):
        for resource_id in agent.SAFE_DISMISS_IDS:
            with self.subTest(resource_id=resource_id):
                self.assertFalse(self.element("Close", resource_id).blocked)
        self.assertTrue(self.element("Close", "pulls_close_pr").blocked)
        self.assertTrue(self.element("Close pull request", "pulls_close").blocked)
        self.assertTrue(self.element("Close", "unknown_close").blocked)

    def test_only_real_worktree_cancel_controls_bypass_mutation_word_guards(self):
        for tag in agent.SAFE_CANCEL_IDS:
            self.assertFalse(self.element("Cancel", tag).blocked)
            self.assertTrue(self.element("Remove anyway", tag).blocked)
        self.assertTrue(self.element("Cancel", "worktree_force_confirm").blocked)
        self.assertTrue(self.element("Cancel", "unknown_delete_cancel").blocked)

    def test_long_press_is_not_a_general_unscoped_or_external_app_gesture(self):
        self.assertIn("Refused", self.act("long_press", self.element("Linked row", "worktree_chat_1")))
        self.assertIn("Refused", self.act("long_press", self.element("Link", "worktree_chat_1", package="browser")))
        self.assertFalse(any(a[0] == "swipe" for a in self.device.actions))

    def test_real_file_and_repository_write_controls_are_refused(self):
        for resource_id, label in [("changes_restore_confirm", "Restore"), ("changes_overwrite_confirm", "Go anyway"),
                                   ("remote_branch_create", "Create branch"), ("pulls_create", "Create"),
                                   ("changes_hunk_keep_123_0", "Keep"), ("changes_hunk_reject_123_0", "Reject"),
                                   ("pulls_update", "Update branch"), ("runtime_restart", "Restart")]:
            with self.subTest(resource_id=resource_id):
                self.assertIn("Refused", self.act("tap", self.element(label, resource_id)))
        self.assertFalse(any(action[0] == "tap" for action in self.device.actions))

    def test_checkpoint_only_opens_confirmation_but_cannot_override_a_write_id(self):
        label = "Keep prompt 2. Undo the prompts after it."
        self.assertFalse(self.element(label).blocked)
        self.assertTrue(self.element(label, "changes_restore_confirm").blocked)

    def test_saved_token_requires_exact_masked_app_field(self):
        cases = [self.element("Search", "provider_search", editable=True, password=True),
                 self.element("Token", "github_token_field", editable=True, password=False),
                 self.element("Token", "github_token_field", package="browser", editable=True, password=True)]
        for element in cases:
            self.assertIn("Refused", self.act("type_saved_token", element))
        self.assertFalse(any(action[0] == "type" for action in self.device.actions))
        self.assertIn("Typed", self.act("type_saved_token", self.element(resource_id="github_token_field", editable=True, password=True)))

    def test_outside_app_taps_are_refused_except_real_android_permission_denial(self):
        self.assertIn("Refused", self.act("tap", self.element("Allow", "permission_allow_button", package="com.android.permissioncontroller")))
        package = "com.android.permissioncontroller"
        deny = self.element("Don't allow", f"{package}:id/permission_deny_button", package=package)
        self.assertIn("Denied", self.act("tap", deny))
        spoofed = self.element("Don't allow", "evil:id/permission_deny_button", package=package)
        self.assertIn("Refused", self.act("tap", spoofed))
        # Google APIs system images have a Google controller window with AOSP resource ids.
        for window in agent.PERMISSION_PACKAGES:
            for owner in agent.PERMISSION_PACKAGES:
                with self.subTest(window=window, resource_owner=owner):
                    deny = self.element("Don't allow", f"{owner}:id/permission_deny_button", package=window)
                    self.assertIn("Denied", self.act("tap", deny))
        for pkg, resource in [("browser", "com.android.permissioncontroller:id/permission_deny_button"),
                              (package, "permission_deny_button"),
                              (package, "com.android.permissioncontroller:id/permission_allow_button")]:
            self.assertIn("Refused", self.act("tap", self.element("Don't allow", resource, package=pkg)))

    def test_malformed_arguments_are_refused_without_device_actions(self):
        for value in ("forever", [], {}, -1, 11, True, 1.5):
            with self.subTest(value=value):
                self.assertIn("Refused", self.runner._act("wait", {"seconds": value}, [], [], 1)["result"])
        self.assertIn("Refused", self.runner._act("tap", [0], [], [], 1)["result"])
        for value in (True, 0.5, None, -1):
            self.assertIsNone(self.runner._element(value, [self.element()]))
        self.assertEqual(self.device.actions, [])

    def test_batch_signature_covers_ids_packages_and_password_masking(self):
        base = self.element("Field", "github_token_field", editable=True, password=True)
        for changed in (self.element("Field", "other", editable=True, password=True),
                        self.element("Field", "github_token_field", package="browser", editable=True, password=True),
                        self.element("Field", "github_token_field", editable=True, password=False)):
            self.assertNotEqual(agent.screen_signature([base]), agent.screen_signature([changed]))

    def test_adb_failures_are_not_silently_treated_as_success(self):
        device = agent.Adb()
        proc = subprocess.CompletedProcess([], 1, stdout=b"", stderr=f"failure {self.runner.secret}".encode())
        with mock.patch.object(agent.subprocess, "run", return_value=proc):
            with self.assertRaises(RuntimeError) as caught:
                device.run("shell", "input text secret")
        self.assertNotIn(self.runner.secret, str(caught.exception))
        self.assertNotIn("input text", str(caught.exception))

    def test_model_image_preserves_readable_portrait_resolution(self):
        proc = subprocess.CompletedProcess([], 0, stdout=b"jpeg", stderr=b"")
        with mock.patch.object(agent.subprocess, "run", return_value=proc) as convert:
            self.assertEqual(agent.to_small_jpeg(b"png"), ("image/jpeg", b"jpeg"))
        self.assertIn("1080x1920>", convert.call_args.args[0])
        self.assertIn("80", convert.call_args.args[0])

    def test_screen_size_honors_override(self):
        device = agent.Adb()
        with mock.patch.object(device, "shell", return_value="Physical size: 1080x1920\nOverride size: 720x1280"):
            self.assertEqual(device.screen_size(), (720, 1280))

    def test_invalid_hierarchy_is_a_harness_error_not_an_empty_app(self):
        device = agent.Adb()
        with mock.patch.object(device, "run", return_value=b"dump failed"), mock.patch.object(agent.time, "sleep"):
            with self.assertRaisesRegex(RuntimeError, "no valid hierarchy"):
                device.ui_xml()

    def test_annotation_payload_cannot_inject_another_workflow_command(self):
        text = agent.annotation_text("fixture\n::error::not a command\r%0A")
        self.assertNotIn("\n", text)
        self.assertNotIn("\r", text)
        self.assertIn("%250A", text)

    def test_api_deadline_stops_before_another_request(self):
        model = agent.Gemini(["test-key"])
        model.deadline = 1
        with mock.patch.object(agent.time, "monotonic", return_value=2), mock.patch.object(agent.urllib.request, "urlopen") as request:
            with self.assertRaises(TimeoutError):
                model.turn([], "system", [])
        request.assert_not_called()


if __name__ == "__main__":
    unittest.main()
