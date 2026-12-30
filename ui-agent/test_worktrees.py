"""Disposable-project authorization, unlimited-loop and suite reporting contracts; no Android/API."""
import json
import os
import shlex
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
        self.device.package = agent.DEBUG_PACKAGE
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
        if script.startswith("readlink -f "):
            return shlex.split(script)[-1]
        return ""


def element(resource, label="Create"):
    return agent.Element(0, label, resource, "Button", (0, 0, 100, 100), False, package=agent.DEBUG_PACKAGE)


class StorageDevice:
    """Script-aware bridge fake: exercise real locate/quoting/Git routing, never pre-set Scope.root."""
    package = agent.DEBUG_PACKAGE
    install = "/data/app/~~ci-id/opencode-ci"

    def __init__(self, root=ROOT, visible="adb-shell"):
        self.root, self.visible = root, visible
        self.binary = self.install + "/lib/x86_64/libgit.so"
        self.canonical = {}
        self.top = root
        self.worktrees = [root]
        self.origin = "https://github.com/mkl745/a.git"
        self.calls = []
        self.failure = "ls: Permission denied or missing disposable directory"

    def shell(self, command, timeout=45):
        args = shlex.split(command)
        if args == ["pm", "path", self.package]:
            self.calls.append(("pm", command))
            return "package:" + self.install + "/base.apk\n"
        if args[:4] == ["run-as", self.package, "/system/bin/sh", "-c"]:
            assert len(args) == 5, "the entire run-as script must be one argument"
            context, script = "run-as", args[4]
        else:
            assert args[:2] == ["/system/bin/sh", "-c"] and len(args) == 3, args
            context, script = "adb-shell", args[2]
        self.calls.append((context, script))
        if script.startswith("if test -d "):
            dotgit = shlex.split(script.split("; then", 1)[0])[-1]
            return "yes\n" if dotgit == self.root + "/.git" and context == self.visible else self.failure
        if script.startswith("readlink -f "):
            target = shlex.split(script)[-1]
            return self.binary if target == "files/bin/git" else self.canonical.get(target, target)
        if "rev-parse --show-toplevel" in script:
            return self.top
        if "worktree list --porcelain" in script:
            return "\n\n".join("worktree " + path + "\nHEAD " + "a" * 40 + "\nbranch refs/heads/main" for path in self.worktrees)
        if "config --get remote.origin.url" in script:
            return self.origin
        if "ls-tree --name-only HEAD" in script:
            return "README.md\n"
        if "tail -n 80 files/log/runtime.log" in script:
            assert context == "run-as", "private app logs must never be read as shell"
            return "[worktree] runtime fixture"
        return ""


