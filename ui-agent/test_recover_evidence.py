"""Read-only evidence recovery: no model calls, no source mutation and no artifact text publication."""
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

import collect_report
import recover_evidence as recovery

ROOT = Path(__file__).resolve().parents[1]


class SourceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.out = Path(self.temp.name) / 'diagnostics'
        self.output = Path(self.temp.name) / 'outputs'
        self.env = {'GITHUB_EVENT_NAME': 'workflow_dispatch', 'SOURCE_RUN_ID': '123',
                    'GITHUB_REPOSITORY': 'owner/repo', 'GITHUB_REF_NAME': 'arena/current'}
        self.source = {'id': 123, 'status': 'completed', 'conclusion': 'failure', 'head_sha': 'a' * 40,
                       'path': '.github/workflows/ui-agent.yml', 'head_branch': 'arena/current',
                       'head_repository': {'full_name': 'owner/repo'}}
        self.artifact = {'id': 456, 'name': 'ui-agent-report', 'size_in_bytes': 100, 'expired': False}

    def lookup(self, source=None, artifacts=None):
        return mock.patch.object(recovery, 'github_read', side_effect=[source or self.source,
                                 {'artifacts': [self.artifact] if artifacts is None else artifacts}])

    def test_source_id_requires_explicit_numeric_run_and_unambiguous_event(self):
        self.assertEqual(recovery.existing_run_id(self.env), '123')
        self.assertEqual(recovery.existing_run_id({'GITHUB_EVENT_NAME': 'push',
                         'COMMIT_MSG': 'recover [ui-agent-evidence:123]'}), '123')
        for value in ('', '0', '0123', '../123', '123; echo bad', '123\nx=1', '1' * 21):
            with self.subTest(value=value), self.assertRaises(ValueError):
                recovery.existing_run_id({**self.env, 'SOURCE_RUN_ID': value})
        for message in ('', '[ui-agent-evidence:1] [ui-agent-evidence:2]', '[ui-agent-evidence:latest]'):
            with self.subTest(message=message), self.assertRaises(ValueError):
                recovery.existing_run_id({'GITHUB_EVENT_NAME': 'push', 'COMMIT_MSG': message})
        with self.assertRaises(ValueError):
            recovery.existing_run_id({**self.env, 'GITHUB_EVENT_NAME': 'pull_request'})

    def test_source_must_be_completed_same_branch_same_repo_correct_workflow(self):
        for change in ({'status': 'in_progress'}, {'head_branch': 'different'}, {'path': '.github/workflows/ai-review.yml'},
                       {'head_repository': {'full_name': 'fork/repo'}}, {'id': 999}, {'head_sha': 'not-a-sha'}):
            with self.subTest(change=change), self.lookup(source={**self.source, **change}) as read:
                with self.assertRaises(ValueError):
                    recovery.verify_source(self.env, self.out, self.output)
                read.assert_called_once()
        self.assertFalse(self.output.exists())

    def test_only_one_bounded_unexpired_report_artifact_is_accepted(self):
        bad = [[], [self.artifact, self.artifact], [{**self.artifact, 'name': 'ui-agent-video'}],
               [{**self.artifact, 'expired': True}], [{**self.artifact, 'size_in_bytes': 64_000_001}],
               [{**self.artifact, 'size_in_bytes': 0}], [{**self.artifact, 'id': True}]]
        for artifacts in bad:
            with self.subTest(artifacts=artifacts), self.lookup(artifacts=artifacts), self.assertRaises(ValueError):
                recovery.verify_source(self.env, self.out, self.output)
        self.assertFalse(self.output.exists())

    def test_verified_source_outputs_only_identity_not_token_or_raw_api_data(self):
        self.source['untrusted_extra'] = 'private-artifact-content'
        with self.lookup() as read:
            identity = recovery.verify_source(self.env, self.out, self.output)
        self.assertEqual(identity['source_conclusion'], 'failure')
        self.assertEqual(self.output.read_text(), 'source_run_id=123\nartifact_id=456\n')
        self.assertNotIn('private-artifact-content', (self.out / 'source-run.json').read_text())
        self.assertEqual(read.call_args_list[0].args, ('owner/repo', 'actions/runs/123'))
        self.assertEqual(read.call_args_list[1].args, ('owner/repo', 'actions/runs/123/artifacts?per_page=100'))

    def test_github_reader_uses_bounded_read_only_gh_api_and_withholds_error_bodies(self):
        completed = mock.Mock(returncode=0, stdout='{"id": 123}')
        with mock.patch.object(recovery.subprocess, 'run', return_value=completed) as read:
            self.assertEqual(recovery.github_read('owner/repo', 'actions/runs/123'), {'id': 123})
        self.assertEqual(read.call_args.args[0], ['gh', 'api', 'repos/owner/repo/actions/runs/123'])
        self.assertEqual(read.call_args.kwargs['timeout'], 40)
        for failure in (subprocess.TimeoutExpired('gh', 40), None):
            kwargs = {'side_effect': failure} if failure else {'return_value': mock.Mock(returncode=1, stderr='signed-secret-url')}
            with mock.patch.object(recovery.subprocess, 'run', **kwargs), self.assertRaises(RuntimeError) as error:
                recovery.github_read('owner/repo', 'actions/runs/123')
            self.assertNotIn('signed-secret-url', str(error.exception))


class DiagnosticTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)
        self.source = self.base / 'source'
        self.source.mkdir()
        self.out = self.base / 'out'
        self.root = {'status': 'blocked', 'coverage': [{'status': 'passed'}] * 12,
                     'model_usage': {'requests_attempted': 6, 'total_tokens': 100},
                     'runs': [{'project': 'local', 'phase': 'review', 'status': 'passed', 'actions': 57, 'elapsed_seconds': 141.35}]}
        self.judge = {'status': 'unavailable', 'reason': 'private-artifact-content',
                      'model_usage': {'requests_attempted': 1, 'total_tokens': 90, 'output_tokens': 5000},
                      'last_request': {'input_bytes': 123456, 'seconds': 20, 'model': 'private-artifact-content'}}
        self.packet = {'cases': [{'id': 'case-a', 'records': [{'domain': 'ui', 'observation': 'private-artifact-content'}],
                                 'transactions': []}], 'visual_evidence': [], 'source_context_not_runtime_evidence': {}}
        self.response = {'response': '{"cases":[{"id":"case-a","reason":"private-artifact-content'}
        self.save('ui-agent-result.json', self.root)
        self.save('critical-judge.json', self.judge)
        self.save('judge-evidence.json', self.packet)
        self.save('judge-response.json', self.response)
        self.save('provider-preflight.json', {'status': 'ready', 'model_usage': {'requests_attempted': 5, 'total_tokens': 10}})

    def save(self, name, value):
        (self.source / name).write_text(json.dumps(value))

    def test_saved_malformed_response_is_diagnosed_without_network_repair_or_mutating_sources(self):
        before = {f.name: f.read_bytes() for f in self.source.iterdir()}
        with mock.patch.object(recovery.subprocess, 'run', side_effect=AssertionError('NO SUBPROCESS')):
            result = recovery.diagnose(self.source)
        self.assertEqual(result['coverage_counts'], {'passed': 12})
        self.assertEqual(result['judge_status'], 'unavailable')
        self.assertEqual(result['saved_response']['parse_error']['message'], 'Unterminated string starting at')
        self.assertFalse(result['saved_response']['valid_json'])
        self.assertFalse(result['saved_response']['judgment_accepted'])
        self.assertFalse(result['judge_request']['finish_reason_saved'])
        self.assertEqual(result['usage']['root']['total_tokens'], 100, 'do not add provider usage a second time')
        self.assertEqual(result['usage']['judge']['total_tokens'], 90)
        self.assertEqual(result['packet']['cases'][0]['record_domains'], {'ui': 1})
        self.assertNotIn('private-artifact-content', json.dumps(result))
        self.assertEqual(before, {f.name: f.read_bytes() for f in self.source.iterdir()})

    def test_even_parseable_response_does_not_accept_a_judgment_or_make_a_green_run(self):
        self.save('judge-response.json', {'response': '{"cases": []}'})
        result = recovery.diagnose(self.source)
        self.assertTrue(result['saved_response']['valid_json'])
        self.assertFalse(result['saved_response']['judgment_accepted'])
        self.assertEqual(result['original_status'], 'blocked')

    def test_allowlisted_finish_metadata_is_reported_but_never_invented_from_parse_error(self):
        self.judge['last_request']['finish_reason'] = 'MAX_TOKENS'
        self.save('critical-judge.json', self.judge)
        self.assertEqual(recovery.diagnose(self.source)['judge_request']['finish_reason'], 'MAX_TOKENS')
        self.judge['last_request']['finish_reason'] = 'private-artifact-content'
        self.save('critical-judge.json', self.judge)
        self.assertIsNone(recovery.diagnose(self.source)['judge_request']['finish_reason'])

    def test_artifact_strings_cannot_become_instructions_annotations_or_unbounded_output(self):
        self.packet['cases'][0]['id'] = '::error::do something'
        self.root['status'] = 'private-artifact-content'
        self.judge['model_usage']['total_tokens'] = 'private-artifact-content'
        self.judge['model_usage']['hidden_field'] = 'private-artifact-content'
        self.save('judge-evidence.json', self.packet)
        self.save('ui-agent-result.json', self.root)
        self.save('critical-judge.json', self.judge)
        result = recovery.diagnose(self.source)
        serialized = json.dumps(result)
        self.assertNotIn('::error', serialized)
        self.assertNotIn('private-artifact-content', serialized)
        self.assertNotIn('hidden_field', serialized)
        self.assertEqual(result['original_status'], 'unknown')

    def test_missing_oversized_malformed_and_symlink_inputs_fail_rather_than_publish_a_pass(self):
        path = self.source / 'judge-evidence.json'
        original = path.read_bytes()
        for content in (b'[]', b'{broken', b' ' * (recovery.MAX_FILE_BYTES + 1), None):
            if content is None:
                path.unlink()
            else:
                path.write_bytes(content)
            with self.subTest(size=None if content is None else len(content)), self.assertRaises((ValueError, OSError)):
                recovery.diagnose(self.source)
            path.write_bytes(original)
        outside = self.base / 'outside.json'
        outside.write_bytes(original)
        path.unlink()
        path.symlink_to(outside)
        with self.assertRaises(ValueError):
            recovery.diagnose(self.source)

    def test_output_must_be_separate_and_diagnostic_command_uses_no_subprocess(self):
        with mock.patch.object(recovery.subprocess, 'run', side_effect=AssertionError('NO SUBPROCESS')), mock.patch('builtins.print'):
            self.assertEqual(recovery.main(['diagnose', '--directory', str(self.source), '--out', str(self.out)]), 0)
            self.assertEqual(recovery.main(['diagnose', '--directory', str(self.source), '--out', str(self.source)]), 1)
        self.assertTrue((self.out / 'evidence-recovery.md').is_file())
        self.assertEqual(json.loads((self.source / 'ui-agent-result.json').read_text())['status'], 'blocked')

    def test_manifest_chunks_recover_exactly_and_report_limit_does_not_silently_truncate(self):
        result = recovery.diagnose(self.source)
        with mock.patch('builtins.print') as printed:
            text = recovery.publish(result, self.out)
        annotations = []
        for call in printed.call_args_list:
            line = call.args[0]
            self.assertLess(len(line), 4096)
            prefix, message = line[2:].split('::', 1)
            annotations.append({'title': prefix.split('title=', 1)[1],
                                'message': message.replace('%0A', '\n').replace('%0D', '\r').replace('%25', '%')})
        recovered, note = collect_report.published_summary(annotations, 'evidence-recovery')
        self.assertEqual(recovered, text)
        self.assertIn('verified', note)
        with mock.patch.object(recovery, 'MAX_REPORT_CHARS', 10), self.assertRaises(ValueError):
            recovery.publish(result, self.out)

    def test_corrupt_inputs_do_not_echo_their_contents_in_errors(self):
        (self.source / 'judge-evidence.json').write_text('private-artifact-content')
        with mock.patch('sys.stderr') as error:
            self.assertEqual(recovery.main(['diagnose', '--directory', str(self.source), '--out', str(self.out)]), 1)
        self.assertNotIn('private-artifact-content', str(error.write.call_args_list))


