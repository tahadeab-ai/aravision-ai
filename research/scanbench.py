"""Validate a private JSONL manifest, freeze source groups, and compare paired runs."""
import argparse
import hashlib
import json
import math
import platform
from collections import defaultdict
from pathlib import Path
from statistics import mean

from metrics import check, extraction, invalid_json, ocr, rag, scan

METRICS = {"scan": scan, "ocr": ocr, "extraction": extraction, "rag": rag}
SLICES = {"arabic", "english", "receipt", "curved_book", "low_light", "shadow", "reflection",
          "difficult_background", "multiple_documents", "negative", "oblique"}
SPLITS = {"train", "validation", "test"}


def load(path):
    rows, digest = {}, hashlib.sha256()
    with path.open("rb") as stream:
        for number, raw in enumerate(stream, 1):
            digest.update(raw)
            obj = json.loads(raw, parse_constant=invalid_json)
            key = obj["id"]
            check(isinstance(key, str) and key.strip() and key not in rows,
                  f"Invalid or duplicate ID on row {number}")
            rows[key] = obj
    check(rows, "Empty input")
    return rows, digest.hexdigest()


def validate(rows):
    # A shared group must have the same split at every edge, including transitive links.
    groups = {}
    for row in rows.values():
        split, sources, session = row["split"], row["source_ids"], row["session_id"]
        check(split in SPLITS and row["task"] in METRICS, "Invalid split or task")
        check(isinstance(sources, list) and sources and isinstance(row["gold"], dict), "Missing sources or gold")
        check(isinstance(row["tags"], list) and set(row["tags"]) <= SLICES, "Unknown slice")
        for kind, value in [("session", session)] + [("source", item) for item in sources]:
            check(isinstance(value, str) and value.strip(), "Missing group ID")
            check(groups.setdefault((kind, value), split) == split, "Source or session leaks across splits")


def evaluate(rows, predictions, split):
    selected = {key: row for key, row in rows.items() if row["split"] == split}
    check(selected and selected.keys() == predictions.keys(), "Prediction IDs must match the complete split")
    groups = defaultdict(list)
    for key in sorted(selected):
        row = selected[key]
        pair = row["gold"], predictions[key]["prediction"]
        for tag in {"all", *row["tags"]}:
            groups[(row["task"], tag)].append(pair)
    results = {}
    for (task, tag), pairs in sorted(groups.items()):
        summary = METRICS[task](pairs)
        summary["count"] = len(pairs)
        for field in ("latency_ms", "peak_mib"):
            values = sorted(p[field] for _, p in pairs if field in p)
            check(all(math.isfinite(v) and v >= 0 for v in values), "Invalid device measurement")
            summary[field] = ({"n": len(values), "mean": mean(values), "max": values[-1],
                               "p95": values[math.ceil(.95 * len(values)) - 1]} if values else None)
        results.setdefault(task, {})[tag] = summary
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--split", choices=("validation", "test"), default="validation")
    parser.add_argument("--run", action="append", default=[], metavar="NAME=FILE.jsonl")
    args = parser.parse_args()
    rows, digest = load(args.manifest)
    validate(rows)
    report = {"manifest_sha256": digest, "split": args.split, "python": platform.python_version(),
              "evaluator_sha256": hashlib.sha256(Path(__file__).read_bytes() +
                  Path(__file__).with_name("metrics.py").read_bytes()).hexdigest(),
              "counts": {s: sum(row["split"] == s for row in rows.values()) for s in sorted(SPLITS)},
              "runs": {}}
    for value in args.run:
        name, _, path = value.partition("=")
        check(name and path and name not in report["runs"], "Expected unique NAME=FILE")
        predictions, checksum = load(Path(path))
        report["runs"][name] = {"predictions_sha256": checksum,
                                "metrics": evaluate(rows, predictions, args.split)}
    print(json.dumps(report, sort_keys=True, indent=2, allow_nan=False))


if __name__ == "__main__":
    main()
