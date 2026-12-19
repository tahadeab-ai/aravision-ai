# AraVision AI execution checkpoint

- Current and last completed task: T21, CI_VERIFIED. Tools offers images to A4 PDF, selected PDF page to JPEG/PNG, image conversion and downsizing, and structural PDF compression. New SAF copies only, measured byte counts, cancellation and private temporary cleanup.
- Latest verified product commit: 38865b70329703db783fbebd37c3173e14460b23.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50531911771) passed crop, build and runtime. Emulator covered page pixels, both formats, dimensions, bounded allocation calculations, invalid page, cancellation, cleanup, source integrity and smaller readable PDF.
- T21 limits: 32 MiB total, up to 20 images, one page per raster export. Presets affect raster resolution and JPEG quality. Structural PDF rewrite keeps text and vectors, rejects signed/encrypted inputs and discards non-smaller results. Interrupted SAF saves can leave a partial new file.
- Blockers: production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- T28: verify SAF providers, sharing, large and encrypted documents, page restore, gestures, rotation and theme/locale matrix on hardware. Imported files use a temporary private cache copy. Password entry is unsupported. Check multi-file selection, split saves, searchable text, signed inputs and interrupted writes.
- Next task ID: T22, NOT_STARTED.

## Pending physical-device checks — final integrated QA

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
- At T28 check large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
- At T28 check Settings and Tools with TalkBack and large fonts, verify draft continuity across language and theme changes, and repeat Viewer rotation after import.
- At T28 check large EXIF photos near the pixel limit on low-memory hardware, slider latency, Arabic layout, and paper shadows under real lighting.
- At T28 verify two-page export and reopen with asymmetric edits, physical retakes, off-center bindings and rotated Arabic and English books on low-memory phones.