class CollectorTests(unittest.TestCase):
    def test_evidence_stage_uses_only_its_check_job_and_cannot_claim_an_android_pass(self):
        state = {'status': 'completed', 'conclusion': 'success', 'headSha': 'reader-commit',
                 'jobs': [{'name': collect_report.DEVICE_JOB, 'databaseId': 1, 'status': 'completed'},
                          {'name': collect_report.EVIDENCE_JOB, 'databaseId': 2, 'status': 'completed'}]}
        text = 'Existing saved run remains blocked; no model request was repeated.'
        annotations = [{'title': 'evidence-recovery-manifest',
                        'message': json.dumps({'parts': 1, 'characters': len(text)})},
                       {'title': 'evidence-recovery-1', 'message': text}]
        with tempfile.TemporaryDirectory() as directory, mock.patch.object(collect_report, 'gh_json', side_effect=[state, annotations]) as read:
            self.assertEqual(collect_report.collect('owner/repo', '123', Path(directory), stage='evidence'), 0)
            report = (Path(directory) / 'latest-report.md').read_text()
        self.assertIn('check-runs/2/annotations', read.call_args_list[-1].args[0][1])
        self.assertIn("cannot change the source run's verdict", report)
        self.assertIn('Recovery reader commit', report)
        self.assertNotIn('Tested commit', report)
        self.assertIn(text, report)

    def test_missing_recovery_report_does_not_fall_back_to_device_or_provider_summary(self):
        report = collect_report.render('owner/repo', '123', {'status': 'completed'},
                                       [{'title': 'ui-agent-summary-1', 'message': 'wrong summary'}], stage='evidence')
        self.assertIn('No saved-evidence diagnostics', report)
        self.assertNotIn('wrong summary', report)

    def test_escaped_newlines_and_percent_signs_still_fit_the_annotation_wire_budget(self):
        with tempfile.TemporaryDirectory() as directory, mock.patch('builtins.print') as output:
            recovery.publish({'test_diagnostics': '%' * 5000}, Path(directory))
        self.assertTrue(all(len(call.args[0]) < 4096 for call in output.call_args_list))


