"""Report persistence, stop/usage diagnostics and GitHub-only delivery. No APIs/devices/model spend."""
import copy
import io
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import urllib.error

import agent
import ci
import collect_report
import worktree_suite as suite
from test_agent import FakeDevice, ScriptedModel, _Resp, call

ROOT = Path(__file__).resolve().parents[1]
FEATURE = {"id": "fixture", "title": "Reporting fixture", "checks": [
    {"id": "layout", "title": "Layout"}, {"id": "remaining", "title": "Remaining"}]}
CHECK = call("record_check", check_id="layout", status="passed", evidence="Worktrees", reason="Observed layout")


class CheckpointTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.addCleanup(agent.set_secrets, [])
        self.out = Path(temp.name)

    def runner(self, model, **kwargs):
        return agent.Agent(FakeDevice([]), model, self.out, max_steps=0, max_actions=None,
                           sleep=lambda _: None, to_image=lambda png: ("image/png", png), **kwargs)

    def read(self):
        return ci.read_json(self.out / "ui-agent-result.json")

    def test_report_exists_before_every_model_call_and_immediately_after_record_check(self):
        snapshots = []
        case = self

        class InspectModel(ScriptedModel):
            def turn(self, *args, **kwargs):
                saved = case.read()
                case.assertTrue(saved["partial"])
                case.assertFalse(saved["finished"])
                case.assertEqual(saved["stop_reason"], "in_progress")
                case.assertIn("Checkpoint only", (case.out / "ui-agent-report.md").read_text())
                snapshots.append(saved)
                return super().turn(*args, **kwargs)

        progress = []
        model = InspectModel([CHECK, call("record_check", check_id="remaining", status="blocked", reason="Fixture only"),
                              call("finish", summary="Saved all observed outcomes")])
        result = self.runner(model, feature=FEATURE, on_progress=lambda r: progress.append(copy.deepcopy(r))).run()
        self.assertEqual([r["actions"] for r in snapshots], [0, 1, 2])
        self.assertEqual(snapshots[1]["coverage"][0]["status"], "passed")
        self.assertTrue(any(r["progress"]["phase"] == "after_action" and r["coverage"][0]["status"] == "passed" for r in progress))
        self.assertFalse(progress[-1]["partial"], "final callback must run before optional cleanup")
        self.assertEqual(result["status"], "blocked")
        self.assertIsNone(result["limits"]["max_actions"])

    def test_final_report_and_callback_precede_executor_and_broken_video_cleanup(self):
        snapshots = []
        clips = mock.Mock(clips=[], notes=[])

        def broken_video(_):
            self.assertFalse(self.read()["partial"])
            self.assertEqual(snapshots[-1]["stop_reason"], "finished")
            raise RuntimeError("fixture video failed")

        clips.stop.side_effect = broken_video
        pool = agent.ThreadPoolExecutor(max_workers=3)
        shutdown = pool.shutdown

        def check_shutdown(**kwargs):
            self.assertFalse(self.read()["partial"])
            self.assertEqual(kwargs, {"wait": False, "cancel_futures": True})
            shutdown(**kwargs)

        pool.shutdown = check_shutdown
        with mock.patch.object(agent, "ThreadPoolExecutor", return_value=pool):
            result = self.runner(ScriptedModel([call("finish", summary="Done")]), clips=clips,
                                 on_progress=lambda r: snapshots.append(copy.deepcopy(r))).run()
        self.assertTrue(result["finished"])
        self.assertEqual(result["bugs"], 0)
        self.assertIn("fixture video failed", result["artifact_warnings"][0])
        self.assertIn("fixture video failed", (self.out / "ui-agent-report.md").read_text())

    def test_startup_device_failure_has_a_report_without_spending_a_model_request(self):
        model = mock.Mock(model="fixture", keys=[], usage={}, last_request={})
        runner = self.runner(model)
        runner.device.screen_size = mock.Mock(side_effect=RuntimeError("fixture unavailable"))
        with self.assertRaisesRegex(RuntimeError, "unavailable"):
            runner.run()
        model.turn.assert_not_called()
        self.assertEqual(self.read()["stop_reason"], "harness_error")
        self.assertIn("fixture unavailable", (self.out / "ui-agent-report.md").read_text())

    def test_keyboard_interrupt_keeps_the_completed_check_and_exact_stop(self):
        class InterruptModel(ScriptedModel):
            def turn(self, *args, **kwargs):
                if not self.turns:
                    raise KeyboardInterrupt()
                return super().turn(*args, **kwargs)

        with self.assertRaises(KeyboardInterrupt):
            self.runner(InterruptModel([CHECK]), feature=FEATURE).run()
        saved = self.read()
        self.assertEqual(saved["stop_reason"], "interrupted")
        self.assertEqual(saved["actions"], 1)
        self.assertEqual(saved["coverage"][0]["status"], "passed")
        self.assertEqual(saved["coverage"][1]["status"], "not_run")
        self.assertNotEqual(agent.exit_code(saved, require_coverage=True), 0)

    def test_deadline_preserves_completed_coverage_and_last_pending_request(self):
        now = [0]

        class TimeoutModel(ScriptedModel):
            def turn(self, *args, **kwargs):
                if not self.turns:
                    now[0] = 61
                    raise TimeoutError("fixture deadline")
                return super().turn(*args, **kwargs)

        result = self.runner(TimeoutModel([CHECK]), feature=FEATURE, max_minutes=1, clock=lambda: now[0]).run()
        self.assertEqual(result["stop_reason"], "time_limit")
        self.assertEqual(result["progress"]["phase"], "requesting_model")
        self.assertEqual(result["progress"]["pending_checks"], ["remaining"])
        self.assertEqual(self.read()["coverage"][0]["status"], "passed")

    def test_no_tool_response_is_checkpointed_before_next_request(self):
        snapshots = []

        class Probe(ScriptedModel):
            def turn(inner, *args, **kwargs):
                snapshots.append(self.read())
                return super().turn(*args, **kwargs)

        self.runner(Probe([{"role": "model", "parts": [{"text": "No action"}]}, call("finish", summary="Done")])).run()
        self.assertEqual(snapshots[1]["actions"], 1)
        self.assertEqual(snapshots[1]["last_action"]["action"], "no_tool")

    def test_unwritable_report_prevents_any_model_call(self):
        model = ScriptedModel([])
        with mock.patch.object(model, "turn") as turn, mock.patch.object(agent, "atomic_text", side_effect=OSError("fixture full disk")):
            with self.assertRaises(OSError):
                self.runner(model).run()
        turn.assert_not_called()

    def test_failed_atomic_replace_preserves_previous_complete_checkpoint(self):
        path = self.out / "result.json"
        path.write_text('{"complete": true}')
        with mock.patch.object(Path, "replace", side_effect=OSError("fixture failed replace")):
            with self.assertRaises(OSError):
                agent.atomic_text(path, '{"complete": false}')
        self.assertEqual(json.loads(path.read_text()), {"complete": True})
        self.assertEqual(list(self.out.iterdir()), [path])

    @unittest.skipUnless(hasattr(signal, "SIGKILL"), "requires a hard process kill")
    def test_sigkill_mid_model_keeps_both_phase_and_suite_report_without_finally(self):
        script = '''
import os, signal, sys
from pathlib import Path
import agent, worktree_suite as suite
from test_agent import FakeDevice, ScriptedModel, call
out = Path(sys.argv[1]); directory = out / 'projects/local/review'
feature = {'id': 'fixture', 'checks': [{'id': 'layout', 'title': 'Layout'}, {'id': 'remaining', 'title': 'Remaining'}]}
class HardKill(ScriptedModel):
    def turn(self, *args, **kwargs):
        if not self.turns:
            os.kill(os.getpid(), signal.SIGKILL)
        return super().turn(*args, **kwargs)
model = HardKill([call('record_check', check_id='layout', status='passed', evidence='Worktrees', reason='Observed')])
agent.Agent(FakeDevice([]), model, directory, max_steps=0, feature=feature, sleep=lambda _:None,
            to_image=lambda png:('image/png',png), on_progress=lambda result: suite.aggregate(
                out, 'worktrees-ux', [('local','review',directory,result)], partial=True, copy_clips=False)).run()
'''
        proc = subprocess.run([sys.executable, "-c", script, str(self.out)], cwd=ROOT / "ui-agent",
                              capture_output=True, text=True, timeout=10)
        self.assertEqual(proc.returncode, -signal.SIGKILL, proc.stdout + proc.stderr)
        phase = ci.read_json(self.out / "projects/local/review/ui-agent-result.json")
        result = self.read()
        self.assertTrue(phase["partial"])
        self.assertEqual(phase["actions"], 1)
        self.assertTrue(result["partial"])
        self.assertEqual(result["status"], "incomplete")
        self.assertEqual(result["coverage"][0]["status"], "passed")
        self.assertEqual(result["coverage"][1]["status"], "not_run")
        self.assertIn("Checkpoint only", (self.out / "ui-agent-report.md").read_text())
        self.assertFalse(list(self.out.rglob("*.tmp")))


