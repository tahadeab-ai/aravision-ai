# AraVision v2 engineering checkpoints

PR #40 parallel checkpoint

- Completed the optional 7,998,947-byte Arabic PP-OCRv5 reader, local page suggestions, removal and integrity checks. The fresh emulator transfer passed on 4c61c28. Retain original text and the existing OCR fallback.
- Android bilingual forms improved from 44/72 to 70/72 using sparse row recognition. The 240-field numeric and 72-field multilingual gates are separate. HF archive revisions 397fe283592e3e3c04044a5b9fa9f29990a63b7a and 99de9016212607a6f69aacd1feb653ecc9449596.
- Private Kaggle FieldRank v5 development F1 reached 58.33%. HF models 521e7ec2c27dce4b6e9f6f0690d4920a9941cd51 and data 25699695c33587cf8f2567d0a6a97f7ed22be0ca. Independent full-page acceptance and physical QA remain open. No stable release authorization.
- Updated README screenshots and comparisons. Verify CI and preview artifacts before handoff.

Earlier checkpoints

PR #40 · codex/aravision-validation from 0744a22. Android workflow probe 53273543857 passed exam OCR to searchable PDF and English OCR to Arabic DOCX. Grouped per-field OCR reached 46.61% macro F1 with lower precision. Independent accuracy, full UI coverage and owner-deferred physical QA remain open.

Android column benchmark 53328365083 passed all four workflow tests. Baseline 53327279931 scored 0/120, updated 120/120 plus 120/120 wider layouts. Private HF data 5743a87e2ed5d522b65b3ca00c88f1494fe9ec56 and model archive e88ddd43d0d901b1582307644cb647b07156d741 verified. The 90% gate applies only to the synthetic numeric suite. Physical QA remains deferred.

Experimental Android spatial OCR implemented. Run 53313975943 matched four crops and both automatic fields. Translation timed out separately. Retain original OCR and defer physical QA.

Kaggle aravision-reader-v3c and aravision-fieldrank-v3d v3 completed. HF private models 6e7fdf4314ade676ceefc2831fc1df2a1bfbda6e and data 5f322d2ac8ff6418ee5dfc975c6f9d1636d5cb2b verified. Arabic mobile reader recommended for known crops only. Retain v2 for full-page comparison. No Android rollout.

FieldRank v2 completed on private Kaggle CPU (tahadhiab/aravision-fieldrank-v2 version 2). Verified private HF model 8a09a3f2eda3bd2dcd9edfd7dbed43bda2f91bbf and data fb877198f8a68e6c543e34b60d379f15348a9b33. Grouped macro F1 55.98%, candidate ceiling 59.37%. README updated. Next test Arabic label and value crops. Independent test and physical QA remain open.

FieldRank v1 completed on private Kaggle CPU (tahadhiab/aravision-fieldrank-v1). Grouped macro F1 reached 53.47%, with a candidate ceiling of 57.11%. Verified HF model revision 13c43fa82198fc033269e5ce3fca009faff1b42f and dataset revision 91bc01b603929b71aa43f978ae3ac6f6b7a883fa. README comparison recorded. Next evaluate additional OCR candidates. Keep the independent test sealed.

