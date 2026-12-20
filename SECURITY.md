# Private reporting / الإبلاغ الخاص
Report suspected exposure privately to the repository owner with version and synthetic reproduction steps. Never post real IDs, photos, keys, logs containing paths or a keystore. Test builds use ephemeral signatures. Do not remove existing scans to change signers.

أبلغ مالك المستودع بصورة خاصة. استخدم صورًا مصطنعة ولا ترسل مفاتيح التوقيع أو بيانات شخصية.

## T27 privacy and security review

- **Low, fixed.** Camera analysis timings could be logged in production when a system log tag was enabled. Debug builds retain timing measurements. Release checks reject known camera, thumbnail and gallery markers and debuggable APKs. No document contents were observed in those logging calls.
- **Hardening.** Both manifests disallow cleartext traffic through Android's network policy, including on API 26-27. This does not constrain every native socket. Camera and internet are declared. Only direct distribution requests package installation. The launcher is exported. The main manifest also advertises VIEW and SEND actions, while direct declares only the launcher filter. Explicit intents still require validation.
- **Storage and sharing.** Library originals, drafts and Room data remain in app storage without additional app-level database encryption. Android backup is disabled. Room uses a 1-to-2 auto-migration. Reader copies and rendered exports may remain in cache. Export cleanup attempts to remove files older than a day on subsequent export directory access. Deletion is not secure erasure. The non-exported FileProvider maps only exports and updates. Recipients can retain granted copies. Selected document providers may sync data or leave partial writes.
- **Untrusted input.** Incoming requests check content URIs, grants, own provider exclusion and selection count. Media checks include signatures, MIME, actual bytes (32 MiB per input) and image dimensions (80 MP). PDF rendering limits bitmap size. Structural PDF parsing can consume resources before page limits apply. Complex documents and stalled providers remain availability risks. The [encrypted backup format](docs/BACKUP.md) uses authenticated records, bounded counts and validated IDs instead of extracting arbitrary archive paths. Restore may stage plaintext privately. Database and preference changes are not one atomic operation.
- **Updates.** No distribution repository or trust key was configured. Configured checks contact GitHub over HTTPS and disclose normal request metadata such as IP address. Periodic checks default off. Signed metadata binds package, channel, expiry and version. Direct installation checks the digest, package, SDK, ABI, increasing version and signer against metadata and the installed app before Android installation. Production signing and upgrade remain unverified.
- **Coverage.** No open Dependabot alerts were returned. The GitHub SBOM listed only five packages. OSV returned no matches for 22 explicit Maven coordinates including CameraX. Transitive, native and BOM-managed versions were not exhaustively assessed. GitHub secret scanning was disabled. The tracked-file check and CI APK checks target recognizable GitHub tokens, selected API keys and private-key headers. Encoded or unknown credentials may evade detection. No security or compliance guarantee is implied.

## Reporting a Vulnerability


If you discover a security vulnerability in AraVision AI, please report it privately rather than opening a public issue:

- **GitHub Private Vulnerability Reporting:** Use the [GitHub Security Advisories](https://github.com/tahadeab-ai/aravision-ai/security/advisories/new) ("Report a vulnerability") on this repository.

Please include:
- A clear description of the vulnerability and its potential impact.
- Steps to reproduce or a minimal proof of concept.
- Affected version(s) or commit hash, if known.

We will acknowledge receipt and work with you to assess and address the issue before any public disclosure.
