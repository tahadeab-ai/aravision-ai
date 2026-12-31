"""Independent synthetic clean-line diagnostic. Run on Kaggle CPU."""
import hashlib
import json
import os
import subprocess
import tempfile
import time
import unicodedata
from pathlib import Path

from metrics import distance
from validation_ocr import DIRECTION, fetch, pins

LINES = {
    "ara": [
        "يرجى مراجعة الطلب قبل الإرسال",
        "وصلت الشحنة إلى المستودع صباح اليوم",
        "تم سداد المبلغ بالكامل",
        "نسخة محفوظة في سجل المعاملات",
        "تبدأ الدراسة في الأسبوع المقبل",
        "خدمات الصيانة وإصلاح الأجهزة",
        "رقم الحساب واسم المستفيد",
        "تاريخ الاستلام وتوقيع الموظف",
        "تقرير المصروفات الشهرية",
        "الكمية المطلوبة متوفرة في الفرع",
        "تحفظ الأوراق بعيدا عن الرطوبة",
        "مركز البحوث والابتكار",
    ],
    "eng": [
        "Please check the request before submission",
        "The shipment reached the warehouse this morning",
        "Payment received in full",
        "A copy is held in the transaction register",
        "Classes begin next week",
        "Maintenance and equipment repairs",
        "Account number and beneficiary name",
        "Date received and employee signature",
        "Monthly expense report",
        "The requested quantity is available locally",
        "Keep documents away from moisture",
        "Research and innovation centre",
    ],
}


def score(pairs):
    if not pairs or any(not ref.strip() for ref, _ in pairs):
        raise ValueError("Nonempty references required")
    result = {"lines": len(pairs)}
    for metric, units in [("cer", list), ("wer", str.split)]:
        errors = sum(distance(units(a), units(b)) for a, b in pairs)
        count = sum(len(units(a)) for a, _ in pairs)
        result[metric] = errors / count
        result[metric + "_errors"] = errors
        result[metric + "_units"] = count
    return result


def main():
    import requests
    from matplotlib import get_data_path
    from PIL import Image, ImageDraw, ImageFont, features

    if not features.check("raqm"):
        raise RuntimeError("Arabic shaping requires RAQM")
    mode = os.environ.get("CLEAN_PSM", "7")
    report = {"psm": mode, "pins": pins, "engine": subprocess.check_output(
        ["tesseract", "--version"], text=True).splitlines()[0],
        "corpus_sha256": hashlib.sha256(json.dumps(LINES).encode()).hexdigest()}
    with tempfile.TemporaryDirectory() as tmp, requests.Session() as session:
        folder = Path(tmp)
        font_path = Path(get_data_path()) / "fonts/ttf/DejaVuSans.ttf"
        report["font_sha256"] = hashlib.sha256(font_path.read_bytes()).hexdigest()
        for lang, lines in LINES.items():
            name = lang + ".traineddata"
            url = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/"
            if fetch(session, url + name, folder / name) != pins[lang]:
                raise ValueError("Model digest mismatch")
            pairs = []
            start = time.monotonic()
            for size in (32, 48):
                font = ImageFont.truetype(str(font_path), size)
                for ref in lines:
                    image = Image.new("L", (int(font.getlength(ref)) + 100, size * 3), 255)
                    ImageDraw.Draw(image).text((40, size // 2), ref, font=font, fill=0,
                                               direction="rtl" if lang == "ara" else "ltr")
                    image.save(folder / "line.png")
                    raw = subprocess.check_output(
                        ["tesseract", str(folder / "line.png"), "stdout", "--tessdata-dir",
                         tmp, "-l", lang, "--psm", mode], timeout=30, encoding="utf8",
                        env={**os.environ, "OMP_THREAD_LIMIT": "1"})
                    prediction = unicodedata.normalize("NFC", DIRECTION.sub("", raw)).strip()
                    pairs.append((ref, prediction))
            report[lang] = {**score(pairs), "elapsed_s": time.monotonic() - start}
    Path("clean_print.json").write_text(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
