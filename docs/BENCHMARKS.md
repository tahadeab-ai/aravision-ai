# AraVision AI: An Offline-First Multimodal Document Intelligence System for Arabic-English Documents on Resource-Constrained Android Devices

## Abstract

A receipt reader can extract a plausible amount from the wrong line, and a search engine can retrieve a plausible page for a question the library cannot answer. We study both errors on synthetic Arabic and English documents. Bilingual label handling raised the best normalized field macro F1 from zero to 0.4432. Dense retrieval improved top-five coverage but returned unrelated pages on negative probes. A label check prevented one observed tax substitution. These results support retaining manual review and measuring rejection separately from ranking.

## Problem and architecture

Can an offline reader preserve a useful answer while declining an unsupported one? The Android pipeline combines local page capture, optional OCR, label-based field extraction and scoped SQLite FTS5 retrieval. It serializes heavy inference and releases the scanner detector before starting llama.cpp. Reviewable exports carry original and normalized values, evidence, source page when unique, method and status. An absent total stays empty. A user can correct it before export.

## Printed totals

Private Kaggle CPU run aravision-guard-159902f v1 used [source 159902f](../research/vlm_probe.py), the b13747 vision template, pinned Q4 weights and a separate transcription prompt. Both passes use the same model, so errors can correlate. All three images are synthetic English invoices. [Raw observations and image hashes](../research/vlm_guard_results.json) include per-pass timings.

| Printed total | Direct answer | Checked answer | Direct / transcription seconds |
|---|---|---|---|
| 138.00 | 138.00 | 138.00 | 30.48 / 32.75 |
| 56.70 | 56.70 | 56.70 | 29.25 / 32.31 |
| Absent, tax 8.00 | 8.00 | Empty, review | 29.13 / 31.32 |

Direct exact agreement was 2/3. Counting abstention on the missing field as correct gave 3/3. There was one negative example. Android total questions use a labelled transcription directly to avoid paying for both passes. This probe cannot establish Android latency or a population error rate.

## Retrieval

Kaggle CPU run aravision-index-c6c7e8f v1 used 16 synthetic documents, 32 positive queries and four absent probes. The separate challenge contained 16 positive and eight absent queries. [Results](../research/index_results.json) and [protocol](../research/SEMANTIC.md) distinguish the SQLite index from in-memory ranking.

| Method | Recall@5 | MRR | Initial index ms | Median query ms | Challenge negatives returning hits |
|---|---:|---:|---:|---:|---:|
| BM25 | 0.344 | 0.307 | — | — | 3/8 |
| E5 | 0.875 | 0.827 | 196.83 | 11.53 | 3/8 gated |
| MiniLM | 1.000 | 0.958 | 181.55 | 9.81 | 7/8 gated |

An unchanged second sync encoded zero pages for each model. Dense ranking recovered paraphrases, but MiniLM accepted seven absent queries. BM25 remains the shipping default. The incremental SQLite prototype is Python research code. Android tokenizer equivalence, runtime packaging, memory use and independent calibration remain open.

## OCR and external validity

[OCR validation](../research/OCR_VALIDATION.md) uses 92 base documents with four degradation levels each. Substring hits can confuse a tax with a total. Exact anchored extraction is evaluated separately. Complete reference transcripts, line ordering and a licensed non-sensitive real corpus with family, session and near-duplicate groups are required for field and language claims. Keep the held-out split sealed.

## Release gates

The v1.2.0 APK is 38,454,208 bytes. That measurement applies only to the signed baseline. Verify the candidate independently. No physical Android device was attached. Open gates include Arabic/English clean CER ≤5%/3%, field macro F1 ≥90%, real Recall@5 ≥90%, citation precision ≥95%, unsupported answers ≤5%, rejection ≥90%, camera P95 ≤150 ms, 30-minute capture, 100-page PDF memory and recovery without data loss. See [device procedures](T28_QA.md), [performance](PERFORMANCE.md) and [execution state](EXECUTION_STATE.md). No production readiness claim follows from these diagnostic runs.

## Bilingual receipt extraction on Kaggle CPU

Each mode processed the same 368 synthetic validation images from 92 groups. The first parser (717fff5) scored zero macro F1 across all modes. Inspection revealed values preceding bilingual labels and invisible direction marks. After adapting the parser (462c4c6), the [paired results](../research/ocr_results.json) were as follows.

| Tesseract PSM | Raw macro F1 | Normalized macro F1 | Normalized total F1 | p95 ms |
|---|---:|---:|---:|---:|
| 3 | 0.3703 | 0.3805 | 0.4213 | 1507 |
| 4 | 0.3663 | 0.3773 | 0.4252 | 1498 |
| 6 | 0.1911 | 0.2358 | 0.1884 | 2050 |
| 11 | 0.3911 | 0.4432 | 0.4419 | 1679 |

PSM 11 led on normalized macro F1. Validation examples informed parser changes, so independent testing remains necessary. These Python field scores measure extraction after OCR. They do not establish character accuracy, Kotlin parity or phone latency. Keep manual review enabled.

## Ablations and error analysis

Holding PSM 11 fixed, the revised parser gained 44.32 percentage points over the original normalized score. The revision changed both label direction and bidirectional mark handling, so the individual contributions cannot be isolated. With that parser, switching from PSM 3 to 11 gained 6.27 points at a cost of 172 ms in p95 latency. Normalizing PSM 11 values added 5.21 points over raw scoring. Four variants of one receipt are related observations. The 92 document groups are the appropriate unit for future resampling.

For retrieval, the BM25 baseline found a relevant item for 11 of 32 positive queries. MiniLM recovered all 32, yet rejected only one of eight absent challenge queries. Returning a hit does not establish that an answer was generated. Citation precision and unsupported-answer rates require separate answer-level evaluation. For the visual model, removing the check caused the only missing-total case to fail. A single negative cannot estimate the frequency of such substitutions.

## Android evaluation

At [a031e1e](https://github.com/tahadeab-ai/aravision-ai/commit/a031e1e), the [first run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52938937840/attempts/1) built the app and passed crop tests. A Compose wait expired after 15 seconds. The [retry](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52938937840/attempts/2) passed at the same revision. This leaves a possible intermittent failure. Inspect the runtime-evidence artifact for emulator captures. Physical testing was deferred by the owner until after engineering delivery. Earlier phone measurements apply only to the versions identified in the performance report.

## Reproducibility and references

From the repository root, run `python -B -m unittest discover -s research` to check the evaluation code. Regenerating model outputs requires the corresponding data and model assets on a cloud runner. The committed summaries permit numerical inspection without fetching weights. Private Kaggle inputs limit independent replication. Preserve the dataset revision, image groups, model pins and runtime configuration when repeating the comparisons.

- [OCR evaluator](../research/validation_ocr.py) and [Tesseract 5.3.4 results with language-pack hashes](../research/ocr_results.json).
- [Retrieval experiment](../research/semantic_probe.py), [incremental SQLite implementation](../research/semantic_index.py) and [ranking results](../research/index_results.json).
- [AraDegDoc model card](https://huggingface.co/tahadhiab/aradegdoc-vlm-gguf), [visual evaluation code](../research/vlm_probe.py) and [per-image responses](../research/vlm_guard_results.json).
