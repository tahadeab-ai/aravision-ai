# AraVision AI execution checkpoint

- Current task: T15 IN_PROGRESS. Split in oriented source coordinates, journal independent edits, check ordering and replacement, then validate through Android M2.
- Last completed task: T14, CI_VERIFIED. Offline scanner enhancement renders from the unchanged crop and draft parameters. Native-size export uses a 32 MP input/output guard and tiled filter buffers.
- Latest verified product commit: `6fb161fdda4d7eaedb0caea10d53627d1fb2d42d`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50509445992) passed build, crop and runtime. The first runtime attempt failed the camera torch-off assertion. Runtime passed on retry without code changes. Emulator exercised Document, brightness, undo/redo, save and reopen. See runtime-evidence enhance-original.png, enhance-adjusted.png and 07-reopen.png.
- Blockers: none for T14 CI. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T15, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- At T28 check real document edges and print detail, all EXIF orientations, RTL gesture alignment, pinch/pan precision and memory pressure on large imports.
- At T28 validate automatic capture on real documents, quality thresholds, preview latency, batch duplicate suppression, manual override, capture timeout and interrupted shots during rotation, navigation, backgrounding and permission revocation.
- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 measure live analysis latency and check overlay alignment, motion recovery, partial pages, dim scenes and manual fallback on physical cameras.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF tools and merge still lack production destinations.
- At T28 check large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
- At T28 check Settings and Tools with TalkBack and large fonts, verify draft continuity across language and theme changes, and repeat Viewer rotation after import.
- At T28 check large EXIF photos near the pixel limit on low-memory hardware, slider latency, Arabic layout, and paper shadows under real lighting.
