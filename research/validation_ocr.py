"""CPU-only diagnostic on development validation data. No test split access."""

import hashlib
import json
import math
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import unicodedata
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from statistics import mean

from metrics import check, field_metrics, text

rev = "c035db5dcff8e1615f0f32c5a4916e3481c02789"
pins = {
    "ara": "e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729",
    "eng": "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
}


def fetch(session, url, path):
    digest = hashlib.sha256()
    with session.get(url, stream=True, timeout=90) as r:
        r.raise_for_status()
        with path.open("wb") as f:
            for block in r.iter_content(1024 * 256):
                digest.update(block)
                f.write(block)
    return digest.hexdigest()


# The extractor sees only OCR output and matches entire labelled lines.
LABELS = {
    "vendor_or_org": r"vendor|issuer|merchant|company|organization|المورد|الشركة|المؤسسة|البائع|الجهة",
    "document_id": r"(?:invoice|document|receipt)\s*(?:id|number|no\.?|#)|رقم\s*(?:الفاتورة|المستند|الإيصال)",
    "date_raw": r"(?:issue |invoice )?date|التاريخ|تاريخ\s*(?:الإصدار|الفاتورة)",
    "total_raw": r"(?:grand |invoice |net )?total(?: amount)?|الإجمالي|الاجمالي|المجموع الكلي",
}
PATTERNS = {
    key: re.compile(
        rf"(?:{label})(?:\s*/\s*(?:{label}))?(?:\s*[:：=]\s*|\s+)(.+)",
        re.IGNORECASE,
    )
    for key, label in LABELS.items()
}
AMOUNT = re.compile(
    r"(?:(?:SAR|USD|YER)\s+)?\d+(?:[.,٬٫]\d+)*(?:\s+(?:SAR|USD|YER|ريال يمني|ريال سعودي|دولار))?",
    re.IGNORECASE,
)


DIRECTION = re.compile(r"[\u061c\u200e\u200f\u202a-\u202e\u2066-\u2069]")
TOTAL_LABEL = r"(?:total|الإجمالي|الاجمالي)(?:\s*/\s*(?:total|الإجمالي|الاجمالي))?"
REVERSED_TOTAL = re.compile(rf"(.+?)\s*[:：]\s*{TOTAL_LABEL}", re.I)
FORWARD_TOTAL = re.compile(rf"{TOTAL_LABEL}\s*[:：]\s*(.+)", re.I)
# Two separate labelled fields can share a line in mixed-direction OCR.
ID_TOKEN = r"[\w./-]+"
DATE_TOKEN = r"\d{1,4}[-/.]\d{1,2}[-/.]\d{1,4}"
# Require a field boundary, even when RTL reordering moves an ID after a date.
REVERSED_ID = re.compile(
    rf"(?:^|/\s+|\s{{2,}})({ID_TOKEN})\s*[:：]\s*(?:{LABELS['document_id']})\b", re.I
)
REVERSED_DATE = re.compile(
    rf"(?<!\S)({DATE_TOKEN})\s*[:：]\s*(?:{LABELS['date_raw']})\b", re.I
)
# A bidi mark can move the separator to the other side of the English cue.
PREFIX_DATE = re.compile(rf"(?<!\S)[:：]date\s+({DATE_TOKEN})(?!\S)", re.I)


def extract_fields(transcript):
    values = defaultdict(set)
    for line in transcript.splitlines():
        line = DIRECTION.sub("", line).strip()
        total = REVERSED_TOTAL.fullmatch(line) or FORWARD_TOTAL.fullmatch(line)
        if total and AMOUNT.fullmatch(total[1].strip()):
            values["total_raw"].add(total[1].strip())
        for name, cue in (
            ("document_id", REVERSED_ID),
            ("date_raw", REVERSED_DATE),
            ("date_raw", PREFIX_DATE),
        ):
            for match in cue.finditer(line):
                values[name].add(match[1])
        for name, pattern in PATTERNS.items():
            match = pattern.fullmatch(line.strip())
            if not match:
                continue
            value = match[1].strip()
            # A dangling label separator is not a field value.
            if value.startswith("/"):
                continue
            if name == "total_raw" and not AMOUNT.fullmatch(value):
                continue
            values[name].add(value)
    return {
        key: next(iter(items)) if len(items) == 1 else None
        for key, items in values.items()
    }


