# AraVision v2 engineering checkpoints

Branch `feat/aravision-v2-production` | baseline `11a8af2` (1.0.0 / 16). Hybrid, production app and separate research. Standards `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.

Previous checkpoint: `3a28791`. Current revision is the branch HEAD. Version remains 1.0.0 / 16. No production signing or publication.

| Stage | Status | Evidence and remaining work |
| --- | --- | --- |
| Reliability | IN_PROGRESS | Cleaned-page OCR is isolated, final rasters have digests and line geometry, Room v6 and scanner persistence are integrated. Cloud schema 52064235618, identity ffc0f7fe72ef3db6431917f6c0f42ae5. Verify PDF extraction, backup restore and interrupted transfers. |
| Design | IN_PROGRESS | Home, Library, Tools and Settings, responsive navigation, bilingual controls and runtime captures. Inspect actual screenshots and test large fonts, keyboard, camera and tablet. |
| Capture | IN_PROGRESS | Local contrast, clipped edges, shadow and motion gates with smoothed overlay. Physical camera calibration and false capture rates remain unmeasured. |
| Intelligence | IN_PROGRESS | Scoped FTS, input normalization, provenance, review labels, serialized inference and pack controls. No semantic model or calibrated scores. |
| Evaluation | IN_PROGRESS | Seven synthetic metric tests. No real benchmark or trained model results. See [research protocol](../research/README.md). |
| Release | BLOCKED | Integration, physical ARM64 QA and release review remain open. |

Local checks: 534 app and 116 scanner string keys, six SQL migration checks through v6, three APK security unit tests. Android M2 52082327460 and Security 52082327439 target 3a28791. Security passed. 30b4fd2 emulator passed performance, organization, interoperability and backup before StudioNavigationTest timed out. Fixed the invalid unit test index and added isolated runtime diagnostics. Next: confirm Android CI, review captured screens and record verified APK details.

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
