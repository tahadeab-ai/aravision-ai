# AraVision AI execution checkpoint

- Current and last completed task: T19, CI_VERIFIED. Tools opens PDFs through SAF and PDF export previews generated files. Offline PdfRenderer sessions serialize lazy pages and thumbnails with a 16 MiB cache and 2.5 MP render limit. Vertical scrolling, pan, zoom, fit modes, page jump, last page per URI, file details, Save and Share. Arabic and English controls with LTR page geometry.
- Latest verified product commit: `eaf512410764f3f355d1f550cd997d66ec255fd2`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50527463810) passed crop, build and runtime. Emulator checked page bounds, cache reuse, closed renderer and invalid input. Generated PDF opened in production viewer. Verified runtime-evidence contains pdf-viewer.png and pdf-thumbnails.png.
- Export uses PdfDocument for single images and streams multi-page JPEG objects. PdfRenderer checks every page before atomic publication in private cache. External Save copies validated bytes through SAF, whose providers cannot guarantee atomic replacement. Failed saves can be retried from the ready dialog.
- Blockers: production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- T28: verify SAF providers, sharing, large and encrypted documents, page restore, gestures, rotation and theme/locale matrix on hardware. Imported files use a temporary private cache copy. Password entry is unsupported.
- Next task ID: T20, NOT_STARTED.

## Pending physical-device checks — final integrated QA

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
