0# AraVision AI · v1.2.0

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0)
[![Android CI](https://github.com/tahadeab-ai/aravision-ai/actions/workflows/android.yml/badge.svg)](https://github.com/tahadeab-ai/aravision-ai/actions/workflows/android.yml)
[![Security Scan](https://github.com/tahadeab-ai/aravision-ai/actions/workflows/security.yml/badge.svg)](https://github.com/tahadeab-ai/aravision-ai/actions/workflows/security.yml)
[![Latest Release](https://img.shields.io/github/v/release/tahadeab-ai/aravision-ai?color=22c55e&label=release)](https://github.com/tahadeab-ai/aravision-ai/releases/tag/v1.2.0)
[![HF Models](https://img.shields.io/badge/%F0%9F%A4%97%20HF-YOLO11n--seg%20%7C%20AraDegDoc-yellow)](https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn)
[![OTA Registry](https://img.shields.io/badge/OTA_Registry-model--v1.0.7-6366F1)](https://github.com/tahadeab-ai/edge-modelops-registry)

Scan Arabic and English documents, find text across your library, and annotate PDFs on Android. Document processing runs on your device.

امسح مستنداتك بالعربية والإنجليزية، وابحث في نصوصها، وأضف ملاحظاتك إلى ملفات PDF. تتم المعالجة على جهازك.

**[Download APK · تحميل التطبيق](https://github.com/tahadeab-ai/aravision-ai/releases/download/v1.2.0/AraVision-AI-1.2.0-arm64.apk)** · Android 8.0+ · ARM64 · 38.45 MB · [Installation](#installation--quickstart)

## Screenshots · صور التطبيق

| Home · الرئيسية | Library · المكتبة | Tools · الأدوات |
| :---: | :---: | :---: |
| <a href="docs/screens/home-empty-ar-light.png"><img src="docs/screens/home-empty-ar-light.png" alt="Arabic home screen with scan, import and quick tools" width="260" /></a> | <a href="docs/screens/library-list-en-dark.png"><img src="docs/screens/library-list-en-dark.png" alt="English document library with search and favorites in dark mode" width="260" /></a> | <a href="docs/screens/tools-ar-light.png"><img src="docs/screens/tools-ar-light.png" alt="Arabic AI tools and capture modes" width="260" /></a> |

| PDF editor · محرر PDF | Translation · الترجمة | Settings · الإعدادات |
| :---: | :---: | :---: |
| <a href="docs/screens/pdf-editor.png"><img src="docs/screens/pdf-editor.png" alt="PDF page with a handwritten annotation and editing controls" width="260" /></a> | <a href="docs/screens/translation-ar-dark.png"><img src="docs/screens/translation-ar-dark.png" alt="Arabic translation workspace with English and Arabic selected in dark mode" width="260" /></a> | <a href="docs/screens/settings-en-dark.png"><img src="docs/screens/settings-en-dark.png" alt="English settings with dark appearance selected" width="260" /></a> |

[Android emulator captures · 69648c0 · 6 of 113](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52955156186) · Select an image for full resolution · اضغط على الصورة لعرضها بالحجم الكامل

### Optional field reader · قارئ الحقول الاختياري

| إعدادات القارئ | Field reader settings |
|---|---|
| <img src="docs/screens/spatial-model-ar-light.png" alt="تنزيل قارئ الحقول العربي في الإعدادات" width="260" /> | <img src="docs/screens/spatial-model-en-dark.png" alt="Optional field reader download in dark mode" width="260" /> |

[Emulator captures from the development build](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53334447338). The published v1.2.0 APK predates this feature. In Settings → AI and models, install standard Arabic and English OCR and the optional 8 MB field reader. In the page viewer, open OCR and select **Suggest fields on this page**. Review suggestions before use. Removing the reader leaves standard OCR available.

من الإعدادات افتح قسم الذكاء الاصطناعي والنماذج، ونزّل ملفات القراءة الأساسية وقارئ الحقول. افتح استخراج النص من عارض الصفحة لعرض الاقتراحات. لا تتغير النصوص المحفوظة.

Download optional OCR and translation packs before working offline. [Evaluation protocol](research/README.md) · [Privacy](PRIVACY.md)

---

## Permissions, Privacy & On-Device Guarantee

- **100% Offline Document Processing:** All document scanning, Tesseract `ara+eng` OCR, local `AraDegDoc` VLM inference, SQLite FTS5 (`bm25`) search/RAG, receipt ledger exports, diffs, and the **`AES-256-GCM` + `FLAG_SECURE`** encrypted vault stay **100% offline on-device**. Scans and metadata never leave your phone.
- **Zero Telemetry & No Accounts:** No login, analytics, usage metrics, or crash telemetry.
- **No Cloud App Backups:** `android:allowBackup="false"` prevents Android from uploading app data to cloud backup services. Optional AVB2 backups use a user-chosen passphrase (12–256 chars).
- **Minimal Network Use:** `android.permission.INTERNET` is used **solely** for optional, user-initiated HTTPS downloads — pinned OTA AI model packs (verified by commit revision, byte size, and `SHA-256`), on-device ML Kit translation language packs, and signed GitHub Release updates. See [PRIVACY.md](PRIVACY.md).

---

## Installation & Quickstart

1. Download the signed `arm64-v8a` APK, `SHA256SUMS`, and `release.json` from the latest GitHub Release:
   - **[`AraVision AI v1.2.0`](https://github.com/tahadeab-ai/aravision-ai/releases/tag/v1.2.0)** — `AraVision-AI-1.2.0-arm64.apk` (`38,454,208` bytes)
   - `SHA-256`: `634b6ed5f66849f633815ad5aa03ebed967d94622f7f4814a61cc1930ee10dde`
2. Verify the checksum before installing:
   ```bash
   # Linux / macOS
   sha256sum -c SHA256SUMS

   # Windows PowerShell
   Get-FileHash .\AraVision-AI-1.2.0-arm64.apk -Algorithm SHA256
   ```
3. Install on Android 8.0+ (`arm64-v8a`). Subsequent updates verify the pinned release signing certificate automatically.
4. Optionally download SHA-256-verified OCR, page detector, or VLM packs inside the app settings via `edge-modelops-registry` (`model-v1.0.7`).

---

## Feature Highlights

- **Dual Scanner Engines:** **ML Kit Pro Document Scanner** (on-device) + **Standalone `YOLO11n-seg v1.1.0` NCNN + OpenCV** with real-time edge detection, perspective warp, gradient corner refinement, and **Erase Handwriting (`ERASE_HANDWRITING`)**.
- **PDF Studio & True Destructive Redaction:** Open, Merge, Split, Extract, Reorder, Organize, Visual Sign & Watermark, Protect/Unlock (`PdfSecurity`), Page Numbers (`1` / `1 / N`), **Searchable PDF** (invisible OCR text layer), **True Destructive Redaction**, Smart Document Diff (LCS), PDF/Image to **RTL Word (`.docx`)**, Lossless Compress PDF, and Long Image Export.
- **AES-256-GCM Encrypted Vault & `FLAG_SECURE`:** Offline **AVB2** encrypted backup (`PBKDF2` + `AES-256-GCM`) with integrity preview before restore, biometric Private Vault protected by `FLAG_SECURE`, nested folders, and tags.
- **Pro 6-Language Translation Studio:** On-device offline translation via Google ML Kit with automatic language pack management and clean AR/EN layout.
- **Persistent Multi-Turn Local AI Chat (RAG):** SQLite FTS5 (`bm25`-ranked) retrieval across your entire library with persistent Room v6 conversation history, clickable `[Doc Title · p.X]` citations, and optional `AraDegDoc VLM 2B` execution via `libllama_mtmd.so`.
- **Structured Extractor & 4 Smart Workflows:** Human-in-the-loop structured data extraction (editable before export), Smart Receipt Ledger (`.csv` UTF-8 BOM), Auto-Tag & Expiry Radar, and one-tap offline Smart Workflows.
- **Offline QR & Barcode Studio (ZXing):** Decode from camera or gallery; generate Text, URL, Wi-Fi, and vCard QR codes.
- **Adaptive Tablet UI:** Split-view master/detail workspace optimized for tablets and large screens alongside compact phones.
- **Signed app updates:** Signed GitHub Releases (`release.json` + `SHA256SUMS` + certificate pinning) and pinned Hugging Face / registry model downloads.

---

## Development workflows

The signed 1.2.0 release supports
book spread splitting with selectable reading order, image enhancement and PDF compression,
receipt extraction to a ledger, local extractive summaries, editable OCR text and two-document
comparison reports. Comparing saved documents requires text on each page and supports up to
600 lines per input. Book splitting applies a single adjustable gutter to all selected spreads.
Review extracted values before export. [Verification status](docs/EXECUTION_STATE.md)

## Development evidence

[PR #39](https://github.com/tahadeab-ai/aravision-ai/pull/39) adds field provenance, conservative receipt parsing and cancellation safeguards. These changes are outside the signed download above. See the [technical report](docs/BENCHMARKS.md) for synthetic results, failure cases and unverified release criteria.

### Reliability and export tests · اختبارات الاستقرار والتصدير

[PR #40](https://github.com/tahadeab-ai/aravision-ai/pull/40) · [Android evidence at 885ad42](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53092002935) · [Secret scan](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53092002932)

نجحت اختبارات تصدير الملفات واستعادتها على المحاكي. استخدم اختبار PDF صفحة اصطناعية مكررة، وتبقى اختبارات الهاتف الفعلي مؤجّلة.

| Check | Result and scope |
|---|---|
| CI | Build, crop, emulator and Gitleaks passed. Seven Gradle reports recorded **170 tests, 0 failures, 0 skipped**. Unsigned APK size was 38,411,181 bytes. |
| 100-page PDF | Repeated a 1536 × 2048 bilingual JPEG. Cancellation after five pages left no partial output. Retry exported all pages in **6.220 s**. The low-memory reader rendered every page in **4.759 s**. |
| Memory and file size | Highest sampled process PSS was 159,643 KiB (155.9 MiB). The reader cache stayed within 8 MiB. Output was 36,397,335 bytes. Sampling can miss short peaks. |
| Export integrity | Reopened UTF-8 notes and OCR text, bilingual DOCX with RTL markup, invoice CSV and JSON, and receipt CSV. Verified page order, image revisions and OCR changes invalidate stale workflow inputs. |
| Recovery | Simulated revoked access and a full destination, rejected a partial backup and checked repeated startup recovery against source, database and settings invariants. |
| Scanner and search | The book preview reached the next page after removing a redundant enhancement pass. Duplicate invoice identifiers and dates across documents cause abstention. |
| Research | 32 Python tests passed, including normalized field voting and rejection of ties. Two additional endurance parser tests cover complete logs, interrupted runs, missing samples and stalls. |

These checks cover individual paths. Full UI coverage of all ten workflows and heterogeneous high-resolution documents remains open. [PDF test](app/src/androidTest/java/PerformanceTest.kt) · [Export tests](app/src/androidTest/java/OrganizationTest.kt) · [Recovery tests](app/src/androidTest/java/BackupTest.kt)

### Scanner endurance · استقرار الماسح

[30-minute run at 2470372](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53094757581/job/164414148410) · [Analyzer log checks](scripts/check_endurance.py)

The Android 12 emulator kept the scanner preview open for **1,800.223 seconds**. All 61 sampled control checks passed. The analyzer logged **15,682 frames** with a longest gap of 231 ms. P95 analysis time was **73.803 ms**. The gap measures time between completed samples, while analysis time measures work on a frame.

| Process memory (PSS) | Start | Highest sample | Last sample |
|---|---:|---:|---:|
| KiB | 191,167 | 199,504 | 197,218 |

To repeat, run **Android M2** manually on a branch containing this test and enable **Monitor the emulated scanner for 30 minutes**. Inspect `runtime-evidence/endurance.txt`. Normal PR checks skip the extended interval. This measures continuous preview with an emulated rear camera. Physical camera quality, repeated captures, battery cost and thermal throttling remain unverified.

### Clean printed text · دقة قراءة النصوص المطبوعة

Each language used 12 synthetic phrases rendered at two sizes in one font. Lower character error rate (CER) and word error rate (WER) are better. [Paired Kaggle CPU results](research/clean_print_results.json) · [Method](research/OCR_VALIDATION.md)

| Language | PSM 7 CER | PSM 6 CER | WER for both modes |
|---|---:|---:|---:|
| Arabic | 7.01% (46/656) | **2.90% (19/656)** | 5.66% (6/106) |
| English | 0/820 | 0/820 | 0/122 |

Arabic character edits fell while word edits stayed unchanged. Clean single lines cannot establish accuracy on photographed documents.

### Earlier Android verification · 69648c0

[Build, crop and emulator run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52955156186) · [Gitleaks](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52955156126) · [Changes](https://github.com/tahadeab-ai/aravision-ai/pull/39/commits)

| Check | Observed result | Scope |
|---|---|---|
| Android unit tests | 168 passed, 0 failed, 0 skipped | Seven Gradle reports |
| Emulator | 3 instrumentation tests passed, 113 PNG captures | Studio and navigation suites, including Arabic RTL and dark mode |
| PDF round trip | 100 pages exported, reopened and rendered in order | Alternating 160 × 80 images, progress and centre pixels checked. See the larger repeated-page test above. |
| Packaging | 38,408,541 bytes (38.41 MB) | Unsigned CI APK, below the 50 MB target |
| Startup | 2,804 ms | One cold start on the emulator. No phone latency claim. |
| Other checks | Crop and Gitleaks passed | An earlier Compose timeout at a031e1e passed on retry. The run linked above passed on its first attempt. |
| Python | 31 research tests passed | Separate earlier checks passed 3 APK security tests and 2 device probe tests. |

### Bilingual receipt extraction

Each Kaggle CPU run used the same 368 synthetic validation images in 92 groups per Tesseract mode. The original label parser scored zero. Handling reversed bilingual labels and direction marks recovered matches. The latest revision also handles dates before identifiers. Higher normalized field macro F1 is better.

| Page segmentation | First correction | Latest | Latest p95 per image |
|---|---:|---:|---:|
| PSM 3 | 38.05% | 40.12% | 1,537 ms |
| PSM 4 | 37.73% | 39.89% | 1,542 ms |
| PSM 6 | 23.58% | 30.54% | 2,120 ms |
| PSM 11 | 44.32% | **44.64%** | 1,687 ms |

All four latest modes completed without process failures. The 90% field target remains open. Validation examples informed these changes. These scores measure the Python extraction pipeline, not character error rate or Android accuracy. Review amounts before export. [Protocol](research/OCR_VALIDATION.md) · [Earlier paired results](research/ocr_results.json)

**Does combining OCR modes help?** On the same 368 images, voting across modes 11, 3 and 4 reduced normalized macro F1 from **44.64% to 42.51%**. Total F1 improved from 44.19% to 44.99%, but document ID F1 fell from 30.70% to 21.25%. We kept PSM 11 as the research baseline and excluded voting from the app. [Aggregate results](research/ocr_vote_results.json) · [Voting rules](research/OCR_VALIDATION.md#field-voting-experiment)

### Optional MiniLM on Android · إعادة ترتيب نتائج البحث محليًا

In the [development branch](https://github.com/tahadeab-ai/aravision-ai/pull/40), open the model manager and download **MiniLM · Experimental search** (127,493,916 bytes). The download enables local reranking. Remove the pack to clear the vector cache and return to BM25. The signed v1.2.0 download predates this feature.

يعمل البحث النصي افتراضيًا. بعد تنزيل الحزمة، يعيد النموذج ترتيب ما يصل إلى 30 صفحة مطابقة على الجهاز. إذا لم تظهر نتائج نصية، اختر «البحث بالمعنى» لاقتراح مستند مرتبط ضمن التصفية الحالية. لا يُستخدم الاقتراح للإجابة في الدردشة.

The app verifies the pinned tokenizer and INT8 model, combines keyword and vector ranks, then applies the existing citation checks. The SQLite cache stores vectors and hashed identifiers in private no-backup storage. Moving documents into the vault clears the cache. [Privacy](PRIVACY.md) · [Implementation and reproduction](research/SEMANTIC.md#android-candidate-reranker)

| Check at 3bcb45a | Observation |
|---|---|
| [ARM64 packaging](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53109923554/job/164461360969) | Unsigned release **45,048,609 bytes** and optimized CI preview **45,072,004 bytes**. Both passed the 50 MB and 16 KB ELF checks. The CI preview disables debugging for R8 optimization. Local and emulator debugging remain available. |
| [Android 12 emulator](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53109923554/job/164461361059) | Matched 11 reference tokenization cases, including Arabic digits, mixed scripts, normalization and truncation. Checked cache corruption, OCR revisions, scope, repeat ranking and pack removal. |
| One synthetic Arabic invoice question and three passages | Cosine similarity was 0.471 for the related English passage and −0.035 for the unrelated one. The first ranking took 1,162 ms. Process PSS sampled afterward was 183,415 KiB. |

The emulator used pre-staged, digest-checked files. This diagnostic does not measure the in-app download, physical ARM64 inference, or real-library accuracy. The larger Kaggle experiments below evaluated separate retrieval methods.

**Larger language packs.** On the same 368 validation images at PSM 11, [tessdata_best](research/ocr_best_results.json) improved vendor F1 from 64.90% to 70.63%, but document ID F1 dropped from 30.70% to 8.95%. Overall normalized macro F1 fell from **44.64% to 35.91%**. P95 was 2,664 ms versus 1,687 ms in the earlier Kaggle CPU run. No process failures occurred. We retained the fast packs. Timings are from separate runs.

**Workflow checks.** The Android organization test now seals a synthetic ID in the vault, verifies that chat excludes it, reopens a temporary copy and checks the restored image digest and cleanup. A searchable exam PDF fixture reopens with its supplied reference text and image intact. This tests export with supplied text, not handwriting removal or live OCR.

**Does preprocessing help?** Three concurrent Kaggle CPU probes used the same 368 validation images and PSM 11. [Results and model digests](research/ocr_variant_results.json) · [Reproduction](research/OCR_VALIDATION.md)

| Input and language order | Macro F1 | Vendor F1 | ID F1 | Total F1 | p95 |
|---|---:|---:|---:|---:|---:|
| Original, Arabic first | **44.64%** | 64.90% | 30.70% | 44.19% | 1,344 ms |
| Original, English first | 41.80% | 65.90% | 17.17% | 45.37% | 1,334 ms |
| Grayscale, autocontrast and resize | 42.68% | 69.42% | 19.05% | 46.55% | 2,492 ms |

Resizing improved vendor and total extraction but reduced ID accuracy. Retain the original Arabic-first baseline. The 90% field target remains unmet. Shared CPU scheduling affects the latency figures.

**Ten workflow entry points.** [Studio navigation](app/src/androidTest/java/ai/tahadeab/aravision/StudioNavigationTest.kt) opens and dismisses book PDF, image PDF, receipt ledger, comparison, editable text, notes summary, invoice CSV, searchable exam PDF, contract DOCX and vault workflows. It verifies that actions are disabled without inputs. The [output tests](app/src/androidTest/java/OrganizationTest.kt) reopen a bilingual comparison report and verify unchanged, removed and added lines. Library reports recheck both source revisions before saving. These checks do not cover every live OCR, translation, cancellation and storage-provider combination.

### Field-specific OCR · اختيار إعداد القراءة بحسب الحقل

On 368 synthetic images in 92 document groups, choosing settings per field raised normalized macro F1 from **44.64% to 46.61%**. Each of four folds kept related images together. Settings were selected on the other three folds. This is a development comparison on previously studied validation data.

| Metric | Original PSM 11 | Per-field routing |
|---|---:|---:|
| Vendor F1 | 64.90% | 70.65% |
| Document ID F1 | 30.70% | 31.24% |
| Date F1 | 38.77% | 38.77% |
| Total F1 | 44.19% | 45.79% |
| Overall precision | 71.27% | 69.38% |
| Overall recall | 34.19% | 37.07% |

Precision declined, so this approach remains experimental. The 90% target has not been reached. [Aggregate results](research/field_routes_results.json) · [Routing procedure](research/field_routes.py)

### FieldRank v1 on Kaggle

A small neural network ranked values from three Tesseract passes and pattern matches. On the same 368 synthetic validation images, it gained **6.86 percentage points** over routing. Each of four folds held out 23 complete document groups. Each field used a separate model trained on the remaining 69 groups.

| Method | Macro F1 | Precision | Recall | Vendor F1 | ID F1 | Date F1 | Total F1 |
|---|---:|---:|---:|---:|---:|---:|---:|
| PSM 11 | 44.64% | 71.27% | 34.19% | 64.90% | 30.70% | 38.77% | 44.19% |
| Routing | 46.61% | 69.38% | 37.07% | 70.65% | 31.24% | 38.77% | 45.79% |
| Logistic regression | 49.29% | 78.63% | 37.95% | 73.93% | 33.12% | 42.54% | 47.58% |
| Neural network | 53.47% | 89.16% | 40.01% | 74.17% | 47.44% | 42.75% | 49.52% |
| Oracle (uses labels) | 57.11% | 100.00% | 41.86% | 75.89% | 49.16% | 45.23% | 58.19% |

The neural network returned correct values for 89.16% of its predictions but recovered only 40.01% of expected values. The oracle uses reference labels to pick a correct candidate whenever available and abstains otherwise. Even that gives only **57.11% macro F1**. Reaching 90% requires better candidate generation. The next experiment should compare region-based recognition with full-page OCR, especially for dates and totals.

The network uses 18 features, hidden layers of 24 and 12 units, seed 42 and a score threshold of 0.20. On Kaggle, exported parameters reproduced scikit-learn probabilities for held-out candidates. These development results do not measure independent test accuracy or Android performance. The app remains unchanged.

### FieldRank v2 with neural text regions

RapidOCR 3.10.1 used the PP-OCRv6 small detector and recognizer on Kaggle CPU. It returned 5,043 text regions across all 368 images. We matched field labels and patterns against region text, also checking compact forms of IDs, dates and amounts. Regions came from the detector without reference boxes. These are text regions, not supervised field boundaries.

| Method | Macro F1 | Precision | Recall | Vendor F1 | ID F1 | Date F1 | Total F1 |
|---|---:|---:|---:|---:|---:|---:|---:|
| FieldRank v1 MLP | 53.47% | 89.16% | 40.01% | 74.17% | 47.44% | 42.75% | 49.52% |
| RapidOCR regions + label parser | 18.44% | 63.56% | 11.57% | 0.00% | 28.14% | 45.61% | 0.00% |
| Combined logistic regression | 55.47% | 95.20% | 40.90% | 73.93% | 49.07% | 45.61% | 53.25% |
| Combined MLP | 55.98% | 87.26% | 42.89% | 74.50% | 50.59% | 45.61% | 53.20% |
| Candidate ceiling (uses labels) | 59.37% | 100.00% | 44.07% | 75.89% | 53.05% | 45.61% | 62.94% |

Combining regions with three Tesseract passes raised macro F1 by **2.51 percentage points** over v1. Recall increased by 2.88 points while precision fell by 1.90 points. Logistic regression gave the highest predictive precision but missed more fields. The standalone label parser recovered no correct vendors or totals from RapidOCR alone. The candidate ceiling rose from 57.11% to 59.37%, still short of the 90% target. Next test Arabic recognition on crops that pair nearby labels and values.

We froze the OCR engines and retrained the field scorers with 21 features on the same four grouped folds. Exported weights reproduced held-out scikit-learn probabilities. This comparison uses synthetic development data only. No changes were made to the Android app.

### Reader v3c and FieldRank v3d

**Known layouts.** We generated 72 development forms and 72 separate holdout forms, each with four shuffled rows. Template matching located labels in known columns and cropped adjacent values. Vendor names and numeric strings changed between partitions. Both used DejaVu Sans, two weights and limited blur. Each layout has 24 holdout forms with three numeric fields and one vendor. Only the mixed vendor contains both scripts.

| Holdout exact match | Arabic layout | English layout | Mixed layout | All 288 fields |
|---|---:|---:|---:|---:|
| PP-OCRv5 Arabic mobile | 100% | 100% | 98.96% | **99.65%** |
| PP-OCRv5 English mobile | 75% | 100% | 75% | 83.33% |
| Tesseract ara+eng PSM 7 | 83.33% | 85.42% | 62.50% | 77.08% |

Development selection favored [Arabic PP-OCRv5 Mobile](https://huggingface.co/PaddlePaddle/arabic_PP-OCRv5_mobile_rec_onnx/tree/14aaedcd75825982689ecf5cd64ab33ee083215a), including ties. It read 23/24 mixed vendor names exactly. Its 7,998,947-byte recognizer ran on Kaggle CPU with ONNX Runtime 1.22.0, the version used by the Android module. Physical device compatibility, latency and memory remain unverified. A separate 227,917-byte CNN trained with CTC on 2,400 numeric crops for eight epochs achieved 75.46% numeric exact match. We checked exported ONNX logits against PyTorch and excluded this CNN from the recommendation.

**Full pages.** On the original 368 synthetic validation images, the PP-OCRv6 detector returned 5,212 regions. We passed axis-aligned grayscale crops to the frozen Arabic reader and retrained the field scorers across the same four grouped folds.

| Full-page pipeline | Macro F1 | Precision | Recall |
|---|---:|---:|---:|
| FieldRank v2 MLP | **55.98%** | 87.26% | 42.89% |
| Arabic reader with label parser | 0.47% | 18.75% | 0.22% |
| Arabic reader plus Tesseract and logistic regression | 49.96% | 79.69% | 38.47% |
| Arabic reader plus Tesseract and MLP | 54.32% | 91.81% | 40.46% |

The Arabic reader is a candidate for known form crops only. Version 2 was the stronger baseline in this comparison. The new pipeline lost 1.66 points of macro F1. The controlled holdout cannot establish 90% full-page accuracy. The independent AraDegDoc test and phone evaluation remain open.

### Experimental Android spatial OCR

[Emulator measurements](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53313975943/job/165107262063) · [Reader](core/inference/src/main/java/ai/tahadeab/aravision/core/inference/SpatialReader.kt) · [Instrumentation](app/src/androidTest/java/WorkflowProbeTest.kt)

The opt-in workflow probe checks the pinned PP-OCRv5 Arabic ONNX model and character dictionary before inference. The release APK does not bundle the weights. The default OCR path is unchanged. The experimental page reader retains the original transcript, matches individual labels to nearby words on either side and skips ambiguous matches.

| Synthetic emulator check | Observation |
|---|---|
| Supplied boxes for a number, English, Arabic and mixed text | 4/4 exact after recovering a dropped Latin word, up from 3/4 |
| Model setup and four crops | 549 ms in one run, including 80, 64, 64 and 195 ms per crop |
| Automatic Tesseract word boxes and neural rereading | Total 73124 and Date 2027 both matched |
| Duplicate competing candidate | Ambiguous pair skipped |

The timing excludes page detection. The linked run passed these OCR checks but timed out on the separate translation step. These fixtures cover single-word field pairing and a known mixed crop. General reading order, ARM64 memory and camera images still need validation.

### Multi-column field extraction on Android

The [baseline run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53327279931/job/165149444551) sometimes linked a label to the previous column. It also missed values below headers. The [updated run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53328365083/job/165152911177) pairs alternating labels and values in horizontal order, including reversed rows. When a row contains only labels, it looks for one aligned value below each label.

| Synthetic page set | Pages | Exact fields | Predictions | Median ms/page |
|---|---:|---:|---:|---:|
| Original pairing | 12 | 0/120 | 12 | 202 |
| Updated pairing on identical pages | 12 | 120/120 | 120 | 600.5 |
| Wider columns with small vertical shifts | 12 | 120/120 | 120 | 571 |

All 240 expected fields matched on the updated reader. The [instrumentation test](app/src/androidTest/java/WorkflowProbeTest.kt) requires at least 90% exact matches when running the optional workflow probe. It starts with rendered pages, detects words with Tesseract and reads matched crops with the unchanged ONNX model. Each expected position counts once and requires both label and value. Abstentions count as misses. The baseline processed fewer crops, so its lower latency came with many omissions.

These forms contain a heading, two or three columns, repeated English labels and five-digit values across four rows. The wider variants share the generator. This result does not measure camera scans, multilingual tables or the four-field AraDegDoc macro F1. See the separate full-page v5 comparison below.

### Bilingual two-column forms on Android

The [original implementation](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53334447338/job/165172314895) used OCR word boxes. The [updated implementation](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53335770956/job/165176590957) also estimates small text tilt, normalizes local lighting and recognizes separated row segments. Both use the same model weights. Twelve synthetic pages cover clean rendering, 2° rotation, a shadow gradient and JPEG quality 28. A correct answer requires the exact label, value, row and column.

| Layout | Before | After |
|---|---:|---:|
| English | 19/24 | 22/24 |
| Arabic | 15/24 | 24/24 |
| Mixed | 10/24 | 24/24 |
| All fields | 44/72 (61.11%) | **70/72 (97.22%)** |
| Median time per page including pixel checks | 592 ms | 1,052 ms |

Both misses occurred on the tilted English form. The workflow probe requires 90% on this suite separately from the numeric column test. A 40-row page preserved the original text and returned 32 suggestions under the inference limit. Corrupt model bytes, a damaged dictionary and removal all preserved ordinary OCR. This is a small regression suite used during development.

### FieldRank v5 on full pages

The Kaggle CPU experiment combined row grouping, an English OCR pass and new candidate formatting rules with retrained field scorers. It reused 368 synthetic images from 92 document groups in four folds. The candidate formats were informed by development data. The effect of each change was not isolated.

| Method | Macro F1 | Precision | Recall |
|---|---:|---:|---:|
| FieldRank v2 MLP | 55.98% | 87.26% | 42.89% |
| FieldRank v5 logistic regression | 58.19% | 95.64% | 43.63% |
| FieldRank v5 MLP | **58.33%** | 95.81% | 43.77% |
| Best available candidates using reference labels | 59.63% | 100% | 44.44% |

The MLP gained 2.35 percentage points over v2. Vendor, ID, date and total F1 were 73.60%, 52.21%, 45.61% and 61.88%. Missing correct candidates still limit recall. The [aggregate report](research/fieldrank_v5_results.json) is a development result. These research scorers are separate from the Android field reader. The 90% full-page target remains open.

### Real OCR and translation on the emulator

[Android 12 workflow probe](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53273543857/job/164979572236) · [Test source](app/src/androidTest/java/WorkflowProbeTest.kt)

- **Exam PDF** — Processed a synthetic page with the handwriting-removal preset, ran Tesseract on the cleaned JPEG, exported the searchable PDF and recovered the expected number from its text layer. The fixture contains printed text only, so it cannot measure handwriting removal quality.
- **Bilingual contract** — Recognized English text from a rendered image, ran ML Kit English-to-Arabic translation, reopened the DOCX and verified source text, translated content and RTL markup. This checks the file path and scripts, not translation quality.
- To reproduce, manually dispatch Android M2 with **Run real OCR and ML Kit translation with synthetic images** enabled. The runner stages digest-checked OCR packs. ML Kit needs network access for the first language download. No personal documents are used.

### Search by meaning · البحث بالمعنى

With the optional pack installed, an empty Library search offers **Search by meaning** for nonnumeric queries with at least three letters. It examines up to 64 OCR pages from up to 64 eligible documents in the current filters. Archived, trashed and private documents are excluded. The app offers at most one suggestion and requires a second document for comparison. These suggestions never become automatic citations.

In the [Android 12 probe](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53257054684/job/164927264968), a synthetic Arabic question with no lexical matches found the English invoice page. The lookup stopped suggesting it after it was hidden. On a separate fixed eight-document challenge, 6 of 16 positive questions received correct suggestions, 10 received none and no wrong document was suggested. None of the 8 absent questions received suggestions. Four positives and two negatives contained digits and bypassed inference. Among eligible queries this is **6/12 correct and 0/6 false accepts**. This small challenge tests the scoring rule, not real-world accuracy.

### Retrieval and answer safeguards

On 32 positive bilingual queries MiniLM reached 100% Recall@5 (MRR 0.958) and E5 reached 87.5% (MRR 0.827). Median SQLite probe times were 9.81 and 11.53 ms respectively. Unchanged pages required no re-encoding. MiniLM still accepted 7 of 8 absent challenge queries. [Index results](research/index_results.json)

A separate synthetic invoice test calibrated on 100 answerable and 40 absent queries, then evaluated 500 answerable and 200 absent queries. The gate checks exact identifiers and dates. RRF combines lexical and dense rankings. The number denotes its rank constant.

| Method | Raw Recall@5 | Gated Recall@5 |
|---|---:|---:|
| BM25 | 100% | **100%** |
| MiniLM dense | 14.6% | 4.0% |
| E5 dense | 64.0% | 55.6% |
| MiniLM RRF 5 / 20 / 60 | 100 / 94.6 / 78.4% | 78.6 / 53.6 / 23.6% |
| E5 RRF 5 / 20 / 60 | 100 / 99.8 / 97.0% | 96.6 / 93.0 / 90.6% |

Every method rejected 0/200 absent queries before gating and 200/200 afterward. BM25 remains the default. Exact identifiers make this task unusually favourable to lexical search. These results do not establish general question rejection or citation quality. [Evaluation code](research/retrieval_calibration.py)

On three synthetic English invoices, the [VLM guard](research/vlm_guard_results.json) improved correct decisions from 2/3 to 3/3. It preserved totals 138.00 and 56.70 and abstained when 8.00 was tax only. This small diagnostic cannot estimate production accuracy.

Private Kaggle CPU runs were `aravision-ocr-69648c0` and `aravision-index-69648c0`. [Reproduction and limitations](docs/BENCHMARKS.md) · [Research tests](research/README.md)

**Still unverified** — independent Arabic and English CER, real-document field accuracy, general citation precision and unsupported answers, mixed-document PDF memory use and physical-device performance. Phone QA is deferred until handoff.

## Architecture Overview

```mermaid
flowchart TD
    A[CameraX or imported page] --> B[Page detection and image processing]
    B --> C[Local document library]
    C --> D[Optional Tesseract OCR]
    D --> E[Field extraction and review]
    E --> F[CSV or JSON export]
    D --> G[Room and SQLite FTS5]
    G --> H[Scoped BM25 retrieval]
    H --> I[Answer with page references or abstention]
    C --> J[Optional local AraDegDoc inference]
    J --> E
    C --> K[PDF editing and export]
```


| Module | Responsibility |
|---|---|
| `app` | Application shell, Hilt DI, navigation, Compose UI, Vault, Translation Studio, AI Chat Studio, Smart Workflows, OTA updater |
| `core/common` | Shared domain models, hashing, utilities, and pure Kotlin helpers |
| `core/database` | Room **v6** (`exportSchema = true`), SQLite FTS5 (`bm25`), explicit migrations (`2→3`, `3→4`, `4→5`, `5→6`), encrypted AVB2 backup/restore |
| `core/inference` | Tesseract `ara+eng` OCR, Google ML Kit 6-language translation, `AraDegDoc` VLM runtime wrapper, OTA model manager |
| `core/opencv` | OpenCV `4.12.0` enhancement pipeline, `ERASE_HANDWRITING`, `QualityAdvisor`, native `libaradetector.so` (`Tencent ncnn` + `YOLO11n-seg`) |
| `core/pdf` | PDFBox-Android studio: merge, split, compress, encrypt/unlock, searchable PDF, destructive redaction, RTL `.docx` export |
| `feature/scanner` | CameraX live preview, ML Kit Pro & Standalone scanner flows, spread splitting, ID 2-in-1, receipt, whiteboard, batch modes |
| `feature/library` / `feature/sandbox` | Library browsing/organization UI and isolated developer/sandbox components |

---

## Verified AI Model Ecosystem

Zero model weights are committed to Git or bundled inside the APK. The optional field reader uses a pinned PaddlePaddle revision with size and SHA-256 checks. Other model packs include downloads managed through [`tahadeab-ai/edge-modelops-registry`](https://github.com/tahadeab-ai/edge-modelops-registry) (`model-v1.0.7`):

| Model / Dataset | Key Metrics & Role | License |
|---|---|---|
| [`YOLO11n-seg v1.1.0`](https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn) | Standalone NCNN page detector (`~5.7 MB`) — **`mAP50(M) = 0.9901`**, **`Mean Quad IoU = 0.9654`** | AGPL-3.0 |
| [`AraDegDoc VLM 2B`](https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf) | Optional GGUF multimodal Arabic degraded-document VLM (`Q4_K_M` + `mmproj` + `LoRA`, `~1.98 GB`) | Apache-2.0 |
| `AraVision-HardDoc-Synth-2.4k` | Synthetic degraded Arabic document training/eval corpus powering `YOLO11n-seg v1.1.0` | Internal / Research |
| `edge-modelops-registry` (`model-v1.0.7`) | Pinned revision, byte-size, and `SHA-256` manifest authority for OTA delivery subject to provider availability | MIT / Registry |

---

## Previous release benchmarks · v1.0.0

| Verified Metric (`SM-N970U` / `v1.0.0` Release) | Measured Value |
|---|---|
| Signed Release APK (`AraVision-AI-1.0.0-arm64.apk`) | **36.5 MB** (`38,278,153` bytes, `< 50 MB` gate) |
| Process PSS RAM (`OnDeviceBenchmark`) | **102 MiB** |
| `QualityAdvisor` (1080p downsampled) | **7 ms** |
| `YOLO11n-seg v1.1.0` NCNN | **80 ms** |
| `ERASE_HANDWRITING` (1080p) | **191 ms** |
| 10-page PDF generation | **633 ms** |

## Release Constraints & Quality Gates

- **Release APK Size:** strictly **`< 50 MB`** (`arm64-v8a` only, **16 KB ELF page alignment** on all native `.so` libraries)
- **Database Safety:** Room `version = 6`, `exportSchema = true`, explicit migrations only (no destructive fallback)
- **CI Gates:** GitHub Actions `Android M2` (`crop`, `build`, `runtime`) + `gitleaks` security scan + signed release pipeline (`sign.yml`)

---

## License & Attribution

- **App Source Code:** Licensed under **`Apache-2.0`** ([LICENSE](https://www.apache.org/licenses/LICENSE-2.0)).
- **Standalone `YOLO11n-seg` OTA Weights:** Distributed separately via Hugging Face ([`tahadhiab/aravision-yolo11n-doc-seg-ncnn`](https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn)) under **`AGPL-3.0`** (Ultralytics). Not bundled in Git or the APK.
- See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for the complete dependency and model license audit.

---



## Documentation

- [Release Notes (`v1.1.0` EN / AR)](docs/RELEASE.md)
- [Performance Benchmarks](docs/PERFORMANCE.md)
- [Privacy Policy](PRIVACY.md)
- [Third-Party License Notices](THIRD_PARTY_NOTICES.md)

---

**Author:** Taha Dhiab (`tahadeab60@gmail.com`) · [GitHub](https://github.com/tahadeab-ai) · [Hugging Face](https://huggingface.co/tahadhiab) · [LinkedIn](https://www.linkedin.com/in/taha-dhiab)
