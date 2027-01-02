import unittest

from field_routes import LABELS, evaluate


class RoutesTest(unittest.TestCase):
    def test_blank_fallback_and_group_isolation(self):
        data = [{}, {}, {}]
        for group in range(8):
            for level in range(4):
                key = f"{group}-{level}"
                label = {f: "x" for f in LABELS}
                for i, rows in enumerate(data):
                    pred = {f: "x" if i == level % 2 else None for f in LABELS}
                    rows[key] = (str(group), label, pred)
        result = evaluate(data)
        self.assertEqual(result["groups"], 8)
        self.assertEqual(result["rows"], 32)
        self.assertLess(result["original"]["macro_f1"], 1)
        self.assertEqual(result["routed"]["macro_f1"], 1)
        del data[1]["0-0"]
        with self.assertRaises(ValueError):
            evaluate(data)

    def test_held_out_group_cannot_select_its_own_route(self):
        data = [{}, {}, {}]
        for g in range(4):
            for i, rows in enumerate(data):
                gold = {f: "yes" for f in LABELS}
                pred = {f: "yes" if i == int(g == 0) else "no" for f in LABELS}
                rows[str(g)] = (str(g), gold, pred)
        self.assertEqual(evaluate(data)["routed"]["macro_f1"], .75)
