"""Validate a private JSONL manifest, freeze source groups, and compare paired runs."""
import argparse
import hashlib
import json
import math
import platform
import re
from collections import defaultdict
from pathlib import Path
from statistics import mean

from metrics import check, extraction, invalid_json, ocr, rag, scan, unique_object

METRICS = {"scan": scan, "ocr": ocr, "extraction": extraction, "rag": rag}
SLICES = {"arabic", "english", "receipt", "curved_book", "low_light", "shadow", "reflection",
          "difficult_background", "multiple_documents", "negative", "oblique"}
SPLITS = {"train", "validation", "test"}


def load(path):
    rows, digest = {}, hashlib.sha256()
    with path.open("rb") as stream:
        for number, raw in enumerate(stream, 1):
            digest.update(raw)
            obj = json.loads(raw, parse_constant=invalid_json, object_pairs_hook=unique_object)
            key = obj["id"]
            check(isinstance(key, str) and key.strip() and key not in rows,
                  f"Invalid or duplicate ID on row {number}")
            rows[key] = obj
    check(rows, "Empty input")
    return rows, digest.hexdigest()


def group_keys(row):
    sources = row["source_ids"]
    check(isinstance(sources, list) and sources, "Missing source IDs")
    keys = [("session", row["session_id"])] + [("source", item) for item in sources]
    for key in ("asset_sha256", "duplicate_group_id"):
        if key in row:
            keys.append((key, row[key]))
    for _, value in keys:
        check(isinstance(value, str) and value == value.strip() and value, "Invalid group ID")
    return keys


def grouped_split(rows, seed):
    """Assign whole connected components using metadata only, before adding gold."""
    check(rows and all(not row.get("gold") and not row.get("split") for row in rows.values()),
          "Expected unassigned metadata with no labels")
    owners, parents = {}, {key: key for key in rows}

    def root(key):
        while parents[key] != key:
            parents[key] = parents[parents[key]]
            key = parents[key]
        return key

    for key in sorted(rows):
        for group in group_keys(rows[key]):
            a, b = root(key), root(owners.setdefault(group, key))
            parents[max(a, b)] = min(a, b)
    components = sorted({root(key) for key in rows},
                        key=lambda k: hashlib.sha256(f"{seed}:{k}".encode()).digest())
    check(len(components) >= 3, "Need at least three independent groups")
    size = max(1, len(components) // 5)
    splits = {key: "test" if i < size else "validation" if i < 2 * size else "train"
              for i, key in enumerate(components)}
    return {key: splits[root(key)] for key in sorted(rows)}


def validate(rows):
    # A shared group must have the same split at every edge, including transitive links.
    groups = {}
    for row in rows.values():
        split = row["split"]
        check(split in SPLITS and row["task"] in METRICS, "Invalid split or task")
        check(isinstance(row["gold"], dict), "Missing gold")
        check(isinstance(row["tags"], list) and set(row["tags"]) <= SLICES, "Unknown slice")
        corpus = row.get("corpus", "unspecified")
        check(corpus in {"real", "synthetic", "unspecified"}, "Invalid corpus")
        if corpus == "real":
            check(row.get("non_sensitive") is True and isinstance(row.get("license"), str)
                  and row["license"].strip(), "Real samples require a license and non-sensitive review")
            check(row.get("duplicate_group_id") and re.fullmatch("[a-f0-9]{64}", row.get("asset_sha256", "")),
                  "Missing duplicate cluster or asset digest")
            check(split != "test" or not row["gold"], "Held-out real labels must stay outside the manifest")
        for group in group_keys(row):
            check(groups.setdefault(group, (split, corpus)) == (split, corpus),
                  "Source, session, duplicate cluster or asset leaks across splits or corpora")


def evaluate(rows, predictions, split):
    selected = {key: row for key, row in rows.items() if row["split"] == split}
    check(split != "test" or not any(row.get("corpus") == "real" for row in selected.values()),
          "Real test split sealed pending protocol and candidate freeze")
    check(selected and selected.keys() == predictions.keys(), "Prediction IDs must match the complete split")
    groups = defaultdict(list)
    for key in sorted(selected):
        row = selected[key]
        pair = row["gold"], predictions[key]["prediction"]
        task = row["task"] if "corpus" not in row else row["corpus"] + "/" + row["task"]
        for tag in {"all", *row["tags"]}:
            groups[(task, tag)].append(pair)
    results = {}
    for (task, tag), pairs in sorted(groups.items()):
        summary = METRICS[task.split("/")[-1]](pairs)
        summary["count"] = len(pairs)
        for field in ("latency_ms", "peak_mib"):
            values = sorted(p[field] for _, p in pairs if field in p)
            check(all(type(v) in (int, float) and math.isfinite(v) and v >= 0 for v in values),
                  "Invalid device measurement")
            summary[field] = ({"n": len(values), "mean": mean(values), "max": values[-1],
                               "p95": values[math.ceil(.95 * len(values)) - 1]} if values else None)
        results.setdefault(task, {})[tag] = summary
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--split", choices=("validation", "test"), default="validation")
    parser.add_argument("--run", action="append", default=[], metavar="NAME=FILE.jsonl")
    parser.add_argument("--group-plan", type=Path,
                        help="Write private ID-to-split JSON from unlabeled metadata only (seed 42)")
    args = parser.parse_args()
    rows, digest = load(args.manifest)
    if args.group_plan:
        check(not args.run, "Group before inference")
        assignments = grouped_split(rows, seed=42)
        validate({k: dict(row, split=assignments[k], gold={}) for k, row in rows.items()})
        with args.group_plan.open("x", encoding="utf8") as stream:
            json.dump({"manifest_sha256": digest, "seed": 42, "splits": assignments}, stream, sort_keys=True)
        return
    validate(rows)
    check(args.split != "test" or not any(row.get("corpus") == "real" and row["split"] == "test"
                                          for row in rows.values()), "Real test split sealed")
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
