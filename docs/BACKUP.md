# Offline backup and recovery

Choose a local destination in the Android document picker. The app has no backup server or password recovery. A provider you choose may sync files independently. Keep a second verified copy. Discard incomplete files after cancellation or a failed write. Reopen the saved file with the password to verify what the provider stored. Preview is read-only and requires space for a temporary extracted copy.

## Contents and compatibility

AVB2 includes source images, retained PDFs, processed pages, titles, timestamps, supported page annotations and OCR fields, tags, nested folders, favorites, archive and trash flags. Validated scanner draft sources become a separate document. Pending edits, capture state, temporary files, reader positions, tokens, keys and update state are excluded. Only theme, language, automatic capture, privacy, default mode, quality and grid preferences can replace current settings, by explicit choice. Legacy plaintext archives and unknown versions are rejected. There is no automatic downgrade.

## Format

All integers are big-endian. The header is ASCII AVB2, a fresh 16-byte salt and an independent 8-byte nonce prefix from SecureRandom. Version 2 fixes PBKDF2WithHmacSHA256 at 600,000 iterations, a 256-bit AES key and the Android API 26+ JCA password encoding (UTF-8, no normalization). Use exactly the same passphrase. Passwords are held transiently and never saved by the backup feature.

Each record stores a 32-bit plaintext length, AES/GCM/NoPadding ciphertext and a 128-bit tag. The 96-bit nonce is the prefix followed by the zero-based 32-bit record index. AAD covers the header, index and length. A required authenticated zero-length final record followed by EOF detects truncation and trailing bytes. Each record is authenticated before parsing. The inner AraVision/2 DataOutput stream ends with a SHA-256 checksum. A failed tag cannot distinguish a wrong password from tampering.

Limits are 256 KiB per record, 4096 records including the terminator, 512 MiB inner content, 64 MiB per blob, 8 MiB variable metadata, 5000 documents, 10000 pages, 5000 folders and 32 labels per document. Individual strings use Java modified UTF with a 65535-byte limit. No compression or external paths are accepted. Only canonical UUID filenames with fixed suffixes are created in a fresh private directory.

## Confirmation and recovery

Confirmation reopens the URI, authenticates it again and compares the encrypted file digest and preview counts. Changed files require a new preview. Matching titles remain separate. Colliding document IDs receive new IDs and colliding root folder names receive a unique suffix. All page and folder IDs are regenerated. No existing file or database row is replaced.

Cancellation is cooperative between records until the final commit. Provider I/O and key derivation can delay cancellation. Room inserts the library and organization in one transaction. Startup recovery removes unreferenced private batches and retains referenced batches after process death. Favorite, archive and trash flags are restored with their document rows in the same transaction. Optional app settings are applied separately after Room commits. An interruption during that step can leave settings unchanged. Check the library before retrying because another restore adds copies.
