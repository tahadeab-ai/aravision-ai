# AraVision AI · v1.0.0

**Offline-First Arabic Intelligent Document Workspace** for Android 8.0+ (`arm64-v8a`).
Scan, enhance, organize, redact, translate, search, and analyze documents 100% on-device — zero cloud document processing, zero telemetry, zero bundled model weights, and SHA-256-verified OTA AI model packs.

> **العربية (نظرة عامة):** **AraVision AI v1.0.0** هو مساحة عمل ذكية متكاملة للمستندات العربية تعمل **بدون إنترنت بالكامل** على نظام Android 8.0+ (`arm64-v8a`). يتيح المسح الضوئي المزدوج، تحسين الصور وإزالة خط اليد، استوديو PDF كامل مع التعتيم الإتلافي الحقيقي، الخزنة المشفّرة (`AES-256-GCM` + `FLAG_SECURE`)، الترجمة لـ 6 لغات، المحادثة الذكية متعددة الأدوار (RAG + VLM محلي)، واستخراج البيانات المنظمة — بدون رفع أي مستند إلى السحابة.

---

## Feature Highlights

- **Dual Scanner Engines:** **ML Kit Pro Document Scanner** (on-device) + **Standalone `YOLO11n-seg v1.1.0` NCNN + OpenCV** with real-time edge detection, perspective warp, gradient corner refinement, and **Erase Handwriting (`ERASE_HANDWRITING`)**.
- **PDF Studio & True Destructive Redaction:** Open, Merge, Split, Extract, Reorder, Organize, Visual Sign & Watermark, Protect/Unlock (`PdfSecurity`), Page Numbers (`1` / `1 / N`), **Searchable PDF** (invisible OCR text layer), **True Destructive Redaction**, Smart Document Diff (LCS), PDF/Image to **RTL Word (`.docx`)**, Lossless Compress PDF, and Long Image Export.
- **AES-256-GCM Encrypted Vault & `FLAG_SECURE`:** Offline **AVB2** encrypted backup (`PBKDF2` + `AES-256-GCM`) with integrity preview before restore, biometric Private Vault protected by `FLAG_SECURE`, nested folders, and tags.
- **Pro 6-Language Translation Studio:** On-device offline translation via Google ML Kit with automatic language pack management and clean AR/EN layout.
- **Persistent Multi-Turn Local AI Chat (RAG):** SQLite FTS5 (`bm25`-ranked) retrieval across your entire library with persistent Room v5 conversation history, clickable `[Doc Title · p.X]` citations, and optional `AraDegDoc VLM 2B` execution via `libllama_mtmd.so`.
- **Structured Extractor & 4 Smart Workflows:** Human-in-the-loop structured data extraction (editable before export), Smart Receipt Ledger (`.csv` UTF-8 BOM), Auto-Tag & Expiry Radar, and one-tap offline Smart Workflows.
- **Offline QR & Barcode Studio (ZXing):** Decode from camera or gallery; generate Text, URL, Wi-Fi, and vCard QR codes.
- **Adaptive Tablet UI:** Split-view master/detail workspace optimized for tablets and large screens alongside compact phones.
- **Zero-Rate-Limit Direct OTA:** Signed GitHub Releases (`release.json` + `SHA256SUMS` + certificate pinning) and pinned Hugging Face / registry model downloads.

---

## Architecture Overview

| Module | Responsibility |
|---|---|
| `app` | Application shell, Hilt DI, navigation, Compose UI, Vault, Translation Studio, AI Chat Studio, Smart Workflows, OTA updater |
| `core/common` | Shared domain models, hashing, utilities, and pure Kotlin helpers |
| `core/database` | Room **v5** (`exportSchema = true`), SQLite FTS5 (`bm25`), explicit migrations (`2→3`, `3→4`, `4→5`), encrypted AVB2 backup/restore |
| `core/inference` | Tesseract `ara+eng` OCR, Google ML Kit 6-language translation, `AraDegDoc` VLM runtime wrapper, OTA model manager |
| `core/opencv` | OpenCV `4.12.0` enhancement pipeline, `ERASE_HANDWRITING`, `QualityAdvisor`, native `libaradetector.so` (`Tencent ncnn` + `YOLO11n-seg`) |
| `core/pdf` | PDFBox-Android studio: merge, split, compress, encrypt/unlock, searchable PDF, destructive redaction, RTL `.docx` export |
| `feature/scanner` | CameraX live preview, ML Kit Pro & Standalone scanner flows, spread splitting, ID 2-in-1, receipt, whiteboard, batch modes |
| `feature/library` / `feature/sandbox` | Library browsing/organization UI and isolated developer/sandbox components |

