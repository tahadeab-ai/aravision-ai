# AraVision AI 0.3.0
Tier 2 · baseline 4aa8937 · nine modules, no Room schema changes, original scans preserved.

- Implemented — background draft persistence, CameraX and comparison controls.
- Implemented — direct updates, verified single-APK release and isolated CI artifacts.
- Implemented — ncnn adapter with pinned model checks and automatic OpenCV fallback.
- Implemented — bilingual glass screens and adaptive launcher.
- Local SQL and APK security script checks passed. Running — CI tests, lint, emulator evidence, APK budget and schema check.
- Pending — signing and publication only after verification. Keep 0.2.4 available for recovery.
- Physical acceptance pending on Galaxy Note 10 and Tab S8. No unverified model distribution.

## Integration notes

- The release build targets the public GitHub feed. The protected signing job requires successful main CI, production secrets, certificate pin, monotonic code and backup confirmation. It does not run on feature pushes.
- A repository-level METADATA_PIN requires a matching production METADATA_PRIVATE_KEY_BASE64 (base64 PEM). The signed payload and signature travel inside release.json. The installed signer must match the candidate APK even without a metadata pin.
- No detector weights are redistributed. A future authenticated edge-modelops-registry adapter must supply both SHA-256 values independently of the files under filesDir/models/detector. The model must expose in0 RGB 320x320, out0 decoded single-class [37,N] and out1 [32,80,80]. Native model execution remains unverified pending compatible approved weights.
- First emulator run reached the upgrade check and found the old expected code 7. The fixture now checks 8 before and 9 after upgrade. Timing is measured on an emulator, not Samsung hardware.

- 5af3725 passed 81 unit tests, lint, crop and ARM64 assembly (22,360,469 bytes unsigned). Navigation timed out after Home. Added bounded pre-timeout diagnostics and a direct visible Merge tap. The next run must still pass all navigation, screenshot and upgrade assertions.
- 6c4e487 confirmed the Home card bounds. Both emulator probes reached the merge action after the Home screenshot, without opening the chooser. Removed nested backdrop effects and switched the screenshot collector to the complete display, including SurfaceView.
- 858b888 passed the PDF and bilingual navigation stages. The live camera blocked in Espresso.onIdle while querying the shutter. Live-only probes now use bounded Android accessibility queries, require an enabled shutter, and verify rotation, controls and return to Home.
- 58daf40 surfaced a camera readiness timeout. Keep PERFORMANCE as the default, retry the preview with COMPATIBLE on a missing stream event, and fail visibly if both paths fail. Never enable the shutter on a timer. Correct the initial scan-mode range for ID and Whiteboard.
- ae58931 passed build and crop. Android reported Flash and Gallery available but a stale disabled Scan action. Refresh the accessibility tree and replace the shutter node when its enabled state changes. Keep the enabled-state assertion.
- System screenshot review of the API 31 emulator exposed dark headings inheriting black on a transparent Scaffold. Bind default content and document text to the active palette and verify the inherited color in the bilingual Compose test.
- 4889276 confirmed an enabled live shutter. Check Flash and Torch through the accessible localized On/Off state on each button, retaining the mutual-exclusion assertions.
