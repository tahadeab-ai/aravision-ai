# AraVision AI 0.2.4 (6) · Release notes

**Unpublished.** Android 8.0+ (API 26), target 35, arm64-v8a. Production ID `ai.tahadeab.aravision`. This patch advances 0.2.3 (5). The isolated higher code used by instrumentation is not a distribution version. Confirm the last published code again before signing.

## What to try

Scan a book spread, correct the gutter, adjust pages and save in reading order. Find it in a nested folder, create a PDF and inspect thumbnails. Combine ranges from imported files, annotate a copy and reopen the exported result. Back up to an encrypted AVB2 file and verify the preview with your passphrase before transferring it. See the [user guide](../README.md) and [test report](../VERIFICATION.md).

يمكنك مسح الكتب وترتيب الصفحات وتنظيم المستندات ودمج ملفات PDF وإضافة ملاحظات إلى نسخة. احتفظ بالأصل وتحقق من النسخة الاحتياطية. التحديث المباشر غير مفعّل، ولم يُثبت توافق الترقية من RC1.

## Known limitations

- No OCR, AI inference, password-protected PDF input or cryptographic document signing. A rewritten PDF may invalidate existing signatures. Inspect converted pages for lost searchability or detail.
- AVB2 restore adds copies. Unsaved edits are excluded and drafts become documents. Settings and flags can lag the database after interruption. See [backup limits](BACKUP.md).
- Provider failure can leave partial external files. Real camera, memory pressure, sustained performance, tablet layout, accessibility, stylus and external provider behavior remain unverified. [Physical checklist](T28_QA.md#physical-acceptance--both-rows-not-verified).
- No approved binary repository or trusted metadata pin. No signed update feed or live delivery test. Never put a source access token in the app. The direct installer permission remains present even when the feed is disabled.

## Open-source acknowledgments

AndroidX (Compose, CameraX, Room, SQLite and WorkManager), Kotlin, kotlinx.coroutines, Dagger/Hilt, OpenCV and PDFBox-Android support the application. The packaged Apache 2.0 text and SIL OFL 1.1 notices for Inter and IBM Plex Sans Arabic are accessible in Settings. [Gradle wrapper license](../GRADLE-LICENSE). No application source license is granted by these acknowledgments.

Before redistribution, reconcile the included release dependency tree with packaged notices, including PDFBox, Bouncy Castle, SQLite and native OpenCV components. The Settings list is incomplete. Preserve applicable upstream notices and review any missing license texts. Do not infer clearance from successful assembly.

## Proposed procedure · owner decisions required

1. Review [evidence](../VERIFICATION.md), resolve security and notice findings, record the phone and tablet results and confirm a recoverable production signing backup. If the original signing identity cannot be recovered, stop the upgrade path. Never uninstall RC1 to bypass a conflict.
2. After explicit merge approval, review the development branch against main, require green checks on the proposed merge and merge through branch protection. Re-run Android M2 on the actual main SHA and compare packaged identity and reports.
3. With separate signing approval, use Protected Android signing on protected main with the production environment. Verify the expected certificate, last released code and backup confirmation. Check the signed APK with apksigner and scripts/identity.py using RC1, preview, unsigned and signed inputs from the corresponding builds. Compare the signed artifact with the reviewed build apart from signing data.
4. Back up a representative RC1 installation on test hardware. Verify an in-place update, retained pages, drafts, preferences and Room data. Test a fresh install separately. Record the final signed size and new SHA-256. Stop on any failure.
5. Only with specific distribution approval, configure both binaryRepo and metadataPin before rebuilding and repeating verification. Keep the metadata private key separate. Validate signed metadata, expiry, install confirmation and failure recovery on a controlled channel.
6. Obtain explicit publication approval for the exact signed digest, tag, destination and notes. Until then do not publish. If a defect surfaces, halt distribution, retain user data and prepare a higher-code corrective build with the same signer. Do not force a downgrade.
