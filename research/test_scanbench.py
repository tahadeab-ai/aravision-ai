"""Synthetic algebraic checks only. These are not a benchmark corpus."""
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from metrics import distance, extraction, mask_iou, ocr, quad_iou, rag, scan
from scanbench import evaluate, grouped_split, load, validate
from validation_ocr import consensus, score


class MetricsTest(unittest.TestCase):
    def test_consensus_keeps_reading_and_rejects_ties(self):
        readings = ["Total: ١٢.٥٠", "Total: 12.50", "Total: 19.50"]
        self.assertEqual(consensus(readings)["total_raw"], "١٢.٥٠")
        self.assertNotIn("total_raw", consensus(readings[1:]))
        self.assertEqual(consensus(["", "Tax: 1.00"]), {})


    def test_duplicate_components_split_before_labels(self):
        rows = {k: {"source_ids": [k], "session_id": k, "duplicate_group_id": k} for k in "abcde"}
        rows["a"]["duplicate_group_id"] = "b"
        rows["c"]["session_id"] = "b"
        plan = grouped_split(rows, 42)
        self.assertEqual(plan, grouped_split(dict(reversed(list(rows.items()))), 42))
        self.assertEqual(set(plan.values()), {"train", "validation", "test"})
        self.assertEqual(len({plan[k] for k in "abc"}), 1)
        rows["e"]["gold"] = {"text": "answer"}
        with self.assertRaises(ValueError):
            grouped_split(rows, 42)

    def test_real_data_provenance_and_sealed_references(self):
        a = {"task": "ocr", "source_ids": ["a"], "session_id": "1", "split": "validation", "tags": [],
                 "gold": {"text": "hello", "language": "en"}, "corpus": "real", "non_sensitive": True,
                 "license": "CC0-1.0", "asset_sha256": "a"*64, "duplicate_group_id": "a"}
        b = dict(a, session_id="2", source_ids=["b"], split="test", asset_sha256="b"*64,
                 duplicate_group_id="b", gold={})
        validate({"a": a, "b": b})
        for change in ({"asset_sha256": a["asset_sha256"]}, {"duplicate_group_id": "a"},
                       {"gold": a["gold"]}, {"license": ""}, {"non_sensitive": False}):
            with self.assertRaises(ValueError):
                validate({"a": a, "b": dict(b, **change)})
        with self.assertRaises(ValueError):
            evaluate({"b": b}, {"b": {}}, "test")
        prediction = {"prediction": {"text": "hello"}}
        results = evaluate({"a": a, "c": dict(a, corpus="synthetic")},
                           {"a": prediction, "c": prediction}, "validation")
        self.assertEqual(set(results), {"real/ocr", "synthetic/ocr"})

    def test_label_boundaries_script_and_nulls(self):
        samples = [({"total_raw": "8.00"}, "Tax: 8.00\nSubtotal: 8.00"),
                   ({"total_raw": "8.00"}, "Total: 18.00"),
                   ({"total_raw": "8.00"}, "الإجمالي: ٨.٠٠"),
                   ({"total_raw": None}, "Total: 8.00\nTotal: 18.00"),
                   ({"total_raw": None}, "Total: 8.00")]
        result = score(samples)
        self.assertEqual(result["raw"]["fields"]["total_raw"]["tp"], 0)
        field = result["normalized"]["fields"]["total_raw"]
        self.assertEqual((field["tp"], field["fp"], field["fn"]), (1, 2, 2))
        self.assertEqual(field["exact_match"], 2/5)
        self.assertEqual(field["f1"], 1/3)

    def test_duplicate_and_type_coerced_predictions_are_not_matches(self):
        result = extraction([({"fields": {"x": 1}}, {"raw": raw, "confidence": .5, "abstain": False})
                             for raw in ('{"x":1,"x":1}', '{"x":true}', '{"x":11}')])
        self.assertEqual(result["exact_match"], 0)
        self.assertEqual(result["fields"]["x"]["fn"], 3)
        self.assertEqual(result["json_validity"], 2/3)

    def test_raw_and_normalized_transcripts_remain_distinct(self):
        result = ocr([({"text": "أ", "language": "ar", "order": [1,2], "numbers": ["8"]},
                       {"text": "ا\u0654", "order": [2,1], "numbers": ["18"]})])
        self.assertGreater(result["raw_cer"], 0)
        self.assertEqual(result["normalized_cer"], 0)
        self.assertEqual(result["reading_order_accuracy"], 0)
        self.assertEqual(result["exact_numeric_accuracy"], 0)

    def test_session_and_multisource_leakage(self):
        a = {"task": "scan", "source_ids": ["a", "b"], "session_id": "s1", "split": "train", "tags": [], "gold": {}}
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


class BilingualLayoutTest(unittest.TestCase):
    def test_direction_and_adjacent_labels(self):
        from validation_ocr import extract_fields
        result = extract_fields("DOC-9273 :Document ID / \u200fرقم المستند 2026-08-25 :Date / التاريخ\n"
                                "١٣٦٣.٦١ :Total / \u200fالإجمالي\u200e")
        self.assertEqual(result["document_id"], "DOC-9273")
        self.assertEqual(result["date_raw"], "2026-08-25")
        self.assertEqual(result["total_raw"], "١٣٦٣.٦١")
        for text in ("8.00 :Tax / الضريبة", "8.00 :Subtotal", "8.00 :Total\n10.00 :Total"):
            self.assertIsNone(extract_fields(text).get("total_raw"))

    def test_date_before_identifier_in_rtl_output(self):
        from validation_ocr import extract_fields

        fields = extract_fields("التاريخ / :Date\u200f 2026-08-25 رقم المستند / \u200eDOC-9273 :Document ID")
        self.assertEqual(fields, {"date_raw": "2026-08-25", "document_id": "DOC-9273"})

    def test_bilingual_forward_and_ambiguous_values(self):
        from validation_ocr import extract_fields

        fields = extract_fields("Vendor / المورد: نور / Noor\nDate / التاريخ: 2026-08-25\nرقم المستند / Document ID: A-13")
        self.assertEqual(fields, {"vendor_or_org": "نور / Noor", "date_raw": "2026-08-25", "document_id": "A-13"})
        conflict = extract_fields("A-13 :رقم المستند\nB-15 :Document ID\n:Date ???")
        self.assertIsNone(conflict.get("document_id"))
        self.assertIsNone(conflict.get("date_raw"))
