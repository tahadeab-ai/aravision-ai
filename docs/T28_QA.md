# T28 integrated acceptance • 2026-12-20

**User accepted progression to T29 on 2026-12-20.** Physical results remain unverified. No release authorization. Evidence applies only to the tested build and fixtures.
Plan: [x] confirm branch and design references · [x] refine shared components · [x] dispatch Android M2 · [x] review artifacts · [ ] physical acceptance.

## Final Android M2 evidence

[Run 50590643664](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50590643664) at 21d266e0bbd0295e53df51d040c9730f0b25d99c passed crop, build and API 31 runtime. The [intermediate run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50590035119) timed out waiting for the enabled next-page action after book preview. The final test separates preview readiness, semantics click, navigation and rendering, capturing failures before teardown. Root cause unconfirmed. Repeat by touch on hardware.

- 72 JVM tests (31 app, 3 database, 17 OpenCV, 21 scanner), zero failed or ignored. Runtime passed performance, organization, interoperability, backup, two navigation/editor tests and isolated upgrade phases. Debug, unsigned release, disposable signing and packaged identity checks passed.
- Lint recorded 0 errors and 75 warnings. Medium review item — three TrustAllX509TrustManager warnings refer to bcpkix 1.72. No custom TLS trust manager found in app source. Dependency reachability remains unverified.
- [ARM64 preview](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50590643664/artifacts/17352185029) 0.2.3 (5), SHA-256 d026c87a3822d0fdc9153d90c7eb21f95b1f494b5e2aa1964fc359dbfabdc3d8 matched the downloaded APK. RC1 signer differs.
- [Runtime evidence](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50590643664/artifacts/17351622115) contains 51 PNGs including two showcase images. Production pairs cover Home, Library list/grid, Settings, Tools, scanner batch, book gutter, crop, enhancement, document, PDF merge/settings/ready/reader/thumbnails/editor. Unsuffixed paired names are English light. Arabic PDF windows visually rechecked. Camera uses dedicated dark surfaces. Transient states, conversion dialogs, backup steps, live camera and tablet layouts lack complete paired coverage.
- API 31 cold start 2323 ms. Post-swipe PSS/RSS 83943/191040 KiB. All 6 sampled frames janky, p50 109 ms. Camera analysis mean 302.4 ms, max 761.6 ms (28 samples), exceeding 350 ms on some frames. No device performance pass.

| PDF pages | Generate ms | Render ms | Sampled max PSS KiB | Process VmHWM KiB |
|---|---:|---:|---:|---:|
| 1 | 166 | 35 | 121300 | 223268 |
| 8 | 258 | 254 | 173543 | 275504 |
| 32 | 928 | 1064 | 192477 | 297652 |

## Coverage matrix

Read each row as the scope of automated evidence plus the outstanding acceptance step. A test of a component does not certify the whole workflow. T01–03 follow the original recovery brief.

| Task | Automated or source evidence | Still to verify |
|---|---|---|
| T01 | Recovery branch matched remote d8835ac before edits, rollback via Git | Preserve baseline through release review |
| T02 | CameraViewportTest, geometry and rotation | Preview to JPEG alignment |
| T03 | WorkspaceTest, locale and layout direction | System language, bidi names and large fonts |
| T04 | identity.py, isolated replacement tests | Signed RC1 upgrade with retained data |
| T05 | FeedTest, SignatureTest and installer rejection | Approved feed and real installation |
| T06 | AraDesignTest contrast, scaled navigation and rail | TalkBack and target sizes throughout |
| T07 | Home, recent documents, navigation bounds | Draft return, IME and gestures |
| T08 | Denied/granted camera, shutter state, landscape | Manual photos, revocation and flash |
| T09 | List/grid, folder and reopen | Tablet selection and long titles |
| T10 | Tools, settings, licenses and preference restoration | System theme changes during work |
| T11 | Synthetic edge scenes, TrackerTest | Glare, motion and partial pages |
| T12 | CaptureGateTest | Auto capture, timeout, duplicates and override |
| T13 | Corner adjustment and crop geometry | EXIF, perspective and pinch accuracy |
| T14 | EnhancementTest and adjusted preview | Full-size output and print detail |
| T15 | Book gutter and both reading orders | Curved book, split and retake |
| T16 | Mode controls and processing fixtures | Card sides, receipt order, board and photo |
| T17 | Batch UI, DraftTest recovery and corrupt records | Long batch, interruption and recovery |
| T18 | PdfCheck, generation for 1/8/32 pages | Large sets, print size and disk exhaustion |
| T19 | Viewer, thumbnails and reopen | Zoom, restored page and protected input |
| T20 | Merge picker fixture, ranges and PDF checks | Real multi-select, split destinations and cancellation |
| T21 | Conversion and compression fixtures in PdfCheck | Large files, text fidelity and no-savings case |
| T22 | MarkupCheck, drawing, undo/redo, rotated copy | Stylus, Arabic text and visual signature alignment |
| T23 | Room schema, OrganizationTest, search/sort | Nested moves, trash, interrupted copies |
| T24 | InteropTest and StreamSafetyTest | Real import/export, revoked grants and share recipients |
| T25 | ArchiveTest and BackupTest | Cross-device AVB2 restore and process death during commit |
| T26 | PerformanceTest, cold launch, frames and memory | Low-RAM device, sustained load and backgrounding |
| T27 | Packaged manifest, privacy and logging checks | Provider expiry, release logs and external scanning |

