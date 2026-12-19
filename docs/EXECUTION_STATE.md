# AraVision AI execution checkpoint

- Current task: T16, IN_PROGRESS. Presets and tests implemented. Validate Android M2 and record evidence.
- Last completed task: T15, CI_VERIFIED. Offline book capture supports single pages or spreads. Midpoint estimate, manual gutter, rotation and selectable reading order precede independent perspective crops, enhancements and page retakes. Each output retains its source. No curved-page dewarping.
- Latest verified product commit: `0cd855d0e379328b671daf167f4352a66686ecc4`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50511908289) passed build, crop and runtime. 63 unit tests passed, none skipped. Scanner coverage includes rotated splits, invalid positions, RTL/LTR, journal and replacement. Reviewed runtime-evidence book-gutter.png, book-right.png and book-left.png (42%, right first). Emulator discarded the pair after reviewing both crops and tested save/reopen on a single page.
- Blockers: none for T15 CI. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T17, NOT_STARTED.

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
- At T28 verify two-page export and reopen with asymmetric edits, physical retakes, off-center bindings and rotated Arabic and English books on low-memory phones.
