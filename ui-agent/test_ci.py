"""Input/summary/workflow/runner contracts. These tests do not build Android or call APIs."""
import base64
import copy
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest import mock

import ci
import focus

ROOT = Path(__file__).resolve().parents[1]


class InputTests(unittest.TestCase):
    def test_pushes_and_prs_are_offline_unless_explicitly_requested(self):
        for event in ("push", "pull_request"):
            plan = ci.build_plan({"GITHUB_EVENT_NAME": event})
            self.assertFalse(plan["run_device"])
        health = ci.build_plan({"GITHUB_EVENT_NAME": "push", "COMMIT_MSG": "fix [ui-agent-health]"})
        self.assertTrue(health["run_device"])
        self.assertTrue(health["skip_agent"])
        live = ci.build_plan({"GITHUB_EVENT_NAME": "push", "COMMIT_MSG": "[ui-agent-run] [focus:worktrees]"})
        self.assertTrue(live["run_device"])
        self.assertFalse(live["skip_agent"])
        self.assertEqual(live["focus"], "worktrees")
        self.assertEqual(live["max_steps"], 20)
        self.assertEqual(live["max_actions"], 20)
        # A PR title/commit cannot opt a pull_request event into a secret-bearing device run.
        self.assertFalse(ci.build_plan({"GITHUB_EVENT_NAME": "pull_request", "COMMIT_MSG": "[ui-agent-run]"})["run_device"])

    def test_dispatch_respects_false_inputs_instead_of_falling_back_to_true(self):
        plan = ci.build_plan({"GITHUB_EVENT_NAME": "workflow_dispatch", "SKIP_AGENT": "true", "RECORD_VIDEO": "false"})
        self.assertTrue(plan["run_device"])
        self.assertTrue(plan["skip_agent"])
        self.assertFalse(plan["record_video"])
        self.assertEqual(plan["max_steps"], 150)
        self.assertEqual(plan["test_repo"], "")

    def test_step_time_and_boolean_ranges_are_strict(self):
        for key, values in {"MAX_STEPS": ("-1", "301", "1.5", "1; echo bad", "-1", "99999"),
                            "MAX_ACTIONS": ("-1", "901", "forever"),
                            "MAX_MINUTES": ("0", "61", "forever"),
                            "RECORD_VIDEO": ("sometimes",), "REQUIRE_COVERAGE": ("maybe",),
                            "FAIL_ON": ("critical",)}.items():
            for value in values:
                with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                    ci.build_plan({key: value})
        self.assertEqual(ci.build_plan({"MAX_STEPS": "0300"})["max_steps"], 300)
        self.assertEqual(ci.build_plan({"MAX_STEPS": "20", "MAX_ACTIONS": "7"})["max_actions"], 7)

    def test_repository_validation_does_not_accept_urls_paths_or_injection(self):
        for value in ("owner/repo", "m-cyber12/test", "a/repo.name-with_underscore", ""):
            self.assertEqual(ci.validate_repo(value), value)
        for value in ("owner", "/repo", "owner/", "a/b/c", "https://github.com/a/b", "a/b;echo hi", "a/b\nevil=x", "a/..", "a/.", "-a/b", "a-/b"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                ci.validate_repo(value)

    def test_plan_contains_no_credentials_and_health_needs_no_key(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "plan.json"
            env = {"GITHUB_EVENT_NAME": "workflow_dispatch", "SKIP_AGENT": "1", "GH_TOKEN": "private-test-token"}
            with mock.patch.dict(os.environ, env, clear=True):
                self.assertEqual(ci.main(["plan", "--out", str(target), "--check-secrets"]), 0)
            self.assertNotIn("private-test-token", target.read_text())
            with mock.patch.dict(os.environ, {"GITHUB_EVENT_NAME": "workflow_dispatch"}, clear=True):
                self.assertEqual(ci.main(["plan", "--out", str(target), "--check-secrets"]), 1)
            self.assertTrue(target.is_file(), "keep the validated plan even when the key preflight fails")

    def test_preflight_reports_nine_configured_tokens_without_exposing_values(self):
        keys = [f"private-fixture-key-{number}" for number in range(1, 10)]
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "plan.json"
            env = {"GITHUB_EVENT_NAME": "workflow_dispatch", "AI_STUDIO_API_KEY": " ".join(keys)}
            with mock.patch.dict(os.environ, env, clear=True), mock.patch("builtins.print") as output:
                self.assertEqual(ci.main(["plan", "--out", str(target), "--check-secrets"]), 0)
            text = "\n".join(str(c.args[0]) for c in output.call_args_list)
            self.assertIn("Parsed 9 distinct configured model tokens", text)
            self.assertTrue(all(key not in text + target.read_text() for key in keys))

    def test_nine_supplied_entries_with_a_duplicate_report_eight_distinct_tokens_safely(self):
        keys = [f"private-fixture-key-{number}" for number in range(1, 9)]
        env = {"GITHUB_EVENT_NAME": "workflow_dispatch", "AI_STUDIO_API_KEY": "\n".join(keys + [keys[0]])}
        with tempfile.TemporaryDirectory() as directory, mock.patch.dict(os.environ, env, clear=True), \
                mock.patch("builtins.print") as output:
            self.assertEqual(ci.main(["plan", "--out", str(Path(directory) / "plan"), "--check-secrets"]), 0)
        text = "\n".join(str(c.args[0]) for c in output.call_args_list)
        self.assertIn("8 distinct configured model tokens from 9 supplied entries; duplicates: 1", text)
        self.assertIn("model-key-duplicates", text)
        self.assertTrue(all(key not in text for key in keys))

    def test_github_outputs_are_validated_single_line_values(self):
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "outputs"
            with mock.patch.dict(os.environ, {"SKIP_AGENT": "1", "TEST_REPO": "owner/name"}, clear=True):
                self.assertEqual(ci.main(["plan", "--out", str(Path(directory) / "plan"), "--github-output", str(output)]), 0)
            values = dict(line.split("=", 1) for line in output.read_text().splitlines())
            self.assertEqual(values["run_device"], "true")
            self.assertEqual(values["skip_agent"], "true")
            self.assertEqual(values["test_repo"], "owner/name")

    def test_malformed_or_ambiguous_focus_markers_fail_early(self):
        for message in ("[focus:]", "[focus: chat]", "[focus:CHAT]", "[focus:chat] [focus:projects]"):
            with self.subTest(message=message), self.assertRaises(ValueError):
                ci.build_plan({"GITHUB_EVENT_NAME": "push", "COMMIT_MSG": message})
        self.assertEqual(focus.resolve("chat", "[focus:]"), "chat")

    def test_catalog_references_production_and_checks_are_unique(self):
        data = focus.load()
        focus.validate(data)
        for feature in data["features"]:
            rendered = focus.goal(feature["id"], data)
            self.assertIn(feature["entry"], rendered)
            for check in feature["checks"]:
                self.assertIn(check["id"] + ":", rendered)
        duplicate = copy.deepcopy(data)
        duplicate["features"][0]["checks"].append(duplicate["features"][0]["checks"][0])
        with self.assertRaises(ValueError):
            focus.validate(duplicate)
        missing = copy.deepcopy(data)
        missing["features"][0]["sources"] = ["ui/nonexistent.kt"]
        with self.assertRaises(ValueError):
            focus.validate(missing)


class SummaryTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.plan = ci.build_plan({"GITHUB_EVENT_NAME": "workflow_dispatch", "SKIP_AGENT": "1"})
        ci.write_json(self.directory / "run-plan.json", self.plan)

    def test_health_only_never_claims_a_ui_pass(self):
        ci.write_json(self.directory / "ci-status.json", {"stage": "complete", "exit_code": 0, "health": "ok"})
        text = ci.summary(self.directory)
        self.assertIn("Runtime health passed", text)
        self.assertIn("no UI pass is claimed", text)

    def test_failed_boot_has_no_false_success(self):
        ci.write_json(self.directory / "ci-status.json", {"stage": "emulator-boot", "exit_code": 1, "health": "not_checked"})
        text = ci.summary(self.directory)
        self.assertIn("Run failed in `emulator-boot`", text)
        self.assertIn("No UI result produced", text)
        self.assertNotIn("Runtime health passed", text)

    def test_failure_before_runner_is_visible(self):
        with mock.patch.dict(os.environ, {"WORKFLOW_JOB_STATUS": "failure"}):
            text = ci.summary(self.directory)
        self.assertIn("workflow step before the device runner", text)
        self.assertIn("No UI result produced", text)

    def test_actions_summary_is_available_in_size_limited_redacted_check_annotations(self):
        ci.write_json(self.directory / "ui-agent-result.json", {
            "focus": "onboarding", "status": "blocked", "actions": 20, "bugs": 0, "stop_reason": "finished",
            "coverage": [{"id": f"check-{i}", "status": "blocked", "reason": "fixture-key " + "x" * 700}
                         for i in range(7)],
        })
        target = self.directory / "summary.md"
        with mock.patch.dict(os.environ, {"GITHUB_ACTIONS": "true", "AI_STUDIO_API_KEY": "fixture-key"}), \
                mock.patch("builtins.print") as output:
            self.assertEqual(ci.main(["summary", "--out", str(self.directory), "--github-summary", str(target)]), 0)
        annotations = [str(call.args[0]) for call in output.call_args_list
                       if call.args and str(call.args[0]).startswith("::notice title=ui-agent-summary-")]
        self.assertGreater(len(annotations), 1)
        self.assertTrue(all(len(a) < 4096 and "\n" not in a for a in annotations))
        self.assertNotIn("fixture-key", target.read_text())
        self.assertIn("20 actions", target.read_text())
        self.assertTrue(all("fixture-key" not in a for a in annotations))

    def test_blockers_and_untested_counts_are_visible_without_downloading_an_artifact(self):
        ci.write_json(self.directory / "ui-agent-result.json", {
            "focus": "chat", "status": "blocked", "actions": 12, "bugs": 0, "stop_reason": "finished",
            "coverage": [{"id": "reply", "status": "blocked", "reason": "No app provider"},
                         {"id": "drawer", "status": "not_run", "reason": "Not exercised"}],
        })
        text = ci.summary(self.directory)
        self.assertIn("blocked: **1**", text)
        self.assertIn("passed: **0**", text)
        self.assertIn("not_run: **1**", text)
        self.assertIn("No app provider", text)


class PreviewTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.evidence = self.directory / "projects/local/prepare/evidence"
        self.evidence.mkdir(parents=True)
        (self.evidence / "step-001.png").write_bytes(b"fixture png")
        (self.evidence / "step-020.png").write_bytes(b"final fixture png")
        self.jpeg = bytes.fromhex("ffd8") + b"fixture jpeg"

    def test_failed_preparation_publishes_last_available_saved_screen_for_only_requested_case(self):
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout=self.jpeg)) as run, \
                mock.patch("builtins.print") as output:
            ci.previews(self.directory, "local")
        self.assertEqual(Path(run.call_args.args[0][1]), self.evidence / "step-020.png")
        text = output.call_args.args[0]
        self.assertTrue(text.startswith("::notice title=ui-preview-local-1-1::"))
        self.assertEqual(base64.b64decode(text.split("::")[-1]), self.jpeg)
        self.assertEqual(run.call_count, 1)

    def test_latest_worktrees_ux_reproduction_is_preferred_to_the_header_fixture(self):
        folder = self.directory / "worktree-screenshots"
        folder.mkdir()
        for name in ("ux-regression.png", "header-1.8.png", "header-1.0.png"):
            (folder / name).write_bytes(b"fixture png")
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout=self.jpeg)) as run, \
                mock.patch("builtins.print"):
            ci.previews(self.directory, "worktrees")
        self.assertEqual(Path(run.call_args.args[0][1]), folder / "ux-regression.png")

    def test_worktrees_header_fixture_preview_is_separate_from_local_exploration(self):
        path = self.directory / "worktree-screenshots/header-1.0.png"
        path.parent.mkdir()
        path.write_bytes(b"fixture header screenshot")
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout=self.jpeg)) as run, \
                mock.patch("builtins.print") as output:
            ci.previews(self.directory, "worktrees")
        self.assertEqual(Path(run.call_args.args[0][1]), path)
        self.assertTrue(output.call_args.args[0].startswith("::notice title=ui-preview-worktrees-"))

    def test_header_preview_prefers_the_latest_large_text_fixture_when_available(self):
        folder = self.directory / "worktree-screenshots"
        folder.mkdir()
        for scale in ("1.0", "1.8"):
            (folder / f"header-{scale}.png").write_bytes(b"fixture header screenshot")
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout=self.jpeg)) as run, mock.patch("builtins.print"):
            ci.previews(self.directory, "worktrees")
        self.assertEqual(Path(run.call_args.args[0][1]), folder / "header-1.8.png")

    def test_ffmpeg_fallback_handles_runner_without_imagemagick(self):
        with mock.patch("subprocess.run", side_effect=[FileNotFoundError("convert"),
                        mock.Mock(returncode=0, stdout=self.jpeg)]) as run, mock.patch("builtins.print") as output:
            ci.previews(self.directory, "local")
        self.assertEqual([call.args[0][0] for call in run.call_args_list], ["convert", "ffmpeg"])
        self.assertTrue(output.called)

    def test_oversized_preview_retries_smaller_without_losing_the_saved_blocker(self):
        oversized = bytes.fromhex("ffd8") + b"x" * 25000
        with mock.patch("subprocess.run", side_effect=[mock.Mock(returncode=0, stdout=oversized),
                        mock.Mock(returncode=0, stdout=self.jpeg)]) as run, mock.patch("builtins.print") as output:
            ci.previews(self.directory, "local")
        self.assertEqual(run.call_count, 2)
        self.assertIn("400x712>", run.call_args.args[0])
        self.assertEqual(base64.b64decode(output.call_args.args[0].split("::")[-1]), self.jpeg)

    def test_preview_leaves_room_for_complete_json_and_both_projects_in_check_annotations(self):
        too_large_for_shared_budget = bytes.fromhex("ffd8") + b"x" * 14000  # base64 > 18000
        with mock.patch("subprocess.run", side_effect=[mock.Mock(returncode=0, stdout=too_large_for_shared_budget),
                        mock.Mock(returncode=0, stdout=self.jpeg)]) as run, mock.patch("builtins.print") as output:
            ci.previews(self.directory, "local")
        self.assertEqual(run.call_count, 2)
        self.assertEqual(base64.b64decode(output.call_args.args[0].split("::")[-1]), self.jpeg)

    def test_unavailable_preview_reports_why_instead_of_silently_disappearing(self):
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=1, stdout=b"")), \
                mock.patch("builtins.print") as output:
            ci.previews(self.directory, "local")
        self.assertIn("ui-preview-local-unavailable", output.call_args.args[0])

    def test_finding_cannot_publish_file_outside_the_phase_evidence_folder(self):
        ci.write_json(self.evidence.parent / "ui-agent-result.json", {
            "findings": [{"files": {"screenshot": "../../../../private.png"}}]})
        (self.directory / "private.png").write_bytes(b"not evidence")
        with mock.patch("subprocess.run") as run, mock.patch("builtins.print") as output:
            ci.previews(self.directory, "local")
        self.assertFalse(run.called)
        self.assertFalse(output.called)


