# Third-Party Notices & Open-Source Attribution

AraVision AI **v1.0.0** includes or integrates the following open-source libraries, native SDKs, platform services, and optional on-device AI model packs. License identifiers reflect the audited versions in Gradle and CMake manifests across `app/`, `core/*`, and `feature/*`.

---

## Native & Computer Vision / AI Runtime Dependencies

| Component | Version / Artifact | License | Source / Notes |
|---|---|---|---|
| **OpenCV** | `org.opencv:opencv:4.12.0` (`:core:opencv`) | Apache-2.0 | [opencv/opencv](https://github.com/opencv/opencv) — image processing, perspective warp, quality analysis, and handwriting removal |
| **Tencent ncnn** | `ncnn-20261020-android` (`:core:opencv` CMake, SHA-256 pinned) | BSD-3-Clause | [Tencent/ncnn](https://github.com/Tencent/ncnn) — statically linked into `libaradetector.so` (`arm64-v8a`, 16 KB ELF aligned) |
| **llama.cpp** | Static `arm64-v8a` `libllama_mtmd.so` | MIT | [ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp) — multimodal GGUF inference runtime for optional on-device VLM execution |
| **Tesseract / Leptonica** | `cz.adaptech.tesseract4android:tesseract4android:4.9.0` (`:core:inference`) | Apache-2.0 (Tesseract) / BSD-2-Clause (Leptonica) | [adaptech-cz/Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android) — offline Arabic + English OCR engine |

---

## Document, Barcode & Utility Dependencies

| Component | Version / Artifact | License | Source / Notes |
|---|---|---|---|
| **PDFBox-Android** | `com.tom-roush:pdfbox-android:2.0.27.0` (`:core:pdf`) | Apache-2.0 | [TomRoush/PdfBox-Android](https://github.com/TomRoush/PdfBox-Android) — PDF generation, merge, split, encryption, searchable text layer, and destructive redaction |
| **ZXing Core** | `com.google.zxing:core:3.5.3` (`:app`) | Apache-2.0 | [zxing/zxing](https://github.com/zxing/zxing) — offline QR & barcode decoding and generation |
| **Dagger Hilt** | `com.google.dagger:hilt-android:2.56.2`, `hilt-compiler:2.56.2` (`:app`) | Apache-2.0 | [google/dagger](https://github.com/google/dagger) — dependency injection |
| **Kotlinx Coroutines** | `kotlinx-coroutines-android:1.10.2` (`:core:opencv`), `kotlinx-coroutines-play-services:1.9.0` (`:core:inference`) | Apache-2.0 | [Kotlin/kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) |

---

## AndroidX / Jetpack Dependencies

All AndroidX / Jetpack libraries used in AraVision AI are licensed under **Apache-2.0**:

- **Jetpack Compose BOM:** `androidx.compose:compose-bom:2025.05.01` (`material3`, `foundation`, `material-icons-core`) — `:app`, `:feature:library`, `:feature:sandbox`, `:feature:scanner`
- **Room & SQLite Bundled:** `androidx.room:room-runtime:2.7.2`, `androidx.room:room-compiler:2.7.2`, `androidx.sqlite:sqlite-bundled:2.5.2` — `:core:database` (FTS5 full-text search)
- **CameraX:** `androidx.camera:camera-camera2:1.4.2`, `camera-lifecycle:1.4.2`, `camera-view:1.4.2` — `:feature:scanner`
- **Activity Compose:** `androidx.activity:activity-compose:1.10.1` — `:app`, `:feature:scanner`
- **Lifecycle:** `androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.1`, `lifecycle-runtime-compose:2.9.1`, `lifecycle-viewmodel-compose:2.9.1` — `:app`, `:feature:scanner`
- **WorkManager:** `androidx.work:work-runtime-ktx:2.10.1` — `:app`
- **Biometric:** `androidx.biometric:biometric:1.1.0` — `:app`
- **ExifInterface:** `androidx.exifinterface:exifinterface:1.4.1` — `:feature:scanner`

---

## Google ML Kit (Play Services)

| Component | Version / Artifact | License / Terms | Notes |
|---|---|---|---|
| **ML Kit Document Scanner** | `com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1` (`:app`, `:feature:scanner`) | Google APIs Terms of Service | On-device Pro document scanning |
| **ML Kit On-Device Translation** | `com.google.mlkit:translate:17.0.3` (`:core:inference`) | Google APIs Terms of Service | On-device 6-language translation packs downloaded on first use |

---

## Optional OTA AI Model Packs (Not Bundled in Git or APK)

AraVision AI **ships zero model weights in Git or the APK**. All AI model weights are optional, user-initiated HTTPS downloads verified by pinned commit revision, byte size, and `SHA-256` digest via [`tahadeab-ai/edge-modelops-registry`](https://github.com/tahadeab-ai/edge-modelops-registry) (`model-v1.0.7`):

| Model Pack | Repository | License | Notes |
|---|---|---|---|
| **YOLO11n-seg v1.1.0 NCNN** | [`tahadhiab/aravision-yolo11n-doc-seg-ncnn`](https://huggingface.co/tahadhiab/aravision-yolo11n-doc-seg-ncnn) | **AGPL-3.0** | Optional standalone page segmentation detector (~5.7 MB). Distributed separately via OTA; not linked into the APK. |
| **AraDegDoc VLM 2B (GGUF)** | [`tahadhiab/aradegdoc-vlm-gguf`](https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf) | **Apache-2.0** | Optional multimodal Arabic degraded-document vision-language model pack (`Q4_K_M` + `mmproj` + `LoRA`, ~1.98 GB). |
| **Tesseract `ara+eng` fast models** | `tesseract-ocr/tessdata_fast` (pinned revision) | **Apache-2.0** | Optional offline Arabic + English OCR language data (~5.5 MB). |

---

## Offline pack audit

Run `python scripts/verify.py` from the repository root to check the pinned
revisions, artifact counts, positive byte sizes and digest formats without
downloading weights. The detector, OCR and VLM packs are optional. License
labels above describe the recorded upstream terms. Recheck the exact revision
and any base model obligations before redistributing a pack. A passing
structural check does not establish redistribution rights or model accuracy.

## Test-Only Dependencies

- **JUnit 4:** `junit:junit:4.13.2` (EPL-1.0)
- **Robolectric:** `org.robolectric:robolectric:4.14.1` (MIT)
- **AndroidX Test / Espresso:** `androidx.test:runner:1.6.2`, `androidx.test.espresso:espresso-intents:3.6.1` (Apache-2.0)

---

For privacy and network-access disclosures, see [PRIVACY.md](PRIVACY.md).

## Development branch · optional local reranking

- [ONNX Runtime Android 1.22.0](https://github.com/microsoft/onnxruntime/tree/v1.22.0) is bundled as a runtime dependency. [MIT license and copyright](docs/ONNXRUNTIME-LICENSE.txt) · [Upstream notices](https://github.com/microsoft/onnxruntime/blob/v1.22.0/ThirdPartyNotices.txt).
- [sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2](https://huggingface.co/sentence-transformers/paraphrase-multilingual-MiniLM-L12-v2/tree/e8f8c211226b894fcb81acc59f3b34ba3efd5f42) is an optional Apache-2.0 download. The app fetches the unmodified tokenizer and quantized ARM64 ONNX export. [Pinned sizes and digests](core/inference/src/main/java/ai/tahadeab/aravision/core/inference/MiniFiles.kt).
