import unittest

from device_probe import sample


class ProbeTest(unittest.TestCase):
    def test_missing_stats_are_null_and_text_is_excluded(self):
        def shell(*cmd):
            key = cmd[1] if cmd[0] == "dumpsys" else cmd[0]
            return {"pidof": "55", "meminfo": "Native Heap 123 0\nTOTAL PSS: 987",
                    "gfxinfo": "Total frames rendered: 20\nJanky frames: 1 (5%)",
                    "battery": "temperature: 320\nprivate text"}[key]

        _, row = sample(shell)
        self.assertEqual((987, 123, 20, 1, 320), tuple(row[k] for k in
            ("pss_kib", "native_heap_pss_kib", "frames", "janky_frames", "battery_temperature_tenths_c")))
        self.assertIsNone(row["battery_percent"])
        self.assertNotIn("private", str(row))

    def test_stopped_preview_is_rejected(self):
        with self.assertRaises(RuntimeError):
            sample(lambda *cmd: "")
