"""CPU-only diagnostic on held-out synthetic validation. No fitting, tuning or test access."""
import os, json, tempfile, hashlib, shutil, subprocess, unicodedata
from pathlib import Path
from collections import defaultdict
import requests
import pyarrow.parquet as pq
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

os.environ["OMP_THREAD_LIMIT"] = "1"
rev = "c035db5dcff8e1615f0f32c5a4916e3481c02789"
pins = {"ara":"e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729",
        "eng":"7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"}
session = requests.Session()
session.mount("https://", HTTPAdapter(max_retries=Retry(total=3,backoff_factor=2,status_forcelist=[429,502,503,504])))
def fetch(url, path):
    digest = hashlib.sha256()
    with session.get(url,stream=True,timeout=90) as r:
        r.raise_for_status()
        with path.open("wb") as f:
            for block in r.iter_content(1024*256):
                digest.update(block)
                f.write(block)
    return digest.hexdigest()

def norm(s):
    value = unicodedata.normalize("NFKC",s).casefold()
    return "".join(str(unicodedata.decimal(c)) if c.isdecimal() else c for c in value if c.isalnum())

psm = os.environ.get("ARAVISION_PSM", "3")
assert psm in ("3", "6")
report = {"psm":int(psm), "dataset_rev":rev, "split":"val", "pins":pins}
with tempfile.TemporaryDirectory() as tmp:
    root=Path(tmp)
    data=root/"val.parquet"
    report["sha256"]=fetch("https://huggingface.co/datasets/tahadhiab/aradegdoc-bench/resolve/"+rev+"/data/val-00000-of-00001.parquet",data)
    assert report["sha256"] == "4339105f08eb81b7e7e617dfb9468fd7fbdc34fc537fcca74f73109c4adb354b"
    assert data.stat().st_size == 86310312
    table=pq.ParquetFile(data)
    assert table.metadata.num_rows == 368
    meta=table.read(columns=["sample_id","base_doc_id","degradation_level","license"]).to_pylist()
    assert len(set(r["sample_id"] for r in meta)) == len(meta)
    assert all(r["base_doc_id"] and r["license"] for r in meta)
    report.update(rows=len(meta),groups=len(set(r["base_doc_id"] for r in meta)))
    Path("validation_inventory.json").write_text(json.dumps(report))
    if not shutil.which("tesseract"):
        raise RuntimeError("Tesseract unavailable on this runner")
    report["engine"]=subprocess.check_output(["tesseract","--version"],text=True).splitlines()[0]
    for lang,sha in pins.items():
        name=lang+".traineddata"
        assert fetch("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/"+name,root/name)==sha
    counts=defaultdict(lambda: defaultdict(lambda:[0,0]))
    failed=0
    for batch in table.iter_batches(batch_size=4,columns=["image","ground_truth_json","degradation_level"]):
        for r in batch.to_pylist():
            gold=json.loads(r["ground_truth_json"])
            try:
                result=subprocess.run(["tesseract","stdin","stdout","--tessdata-dir",tmp,"-l","ara+eng","--psm",psm],
                    input=r["image"]["bytes"],stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,timeout=45,check=True)
                observed=norm(result.stdout.decode("utf8"))
            except (subprocess.SubprocessError,UnicodeError):
                failed+=1
                observed=""
            for field in ["vendor_or_org","document_id","date_raw","total_raw"]:
                value=gold.get(field)
                if not isinstance(value,str) or len(norm(value))<3:
                    continue
                counter=counts[r["degradation_level"]][field]
                counter[0]+=int(norm(value) in observed)
                counter[1]+=1
    report.update(normalized_substring_hits_and_support=counts, failures=failed)
    Path("validation_summary.json").write_text(json.dumps(report,sort_keys=True))
