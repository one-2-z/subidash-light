"""Synthetic examples for the offline SSM comparison tool. No vehicle logs required."""

import subprocess
import sys
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from compare_ssm_poll import gap_range, read_windows


FULL = (
    "ssm poll STREAM plan=abc123/1 ms=60000 frames=600 noReply=0 timeout=2 "
    "discarded=3 refused=1 restarts=12 atfOver5s=1 n/Hz/p95ms "
    "rpm=600/10.00/110 speed=0/0.00/- throttle=0/0.00/- pedal=0/0.00/- "
    "maf=0/0.00/- boost=0/0.00/- p23=0/0.00/- coolant=10/0.17/6000 atf=12/0.20/5001"
)
SILENT = (
    "ssm poll STREAM plan=abc123/1 ms=90000 frames=0 noReply=0 timeout=60 "
    "discarded=0 refused=0 restarts=0 atfOver5s=0 n/Hz/p95ms "
    "rpm=0/0.00/- speed=0/0.00/- throttle=0/0.00/- pedal=0/0.00/- "
    "maf=0/0.00/- boost=0/0.00/- p23=0/0.00/- coolant=0/0.00/- atf=0/0.00/-"
)


def run_tool(*texts):
    with TemporaryDirectory() as directory:
        paths = []
        for i, text in enumerate(texts):
            path = Path(directory) / f"capture-{i}.txt"
            path.write_text(text, encoding="utf-8-sig")
            paths.append(path)
        script = Path(__file__).with_name("compare_ssm_poll.py")
        return subprocess.run([sys.executable, "-B", script, *paths], capture_output=True, text=True)


def row(report, label):
    return next(line.split() for line in report.splitlines() if line.startswith(label + " "))


class ComparePollTest(unittest.TestCase):
    def test_session_events_and_legacy_windows(self):
        current = FULL.replace(" n/Hz", " drops=2 diagPauses=5 stops=1 recovered=1 n/Hz")
        result = run_tool(current, FULL)
        self.assertEqual(0, result.returncode, result.stderr)
        for event, total in (("drops", 2), ("diagPauses", 5), ("stops", 1), ("recovered", 1)):
            self.assertEqual([str(total), f"{total:.3f}", "-", "-", "-"], row(result.stdout, event)[1:])
        mixed = run_tool(current + "\n" + FULL)
        self.assertEqual(["drops", "-", "-"], row(mixed.stdout, "drops"))
        self.assertEqual(["timeout", "4", "2.000"], row(mixed.stdout, "timeout"))

    def test_modes_both_plan_hashes_and_duration_classes_are_independent(self):
        records = [FULL, FULL.replace("STREAM", "PLAIN"), FULL.replace("STREAM", "ROTATING"),
                   FULL.replace("abc123", "1"), FULL.replace("/1 ", "/b "),
                   FULL.replace("ms=60000", "ms=59999")]
        groups = read_windows(records)
        self.assertEqual(6, len(groups))
        self.assertIn(("STREAM", "abc123/1", "short"), groups)
        self.assertIn(("STREAM", "abc123/1", "full"), groups)

    def test_real_duration_includes_silence_and_ignores_rounded_hz(self):
        result = run_tool(FULL + "\n" + SILENT, FULL)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("150000 ms (60000..90000 ms)", result.stdout)
        self.assertEqual(["frames", "600", "4.000", "-", "600", "10.000", "-", "+6.000"],
                         row(result.stdout, "frames"))
        self.assertEqual(["coolant", "10", "0.067", "6000", "(1/2)", "10", "0.167", "6000", "+0.100"],
                         row(result.stdout, "coolant"))
        self.assertEqual(["atf", "12", "0.080", "5001", "(1/2)", "12", "0.200", "5001", "+0.120"],
                         row(result.stdout, "atf"))

    def test_separate_counts_and_events_per_minute(self):
        result = run_tool(FULL + "\n" + SILENT, FULL)
        self.assertEqual(0, result.returncode, result.stderr)
        for event, total in (("noReply", 0), ("timeout", 62), ("discarded", 3),
                             ("refused", 1), ("restarts", 12), ("atfOver5s", 1)):
            self.assertEqual([str(total), f"{total / 2.5:.3f}"], row(result.stdout, event)[1:3])
        self.assertEqual("-22.800", row(result.stdout, "timeout")[-1])

    def test_p95_range_keeps_bounded_flag_and_missing_windows(self):
        fast = FULL.replace("frames=600", "frames=3000").replace("600/10.00/110", "3000/50.00/~25")
        one = SILENT.replace("atf=0/0.00/-", "atf=1/0.01/5000")
        windows = next(iter(read_windows([FULL, fast, one]).values()))
        self.assertEqual("~25..110 (2/3)", gap_range(windows, "rpm"))
        self.assertEqual("5000..5001", gap_range(windows, "atf"))
        self.assertEqual("-", gap_range(windows, "speed"))

    def test_zero_duration_keeps_counts_without_fabricating_rates(self):
        zero = SILENT.replace("ms=90000", "ms=0").replace("0.00/", "-/").replace("timeout=60", "timeout=1")
        result = run_tool(zero, zero)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(["timeout", "1", "-", "1", "-", "-"], row(result.stdout, "timeout"))
        self.assertEqual(["atf", "0", "-", "-", "0", "-", "-", "-"], row(result.stdout, "atf"))

    def test_only_matching_groups_get_deltas(self):
        other = FULL.replace("abc123", "de")
        disjoint = run_tool(FULL, other)
        self.assertEqual(0, disjoint.returncode, disjoint.stderr)
        self.assertIn("No matching", disjoint.stdout)
        self.assertNotIn("B-A", disjoint.stdout)
        mixed = run_tool(FULL, FULL + "\n" + other)
        self.assertEqual(0, mixed.returncode, mixed.stderr)
        self.assertEqual(1, mixed.stdout.count("B-A Hz"))
        self.assertIn("B only", mixed.stdout)

    def test_single_utf8_log_skips_unrelated_text_and_strips_timestamps(self):
        result = run_tool("отчёт\nunrelated\n12:34:56.789 " + FULL)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertNotIn("unrelated", result.stdout)
        self.assertNotIn("12:34", result.stdout)
        self.assertNotIn("B-A", result.stdout)
        self.assertIn("abc123/1", result.stdout)

    def test_no_records_and_malformed_records_fail_without_echoing_input(self):
        for text in ("unrelated", FULL[:-5], FULL.replace("ms=60000", "ms=-1"), FULL + " unexpected"):
            with self.subTest(text=text[-10:]):
                result = run_tool(FULL, "do-not-echo\n" + text)
                self.assertEqual(2, result.returncode)
                self.assertEqual("", result.stdout)
                self.assertIn("B:", result.stderr)
                self.assertNotIn("do-not-echo", result.stderr)
                self.assertNotIn("unexpected", result.stderr)
                if text != "unrelated":
                    self.assertIn("line 2", result.stderr)


if __name__ == "__main__":
    unittest.main()
