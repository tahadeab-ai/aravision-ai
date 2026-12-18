# AraVision AI — Permanent engineering workflow

## 1. Canonical workspace

Use only C:\Users\O2\Downloads\AraVision-Lite\recovery for sequential work on
tahadeab-ai/aravision-ai (Tier 2), branch codex/product-recovery, across all chats.
Never create extra clones, worktrees or task directories for sequential tasks.
Check local changes and unpublished commits against the live remote before each
task. Sync by fast-forward only when safe. Report conflicts or divergence,
preserve all work and never delete existing directories.

## 2. Engineering policies

### Task execution

- Execute one clearly scoped task per conversation.
- Start implementation immediately after minimal necessary inspection.
- Do not generate redundant implementation plans.
- Do not repeat completed tasks or previous repository audits.
- Inspect only files directly relevant to the current task.
- Reuse existing working implementations.
- Avoid unnecessary rewrites and dependencies.
- Do not expand the task scope without authorization.
- Preserve previously verified functionality.

### Context and token efficiency

- Read AGENTS.md once at the beginning of each task.
- Read only the relevant execution checkpoint and task requirements.
- Use targeted searches instead of reading entire directories.
- Read specific file sections when sufficient.
- Avoid dumping large files, logs, or command outputs into context.
- Do not repeatedly read unchanged files.
- Do not repeatedly summarize instructions.
- Keep progress messages concise.
- After context compaction, resume from the latest checkpoint.
- Do not restart completed inspection or implementation.
- Prefer targeted tests before full CI validation.

### Anti-loop policy

- Stop after two consecutive attempts without measurable progress.
- Never retry an unchanged failing operation without a justified transient-failure reason.
- If no meaningful implementation progress occurs within approximately ten minutes, report the blocker.
- Use bounded retries and timeouts for network operations.
- Report genuine permission, credential, signing, or infrastructure blockers.
- Do not waste resources attempting to bypass unavailable credentials.
- Never fabricate implementation or verification results.

### Git workflow

- Use codex/product-recovery for sequential development.
- Verify repository identity, branch, and working tree before editing.
- Never allow concurrent tasks to modify the same workspace.
- Preserve uncommitted user changes.
- Make focused, descriptive commits.
- Push verified changes to the development branch.
- Use the repository owner's configured Git identity.
- Never force-push or perform destructive resets.
- Never merge into main without explicit user authorization.
- Never publish releases without explicit user authorization.

### Cloud-first execution

- Use the local Windows computer for lightweight development and orchestration.
- Use GitHub Actions for Android builds, lint, automated tests, emulator validation, and APK generation.
- Do not run resource-intensive local builds.
- Reuse existing CI infrastructure.
- Avoid unnecessary CI runs for unchanged code.
- Inspect only relevant failure logs.
- Apply targeted fixes before retrying failed workflows.

### Quality and verification

Every implementation task must provide appropriate evidence:

- Actual code changes.
- Targeted regression tests.
- Git diff validation.
- Relevant automated test results.
- CI results.
- Commit SHA.
- Known limitations.

Do not treat successful compilation as proof of functional correctness.

Use the following verification states:

- NOT_STARTED
- IN_PROGRESS
- IMPLEMENTED
- TEST_VERIFIED
- CI_VERIFIED
- RUNTIME_VERIFIED
- PHYSICAL_DEVICE_VERIFIED
- ACCEPTED
- BLOCKED

Physical-device testing is deferred until final integrated product QA.

Do not request manual APK installation after every task.

Maintain a cumulative list of pending physical-device checks.

### UI/UX development

Starting with T06:

- Use supplied visual reference images as the primary visual specification.
- Inspect only references relevant to the current task.
- Follow the approved design system consistently.
- Use functional Jetpack Compose components.
- Maintain consistent typography, spacing, colors, iconography, shapes, and navigation.
- Support Arabic RTL and English LTR.
- Support light, dark, and system themes.
- Support compact phones and tablets.
- Respect accessibility and system font scaling.
- Avoid clipping, overflow, unnecessary recomposition, and unstable layouts.
- Never expose nonfunctional buttons or placeholder features as completed functionality.
- Preserve existing working features during redesign.
- Capture actual emulator screenshots where supported.
- Compare implemented screens against the supplied references.

Do not invent a different visual identity for every screen.

### Security and data protection

- Never expose credentials, tokens, signing keys, or private repository contents.
- Never embed GitHub access tokens inside the application.
- Preserve the production applicationId and signing identity.
- Preserve existing documents, databases, settings, and drafts.
- Avoid destructive migrations.
- Validate external inputs, files, downloads, and update metadata.
- Do not change repository visibility.
- Do not bypass Android security mechanisms.

### Current product restrictions

- No AI model integration.
- No AraDegDoc-Bench integration.
- No LLM, VLM, or GGUF integration.
- No unrelated architecture migrations.
- No premature production releases.

Focus on completing the document scanning, editing, PDF management, document organization, UI/UX, performance, reliability, and security requirements.

## 3. Persistent execution state

Maintain a concise docs/EXECUTION_STATE.md containing:

- Current task ID.
- Last completed task.
- Latest verified commit.
- Current development branch.
- Implementation status.
- CI status and URL.
- Unresolved blockers.
- Pending physical-device checks.
- Next task ID.

Update this file after every task.

Do not turn it into a verbose historical log.

Use Git history for detailed historical information.

## 4. Design reference management

Use the following directory when visual references are supplied:

docs/design-references/

Maintain a concise reference index identifying which images belong to each screen.

Create docs/DESIGN_SYSTEM.md during T06.

Do not generate or substitute reference images without authorization.

Do not repeatedly analyze every reference image during unrelated tasks.

Do not commit third-party reference images unless their inclusion is authorized.

## 5. Task completion report

At the end of every task, return only:

- Task ID and status.
- Implemented changes.
- Modified files.
- Diff summary.
- Commit SHA.
- Automated test results.
- CI URL.
- Remaining blockers.
- Pending physical-device checks.
- Next task ID.

Keep reports concise and evidence-based.
