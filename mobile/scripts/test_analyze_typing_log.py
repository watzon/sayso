import gzip
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).with_name('analyze-typing-log.py')


def event(seq, action, session='a', **fields):
    return dict(v=1, sessionId=session, seq=seq, type=action, **fields)


class AnalyzerTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.log = Path(directory.name) / 'typing.jsonl'
        self.archive = self.log.with_suffix('.jsonl.gz')

    def cli(self, *args):
        return subprocess.run([sys.executable, SCRIPT, *args], capture_output=True, text=True)

    def analyze(self, rows, archived=()):
        self.log.write_text(''.join(json.dumps(row) + '\n' for row in rows), encoding='utf-8')
        with gzip.open(self.archive, 'wt', encoding='utf-8') as stream:
            for row in archived:
                print(json.dumps(row), file=stream)
        result = self.cli('--json', self.log, self.archive)
        self.assertEqual(result.returncode, 0, result.stderr)
        return json.loads(result.stdout)

    def test_rotated_logs_order_and_session_isolation(self):
        first = event(1, 'tap', key='x', isText=True, dxDp=-1, dyDp=3)
        result = self.analyze([
            event(3, 'backspace'), event(4, 'backspace'),
            event(5, 'tap', key='x', isText=True, dxDp=1, dyDp=-1),
            event(6, 'tap', key='x', isText=True, dxDp=3, dyDp=1),
            event(1, 'tap', 'b', key='a', isText=True, dxDp=0, dyDp=2),
            first,
        ], [first, event(2, 'tap', key='delete', isText=False)])
        self.assertEqual(result['totals'], dict(sessions=2, taps=4, swipes=0, commits=0,
                                                backspaces=2, backspaceRate=0.5))
        x, a = result['keys']
        self.assertEqual(x['key'], 'x')
        self.assertEqual(x['backspaced'], dict(count=1, samples=1, meanDxDp=-1, meanDyDp=3))
        self.assertEqual(x['clean'], dict(count=2, samples=2, meanDxDp=2, meanDyDp=0))
        self.assertEqual(a['backspaced']['count'], 0)

    def test_resolutions_and_lower_rank_acceptance(self):
        def correction(seq, kind, final='ten'):
            return event(seq, 'correction_resolved', originalKind=kind, originalRaw='teh',
                         originalCommitted='the', finalWord=final, backspaceCount=2)

        result = self.analyze([
            event(1, 'swipe'), event(2, 'commit', kind='swipe_commit', chosenRank=1, committed='the'),
            event(3, 'backspace', commitRefSeq=2), correction(4, 'swipe_commit'),
            correction(5, 'swipe_alt_tap'), correction(6, 'auto_correct'),
            correction(7, 'suggestion_tap'), correction(8, 'auto_correct', 'the'),
            event(9, 'suggestion_accept', kind='suggestion_tap', chosenRank=2, committed='ten'),
            event(10, 'commit', kind='swipe_alt_tap', chosenRank=2, committed='ten'),
        ])
        self.assertEqual(result['totals']['swipes'], 1)
        self.assertEqual(result['totals']['commits'], 3)
        words = dict(originalRaw='teh', originalCommitted='the', finalWord='ten')
        self.assertEqual(result['reverted']['swipes'], [dict(words, count=2)])
        self.assertEqual(result['reverted']['autocorrections'], [dict(words, count=1)])
        self.assertEqual(result['suggestions'], [dict(committed='ten', chosenRank=2, count=2)])
        text = self.cli(self.log)
        self.assertEqual(text.returncode, 0, text.stderr)
        self.assertIn("2x 'teh' -> 'the' -> 'ten'", text.stdout)
        self.assertIn("2x 'ten' (rank 2)", text.stdout)

    def test_empty_log_and_missing_offsets(self):
        self.assertEqual(self.analyze([])['totals']['backspaceRate'], 0)
        result = self.analyze([event(1, 'tap', isText=True, key='a'), event(2, 'commit'),
                               event(3, 'backspace', commitRefSeq=2)])
        self.assertEqual(result['keys'][0]['clean'], dict(count=1, samples=0, meanDxDp=None, meanDyDp=None))

    def test_invalid_input_fails_without_echoing_words_or_partial_results(self):
        for line in ['{secret', '[]', json.dumps(dict(event(1, 'tap', key='secret'), v=2)),
                     json.dumps(event(1, 'tap', isText='false', key='secret'))]:
            with self.subTest(line=line):
                self.log.write_text(json.dumps(event(0, 'swipe')) + '\n' + line, encoding='utf-8')
                result = self.cli('--json', self.log)
                self.assertEqual(result.returncode, 2)
                self.assertEqual(result.stdout, '')
                self.assertNotIn('secret', result.stderr)

    def test_bad_gzip(self):
        self.archive.write_bytes(b'secret')
        result = self.cli(self.archive)
        self.assertEqual(result.returncode, 2)
        self.assertNotIn('secret', result.stderr)


if __name__ == '__main__':
    unittest.main()
