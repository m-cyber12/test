"""Actual-Git check evidence is bounded/redacted, without changing exploration or inferring passes."""
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest import mock

import agent
import audit
import ci


class AuditTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.addCleanup(agent.set_secrets, [])
        self.directory = Path(self.temp.name)
        self.review = self.directory / "projects/local/review"

    def save(self, transcript, focus="worktrees-ux", status="passed"):
        ci.write_json(self.review / "ui-agent-transcript.json", transcript)
        ci.write_json(self.review / "ui-agent-result.json", {"focus": focus, "status": status})

    def entry(self, step=1, state=None, action="inspect_worktrees", result="Read actual Git state and app logs.", log=""):
        state = state or {"project": "ui-agent-local", "origin": "(local)",
                          "worktrees": [{"worktree": "/fixture/main", "HEAD": "a" * 40, "status": ""}]}
        return {"step": step, "action": action, "args": {"operation": "dirty"},
                "result": {"result": result, "log": log + "\n" + json.dumps(state)},
                "observation": {"screenshot": f"evidence/step-{step:03d}.png", "hierarchy": f"evidence/step-{step:03d}.xml",
                                "screen": f"evidence/step-{step:03d}.txt"}}

    def test_missing_review_is_not_run_not_a_backend_pass(self):
        result = audit.report(self.directory, "local")
        self.assertEqual(result["status"], "not_run")
        self.assertIn("no Git pass", result["reason"])
        with self.assertRaises(ValueError):
            audit.report(self.directory, "../../private")

    def test_only_real_scoped_git_tool_states_are_extracted_and_secrets_are_redacted(self):
        other = {"project": "ui-agent-github", "worktrees": []}
        self.save([self.entry(log="[git] worktree add private-fixture-token"),
                   self.entry(step=2, action="wait"),
                   self.entry(step=3, state=other),
                   self.entry(step=4, result="Refused: no repository"),
                   self.entry(step=5, action="worktree_fixture", log="[git] worktree status")],
                  focus="worktrees-functions", status="findings")
        agent.set_secrets(["private-fixture-token"])
        result = audit.report(self.directory, "local")
        self.assertEqual(result["review_status"], "findings")
        self.assertEqual([item["step"] for item in result["git_observations"]], [1, 5])
        self.assertEqual(result["git_observations"][1]["operation"], "dirty")
        self.assertEqual(result["git_observations"][0]["state"]["worktrees"][0]["HEAD"], "a" * 40)
        self.assertEqual(result["git_observations"][0]["files"]["screenshot"], "evidence/step-001.png")
        self.assertEqual(result["git_observations"][0]["files"]["hierarchy"], "evidence/step-001.xml")
        self.assertIn("not an independent coverage verdict", result["notice"])
        text = json.dumps(result)
        self.assertNotIn("private-fixture-token", text)
        self.assertIn("[redacted]", text)

    def test_functions_without_backend_evidence_fail_honestly(self):
        self.save([{"step": 1, "action": "inspect_worktrees", "result": {"result": "Refused: missing checkout"}}],
                  focus="worktrees-functions")
        with self.assertRaisesRegex(ValueError, "no successful actual-Git observations"):
            audit.report(self.directory, "local")
        self.save([], focus="worktrees-ux")
        self.assertEqual(audit.report(self.directory, "local")["git_observations_total"], 0)

    def test_long_unlimited_review_retains_first_last_states_and_discloses_omissions(self):
        self.save([self.entry(step=step, log="[git] worktree status") for step in range(1, 101)])
        before = (self.review / "ui-agent-transcript.json").read_text()
        result = audit.report(self.directory, "local")
        self.assertEqual(result["git_observations_total"], 100)
        self.assertEqual(result["git_observations_omitted"], 88)
        self.assertEqual(len(result["git_observations"]), 12)
        self.assertEqual([result["git_observations"][i]["step"] for i in (0, -1)], [1, 100])
        self.assertEqual(result["runtime_events_total"], 100)
        self.assertEqual(result["runtime_events_omitted"], 92)
        self.assertEqual((self.review / "ui-agent-transcript.json").read_text(), before)

    def test_exceptionally_large_states_remain_in_full_artifact_and_preview_is_valid_bounded_json(self):
        state = {"project": "ui-agent-local", "worktrees": [{"recent_commits": "x" * 20000}]}
        self.save([self.entry(step=step, state=state) for step in range(1, 101)])
        result = audit.report(self.directory, "local")
        self.assertTrue(result["large_states_omitted"])
        self.assertLessEqual(len(json.dumps(result)), audit.MAX_CHARS)
        self.assertEqual([item["step"] for item in result["git_observations"]], [1, 100])
        self.assertTrue(all("state_omitted" in item for item in result["git_observations"]))
        self.assertIn("x" * 20000, (self.review / "ui-agent-transcript.json").read_text())

    def test_annotations_are_reconstructable_bounded_redacted_and_cannot_inject_commands(self):
        self.save([self.entry(step=step, log="[git] worktree 100% private-fixture-token\n::error::not-a-command")
                   for step in range(1, 12)])
        env = {"AI_STUDIO_API_KEY": "private-fixture-token"}
        with mock.patch.dict(os.environ, env, clear=True), mock.patch("builtins.print") as output:
            self.assertEqual(audit.main(["--out", str(self.directory), "--project", "local"]), 0)
        lines = [call.args[0] for call in output.call_args_list]
        self.assertGreater(len(lines), 1)
        self.assertTrue(all(line.startswith("::notice title=worktrees-audit-local-") for line in lines))
        self.assertTrue(all(len(line) < 4096 and "\n" not in line and "\r" not in line for line in lines))
        text = "".join(line.split("::", 2)[2] for line in lines)
        text = text.replace("%0A", "\n").replace("%0D", "\r").replace("%25", "%")
        self.assertEqual(json.loads(text)["git_observations_total"], 11)
        self.assertNotIn("private-fixture-token", text)
        self.assertIn("100%", text)

    def test_malformed_saved_records_fail_the_evidence_step_not_silently_publish_empty_success(self):
        self.save({"not": "a transcript"})
        with mock.patch.dict(os.environ, {}, clear=True), mock.patch("builtins.print") as output:
            self.assertEqual(audit.main(["--out", str(self.directory), "--project", "local"]), 1)
        self.assertTrue(output.call_args.args[0].startswith("::error title=worktrees-audit::"))


if __name__ == "__main__":
    unittest.main()
