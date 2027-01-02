# Bilingual retrieval diagnostic

Private Kaggle CPU run tahadhiab/aravision-semantic-c4caf71 v2. The [aggregate output](semantic_results.json) contains fixture hashes, model revisions, sizes, timings and ranking metrics. No user documents were used.

## Ranking on authored examples

16 fictional passages each have one Arabic and one English query. Exactly one passage is relevant per positive query. Four additional questions have no answer. SQLite 3.45.1 mirrors the Android FTS5 prefix OR query on this all-active corpus. This omits Android UI, OCR and access-control processing. Cross-language counts cover the 16 questions whose language differs from their target.

| Method | Top five hits / 32 | Cross-language / 16 | MRR | nDCG@5 | Nonempty negatives / 4 |
|---|---:|---:|---:|---:|---:|
| BM25 | 11 | 0 | .307 | .317 | 2 |
| E5 cosine | 28 | 12 | .827 | .825 | 4 |
| E5 + BM25 RRF | 27 | 11 | .719 | .734 | 4 |
| MiniLM cosine | 32 | 16 | .958 | .969 | 4 |
| MiniLM + BM25 RRF | 32 | 16 | .847 | .886 | 4 |

RRF uses k=60. Unthresholded dense retrieval always returns candidates. A retrieved candidate does not imply an answer was generated.

## Separate near-match challenge

For each encoder, accept only a top score strictly above the maximum of its four initial negative scores. Apply this rule unchanged to eight new passages in four similar pairs, 16 answerable queries and eight absent queries. No challenge scores were used to select the cutoff.

| Method | Correct first / 16 | Nonempty negatives / 8 |
|---|---:|---:|
| BM25 | 10 | 3 |
| Either encoder without rejection | 16 | 8 |
| E5 gated | 12 | 3 |
| MiniLM gated | 14 | 7 |

MiniLM ranked well but its threshold rejected only one absent query. Four calibration examples are insufficient for production. Keep BM25 as the app default. Obtain independently labeled OCR documents with ambiguous identifiers and negative questions before tuning further. Reserve a fresh test split. No performance on real libraries is inferred.

## Reproduction

Run semantic_probe.py from the research directory on a private internet-enabled Kaggle CPU session with Python, NumPy, requests, tokenizers and onnxruntime 1.22.1. The original script bundled the same check, average, retrieval_metrics and fuse functions from the adjacent modules. The probe verifies SHA-256 before loading both tokenizer and ONNX assets. See MODELS for immutable revisions. It uses one ONNX intra-op thread, 128-token truncation, masked mean pooling, L2 normalization, E5 role prefixes and a 384-dimensional index. No weights ship with the app.

One warm-up followed by 36 sequential queries gave median tokenization, encoding and ranking times of 9.31 ms for E5 (135,429,554 bytes including tokenizer) and 7.86 ms for MiniLM (127,493,916 bytes). These x86 CPU measurements exclude download, startup and indexing. ARM64 compatibility, battery, thermal behavior and Android memory use remain unverified.

## Incremental SQLite diagnostic

Bundle semantic_index.py, semantic_probe.py, retrieval_calibration.py, metrics.py, retrieval.py and scanbench.py together. Run the probe on a private Kaggle CPU with the dependencies above. [Run c6c7e8f](index_results.json) reports separate SQLite timings and unchanged-sync checks. The allowed page set must be refreshed after visibility changes. The Python index remains a separate experiment. The Android candidate cache below only reranks FTS matches.

## Generated invoice stress test

Run `python -X utf8 research/retrieval_calibration.py` for the CPU-only SQLite FTS5 baseline. Synthetic validation uses 100 invoices, 100 positive questions and 40 negatives. The test partition uses separate identifiers for 500 invoices, 500 positive questions and 200 negatives. Half of the positives cross languages. Negatives use an absent identifier or a mismatched date. All prompts expose exact anchors and the two partitions share templates.

In the local Python run, BM25 returned the correct first candidate for all 500 positives but returned candidates for all 200 negatives. Requiring a unique match for the identifier and date at rank one preserved 500 correct first results and rejected all 200 negatives. This measures a narrow consistency rule. It cannot establish rejection quality for free-form questions, OCR errors, citations or answer generation.

The Kaggle probe also runs dense and reciprocal rank fusion variants with rank constants 5, 20 and 60. For each method it selects a minimum cosine and margin on validation, prioritizing negative rejection, then correct first results, then stricter cutoffs. The margin compares the chosen candidate against the strongest dense alternative. The [README comparison](../README.md#retrieval-and-answer-safeguards) records the subsequent Kaggle run on 500 answerable questions and 200 absent queries.

## Android candidate reranker

Download the optional MiniLM pack from the model manager. Deleting the pack restores BM25-only ranking. The application retrieves up to 30 eligible FTS pages and combines their BM25 and cosine ranks with reciprocal rank fusion (constant 5, one-based ranks). Exact entity and citation support checks still apply. A query with fewer than two lexical candidates bypasses the model. This chat path cannot retrieve a passage that FTS missed. The separate Library suggestion action below can.

The encoder uses one thread, at most 128 tokens including delimiters, unpadded mean pooling and L2 normalization to 384 floats. The input prefix is capped at 4,096 UTF-16 code units. Only the current candidate set is retained in the private SQLite cache. A text change or revision mismatch prevents reuse. There is no background full-library scan. Missing or invalid files and inference errors fall back to the original ranking. Cancellation propagates.

To reproduce the diagnostic, dispatch Android M2 with the MiniLM probe enabled. The runner verifies asset lengths and SHA-256 before copying to the disposable emulator. The tokenizer test compares IDs against Hugging Face reference vectors. The inference test compares an Arabic invoice query with English related and unrelated passages, repeats the lookup and checks model and index removal. The probe uses local files and does not test the in-app network path.


## Empty-search suggestions

The Library action uses cosine similarity independently of lexical rank. It scores up to 64 pages, takes the best page per document, and requires a top score of at least 0.45 and a margin of at least 0.10 over the next document. These exploratory thresholds were fixed before running the eight-document Android challenge. Numeric identifiers and dates stay on the exact-match path. Candidate limits can exclude relevant pages. The [Android test](../app/src/androidTest/java/MiniRankerTest.kt) exercises database visibility separately from the fixed scoring challenge. Results are reported in the [README](../README.md).
