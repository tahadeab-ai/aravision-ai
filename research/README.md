# AraVision ScanBench

Python 3.11+, standard library only. The Android crop smoke check in
`scripts/Benchmark.java` remains separate. ScanBench scores saved predictions.
It does not train, download, or run models. No raw benchmark data is distributed here. See the separate
[OCR validation](OCR_VALIDATION.md) for measured cloud diagnostics. The small inputs in the test suite check arithmetic only.

## Protocol

1. Obtain authorized data and record license, revision and checksums in private
   storage. Keep images, OCR, questions, annotations, and predictions outside Git.
   Use opaque IDs. Never use personal identifiers in run names.
2. Group before fitting transforms, indexes or thresholds. Assign every connected
   component of document sources and camera sessions to exactly one split. Include
   every source in composite captures. Derivatives inherit source and session IDs.
   Deduplicate originals before assigning IDs. Freeze and hash the manifest.
3. Validate the manifest, then score all paired variants on validation with the same
   reference rows. Change one axis from `ablations.json` at a time. Record device,
   preprocessing, model revision and SHA-256, engine, seed, warm-up and run count.
   Skip unavailable variants explicitly. Lock selection before a single test pass.
   For retrieval, build a separate permitted index for each evaluation split.
4. Use private Kaggle or Colab sessions for large corpora. Only unit checks and
   tiny smoke inputs belong on a development machine. A release comparison
   requires verified device measurements and reviewed annotations.

From repository root, with private paths supplied by the operator:

```sh
python -B -m unittest discover -s research -v
python -B research/scanbench.py /private/manifest.jsonl
python -B research/scanbench.py /private/manifest.jsonl --split validation --run raw=/private/raw.jsonl --run enhanced=/private/enhanced.jsonl
```

## JSONL contract

One UTF-8 object per line. See `manifest.schema.json` for identifiers, split,
slices and task. A prediction row has `id` and a `prediction` object.
Every run must cover precisely the selected IDs, even failures and abstentions.
Optional numeric `latency_ms` and `peak_mib` report support, mean, maximum
and nearest-rank p95. For RAG time the whole query. Null means no denominator.
The CLI emits aggregate metrics and hashes only. It validates group integrity
and task inputs during scoring. JSON Schema validation is a separate optional check.

| Task | Gold | Prediction |
| --- | --- | --- |
| scan | Boolean `positive`, optional `mask`, `quad`, nested `ocr` | Boolean `captured`, reviewed `usable` and `clipped` for positive captures, matched `mask`, `quad`, optional `static_quads` sequence and transformed `ocr` |
| ocr | Nonempty `text`, `language` (ar, en, mixed), optional arrays `numbers`, `dates`, `order` | `text` and corresponding arrays in reading order |
| extraction | `fields` JSON object | `raw` JSON string, boolean `abstain`, answer-level `confidence` in [0,1] for attempted answers |
| rag | Array `relevant` of passage IDs, `language` (ar or en) | Unique `ranking`, `citations` IDs, independently reviewed booleans `correct` and `unsupported` |

Masks are same-grid row-major bit strings. Use one designated target per row
in multi-document scenes. Quads are clockwise TL, TR, BR, BL in [0,1] image
coordinates. Missing detections score zero quad IoU. Corner error averages
Euclidean distances on detected targets. Static jitter averages consecutive
corner distances per fixed-camera sequence. Lower jitter is better. Clipping
is conditional on positive captures. Success requires a usable unclipped
capture. False capture rate uses negatives only.

OCR applies NFC and collapses whitespace, preserving punctuation, digits,
case and diacritics. CER and WER aggregate edit counts over reference lengths.
Mixed text and annotation arrays use per-document exact match. Extraction
uses micro field precision and recall, field macro F1, strict object equality,
object validity and ten equal-width confidence bins on attempted answers.
RAG uses binary relevance. Recall and nDCG use five results. MRR uses the
full ranking. Unanswerable rows affect answer metrics only. Citation precision
counts unique cited IDs against the annotated set. Grounding requires a
correct supported answer and a relevant citation when answerable.
The language gap is Arabic minus English grounded accuracy.

## Synthetic bilingual model diagnostic

[Results and reproducibility](SEMANTIC.md) cover two quantized encoders and a separate near-match challenge. These authored examples are independent of private ScanBench inputs.

## Paired retrieval evaluation

Run in a private Kaggle or Colab session with permitted, precomputed embeddings.
Use a fixed multilingual encoder revision for queries and passages. Fit any
preprocessing on train only. Freeze the retrieval parameters on validation.

```sh
python -B research/retrieval.py manifest.jsonl passages.jsonl queries.jsonl --split validation
```

- Each RAG manifest row must additionally specify `allowed_passages`, an explicit array of permitted passage IDs.
- Each passage row has `id`, `source_id`, `split`, `active` (true), `private` (false) and a finite nonzero `vector`.
- Each query row has the matching `id`, `vector` and the app's ordered `bm25` passage IDs for that exact scope.
- Supply one split at a time. Include negative queries with empty relevance sets. Report answer quality separately.

The offline evaluator ranks normalized vectors by cosine similarity and combines
the two rankings with reciprocal rank fusion (k=60). Ties use opaque passage ID.
Only aggregate Recall@5, MRR, nDCG@5, counts and file hashes are emitted.
It does not deploy an embedding model or change Android search. Real-world
quality, latency, memory, licensing and on-device compatibility remain unverified.
