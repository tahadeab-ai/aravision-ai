"""Synthetic algebraic checks only. These are not a benchmark corpus."""
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from metrics import distance, extraction, mask_iou, ocr, quad_iou, rag, scan
from scanbench import evaluate, load, validate


class MetricsTest(unittest.TestCase):
    def test_session_and_multisource_leakage(self):
        a = dict(task="scan", source_ids=["a", "b"], session_id="s1", split="train", tags=[], gold={})
        b = dict(a, source_ids=["b"], session_id="s2", split="test")
        with self.assertRaises(ValueError):
            validate({"a": a, "b": b})
        b.update(source_ids=["c"], session_id="s1")
        with self.assertRaises(ValueError):
            validate({"a": a, "b": b})
        b.update(session_id="s3")
        validate({"a": a, "b": b})

    def test_duplicate_and_partial_predictions_fail(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / "rows.jsonl"
            path.write_text('{"id":"x"}\n' * 2, encoding="utf8")
            with self.assertRaises(ValueError):
                load(path)
        with self.assertRaises(ValueError):
            evaluate({"x": {"split": "test"}}, {}, "test")

    def test_geometry(self):
        a = [(0, 0), (.6, 0), (.6, 1), (0, 1)]
        b = [(.4, 0), (1, 0), (1, 1), (.4, 1)]
        self.assertAlmostEqual(quad_iou(a, b), .2)
        self.assertAlmostEqual(quad_iou(a, a), 1)
        self.assertAlmostEqual(mask_iou("110", "011"), 1 / 3)
        with self.assertRaises(ValueError):
            quad_iou(a, list(reversed(b)))
        result = scan([({"positive": True, "quad": a}, {"captured": False}),
                       ({"positive": False}, {"captured": True})])
        self.assertEqual(result["quad_iou"], 0)
        self.assertEqual(result["false_capture_rate"], 1)
        self.assertIsNone(result["corner_error"])

    def test_text_normalization_and_micro_aggregation(self):
        self.assertEqual(distance("abc", "ax"), 2)
        result = ocr([({"language": "ar", "text": "أ"}, {"text": "ا\u0654"}),
                      ({"language": "en", "text": "abc"}, {"text": "ab"})])
        self.assertEqual(result["ar_cer"], 0)
        self.assertEqual(result["cer"], .25)
        self.assertEqual(result["wer"], .5)
        self.assertIsNone(result["mixed"])

    def test_extraction_invalid_json_and_abstention(self):
        gold = {"fields": {"a": 1}}
        result = extraction([(gold, {"raw": '{"a":1}', "confidence": .8, "abstain": False}),
                             (gold, {"raw": "{", "abstain": True})])
        self.assertAlmostEqual(result["macro_f1"], 2 / 3)
        self.assertAlmostEqual(result["ece_10"], .2)
        self.assertEqual(result["coverage"], .5)
        self.assertEqual(result["selective_accuracy"], 1)
        self.assertEqual(result["json_validity"], .5)

    def test_retrieval_no_answer_and_language_gap(self):
        pred = {"ranking": ["x", "y"], "citations": ["y"], "correct": True, "unsupported": False}
        result = rag([({"language": "ar", "relevant": ["y"]}, pred),
                      ({"language": "en", "relevant": []}, dict(pred, unsupported=True))])
        self.assertEqual(result["mrr"], .5)
        self.assertEqual(result["recall_at_5"], 1)
        self.assertEqual(result["ar_minus_en"], 1)
        self.assertEqual(result["unsupported_rate"], .5)

    def test_paired_report_and_resource_measurements(self):
        rows = {"a": {"task": "ocr", "split": "validation", "tags": ["arabic"],
                      "gold": {"language": "ar", "text": "س"}}}
        predictions = {"a": {"prediction": {"text": "س", "latency_ms": 10}}}
        report = evaluate(rows, predictions, "validation")["ocr"]
        self.assertEqual(report["arabic"], report["all"])
        self.assertEqual(report["all"]["latency_ms"]["p95"], 10)
        self.assertIsNone(report["all"]["peak_mib"])


if __name__ == "__main__":
    unittest.main()
