#!/usr/bin/env python3
"""Why the app stood still ("Application Not Responding"), from the trace Android wrote. Nobody can fetch that file from CI.

    adb shell 'cat "$(ls -t /data/anr/anr_* | head -1)"' | frozen.py io.github.wi_wissen.goldfish

Prints the main thread, whoever holds a lock it waits for, and every other thread that is in the app's own code.
"""
import re
import sys

MOST_LINES, MOST_FRAMES = 140, 18


def threads(trace, app):
    """Thread number to its lines, of the first process of [app] in the trace."""
    part = re.search(rf"^----- pid \d+ at .*?-----\s*Cmd line: {re.escape(app)}\s*$(.*?)(?=^----- (?:end|pid) )", trace, re.M | re.S)
    found = {}
    for block in re.split(r"\n\s*\n", part.group(1) if part else ""):
        head = re.search(r'^"[^\n]*\btid=(\d+)\b[^\n]*$', block, re.M)
        if head:
            found[int(head.group(1))] = block[head.start():].splitlines()
    return found


def interesting(found, app):
    main = next((tid for tid, lines in found.items() if lines[0].startswith('"main"')), None)
    order = [] if main is None else [main]
    for tid in order:  # grows while it is read: a holder may wait for a lock itself
        held_by = re.findall(r"held by thread (\d+)", "\n".join(found[tid]))
        order += [int(it) for it in held_by if int(it) in found and int(it) not in order]
    package = app.rsplit(".", 1)[0]
    return order + [tid for tid, lines in found.items() if tid not in order and any(f"at {package}" in line for line in lines)]


def report(trace, app):
    found = threads(trace, app)
    if not found:
        return ["no trace of this app"]
    lines = []
    for tid in interesting(found, app):
        frames = [line for line in found[tid][1:] if not line.lstrip().startswith("|")]
        lines += [found[tid][0], *frames[:MOST_FRAMES]]
    return lines[:MOST_LINES]


if __name__ == "__main__":
    print("\n".join(report(sys.stdin.read().replace("\r", ""), sys.argv[1])))
