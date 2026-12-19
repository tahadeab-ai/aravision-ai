# AraVision AI execution checkpoint

- Current and last completed task: T12, CI_VERIFIED. Manual and automatic CameraX shutter share a session gate. Raw T11 quads, edge support, exposure, detail, motion and anchored corner drift control readiness. Thresholds in CaptureGate.kt. Manual override remains available. Auto re-arms after 1.5 s cooldown and 800 ms continuous absence. Unstable pages fall back after 4.5 s.
- Latest verified product commit: `a9a49a4eb8bf67fdb1528d399db76566a37a3e4d`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50502988712) passed crop, build and runtime. CaptureGateTest 7/7 passed, none skipped. Emulator navigation, permissions and rotation passed. Automatic shutter on real documents remains unverified.
- Blockers: none for T12 CI. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T13, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- At T28 validate automatic capture on real documents, quality thresholds, preview latency, batch duplicate suppression, manual override, capture timeout and interrupted shots during rotation, navigation, backgrounding and permission revocation.
- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 measure live analysis latency and check overlay alignment, motion recovery, partial pages, dim scenes and manual fallback on physical cameras.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF tools and merge still lack production destinations.
- At T28 check large libraries, long mixed-direction titles, private previews, selection, trash recovery and page sharing on phones and tablets.
- At T28 check Settings and Tools with TalkBack and large fonts, verify draft continuity across language and theme changes, and repeat Viewer rotation after import.
