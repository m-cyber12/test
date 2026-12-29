"""Disposable-project authorization, unlimited-loop and suite reporting contracts; no Android/API."""
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest import mock

import agent
import ci
import worktree_suite as suite
from test_agent import FakeDevice, ScriptedModel, call

ROOT = "/storage/emulated/0/Android/data/" + agent.DEBUG_PACKAGE + "/files/workspaces/ui-agent-local"
LINK = ROOT.replace("/workspaces/ui-agent-local", "/worktrees/ui-agent-local/wt-abc12345")
XML = '<hierarchy><node resource-id="worktree_project_ui-agent-local" /></hierarchy>'


class Probe(suite.Scope):
    def __init__(self, phase="functions"):
        super().__init__(FakeDevice([]), "local", "mkl745/a", phase)
        self.root = ROOT
        self.status = ""
        self.commands = []

    def entries(self):
        return [{"worktree": ROOT, "HEAD": "a" * 40}, {"worktree": LINK, "HEAD": "a" * 40}]

    def git(self, directory, arguments):
        self.commands.append((directory, arguments))
        if arguments == ["status", "--porcelain"]:
            return self.status
        return ""

    def app_shell(self, script, timeout=45):
        self.commands.append(script)
        return ""


def element(resource, label="Create"):
    return agent.Element(0, label, resource, "Button", (0, 0, 100, 100), False, package=agent.DEBUG_PACKAGE)