class WorkflowTests(unittest.TestCase):
    def test_recovery_is_separate_read_only_no_model_secrets_emulator_or_test_dispatch(self):
        workflow = (ROOT / '.github/workflows/ui-agent-evidence.yml').read_text()
        self.assertIn('actions: read', workflow)
        self.assertIn('contents: read', workflow)
        self.assertIn('persist-credentials: false', workflow)
        self.assertIn('timeout-minutes: 5', workflow)
        self.assertIn('artifact-ids: ${{ steps.source.outputs.artifact_id }}', workflow)
        self.assertIn('run-id: ${{ steps.source.outputs.source_run_id }}', workflow)
        self.assertIn("contains(github.event.head_commit.message, '[ui-agent-evidence:')", workflow)
        for forbidden in ('secrets.', 'AI_STUDIO_API_KEY', 'ci-run.sh', 'critical_judge.py', 'provider_preflight.py',
                          './gradlew', 'adb ', 'emulator ', 'workflow run', 'contents: write', 'actions: write'):
            self.assertNotIn(forbidden, workflow)
        reader = (ROOT / 'ui-agent/recover_evidence.py').read_text()
        self.assertNotIn('import agent', reader)
        self.assertNotIn('import critical_judge', reader)
        self.assertNotIn('import provider_preflight', reader)
        self.assertNotIn('urllib', reader)
        plan = collect_report.ci.build_plan({'GITHUB_EVENT_NAME': 'push',
                                             'COMMIT_MSG': 'read saved evidence [ui-agent-evidence:123]'})
        self.assertFalse(plan['run_device'])
        self.assertFalse(plan['run_calibration'])


if __name__ == '__main__':
    unittest.main()
