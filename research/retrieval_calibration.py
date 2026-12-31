"""Generated identifier/date stress test. No human labels or generated answers."""
import json
import re
import unicodedata

from retrieval import diagnostics, fuse
from semantic_probe import lexical


def fixture(split):
    start, count = {"validation": (10000, 100), "test": (30000, 500)}[split]
    docs, queries = [], []
    for i in range(count):
        code = f"INV-{start + i}"
        date = f"2025-{1 + i % 12:02d}-{1 + i % 28:02d}"
        docs.append(f"فاتورة {code} بتاريخ {date} الإجمالي {100 + i}" if i % 2 else
                    f"Invoice {code} on {date} total {100 + i}")
        language = "ar" if i % 4 < 2 else "en"
        template = "ما إجمالي الفاتورة {} بتاريخ {}؟" if language == "ar" else "Invoice {} total on {}?"
        queries.append((template.format(code, date), {"relevant": [i], "language": language}))
        if i % 5 in (0, 1):
            # An absent identifier, or an existing identifier paired with the wrong date.
            bad = (f"INV-{start + count + i}", date) if i % 5 == 0 else (code, date.replace("2025", "2024"))
            queries.append((template.format(*bad), {"relevant": [], "language": language}))
    return docs, queries


def anchors(text):
    normalized = "".join(str(unicodedata.decimal(c)) if c.isdecimal() else c for c in text.casefold())
    return set(re.findall(r"\b(?:[a-z]+-\d+|\d{4}-\d{2}-\d{2})\b", normalized))


def candidates(split, encode=None):
    docs, queries = fixture(split)
    ids = [anchors(d) for d in docs]
    lexical_ranks = lexical(docs, [q for q, _ in queries])
    if encode is not None:
        import numpy as np
        index = np.stack([encode(d, "passage") for d in docs])
    rows = []
    for (q, gold), bm25 in zip(queries, lexical_ranks):
        signals = anchors(q)
        hits = {i for i, values in enumerate(ids) if signals and signals <= values}
        methods = {"bm25": bm25}
        scores = None
        if encode is not None:
            scores = index @ encode(q, "query")
            if not np.isfinite(scores).all():
                raise ValueError("Non-finite similarity")
            dense = np.argsort(-scores, kind="stable").tolist()
            methods["dense"] = dense
            for k in (5, 20, 60):
                methods[f"rrf_{k}"] = fuse(bm25, dense, k)
        for name, rank in methods.items():
            score, margin = 0.0, 0.0
            if scores is not None and name != "bm25":
                score = float(scores[rank[0]])
                margin = score - max(float(scores[i]) for i in dense[:2] if i != rank[0])
            methods[name] = (rank, hits == set(rank[:1]) and bool(rank), score, margin)
        rows.append((gold, methods))
    return rows


def evaluate(rows, name, policy=None):
    pairs = []
    for gold, methods in rows:
        rank, unique, score, margin = methods[name]
        if policy is not None:
            threshold, gap = policy
            if not unique or score < threshold or margin < gap:
                rank = []
        pairs.append((gold, {"ranking": rank}))
    return diagnostics(pairs)


def run(encode=None):
    validation = candidates("validation", encode)
    selected = {}
    for name in validation[0][1]:
        grid = [(0, 0)] if name == "bm25" else [
            (t, g) for t in (-1, 0.4, 0.6, 0.8) for g in (-2, 0.0, 0.01, 0.05)]
        def objective(policy, method=name):
            result = evaluate(validation, method, policy)
            return (result["negative_rejection_rate"], result["recall_at_1"], *policy)
        selected[name] = max(grid, key=objective)
    test = candidates("test", encode)
    return {name: {"policy": policy, "validation": evaluate(validation, name, policy),
                   "raw": evaluate(test, name), "gated": evaluate(test, name, policy)}
            for name, policy in selected.items()}


if __name__ == "__main__":
    print(json.dumps(run(), indent=2, allow_nan=False))
