# Candidate verification · 0.2.4 (6)

**CI_VERIFIED · production blocked** · 2026-12-20. [Android M2 run 50614142467](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50614142467) built `f8046c8645fffdf7108e869badac35d49b54ed2d` on codex/product-recovery. Documentation commits are separate.

## Build and reproduce

Dispatch the [Android workflow](.github/workflows/android.yml) on the reviewed ref using GitHub Actions, JDK 17, Android SDK 35 and the checked-in wrapper. The build runs unit tests, debug assembly, lintDebug and assembleRelease. Only ARM64 is distributed for review. The API 31 x86_64 emulator uses the emulatorTest property. Run scripts/runtime.sh only in the disposable CI environment because it resets test data. The disposable signing test rebuilds with ciNext after the candidate is archived.

Download [ARM64-candidate](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50614142467/artifacts/17361188837). Check build.txt against the source SHA and run, then run `sha256sum -c SHA256SUMS` in the extracted folder. The manifest covers both APKs, build.txt and dependencies.txt.

| ARM64 APK | Bytes | SHA-256 |
| --- | ---: | --- |
| app-release-unsigned.apk | 19,680,549 | `b10fdaae59bbf3d4d4f7d02055c413a9a813655882813d86cecb685808e2639e` |
| app-debug.apk | 34,323,597 | `a3dbe7f10c1427ecbf3a7ea8a0c14ad95002288a9bd0e09e481084436f858d7c` |

Downloaded files matched all four hashes. Both APKs passed ZIP integrity and the repository package scanner. Native libraries were ARM64 only. The release dependency tree had no unresolved entries and included bcprov, bcpkix and bcutil jdk15to18 version 1.72. The CI badge for the former feature branch was removed. Use the linked immutable run for this candidate.

## Results

- Crop, build and runtime passed. [Reports](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50614142467/artifacts/17361522186) record 72 JVM tests (31 app, 3 database, 17 OpenCV, 21 scanner), zero failed or ignored. Debug lint recorded zero errors and 75 warnings. Check Bouncy Castle bcpkix 1.72 TrustAllX509TrustManager reachability before release. Repository secret scanning was disabled. APK pattern checks are limited.
- Packaged identity, scoped providers, ARM64 libraries, permissions, non-debuggable release, selected debug-marker checks and disposable signing passed. Production package ai.tahadeab.aravision remains unsigned. Preview signer differs from RC1. No production key or signed metadata was used.
- [Runtime evidence](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50614142467/artifacts/17361700912) covers performance, organization, file exchange, backup, navigation and editor tests. The README uses two unmodified app screens from 51 emulator PNGs. The Arabic dark editor capture showed a blank page area. Recheck after rendering on hardware. Compact horizontally scrolling actions can be partly visible.
- OrganizationTest seeds the v1 schema with a document and page and exercises Room migration. Export drift checks passed. Isolated backup, restore and code 6 to 7 upgrade passed with downgrade, wrong signer and corrupt install rejection. A real RC1 to 6 upgrade is unverified.
- Emulator cold launch 2,152 ms. All six sampled frames were janky. Camera analysis averaged 351.7 ms and peaked at 735.7 ms over 22 samples. The 32-page fixture generated in 989 ms and rendered in 1,047 ms with sampled maximum PSS 193,259 KiB. These measurements cannot establish device acceptance.
- [Feature matrix and manual tests](docs/T28_QA.md) remain applicable. No connected ADB device was available. Production signing, physical phone and tablet, end-to-end updater, full dependency and notice clearance remain open. Follow the [release procedure](docs/RELEASE.md) before any distribution.

## Physical device sign-off
1. On ARM64, check camera denial, settings return and multi-select without broad storage grants. Test English and Arabic, portrait and landscape, dark and light.
2. Check overlay registration on all four corners near each screen edge. Test glare, motion, no border, tilted documents, manually cropped photos and changing orientation.
3. Hold a page still for 1.5 seconds. Verify a single shutter event, remove it and present another. In batch check counts, thumbnail, order and last-page commit.
4. Compare a book spread with an odd width in both reading directions. Check each preset on Arabic text, a faded receipt and a page in shadow. Compare original hashes with the input.
5. Verify Room positions, distinct private paths, untouched AI fields, persistence after restart, immediate Library refresh, and behavior under low space.
6. In a debug session enable AraVisionCV debug logging. Capture analysis_ns after warmup for 300 frames. Report median, p95 and fraction above 25 ms, total PSS and native allocation trend over 50 captures. Test with a release-like build too. Do not treat JVM tests as camera or leak measurements.

No OCR, model downloads or inference.

## Note10 and Tab S8 acceptance
- Keep the installed copy. Confirm the separate test label, package and version before testing.
- Deny camera access, import a synthetic image, rotate, save and reopen after restarting.
- Grant access in Settings, return, test each Scan shortcut and Back. Check torch and single stable capture.
- Check library bounds, keyboard, 200% text, both languages and both orientations. Record build and outcome per device.