class WorkflowContractTests(unittest.TestCase):
    def test_native_builds_do_not_have_job_wide_model_or_github_secrets(self):
        text = (ROOT / ".github/workflows/ui-agent.yml").read_text()
        self.assertNotIn("secrets.", text.split("jobs:", 1)[0])
        device_job = text.split("  ui-agent:\n", 1)[1]
        self.assertNotIn("secrets.", device_job.split("    steps:", 1)[0])
        self.assertIn("persist-credentials: false", text)
        self.assertLess(text.index("Ensure pinned NDK"), text.index("Build Node 26.4.0"))
        self.assertLess(text.index("Save the completed x86_64 Node build now"), text.index("Build APK, boot"))
        self.assertIn("if: needs.validate.outputs.run_device == 'true'", text)
        self.assertIn("!ui-agent-out/**/clips/**", text)
        self.assertIn("name: ui-agent-report", text)
        self.assertIn("name: ui-agent-video", text)
        compile_job = text.split("  compile:\n", 1)[1].split("  ui-agent:\n", 1)[0]
        self.assertNotIn("secrets.", compile_job)
        self.assertIn(":app:compileDebugAndroidTestKotlin", compile_job)
        self.assertIn("-PskipPayload", compile_job)
        self.assertIn("needs: [validate, compile, model-preflight]", text)
        preflight = text.split("  model-preflight:\n", 1)[1].split("  compile:\n", 1)[0]
        self.assertIn("--check-secrets", preflight)
        self.assertNotIn("secrets.", preflight.split("    steps:\n", 1)[0])
        self.assertNotIn("gradlew", preflight)
        self.assertNotIn("agent.py --", preflight)

    def test_worktrees_audits_are_separate_always_run_redacted_evidence_steps_after_device(self):
        text = (ROOT / ".github/workflows/ui-agent.yml").read_text()
        for label, project in (("local", "local"), ("GitHub", "github")):
            step = text.split("      - name: Publish " + label + " actual-Git and runtime audit\n", 1)[1].split("      - name:", 1)[0]
            self.assertIn("always()", step)
            self.assertIn("needs.validate.outputs.focus == 'worktrees-functions'", step)
            self.assertIn("needs.validate.outputs.focus == 'worktrees-ux'", step)
            self.assertIn("secrets.AI_STUDIO_API_KEY", step)
            self.assertIn("secrets.GH_TOKEN", step)
            self.assertIn("run: python3 ui-agent/audit.py --out ui-agent-out --project " + project, step)
        self.assertLess(text.index("Build APK, boot a fresh emulator"), text.index("Publish local actual-Git and runtime audit"))

    def test_complete_runtime_cache_is_abi_scoped_secret_free_and_saved_before_exploration(self):
        text = (ROOT / ".github/workflows/ui-agent.yml").read_text()
        cache = text.split("      - name: Restore complete x86_64 runtime payload", 1)[1].split("      - name: Build APK, boot", 1)[0]
        self.assertNotIn("secrets.", cache)
        self.assertIn("ui-agent-engine-x86_64-", cache)
        for source in ("phase4/scripts/**", "phase4/payload/**", "spike/opencode-v2/**", "ui-agent/x86-node26/**", "versions.lock"):
            self.assertIn(source, cache)
        self.assertIn("actions/cache/save@v4", cache)
        self.assertIn("steps.enginecache.outputs.cache-primary-key", cache)
        self.assertNotIn("restore-keys:", cache)

    def test_coverage_and_git_evidence_publish_before_optional_image_annotations(self):
        text = (ROOT / ".github/workflows/ui-agent.yml").read_text()
        coverage = text.index("      - name: Publish coverage and failure summary")
        audits = [text.index("      - name: Publish " + label + " actual-Git and runtime audit") for label in ("local", "GitHub")]
        previews = [text.index("      - name: " + label) for label in (
            "Publish permission evidence preview", "Publish Worktrees rendering preview", "Publish local Worktrees evidence preview", "Publish GitHub Worktrees evidence preview")]
        self.assertLess(coverage, min(audits))
        self.assertLess(max(audits), min(previews))

    def test_github_network_diagnostics_observe_fixed_hosts_without_overriding_network_security(self):
        script = (ROOT / "ui-agent/scripts/ci-run.sh").read_text()
        block = script.split("# Observe the runner/emulator resolver path", 1)[1].split("MOTION=0", 1)[0]
        self.assertIn('if [ "$SUITE" = 1 ]', block)
        self.assertIn('for host in api.github.com github.com', block)
        self.assertIn('timeout 10s adb -s "$SERIAL"', block)
        self.assertIn('ci.py" annotate --title worktrees-network', block)
        self.assertIn('diagnostic evidence, never a network/UI pass', block)
        self.assertNotIn('GH_TOKEN', block)
        self.assertNotIn('8.8.8.8', block)
        self.assertNotIn('-dns-server', block)
        self.assertNotIn('settings put', block)

    def test_runner_preserves_failure_exit_code_and_diagnostics_without_android(self):
        """Run the real runner up to a scripted Gradle failure. No emulator/SDK/network is invoked."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            scripts = root / "ui-agent/scripts"
            scripts.mkdir(parents=True)
            for name in ("ci.py", "focus.py", "agent.py"):
                shutil.copy(ROOT / "ui-agent" / name, root / "ui-agent" / name)
            shutil.copy(ROOT / "ui-agent/scripts/ci-run.sh", scripts / "ci-run.sh")
            source = root / "app/src/main/java/ai/opencode/android/ui/Fixture.kt"
            source.parent.mkdir(parents=True)
            source.write_text("// test fixture")
            ci.write_json(root / "ui-agent/features.json", {"default": "fixture", "features": [{
                "id": "fixture", "title": "Fixture", "goal": "Fixture", "entry": "Fixture", "sources": ["ui/Fixture.kt"],
                "checks": [{"id": "fixture", "title": "Fixture"}],
            }]})
            sdk = root / "sdk"
            (sdk / "system-images/android-34/google_apis/x86_64").mkdir(parents=True)
            emulator = sdk / "emulator/emulator"
            emulator.parent.mkdir(parents=True)
            emulator.write_text("#!/bin/sh\nexit 99\n")
            emulator.chmod(0o755)
            for name in ("assets/runtime-manifest.json", "assets/runtime-payload.tar.gz", "assets/node26-v2.zip", "jniLibs/x86_64/libnode26.so"):
                path = root / "phase4/out/engine" / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("fixture")
            gradle = root / "gradlew"
            gradle.write_text('#!/bin/sh\nif [ -n "${GH_TOKEN:-}${AI_STUDIO_API_KEY:-}${UI_AGENT_GH_TOKEN:-}" ]; then exit 99; fi\necho "fixture build failure"\nexit 7\n')
            gradle.chmod(0o755)
            (root / "tmp").mkdir()
            env = {**os.environ, "GITHUB_EVENT_NAME": "workflow_dispatch", "SKIP_AGENT": "1", "FOCUS": "fixture",
                   "MAX_STEPS": "20", "MAX_MINUTES": "1", "TEST_REPO": "", "RECORD_VIDEO": "false",
                   "FAIL_ON": "none", "REQUIRE_COVERAGE": "false", "COMMIT_MSG": "", "GITHUB_ACTIONS": "false",
                   "ANDROID_HOME": str(sdk), "ANDROID_AVD_HOME": str(root / "avd"), "RUNNER_TEMP": str(root / "tmp"),
                   "UI_AGENT_OUT": str(root / "output"), "AI_STUDIO_API_KEY": "fixture-key", "GH_TOKEN": "fixture-token"}
            proc = subprocess.run(["bash", str(scripts / "ci-run.sh")], env=env, capture_output=True, text=True, timeout=15)
            self.assertEqual(proc.returncode, 7, proc.stdout + proc.stderr)
            state = ci.read_json(root / "output/ci-status.json")
            self.assertEqual(state, {"stage": "apk-build", "health": "not_checked", "exit_code": 7})
            self.assertIn("fixture build failure", (root / "output/gradle-build.log").read_text())
            self.assertEqual(list((root / "tmp").iterdir()), [], "raw diagnostic scratch directory must be removed")


if __name__ == "__main__":
    unittest.main()
