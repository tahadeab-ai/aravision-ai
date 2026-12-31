import unittest

from retrieval_calibration import anchors, evaluate, fixture, run


class CalibrationTest(unittest.TestCase):
    def test_disjoint_identifiers_and_counts(self):
        validation, _ = fixture("validation")
        test, questions = fixture("test")
        self.assertEqual((len(test), len(questions)), (500, 700))
        self.assertEqual(sum(bool(g["relevant"]) for _, g in questions), 500)
        def codes(docs):
            return {a for doc in docs for a in anchors(doc) if a.startswith("inv-")}
        self.assertFalse(codes(validation) & codes(test))
        self.assertEqual(anchors("INV-١٢٣٤٥ ٢٠٢٤-٠٢-٠٣"), {"inv-12345", "2024-02-03"})

    def test_gate_rejects_ambiguous_weak_and_low_margin(self):
        rows = [({"relevant": []}, {"dense": ([0], *signals)}) for signals in
                [(False, .9, .5), (True, .2, .5), (True, .9, .01)]]
        rows.append(({"relevant": [0]}, {"dense": ([0], True, .9, .2)}))
        result = evaluate(rows, "dense", (.5, .1))
        self.assertEqual(result["negative_rejection_rate"], 1)
        self.assertEqual(result["recall_at_1"], 1)

    def test_identifier_gate(self):
        result = run()["bm25"]
        self.assertLess(result["raw"]["negative_rejection_rate"], result["gated"]["negative_rejection_rate"])
        self.assertEqual(result["raw"]["recall_at_1"], result["gated"]["recall_at_1"])
