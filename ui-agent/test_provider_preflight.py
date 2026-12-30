"""Provider availability/calibration contracts. All responses and transports are offline fakes."""
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.error
from unittest import TestCase, mock

import agent
import ci
import collect_report
import critical_judge as judge
import provider_preflight as provider
from test_critical_judge import fake_model, ready_gate, response, runs
import worktree_suite as suite


class ProviderPreflightTests(TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.out = Path(self.temp.name)
        self.controls, self.expected = judge.calibration()
        self.packet = {'cases': self.controls}
        self.answer = response(self.packet, self.expected)
        self.model = fake_model(usage={'requests_attempted': 1, 'total_tokens': 42}, last_request={'state': 'received'})
        self.model.turn.side_effect = lambda *a, **kw: {'parts': [{'text': json.dumps(self.answer)}]}
        self.factory = mock.Mock(return_value=self.model)

    def run_gate(self):
        return provider.run(self.out, ['fixture'], model_factory=self.factory)

    def test_blind_controls_cover_wrong_head_orphan_success_despite_failure_and_correct_controls(self):
        sent = json.dumps(self.packet)
        self.assertNotIn('expected_verdict', sent)
        self.assertNotIn('accept_scope', sent)
        self.assertIn('folder_after', sent)
        self.assertIn('backend_exit', sent)
        self.assertEqual(set(self.expected.values()), {'accept_scope', 'reject', 'unverified'})
        result = self.run_gate()
        self.assertEqual(result['status'], 'ready')
        self.assertEqual(result['availability'], 'responded')
        self.assertEqual(result['calibration'], {'passed': 8, 'total': 8})
        self.assertTrue(provider.readiness(self.out)[0])
        self.factory.assert_called_once_with(['fixture'], request_timeout=15, max_output_tokens=3072, server_retries=0)
        self.assertEqual(self.model.turn.call_args.args[2], [], 'availability/calibration has no device/action tools')
        self.assertIn('No emulator', (self.out / 'provider-preflight.md').read_text())

    def test_each_fault_false_positive_and_missing_evidence_control_independently_blocks_readiness(self):
        for case_id, expected in self.expected.items():
            with self.subTest(case=case_id):
                answer = next(case for case in self.answer['cases'] if case['id'] == case_id)
                answer['verdict'] = 'accept_scope' if expected != 'accept_scope' else 'reject'
                result = self.run_gate()
                self.assertEqual(result['status'], 'uncalibrated')
                self.assertEqual(result['availability'], 'responded')
                self.assertEqual(result['calibration']['passed'], 7)
                self.assertFalse(provider.readiness(self.out)[0])
                answer['verdict'] = expected

    def test_checkpoint_exists_before_first_request_and_preserves_failed_request_usage(self):
        def timeout(*args, **kwargs):
            self.assertEqual(ci.read_json(self.out / 'provider-preflight.json')['status'], 'checking')
            self.assertTrue((self.out / 'provider-calibration-evidence.json').is_file())
            raise TimeoutError('controlled provider timeout')
        self.model.turn.side_effect = timeout
        result = self.run_gate()
        self.assertEqual(result['status'], 'unavailable')
        self.assertEqual(result['model_usage']['requests_attempted'], 1)
        self.assertFalse(provider.readiness(self.out)[0])
        self.model.turn.assert_called_once()

    def test_invalid_or_unstructured_answer_is_not_repaired_through_a_second_paid_turn(self):
        self.model.turn.side_effect = None
        for raw in ('not json', '[]', '{}', '{"cases": [null]}'):
            self.model.turn.reset_mock()
            self.model.turn.return_value = {'parts': [{'text': raw}]}
            result = self.run_gate()
            self.assertEqual(result['status'], 'unavailable')
            self.assertEqual(result['availability'], 'responded')
            self.assertEqual(result['failure_kind'], 'response_contract')
            self.model.turn.assert_called_once()

    def test_missing_keys_fail_before_network_and_keep_a_report(self):
        with mock.patch.object(agent.urllib.request, 'urlopen', side_effect=AssertionError('NO NETWORK')) as send:
            result = provider.run(self.out, [])
        self.assertEqual(result['status'], 'unavailable')
        self.assertTrue((self.out / 'provider-preflight.md').is_file())
        send.assert_not_called()

    def test_usable_cursor_is_inherited_without_exposing_credentials(self):
        self.model.keys = ['fixture-limited', 'fixture-live']
        self.model.key_index = 1
        result = self.run_gate()
        resumed = agent.Gemini(['fixture-limited', 'fixture-live'])
        provider.resume(resumed, result)
        self.assertEqual(resumed.key_index, 1)
        self.assertNotIn('fixture-live', (self.out / 'provider-preflight.json').read_text())
        self.assertNotIn('fixture-limited', (self.out / 'provider-preflight.md').read_text())
        with self.assertRaises(ValueError):
            provider.resume(agent.Gemini(['different-pool-size']), result)

    def test_no_same_key_overload_backoff_in_the_short_preflight(self):
        model = agent.Gemini(['first', 'second'], server_retries=0, request_timeout=15,
                             sleep=mock.Mock(side_effect=AssertionError('NO BACKOFF')))
        failed = urllib.error.HTTPError('https://example.invalid', 503, 'controlled', {}, io.BytesIO(b'overloaded'))
        transport = mock.MagicMock()
        transport.__enter__.return_value.read.return_value = json.dumps({'candidates': [{'content': {'parts': [{'text': '{}'}]}}]}).encode()
        with mock.patch.object(agent.urllib.request, 'urlopen', side_effect=[failed, transport]) as send:
            model.turn([], 'fixture instructions', [])
        self.assertEqual(model.key_index, 1)
        self.assertEqual(send.call_count, 2)
        self.assertEqual(model.usage['retry_wait_seconds'], 0)

    def test_stale_other_run_or_commit_cannot_authorize_new_spending(self):
        ready_gate(self.out)
        for key in ('GITHUB_SHA', 'GITHUB_RUN_ID'):
            with self.subTest(key=key), mock.patch.dict(os.environ, {key: 'different'}):
                self.assertFalse(provider.readiness(self.out)[0])
        data = ci.read_json(self.out / 'provider-preflight.json')
        for field, bad in (('control_version', 'obsolete'), ('calibration', {'passed': 3, 'total': 3}),
                           ('availability', 'unknown'), ('status', 'checking')):
            ci.write_json(self.out / 'provider-preflight.json', {**data, field: bad})
            self.assertFalse(provider.readiness(self.out)[0])
        (self.out / 'provider-preflight.json').write_text('[]')
        self.assertFalse(provider.readiness(self.out)[0])
        (self.out / 'provider-preflight.json').write_text('invalid json')
        self.assertFalse(provider.readiness(self.out)[0])

    def test_real_worker_without_keys_exits_with_durable_unavailability_before_network(self):
        # Exercises the actual child CLI/exit contract; the empty key pool prevents a request.
        with mock.patch.dict(os.environ, {}, clear=True):
            result = provider.execute(self.out, budget_seconds=3)
        self.assertEqual(result['status'], 'unavailable')
        self.assertIn('no Gemini key', result['reason'])
        self.assertEqual(result.get('model_usage', {}).get('requests_attempted', 0), 0)
        self.assertTrue((self.out / 'provider-preflight.md').is_file())
        self.assertTrue((self.out / 'provider-preflight.log').is_file())

    def test_stuck_worker_is_killed_without_a_device_or_an_automatic_retry(self):
        with mock.patch.object(provider.subprocess, 'run', side_effect=subprocess.TimeoutExpired('fixture', 2)) as start:
            result = provider.execute(self.out, budget_seconds=2)
            second = provider.execute(self.out, budget_seconds=2)
        self.assertEqual(result['status'], 'unavailable')
        self.assertEqual(second, result)
        self.assertEqual(start.call_args.kwargs['timeout'], 2)
        start.assert_called_once()

    def test_stale_ready_directory_cannot_exit_success_or_start_a_paid_retry(self):
        ready_gate(self.out)
        with mock.patch.dict(os.environ, {'GITHUB_RUN_ID': 'new-run'}), \
                mock.patch.object(provider.subprocess, 'run', side_effect=AssertionError('NO RETRY')) as start:
            result = provider.execute(self.out)
        self.assertEqual(result['status'], 'unavailable')
        start.assert_not_called()

    def test_existing_interrupted_gate_never_resumes_a_paid_attempt(self):
        ci.write_json(self.out / 'provider-preflight.json', {'status': 'checking'})
        with mock.patch.object(provider.subprocess, 'run', side_effect=AssertionError('NO RETRY')) as start:
            result = provider.execute(self.out)
        self.assertEqual(result['status'], 'unavailable')
        self.assertIn('No automatic paid retry', result['reason'])
        start.assert_not_called()

    def test_worker_failed_calibration_is_not_relabelled_as_provider_unavailability(self):
        def finish(*args, **kwargs):
            ci.write_json(self.out / 'provider-preflight.json', {'status': 'uncalibrated', 'availability': 'responded'})
            return mock.Mock(returncode=0)
        with mock.patch.object(provider.subprocess, 'run', side_effect=finish):
            self.assertEqual(provider.execute(self.out)['status'], 'uncalibrated')

    def test_missing_gate_prevents_both_device_execution_and_a_later_judge_request(self):
        env = {'GITHUB_ACTIONS': 'true', 'UI_AGENT_FRESH_EMULATOR': '1'}
        with mock.patch.dict(os.environ, env, clear=True), mock.patch.object(agent, 'Adb') as device:
            self.assertEqual(suite.main(['--out', str(self.out), '--focus', 'worktrees-functions', '--test-repo', 'mkl745/a']), 1)
            device.assert_not_called()
        saved = runs(self.out)
        (self.out / 'provider-preflight.json').unlink()
        factory = mock.Mock(side_effect=AssertionError('NO MODEL'))
        result = judge.run(self.out, saved, ['fixture'], mock.Mock(), Path('.'), model_factory=factory)
        self.assertEqual(result['status'], 'unavailable')
        factory.assert_not_called()

    def test_calibration_report_has_a_verified_recoverable_chunk_manifest_without_device_job_selection(self):
        self.run_gate()
        with mock.patch("builtins.print") as output:
            self.assertEqual(provider.main(['--out', str(self.out), '--report']), 0)
        annotations = []
        for call in output.call_args_list:
            line = call.args[0]
            if not line.startswith('::notice title=provider-preflight-'):
                continue
            title, message = line.split('::notice title=', 1)[1].split('::', 1)
            message = message.replace('%0A', '\n').replace('%0D', '\r').replace('%25', '%')
            annotations.append({'title': title, 'message': message})
        recovered, status = collect_report.published_summary(annotations, 'provider-preflight')
        self.assertEqual(recovered, (self.out / 'provider-preflight.md').read_text())
        self.assertIn('verified', status)
        state = {'status': 'completed', 'conclusion': 'success', 'headSha': 'fixture',
                 'jobs': [{'name': collect_report.PROVIDER_JOB, 'databaseId': 234, 'status': 'completed'}]}
        with mock.patch.object(collect_report, 'gh_json', side_effect=[state, annotations]) as api:
            self.assertEqual(collect_report.collect('m-cyber12/test', '123', self.out, stage='provider'), 0)
        self.assertIn('check-runs/234/annotations', api.call_args.args[0][1])
        self.assertIn('No Android/app coverage', (self.out / 'latest-report.md').read_text())
        missing = [a for a in annotations if a['title'] != 'provider-preflight-1']
        self.assertFalse(collect_report.published_summary(missing, 'provider-preflight')[0])

    def test_read_only_check_never_constructs_a_provider_worker(self):
        ready_gate(self.out)
        with mock.patch.object(provider.subprocess, 'run', side_effect=AssertionError('NO REQUEST')) as start:
            self.assertEqual(provider.main(['--out', str(self.out), '--check']), 0)
        start.assert_not_called()
