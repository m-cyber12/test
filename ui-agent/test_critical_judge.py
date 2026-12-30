"""Offline judge gates and blind-control validation. No claims about a live model or Android."""
import copy
import json
import subprocess
from pathlib import Path
import tempfile
import time
from unittest import TestCase, mock

import agent
import ci
import critical_judge as judge
from functional import REQUIREMENTS
import worktree_suite as suite


def packet():
    controls, expected = judge.calibration()
    real = [{"id": tag, "claims": "Scoped runtime facts agree", "records": [{"id": tag + '-r',
             "observation": "Actual independent Git/disk/UI witnesses agree for the exercised contracts."}]}
            for tag in ('case-a', 'case-b')]
    return {"cases": real + controls}, expected


def response(data, expected):
    return {"cases": [{"id": case['id'], "verdict": expected.get(case['id'], 'accept_scope'),
            "reason": "Scoped evidence conclusion", "citations": [{"record": case['records'][0]['id'],
            "quote": next(iter(case['records'][0]['observation'])) if isinstance(case['records'][0]['observation'], dict)
            else 'independent Git/disk/UI'}], "concerns": []} for case in data['cases']],
            "limitations": ['Overlapping requests and process death were not exercised on the Android app.']}


def runs(out):
    results = []
    for kind in ('local', 'github'):
        path = out / 'projects' / kind / 'review'
        path.mkdir(parents=True, exist_ok=True)
        evidence = {"snapshots": 10, "verified_checks": list(REQUIREMENTS), "missing": {}, "violations": [], "created": {}}
        result = {"status": "passed", "functional_evidence": evidence,
                  "coverage": [{"id": check, "status": "passed", "files": {}} for check in REQUIREMENTS]}
        state = {"project": 'ui-agent-' + kind, "worktrees": [{"HEAD": 'a' * 40, "status": ''}]}
        ci.write_json(path / 'ui-agent-transcript.json', [{"action": "inspect_worktrees", "result": {
                      "result": "Read actual Git state and app logs.", "log": '[worktree] observation\n' + json.dumps(state)}}])
        results.append((kind, 'review', path, result))
    return results


class ValidationTests(TestCase):
    def setUp(self):
        self.data, self.expected = packet()
        self.answer = response(self.data, self.expected)

    def test_clean_case_and_seeded_faults_are_distinguished_and_controls_are_not_product_bugs(self):
        result = judge.validate(self.answer, self.data, self.expected)
        self.assertEqual(result['status'], 'accepted_scope')
        self.assertEqual(result['calibration'], {'passed': 3, 'total': 3})
        self.assertEqual([c['id'] for c in result['cases']], ['case-a', 'case-b'])
        self.assertEqual(result['confirmed_app_bugs'], 0)

    def test_approving_wrong_head_invalidates_the_entire_judge_verdict(self):
        self.answer['cases'][3]['verdict'] = 'accept_scope'
        result = judge.validate(self.answer, self.data, self.expected)
        self.assertEqual(result['status'], 'uncalibrated')
        self.assertEqual(result['cases'], [])

    def test_finding_bugs_in_the_correct_control_also_invalidates_judgment(self):
        self.answer['cases'][2]['verdict'] = 'reject'
        self.assertEqual(judge.validate(self.answer, self.data, self.expected)['status'], 'uncalibrated')

    def test_missing_duplicate_or_malformed_case_cannot_be_accepted(self):
        for bad in (self.answer['cases'][:-1], self.answer['cases'] + [None],
                    self.answer['cases'][:-1] + [self.answer['cases'][0]], [None] * 5):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                judge.validate({**self.answer, 'cases': bad}, self.data, self.expected)

    def test_unknown_runtime_or_source_code_citation_is_rejected(self):
        for reference in ('fabricated-record', 'ui/AppRoot.kt', 'case-b-r'):
            self.answer['cases'][0]['citations'][0]['record'] = reference
            with self.subTest(reference=reference), self.assertRaises(ValueError):
                judge.validate(self.answer, self.data, self.expected)

    def test_invented_or_paraphrased_quote_is_rejected(self):
        self.answer['cases'][0]['citations'][0]['quote'] = 'All possible failure paths are safe'
        with self.assertRaises(ValueError):
            judge.validate(self.answer, self.data, self.expected)

    def test_missing_limitations_cannot_support_a_bug_free_claim(self):
        for bad in ([], None, ['']):
            with self.subTest(value=bad), self.assertRaises(ValueError):
                judge.validate({**self.answer, 'limitations': bad}, self.data, self.expected)

    def concern(self, kind='quality_concern'):
        return {'kind': kind, 'title': 'State clarity concern', 'impact': 'User may act on the wrong checkout',
                'reproduce': 'Review the recorded transition and reproduce on the same disposable fixture',
                'citations': copy.deepcopy(self.answer['cases'][0]['citations'])}

    def test_critical_concerns_are_separate_from_confirmed_bugs(self):
        self.answer['cases'][0].update(verdict='reject', concerns=[self.concern()])
        result = judge.validate(self.answer, self.data, self.expected)
        self.assertEqual(result['status'], 'rejected')
        self.assertEqual(result['confirmed_app_bugs'], 0)
        self.assertEqual(result['cases'][0]['concerns'][0]['kind'], 'quality_concern')

    def test_model_cannot_promote_suspicions_to_confirmed_app_bugs(self):
        self.answer['cases'][0].update(verdict='reject', concerns=[self.concern('confirmed_bug')])
        with self.assertRaises(ValueError):
            judge.validate(self.answer, self.data, self.expected)

    def test_approval_with_an_unresolved_quality_problem_is_inconsistent(self):
        self.answer['cases'][0]['concerns'] = [self.concern()]
        with self.assertRaises(ValueError):
            judge.validate(self.answer, self.data, self.expected)

    def test_unverified_is_not_rejection_or_approval(self):
        self.answer['cases'][0]['verdict'] = 'unverified'
        self.assertEqual(judge.validate(self.answer, self.data, self.expected)['status'], 'unverified')