class UsageTests(unittest.TestCase):
    def setUp(self):
        self.addCleanup(agent.set_secrets, [])

    def payload(self, metadata=None):
        payload = {"candidates": [{"content": call("finish", summary="Fixture done")}]}
        if metadata is not None:
            payload["usageMetadata"] = metadata
        return _Resp(json.dumps(payload).encode())

    def test_retry_and_provider_usage_are_saved_before_another_api_attempt(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            model = agent.Gemini(["fixture-key-one", "fixture-key-two"], sleep=lambda _: None)
            seen = []

            def urlopen(*_, **__):
                saved = ci.read_json(out / "ui-agent-result.json")
                seen.append(saved)
                self.assertTrue(saved["partial"])
                self.assertEqual(saved["last_request"]["state"], "started")
                if len(seen) == 1:
                    raise urllib.error.HTTPError("https://example.invalid", 429, "quota", {}, io.BytesIO(b"{}"))
                return self.payload({"promptTokenCount": 20, "candidatesTokenCount": 7,
                                     "thoughtsTokenCount": 5, "totalTokenCount": 32, "cachedContentTokenCount": 3})

            with mock.patch("urllib.request.urlopen", side_effect=urlopen):
                result = agent.Agent(FakeDevice([]), model, out, max_steps=0, sleep=lambda _: None,
                                     to_image=lambda png: ("image/png", png)).run()
            usage = result["model_usage"]
            self.assertEqual(usage["requests_attempted"], 2)
            self.assertEqual(usage["http_errors"], 1)
            self.assertEqual(usage["rotations"], 1)
            self.assertEqual(usage["total_tokens"], 32)
            self.assertEqual(usage["thinking_tokens"], 5)
            self.assertEqual(usage["cached_tokens"], 3)
            self.assertTrue(usage["provider_usage_available"])
            self.assertEqual(seen[1]["model_usage"]["http_errors"], 1)
            self.assertEqual(seen[1]["model_usage"]["rotations"], 1)
            self.assertEqual(result["last_request"]["state"], "received")
            self.assertIsNone(model.on_request, "shared models must not keep the previous phase's callback")
            for path in out.glob("*.json"):
                self.assertNotIn("fixture-key-", path.read_text())

    def test_missing_or_invalid_metadata_is_unknown_not_claimed_as_zero_cost(self):
        model = agent.Gemini(["fixture-key"])
        responses = [self.payload(), self.payload({"totalTokenCount": -1, "promptTokenCount": True, "unrelated": 9}),
                     self.payload({"totalTokenCount": 0})]
        with mock.patch("urllib.request.urlopen", side_effect=responses):
            for _ in responses:
                model.turn([], "fixture", [])
        self.assertEqual(model.usage["responses_without_usage"], 2)
        self.assertEqual(model.usage["responses_with_usage"], 1, "a legitimate provider-reported zero is still metadata")
        self.assertEqual(model.usage["total_tokens"], 0)

    def test_partial_provider_metadata_does_not_invent_a_known_total(self):
        model = agent.Gemini(["fixture-key"])
        with tempfile.TemporaryDirectory() as directory, mock.patch("urllib.request.urlopen", return_value=self.payload({"promptTokenCount": 40})):
            result = agent.Agent(FakeDevice([]), model, Path(directory), max_steps=0, sleep=lambda _: None,
                                 to_image=lambda png: ("image/png", png)).run()
            self.assertTrue(result["model_usage"]["provider_usage_available"])
            self.assertFalse(result["model_usage"]["total_tokens_available"])
            self.assertEqual(result["model_usage"]["prompt_tokens"], 40)
            self.assertIn("total tokens: **unknown**", ci.summary(Path(directory)))

    def test_report_observer_failure_before_request_is_not_retried_as_network_error(self):
        model = agent.Gemini(["fixture-key-one", "fixture-key-two"])
        model.on_request = mock.Mock(side_effect=OSError("fixture report disk failure"))
        with mock.patch("urllib.request.urlopen") as urlopen:
            with self.assertRaisesRegex(OSError, "report disk"):
                model.turn([], "fixture", [])
        urlopen.assert_not_called()
        self.assertEqual(model.usage["rotations"], 0)

    def test_report_observer_failure_after_response_does_not_spend_a_second_request(self):
        model = agent.Gemini(["fixture-key-one", "fixture-key-two"])
        model.on_request = mock.Mock(side_effect=[None, OSError("fixture checkpoint failed")])
        with mock.patch("urllib.request.urlopen", return_value=self.payload({"totalTokenCount": 10})) as urlopen:
            with self.assertRaisesRegex(OSError, "checkpoint failed"):
                model.turn([], "fixture", [])
        self.assertEqual(urlopen.call_count, 1)
        self.assertEqual(model.usage["rotations"], 0)
        self.assertEqual(model.usage["total_tokens"], 10)

    def test_shared_model_usage_is_a_phase_delta_not_double_counted(self):
        model = agent.Gemini(["fixture-key"])
        with tempfile.TemporaryDirectory() as directory, mock.patch("urllib.request.urlopen", side_effect=[
                self.payload({"totalTokenCount": 15}), self.payload({"totalTokenCount": 22})]):
            out = Path(directory)
            runs = []
            for kind in ("local", "github"):
                phase = out / "projects" / kind / "review"
                result = agent.Agent(FakeDevice([]), model, phase, max_steps=0, sleep=lambda _: None,
                                     to_image=lambda png: ("image/png", png)).run()
                runs.append((kind, "review", phase, result))
            result = suite.aggregate(out, "worktrees-ux", runs)
            self.assertEqual([r[3]["model_usage"]["total_tokens"] for r in runs], [15, 22])
            self.assertEqual(result["model_usage"]["total_tokens"], 37)
            self.assertEqual(result["model_usage"]["requests_attempted"], 2)


class SuiteReportingTests(unittest.TestCase):
    def test_aggregate_keeps_exact_reviewer_stop_error_pending_and_last_action(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            phase = out / "projects/github/review"
            result = suite.aggregate(out, "worktrees-ux", [("github", "review", phase, {
                "status": "incomplete", "stop_reason": "time_limit", "actions": 12,
                "error": "fixture detailed diagnostic", "progress": {"step": 12, "phase": "requesting_model"},
                "last_action": {"action": "tap", "result": "Tapped Remote"},
                "coverage": [{"id": "project-variant", "status": "not_run", "reason": "Not exercised."}],
            })])
            saved = result["runs"][0]
            self.assertEqual(saved["stop_reason"], "time_limit")
            self.assertEqual(saved["error"], "fixture detailed diagnostic")
            self.assertEqual(saved["pending_checks"], ["project-variant"])
            text = (out / "ui-agent-report.md").read_text()
            for expected in ("time_limit", "fixture detailed diagnostic", "project-variant", "Tapped Remote"):
                self.assertIn(expected, text)
            self.assertNotEqual(result["status"], "passed")

    def test_suite_updates_root_during_each_phase_without_duplicate_runs_or_video_copies(self):
        device = mock.Mock(package=agent.DEBUG_PACKAGE)
        device.shell.return_value = "1"
        snapshots = []
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)

            def factory(_device, _model, _directory, **kwargs):
                self.assertIsNone(kwargs["max_actions"])
                self.assertEqual(kwargs["max_steps"], 0)

                def run():
                    update = {"status": "incomplete", "partial": True, "stop_reason": "in_progress", "actions": 1,
                              "coverage": [{**c, "status": "not_run"} for c in kwargs["feature"]["checks"]]}
                    kwargs["on_progress"](update)
                    snapshots.append(ci.read_json(out / "ui-agent-result.json"))
                    self.assertTrue((out / "ui-agent-report.md").is_file())
                    self.assertFalse((out / "clips.json").exists(), "video copying is final-only")
                    update = copy.deepcopy(update)
                    update.update(status="passed", partial=False, stop_reason="finished")
                    for check in update["coverage"]:
                        check["status"] = "passed"
                    kwargs["on_progress"](update)
                    return update
                return mock.Mock(run=run)

            env = {"GITHUB_ACTIONS": "true", "UI_AGENT_FRESH_EMULATOR": "1", "AI_STUDIO_API_KEY": "fixture-key", "GH_TOKEN": "fixture-token"}
            with mock.patch.dict(os.environ, env, clear=True), mock.patch.object(agent, "Adb", return_value=device), \
                    mock.patch.object(agent, "Agent", side_effect=factory), mock.patch("builtins.print"):
                self.assertEqual(suite.main(["--out", directory, "--focus", "worktrees-ux", "--test-repo", "mkl745/a", "--no-video"]), 0)
            final = ci.read_json(out / "ui-agent-result.json")
            self.assertEqual(len(final["runs"]), 4)
            self.assertEqual(final["actions"], 4)
            self.assertTrue(all(r["stop_reason"] == "finished" for r in final["runs"]))
            self.assertFalse(ci.read_json(out / "suite-progress.json")["partial"])
        self.assertTrue(all(r["partial"] and r["status"] == "incomplete" for r in snapshots))

    def test_optional_video_copy_failure_cannot_hide_completed_report(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            phase = out / "projects/local/review"
            ci.write_json(phase / "clips.json", {"clips": [{"file": "clips/missing.mp4"}]})
            result = suite.aggregate(out, "worktrees-ux", [("local", "review", phase, {"status": "incomplete", "coverage": []})])
            self.assertIn("video collection", result["artifact_warnings"][0])
            self.assertTrue((out / "ui-agent-report.md").is_file())
            self.assertEqual(ci.read_json(out / "clips.json")["clips"], [])

    def test_runner_saves_status_and_report_before_slow_device_cleanup(self):
        script = (ROOT / "ui-agent/scripts/ci-run.sh").read_text().split("cleanup() {", 1)[1].split("trap cleanup EXIT", 1)[0]
        self.assertLess(script.index('ci.py" status'), script.index('if [ "$DEVICE_STARTED" = 1 ]'))
        self.assertLess(script.index('ci.py" summary'), script.index('if [ "$DEVICE_STARTED" = 1 ]'))

    def test_final_summary_precedes_optional_artifact_transfers(self):
        workflow = (ROOT / ".github/workflows/ui-agent.yml").read_text()
        self.assertLess(workflow.index("      - name: Publish coverage and failure summary"),
                        workflow.index("      - name: Upload report, structured coverage"))


class DeliveryTests(unittest.TestCase):
    def chunks(self, text="Final saved report", size=8):
        parts = [text[offset:offset + size] for offset in range(0, len(text), size)]
        return [{"title": "ui-agent-summary-manifest", "message": json.dumps({"parts": len(parts), "characters": len(text)})},
                *[{"title": f"ui-agent-summary-{i}", "message": part} for i, part in enumerate(parts, 1)]]

    def state(self, status="completed"):
        return {"status": status, "conclusion": "failure" if status == "completed" else "", "headSha": "fixture-commit",
                "jobs": [{"name": "Offline workflow and agent checks", "databaseId": 101, "status": "completed"},
                         {"name": collect_report.DEVICE_JOB, "databaseId": 202, "status": status}]}

    def test_manifest_verifies_all_chunks_independent_of_annotation_order(self):
        text, notice = collect_report.published_summary(list(reversed(self.chunks())))
        self.assertEqual(text, "Final saved report")
        self.assertIn("verified", notice)

    def test_missing_final_chunk_and_truncated_body_are_detected(self):
        chunks = self.chunks()
        self.assertEqual(collect_report.published_summary(chunks[:-1])[0], "")
        chunks[-1]["message"] += "truncated/changed"
        self.assertEqual(collect_report.published_summary(chunks)[0], "")

    def test_invalid_manifest_is_not_silently_treated_as_verified(self):
        with self.assertRaises(ValueError):
            collect_report.published_summary([{"title": "ui-agent-summary-manifest", "message": "[]"}])

    def test_legacy_summary_is_recovered_but_not_claimed_manifest_verified(self):
        text, notice = collect_report.published_summary(self.chunks()[1:])
        self.assertEqual(text, "Final saved report")
        self.assertIn("no manifest", notice)

    def test_collector_uses_only_device_check_api_without_artifact_hosts_or_dispatch(self):
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(collect_report, "gh_json", side_effect=[
                self.state(), self.chunks()]) as gh:
            out = Path(directory)
            self.assertEqual(collect_report.collect("owner/repo", "123", out), 0)
            text = (out / "latest-report.md").read_text()
            self.assertIn("completed / failure", text, "delivery success must not be presented as UI test success")
            self.assertIn("Final saved report", text)
            arguments = [call.args[0] for call in gh.call_args_list]
            self.assertEqual(arguments[0][:3], ["run", "view", "123"])
            self.assertIn("check-runs/202/annotations?per_page=100", arguments[1][1])
            self.assertTrue(all("artifact" not in str(a) and "dispatch" not in str(a) for a in arguments))

    def test_monitor_stops_at_its_deadline_and_preserves_an_honest_snapshot(self):
        now = [0.0]
        def sleep(seconds):
            now[0] += seconds
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(collect_report, "gh_json", side_effect=[
                self.state("in_progress"), [], self.state("in_progress"), []]):
            out = Path(directory)
            self.assertEqual(collect_report.collect("owner/repo", "123", out, wait_minutes=1,
                                                   interval_seconds=60, clock=lambda: now[0], sleep=sleep), 3)
            self.assertEqual(now[0], 60)
            self.assertIn("no final pass", (out / "latest-report.md").read_text())

    def test_api_failure_returns_without_looping_and_preserves_previous_report(self):
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(collect_report, "gh_json", side_effect=RuntimeError("fixture timeout")) as gh:
            out = Path(directory)
            (out / "latest-report.md").write_text("previous complete report")
            self.assertEqual(collect_report.collect("owner/repo", "123", out, wait_minutes=20), 2)
            self.assertEqual(gh.call_count, 1)
            self.assertEqual((out / "latest-report.md").read_text(), "previous complete report")

    def test_missing_final_summary_recovers_phase_result_but_returns_delivery_failure(self):
        phases = [{"title": "worktrees-phase-github-review", "message": '{"stop_reason":"time_limit"}'}]
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(collect_report, "gh_json", side_effect=[self.state(), phases]):
            out = Path(directory)
            self.assertEqual(collect_report.collect("owner/repo", "123", out), 2)
            text = (out / "latest-report.md").read_text()
            self.assertIn("not a complete suite verdict", text)
            self.assertIn("time_limit", text)

    def test_gh_reads_and_paginated_json_are_bounded(self):
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=0, stdout='[{"a":1}]\n[{"b":2}]')) as run:
            self.assertEqual(collect_report.gh_json(["api", "fixture", "--paginate"], timeout=7), [{"a": 1}, {"b": 2}])
            self.assertEqual(run.call_args.kwargs["timeout"], 7)
        with mock.patch("subprocess.run", side_effect=subprocess.TimeoutExpired("gh", 7)):
            with self.assertRaisesRegex(RuntimeError, "timed out"):
                collect_report.gh_json(["api", "fixture"], timeout=7)

    def test_signed_urls_from_failed_gh_stderr_are_not_echoed(self):
        with mock.patch("subprocess.run", return_value=mock.Mock(returncode=1, stderr="sensitive-signed-url")):
            with self.assertRaises(RuntimeError) as exc:
                collect_report.gh_json(["api", "fixture"])
        self.assertNotIn("sensitive-signed-url", str(exc.exception))

    def test_ci_summary_writes_durable_copy_and_chunk_manifest(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            ci.write_json(out / "ui-agent-result.json", {"status": "incomplete", "focus": "fixture", "partial": True,
                          "stop_reason": "in_progress", "model_usage": {"requests_attempted": 1, "provider_usage_available": False}})
            with mock.patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}, clear=True), mock.patch("builtins.print") as output:
                self.assertEqual(ci.main(["summary", "--out", directory, "--github-summary", str(out / "github.md")]), 0)
            manifest = next(c.args[0].split("::", 2)[-1] for c in output.call_args_list if c.args and "ui-agent-summary-manifest::" in str(c.args[0]))
            self.assertEqual(json.loads(manifest)["characters"], len((out / "ui-agent-summary.md").read_text()))
            text = (out / "ui-agent-summary.md").read_text()
            self.assertIn("total tokens: **unknown**", text)
            self.assertIn("Checkpoint only", text)


if __name__ == "__main__":
    unittest.main()