class ScopeTests(unittest.TestCase):
    def test_only_the_exact_repository_option_is_allowed(self):
        scope = suite.Scope(FakeDevice([]), "github", "mkl745/a", "prepare")
        self.assertEqual(scope.guard("tap", element("github_repo_mkl745__a"), {}, XML), "")
        self.assertTrue(scope.guard("tap", element("github_repo_someone__a"), {}, XML))
        self.assertEqual(scope.guard("tap", element("github_repo_dropdown"), {}, XML), "")
        self.assertTrue(Probe().guard("tap", element("github_repo_mkl745__a"), {}, XML))

    def test_local_mutations_need_the_exact_project_sheet(self):
        scope = Probe()
        self.assertTrue(scope.permit(element("worktree_create"), XML))
        self.assertFalse(scope.permit(element("worktree_create"), XML.replace("local", "github")))
        for resource in ("remote_branch_create", "pulls_create", "worktree_force_confirm", "changes_restore_confirm", "worktree_delete_0"):
            self.assertFalse(scope.permit(element(resource), XML))

    def test_delete_confirmation_is_functions_only_and_never_for_main(self):
        confirm = '<hierarchy><node text="Delete wt-abc12345?" /></hierarchy>'
        self.assertFalse(Probe("ux").permit(element("worktree_delete_confirm"), confirm))
        self.assertFalse(Probe("prepare").permit(element("worktree_delete_confirm"), confirm))
        self.assertTrue(Probe().permit(element("worktree_delete_confirm"), confirm))
        self.assertFalse(Probe().permit(element("worktree_delete_confirm"), '<hierarchy><node text="Delete ui-agent-local?" /></hierarchy>'))

    def test_normal_dirty_delete_can_test_app_guard_only_for_our_own_fixture(self):
        scope = Probe()
        confirm = '<hierarchy><node text="Delete wt-abc12345?" /></hierarchy>'
        scope.status = "?? " + suite.FIXTURE
        self.assertFalse(scope.permit(element("worktree_delete_confirm"), confirm))
        scope.dirty.add(LINK)
        self.assertTrue(scope.permit(element("worktree_delete_confirm"), confirm))
        scope.status += "\n M important.txt"
        self.assertFalse(scope.permit(element("worktree_delete_confirm"), confirm))

    def test_linked_row_long_press_is_scoped_and_executes_a_real_hold_gesture(self):
        scope = Probe()
        with tempfile.TemporaryDirectory() as directory:
            runner = agent.Agent(scope.device, ScriptedModel([]), Path(directory), scope=scope)
            runner.size = (1080, 1920)
            runner.current_xml = XML
            result = runner._act("long_press", {"index": 0}, [element("worktree_chat_1", "wt-abc12345")], [], 1)
        self.assertIn("Long-pressed", result["result"])
        self.assertEqual(scope.device.actions, [("swipe", 50, 50, 50, 50, 800)])
        self.assertEqual(scope.menu_row, "1")
        for control, xml in [("worktree_chat_0", XML), ("composer_input", XML),
                             ("worktree_chat_1", XML.replace("local", "github"))]:
            self.assertTrue(scope.guard("long_press", element(control), {}, xml))

    def test_native_popup_delete_entry_requires_a_previously_scoped_linked_row_menu(self):
        scope = Probe("ux")
        popup = '<hierarchy><node resource-id="worktree_menu_1" /></hierarchy>'
        self.assertFalse(scope.permit(element("worktree_delete_1", "Delete"), popup))
        self.assertEqual(scope.guard("long_press", element("worktree_chat_1"), {}, XML), "")
        self.assertTrue(scope.permit(element("worktree_delete_1", "Delete"), popup))
        self.assertFalse(scope.permit(element("worktree_delete_2", "Delete"), popup))
        self.assertFalse(scope.permit(element("worktree_delete_confirm", "Delete"), popup))
        self.assertFalse(scope.permit(element("worktree_force_confirm", "Remove anyway"), popup))

    def test_fixture_writes_never_accept_main_traversal_or_other_projects(self):
        scope = Probe()
        for path in (ROOT, LINK + "/../wt-other", LINK.replace("local", "github"), "/tmp/wt-abc12345"):
            result = scope.act("worktree_fixture", {"directory": path, "operation": "dirty"}, XML)
            self.assertTrue(result["result"].startswith("Refused"), result)
        self.assertEqual(scope.commands, [])

    def test_fixture_creation_refuses_leaf_symlinks_and_clobbering(self):
        scope = Probe()
        result = scope.act("worktree_fixture", {"directory": LINK, "operation": "dirty"}, XML)
        self.assertFalse(result["result"].startswith("Refused"), result)
        command = next(c for c in scope.commands if isinstance(c, str) and "ui-agent-owned-fixture" in c)
        self.assertIn("test ! -e", command)
        self.assertIn("test ! -L", command)
        self.assertIn("set -C", command)
        self.assertIn(LINK + "/" + suite.FIXTURE, command)

    def test_fixture_cleanup_cannot_remove_files_it_did_not_create(self):
        scope = Probe()
        result = scope.act("worktree_fixture", {"directory": LINK, "operation": "clean"}, XML)
        self.assertIn("only a fixture this run created", result["result"])
        self.assertEqual(scope.commands, [])

    def test_git_head_and_checked_out_files_remain_in_citable_log_tail(self):
        scope = Probe()
        scope.app_shell = lambda *_, **__: "\n".join("[worktree] old runtime message" for _ in range(400))
        report = scope.snapshot()
        self.assertIn('"HEAD": "' + "a" * 40, report[-agent.LOG_CHARS:])
        self.assertIn('"root_files":', report[-agent.LOG_CHARS:])
        self.assertIn((ROOT, ["ls-tree", "--name-only", "HEAD"]), scope.commands)

    def test_no_chat_prompt_or_arbitrary_project_name(self):
        scope = Probe()
        self.assertTrue(scope.guard("tap", element("composer_send", "Send"), {}, XML))
        self.assertTrue(scope.guard("type_text", element("project_name_input"), {"text": "real-project"}, XML))
        self.assertEqual(scope.guard("type_text", element("project_name_input"), {"text": "ui-agent-local"}, XML), "")

    def test_creation_mode_cannot_silently_turn_the_github_case_into_manual(self):
        scope = suite.Scope(FakeDevice([]), "github", "mkl745/a", "prepare")
        xml = '<hierarchy><node resource-id="project_name_input" text="ui-agent-github"/></hierarchy>'
        create = element("project_create")
        self.assertIn("local/GitHub mode", scope.guard("tap", create, {}, xml))
        xml = xml.replace("</hierarchy>", '<node resource-id="github_toggle" checked="true"/></hierarchy>')
        self.assertEqual(scope.guard("tap", create, {}, xml), "")
        local = Probe("prepare")
        self.assertTrue(local.guard("tap", create, {}, xml.replace("ui-agent-github", "ui-agent-local")))

    def test_github_fixture_history_is_not_a_general_or_ux_capability(self):
        scope = Probe("prepare")
        scope.kind = "github"
        refusal = scope.act("seed_local_history", {}, XML)
        self.assertTrue(refusal["result"].startswith("Refused"), refusal)
        self.assertEqual(scope.commands, [])
        scope.fixture_history = True
        scope.snapshot = mock.Mock(return_value="verified authorized clone")
        result = scope.act("seed_local_history", {}, XML)
        self.assertFalse(result["result"].startswith("Refused"), result)
        self.assertTrue(scope.seeded)
        self.assertGreaterEqual(scope.snapshot.call_count, 2)
        git_commands = [entry[1] for entry in scope.commands if isinstance(entry, tuple)]
        self.assertEqual(sum("commit" in command for command in git_commands), 2)
        self.assertTrue(all(not {"push", "fetch", "pull", "remote", "config"}.intersection(command) for command in git_commands))

    def test_preparation_finish_checks_actual_state_and_populated_target(self):
        scope = Probe("prepare")
        self.assertTrue(scope.finish('<hierarchy/>'))
        self.assertIn("seed_local_history", scope.finish(XML))
        scope.seeded = True
        self.assertEqual(scope.finish(XML), "")


