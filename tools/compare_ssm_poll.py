#!/usr/bin/env python3
"""Summarize or compare SubiDash 0.70 and 0.71 'ssm poll' windows without printing raw log lines."""

from __future__ import annotations

import argparse
import re
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable


SENSORS = ("rpm", "speed", "throttle", "pedal", "maf", "boost", "p23", "coolant", "atf")
EVENTS = ("noReply", "timeout", "discarded", "refused", "restarts", "atfOver5s")
SESSION_EVENTS = ("drops", "diagPauses", "stops", "recovered")
MARKER = re.compile(r"(?<!\S)ssm poll\b")
# Match the entire PollStats.report payload. Never copy a trace prefix or an unknown field.
PAYLOAD = re.compile(
    r"(?P<mode>STREAM|PLAIN|ROTATING) plan=(?P<plan>[0-9a-f]{1,8}/[0-9a-f]{1,8})"
    + "".join(rf" {name}=(?P<{name}>[0-9]{{1,19}})" for name in ("ms", "frames", *EVENTS))
    + "(?:" + "".join(rf" {name}=(?P<{name}>[0-9]{{1,19}})" for name in SESSION_EVENTS) + ")?"
    + r" n/Hz/p95ms"
    + "".join(rf" {s}=(?P<{s}>[0-9]{{1,10}})/(?:-|[0-9]+\.[0-9]{{2}})/(?P<{s}_gap>-|~?[0-9]{{1,10}})"
              for s in SENSORS)
)


@dataclass
class Window:
    ms: int
    counts: dict[str, int]
    p95: dict[str, str]


def read_windows(lines: Iterable[str]) -> dict[tuple[str, str, str], list[Window]]:
    groups = defaultdict(list)
    for number, line in enumerate(lines, 1):
        marker = MARKER.search(line)
        if not marker:
            continue
        match = PAYLOAD.fullmatch(line[marker.end():].strip())
        if not match:
            raise ValueError(f"incomplete or unsupported ssm poll record at line {number}")
        ms = int(match["ms"])
        length = "full" if ms >= 60_000 else "short" if ms else "zero"
        counts = {k: int(match[k]) for k in ("frames", *EVENTS, *SENSORS)}
        if match["drops"] is not None:
            counts.update({k: int(match[k]) for k in SESSION_EVENTS})
        gaps = {s: match[s + "_gap"] for s in SENSORS}
        groups[match["mode"], match["plan"], length].append(Window(ms, counts, gaps))
    if not groups:
        raise ValueError("no ssm poll records")
    return dict(groups)


def gap_range(windows: list[Window], sensor: str) -> str:
    """Range of window p95s, never a pooled percentile. Gaps may cross a minute boundary."""
    gaps = [w.p95[sensor] for w in windows if w.p95[sensor] != "-"]
    if not gaps:
        return "-"
    values = [int(g.lstrip("~")) for g in gaps]
    lo, hi = min(values), max(values)
    span = str(lo) if lo == hi else f"{lo}..{hi}"
    if any(g.startswith("~") for g in gaps):
        span = "~" + span
    if len(gaps) < len(windows):
        span += f" ({len(gaps)}/{len(windows)})"
    return span


def table(groups: dict[str, list[Window]], events: bool) -> str:
    unit, scale = ("/min", 60_000) if events else ("Hz", 1000)
    header = ["event" if events else "signal"]
    for label in groups:
        header.extend([f"{label} n", f"{label} {unit}"])
        if not events:
            header.append(f"{label} p95ms")
    if len(groups) == 2:
        header.append(f"B-A {unit}")
    rows = [header]
    metrics = EVENTS + SESSION_EVENTS if events else ("frames", *SENSORS)
    for key in metrics:
        row = [key]
        rates = []
        for windows in groups.values():
            # A missing field in even one legacy window makes the group total unknown.
            if key in SESSION_EVENTS and any(key not in w.counts for w in windows):
                row.extend(["-", "-"])
                continue
            # Logged Hz is rounded, and a window can last longer than one minute.
            ms = sum(w.ms for w in windows)
            count = sum(w.counts[key] for w in windows)
            row.append(str(count))
            if ms:
                rate = count * scale / ms
                rates.append(rate)
                row.append(f"{rate:.3f}")
            else:
                row.append("-")
            if not events:
                row.append("-" if key == "frames" else gap_range(windows, key))
        if len(groups) == 2:
            row.append(f"{rates[1] - rates[0]:+.3f}" if len(rates) == 2 else "-")
        rows.append(row)

    widths = [max(map(len, column)) for column in zip(*rows)]
    output = []
    for row in rows:
        fields = [row[0].ljust(widths[0])]
        fields.extend(v.rjust(w) for v, w in zip(row[1:], widths[1:]))
        output.append("  ".join(fields))
    return "\n".join(output)


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Compare ssm poll windows from the same vehicle, adapter and transmission settings."
    )
    parser.add_argument("A", type=Path, help="baseline UTF-8 log")
    parser.add_argument("B", type=Path, nargs="?", help="optional second UTF-8 log")
    args = parser.parse_args()
    logs = {}
    for label, path in (("A", args.A), ("B", args.B)):
        if path is None:
            continue
        try:
            with path.open(encoding="utf-8-sig") as lines:
                logs[label] = read_windows(lines)
        except (OSError, UnicodeError):
            parser.error(f"{label}: cannot read UTF-8 log")
        except ValueError as error:
            parser.error(f"{label}: {error}")

    print("full >= 60000 ms | 0 < short < 60000 ms | zero = no rates")
    print("p95ms = range of window p95s | ~ includes bounded data | (k/n) windows with p95 | - unavailable")
    if args.B and logs["A"].keys().isdisjoint(logs["B"]):
        print("No matching mode, plan and duration class. Showing separate summaries.")
    for key in sorted(set().union(*logs.values())):
        mode, plan, length = key
        groups = {label: log[key] for label, log in logs.items() if key in log}
        print(f"\n{mode} plan={plan} {length}")
        if len(groups) < len(logs):
            print(f"{next(iter(groups))} only")
        for label, windows in groups.items():
            durations = [w.ms for w in windows]
            print(f"{label}: {len(windows)} window(s), {sum(durations)} ms "
                  f"({min(durations)}..{max(durations)} ms)")
        print(table(groups, events=False))
        print(table(groups, events=True))


if __name__ == "__main__":
    main()
