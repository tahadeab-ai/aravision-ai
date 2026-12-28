import unittest

from retrieval import compare, fuse, unit


class RetrievalTest(unittest.TestCase):
    def setUp(self):
        self.rows = {"q": dict(task="rag", split="validation", tags=[], source_ids=["s"],
                               session_id="camera", allowed_passages=["a", "b"], gold={"relevant": ["b"]})}
        self.index = {key: dict(active=True, private=False, source_id="s", split="validation", vector=vector)
                      for key, vector in [("a", [0, 1]), ("b", [1, 0]), ("c", [1, 0])]}
        self.queries = {"q": dict(bm25=["a", "b"], vector=[3, 0])}

    def score(self):
        return compare(self.rows, self.index, self.queries, "validation")

    def test_scoped_retrieval_and_ties(self):
        metrics = self.score()
        self.assertEqual(metrics["bm25"]["mrr"], .5)
        self.assertEqual(metrics["cosine"]["mrr"], 1)
        self.assertEqual(fuse(["b", "a"], ["a", "b"]), ["a", "b"])
        self.assertEqual(fuse(["a", "b"], ["b", "c"])[0], "b")

    def test_excludes_cross_split_private_and_hidden(self):
        for change in ({"split": "test"}, {"private": True}, {"active": False}, {"source_id": "other"}):
            self.index["c"].update(change)
            with self.assertRaises(ValueError):
                self.score()
            self.setUp()

    def test_invalid_rankings_and_vectors(self):
        for ranking in (["c"], ["a", "a"]):
            self.queries["q"]["bm25"] = ranking
            with self.assertRaises(ValueError):
                self.score()
        for vector in ([0, 0], [float("inf")], [True], []):
            with self.assertRaises(ValueError):
                unit(vector)
