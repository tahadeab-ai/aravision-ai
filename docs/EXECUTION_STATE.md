# AraVision AI execution checkpoint

- Current and last completed task: T08, CI_VERIFIED. Adaptive production scanner, capability-gated flash and torch, streaming shutter, existing modes, gallery, pending thumbnails, remove last and final-shot retake. CameraX viewport and crop algorithms retained.
- Latest verified product commit: `241e0a69200f01e56f89bca57db9c43e9b66782d`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50493805393) passed build, runtime and crop. Reviewed 05-denied, scanner-batch, scanner-ar-dark, 08-granted and scanner-landscape in [runtime-evidence](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50493805393/artifacts/17312386178). Emulator exercised permission recovery, controls and imported batch state. Physical capture quality remains unverified.
- Blockers: none for T08. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T09, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
- At T28 check camera JPEG alignment, rotation, flash and torch output, hardware without flash, interrupted retakes, split spreads and batch recovery in both orientations and reading directions. PDF tools and merge still lack production destinations.
