# T04 Android identity and upgrade compatibility

Tier 2. Base cd1f76ef3d63715bd5e346b433913df1cc8284cd.
Production ai.tahadeab.aravision stays at 0.2.3 (5), above distributed RC1
0.2.1 (3) and the signing floor (4). Protected signing requires a higher
code than LAST_RELEASE_CODE. Advance that value after each distribution.
Debug uses .preview23 and disposable emulator tests use .emulator (5 to 6).

RC1 signer SHA-256 is pinned in scripts/identity.py. Run the Android M2
identity command with a fourth APK argument for the signed production
candidate. A mismatch blocks an in-place update. Never uninstall or clear
user data to resolve it. Production signing and RC1 upgrade are NOT VERIFIED.
Android M2 runtime exercises synthetic database records, scan bytes, settings
and drafts before and after rejected installs on a disposable emulator.
Final QA requires an in-place update on an RC1 device with a verified backup,
checking the same data after restart and preview coexistence. Track CI by
the branch commit in GitHub Actions. No release published.
