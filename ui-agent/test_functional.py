"""Adversarial functional-oracle regressions using real disposable Git repositories. No Android/API."""
from html import escape
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

import agent
from functional import FunctionalEvidence, REQUIREMENTS
import worktree_suite as suite
from test_agent import FakeDevice, ScriptedModel

PACKAGE = agent.DEBUG_PACKAGE


def node(tag="", label="", enabled="true", children="", package=PACKAGE):
    return (f'<node package="{package}" resource-id="{escape(tag, quote=True)}" text="{escape(label, quote=True)}" '
            f'enabled="{enabled}">{children}</node>')


class GitFixture:
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name)
        self.main = self.base / "workspaces/ui-agent-local"
        self.main.mkdir(parents=True)
        self.links = self.base / "worktrees/ui-agent-local"
        self.links.mkdir(parents=True)
        self.git("init", "-b", "main")
        self.git("config", "user.name", "Disposable oracle fixture")
        self.git("config", "user.email", "fixture@localhost")
        for number in (1, 2):
            (self.main / "README-ui-agent.md").write_text(f"Worktrees fixture {number}\n")
            self.git("add", "README-ui-agent.md")
            self.git("commit", "-m", f"UI agent fixture {number}")
        self.latest = self.git("rev-parse", "HEAD")
        self.older = self.git("rev-parse", "HEAD^")
        self.prepared = self.links / "wt-prepared"
        self.git("worktree", "add", "--detach", str(self.prepared), self.latest)
        self.owned = set()
        self.known = set()
        self.active = self.main
        self.evidence = FunctionalEvidence("ui-agent-local", PACKAGE)
        self.snapshot()

    def git(self, *args, folder=None):
        env = {**os.environ, "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": "/dev/null", "GIT_TERMINAL_PROMPT": "0"}
        return subprocess.run(["git", "-c", "core.hooksPath=/dev/null", "-c", "core.fsmonitor=false", "-C", str(folder or self.main), *args],
                              check=True, capture_output=True, text=True, timeout=10, env=env).stdout.strip()

    def state(self):
        paths = [Path(line.removeprefix("worktree ")) for line in self.git("worktree", "list", "--porcelain").splitlines()
                 if line.startswith("worktree ")]
        rows = []
        for path in paths:
            fixture = path / "README-ui-agent.md"
            dirty = path / suite.FIXTURE
            rows.append({"worktree": str(path), "HEAD": self.git("rev-parse", "HEAD", folder=path),
                         "status": self.git("status", "--porcelain", folder=path),
                         "fixture_blob": self.git("hash-object", "--", fixture.name, folder=path) if fixture.is_file() else None,
                         "dirty_fixture_blob": self.git("hash-object", "--", dirty.name, folder=path)
                         if str(path) in self.owned and dirty.is_file() else None})
        absent = self.known - set(paths)
        self.known.update(paths)
        return {"project": "ui-agent-local", "root_directory": str(self.main), "worktrees": rows,
                "source_history": [{"HEAD": sha, "fixture_blob": self.git("rev-parse", sha + ":README-ui-agent.md")}
                                   for sha in (self.latest, self.older)],
                "absent_paths": [str(p) for p in absent if not p.exists()],
                "orphan_paths": [str(p) for p in absent if p.exists()]}

    def view(self, active=None):
        rows = self.state()["worktrees"]
        return '<hierarchy>' + node("worktree_project_ui-agent-local") + ''.join(
            node(f"worktree_chat_{i}", r["worktree"], children=node(f"worktree_state_{i}", "Active" if r["worktree"] == str(active or self.active) else ""))
            for i, r in enumerate(rows)) + '</hierarchy>'

    def snapshot(self, runtime=""):
        state = self.state()
        self.evidence.observe(self.view())
        self.evidence.inspect(state, runtime)
        return state

    def create(self, mode="latest", revision=None, alter=None, show=True):
        self.evidence.intent("worktree_branch_pick_option_main", self.view())
        if mode == "older":
            self.evidence.intent("worktree_commit_pick_option_" + self.older, self.view())
        self.evidence.intent("worktree_create", self.view())
        path = self.links / ("wt-" + mode)
        self.git("worktree", "add", "--detach", str(path), revision or (self.latest if mode == "latest" else self.older))
        if alter:
            alter(path)
        state = self.state()
        self.evidence.inspect(state, "[worktree] create: new folder " + str(path) + ": files=2")
        if show:
            self.evidence.observe(self.view())
        return path

    def activate(self, path):
        self.evidence.observe(self.view())
        index = next(i for i, r in enumerate(self.state()["worktrees"]) if r["worktree"] == str(path))
        self.evidence.intent(f"worktree_chat_{index}", self.view())
        self.active = path
        self.evidence.observe(self.view(active=path))
        self.evidence.inspect(self.state(), "[worktree] continue in " + str(path) + "; selected session folder=none")
        # A named linked Details window, followed by the main checkout's actual commit patch.
        self.evidence.observe('<hierarchy>' + node("worktree_details_close") + node(label=path.name) + '</hierarchy>')
        self.evidence.observe('<hierarchy>' + node("worktree_details_diff") + '</hierarchy>')

    def dirty_cancel(self, path, change=None, warning=True):
        self.owned.add(str(path))
        (path / suite.FIXTURE).write_bytes(b"ui-agent-owned-fixture")
        self.snapshot()
        confirm = '<hierarchy>' + node("worktree_delete_confirm", "Delete") + node(label="Delete " + path.name + "?") + '</hierarchy>'
        self.evidence.intent("worktree_delete_confirm", confirm)
        if warning:
            force = '<hierarchy>' + node("worktree_force_confirm") + node("worktree_force_cancel") + '</hierarchy>'
            self.evidence.observe(force)
            self.evidence.intent("worktree_force_cancel", force)
        if change:
            change(path / suite.FIXTURE)
        self.evidence.observe(self.view(active=path))
        self.evidence.inspect(self.state(), "")

    def remove(self, path, orphan=False, stale_source=False, fallback=True, unknown=False, notice=False):
        if (path / suite.FIXTURE).exists():
            self.evidence.fixture_mutation(str(path), "clean")
            (path / suite.FIXTURE).unlink()
            self.owned.remove(str(path))
        self.snapshot()
        confirm = '<hierarchy>' + node("worktree_delete_confirm") + node(label="Delete " + path.name + "?") + '</hierarchy>'
        self.evidence.intent("worktree_delete_confirm", confirm)
        self.git("worktree", "remove", str(path))
        if orphan:
            path.mkdir()
        state = self.state()
        if unknown:
            state["absent_paths"] = []
        self.evidence.inspect(state, "")
        self.evidence.observe(self.view(active=self.main) if fallback else self.view(active=self.links / "wt-latest"))
        picker = node("worktree_branch_pick_option_main", "main") + ''.join(node("worktree_branch_pick_option_" + r["worktree"], label=r["worktree"])
                    for r in self.state()["worktrees"] if r["worktree"] != str(self.main))
        if stale_source:
            picker += node("worktree_branch_pick_option_" + str(path), label=path.name)
        if notice:
            picker += node(label="Removed " + path.name)
        self.evidence.observe('<hierarchy>' + node("worktree_project_ui-agent-local") + picker + '</hierarchy>')


