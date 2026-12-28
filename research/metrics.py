"""Dependency-free reference metrics. Inputs are paired gold and prediction objects."""
import json
import math
import unicodedata
from collections import Counter, defaultdict
from statistics import mean


def check(condition, message):
    if not condition:
        raise ValueError(message)


def fraction(a, b):
    return a / b if b else None


def average(values):
    return mean(values) if values else None


def distance(a, b):
    """Levenshtein distance with O(min(m, n)) memory."""
    if len(a) < len(b):
        a, b = b, a
    previous = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        row = [i]
        for j, y in enumerate(b, 1):
            row.append(min(previous[j] + 1, row[-1] + 1, previous[j - 1] + (x != y)))
        previous = row
    return previous[-1]


def text(value):
    return " ".join(unicodedata.normalize("NFC", value).split())


def ocr(pairs):
    counts = Counter()
    for gold, pred in pairs:
        a, b = text(gold["text"]), text(pred["text"])
        lang = gold["language"]
        check(lang in {"ar", "en", "mixed"} and a, "Invalid OCR reference")
        for name, x, y in (("cer", a, b), (lang + "_cer", a, b), ("wer", a.split(), b.split())):
            counts[name] += distance(x, y)
            counts[name + "_n"] += len(x)
        if lang == "mixed":
            counts["mixed"] += a == b
            counts["mixed_n"] += 1
        for key in ("numbers", "dates", "order"):
            if key in gold:
                check(isinstance(gold[key], list) and isinstance(pred[key], list), "Expected list")
                counts[key] += gold[key] == pred[key]
                counts[key + "_n"] += 1
    return {key: fraction(counts[key], counts[key + "_n"]) for key in (
        "cer", "ar_cer", "en_cer", "mixed_cer", "wer", "mixed", "numbers", "dates", "order")}


def cross(a, b, p):
    return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])


def area(points):
    return abs(sum(x * v - y * u for (x, y), (u, v) in zip(points, points[1:] + points[:1]))) / 2


def quad(q):
    check(len(q) == 4 and all(len(p) == 2 and all(0 <= x <= 1 for x in p) for p in q),
          "Expected four normalized corners")
    check(all(cross(q[i - 2], q[i - 1], q[i]) > 0 for i in range(4)),
          "Expected convex TL TR BR BL in image coordinates")
    return q


def quad_iou(a, b):
    # Sutherland-Hodgman polygon clipping in normalized image coordinates.
    polygon = list(quad(a))
    for i, end in enumerate(quad(b)):
        start, old, polygon = b[i - 1], polygon, []
        for j, point in enumerate(old):
            prev = old[j - 1]
            d, e = cross(start, end, prev), cross(start, end, point)
            if (d < 0) != (e < 0):
                polygon.append([x + (y - x) * d / (d - e) for x, y in zip(prev, point)])
            if e >= 0:
                polygon.append(point)
    overlap = area(polygon)
    return overlap / (area(a) + area(b) - overlap)


def corner_error(a, b):
    return mean(math.dist(x, y) for x, y in zip(quad(a), quad(b)))


def mask_iou(a, b):
    check(len(a) == len(b) > 0 and set(a + b) <= {"0", "1"}, "Invalid binary masks")
    union = sum(x == "1" or y == "1" for x, y in zip(a, b))
    return sum(x == y == "1" for x, y in zip(a, b)) / union if union else 1.0


def scan(pairs):
    scores = defaultdict(list)
    transformed = []
    for gold, pred in pairs:
        check(type(pred["captured"]) is bool and type(gold["positive"]) is bool, "Expected booleans")
        if not gold["positive"]:
            scores["false_capture_rate"].append(pred["captured"])
            continue
        if "mask" in gold:
            scores["mask_iou"].append(mask_iou(gold["mask"], pred["mask"]))
        if "quad" in gold:
            scores["quad_iou"].append(quad_iou(gold["quad"], pred["quad"]) if pred.get("quad") else 0)
            if pred.get("quad"):
                scores["corner_error"].append(corner_error(gold["quad"], pred["quad"]))
        if pred["captured"]:
            check(type(pred["clipped"]) is bool and type(pred["usable"]) is bool, "Missing capture review")
            scores["content_clipping_rate"].append(pred["clipped"])
        scores["scan_success"].append(pred["captured"] and pred["usable"] and not pred["clipped"])
        frames = pred.get("static_quads", [])
        if len(frames) >= 2:
            scores["static_corner_jitter"].append(mean(corner_error(a, b) for a, b in zip(frames, frames[1:])))
        if "ocr" in gold:
            transformed.append((gold["ocr"], pred["ocr"]))
    result = {key: average(scores[key]) for key in (
        "mask_iou", "quad_iou", "corner_error", "content_clipping_rate", "false_capture_rate",
        "static_corner_jitter", "scan_success")}
    result["support"] = {key: len(values) for key, values in scores.items()}
    result["transformed_ocr"] = ocr(transformed) if transformed else None
    return result