def normalized(value):
    if value is None:
        return None
    value = DIRECTION.sub("", text(value)).casefold()
    return "".join(str(unicodedata.decimal(c)) if c.isdecimal() else c for c in value)


def consensus(transcripts):
    """Use the most frequent normalized reading. Abstain on conflicting ties."""
    rows = [extract_fields(t) for t in transcripts]
    result = {}
    for field in LABELS:
        values = [row[field] for row in rows if row.get(field)]
        counts = Counter(normalized(value) for value in values)
        top = counts.most_common(2)
        if not top or (len(top) == 2 and top[0][1] == top[1][1]):
            continue
        result[field] = next(value for value in values if normalized(value) == top[0][0])
    return result


def score(samples):
    raw, clean = [], []
    for labels, transcript in samples:
        gold = {
            k: labels[k]
            for k in LABELS
            if k in labels
            and (
                labels[k] is None or (isinstance(labels[k], str) and labels[k].strip())
            )
        }
        observed = consensus(transcript) if isinstance(transcript, list) else extract_fields(transcript)
        pred = {key: observed.get(key) for key in gold}
        raw.append((gold, pred))
        clean.append(
            tuple({k: normalized(v) for k, v in row.items()} for row in (gold, pred))
        )
    return {"raw": field_metrics(raw), "normalized": field_metrics(clean)}