class StorageProbeTests(unittest.TestCase):
    def test_app_shell_preserves_the_complete_script_as_one_quoted_argument(self):
        device = mock.Mock(package=agent.DEBUG_PACKAGE)
        device.shell.return_value = " result \n"
        scope = suite.Scope(device, "local", "mkl745/a", "prepare")
        script = "printf '%s' \"it's one script; $HOME must stay inside\""
        self.assertEqual(scope.app_shell(script, timeout=17), "result")
        self.assertEqual(shlex.split(device.shell.call_args.args[0]),
                         ["run-as", agent.DEBUG_PACKAGE, "/system/bin/sh", "-c", script])
        self.assertEqual(device.shell.call_args.kwargs, {"timeout": 17})

    def test_real_locate_uses_run_as_when_the_app_can_access_the_exact_root(self):
        for root in (ROOT, "/data/user/0/" + agent.DEBUG_PACKAGE + "/files/workspaces/ui-agent-local",
                     "/storage/emulated/0/Documents/OpenCode/ui-agent-local"):
            with self.subTest(root=root):
                device = StorageDevice(root, "run-as")
                scope = suite.Scope(device, "local", "mkl745/a", "prepare")
                self.assertEqual(scope.locate(), root)
                self.assertFalse(scope.external_shell)
                count = len(device.calls)
                self.assertEqual(scope.locate(), root)
                self.assertEqual(len(device.calls), count, "cache only a verified root")
                self.assertFalse(any(context == "pm" for context, _ in device.calls))

    def test_external_fuse_fallback_uses_only_installed_git_and_keeps_logs_in_run_as(self):
        device = StorageDevice()
        scope = suite.Scope(device, "local", "mkl745/a", "prepare")
        with mock.patch("builtins.print") as output:
            self.assertEqual(scope.locate(), ROOT)
        self.assertTrue(scope.external_shell)
        self.assertEqual(scope.external_git, device.binary)
        snapshot = scope.snapshot()
        self.assertIn('"root_files": ["README.md"]', snapshot)
        self.assertIn("[worktree] runtime fixture", snapshot)
        commands = [script for context, script in device.calls if context == "adb-shell" and " -C " in script]
        self.assertTrue(commands)
        self.assertTrue(all(device.binary in script and "core.hooksPath=/dev/null" in script for script in commands))
        self.assertTrue(all("GIT_CONFIG_GLOBAL=/dev/null" in script and "files/home" not in script for script in commands))
        self.assertIn("run-as access: ls: Permission denied", output.call_args.args[0])

    def test_known_history_and_dirty_fixtures_follow_only_the_verified_workspace_context(self):
        device = StorageDevice()
        scope = suite.Scope(device, "local", "mkl745/a", "prepare")
        with mock.patch("builtins.print"):
            result = scope.act("seed_local_history", {}, XML)
        self.assertFalse(result["result"].startswith("Refused"), result)
        self.assertTrue(scope.seeded)
        writes = [(context, script) for context, script in device.calls if "printf %s" in script or " commit " in script]
        self.assertEqual(len(writes), 4)
        self.assertTrue(all(context == "adb-shell" for context, _ in writes))
        device.worktrees.append(LINK)
        scope.phase = "functions"
        for operation in ("dirty", "clean"):
            result = scope.act("worktree_fixture", {"directory": LINK, "operation": operation}, XML)
            self.assertFalse(result["result"].startswith("Refused"), result)
        fixture = LINK + "/" + suite.FIXTURE
        writes = [(context, script) for context, script in device.calls if fixture in script and ("printf %s ui-agent-owned-fixture" in script or "rm --" in script)]
        self.assertEqual(len(writes), 2)
        self.assertTrue(all(context == "adb-shell" for context, _ in writes))
        self.assertIn("set -C", writes[0][1])
        self.assertEqual(scope.dirty, set())

    def test_fallback_rejects_a_git_binary_not_belonging_to_this_installed_apk(self):
        device = StorageDevice()
        device.binary = "/data/local/tmp/untrusted-git"
        scope = suite.Scope(device, "local", "mkl745/a", "prepare")
        with self.assertRaisesRegex(ValueError, "installed app's bundled"):
            scope.locate()
        self.assertIsNone(scope.root)
        self.assertFalse(scope.external_shell)
        self.assertFalse(any(" -C " in script for _, script in device.calls))

    def test_project_or_dotgit_symlinks_and_a_parent_repository_fail_closed(self):
        for target in (ROOT, ROOT + "/.git", "git-toplevel"):
            with self.subTest(target=target):
                device = StorageDevice()
                if target == "git-toplevel":
                    device.top = "/storage/emulated/0/Documents/someone-else"
                else:
                    device.canonical[target] = "/storage/emulated/0/Documents/someone-else"
                scope = suite.Scope(device, "local", "mkl745/a", "prepare")
                with self.assertRaisesRegex(ValueError, "exact"):
                    scope.locate()
                self.assertIsNone(scope.root)
                self.assertFalse(scope.external_shell)
                self.assertEqual(scope.external_git, "")

    def test_missing_standard_roots_emit_redacted_access_diagnostics_not_a_false_pass(self):
        device = StorageDevice(visible="neither")
        device.failure += " private-storage-fixture-secret"
        agent.set_secrets(["private-storage-fixture-secret"])
        self.addCleanup(agent.set_secrets, [])
        scope = suite.Scope(device, "local", "mkl745/a", "prepare")
        with mock.patch("builtins.print") as output:
            result = scope.act("inspect_worktrees", {}, XML)
        self.assertTrue(result["result"].startswith("Refused"))
        self.assertIn("Permission denied", result["result"])
        self.assertEqual(len(scope.probe_diagnostics), 5)
        self.assertNotIn("private-storage-fixture-secret", json.dumps(result))
        self.assertNotIn("private-storage-fixture-secret", output.call_args.args[0])
        self.assertIsNone(scope.root)
        self.assertFalse(any(context == "adb-shell" and "/data/user/0/" in script for context, script in device.calls))

    def test_external_access_does_not_bypass_exact_github_origin_before_fixture_writes(self):
        root = ROOT.replace("local", "github")
        device = StorageDevice(root)
        device.origin = "https://github.com/somebody-else/a.git"
        scope = suite.Scope(device, "github", "mkl745/a", "prepare", fixture_history=True)
        result = scope.act("seed_local_history", {}, XML.replace("local", "github"))
        self.assertIn("origin does not match", result["result"])
        self.assertFalse(scope.seeded)
        self.assertFalse(any("printf" in script or " commit " in script for _, script in device.calls))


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

    def test_review_prompt_and_saved_observation_honor_scoped_delete_but_not_confirmation(self):
        scope = Probe("ux")
        scope.guard("long_press", element("worktree_chat_1"), {}, XML)
        popup = '<hierarchy><node resource-id="worktree_menu_1" /></hierarchy>'
        with tempfile.TemporaryDirectory() as directory:
            runner = agent.Agent(scope.device, ScriptedModel([]), Path(directory), scope=scope)
            runner.size = (1080, 1920)
            runner.current_xml = popup
            delete = element("worktree_delete_1", "Delete")
            listing = runner._describe([delete], [], 1, "opened linked menu")
            self.assertIn("[SCOPED: local test action]", listing)
            self.assertNotIn("REFUSED", listing)
            result = runner._act("tap", {"index": 0}, [delete], [], 1)
            self.assertTrue(result["result"].startswith("Tapped"), result)
            confirm = element("worktree_delete_confirm", "Delete")
            runner.current_xml = '<hierarchy><node text="Delete wt-abc12345?" /></hierarchy>'
            self.assertIn("REFUSED", runner._describe([confirm], [], 2, "confirmation"))
            self.assertIn("Refused", runner._act("tap", {"index": 0}, [confirm], [], 2)["result"])
        self.assertEqual(scope.device.actions, [("tap", 50, 50)])
        self.assertIn("REFUSED", agent.describe([delete], [], 1, 10, "unscoped"))

    def test_visible_row_actions_require_the_exact_project_and_keep_main_protected(self):
        scope = Probe("ux")
        xml = XML.replace('</hierarchy>', '<node resource-id="worktree_chat_0" />'
                          '<node resource-id="worktree_chat_1" /></hierarchy>')
        self.assertEqual(scope.guard("tap", element("worktree_actions_1", "Actions"), {}, xml), "")
        popup = '<hierarchy><node resource-id="worktree_menu_1" /></hierarchy>'
        self.assertTrue(scope.permit(element("worktree_delete_1", "Delete"), popup))
        self.assertTrue(scope.guard("tap", element("worktree_actions_1"), {}, xml.replace("local", "github")))
        self.assertTrue(scope.guard("tap", element("worktree_actions_2"), {}, xml))
        self.assertEqual(scope.guard("tap", element("worktree_actions_0", "Actions"), {}, xml), "")
        self.assertFalse(scope.permit(element("worktree_delete_0", "Delete"), xml))

    def test_details_diff_cannot_pass_an_empty_pending_or_foreign_app_view(self):
        scope = Probe("ux")
        self.assertTrue(scope.validate_check("details-diff", "passed"))
        self.assertEqual(scope.validate_check("details-diff", "blocked"), "")
        self.assertEqual(scope.validate_check("details-diff", "failed"), "")
        scope.observe('<hierarchy><node resource-id="worktree_details_diff_pending" /></hierarchy>')
        scope.observe('<hierarchy><node package="browser" resource-id="worktree_details_diff" /></hierarchy>')
        self.assertFalse(scope.diff_seen)
        scope.observe('<hierarchy><node package="' + agent.DEBUG_PACKAGE + '" resource-id="worktree_details_diff" /></hierarchy>')
        self.assertTrue(scope.diff_seen)
        self.assertEqual(scope.validate_check("details-diff", "passed"), "")

    def test_agent_enforces_actual_diff_witness_before_recording_a_pass(self):
        scope = Probe("ux")
        feature = {"checks": [{"id": "details-diff", "title": "Actual patch"}]}
        with tempfile.TemporaryDirectory() as directory:
            runner = agent.Agent(scope.device, ScriptedModel([]), Path(directory), scope=scope, feature=feature)
            runner.size = (1080, 1920)
            runner._observe(1, b"fixture", XML, [], ["Worktrees"], "")
            args = {"check_id": "details-diff", "status": "passed", "reason": "Read title only", "evidence": "Worktrees"}
            self.assertIn("actual commit patch", runner._act("record_check", args, [], [], 1)["result"])
            self.assertEqual(runner.coverage["details-diff"]["status"], "not_run")
            xml = '<hierarchy><node package="' + agent.DEBUG_PACKAGE + '" resource-id="worktree_details_diff" /></hierarchy>'
            runner._observe(2, b"fixture", xml, [], ["README.md"], "")
            result = runner._act("record_check", {**args, "evidence": "README.md"}, [], [], 2)
            self.assertEqual(result["result"], "Recorded details-diff: passed.")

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