def extraction(pairs):
    fields, bins = defaultdict(Counter), defaultdict(list)
    valid = correct = answered = 0
    for gold, pred in pairs:
        expected = gold["fields"]
        check(isinstance(expected, dict), "Expected object reference")
        try:
            obj = json.loads(pred["raw"], parse_constant=invalid_json)
        except ValueError:
            obj = None
        valid += isinstance(obj, dict)
        abstain = pred["abstain"]
        check(type(abstain) is bool, "Invalid abstention")
        ok = not abstain and obj == expected
        correct += ok
        if not abstain:
            answered += 1
            confidence = pred["confidence"]
            check(0 <= confidence <= 1, "Invalid confidence")
            bins[min(9, int(confidence * 10))].append(confidence - int(ok))
        actual = obj if isinstance(obj, dict) and not abstain else {}
        for name in expected.keys() | actual.keys():
            c = fields[name]
            if name in expected and name in actual and actual[name] == expected[name]:
                c["tp"] += 1
            else:
                c["fp"] += name in actual
                c["fn"] += name in expected
    total = sum(fields.values(), Counter())
    tp = total["tp"]
    return {"precision": fraction(tp, tp + total["fp"]), "recall": fraction(tp, tp + total["fn"]),
            "macro_f1": average([2*c["tp"] / (2*c["tp"] + c["fp"] + c["fn"]) for c in fields.values()]),
            "exact_match": correct / len(pairs), "json_validity": valid / len(pairs),
            "ece_10": fraction(sum(abs(sum(v)) for v in bins.values()), answered),
            "coverage": answered / len(pairs), "abstention_rate": 1 - answered / len(pairs),
            "selective_accuracy": fraction(correct, answered)}


def invalid_json(*_):
    raise ValueError("Non-finite JSON number")


def retrieval_metrics(pairs):
    scores = defaultdict(list)
    for gold, pred in pairs:
        relevant, ranking = set(gold["relevant"]), pred["ranking"]
        check(len(set(ranking)) == len(ranking), "Duplicate retrieval IDs")
        if relevant:
            hits = [i for i, doc in enumerate(ranking, 1) if doc in relevant]
            scores["recall_at_5"].append(sum(i <= 5 for i in hits) / len(relevant))
            scores["mrr"].append(1 / hits[0] if hits else 0)
            dcg = sum(1 / math.log2(i + 1) for i in hits if i <= 5)
            scores["ndcg_at_5"].append(dcg / sum(1 / math.log2(i + 2) for i in range(min(5, len(relevant)))))
    return {k: average(scores[k]) for k in ("recall_at_5", "mrr", "ndcg_at_5")}


def rag(pairs):
    pairs = list(pairs)
    scores = defaultdict(list)
    cited = supported = 0
    for gold, pred in pairs:
        relevant, ranking, citations = set(gold["relevant"]), pred["ranking"], set(pred["citations"])
        cited += len(citations)
        supported += len(citations & relevant)
        check(type(pred["unsupported"]) is bool and type(pred["correct"]) is bool, "Missing answer review")
        ok = pred["correct"] and not pred["unsupported"] and (not relevant or bool(citations & relevant))
        scores["grounded_accuracy"].append(ok)
        scores[gold["language"]].append(ok)
        scores["unsupported_rate"].append(pred["unsupported"])
    result = {k: average(scores[k]) for k in (
        "grounded_accuracy", "unsupported_rate", "ar", "en")}
    result.update(retrieval_metrics(pairs))
    result["citation_precision"] = fraction(supported, cited)
    result["ar_minus_en"] = result["ar"] - result["en"] if scores["ar"] and scores["en"] else None
    return result