Previous development: `codex/aravision-v2-final` from merged `e355a58` (#38), [1.2.0 (18)](https://github.com/tahadeab-ai/aravision-ai/releases/tag/v1.2.0), [protected signing](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52340981457). Hybrid. Standards revision `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.

[Android MiniLM probe](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53109923554) passed at 3bcb45a with 11 tokenization cases, cache checks and local inference on x86_64. The optional model reranks lexical candidates. Physical ARM64 inference and in-app transfer remain unverified.

PR #40 follows merged #39 (0744a22). Workflow revisions, ambiguous invoice citations and interrupted backup tests at 5301ebd. Clean print PSM 6/7 diagnostics in research/clean_print_results.json. Phone verification deferred by owner. Open gates include full workflow UI verification, independent receipt accuracy and broader retrieval beyond FTS candidates. [Android export and recovery checks](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53092002935) passed at 885ad42. [30-minute emulator preview](https://github.com/tahadeab-ai/aravision-ai/actions/runs/53094757581) passed at 2470372 with 15,682 analyzer samples and 73.803 ms P95. Physical QA remains deferred.

Previous checkpoint — Field validation, receipt export and image total answers, scanner freshness (f57bd46), scoped retrieval (5d5413a), VLM guard evaluation (159902f). Initial [CI](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52540351475) failed on a tax heading, corrected in cac063c. [Kaggle evidence](BENCHMARKS.md) covers VLM and SQLite prototypes. [Android checks](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52543565055) and [security](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52543564948) passed at c96457c. OCR comparison completed on synthetic validation data. Next validate on independent receipts and physical Android hardware. DEVICE_VERIFICATION_PENDING — adb returned no devices. No stable publication authorized. Historical checkpoints below apply only to their respective commits.

Sequence: guard OCR writes and export recovery, verify bilingual layouts and capture quality, expand document workflows and retrieval, then evaluate physical devices and held-out research data. Keep the release version unchanged during development.

| Stage | Status | Evidence and remaining work |
| --- | --- | --- |
| Reliability | IN_PROGRESS | Cleaned-page OCR is isolated, final rasters have digests and line geometry, Room v6 and scanner persistence are integrated. Cloud schema 52064235618, identity ffc0f7fe72ef3db6431917f6c0f42ae5. Verify PDF extraction, backup restore and interrupted transfers. |
| Design | IN_PROGRESS | Home, Library, Tools and Settings, responsive navigation, bilingual controls and runtime captures. Inspect actual screenshots and test large fonts, keyboard, camera and tablet. |
| Capture | IN_PROGRESS | Local contrast, clipped edges, shadow and motion gates with smoothed overlay. Physical camera calibration and false capture rates remain unmeasured. |
| Intelligence | IN_PROGRESS | Scoped FTS, input normalization, provenance, review labels, serialized inference and pack controls. No semantic model or calibrated scores. |
| Evaluation | IN_PROGRESS | 25 local research checks, [two synthetic semantic probes](../research/SEMANTIC.md) and two [Kaggle OCR validation runs](../research/OCR_VALIDATION.md) on 368 images. Real camera and Android model accuracy remain open. See [research protocol](../research/README.md). |
| Release | BLOCKED | Integration, physical ARM64 QA and release review remain open. |

## Vision model compatibility

Private Kaggle CPU probes tahadhiab/aravision-vlm-c4caf71 v5 and v6 used the verified Q4 pack and projector. b8500 rejected the display-prompt switch. Both b8500 and b10000 failed on the fused Qwen3.5 tensors after removing it. Pin b13747 at 6a1e889f728c662bff50916d71152465b059c69f for Android builds. No signing was run.

The original template produced zero exact answers within 32 tokens. The direct template returned both printed totals correctly (138.00 and 56.70) but selected tax 8.00 when the total was absent. Keep extracted fields under human review. The [probe](../research/vlm_probe.py) uses three synthetic English invoices, two CPU threads and one process per image (29.96–31.03 seconds including startup). This is a compatibility smoke test. Arabic documents, missing field reliability and Android ARM64 execution remain open.

## Semantic evaluation

Private Kaggle CPU runs compared quantized multilingual E5 and MiniLM with SQLite FTS5 and rank fusion. MiniLM led on initial ranking but its experimental threshold returned results for seven of eight absent queries on a separate challenge. Keep lexical search enabled. Real relevance labels, ARM64 latency, memory, indexing and rejection quality remain unverified.

## Import and recovery follow-up

The 0e9d894 rerun passed 144 JVM tests after a mixed-import failure on the first attempt. The scanner shared an error flag for skipped files and save failures. Separate the warning and assert both portrait and landscape behavior. Exercise a truncated transfer and a changed archive after preview before normal restore. [Android CI](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52278179517) passed 144 JVM tests and emulator recovery on c4caf71. The intermittent failure has no confirmed root cause.

## Continuation in [PR #38](https://github.com/tahadeab-ai/aravision-ai/pull/38)

- Guard OCR writes against stale rows, concurrent vault moves and modified files. Store the engine that actually ran. Protect formula-like receipt labels in CSV.
- Add six tool routes to the four existing workflows. Notes use a three-sentence extractive summary. The report compares two inputs, and book splitting uses an adjustable gutter. Workflow state across process death still needs verification.
- Wrap source selectors and translation actions. Keep attached image chat separate from the library. Filter stored threads with inaccessible citations before display.
- Reject invalid geometry, non-finite readings and malformed camera samples. Physical thresholds require labeled sequences.
- Thirteen research tests passed locally. The paired evaluator still needs authorized real inputs. No real retrieval scores or device speedups are claimed.
- Device harness: two resolutions, warm-ups, repeated timings, sampled PSS / native / Java memory, thermal endpoints and a local image picker. Physical ARM64 and actual model timings are DEVICE_VERIFICATION_PENDING.
- First build 52227985833 failed due to a missing scanner import. Runtime passed in 52228507342 after the fix. Lint flagged configuration access in the default book direction. Use the current Compose layout direction. The disposable emulator now covers 320dp, Note-sized, 150% font and 800dp profiles, including an IME visibility assertion. Use the current PR checks for subsequent revisions.

## Pre-merge evidence

[8122944](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52231272118)
passed 143 JVM tests and Android emulator, build, crop and security checks. The
runtime artifact includes 113 PNGs. Inspected Arabic dark and English light Home
at 320dp, 150% font, Note-equivalent and tablet, plus visible IME, chat and translation.
These profiles run on an emulator. Physical device verification is pending.
The generated 960x1280 fixture measured p50 72.24 ms for handwriting removal
and 263.05 ms for a 10-page PDF. Peak sampled PSS was 136,669 KiB.
Follow-up hardening limits individual model inputs to 32 MiB and requires
an exact cited page. The checks attached to the PR head supersede earlier runs.

## Verification log

- Local checks pass for 534 app and 117 scanner keys, six SQL checks through Room v6, three APK security tests and seven synthetic research tests. The offline pack check covers three source revisions and seven digest declarations. No model weights were downloaded for these checks.
- `cdf342a` passed 133 JVM tests including searchable PDF extraction. The subsequent lint fixes are included in `b128c2b`.
- [b128c2b](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52084315579) passed build and crop. Debug APK 45,431,611 bytes, unsigned release APK 38,385,440 bytes. Runtime failed. These measurements apply only to this revision.
- [8dbebc1](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52084818514) failed the new 100-document picker test while waiting for Compose idle. Studio stalled after opening Merge PDFs. Navigation stalled switching the Home theme. The controls were visible in the captured frames.
- [362e744](https://github.com/tahadeab-ai/aravision-ai/actions/runs/52115683223) removes live blur, bounds the picker and preserves first-attempt frames on timeout. Security, crop and both runtime navigation tests passed. Studio matched both the Book search field and its result. The picker still timed out on the JVM. Follow-up changes target the actionable Book row and expand the picker inline to avoid a nested dialog window.

## Historical evidence (superseded checkpoint)

# AraVision AI execution checkpoint

- Current task: T29 CI_VERIFIED · final approval gate, production BLOCKED. Last completed: T28 by user acceptance for preparation. Physical checks remain open. [Acceptance matrix and manual checks](T28_QA.md).
- Latest verified product commit: f8046c8645fffdf7108e869badac35d49b54ed2d.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50614142467) passed crop, build, 72 JVM tests, lint (75 warnings), packaging, test signing and API 31 runtime. 51 screenshots. Secret scanning disabled. 0.2.4 (6) ARM64 APKs and metadata matched downloaded checksums. [Test report](../VERIFICATION.md) · [release procedure](RELEASE.md).
- Limits: encrypted AVB2 only. Draft originals become a document. Settings and flags follow the Room transaction. See [backup limits](BACKUP.md), [interoperability](INTEROPERABILITY.md) and [library search](LIBRARY.md).
- Blockers: Phone and tablet NOT VERIFIED. License notices, dependency security and performance review open. ARM64 preview signer differs from RC1. Production signing and backed-up upgrade unverified. Keep binaryRepo and metadataPin unset pending approval of separate distribution and trust key.
- T28: verify SAF providers, sharing, large and encrypted documents, page restore, gestures, rotation and theme/locale matrix on hardware. Verify inbound VIEW/SEND grants, picker cancellation, revoked permissions, offline providers, partial writes, and multi-PDF recipients. Library imports retain private originals. Reader-only imports use cache. Password entry is unsupported. Check multi-file selection, split saves, searchable text, signed inputs and interrupted writes. Check stylus, mixed Arabic/English shaping, watermarks, zoom alignment and saved copies on hardware.
- Next task ID: T29 final gate. No merge or publication.

## Pending physical-device checks — final integrated QA

- T28: profile physical cold start, CameraX first frame, analysis freshness, shutter to preview, enhancement, warp, PDF generation/render, thumbnails, SQL, recomposition and navigation frame times. Repeat varied 1/8/32-page scans on low-RAM hardware with PSS, peak RSS, allocation, cancellation and temp storage monitoring.
- T28: verify AVB2 cross-device passwords including Arabic, SAF cancellation, full disk, process death around commit, draft sources, preference opt-in and conflicting libraries on hardware.
- T28: exercise T21 Tools in both locales, real SAF saves, peak memory, oversized images, searchable text and vector fidelity, no savings, cancellation during external writes and process death.
- At T28 verify long PDF batches under memory and disk pressure, interruption, SAF provider failures, sharing, print scale and EXIF orientation on physical devices.
- At T28 verify prolonged manual/auto batches, removal lockout, thumbnail order, selective filters, retakes, interruption and low-storage recovery on real cameras.

- At T28 check tall receipt detail and section order, card guides and side retakes, whiteboard glare and perspective, and natural photo colors.

- At T28 check real document edges and print detail, all EXIF orientations, RTL gesture alignment, pinch/pan precision and memory pressure on large imports.
- At T28 validate automatic capture on real documents, quality thresholds, preview latency, batch duplicate suppression, manual override, capture timeout and interrupted shots during rotation, navigation, backgrounding and permission revocation.
- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 measure live analysis latency and check overlay alignment, motion recovery, partial pages, dim scenes and manual fallback on physical cameras.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF merging remains outside T18.
- At T28 check nested folder moves, tags, interruption during copies, low storage, large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
- At T28 check Settings and Tools with TalkBack and large fonts, verify draft continuity across language and theme changes, and repeat Viewer rotation after import.
- At T28 check large EXIF photos near the pixel limit on low-memory hardware, slider latency, Arabic layout, and paper shadows under real lighting.
- At T28 verify two-page export and reopen with asymmetric edits, physical retakes, off-center bindings and rotated Arabic and English books on low-memory phones.
