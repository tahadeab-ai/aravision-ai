import unittest

from check_endurance import summarize


class EnduranceTest(unittest.TestCase):
    def logs(self):
        yield "1000.000 100 100 I AraEndurance: begin"
        for i in range(60):
            yield f"{1000+i*30}.000 100 100 I AraEndurance: elapsedMs={i*30000} pssKiB=123"
            yield f"{1015+i*30}.000 100 100 D AraVisionCV: analysis_ns=123000000"
        yield "2800.000 100 100 I AraEndurance: end"

    def test_complete(self):
        self.assertEqual(summarize(self.logs())["p95_ms"], 123)

    def test_truncated_stalled_or_restarted(self):
        lines = list(self.logs())
        for invalid in (lines[:-1], lines[:4]+lines[5:], lines[:1]+lines, lines[:1]+lines[2:]):
            with self.assertRaises(ValueError):
                summarize(invalid)
