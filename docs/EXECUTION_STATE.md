# AraVision AI execution checkpoint

- Current and last completed task: T11, CI_VERIFIED. Offline OpenCV detection uses shared CameraX viewport, 480 px maximum side, up to 10 analyses/s, brief dropout tolerance and whole-quad reacquisition. Manual shutter only. Review re-detects on the oriented capture with full-frame fallback.
- Latest verified product commit: `a72c34edfd2264cdf3b9aed5eb5d966c33da56d1`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50501254984) passed crop, build and runtime. Single-thread Linux OpenCV synthetic benchmark (180 timed detections): mean IoU 0.9968 and mean corner error 0.87 px on six positives, all three negatives rejected. Detector p50/p95 2.435/5.336 ms versus RC1 2.227/2.750 ms. Additional gradient perspective cases at contrast 28/140 had max errors 0.00/1.41 px. Clipped page rejected.
- Blockers: none for T11 CI. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T12, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 measure live analysis latency and check overlay alignment, motion recovery, partial pages, dim scenes and manual fallback on physical cameras.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF tools and merge still lack production destinations.
- At T28 check large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
- At T28 check Settings and Tools with TalkBack and large fonts, verify draft continuity across language and theme changes, and repeat Viewer rotation after import.
