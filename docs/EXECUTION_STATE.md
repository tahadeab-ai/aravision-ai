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

## T05 — Direct Android updates

Tier 2 standards revision 5fb35be9d7e0252827936ccc0bf59994403fb7d6.
Base 2219c596e015b078fa86796d8be276452f0b7930. Direct builds accept
-PbinaryRepo=OWNER/BINARIES and -PmetadataPin=BASE64_RSA_SPKI together.
Leave both unset until binary distribution and a separate trust key are approved.
The source repository is denied. No credentials or publication are required.
Checks and downloads share unique work. Resume requires a matching strong ETag.
Installation requires user confirmation and rechecks signed metadata, APK bytes,
package, SDK, ABI, version and signer. Settings reconcile the installed version.
Run Android M2 on the branch commit for synthetic update and regression tests.
Production upgrade and physical-device QA remain NOT VERIFIED. Test permission
denial, cancellation, interrupted transfer and signed in-place upgrade with
documents, settings and databases retained. No release published.
