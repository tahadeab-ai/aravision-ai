# AraVision AI · v1.2.0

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

[Android emulator captures](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52117128328) · Select an image for full resolution · اضغط على الصورة لعرضها بالحجم الكامل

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

[Android CI and emulator screenshots](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52938937840/attempts/2) for `a031e1e` are available in the `runtime-evidence` artifact while retained. The gallery above comes from an earlier run.

| Development experiment | Observation | What this means for users |
|---|---|---|
| 368 synthetic bilingual receipt images | PSM 11 reached 44.32% normalized field macro F1 | Review extracted amounts before export. |
| 32 positive retrieval queries | MiniLM found the target in the top five on 32/32, but returned hits for 7/8 absent challenge queries | BM25 remains the default. |
| Three synthetic English invoices | A label check rejected a tax-only answer and preserved both printed totals | A missing amount can require manual entry. |

These Kaggle CPU measurements cover research probes. Phone performance and independent real-document accuracy remain unverified.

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

Zero model weights are committed to Git or bundled inside the APK. All packs are delivered via optional, SHA-256-verified HTTPS downloads managed through [`tahadeab-ai/edge-modelops-registry`](https://github.com/tahadeab-ai/edge-modelops-registry) (`model-v1.0.7`):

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

## Development disclosure

OpenAI Codex assisted with implementation, test design, analysis and documentation. The linked runs and result files identify which checks were executed. Physical-device acceptance is deferred.

## Documentation

- [Release Notes (`v1.1.0` EN / AR)](docs/RELEASE.md)
- [Performance Benchmarks](docs/PERFORMANCE.md)
- [Privacy Policy](PRIVACY.md)
- [Third-Party License Notices](THIRD_PARTY_NOTICES.md)
