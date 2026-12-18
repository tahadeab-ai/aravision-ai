# AraVision AI execution checkpoint

- Current and last completed task: T06, CI_VERIFIED. Shared Compose theme integrated. Navigation and component gallery exercised on the emulator.
- Latest verified product commit: `9b0fd992c436fd6730ba6fcb82deb6296ef16476`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50230638417) passed build, runtime and crop. Reviewed design-en-light.png and design-ar-dark.png in runtime-evidence. See [design system](DESIGN_SYSTEM.md).
- Blockers: none for T06. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T07, Home and Navigation, NOT_STARTED.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
- Check TalkBack, large text, real tablet rail, gesture and keyboard insets, Arabic filenames, low-RAM glass fallback and camera fluidity in both themes.