class OrchestrationTests(TestCase):
    def test_no_paid_model_is_constructed_if_any_core_contract_is_missing(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            completed = runs(out)
            completed[0][3]['functional_evidence']['verified_checks'].remove('dirty-safety')
            factory = mock.Mock(side_effect=AssertionError('NO PAID CALL'))
            result = judge.run(out, completed, ['fixture'], mock.Mock(), Path('.'), model_factory=factory)
            self.assertEqual(result['status'], 'not_run')
            factory.assert_not_called()
            self.assertTrue((out / 'critical-judge.json').is_file())

    def test_core_ready_requires_both_real_variants_not_two_copies_of_local(self):
        with tempfile.TemporaryDirectory() as directory:
            completed = runs(Path(directory))
            self.assertTrue(judge.core_ready(completed))
            self.assertFalse(judge.core_ready(completed[:1] * 2))
            completed[1][3]['partial'] = True
            self.assertFalse(judge.core_ready(completed))

    def test_provider_timeout_preserves_core_and_does_not_start_more_reviewers(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            completed = runs(out)
            model = mock.Mock(usage={'requests_attempted': 1}, last_request={'state': 'TimeoutError'})
            def timeout(*args, **kwargs):
                self.assertTrue((out / 'judge-evidence.json').is_file())
                self.assertEqual(ci.read_json(out / 'critical-judge.json')['status'], 'in_progress')
                self.assertLessEqual(model.deadline, time.monotonic() + 181)
                self.assertEqual(args[2], [], 'judge must have no device/action tools')
                raise TimeoutError('controlled provider timeout')
            model.turn.side_effect = timeout
            factory = mock.Mock(return_value=model)
            updates = []
            result = judge.run(out, completed, ['fixture-key'], updates.append, Path(__file__).resolve().parents[1], model_factory=factory)
            self.assertEqual(result['status'], 'unavailable')
            factory.assert_called_once_with(['fixture-key'], request_timeout=30, max_output_tokens=4096)
            model.turn.assert_called_once()
            self.assertTrue(all(r[3]['status'] == 'passed' for r in completed))
            self.assertEqual(ci.read_json(out / 'critical-judge.json')['last_request']['state'], 'TimeoutError')
            root = suite.aggregate(out, 'worktrees-functions', completed, judgment=result)
            self.assertNotEqual(root['status'], 'passed')
            self.assertEqual(len([c for c in root['coverage'] if c['status'] == 'passed']), 12)
            self.assertIn('Critical product judgment', (out / 'ui-agent-report.md').read_text())

    def test_missing_evidence_cannot_spend_a_model_request_or_hide_its_blocker(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            completed = runs(out)
            (completed[0][2] / 'ui-agent-transcript.json').unlink()
            factory = mock.Mock(side_effect=AssertionError('NO MODEL'))
            result = judge.run(out, completed, ['fixture'], mock.Mock(), Path(__file__).resolve().parents[1], model_factory=factory)
            self.assertEqual(result['status'], 'unavailable')
            self.assertIn('Evidence preparation', result['reason'])
            factory.assert_not_called()

    def test_preparing_and_inflight_judgments_are_partial_checkpoints_not_final_results(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            for status in ('pending', 'preparing', 'in_progress'):
                result = suite.aggregate(out, 'worktrees-functions', runs(out), judgment={'status': status})
                self.assertTrue(result['partial'])
                self.assertFalse(result['finished'])
                self.assertEqual(result['status'], 'incomplete')

    def test_a_core_green_without_a_judge_is_never_an_overall_green(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            completed = runs(out)
            for status in ('pending', 'in_progress', 'unavailable', 'uncalibrated', 'unverified', 'not_run', 'rejected'):
                result = suite.aggregate(out, 'worktrees-functions', completed, judgment={'status': status})
                self.assertNotEqual(result['status'], 'passed', status)
            result = suite.aggregate(out, 'worktrees-functions', completed, judgment={'status': 'accepted_scope'})
            self.assertEqual(result['status'], 'passed')
            completed[0][3]['status'] = 'blocked'
            completed[0][3]['coverage'][0]['status'] = 'blocked'
            self.assertNotEqual(suite.aggregate(out, 'worktrees-functions', completed, judgment={'status': 'accepted_scope'})['status'], 'passed')

    def test_invalid_response_is_not_repaired_through_another_paid_request(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            model = mock.Mock(usage={}, last_request={})
            model.turn.return_value = {'parts': [{'text': 'not valid JSON'}]}
            result = judge.run(out, runs(out), ['fixture'], mock.Mock(), Path(__file__).resolve().parents[1],
                               model_factory=mock.Mock(return_value=model))
            self.assertEqual(result['status'], 'unavailable')
            model.turn.assert_called_once()
            self.assertTrue((out / 'judge-response.json').is_file())


class ProviderBudgetTests(TestCase):
    def test_judge_timeout_and_output_budget_apply_without_changing_exploration_defaults(self):
        model = agent.Gemini(['fixture'], request_timeout=30, max_output_tokens=4096)
        payload = {'candidates': [{'content': {'role': 'model', 'parts': [{'text': '{}'}]}}]}
        transport = mock.MagicMock()
        transport.__enter__.return_value.read.return_value = json.dumps(payload).encode()
        with mock.patch.object(agent.urllib.request, 'urlopen', return_value=transport) as send:
            model.turn([], 'public test instructions', [])
        self.assertEqual(send.call_args.kwargs['timeout'], 30)
        body = json.loads(send.call_args.args[0].data)
        self.assertEqual(body['generationConfig']['maxOutputTokens'], 4096)
        self.assertEqual(agent.Gemini(['fixture'])._remaining(), 300)
        model.deadline = time.monotonic() + 7
        self.assertLessEqual(model._remaining(), 7)

    def test_no_zero_negative_or_excessive_request_budget(self):
        for options in ({'request_timeout': 0}, {'request_timeout': 301}, {'max_output_tokens': 0}, {'max_output_tokens': 16385}):
            with self.subTest(options=options), self.assertRaises(ValueError):
                agent.Gemini(['fixture'], **options)


class WorkerIsolationTests(TestCase):
    def test_stuck_provider_worker_is_stopped_with_evidence_retained_and_no_retry(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            saved = runs(out)
            with mock.patch.object(judge.subprocess, 'run', side_effect=subprocess.TimeoutExpired('judge', 3)) as start:
                result = judge.execute(out, saved, mock.Mock(), Path('.'), budget_seconds=3)
            self.assertEqual(result['status'], 'unavailable')
            self.assertEqual(start.call_args.kwargs['timeout'], 3)
            self.assertNotIn('fixture-key', str(start.call_args))
            start.assert_called_once()
            self.assertTrue(all((r[2] / 'ui-agent-transcript.json').is_file() for r in saved))

    def test_successful_worker_result_is_read_without_repeating_the_model_call(self):
        with tempfile.TemporaryDirectory() as directory:
            out = Path(directory)
            saved = runs(out)
            def finished(*args, **kwargs):
                ci.write_json(out / 'critical-judge.json', {'status': 'accepted_scope'})
                return mock.Mock(returncode=0)
            with mock.patch.object(judge.subprocess, 'run', side_effect=finished) as start:
                self.assertEqual(judge.execute(out, saved, mock.Mock(), Path('.'))['status'], 'accepted_scope')
            start.assert_called_once()

    def test_core_failure_never_starts_a_judge_worker(self):
        with tempfile.TemporaryDirectory() as directory:
            with mock.patch.object(judge.subprocess, 'run', side_effect=AssertionError('NO PROCESS')) as start:
                result = judge.execute(Path(directory), [], mock.Mock(), Path('.'))
            self.assertEqual(result['status'], 'not_run')
            start.assert_not_called()
