# OCR validation on AraDegDoc-Bench

Two private Kaggle CPU jobs ran Tesseract 5.3.4 with the app's pinned Arabic
and English fast language files. Both processed the same 368 validation images
from 92 base documents with zero process failures. These are synthetic
validation data. No training or test-set access occurred.

[Dataset revision](https://huggingface.co/datasets/tahadhiab/aradegdoc-bench/tree/c035db5dcff8e1615f0f32c5a4916e3481c02789).
Parquet SHA-256 was `4339105f08eb81b7e7e617dfb9468fd7fbdc34fc537fcca74f73109c4adb354b`.

### Normalized field values found in the OCR transcript

Each cell gives hits / eligible labels. PSM 3 uses automatic segmentation.
PSM 6 assumes one text block. Each image is scored independently.
The diagnostic normalizes Unicode and decimal digits and drops punctuation
and spaces. Only string labels with at least three remaining characters count.
A substring can match the wrong field, particularly for amounts. This does
not measure structured extraction accuracy, CER, WER or the Android runtime.

| Level | PSM | Organization | Document ID | Raw date | Raw total |
|---|---:|---:|---:|---:|---:|
| L0 | 3 | 92 / 92 | 3 / 92 | 30 / 92 | 42 / 92 |
| L0 | 6 | 79 / 92 | 5 / 92 | 30 / 92 | 43 / 92 |
| L1 | 3 | 86 / 92 | 26 / 92 | 30 / 92 | 42 / 92 |
| L1 | 6 | 45 / 92 | 22 / 92 | 30 / 92 | 43 / 92 |
| L2 | 3 | 33 / 92 | 19 / 92 | 16 / 92 | 35 / 92 |
| L2 | 6 | 29 / 92 | 24 / 92 | 27 / 92 | 40 / 92 |
| L3 | 3 | 0 / 92 | 0 / 37 | 0 / 32 | 17 / 92 |
| L3 | 6 | 0 / 92 | 0 / 37 | 0 / 32 | 31 / 92 |

PSM 6 increased L3 total hits from 17 to 31 but reduced L1 organization hits
from 86 to 45. Neither recovered any eligible L3 identifier. No global
segmentation change was shipped. Review critical numbers against the source.

### Reproduce

Run [validation_ocr.py](validation_ocr.py) twice in separate private Kaggle CPU
sessions with internet access, Python, requests, pyarrow and Tesseract 5.3.4.
Set ARAVISION_PSM to 3 and 6 respectively. Compare validation_summary.json
only after checking the matching dataset and model hashes. The script uses
temporary storage and writes aggregate counts only. No GitHub or model token
is required. Keep test data sealed for a later preregistered comparison.