class FunctionalTests(GitFixture, unittest.TestCase):
    def test_initial_labels_or_fixture_state_cannot_pass_any_functional_check(self):
        for check in REQUIREMENTS:
            self.assertTrue(self.evidence.validate(check), check)
        self.assertEqual(self.evidence.report()["verified_checks"], [])

    def test_real_git_complete_adversarial_cycle_supplies_all_six_witness_sets(self):
        empty = '<hierarchy>' + node("worktree_branch_pick", "Choose a branch") + node("worktree_create", enabled="false") + '</hierarchy>'
        self.evidence.intent("worktree_add", empty)
        self.snapshot()
        self.evidence.intent("worktree_refresh", self.view())
        self.snapshot()
        self.evidence.observe('<hierarchy>' + node("worktree_menu_0", children=node("worktree_details_0", "Details")) + '</hierarchy>')
        path = self.create()
        self.create("older")
        self.activate(path)
        self.dirty_cancel(path)
        self.remove(path)
        for check in REQUIREMENTS:
            self.assertEqual(self.evidence.validate(check), "", self.evidence.report())
        self.assertEqual(len(self.evidence.report()["verified_checks"]), 6)
        self.assertEqual(self.git("rev-parse", "HEAD"), self.latest)
        self.assertEqual(self.git("status", "--porcelain"), "")

    def test_correct_head_with_wrong_working_bytes_is_rejected(self):
        self.create(alter=lambda path: (path / "README-ui-agent.md").write_text("corrupted"))
        self.assertIn("contradictions", self.evidence.validate("creation"))

    def test_dirty_unexpected_new_checkout_is_not_a_clean_creation_pass(self):
        self.create(alter=lambda path: (path / "unrequested.txt").write_text("unexpected"))
        self.assertIn("contradictions", self.evidence.validate("creation"))

    def test_older_selection_that_silently_creates_latest_is_rejected(self):
        self.create("older", revision=self.latest)
        self.assertIn("wrong HEAD", self.evidence.validate("historical-source"))

    def test_backend_creation_without_corresponding_ui_row_is_unproven(self):
        self.create(show=False)
        self.assertIn("latest-ui", self.evidence.validate("creation"))

    def test_no_main_source_selection_cannot_be_inferred_from_matching_head(self):
        self.evidence.intent("worktree_create", self.view())
        self.git("worktree", "add", "--detach", str(self.links / 'wt-unselected'), self.latest)
        self.snapshot()
        self.assertTrue(self.evidence.validate("creation"))

    def test_registered_checkout_appearing_without_create_is_a_contradiction(self):
        self.git("worktree", "add", "--detach", str(self.links / 'wt-ghost'), self.latest)
        self.snapshot()
        self.assertIn("without an observed Create", self.evidence.validate("creation"))

    def test_harness_refusal_does_not_substitute_for_app_dirty_protection(self):
        self.dirty_cancel(self.prepared, warning=False)
        self.assertIn("app-force-warning", self.evidence.validate("dirty-safety"))

    def test_cancelled_dirty_delete_must_preserve_exact_bytes_not_just_status(self):
        self.dirty_cancel(self.prepared, change=lambda path: path.write_bytes(b"ui-agent-owned-fixture\n"))
        self.assertIn("lost or changed", self.evidence.validate("dirty-safety"))

    def test_dirty_delete_data_loss_is_not_passing_even_if_warning_was_visible(self):
        self.dirty_cancel(self.prepared, change=lambda path: path.unlink())
        self.assertIn("lost or changed", self.evidence.validate("dirty-safety"))

    def test_git_unregistration_without_disk_removal_is_an_orphan_not_success(self):
        self.activate(self.prepared)
        self.remove(self.prepared, orphan=True)
        self.assertIn("unregistered folder", self.evidence.validate("removal"))

    def test_unknown_disk_access_is_not_treated_as_deletion(self):
        self.activate(self.prepared)
        self.remove(self.prepared, unknown=True)
        self.assertIn("git-and-folder-absent", self.evidence.validate("removal"))

    def test_stale_removed_source_option_prevents_pass(self):
        self.activate(self.prepared)
        self.remove(self.prepared, stale_source=True)
        self.assertIn("source-option-removed", self.evidence.validate("removal"))

    def test_removed_folder_in_success_notice_is_not_a_stale_source_option(self):
        self.activate(self.prepared)
        self.remove(self.prepared, notice=True)
        self.assertEqual(self.evidence.validate("removal"), "", self.evidence.report())

    def test_manual_main_switch_cannot_be_presented_as_automatic_deletion_fallback(self):
        self.activate(self.prepared)
        self.evidence.intent("worktree_chat_0", self.view())
        self.remove(self.prepared)
        self.assertIn("active-fallback-main", self.evidence.validate("removal"))

    def test_active_deleted_checkout_must_fall_back_to_main_not_some_other_row(self):
        self.create()
        self.activate(self.prepared)
        self.remove(self.prepared, fallback=False)
        self.assertIn("active-fallback-main", self.evidence.validate("removal"))

    def test_main_checkout_bytes_changing_cannot_be_waived_by_success_notices(self):
        (self.main / "README-ui-agent.md").write_text("lost main work")
        self.snapshot("[worktree] success")
        for check in REQUIREMENTS:
            self.assertIn("Main HEAD", self.evidence.validate(check))

    def test_foreign_force_warning_and_empty_main_popup_are_not_witnesses(self):
        self.evidence.observe('<hierarchy>' + node("worktree_force_confirm", package="browser") + node("worktree_menu_0") + '</hierarchy>')
        self.assertNotIn("app-force-warning", self.evidence.proofs)
        self.assertNotIn("main-menu-no-delete", self.evidence.proofs)

    def test_refresh_without_fresh_git_inspection_remains_unproven(self):
        self.evidence.intent("worktree_refresh", self.view())
        self.assertIn("refresh-stable", self.evidence.validate("diagnostics"))
        self.snapshot()
        self.assertIn("refresh-stable", self.evidence.proofs)

    def test_later_explicit_mutation_is_not_misattributed_to_prior_refresh(self):
        self.evidence.intent("worktree_refresh", self.view())
        self.create()
        self.assertNotIn("refresh-stable", self.evidence.proofs)
        self.assertFalse(self.evidence.violations)

    def test_oracle_report_is_small_serializable_and_includes_real_heads_and_blobs(self):
        path = self.create()
        report = self.evidence.report()
        self.assertEqual(report['created'][str(path)]['HEAD'], self.latest)
        self.assertEqual(report['created'][str(path)]['fixture_blob'], self.git('hash-object', 'README-ui-agent.md', folder=path))
        json.dumps(report)


