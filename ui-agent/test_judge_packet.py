"""Actual Agent-saved transcript/PNG extraction, with real temporary Git and a simulated UI only."""
import base64
import json
from pathlib import Path
from unittest import TestCase, mock

import agent
import ci
import critical_judge as judge
import judge_wire
from functional import REQUIREMENTS
import test_functional_driver as driver_tests
from test_functional import GitFixture

ROOT = Path(__file__).resolve().parents[1]


class PacketTests(GitFixture, TestCase):
    def setUp(self):
        super().setUp()
        self.bundle = self.base / 'saved-bundle'
        self.review = self.bundle / 'projects/local/review'
        with mock.patch('builtins.print'):
            self.result, self.transcript, _, _ = driver_tests.DriverTests.run_case(self, out=self.review)
        self.assertEqual(self.result['status'], 'passed')
        self.runs = [('local', 'review', self.review, self.result)]

    def build(self):
        with mock.patch.object(agent.urllib.request, 'urlopen', side_effect=AssertionError('NO NETWORK')):
            return judge.make_packet(self.bundle, self.runs, ROOT)

    def save_transcript(self):
        ci.write_json(self.review / 'ui-agent-transcript.json', self.transcript)

    def test_saved_transactions_replay_all_six_contracts_with_raw_before_action_after_and_pngs(self):
        packet, expected = self.build()
        case = packet['cases'][0]
        records = {r['id']: r for r in case['records']}
        self.assertEqual({t['id'] for t in case['transactions']}, set(REQUIREMENTS))
        for transaction in case['transactions']:
            self.assertTrue({'ui', 'action', 'git'} <= {records[r]['domain'] for r in transaction['records']})
        actions = [r for r in case['records'] if r['domain'] == 'action' and r['observation']['action'] == 'tap']
        self.assertTrue(actions)
        for action in actions:
            self.assertEqual(records[action['observation']['before_ui']]['domain'], 'ui')
            self.assertEqual(records[action['observation']['after_ui']]['domain'], 'ui')
        serialized = json.dumps(packet)
        self.assertIn(self.latest, serialized)
        self.assertIn(self.older, serialized)
        self.assertIn('worktree_force_cancel', serialized)
        self.assertIn('source_history', serialized)
        self.assertNotIn('verified_checks', serialized, 'independent replay must not send pass conclusions as runtime facts')
        self.assertNotIn('functional_evidence', serialized)
        self.assertNotIn('expected_verdict', serialized)
        self.assertEqual(len(expected), 8)
        self.assertEqual(len(packet['visual_evidence']), 3)
        parts = judge.request_parts(self.bundle, packet)
        inline = [p['inlineData'] for p in parts if 'inlineData' in p]
        self.assertEqual(len(inline), 3)
        for image in inline:
            self.assertEqual(image['mimeType'], 'image/png')
            self.assertTrue(base64.b64decode(image['data']).startswith(b'\x89PNG\r\n\x1a\n'))
        self.assertLess((self.bundle / 'judge-evidence.json').stat().st_size, judge.MAX_PACKET_BYTES)

    def test_wire_replays_every_original_fact_control_and_transaction_without_loss(self):
        packet, _ = self.build()
        original = (self.bundle / 'judge-evidence.json').read_bytes()
        parts = judge.request_parts(self.bundle, packet)
        restored = judge_wire.expand(json.loads(parts[0]['text']))
        self.assertEqual(restored, packet)
        manifest = ci.read_json(self.bundle / 'judge-request-manifest.json')
        self.assertTrue(manifest['round_trip_verified'])
        self.assertLess(manifest['wire_text_bytes'], manifest['original_minified_bytes'])
        self.assertEqual(len(restored['cases']), 9)
        self.assertEqual(len(restored['cases'][0]['transactions']), 6)
        self.assertEqual(manifest['images'], 3)
        self.assertEqual((self.bundle / 'judge-evidence.json').read_bytes(), original)

    def test_saved_pass_summary_cannot_override_a_tampered_wrong_historical_head(self):
        changed = False
        for entry in self.transcript:
            if entry.get('action') != 'inspect_worktrees' or entry['context']['contract'] != 'historical-source':
                continue
            prefix, _, raw = entry['result']['log'].rpartition('\n')
            state = json.loads(raw)
            for row in state['worktrees']:
                if row['HEAD'] == self.older:
                    row['HEAD'] = self.latest
                    changed = True
            entry['result']['log'] = prefix + '\n' + json.dumps(state)
        self.assertTrue(changed)
        self.save_transcript()
        self.assertEqual(self.result['status'], 'passed', 'tamper the raw evidence, not its claimed summary')
        with self.assertRaisesRegex(ValueError, 'replay'):
            self.build()

    def test_absent_action_target_cannot_be_reconstructed_from_an_optimistic_result_string(self):
        entry = next(e for e in self.transcript if e['action'] == 'tap')
        entry['target']['id'] = 'fabricated-worktree-create'
        self.save_transcript()
        with self.assertRaisesRegex(ValueError, 'target'):
            self.build()

    def test_missing_context_and_empty_transcript_are_reporting_blockers(self):
        original = self.transcript[0].pop('context')
        self.save_transcript()
        with self.assertRaisesRegex(ValueError, 'context'):
            self.build()
        self.transcript[0]['context'] = original
        ci.write_json(self.review / 'ui-agent-transcript.json', [])
        with self.assertRaisesRegex(ValueError, 'transcript'):
            self.build()

    def test_hierarchy_or_text_escape_and_symlinks_are_refused_before_request_assembly(self):
        files = self.transcript[0]['observation']
        external = self.base / 'outside.xml'
        external.write_text((self.review / files['hierarchy']).read_text())
        for key in ('hierarchy', 'screen'):
            original = files[key]
            files[key] = str(external)
            self.save_transcript()
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.build()
            link = self.review / 'evidence/escape.xml'
            if link.is_symlink():
                link.unlink()
            link.symlink_to(external)
            files[key] = 'evidence/escape.xml'
            self.save_transcript()
            with self.subTest(key=key, symlink=True), self.assertRaises(ValueError):
                self.build()
            files[key] = original

    def test_missing_oversized_or_non_png_milestone_is_not_silently_omitted(self):
        packet, _ = self.build()
        image = self.bundle / packet['visual_evidence'][0]['file']
        saved = image.read_bytes()
        for content in (b'not png', b'\x89PNG\r\n\x1a\n' + b'x' * judge.MAX_IMAGE_BYTES, None):
            if content is None:
                image.unlink()
            else:
                image.write_bytes(content)
            with self.subTest(size=None if content is None else len(content)), self.assertRaises(ValueError):
                self.build()
            image.write_bytes(saved)

    def test_packet_input_budget_blocks_instead_of_truncating_contradictory_evidence(self):
        with mock.patch.object(judge, 'MAX_PACKET_BYTES', 100), self.assertRaisesRegex(ValueError, 'no truncation'):
            self.build()
        self.assertFalse((self.bundle / 'judge-evidence.json').exists())

    def test_request_parts_rechecks_references_and_size_even_after_packet_creation(self):
        packet, _ = self.build()
        image = packet['visual_evidence'][0]
        for field, bad in (('file', '../outside.png'), ('record', 'fabricated-record')):
            original = image[field]
            image[field] = bad
            with self.subTest(field=field), self.assertRaises((ValueError, OSError)):
                judge.request_parts(self.bundle, packet)
            image[field] = original
        path = self.bundle / image['file']
        path.write_bytes(b'x' * (judge.MAX_IMAGE_BYTES + 1))
        with self.assertRaises(ValueError):
            judge.request_parts(self.bundle, packet)
