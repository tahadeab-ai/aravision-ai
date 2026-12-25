# AraVision AI — Permanent Engineering Rules (`v0.6.x`)

## 1. Active Architecture & Hard Constraints
- **APK Budget:** Release APK must stay strictly **`< 50 MB`** (`arm64-v8a` only). Every packaged `.so` must be **16 KB ELF page aligned** (`scripts/verify.py`).
- **Zero Model Weights in Git / APK:** Never commit `.bin`, `.param`, `.gguf`, `.onnx`, `.tflite`, `.pt`, or `.safetensors` files. All AI weights are delivered exclusively via HTTPS OTA downloads pinned to exact commit revisions, byte sizes, and `SHA-256` digests.
- **Single-Model-In-Memory:** Always call `NcnnYoloSegDetector.releaseActive()` (via `AraDegDocRuntime.releaseDetector`) before spawning `libllama_mtmd.so` so NCNN and llama.cpp never compete for RAM.
- **Single Source of Truth for Model Paths:** Always use `VlmFiles.modelsDir(ctx.filesDir)` for AraDegDoc VLM downloads and runtime loading. Never hardcode `"models/vlm"`.
- **Non-Blocking Native Execution:** `AraDegDocRuntime.awaitProcess` must drain `stdout` and `stderr` concurrently on capped daemon threads before calling `process.waitFor(timeout)`.
- **Room Database Discipline:** Keep `exportSchema = true` with explicit `Migration` objects (`2 -> 3` FTS5, `3 -> 4` `expiryEpochMs`). Never use `fallbackToDestructiveMigration`. Commit updated schema JSONs.
- **SQLite-First Search:** Query `page_search` with `ORDER BY bm25(page_search) LIMIT :limit` and load only matched rows via `pagesByIds(...)`. Never load `allPages().first()` into RAM for search/RAG.
- **Bilingual Parity:** Every UI string must exist with identical format specifiers in both `values/strings.xml` and `values-ar/strings.xml` (`scripts/verify.py`). Zero hardcoded UI strings and zero unwired helper classes.

## 2. Cloud-First Verification
- Do **not** run heavy local Android/NDK builds on Windows.
- Push branches to GitHub and verify via GitHub Actions (`Android M2`: `crop`, `build`, `runtime`).
- Release signing (`sign.yml`) runs only via `workflow_dispatch` on protected `main` after `Android M2` succeeds for the exact `HEAD` commit.

## 3. Git & Security
- Switch `gh auth` to `tahadeab-ai` for repository writes and releases.
- Never embed tokens, signing keys, or credentials in source code or logs.
- Never log scanned document text or user prompts.
- Preserve production `applicationId` (`ai.tahadeab.aravision`) and signing identity.
