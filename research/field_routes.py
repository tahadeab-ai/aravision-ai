"""Kaggle CPU diagnostic. Only aggregate data leaves the temporary workers."""
import hashlib
import json
import os
import tempfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from metrics import field_metrics
from validation_ocr import LABELS, extract_fields, normalized, run

MODES = [("original", "11"), ("original", "3"), ("upscale", "11")]


def worker(mode):
    variant, psm = mode
    os.environ.update(OMP_THREAD_LIMIT="1", ARAVISION_IMAGE_VARIANT=variant, ARAVISION_OCR_PACK="fast")
    rows = {}
    def collect(key, group, labels, transcript):
        gold = {k: normalized(labels[k]) for k in LABELS if k in labels and
                (labels[k] is None or isinstance(labels[k], str) and labels[k].strip())}
        pred = extract_fields(transcript)
        rows[key] = (group, gold, {k: normalized(pred.get(k)) for k in LABELS})

    previous = Path.cwd()
    with tempfile.TemporaryDirectory() as tmp:
        try:
            os.chdir(tmp)
            run(tmp, psm, collect)
            if json.loads(Path("validation_summary.json").read_text())["failures"]:
                raise RuntimeError("Incomplete OCR")
        finally:
            os.chdir(previous)
    return rows


def evaluate(data):
    base = data[0]
    if any(rows.keys() != base.keys() or any(rows[k][:2] != base[k][:2] for k in base) for rows in data):
        raise ValueError("Unpaired OCR observations")
    groups = sorted({v[0] for v in base.values()}, key=lambda g: hashlib.sha256(g.encode()).digest())
    if len(groups) < 4:
        raise ValueError("Insufficient groups")
    options = [(a, b) for a in range(len(data)) for b in [None, *range(len(data))] if a != b]
    def predict(key, field, route):
        a, b = route
        value = data[a][key][2].get(field)
        return data[b][key][2].get(field) if value is None and b is not None else value

    pairs, baseline, routes = [], [], []
    for fold in range(4):
        held = set(groups[fold::4])
        train = [k for k, row in base.items() if row[0] not in held]
        def quality(field, route):
            metrics = field_metrics([({field: base[k][1][field]}, {field: predict(k, field, route)})
                                     for k in train if field in base[k][1]])
            return metrics["macro_f1"] or 0
        chosen = {f: max(options, key=lambda r: quality(f, r)) for f in LABELS}
        routes.append(chosen)
        for k, (group, gold, pred) in base.items():
            if group in held:
                pairs.append((gold, {f: predict(k, f, chosen[f]) for f in gold}))
                baseline.append((gold, {f: pred.get(f) for f in gold}))
    return dict(groups=len(groups), rows=len(pairs), modes=MODES, routes=routes,
                original=field_metrics(baseline), routed=field_metrics(pairs))


if __name__ == "__main__":
    with ProcessPoolExecutor(3) as pool:
        report = evaluate(list(pool.map(worker, MODES)))
    Path("field_routes.json").write_text(json.dumps(report, indent=2, allow_nan=False))
