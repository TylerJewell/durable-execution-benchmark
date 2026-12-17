"""Tests of the rules that decide a verdict. Run: py -3 -m unittest discover bench"""
import json, sys, tempfile, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from compare import Cell, steps_match, verdict


def phase(**changes):
    return {"scheduled": 1000, "ok": 1000, "failed": 0, "dropped": 0, "latency": {"p99_ms": 20}, "send_lag": {"p99_ms": 1}} | changes


class VerdictTest(unittest.TestCase):
    def test_pass(self):
        self.assertEqual(verdict(phase(), True), "pass")

    def test_fail(self):
        for broken in ({"failed": 1}, {"dropped": 1}, {"ok": 989}, {"latency": {"p99_ms": 1001}}, {"ok": 0, "latency": None}):
            self.assertEqual(verdict(phase(**broken), True), "fail", broken)

    def test_wrong_even_when_fast(self):
        self.assertEqual(verdict(phase(), False), "wrong")

    def test_late_load_generator_can_not_pass(self):
        self.assertEqual(verdict(phase(send_lag={"p99_ms": 101}), True), "invalid")

    def test_load_generator_without_a_result_is_not_a_failure_of_the_system(self):
        self.assertEqual(verdict(None, None), "invalid")


class StepsTest(unittest.TestCase):
    summary = {"unfinished": 0, "phases": [{"ok": 50, "failed": 0}, {"ok": 100, "failed": 0}]}

    def test_every_phase_counts(self):
        self.assertTrue(steps_match(3, self.summary, 450))

    def test_lost_or_repeated_step(self):
        self.assertFalse(steps_match(3, self.summary, 449))
        self.assertFalse(steps_match(3, self.summary, 451))

    def test_failed_and_unfinished_requests_may_have_run_some_steps(self):
        summary = {"unfinished": 1, "phases": [{"ok": 100, "failed": 1}]}
        self.assertTrue(steps_match(3, summary, 306))
        self.assertFalse(steps_match(3, summary, 307))


class RowsTest(unittest.TestCase):
    def test_a_new_run_replaces_only_its_own_rows(self):
        with tempfile.TemporaryDirectory() as folder:
            results = Path(folder) / "results.jsonl"
            rows = [{"workload": w, "cell": c} for w in ("w1a", "w1b") for c in ("akka-memory", "akka-disk")]
            results.write_text("".join(json.dumps(r) + "\n" for r in rows))
            Cell(None, Path(folder), "w1a", "akka-disk").forget_earlier_rows()
            self.assertEqual([json.loads(r) for r in results.read_text().splitlines()], [rows[0], rows[2], rows[3]])


if __name__ == "__main__":
    unittest.main()
