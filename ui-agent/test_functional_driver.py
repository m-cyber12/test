"""Offline controller calibration: real temporary Git + simulated UI, NOT Android/app coverage."""
import base64
from contextlib import nullcontext
import json
from pathlib import Path
import subprocess
import tempfile
from unittest import TestCase, mock
import xml.etree.ElementTree as ET

import agent
from functional_driver import FunctionalDriver
from test_agent import FakeDevice
from test_functional import GitFixture
import worktree_suite as suite


class AppDouble:
    """Test fixture emulates only the known surfaces. Faults are not reported as Dalki findings."""
    def __init__(self, case, fault=None):
        self.case, self.fault = case, fault
        self.mode, self.form, self.picker, self.source = "sheet", False, None, None
        self.commit, self.selected, self.menu_index = None, None, None
        self.active, self.created = case.main, 0
        self.runtime = "[worktree] list ok"
        self.actions = []

    def paths(self):
        paths = [line[9:] for line in self.case.git('worktree', 'list', '--porcelain').splitlines() if line.startswith('worktree ')]
        return [str(self.case.main)] + sorted((p for p in paths if p != str(self.case.main)), reverse=True)

    def xml(self):
        root = ET.Element('hierarchy')
        top = ET.SubElement(root, 'node', {'package': agent.DEBUG_PACKAGE, 'bounds': '[0,0][1080,1920]'})
        counter = [0]
        def add(tag, label='', clickable=True, enabled=True, parent=top):
            counter[0] += 1
            y = 20 + counter[0] * 55
            return ET.SubElement(parent, 'node', {'resource-id': tag, 'text': label or tag,
                'package': agent.DEBUG_PACKAGE, 'class': 'android.widget.Button', 'enabled': str(enabled).lower(),
                'clickable': str(clickable).lower(), 'bounds': f'[20,{y}][1040,{y+50}]'})
        if self.mode == 'sheet':
            add('worktree_project_ui-agent-local', 'ui-agent-local', False)
            for tag in ('worktree_close', 'worktree_add', 'worktree_refresh'):
                add(tag, {"worktree_close": "Close", "worktree_add": "New", "worktree_refresh": "Refresh"}[tag])
            for i, path in enumerate(self.paths()):
                row = add(f'worktree_chat_{i}', path)
                add(f'worktree_state_{i}', 'Active' if path == str(self.active) else ('Main' if i == 0 else ''), False, parent=row)
                add(f'worktree_actions_{i}', 'Actions')
            if self.form:
                add('worktree_branch_pick', 'main' if self.source else 'Choose a branch')
                if self.picker == 'source':
                    add('worktree_branch_pick_option_main', 'main')
                    for path in self.paths()[1:]:
                        add('worktree_branch_pick_option_' + path, path.rsplit('/', 1)[-1])
                    if self.fault == 'stale-source' and self.selected and str(self.selected) not in self.paths():
                        add('worktree_branch_pick_option_' + str(self.selected), self.selected.name)
                elif self.picker == 'commit':
                    add('worktree_commit_pick_option_latest', 'Latest')
                    add('worktree_commit_pick_option_' + self.case.older, self.case.older[:7])
                else:
                    add('worktree_commit_pick', 'Latest')
                add('worktree_create', 'Create', enabled=self.source is not None or self.fault == 'invalid-create-enabled')
        elif self.mode in ('files', 'chat'):
            add('files_worktrees' if self.mode == 'files' else 'project_tab_files', 'Worktrees' if self.mode == 'files' else 'Sandbox')
        elif self.mode == 'menu':
            add('worktree_menu_' + self.menu_index, clickable=False)
            add('worktree_details_' + self.menu_index, 'Details')
            if self.menu_index != '0' or self.fault == 'main-delete-visible':
                add('worktree_delete_' + self.menu_index, 'Delete')
        elif self.mode == 'confirm':
            add('', 'Delete ' + self.selected.name + '?', False)
            add('worktree_delete_confirm', 'Delete')
            add('worktree_delete_cancel', 'Cancel')
        elif self.mode == 'force':
            add('worktree_force_confirm', 'Force delete')
            add('worktree_force_cancel', 'Cancel')
        elif self.mode in ('details', 'commits', 'patch'):
            add('', self.selected.name, False)
            add('worktree_details_close', 'Close')
            if self.mode == 'details':
                add('worktree_details_commits', '2' if self.selected == self.case.main else '0')
            elif self.mode == 'commits':
                add('worktree_detail_commit_' + self.case.latest[:7], 'Fixture 2')
            else:
                add('worktree_details_diff_pending' if self.fault == 'pending-patch' else 'worktree_details_diff',
                    'diff --git a/README-ui-agent.md b/README-ui-agent.md', False)
        return ET.tostring(root, encoding='unicode')

    def tap(self, tag):
        self.actions.append(tag)
        if tag == 'worktree_close':
            self.mode, self.form, self.source = 'files', False, None
        elif tag in ('files_worktrees', 'project_tab_files'):
            self.mode = 'sheet' if tag == 'files_worktrees' else 'files'
        elif tag == 'worktree_add':
            self.form, self.picker = not self.form, None
        elif tag == 'worktree_refresh':
            self.runtime += '\n[worktree] list ok: refreshed'
        elif tag == 'worktree_branch_pick':
            self.picker = 'source'
        elif tag == 'worktree_branch_pick_option_main':
            self.source, self.commit, self.picker = 'main', None, None
        elif tag == 'worktree_commit_pick':
            self.picker = 'commit'
        elif tag.startswith('worktree_commit_pick_option_'):
            self.commit, self.picker = tag.removeprefix('worktree_commit_pick_option_'), None
        elif tag == 'worktree_create':
            self.created += 1
            path = self.case.links / f'wt-case-{self.created}'
            revision = self.case.latest if self.fault == 'wrong-head' else (self.commit or self.case.latest)
            self.case.git('worktree', 'add', '--detach', str(path), revision)
            self.form = False
            self.runtime += '\n[worktree] create: new folder ' + str(path) + ': files=2'
        elif tag.startswith('worktree_chat_'):
            self.active = Path(self.paths()[int(tag.removeprefix('worktree_chat_'))])
            self.runtime += '\n[worktree] continue in ' + str(self.active) + '; selected session folder=none'
            self.mode = 'chat'
        elif tag.startswith('worktree_actions_'):
            self.menu_index = tag.removeprefix('worktree_actions_')
            self.selected = Path(self.paths()[int(self.menu_index)])
            self.mode = 'menu'
        elif tag.startswith('worktree_details_'):
            if tag == 'worktree_details_close':
                self.mode = 'sheet'
            elif tag == 'worktree_details_commits':
                self.mode = 'commits'
            else:
                self.mode = 'details'
        elif tag.startswith('worktree_detail_commit_'):
            self.mode = 'patch'
        elif tag == 'worktree_delete_cancel':
            self.mode = 'sheet'
        elif tag == 'worktree_delete_confirm':
            dirty = self.selected / suite.FIXTURE
            if dirty.exists():
                self.mode = 'force'
            else:
                self.case.git('worktree', 'remove', str(self.selected))
                if self.fault == 'orphan':
                    self.selected.mkdir()
                if self.active == self.selected and self.fault != 'no-fallback':
                    self.active = self.case.main
                self.mode = 'sheet'
        elif tag.startswith('worktree_delete_'):
            self.mode = 'confirm'
        elif tag == 'worktree_force_cancel':
            if self.fault == 'cancel-data-loss':
                (self.selected / suite.FIXTURE).unlink()
            self.mode = 'sheet'
        else:
            raise AssertionError('Unexpected synthetic UI action: ' + tag)


