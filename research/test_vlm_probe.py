"""Run with python -m unittest discover -s research -p test_vlm_probe.py."""
import unittest

if __package__:
    from .vlm_probe import evaluate, summarize, verify_total
else:
    from vlm_probe import evaluate, summarize, verify_total


class TotalGuardTest(unittest.TestCase):
    def test_tax_only_regression_and_both_positive_controls(self):
        rows = [
            evaluate(None, "8.00", "INVOICE 723\nSubtotal 80.00\nTax 8.00"),
            evaluate("138.00", "138.00", "Tax 18.00\nTOTAL 138.00"),
            evaluate("56.70", "56.70", "Subtotal 54.00\nGrand Total: 56.70"),
        ]
        self.assertIsNone(rows[0]["guarded"])
        self.assertEqual(rows[0]["status"], "REQUIRES_REVIEW")
        metrics = summarize(rows)
        self.assertEqual(metrics["raw_exact"], 2)
        self.assertEqual(metrics["guarded_exact"], 3)
        self.assertEqual(metrics["raw_false_answers"], 1)
        self.assertEqual(metrics["guarded_false_answers"], 0)

    def test_conflicts_duplicates_and_cropped_labels(self):
        self.assertEqual(verify_total("1.00", "TOTAL 1.00\nTotal 2.00"), (None, "CONFLICT"))
        self.assertEqual(verify_total("1.00", "TOTAL 1.00\nTotal 1.00"), ("1.00", "FOUND"))
        for text in ("", "TOTAL 1.00\nTOTAL ?", "SUBTOTAL 1.00", "TOTAL 1.00 Tax 1.00",
                     "TOTAL 1.00\n" + "x" * 2048, "TOTAL 1.00\n" * 25, "TOTAL 2.00"):
            self.assertIsNone(verify_total("1.00", text)[0])

    def test_abstention_and_correlated_errors_are_visible(self):
        self.assertEqual(verify_total("NONE", "Tax 8.00"), (None, "NOT_FOUND"))
        rows = [evaluate("1.00", "NONE", "TOTAL 1.00"), evaluate(None, "8.00", "TOTAL 8.00")]
        metrics = summarize(rows)
        self.assertEqual(metrics["guarded_missed_present"], 1)
        self.assertEqual(metrics["guarded_false_answers"], 1)
        self.assertEqual(metrics["guarded_exact"], 0)
