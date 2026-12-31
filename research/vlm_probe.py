"""Small private Kaggle CPU smoke test of the app's pinned Q4 vision assets."""
import hashlib
import json
import os
import re
import subprocess
import tarfile
import time
from pathlib import Path

BASE = "https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf/resolve/a0c8d4df9b79db569781b8d1e9b368a4b6dc7457/"
BIN = "https://github.com/ggml-org/llama.cpp/releases/download/b13747/llama-b13747-bin-ubuntu-x64.tar.gz"
ROOT = Path("/tmp/ara-probe")
TEMPLATE = ("{% for m in messages %}<|im_start|>{{ m.role }}\n{{ m.content }}<|im_end|>\n{% endfor %}"
            "{% if add_generation_prompt %}<|im_start|>assistant\n<think>\n\n</think>\n\n{% endif %}")


def asset(url, expected):
    import requests

    path = ROOT / url.split("/")[-1]
    h = hashlib.sha256()
    with requests.get(url, stream=True, timeout=(20, 240)) as r:
        if r.status_code != 200:
            raise RuntimeError(f"{path.name} HTTP {r.status_code}")
        with path.open("wb") as f:
            for block in r.iter_content(1024 * 1024):
                h.update(block)
                f.write(block)
    if h.hexdigest() != expected:
        raise ValueError(path.name)
    print("verified", path.name, flush=True)
    return path


FIXTURES = (("120.00", "18.00", "138.00"), ("54.00", "2.70", "56.70"), ("80.00", "8.00", None))
AMOUNT = r"[0-9]{1,12}\.[0-9]{2}"
TOTAL = re.compile(rf"(?:grand\s+)?total\s*[:=]?\s*({AMOUNT})", re.I)


def verify_total(candidate, transcript):
    """Strict English smoke-test guard. Never infer a value from the reference."""
    if len(transcript) > 2048 or len(transcript.splitlines()) > 24:
        return None, "REQUIRES_REVIEW"
    values = set()
    for line in transcript.splitlines():
        line = line.strip()
        if match := TOTAL.fullmatch(line):
            values.add(match[1])
        elif re.search(r"\btotal\b", line, re.I):
            return None, "REQUIRES_REVIEW"
    if len(values) > 1:
        return None, "CONFLICT"
    if not values:
        return None, "NOT_FOUND" if candidate == "NONE" and transcript.strip() else "REQUIRES_REVIEW"
    if not re.fullmatch(AMOUNT, candidate) or candidate not in values:
        return None, "REQUIRES_REVIEW"
    return candidate, "FOUND"


def evaluate(expected, response, transcript):
    value, status = verify_total(response, transcript)
    return dict(expected=expected or "NONE", response=response[:300], exact=response == (expected or "NONE"),
                guarded=value, status=status, guarded_exact=value == expected,
                requires_review=status != "FOUND")


def summarize(rows):
    missing = [r for r in rows if r["expected"] == "NONE"]
    present = [r for r in rows if r["expected"] != "NONE"]
    return dict(samples=len(rows), missing=len(missing), present=len(present),
                raw_exact=sum(r["exact"] for r in rows),
                guarded_exact=sum(r["guarded_exact"] for r in rows),
                raw_false_answers=sum(r["response"] != "NONE" for r in missing),
                guarded_false_answers=sum(r["guarded"] is not None for r in missing),
                guarded_missed_present=sum(r["guarded"] is None for r in present),
                review_count=sum(r["requires_review"] for r in rows),
                verification="Separate unconditioned transcription prompt, same model. Errors may correlate.",
                scope="Synthetic English CPU smoke test. Guarded exact scores null as abstention on missing fields.")


def main():
    from PIL import Image, ImageDraw, ImageFont

    if not Path("/kaggle/working").exists():
        raise RuntimeError("Kaggle only")
    ROOT.mkdir(exist_ok=True)
    archive = asset(BIN, "7a46323aa9dd745e374e3f9a99ea2e0a078cd0e28101452f4d1077999b74faad")
    with tarfile.open(archive) as tar:
        tar.extractall(ROOT, filter="data")
    exe = next(ROOT.rglob("llama-mtmd-cli"))
    env = dict(os.environ, LD_LIBRARY_PATH=str(exe.parent))
    subprocess.run([exe, "--version"], env=env, check=True, timeout=30)
    model = asset(BASE + "aradegdoc-vlm-2b-Q4_K_M.gguf",
                  "8ff02f88297a98277fcdd1e24de189a2dc4374ab64f7a30d8d6e8e8523de0839")
    proj = asset(BASE + "mmproj-aradegdoc-vlm-2b-f16.gguf",
                 "b556f18de1239d806dd91fea86df385d17951a682e6455e5b1e75554c7eb1bf2")
    rows = []
    font = ImageFont.load_default(size=30)
    for i, (subtotal, tax, total) in enumerate(FIXTURES):
        image = Image.new("RGB", (640, 384), "white")
        text = f"INVOICE  No. {721+i}\n\nSubtotal     {subtotal}\nTax             {tax}"
        if total:
            text += f"\nTOTAL        {total}"
        ImageDraw.Draw(image).multiline_text((45, 35), text, font=font, fill="black", spacing=12)
        path = ROOT / "fixture.png"
        image.save(path)

        def infer(prompt, budget):
            start = time.perf_counter()
            run = subprocess.run([exe, "-m", model, "--mmproj", proj, "--image", path,
                                  "--jinja", "--chat-template", TEMPLATE,
                                  "-p", prompt, "-n", str(budget), "--temp", "0.0", "-t", "2"],
                                 env=env, text=True, capture_output=True, timeout=240)
            if run.returncode:
                raise RuntimeError(run.stderr[-800:])
            output = re.sub(r"\x1b\[[0-9;]*m", "", run.stdout).strip()
            return output, time.perf_counter() - start

        response, elapsed = infer(
            "Read only the printed TOTAL. Output only the decimal number or NONE if missing. Do not calculate.", 32)
        transcript, verification_seconds = infer(
            "Transcribe the visible text exactly, one printed line per line. Do not add or calculate anything.", 128)
        row = evaluate(total, response, transcript)
        row.update(seconds=elapsed, verification_seconds=verification_seconds,
                   transcription=transcript[:2048], image_sha256=hashlib.sha256(path.read_bytes()).hexdigest())
        rows.append(row)
        print(rows[-1], flush=True)
        Path("vlm.json").write_text(json.dumps(rows, indent=2))
        Path("vlm_metrics.json").write_text(json.dumps(summarize(rows), indent=2))


if __name__ == "__main__":
    main()