class IntegrationTests(GitFixture, unittest.TestCase):
    def make_scope(self):
        case = self
        class DiskScope(suite.Scope):
            def git(self, directory, arguments):
                return case.git(*arguments, folder=Path(directory))
            def workspace_shell(self, script, timeout=45):
                return subprocess.run(['sh', '-c', script], check=True, capture_output=True, text=True, timeout=timeout).stdout.strip()
            def app_shell(self, script, timeout=45):
                return '[worktree] real fixture runtime' if 'runtime.log' in script else self.workspace_shell(script, timeout)
        device = FakeDevice([])
        device.package = PACKAGE
        scope = DiskScope(device, 'local', 'mkl745/a', 'functions')
        scope.root = str(self.main)
        scope.current_xml = self.view()
        return scope

    def test_scope_reads_real_blobs_and_tracks_dirty_fixture_ownership(self):
        scope = self.make_scope()
        response = scope.act('inspect_worktrees', {}, self.view())
        self.assertNotIn('Refused', response['result'])
        state = json.loads(response['log'].splitlines()[-1])
        self.assertEqual(state['source_history'][0]['HEAD'], self.latest)
        self.assertEqual(state['worktrees'][0]['fixture_blob'], self.git('hash-object', 'README-ui-agent.md'))
        result = scope.act('worktree_fixture', {'directory': str(self.prepared), 'operation': 'dirty'}, self.view())
        self.assertNotIn('Refused', result['result'])
        self.assertIn('owned-dirty-observed', scope.functional.proofs)
        self.assertTrue((self.prepared / suite.FIXTURE).is_file())
        result = scope.act('worktree_fixture', {'directory': str(self.prepared), 'operation': 'clean'}, self.view())
        self.assertNotIn('Refused', result['result'])
        self.assertFalse((self.prepared / suite.FIXTURE).exists())

    def test_agent_cannot_pass_creation_by_quoting_worktrees_without_transition(self):
        scope = self.make_scope()
        scope.snapshot()
        with tempfile.TemporaryDirectory() as directory:
            feature = {'id': 'worktrees-functions', 'checks': [{'id': 'creation', 'title': 'Real creation'}]}
            runner = agent.Agent(scope.device, ScriptedModel([]), Path(directory), scope=scope, feature=feature)
            runner.size = (1080, 1920)
            runner._observe(1, b'fixture', self.view(), [], ['Worktrees'], '')
            result = runner._act('record_check', {'check_id': 'creation', 'status': 'passed', 'reason': 'Button exists', 'evidence': 'Worktrees'}, [], [], 1)
            self.assertIn('Independent witnesses missing', result['result'])
            self.assertEqual(runner.coverage['creation']['status'], 'not_run')
            runner._write([], [], None, announce=False)
            saved = json.loads((Path(directory) / 'ui-agent-result.json').read_text())
            self.assertIn('creation', saved['functional_evidence']['missing'])

    def test_late_contradiction_cannot_leave_previously_passed_checks_green(self):
        scope = self.make_scope()
        scope.snapshot()
        with tempfile.TemporaryDirectory() as directory:
            feature = {"id": "worktrees-functions", "checks": [{"id": "creation", "title": "Real creation"}]}
            runner = agent.Agent(scope.device, ScriptedModel([]), Path(directory), scope=scope, feature=feature)
            runner.coverage["creation"].update(status="passed", reason="Earlier transition verified")
            (self.main / "README-ui-agent.md").write_text("late unexpected change")
            scope.snapshot()
            runner.stop_reason = "finished"
            runner._write([], [], "Earlier checks were recorded", announce=False)
            self.assertEqual(runner.result["status"], "incomplete")
            self.assertEqual(runner.result["stop_reason"], "verification_incomplete")
            self.assertIn("contradictions", scope.finish(self.view()))
            self.assertTrue(runner.result["functional_evidence"]["violations"])

    def test_fixture_parent_symlink_is_refused_before_any_write(self):
        scope = self.make_scope()
        outside = self.base / 'foreign-data'
        outside.mkdir()
        # Supply a malicious registered-looking path to the guard: canonical verification still fails closed.
        alias = self.links / 'wt-alias'
        alias.symlink_to(outside, target_is_directory=True)
        scope.linked = lambda path: path == str(alias)
        result = scope.act('worktree_fixture', {'directory': str(alias), 'operation': 'dirty'}, self.view())
        self.assertIn('exact authorized path', result['result'])
        self.assertFalse((outside / suite.FIXTURE).exists())


if __name__ == '__main__':
    unittest.main()
