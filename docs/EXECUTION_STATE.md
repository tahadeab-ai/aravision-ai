# AraVision AI execution checkpoint

- Current and last completed task: T09, CI_VERIFIED. Adaptive Library with page format and stored byte metadata, search, sorting, favorites, archive and confirmed reversible trash. Rename and page sharing remain in Viewer.
- Latest verified product commit: `b23690f5915df3964589435087d874013cb6879a`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50495559100) passed build, runtime and crop. Reviewed 02-library, 04-rtl, library-list and library-grid in [runtime-evidence](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50495559100/artifacts/17313146532). Saved import reopened in Viewer.
- Blockers: none for T09. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T10, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF tools and merge still lack production destinations.
- At T28 check large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
