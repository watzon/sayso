#!/usr/bin/env python3
"""Summarize local Sayso v1 typing logs. Reports contain typed words."""

import argparse
from collections import Counter, defaultdict
import gzip
import json
import math
from statistics import mean
import zlib


def read_sessions(paths):
    sessions = defaultdict(dict)
    for path in paths:
        opener = gzip.open if path.endswith('.gz') else open
        with opener(path, 'rb') as stream:
            for number, line in enumerate(stream, 1):
                if not line.strip():
                    continue
                try:
                    event = json.loads(line.decode('utf-8'))
                    if not isinstance(event, dict) or type(event.get('v')) is not int or event['v'] != 1:
                        raise ValueError
                    session, seq = event['sessionId'], event['seq']
                    if not isinstance(session, str) or not session or type(seq) is not int:
                        raise ValueError
                    if not isinstance(event['type'], str):
                        raise ValueError
                    if seq in sessions[session] and sessions[session][seq] != event:
                        raise ValueError
                    sessions[session][seq] = event
                except (ValueError, KeyError, RecursionError):
                    raise ValueError(f'{path}:{number}: invalid or conflicting v1 event') from None
    return sessions


def frequencies(counts, fields):
    return [dict(zip(fields, values), count=count) for values, count in counts.most_common()]


def offsets(taps):
    pairs = [(tap.get('dxDp'), tap.get('dyDp')) for tap in taps]
    pairs = [(x, y) for x, y in pairs if all(type(n) in (int, float) and math.isfinite(n)
                                             for n in (x, y))]
    return dict(count=len(taps), samples=len(pairs),
                meanDxDp=mean(x for x, y in pairs) if pairs else None,
                meanDyDp=mean(y for x, y in pairs) if pairs else None)


def analyze(sessions):
    taps = swipes = commits = backspaces = 0
    corrections = {'autocorrections': Counter(), 'swipes': Counter()}
    suggestions = Counter()
    touches = defaultdict(lambda: {'backspaced': [], 'clean': []})
    for session in sessions.values():
        pending = None
        for seq in sorted(session):
            event = session[seq]
            action = event['type']
            # The keyboard can log the delete key itself before the backspace event.
            if action == 'tap' and event.get('isText') is False:
                continue
            if pending is not None and action in ('tap', 'swipe', 'commit', 'suggestion_accept', 'backspace'):
                group = 'backspaced' if action == 'backspace' else 'clean'
                touches[pending['key']][group].append(pending)
                pending = None
            if action == 'tap':
                if event.get('isText') is not True or not isinstance(event.get('key'), str):
                    raise ValueError('invalid text tap')
                taps += 1
                pending = event
            elif action == 'swipe':
                swipes += 1
            elif action == 'backspace':
                backspaces += 1
            elif action in ('commit', 'suggestion_accept'):
                commits += 1
                rank = event.get('chosenRank')
                if type(rank) is int and rank > 1 and isinstance(event.get('committed'), str):
                    suggestions[event['committed'], rank] += 1
            elif action == 'correction_resolved':
                kind = event.get('originalKind')
                if kind not in ('auto_correct', 'swipe_commit', 'swipe_alt_tap'):
                    continue
                raw = event.get('originalRaw') or ''
                original, final = event.get('originalCommitted'), event.get('finalWord')
                if not all(isinstance(word, str) for word in (raw, original, final)):
                    raise ValueError('invalid resolved correction')
                if original != final:
                    group = 'autocorrections' if kind == 'auto_correct' else 'swipes'
                    corrections[group][raw, original, final] += 1
        if pending is not None:
            touches[pending['key']]['clean'].append(pending)

    keys = sorted(touches, key=lambda k: (-len(touches[k]['backspaced']), k))
    return {
        'totals': dict(sessions=len(sessions), taps=taps, swipes=swipes, commits=commits,
                       backspaces=backspaces, backspaceRate=backspaces / (taps + swipes) if taps + swipes else 0),
        'reverted': {name: frequencies(counts, ('originalRaw', 'originalCommitted', 'finalWord'))
                     for name, counts in corrections.items()},
        'keys': [dict(key=k, backspaced=offsets(touches[k]['backspaced']),
                      clean=offsets(touches[k]['clean'])) for k in keys],
        'suggestions': frequencies(suggestions, ('committed', 'chosenRank')),
    }


def describe(group):
    if not group['samples']:
        return f"{group['count']} (n/a)"
    return f"{group['count']} ({group['meanDxDp']:+.2f}, {group['meanDyDp']:+.2f})"


def report(result):
    print('{sessions} sessions, {taps} text taps, {swipes} swipes, {commits} commits, '
          '{backspaces} backspaces ({backspaceRate:.1%} per text tap or swipe)'.format(**result['totals']))
    for name, rows in result['reverted'].items():
        print(f'Reverted {name} (raw -> committed -> final):')
        for row in rows[:10]:
            print('  {count}x {originalRaw!r} -> {originalCommitted!r} -> {finalWord!r}'.format(**row))
    print('Most backspaced keys: backspaced vs clean (mean dxDp, dyDp)')
    for row in result['keys'][:10]:
        print(f"  {row['key']!r}: {describe(row['backspaced'])} vs {describe(row['clean'])}")
    print('Accepted suggestions below first place:')
    for row in result['suggestions'][:10]:
        print('  {count}x {committed!r} (rank {chosenRank})'.format(**row))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('logs', nargs='+', help='JSONL or JSONL.gz files')
    parser.add_argument('--json', action='store_true', help='include all rows as JSON instead of the top ten')
    args = parser.parse_args()
    try:
        result = analyze(read_sessions(args.logs))
    except (OSError, EOFError, zlib.error):
        parser.error('cannot read typing log; check file and gzip format')
    except (ValueError, OverflowError) as error:
        parser.error(str(error))
    if args.json:
        print(json.dumps(result, allow_nan=False))
    else:
        report(result)


if __name__ == '__main__':
    main()
