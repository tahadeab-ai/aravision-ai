# AraVision AI · v0.8.0

**Offline-First Arabic Intelligent Document Workspace** for Android 8.0+ (`arm64-v8a`).
Scan, enhance, organize, convert, search, and analyze documents on-device with zero cloud document processing and optional SHA-256-verified OTA AI model packs.

---

## Core Capabilities

### Smart Scanning & Image Processing
- **Dual Scanner Engines:**
  - **Pro Scanner (ML Kit Document Scanner, on-device)**
  - **Standalone Scanner (`YOLO11n-seg` NCNN + OpenCV)** with real-time edge detection, perspective correction, and gradient corner refinement
- **Enhancement Presets:** Auto, Magic Color, Grayscale, High-Contrast B&W, Binary, and **Erase Handwriting (`Preset.ERASE_HANDWRITING`)** for removing colored pen ink and faint pencil strokes while preserving crisp black printed text
- **Specialized Modes:** Document/Book (spread splitting with RTL/LTR order), ID 2-in-1, Receipt, Business Card, Whiteboard, Batch, and Photo

### CamScanner-Plus Tools & PDF Studio
- **PDF Studio:** Open/read PDF, Merge, Split, Extract, Reorder, Organize, Visual Sign & Watermark, Protect/Unlock PDF (`PdfSecurity`), **PDF Page Numbers (`1` / `1 / N`)**, and **Smart Document Diff (LCS)**
- **Convert & Compress:** Images to PDF, PDF page to JPEG/PNG, Image resize/convert, Lossless/size-target Compress PDF, **PDF / Image to Word (`.docx`, RTL `<w:bidi/>` aware)**, and **Long Image Export** (vertical stitching with OOM-safe downscaling)
- **Offline QR & Barcode Studio (ZXing Core):** Decode from camera capture or gallery image; generate QR codes for Text, URL, Wi-Fi, and vCard (save/share PNG)
- **Encrypted Library Backup:** Offline AVB2 backup (`PBKDF2` + `AES-GCM`), biometric Private Vault (`FLAG_SECURE`), nested folders, and tags

### Local AI Engineer Suite (100% On-Device)
- **Offline OCR:** Arabic + English (`ara+eng`) via Tesseract fast models (`5.5 MB` SHA-256 verified)
- **On-Device VLM (`AraDegDoc VLM 2B`):** Optional OTA download (`Q4_K_M` + `mmproj` + `LoRA`) executed via statically compiled `arm64-v8a` `libllama_mtmd.so` with strict **Single-Model-In-Memory** lifecycle (`NcnnYoloSegDetector.releaseActive()`)
- **Ask AI Library (Local Document RAG):** SQLite FTS5 `bm25`-ranked retrieval with grounded AR/EN prompts, clickable `[Doc Title · p.X]` source citations, and exact top-citation page image routing to `AraDegDocRuntime`
- **Smart Receipt Ledger:** AR/EN receipt parsing with optional VLM JSON refinement and UTF-8 BOM `.csv` export for Excel & Google Sheets
- **Auto-Tag & Expiry Radar:** Automatic AR/EN document classification and expiry/due-date extraction persisted via Room `Migration(3, 4)` with a **Dashboard "Expiring soon"** alert card

---

## Architecture & Hard Constraints
- **APK Budget:** Release APK strictly **`< 50 MB`** (`arm64-v8a` only, **16 KB ELF page alignment** on all native `.so` libraries)
- **Zero Model Weights in Git/APK:** All AI weights are delivered via optional HTTPS OTA downloads with pinned revision, byte size, and `SHA-256` verification
- **Database Integrity:** Room `exportSchema = true` (version `4`) with explicit `Migration(2, 3)` (FTS5) and `Migration(3, 4)` (`expiryEpochMs`) — never `fallbackToDestructiveMigration`
- **Direct Updates:** Signed GitHub Releases (`release.json` + `SHA256SUMS` + certificate pinning)

## Verified Performance (v0.7.0 Hardware Benchmark)
Measured on physical **Samsung Galaxy Note 10 (`SM-N970U`, `arm64-v8a`, `7458 MiB` RAM)** via `OnDeviceBenchmark` (distinct from historical API 31 emulator baselines in [docs/PERFORMANCE.md](docs/PERFORMANCE.md)):

| Metric | Value |
|---|---|
| Process PSS RAM | **102 MiB** |
| `QualityAdvisor` (1080p downsampled) | **7 ms** |
| `YOLO11n-seg v1.1.0` NCNN | **80 ms** |
| `ERASE_HANDWRITING` (1080p) | **191 ms** |
| 10-page PDF generation | **633 ms** |

## Engineering & CI
- Builds, unit tests, lint, 16 KB ELF verification, APK size checks, and API 31 emulator tests run on GitHub Actions (`Android M2`).
- See [PRIVACY.md](PRIVACY.md), [AGENTS.md](AGENTS.md), and [ARCHITECTURE.md](ARCHITECTURE.md).