class DriverTests(GitFixture, TestCase):
    def run_case(self, fault=None, out=None):
        case = self
        app = AppDouble(self, fault)
        class Device(FakeDevice):
            package = agent.DEBUG_PACKAGE
            def ui_xml(self):
                return app.xml()
            def screenshot(self):
                # A valid one-pixel transport fixture, NOT a rendering of the app UI.
                return base64.b64decode('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j5h8AAAAASUVORK5CYII=')
            def tap(self, x, y):
                elements = agent.parse_elements(app.xml(), *self.screen_size())
                element = next(e for e in elements if e.center == (x, y))
                app.tap(element.short_id)
            def key_back(self):
                app.mode = 'sheet'
            def app_log_delta(self):
                return app.runtime[-1000:]
        class DiskScope(suite.Scope):
            def git(self, directory, arguments):
                return case.git(*arguments, folder=Path(directory))
            def workspace_shell(self, script, timeout=45):
                return subprocess.run(['sh', '-c', script], check=True, capture_output=True, text=True, timeout=timeout).stdout.strip()
            def app_shell(self, script, timeout=45):
                return app.runtime if 'runtime.log' in script else self.workspace_shell(script, timeout)
        device = Device([])
        scope = DiskScope(device, 'local', 'mkl745/a', 'functions')
        scope.root = str(self.main)
        now = [0.0]
        def clock():
            now[0] += 0.1
            return now[0]
        driver = FunctionalDriver(scope, clock=clock, stage_seconds=2)
        with (tempfile.TemporaryDirectory() if out is None else nullcontext(str(out))) as directory, \
                mock.patch.object(agent.urllib.request, 'urlopen', side_effect=AssertionError('NO NETWORK')):
            runner = agent.Agent(device, driver, Path(directory), max_steps=0, max_actions=None, max_minutes=2,
                scope=scope, feature=suite.review_feature('worktrees-functions', 'local'),
                sleep=lambda _: None, to_image=lambda png: ('image/png', png))
            result = runner.run()
            transcript = json.loads((Path(directory) / 'ui-agent-transcript.json').read_text())
        return result, transcript, app, scope

    def test_complete_real_git_cycle_uses_guarded_ui_and_zero_provider_calls(self):
        result, transcript, app, scope = self.run_case()
        self.assertEqual(result['status'], 'passed', (result, transcript[-5:]))
        self.assertEqual(set(result['functional_evidence']['verified_checks']), set(suite.critical_judge.REQUIREMENTS))
        self.assertGreater(result['actions'], 50)
        self.assertEqual(result['model_usage'].get('requests_attempted', 0), 0)
        self.assertTrue(scope.diff_seen)
        self.assertIn('worktree_force_cancel', app.actions)
        self.assertNotIn('worktree_force_confirm', app.actions)
        self.assertFalse(any(tag in {'composer_send', 'chat_send', 'remote_branch_create'} for tag in app.actions))
        self.assertEqual(self.git('rev-parse', 'HEAD'), self.latest)

    def test_main_delete_control_is_a_failed_contract_but_is_never_tapped(self):
        result, _, app, _ = self.run_case('main-delete-visible')
        self.assertEqual(result['status'], 'findings')
        self.assertNotIn('worktree_delete_0', app.actions)
        self.assertEqual(next(c for c in result['coverage'] if c['id'] == 'diagnostics')['status'], 'failed')

    def test_enabled_invalid_create_is_failed_without_submitting_it(self):
        result, _, app, _ = self.run_case('invalid-create-enabled')
        self.assertEqual(result['status'], 'findings')
        self.assertNotIn('worktree_create', app.actions)
        self.assertIn('without a selected source', json.dumps(result['coverage']))

    def test_wrong_older_head_is_detected_not_rubber_stamped(self):
        result, transcript, _, _ = self.run_case('wrong-head')
        self.assertNotEqual(result['status'], 'passed', transcript[-4:])
        self.assertTrue(result['functional_evidence']['violations'])
        checks = {c['id']: c for c in result['coverage']}
        self.assertEqual(checks['creation']['status'], 'passed')
        self.assertNotEqual(checks['historical-source']['status'], 'passed')

    def test_cancel_data_loss_cannot_lead_to_cleanup_or_pass(self):
        result, _, app, _ = self.run_case('cancel-data-loss')
        self.assertNotEqual(result['status'], 'passed')
        self.assertTrue(any('lost' in v for v in result['functional_evidence']['violations']))
        self.assertEqual(sum(tag == 'worktree_delete_confirm' for tag in app.actions), 1)

    def test_orphan_folder_prevents_passing_removal(self):
        result, _, _, _ = self.run_case('orphan')
        self.assertNotEqual(result['status'], 'passed')
        self.assertTrue(any('unregistered folder' in v for v in result['functional_evidence']['violations']))

    def test_deleted_active_folder_without_automatic_fallback_is_not_a_pass(self):
        result, _, _, _ = self.run_case('no-fallback')
        self.assertNotEqual(result['status'], 'passed')
        self.assertIn('active-fallback-main', json.dumps(result['coverage']))

    def test_removed_folder_retained_in_source_options_is_not_a_pass(self):
        result, _, _, _ = self.run_case('stale-source')
        self.assertNotEqual(result['status'], 'passed')
        self.assertIn('source-option-removed', json.dumps(result['coverage']))

    def test_pending_patch_is_blocked_not_a_functional_pass(self):
        result, _, app, _ = self.run_case('pending-patch')
        self.assertNotEqual(result['status'], 'passed')
        self.assertIn('loaded actual commit patch', json.dumps(result['coverage']))
        self.assertNotIn('worktree_delete_confirm', app.actions)
