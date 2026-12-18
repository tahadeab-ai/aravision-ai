# AraVision AI execution checkpoint

- Current and last completed task: T07, CI_VERIFIED. Production Home, recent documents and adaptive navigation integrated. Import and Enhance use the image picker. PDF tools and merge have no production destinations yet.
- Latest verified product commit: `63a7c3397ef28dcb26092ef9cc48b318560631ca`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50234791264) passed build, runtime and crop. Build retried after Maven HTTP 429. Reviewed home-en-light.png and home-ar-dark.png in [runtime-evidence](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50234791264/artifacts/17199766035) from the production route with a disposable imported image.
- Blockers: none for T07. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T08, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
- At T28 verify Home draft recovery, picker cancellation, scan return and document opening across rotation, navigation modes and theme changes.