class SuiteRunnerTests(unittest.TestCase):
    def test_each_reviewer_owns_only_its_project_variant_without_mutating_the_catalog(self):
        original = suite.focus.get("worktrees-ux")
        for kind in ("local", "github"):
            feature = suite.review_feature("worktrees-ux", kind)
            self.assertEqual([item["id"] for item in feature["checks"]], [item["id"] for item in original["checks"]])
            variant = next(item for item in feature["checks"] if item["id"] == "project-variant")
            expected = "This manual project" if kind == "local" else "This actual GitHub checkout"
            self.assertTrue(variant["title"].startswith(expected))
            self.assertIn("- project-variant: " + variant["title"], suite.review_goal(feature))
        self.assertEqual(suite.focus.get("worktrees-ux"), original)
        with self.assertRaises(ValueError):
            suite.review_feature("worktrees-ux", "other")

    def test_separate_reviewers_share_the_nine_token_cursor_without_any_count_limit(self):
        keys = [f"fixture-token-{number}" for number in range(1, 10)]
        device = mock.Mock(package=agent.DEBUG_PACKAGE)
        device.shell.return_value = "1"
        device.screen_size.return_value = (320, 640)
        reviewers = []

        def runner(_device, model, _directory, **kwargs):
            self.assertEqual(kwargs["max_steps"], 0)
            self.assertIsNone(kwargs["max_actions"])
            if kwargs["metadata"]["phase"] == "review":
                reviewers.append(model)
                if len(reviewers) == 1:
                    model._rotate("HTTP 429")
                else:
                    self.assertEqual(model.key_index, 1, "second project must not restart a limited token")
            return mock.Mock(run=mock.Mock(return_value={"status": "passed", "coverage": [
                {"id": "fixture", "status": "passed", "files": {}}], "actions": 1}))

        env = {"GITHUB_ACTIONS": "true", "UI_AGENT_FRESH_EMULATOR": "1", "AI_STUDIO_API_KEY": " ".join(keys),
               "GH_TOKEN": "fixture-github-token"}
        self.addCleanup(agent.set_secrets, [])
        with tempfile.TemporaryDirectory() as directory, mock.patch.dict(os.environ, env, clear=True), \
                mock.patch.object(agent, "Adb", return_value=device), \
                mock.patch.object(agent, "Gemini", wraps=agent.Gemini) as factory, \
                mock.patch.object(agent, "Agent", side_effect=runner) as runners, \
                mock.patch.object(ci, "summary", return_value="Offline orchestration fixture"), mock.patch("builtins.print"):
            self.assertEqual(suite.main(["--out", directory, "--focus", "worktrees-ux", "--test-repo", "mkl745/a", "--no-video"]), 0)
        self.assertEqual(factory.call_count, 1)
        self.assertEqual(runners.call_count, 4)
        self.assertEqual(len(reviewers), 2)
        self.assertIs(reviewers[0], reviewers[1])
        self.assertEqual(reviewers[0].keys, keys)


