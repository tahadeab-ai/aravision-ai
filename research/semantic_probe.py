"""Bilingual synthetic diagnostic for private Kaggle CPU execution."""
import hashlib
import json
import re
import sqlite3
import statistics
import time
from pathlib import Path

from metrics import retrieval_metrics
from retrieval import fuse

# Fictional passage, Arabic question, English question.
CASES = [
    ("فاتورة استهلاك الكهرباء لشهر مارس", "كم دفعت مقابل الطاقة المنزلية", "March power bill"),
    ("إشعار سداد رسوم المياه لشهر مارس", "فاتورة المياه", "water utility payment"),
    ("وثيقة تأمين المركبة تنتهي في يونيو", "متى ينتهي تأمين السيارة", "car insurance expiry"),
    ("عقد إيجار الشقة لمدة سنة ينتهي في أغسطس", "نهاية إيجار الشقة", "when must I renew my apartment lease"),
    ("تذكرة رحلة الطيران إلى القاهرة مساء الخميس", "موعد السفر بالطائرة", "flight to Cairo"),
    ("كشف حساب بنكي يوضح الرصيد المتاح", "كم لدي في المصرف", "bank statement balance"),
    ("تقرير فحص النظر وقياس حدة الإبصار", "نتيجة فحص العيون", "eye exam report"),
    ("شهادة إتمام دورة الإسعافات الأولية", "إثبات التدريب على إسعاف المصابين", "first aid training certificate"),
    ("Dental clinic appointment on Tuesday morning", "موعد طبيب الأسنان", "when do I see the dentist"),
    ("Laptop warranty covers repairs for two years", "ضمان الحاسوب المحمول", "laptop repairs coverage"),
    ("Tuition receipt for the spring semester", "إيصال الرسوم الدراسية", "proof I paid for college"),
    ("Railway booking from Oxford to London", "حجز القطار إلى لندن", "train tickets to London"),
    ("Salary slip with pension deductions for March", "قسيمة الراتب", "my monthly wages after deductions"),
    ("Hotel reservation with breakfast included", "هل يشمل حجز الفندق الفطور", "hotel breakfast"),
    ("Blood test results for fasting glucose", "تحليل السكر الصائم", "lab report for blood sugar"),
    ("Vehicle maintenance invoice for brake replacement", "تكلفة إصلاح مكابح السيارة", "invoice for new brakes"),
]
NEGATIVES = ["عقد بيع المزرعة", "طلب تجديد جواز السفر", "bicycle repair receipt", "passport application"]
CHALLENGE = [
    ("فاتورة الإنترنت لشهر مايو", "اشتراك الشبكة في مايو", "May broadband bill"),
    ("فاتورة الإنترنت لشهر يوليو", "اشتراك الشبكة في يوليو", "July broadband bill"),
    ("موعد عيادة القلب يوم السبت", "زيارة طبيب القلب السبت", "Saturday cardiology visit"),
    ("موعد عيادة القلب يوم الأحد", "زيارة طبيب القلب الأحد", "Sunday cardiology visit"),
    ("Parcel delivery reference ZX120", "شحنة ZX120", "tracking code ZX120"),
    ("Parcel delivery reference ZX102", "شحنة ZX102", "tracking code ZX102"),
    ("Home insurance policy for flood damage", "تأمين المنزل ضد الفيضانات", "home flood coverage"),
    ("Home insurance policy for fire damage", "تأمين المنزل ضد الحريق", "home fire coverage"),
]
ABSENT = ["فاتورة الإنترنت لشهر يونيو", "موعد عيادة القلب يوم الجمعة", "شحنة ZX121",
          "تأمين ضد الزلازل", "August broadband bill", "Monday cardiology visit",
          "tracking code ZX103", "home theft coverage"]
