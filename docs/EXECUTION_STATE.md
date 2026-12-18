# AraVision AI execution checkpoint

- Current task ID: WORKFLOW (permanent instructions and checkpoint), TEST_VERIFIED by local documentation checks.
- Last completed product task: T05, direct Android updates, CI_VERIFIED.
- Latest CI-verified commit: `ba553cb7566b05f3e6173468e8713a26de9a1043`.
- Development branch: `codex/product-recovery`.
- Tier 2 standards revision: `5fb35be9d7e0252827936ccc0bf59994403fb7d6`.
- CI: [Android M2](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50101444112) passed build, runtime and crop for T05. Documentation-only push has no branch CI trigger.
- Blockers: none for documentation. Production signing and RC1 upgrade remain unverified. Keep binaryRepo and metadataPin unset pending approval of a separate binary repository and trust key.
- Next task ID: T06, NOT_STARTED. Wait for the task prompt and supplied visual references.

## Pending physical-device checks — final integrated QA

- Back up RC1, verify signer continuity and a higher version code, then upgrade in place. After restart verify documents, scans, databases, settings, drafts and preview coexistence.
- Exercise permission denial, cancellation, interrupted download and resume, installer confirmation and installed-version reporting. Never clear data or uninstall to resolve a mismatch.
