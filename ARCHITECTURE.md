# Android architecture

The app module hosts the bilingual Compose workspace, navigation, Hilt bindings, Android intents, backup and update coordination. The scanner feature connects CameraX to OpenCV detection and capture review. Original inputs and processed pages have separate roles. Review crop, enhancement and page order before committing a scan.

The library feature reads document metadata through Room. The database module exports schemas and generates the additive v1 to v2 migration. Files remain separate from database rows. See [library semantics](docs/LIBRARY.md) and [restore transaction boundaries](docs/BACKUP.md). File providers and external copies are outside Room transactions.

The PDF module combines Android rendering and PDFBox-Android operations. Structural edits and raster conversion have different fidelity guarantees. Keep the original for signed documents. See [file exchange](docs/INTEROPERABILITY.md).

## Packaging and updates

The ARM64 release enables R8 and resource shrinking. The showcase belongs to src/debug. Emulator builds use an isolated x86_64 debug identity and disable release variants. The default direct source set includes installation handling. The play property selects the alternative implementation.

ReleaseFeed discovers candidates. SignedRelease validates bounded signed metadata against the configured RSA public key, including key ID, package, channel, ABI, version increase, expiry and download location. The direct installer rechecks the pending file, digest, size, SDK, package, version, native ABI and signing identity before Android handles installation. Neither distribution setting is supplied for this candidate. See [release controls](docs/RELEASE.md).