class BudgetTests(unittest.TestCase):
    def test_manual_unlimited_plan_is_explicit_and_still_time_bounded(self):
        plan = ci.build_plan({"GITHUB_EVENT_NAME": "workflow_dispatch", "FOCUS": "worktrees-ux",
                              "MAX_STEPS": "0", "MAX_ACTIONS": "0", "MAX_MINUTES": "30", "TEST_REPO": "mkl745/a"})
        self.assertEqual((plan["max_steps"], plan["max_actions"], plan["max_minutes"]), (0, 0, 30))
        for change in ({"MAX_STEPS": "20"}, {"MAX_ACTIONS": "20"}, {"TEST_REPO": ""}):
            with self.assertRaises(ValueError):
                ci.build_plan({"GITHUB_EVENT_NAME": "workflow_dispatch", "FOCUS": "worktrees-functions",
                               "MAX_STEPS": "0", "MAX_ACTIONS": "0", "TEST_REPO": "mkl745/a", **change})

    def test_no_step_limit_does_not_skip_the_loop(self):
        with tempfile.TemporaryDirectory() as directory:
            model = ScriptedModel([call("press_back"), call("finish", summary="Done")])
            runner = agent.Agent(FakeDevice([]), model, Path(directory), max_steps=0, max_actions=None,
                                 sleep=lambda _: None, to_image=lambda image: ("image/png", image))
            result = runner.run()
            self.assertTrue(result["finished"])
            self.assertEqual(result["actions"], 2)
            self.assertEqual(result["limits"]["max_steps"], 0)
            self.assertIn("no action-count limit", model.sent[0])

    def test_cli_zero_disables_both_count_limits(self):
        with tempfile.TemporaryDirectory() as directory, mock.patch.dict(os.environ, {"AI_STUDIO_API_KEY": "fixture-key"}), \
                mock.patch.object(agent, "Adb", return_value=FakeDevice([])), \
                mock.patch.object(agent, "Gemini", return_value=ScriptedModel([call("record_check", check_id="welcome", status="blocked", reason="fixture")])):
            # A controlled deadline ends the unlimited loop; no live API/device is ever used.
            with mock.patch.object(agent.Agent, "run", autospec=True, return_value={"status": "passed", "coverage": [], "findings": []}) as run:
                self.assertEqual(agent.main(["--out", directory, "--max-steps", "0", "--max-actions", "0", "--no-video"]), 0)
                self.assertEqual(run.call_count, 1)
                self.assertEqual(run.call_args.args[0].max_steps, 0)
                self.assertIsNone(run.call_args.args[0].max_actions)

    def test_unlimited_count_still_stops_at_the_deadline(self):
        with tempfile.TemporaryDirectory() as directory:
            runner = agent.Agent(FakeDevice([]), ScriptedModel([]), Path(directory), max_steps=0,
                                 clock=mock.Mock(side_effect=[0, 61]), max_minutes=1)
            self.assertEqual(runner.run()["stop_reason"], "time_limit")


class AggregateTests(unittest.TestCase):
    def test_each_project_has_independent_prefixed_coverage_and_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            runs = []
            for kind in ("local", "github"):
                for phase in ("prepare", "review"):
                    path = out / "projects" / kind / phase
                    result = {"status": "passed", "actions": 3, "coverage": [{"id": "layout", "status": "passed", "files": {"screenshot": "evidence/step-001.png"}}]}
                    runs.append((kind, phase, path, result))
            result = suite.aggregate(out, "worktrees-ux", runs)
            self.assertEqual(result["status"], "passed")
            self.assertEqual([c["id"] for c in result["coverage"]], ["local-layout", "github-layout"])
            self.assertEqual(result["actions"], 12)
            self.assertTrue(all(c["files"]["screenshot"].startswith("projects/") for c in result["coverage"]))
            self.assertIsNone(result["limits"]["max_actions"])
            self.assertEqual(json.loads((out / "clips.json").read_text())["clips"], [])

    def test_failed_preparation_never_becomes_a_ui_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            result = suite.aggregate(out, "worktrees-ux", [("github", "prepare", out / "projects/github/prepare", {"status": "blocked"})])
            self.assertEqual(result["status"], "incomplete")
            self.assertEqual(result["prerequisites"][0]["status"], "blocked")
            self.assertIn("Preparation (not focused-test coverage)", (out / "ui-agent-report.md").read_text())
            self.assertNotEqual(agent.exit_code(result, require_coverage=True), 0)

    def test_preparation_findings_and_errors_are_not_lost(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            finding = {"title": "Cannot open Worktrees", "severity": "medium", "layer": "both", "files": {"screenshot": "evidence/step-003.png"}}
            result = suite.aggregate(out, "worktrees-ux", [("local", "prepare", out / "projects/local/prepare",
                                     {"status": "error", "error": "bundled Git probe failed", "findings": [finding]})])
            self.assertEqual(result["status"], "incomplete")
            self.assertEqual(result["prerequisites"][0]["reason"], "bundled Git probe failed")
            self.assertEqual(result["findings"][0]["title"], "local preparation: Cannot open Worktrees")
            self.assertEqual(result["findings"][0]["files"]["screenshot"], "projects/local/prepare/evidence/step-003.png")
            report = (out / "ui-agent-report.md").read_text()
            self.assertIn("bundled Git probe failed", report)
            self.assertIn("Cannot open Worktrees", report)


if __name__ == "__main__":
    unittest.main()
