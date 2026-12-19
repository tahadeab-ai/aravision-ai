# AraVision AI execution checkpoint

- Current and last completed task: T10, CI_VERIFIED. Settings observes existing preferences and backup restore. Adaptive Tools routes to scanning, image import/editing and Library. PDF operations are explicitly unavailable.
- Latest verified product commit: `c04c1b66a92f3d6228f668a52adf34f905f5cdd6`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50499051298) passed build, crop and runtime (18 WorkspaceTest cases passed). Attempt 1 lost the Compose hierarchy during Viewer rotation. Runtime passed on retry at the same SHA. [Runtime evidence](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50499051298/artifacts/17314632635). Reviewed English light and Arabic dark Settings and Tools plus About in [attempt 1 captures](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50499051298/artifacts/17313884219).
- Blockers: none for T10. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T11, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF tools and merge still lack production destinations.
- At T28 check large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
- At T28 check Settings and Tools with TalkBack and large fonts, verify draft continuity across language and theme changes, and repeat Viewer rotation after import.
