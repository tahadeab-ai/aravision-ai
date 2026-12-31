import unittest
from dataclasses import replace
from pathlib import Path
from tempfile import TemporaryDirectory

from retrieval import diagnostics
from semantic_index import Index, Page


class IndexTest(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name) / "fixture.sqlite"
        self.store = self.open()
        self.a = Page("doc", "a", "1", "فاتورة", True, False)
        self.b = Page("doc", "b", "1", "receipt", True, False)
        self.allowed = {self.a.key, self.b.key}
        self.calls = []

    def open(self, revision="model-v1", normalization="v1"):
        store = Index(self.path, revision, 2, normalization)
        self.addCleanup(store.close)
        return store

    def encode(self, text):
        self.calls.append(text)
        return [3, 4]

    def test_scope_order_and_incremental_updates(self):
        self.store.sync([self.b, self.a], self.encode)
        self.store.sync([self.a, self.b], self.encode)
        self.assertEqual(len(self.calls), 2)
        self.assertEqual(self.store.search([3, 4], self.allowed, 1)[0][0], self.a.key)
        self.assertEqual(self.store.search([3, 4], {self.b.key})[0][0], self.b.key)
        self.assertEqual(self.store.search([3, 4], set()), [])
        self.store.sync([replace(self.a, ocr_revision="2"), self.b], self.encode)
        self.assertEqual(self.calls[2:], [self.a.text])

    def test_invalidate_before_pause_then_resume(self):
        self.store.sync([self.a, self.b], self.encode)
        for changes in [{"private": True}, {"active": False}, {"text": ""}]:
            self.store.sync([self.a, self.b], self.encode)
            self.assertFalse(self.store.sync([replace(self.a, **changes), replace(self.b, text="new")],
                                             self.encode, cancelled=lambda: True))
            self.assertEqual(self.store.search([3, 4], self.allowed), [])
        progress = []
        self.assertFalse(self.store.sync([self.a, self.b], self.encode, lambda: len(progress) == 2,
                                         lambda *args: progress.append(args)))
        self.assertEqual(progress, [(0, 2), (1, 2)])
        resumed = self.open()
        self.calls.clear()
        self.assertTrue(resumed.sync([self.a, self.b], self.encode))
        self.assertEqual(self.calls, [self.b.text])
        resumed.sync([], self.encode)
        self.assertEqual(resumed.search([3, 4], self.allowed), [])

    def test_revisions_rebuild_and_bad_inputs(self):
        self.store.sync([self.a], self.encode)
        for store in (self.open("v2"), self.open("v2", "v2")):
            self.assertEqual(store.search([1, 0], self.allowed), [])
            store.sync([self.a], self.encode)
        store.sync([self.a], self.encode, rebuild=True)
        self.assertEqual(len(self.calls), 4)
        with self.assertRaises(ValueError):
            store.sync([self.b, self.b], self.encode)
        with self.assertRaises(ValueError):
            store.sync([self.b], lambda _: [1])
        self.assertEqual(store.search([1, 0], self.allowed), [])

    def test_diagnostics_partition(self):
        rows = [({"language": "ar", "relevant": ["a"]}, {"ranking": ["b", "a"]}),
                ({"language": "en", "relevant": ["c"]}, {"ranking": []}),
                ({"relevant": []}, {"ranking": ["a"]}), ({"relevant": []}, {"ranking": []})]
        scores = diagnostics(rows)
        self.assertEqual(scores["negative_rejection_rate"], .5)
        self.assertEqual(scores["false_candidate_rate"], .5)
        self.assertEqual(scores["recall_at_5_ar_minus_en"], 1)
        self.assertEqual(scores["recall_at_1"], 0)
        self.assertIsNone(diagnostics(rows[:1])["negative_rejection_rate"])
