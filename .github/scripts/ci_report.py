#!/usr/bin/env python3
# Added in the luisaugustogodoy/AndrOBD fork of AndrOBD.
#
# Condenses a Gradle build log to the lines that matter.
#   ci_report.py text      print the condensed report
#   ci_report.py annotate  print it as a GitHub error annotation
import re
import sys

LOG = 'build.log'
KEY = re.compile(r'error:|FAILED|What went wrong|Lint found|First failure|Execution failed|AAPT|'
                 r'Caused by|\.java:\d+|\.xml:\d+|Error:|Could not|Exception|BUILD')
# JDK internal frames: a recursion prints them thousands of times and hides the actual error
NOISE = re.compile(r'^at (java\.base/|jdk\.|java\.util\.logging|sun\.)')


def condensed(limit=300):
    try:
        lines = open(LOG, errors='replace').read().splitlines()
    except OSError as ex:
        return 'no build log: %s' % ex
    keep = set()
    for i, line in enumerate(lines):
        if KEY.search(line):
            if 'What went wrong' in line:
                span = 4
            elif 'error:' in line:
                span = 3
            elif 'Could not' in line:
                span = 6
            else:
                span = 1
            keep.update(range(i, min(i + span, len(lines))))
    picked = [lines[i].strip() for i in sorted(keep)]
    picked = [line for line in picked if line and not NOISE.search(line)]
    picked = list(dict.fromkeys(picked))
    return '\n'.join(picked[:limit]) or '\n'.join(lines[-60:])


if __name__ == '__main__':
    mode = sys.argv[1] if len(sys.argv) > 1 else 'text'
    text = condensed()
    if mode == 'annotate':
        text = text.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
        print('::error title=Gradle build failed::' + text[:30000])
    else:
        print(text)