## Physical acceptance — both rows NOT VERIFIED

| Device | Installation | Camera | Performance | Accessibility |
|---|---|---|---|---|
| User Samsung Android phone, model/OS pending | Pending | Pending | Pending | Pending |
| User tablet, model/OS and ARM64 support pending | Pending | Pending | Pending | Pending |

1. Preserve RC1. Back up existing data and verify the backup before any production upgrade. Use only the ARM64 debug preview (ai.tahadeab.aravision.preview23) for isolated QA. Stop on a signature conflict. Never uninstall or clear data. A preview cannot prove a production upgrade.
2. Deny then grant camera. Scan manually and automatically under normal and dim light. Check corners, focus, flash, crop, enhancement, both book directions, card, receipt, whiteboard, photo and a moving batch. Confirm page order and no duplicates.
3. Rotate, background and reopen. With disposable files only, terminate the preview during a draft and check recovery. Cancel imports and saves. Exercise corrupt, oversized and encrypted input, low storage and memory pressure on a safe test device.
4. Save, reopen, search, sort, move and restore from trash. Create, merge, split, compress, convert, annotate and visually sign PDF copies. Check originals, page count and searchability. Share through a real recipient. Restore an encrypted test backup and reject a wrong password.
5. Repeat Arabic dark, English light and system appearance. Try a mixed Arabic/English filename, large text, TalkBack order and names, 48dp targets, keyboard clearance, gesture back, portrait and landscape. Check the tablet rail.
6. Report model, Android version, build hash, pass/fail per step, cold start, shutter delay and 1/8/32-page timing, heat or stalls. Attach sanitized screenshots or video for failures. Do not send documents or passwords.

## Review and severity

The [first run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50589218284) passed 72 JVM tests and runtime checks. Visual review of 50 PNGs (48 production captures and two showcase images) against the 11 indexed references exposed English controls in dark RTL PDF windows. The dialog composition had reverted to host resources. The fix passes app resources across that boundary and tests Arabic labels in merge, creation, ready, reader and thumbnails. The editor test mounts the production component with a generated PDF. Picker results are simulated. Saved names and embedded PDF content intentionally retain their original language.

- **Critical** — none observed in tested paths.
- **High (release gates)** — no production signer/RC1 upgrade proof. Physical camera reliability, installation, accessibility and sustained performance lack acceptance evidence. Direct updates remain disabled pending approved binaryRepo and metadataPin. Do not use a test certificate to claim production continuity.
- **Medium** — incomplete real-provider, low storage, memory pressure and process-death matrix. Frame samples are too sparse to establish smoothness. No physical tablet or complete screen-by-screen font and keyboard sweep. Secret scanning remains disabled. Password-protected PDF input is unsupported.
- **Low** — horizontally scrollable tool strips expose partial trailing actions on compact screens. GitHub reports deprecated action runtimes.

First API 31 sample: cold 1559 ms, post-swipe PSS/RSS 84395/190636 KiB. All 7 frames janky. Camera analysis mean 171.7 ms, max 549.8 ms (31 samples). This is emulator evidence only.