def run(tmp, psm, collect=None):
    import pyarrow.parquet as pq
    import requests
    from requests.adapters import HTTPAdapter
    from urllib3.util.retry import Retry

    session = requests.Session()
    session.mount(
        "https://",
        HTTPAdapter(
            max_retries=Retry(
                total=3, backoff_factor=2, status_forcelist=[429, 502, 503, 504]
            )
        ),
    )
    variant = os.environ.get("ARAVISION_IMAGE_VARIANT", "original")
    check(variant in ("original", "en_first", "upscale"), "Unsupported image variant")
    languages = "eng+ara" if variant == "en_first" else "ara+eng"
    report = {
        "variant": variant,
        "psm": [11, 3, 4] if psm == "vote" else int(psm),
        "dataset_rev": rev,
        "split": "validation",
        "corpus": "synthetic",
        "pins": pins,
    }
    root = Path(tmp)
    best = os.environ.get("ARAVISION_OCR_PACK", "fast") == "best"
    if best:
        report["pack"] = "tessdata_best@62367fe704461011109aafb29855b0ebb74b6f3d"
        report["pins"] = {}
    data = root / "val.parquet"
    report["sha256"] = fetch(
        session,
        "https://huggingface.co/datasets/tahadhiab/aradegdoc-bench/resolve/"
        + rev
        + "/data/val-00000-of-00001.parquet",
        data,
    )
    check(
        report["sha256"]
        == "4339105f08eb81b7e7e617dfb9468fd7fbdc34fc537fcca74f73109c4adb354b",
        "Wrong dataset hash",
    )
    check(data.stat().st_size == 86310312, "Wrong dataset size")
    table = pq.ParquetFile(data)
    check(table.metadata.num_rows == 368, "Wrong row count")
    meta = table.read(
        columns=["sample_id", "base_doc_id", "degradation_level", "license"]
    ).to_pylist()
    check(len({r["sample_id"] for r in meta}) == len(meta), "Duplicate ID")
    check(
        all(r["base_doc_id"] and r["license"] for r in meta), "Missing group or license"
    )
    levels = defaultdict(set)
    for row in meta:
        levels[row["base_doc_id"]].add(row["degradation_level"])
    check(
        len(levels) == 92 and all(len(items) == 4 for items in levels.values()),
        "Incomplete base families",
    )
    report.update(rows=len(meta), groups=len({r["base_doc_id"] for r in meta}))
    Path("validation_inventory.json").write_text(json.dumps(report))
    if not shutil.which("tesseract"):
        raise RuntimeError("Tesseract unavailable on this runner")
    report["engine"] = subprocess.check_output(
        ["tesseract", "--version"], text=True
    ).splitlines()[0]
    for lang, sha in pins.items():
        name = lang + ".traineddata"
        if best:
            expected = {'ara': 'ab9d157d8e38ca00e7e39c7d5363a5239e053f5b0dbdb3167dde9d8124335896', 'eng': '8280aed0782fe27257a68ea10fe7ef324ca0f8d85bd2fd145d1c2b560bcb66ba'}
            url = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_best/62367fe704461011109aafb29855b0ebb74b6f3d/"
            report["pins"][lang] = fetch(session, url + name, root / name)
            check(report["pins"][lang] == expected[lang], "Wrong best model hash")
            continue
        check(
            fetch(
                session,
                "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/"
                + name,
                root / name,
            )
            == sha,
            "Wrong language model hash",
        )
    samples = defaultdict(list)
    elapsed = []
    failed = 0
    for batch in table.iter_batches(
        batch_size=4, columns=["image", "ground_truth_json", "degradation_level", "sample_id", "base_doc_id"]
    ):
        for r in batch.to_pylist():
            gold = json.loads(r["ground_truth_json"])
            start = time.monotonic()
            image_bytes = r["image"]["bytes"]
            if variant == "upscale":
                from io import BytesIO
                from PIL import Image, ImageOps

                with Image.open(BytesIO(image_bytes)) as source:
                    gray = ImageOps.autocontrast(source.convert("L"))
                    scale = min(2.0, 3000 / max(gray.size))
                    resized = gray.resize(tuple(round(v * scale) for v in gray.size), Image.Resampling.LANCZOS)
                    stream = BytesIO()
                    resized.save(stream, format="PNG")
                    image_bytes = stream.getvalue()

            def read_mode(mode, image=image_bytes):
                try:
                    result = subprocess.run(
                        ["tesseract", "stdin", "stdout", "--tessdata-dir", tmp,
                         "-l", languages, "--psm", mode],
                        input=image, stdout=subprocess.PIPE,
                        stderr=subprocess.DEVNULL, timeout=45, check=True,
                    )
                    return result.stdout.decode("utf8")
                except (subprocess.SubprocessError, UnicodeError):
                    return None

            if psm == "vote":
                with ThreadPoolExecutor(max_workers=3) as pool:
                    results = list(pool.map(read_mode, ("11", "3", "4")))
                failed += sum(item is None for item in results)
                observed = [item or "" for item in results]
            else:
                observed = read_mode(psm)
                failed += int(observed is None)
                observed = observed or ""
            elapsed.append((time.monotonic() - start) * 1000)
            if collect is not None:
                collect(r["sample_id"], r["base_doc_id"], gold, observed)
            samples[r["degradation_level"]].append((gold, observed))
    peak = None
    if sys.platform == "linux":
        import resource

        peak = resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss / 1024
    report.update(
        failures=failed,
        field_extractor="bilingual_vote_v1" if psm == "vote" else "bilingual_labels_v2",
        by_level={level: score(rows) for level, rows in samples.items()},
        all_levels=score([sample for rows in samples.values() for sample in rows]),
        latency_ms={
            "n": len(elapsed),
            "mean": mean(elapsed),
            "p95": sorted(elapsed)[math.ceil(0.95 * len(elapsed)) - 1],
        },
        child_peak_mib=peak,
        unavailable="CER, WER and reading order need full transcripts and reading-order references",
    )
    Path("validation_summary.json").write_text(
        json.dumps(report, sort_keys=True, allow_nan=False)
    )


if __name__ == "__main__":
    os.environ["OMP_THREAD_LIMIT"] = "1"
    mode = os.environ.get("ARAVISION_PSM", "3")
    check(mode in {"3", "4", "6", "11", "vote"}, "Unsupported segmentation mode")
    with tempfile.TemporaryDirectory() as folder:
        run(folder, mode)
