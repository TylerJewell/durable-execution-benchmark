"""Tests of what the report says about a cell. Run: py -3 -m unittest discover bench"""
import sys, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from report import outcome, status, wins


def row(rate, verdict, run="ramp"):
    return {"run": run, "rate": rate, "verdict": verdict}


class OutcomeTest(unittest.TestCase):
    def test_highest_passing_rate_and_its_second_run(self):
        o = outcome([row(10, "pass"), row(25, "pass"), row(50, "fail"), row(25, "pass", "confirm")])
        self.assertEqual((o["best"]["rate"], o["stopped"]["rate"], status(o)), (25, 50, "confirmed"))

    def test_second_run_that_fails_is_reported(self):
        self.assertEqual(status(outcome([row(10, "pass"), row(25, "fail"), row(10, "fail", "confirm")])), "second run: fail")

    def test_lowest_rate_failed(self):
        self.assertEqual(status(outcome([row(10, "wrong")])), "wrong at the lowest rate, 10/s")

    def test_wins_leave_out_the_grouped_form_and_cells_without_a_partner(self):
        fast, slow = outcome([row(50, "pass")]), outcome([row(10, "pass")])
        cells = {("w1a", "akka", "disk"): fast, ("w1a", "restate", "disk"): slow, ("w3a-in-step", "akka", "disk"): fast,
                 ("w4", "akka", "disk"): fast}
        self.assertIn("of 1 workloads, Akka passed a higher rate on 1, Restate on 0", wins(cells, "disk"))


if __name__ == "__main__":
    unittest.main()