MODELS = {
    "e5": ("intfloat/multilingual-e5-small", "614241f622f53c4eeff9890bdc4f31cfecc418b3",
           "dd476dd0c2514e9b9be83aeb3853fac0763e0bdf4a71645407587d77c48a2d88",
           "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39"),
    "mini": ("sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2", "e8f8c211226b894fcb81acc59f3b34ba3efd5f42",
             "783fea82d71a58179b830a4dbd2d58447e640609e98eedf9ffa12622d375a672",
             "2c3387be76557bd40970cec13153b3bbf80407865484b209e655e5e4729076b8"),
}


def lexical(docs, questions):
    db = sqlite3.connect(":memory:")
    try:
        db.execute("CREATE VIRTUAL TABLE page_search USING fts5(pageId UNINDEXED, documentId UNINDEXED, body)")
        db.executemany("INSERT INTO page_search VALUES(?,?,?)", [(i, i, d) for i, d in enumerate(docs)])
        ranks = []
        for q in questions:
            terms = re.findall(r"[^\W_]+", q[:256])[:12]
            expr = " OR ".join(f'"{w}"*' for w in terms)
            ranks.append([r[0] for r in db.execute(
                "SELECT pageId FROM page_search WHERE page_search MATCH ? ORDER BY bm25(page_search),pageId LIMIT 30",
                (expr,))] if terms else [])
        return ranks
    finally:
        db.close()


