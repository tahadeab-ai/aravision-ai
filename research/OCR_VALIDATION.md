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

Run [validation_ocr.py](validation_ocr.py) in separate private Kaggle CPU
sessions with internet access, Python, requests, pyarrow and Tesseract 5.3.4.
Set ARAVISION_PSM to 3, 4, 6 and 11 in separate runs. Compare validation_summary.json
only after checking the matching dataset and model hashes. The script uses
temporary storage and writes aggregate counts only. No GitHub or model token
is required. Keep test data sealed for a later preregistered comparison.


### Exact extraction and validation reuse

The earlier hit counts measure a different protocol. The [paired exact field
scores](ocr_results.json) compare 717fff5 and 462c4c6 on the same 368 synthetic
validation images (92 groups). The former scored zero normalized macro F1.
After handling direction marks and reversed labels, normalized macro F1 reached
0.3805, 0.3773, 0.2358 and 0.4432 for PSM 3, 4, 6 and 11 respectively.
PSM 11 reached 0.4419 normalized total F1. Review remains necessary.

A subsequent parser change handles a date preceding the identifier on mixed
RTL lines and paired labels before values. Regression cases exercise these
layouts, conflicting identifiers and unreadable date tokens. The reported
scores predate this change. No new corpus score is claimed. Validation informed
parser development, so use an independent split for acceptance. This diagnostic
does not establish Android behavior or character error rates.

## Clean print paired diagnostic

Private Kaggle CPU script aravision-clean-0744a22 versions 2 and 3. Run clean_print.py with CLEAN_PSM=7 and CLEAN_PSM=6. Both runs use identical model, font and corpus hashes in [results](clean_print_results.json). Pillow with RAQM renders 12 new phrases per language at 32 and 48 px in DejaVu Sans. Each image contains one line. Micro CER counts Unicode code points including spaces and WER uses whitespace tokens. Predictions strip surrounding whitespace and direction controls and use NFC.

| Language | PSM 7 CER | PSM 6 CER | WER for both |
|---|---:|---:|---:|
| Arabic | 46/656 (7.01%) | 19/656 (2.90%) | 6/106 (5.66%) |
| English | 0/820 | 0/820 | 0/122 |

Changing segmentation reduced Arabic character edits without reducing word edits. The comparison reuses the same lines, with one font and no camera distortion. It does not certify independent real-world accuracy or justify switching full-page receipt OCR to PSM 6.

## Field voting experiment

Run validation_ocr.py with ARAVISION_PSM=vote to compare Tesseract modes 11, 3 and 4 per image. Each mode supplies at most one reading per field. Ignore missing readings, keep the most frequent normalized value and abstain on ties. One uncontested reading is sufficient. Raw output preserves the first matching form in mode order.

Kaggle CPU runs aravision-ocr-69648c0 and aravision-vote-556f833 used 368 synthetic validation images from 92 groups with zero failed OCR calls. [Paired aggregate results](ocr_vote_results.json) use normalized F1.

| Field | PSM 11 | Vote |
|---|---:|---:|
| Date | 38.77% | 38.44% |
| Document ID | 30.70% | 21.25% |
| Total | 44.19% | 44.99% |
| Vendor | 64.90% | 65.35% |
| Macro | 44.64% | 42.51% |

Retain PSM 11 as the stronger research baseline. Minor gains on vendor and total do not compensate for the ID regression. The vote calls three processes per image. Different worker scheduling between runs prevents a controlled latency comparison. No production OCR change.

## Language pack comparison

Run validation_ocr.py with ARAVISION_PSM=11 and ARAVISION_OCR_PACK=best. Private Kaggle CPU run aravision-best-4876022 checked the two upstream Git blob IDs before use. The reproduction script now pins the observed SHA-256 digests in [the results](ocr_best_results.json). The dataset, segmentation mode and field parser match the fast PSM 11 baseline. Normalized macro F1 declined by 8.73 percentage points, so the application pack remains unchanged.

## Image and language order ablation

Private Kaggle CPU run aravision-variants-5b02b2a launched three validation_ocr.py processes concurrently with ARAVISION_PSM=11, fast packs and ARAVISION_IMAGE_VARIANT set to original, en_first or upscale. The last arm converts to grayscale, applies autocontrast and resizes with Lanczos to twice the original dimensions capped at 3000 pixels on the longest edge. Measured time includes preprocessing. Each arm had 368 images from 92 groups and zero process failures. See [aggregates](ocr_variant_results.json). No independent test split was used.

## Grouped field routing

Run field_routes.py on Kaggle CPU alongside metrics.py and validation_ocr.py. Private run aravision-routes-e08cf37 evaluated the same 368 validation images. It sorts 92 base document IDs by SHA-256 and assigns every fourth group to one fold. For each field, the other 69 groups select a mode and optional fallback by normalized F1. A fallback fills missing readings only. The first option wins ties. All predictions are scored once on their respective 23 held-out groups. No final test split is accessed. Previous work on this validation set informed the candidate list.

In [the aggregate output](field_routes_results.json), mode indices 0, 1 and 2 denote original PSM 11, original PSM 3 and resized PSM 11. Each pair gives primary and fallback, with null disabling fallback. The observed recall gain came with lower precision. Multiple passes increase computational cost. Do not infer performance of a single fixed production router.
