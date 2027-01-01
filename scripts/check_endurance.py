"""Validate one uninterrupted emulator camera interval using filtered logcat."""
import math
import re
import sys
from pathlib import Path


def summarize(lines):
    start = end = None
    samples, timings, memory = [], [], []
    for line in lines:
        match = re.match(r"\s*(\d+\.\d+)\s+.*?\b(AraEndurance|AraVisionCV)\s*:\s*(.*)", line)
        if not match:
            continue
        timestamp, tag, message = match.groups()
        stamp = float(timestamp)
        if tag == "AraEndurance" and message.strip() == "begin":
            if start is not None:
                raise ValueError("Camera interval restarted")
            start = stamp
        elif start is not None:
            if tag == "AraEndurance" and message.strip() == "end":
                end = stamp
                break
            if tag == "AraVisionCV" and message.startswith("analysis_ns="):
                samples.append(stamp)
                timings.append(int(message.split("=")[1]) / 1e6)
            if tag == "AraEndurance" and "pssKiB=" in message:
                memory.append(int(message.split("pssKiB=")[1]))
    if start is None or end is None or end - start < 1799.9:
        raise ValueError("Missing complete 30-minute interval")
    if len(memory) < 60 or not timings:
        raise ValueError("Missing control, memory or analyzer samples")
    stamps = [start, *samples, end]
    gaps = [b - a for a, b in zip(stamps, stamps[1:])]
    if max(gaps) > 30 or min(gaps) < 0:
        raise ValueError("Analyzer gap exceeds 30 seconds or clock moved backwards")
    timings.sort()
    return dict(seconds=round(end-start, 3), frames=len(samples), checks=len(memory),
                max_gap_s=round(max(gaps), 3), p95_ms=round(timings[math.ceil(.95*len(timings))-1], 3),
                initial_pss_kib=memory[0], max_pss_kib=max(memory), last_pss_kib=memory[-1])


if __name__ == "__main__":
    with Path(sys.argv[1]).open(encoding="utf8") as stream:
        print(summarize(stream))