---

## Verified Hardware Benchmarks (`SM-N970U`)

Measured on a physical **Samsung Galaxy Note 10 (`SM-N970U`, `arm64-v8a`, `7458 MiB` RAM)** via `OnDeviceBenchmark` (see [docs/PERFORMANCE.md](docs/PERFORMANCE.md) for historical emulator baselines):

| Metric | Measured Value |
|---|---|
| Process PSS RAM | **102 MiB** |
| `QualityAdvisor` (1080p downsampled) | **7 ms** |
| `YOLO11n-seg v1.1.0` NCNN | **80 ms** |
| `ERASE_HANDWRITING` (1080p) | **191 ms** |
| 10-page PDF generation | **633 ms** |

---

## Verified AI Model Ecosystem

Zero model weights are committed to Git or bundled inside the APK. All packs are delivered via optional, SHA-256-verified HTTPS downloads managed through [`tahadeab-ai/edge-modelops-registry`](https://github.com/tahadeab-ai/edge-modelops-registry) (`model-v1.0.7`):

| Model / Dataset | Key Metrics & Role | License |
|---|---|---|
| [`YOLO11n-seg v1.1.0`](https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn) | Standalone NCNN page detector (`~5.7 MB`) — **`mAP50(M) = 0.9901`**, **`Mean Quad IoU = 0.9654`** | AGPL-3.0 |
| [`AraDegDoc VLM 2B`](https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf) | Optional GGUF multimodal Arabic degraded-document VLM (`Q4_K_M` + `mmproj` + `LoRA`, `~1.98 GB`) | Apache-2.0 |
| `AraVision-HardDoc-Synth-2.4k` | Synthetic degraded Arabic document training/eval corpus powering `YOLO11n-seg v1.1.0` | Internal / Research |
| `edge-modelops-registry` (`model-v1.0.7`) | Pinned revision, byte-size, and `SHA-256` manifest authority for zero-rate-limit OTA delivery | MIT / Registry |

---

## Release Constraints & Quality Gates

- **Release APK Size:** strictly **`< 50 MB`** (`arm64-v8a` only, **16 KB ELF page alignment** on all native `.so` libraries)
- **Database Safety:** Room `version = 5`, `exportSchema = true`, explicit migrations only (no destructive fallback)
- **CI Gates:** GitHub Actions `Android M2` (`crop`, `build`, `runtime`) + `gitleaks` security scan + signed release pipeline (`sign.yml`)

---

## Installation & SHA-256 Verification

1. Download the signed APK, `SHA256SUMS`, and `release.json` from the latest GitHub Release:
   **[`github.com/tahadeab-ai/aravision-ai/releases/latest`](https://github.com/tahadeab-ai/aravision-ai/releases/latest)**
2. Verify the download checksum before installing:
   ```bash
   # Linux / macOS
   sha256sum -c SHA256SUMS

   # Windows PowerShell
   Get-FileHash .\aravision-ai-v1.0.0.apk -Algorithm SHA256
   ```
3. Compare the output against the matching entry in `SHA256SUMS` / `release.json`.
4. Install on an Android 8.0+ (`arm64-v8a`) device. Subsequent updates verify the pinned release signing certificate automatically.

---

## Documentation & Notices

- [Release Notes (`v1.0.0` EN / AR)](docs/RELEASE.md)
- [Performance Benchmarks](docs/PERFORMANCE.md)
- [Privacy Policy](PRIVACY.md)
- [Third-Party License Notices](THIRD_PARTY_NOTICES.md)