def summary(ranks):
    n = 2 * len(CASES)
    if len(ranks) != n + len(NEGATIVES):
        raise ValueError("Incomplete query set")
    groups = {"all": range(n), "ar": range(0, n, 2), "en": range(1, n, 2),
              "cross": [i for i in range(n) if (i % 2 == 0) != (i // 2 < 8)]}
    scores = {k: retrieval_metrics([({"relevant": [i // 2]}, {"ranking": ranks[i]}) for i in ids])
              for k, ids in groups.items()}
    scores["negative_nonempty"] = sum(bool(r) for r in ranks[n:])
    return scores


def challenge(encode, calibration):
    import numpy as np

    # Fix the rejection threshold on the first corpus only. Never tune on CHALLENGE.
    cutoff = float(max(calibration))
    docs = [r[0] for r in CHALLENGE]
    qs = [q for row in CHALLENGE for q in row[1:]] + ABSENT
    index = np.stack([encode(d, "passage") for d in docs])
    scores = np.stack([index @ encode(q, "query") for q in qs])
    results = {"cutoff": cutoff}
    raw = np.argsort(-scores, axis=1, kind="stable").tolist()
    gated = [rank if float(s[rank[0]]) > cutoff else [] for rank, s in zip(raw, scores)]
    n = len(qs) - len(ABSENT)
    for label, ranks in [("bm25", lexical(docs, qs)), ("cosine", raw), ("gated", gated)]:
        results[label] = {
            "correct_first": sum(r[:1] == [i // 2] for i, r in enumerate(ranks[:n])),
            "accepted_positive": sum(bool(r) for r in ranks[:n]),
            "accepted_negative": sum(bool(r) for r in ranks[n:]),
        }
    return results


def probe(name, docs, questions, bm25):
    import numpy as np
    import onnxruntime as ort
    import requests
    from tokenizers import Tokenizer

    repo, rev, weights, tokens = MODELS[name]

    def fetch(filename, digest):
        path = Path("/tmp") / (name + filename.split("/")[-1])
        with requests.get(f"https://huggingface.co/{repo}/resolve/{rev}/{filename}", stream=True,
                          timeout=(20, 150)) as response:
            if response.status_code != 200:
                raise RuntimeError(f"HTTP {response.status_code} for {filename}")
            h = hashlib.sha256()
            with path.open("wb") as out:
                for block in response.iter_content(1048576):
                    h.update(block)
                    out.write(block)
            if h.hexdigest() != digest:
                raise ValueError("Asset digest mismatch")
        return path

    model = fetch("onnx/model_qint8_avx512_vnni.onnx", weights)
    tokenizer = fetch("tokenizer.json", tokens)
    tok = Tokenizer.from_file(str(tokenizer))
    tok.enable_truncation(max_length=128)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    session = ort.InferenceSession(str(model), options, providers=["CPUExecutionProvider"])

    def encode(text, role):
        row = tok.encode((role + ": " if name == "e5" else "") + text)
        arrays = {"input_ids": row.ids, "attention_mask": row.attention_mask, "token_type_ids": row.type_ids}
        feed = {x.name: np.asarray([arrays[x.name]], dtype=np.int64) for x in session.get_inputs()}
        values = session.run(None, feed)[0][0]
        v = values[np.asarray(row.attention_mask, dtype=bool)].mean(axis=0)
        if v.shape != (384,) or not np.isfinite(v).all() or np.linalg.norm(v) == 0:
            raise ValueError("Invalid embedding")
        return v / np.linalg.norm(v)

    encode("warm up", "query")
    index = np.stack([encode(d, "passage") for d in docs])
    timings, semantic, maxima = [], [], []
    for q in questions:
        start = time.perf_counter()
        scores = index @ encode(q, "query")
        semantic.append(np.argsort(-scores, kind="stable").tolist())
        timings.append(1000 * (time.perf_counter() - start))
        maxima.append(float(scores.max()))
    # Separate SQLite diagnostic. Do not include indexing in the historical NumPy timing.
    from semantic_index import Index, Page
    pages = [Page("fixture", str(i), "v1", doc, True, False) for i, doc in enumerate(docs)]
    allowed = {page.key for page in pages}
    store = Index(":memory:", f"{repo}@{rev}:{weights}:{tokens}:mean128")
    try:
        start = time.perf_counter()
        store.sync(pages, lambda text: encode(text, "passage").tolist())
        index_ms = 1000 * (time.perf_counter() - start)
        def unchanged(_):
            raise AssertionError("Unexpected re-encoding")

        store.sync(pages, unchanged)
        sqlite_ranks, lookup_ms = [], []
        for q in questions:
            start = time.perf_counter()
            hits = store.search(encode(q, "query").tolist(), allowed, len(pages))
            lookup_ms.append(1000 * (time.perf_counter() - start))
            sqlite_ranks.append([int(key[1]) for key, _ in hits])
    finally:
        store.close()
    from retrieval_calibration import run
    return {"calibration": run(encode),
            "cosine": summary(semantic), "rrf": summary([fuse(a, b) for a, b in zip(bm25, semantic)]),
            "sqlite_index": {"cosine": summary(sqlite_ranks), "index_ms": index_ms,
                             "median_ms": statistics.median(lookup_ms), "unchanged_reencodes": 0},
            "challenge": challenge(encode, maxima[-len(NEGATIVES):]),
            "bytes": model.stat().st_size + tokenizer.stat().st_size,
            "median_ms": statistics.median(timings), "ort": ort.__version__, "revision": rev}


def main():
    if not Path("/kaggle/working").exists():
        raise RuntimeError("Run in Kaggle")
    docs = [row[0] for row in CASES]
    questions = [q for row in CASES for q in row[1:]] + NEGATIVES
    bm25 = lexical(docs, questions)
    report = {"bm25": summary(bm25), "sqlite": sqlite3.sqlite_version,
              "challenge_hash": hashlib.sha256(json.dumps([CHALLENGE, ABSENT]).encode()).hexdigest(),
              "fixture": hashlib.sha256(json.dumps([CASES, NEGATIVES]).encode()).hexdigest()}
    for name in MODELS:
        try:
            report[name] = probe(name, docs, questions, bm25)
        except Exception as exc:  # noqa: BLE001 - isolate encoders, fail the combined run below
            report[name] = {"error": type(exc).__name__, "message": str(exc).split("https:")[0][:160]}
        Path("semantic.json").write_text(json.dumps(report, indent=2, allow_nan=False))
        print(name, report[name].get("message", "complete"), flush=True)
    if any("error" in report[n] for n in MODELS):
        raise RuntimeError("Incomplete evaluation")


if __name__ == "__main__":
    main()