class FunctionalOrchestrationTests(unittest.TestCase):
    def test_both_function_cores_execute_without_a_navigation_model_and_judging_is_last(self):
        device = mock.Mock(package=agent.DEBUG_PACKAGE)
        device.shell.return_value = "1"
        device.screen_size.return_value = (1080, 1920)
        controllers = []
        events = []
        def runner(_device, model, _directory, **kwargs):
            controllers.append(model)
            events.append(kwargs["metadata"]["project"] + "/" + kwargs["metadata"]["phase"])
            self.assertEqual(kwargs["max_steps"], 0)
            self.assertIsNone(kwargs["max_actions"])
            self.assertEqual(kwargs["metadata"]["execution"], "deterministic")
            result = {"status": "passed", "coverage": [
                {"id": check, "status": "passed", "files": {}} for check in suite.critical_judge.REQUIREMENTS],
                "functional_evidence": {"verified_checks": list(suite.critical_judge.REQUIREMENTS), "violations": []}}
            return mock.Mock(run=mock.Mock(return_value=result))
        def adjudicate(*args, **kwargs):
            self.assertEqual(len(controllers), 4, "judge cannot precede either core")
            self.assertTrue(suite.critical_judge.core_ready(args[1]))
            events.append("judge")
            return {"status": "accepted_scope"}
        env = {"GITHUB_ACTIONS": "true", "UI_AGENT_FRESH_EMULATOR": "1", "AI_STUDIO_API_KEY": "fixture-model-token", "GH_TOKEN": "fixture-github-token"}
        self.addCleanup(agent.set_secrets, [])
        with tempfile.TemporaryDirectory() as directory, mock.patch.dict(os.environ, env, clear=True), \
                mock.patch.object(agent, "Adb", return_value=device), mock.patch.object(agent, "Gemini") as factory, \
                mock.patch.object(agent, "Agent", side_effect=runner), \
                mock.patch.object(suite.critical_judge, "execute", side_effect=adjudicate), \
                mock.patch.object(suite.provider_preflight, "readiness", return_value=(True, "controlled fixture", {})), \
                mock.patch("builtins.print"):
            self.assertEqual(suite.main(["--out", directory, "--focus", "worktrees-functions", "--test-repo", "mkl745/a", "--no-video"]), 0)
            factory.assert_not_called()
        self.assertIsInstance(controllers[1], suite.FunctionalDriver)
        self.assertIsInstance(controllers[3], suite.FunctionalDriver)
        self.assertEqual(events[-1], "judge")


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

    def test_missing_github_review_marks_its_actual_checklist_blocked_not_zero_blockers(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            runs = [("local", "review", out / "projects/local/review", {"status": "passed", "coverage": [
                {"id": "layout", "status": "passed", "files": {}}]}),
                ("github", "prepare", out / "projects/github/prepare", {"status": "blocked", "error": "GitHub DNS connection failed"})]
            result = suite.aggregate(out, "worktrees-ux", runs)
            checks = [item for item in result["coverage"] if item["id"].startswith("github-")]
            self.assertEqual(len(checks), len(suite.focus.get("worktrees-ux")["checks"]))
            self.assertTrue(all(item["status"] == "blocked" and "GitHub DNS connection failed" in item["reason"] for item in checks))
            self.assertEqual(result["status"], "incomplete")
            self.assertIn("blocked: **6**", (out / "ui-agent-report.md").read_text())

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
