import unittest

from semantic_probe import CASES, NEGATIVES, lexical, summary


class ProbeTest(unittest.TestCase):
    def test_prefix_order_and_empty_query(self):
        self.assertEqual(lexical(["كتاب", "كتاب", "book"], ["كت", "!", "boo"]), [[0, 1], [], [2]])

    def test_negative_hits_do_not_inflate_rank_scores(self):
        gold = [[i] for i in range(len(CASES)) for _ in range(2)]
        scores = summary(gold + [[0]] * len(NEGATIVES))
        self.assertEqual(scores["negative_nonempty"], len(NEGATIVES))
        self.assertEqual(scores["cross"]["mrr"], 1)
        self.assertEqual(scores["all"]["recall_at_5"], 1)
        with self.assertRaises(ValueError):
            summary(gold)

    def test_language_partition(self):
        ranks = [[i] if lang == 0 else [] for i in range(len(CASES)) for lang in range(2)]
        scores = summary(ranks + [[]] * len(NEGATIVES))
        self.assertEqual(scores["ar"]["mrr"], 1)
        self.assertEqual(scores["en"]["mrr"], 0)
        self.assertEqual(scores["cross"]["mrr"], .5)
