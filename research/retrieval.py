"""Offline paired BM25 / cosine / reciprocal rank fusion evaluation."""
import argparse
import json
import math
from pathlib import Path

from metrics import check, retrieval_metrics
from scanbench import load, validate


def unit(values):
    check(isinstance(values, list) and values and
          all(type(x) in (int, float) and math.isfinite(x) for x in values), "Invalid vector")
    length = math.hypot(*values)
    check(length > 0 and math.isfinite(length), "Undefined vector direction")
    return tuple(x / length for x in values)


def fuse(lexical, semantic, k=60):
    check(type(k) is int and k > 0, "Invalid rank constant")
    scores = {}
    for ranking in (lexical, semantic):
        check(len(set(ranking)) == len(ranking), "Duplicate passage")
        for i, key in enumerate(ranking, 1):
            scores[key] = scores.get(key, 0.0) + 1 / (k + i)
    return sorted(scores, key=lambda key: (-scores[key], key))


def diagnostics(pairs):
    """Measure retrieval candidate acceptance, not generated-answer correctness."""
    result = retrieval_metrics(pairs)
    negatives, recalls = [], []
    languages = {"ar": [], "en": []}
    for gold, pred in pairs:
        relevant = set(gold["relevant"])
        ranking = pred["ranking"]
        if not relevant:
            negatives.append(bool(ranking))
            continue
        recalls.append(len(set(ranking[:1]) & relevant) / len(relevant))
        language = gold.get("language")
        if language in languages:
            languages[language].append(len(set(ranking[:5]) & relevant) / len(relevant))

    def average(values):
        return sum(values) / len(values) if values else None

    result.update(recall_at_1=average(recalls), answerable=len(recalls), unanswerable=len(negatives),
                  negative_rejection_rate=average([not value for value in negatives]),
                  false_candidate_rate=average(negatives),
                  recall_at_5_ar=average(languages["ar"]), recall_at_5_en=average(languages["en"]))
    result["recall_at_5_ar_minus_en"] = (
        result["recall_at_5_ar"] - result["recall_at_5_en"] if all(languages.values()) else None)
    return result


def compare(rows, passages, queries, split):
    validate(rows)
    check(split in ("validation", "test"), "Use a held-out split")
    chosen = {k: r for k, r in rows.items() if r["task"] == "rag" and r["split"] == split}
    check(chosen and chosen.keys() == queries.keys(), "Provide every query in the split exactly once")
    groups = {source for row in rows.values() if row["split"] == split for source in row["source_ids"]}
    index = {}
    for key, passage in passages.items():
        check(passage["split"] == split and passage["source_id"] in groups, "Cross-split passage")
        check(passage["active"] is True and passage["private"] is False, "Excluded passage")
        index[key] = unit(passage["vector"])
    check(index, "Empty index")
    pairs = {"bm25": [], "cosine": [], "rrf": []}
    for key in sorted(chosen):
        row, query = chosen[key], queries[key]
        gold = row["gold"]
        allowed = row["allowed_passages"]
        check(isinstance(allowed, list) and len(set(allowed)) == len(allowed)
              and set(allowed) <= index.keys(), "Invalid query scope")
        check(set(gold["relevant"]) <= set(allowed), "Gold outside query scope")
        lexical = query["bm25"]
        check(isinstance(lexical, list) and set(lexical) <= set(allowed), "BM25 outside query scope")
        vector = unit(query["vector"])
        def similarity(pid, vector=vector):
            check(len(index[pid]) == len(vector), "Dimension mismatch")
            return math.fsum(x * y for x, y in zip(vector, index[pid]))
        semantic = sorted(allowed, key=lambda pid: (-similarity(pid), pid))
        for name, ranking in (("bm25", lexical), ("cosine", semantic), ("rrf", fuse(lexical, semantic))):
            pairs[name].append((gold, {"ranking": ranking}))
    return {name: diagnostics(group) for name, group in pairs.items()}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("manifest", "passages", "queries"):
        parser.add_argument(name, type=Path)
    parser.add_argument("--split", choices=["validation", "test"], default="validation")
    args = parser.parse_args()
    rows, manifest_sha = load(args.manifest)
    passages, index_sha = load(args.passages)
    queries, query_sha = load(args.queries)
    print(json.dumps({"manifest_sha256": manifest_sha, "passages_sha256": index_sha,
                      "queries_sha256": query_sha, "split": args.split, "count": len(queries),
                      "metrics": compare(rows, passages, queries, args.split)}, allow_nan=False, indent=2))
