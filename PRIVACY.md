# Privacy Policy

AraVision AI is designed to be **offline-first** and keep your documents strictly on your device.

## Local document processing
- **Local processing.** The app processes document images, OCR and local search on the device. Files you explicitly export or share can leave the device through the selected provider.
- **Zero Telemetry & No Accounts:** AraVision AI does not require an account and does not collect analytics, usage metrics, or crash telemetry.
- **No Cloud App Backups:** `android:allowBackup="false"` prevents Android from uploading app data to cloud backup services.
- **Local Encryption & Privacy Controls:** Optional encrypted AVB2 backups use a user-chosen passphrase (12–256 characters), and the biometric Private Vault applies `FLAG_SECURE` to hide previews and block screenshots.

Vault file encryption covers page files. Room metadata, OCR text, search indexes and chat history are separate local data. Moving a document to the vault does not retroactively encrypt these records or revoke previously exported copies. Library chat excludes private IDs from new retrievals. A failed file transition keeps the document hidden until recovery.

## Network access and offline setup
Network state access checks the Wi-Fi preference when starting transfers in the model manager. Other tools can request their own first-use downloads. A connection can change during a transfer.

The app uses internet access for model setup and update checks.
1. **OTA AI Model Weights:**
   - **YOLO11n-seg NCNN page detector** (`~5.7 MB`) from Hugging Face, pinned via `edge-modelops-registry` with exact commit revision, byte size, and `SHA-256` verification.
   - **Tesseract `ara+eng` OCR models** (`~5.5 MB`) with pinned commit revision, byte size, and `SHA-256` verification.
   - **AraDegDoc VLM 2B GGUF pack** (`~1.98 GB`) from Hugging Face with pinned commit revision, byte size, and `SHA-256` verification.
   - **Google ML Kit Translation** language packs downloaded on-device on first translation request.
2. **Direct App Updates:** Optional signed release checks and downloads from GitHub Releases (`tahadeab-ai/aravision-ai`), verified against the pinned release signing certificate.

External viewers, share recipients, and cloud-backed Android document pickers chosen by the user operate under their own privacy policies.

## Optional local reranking in development builds

Downloading the experimental MiniLM pack connects to Hugging Face and its download infrastructure. Search text, OCR and page vectors stay on the device. When installed, the app can rerank existing search hits using local inference. It stores a disposable SQLite cache in private no-backup storage. The cache contains hashed page identifiers, revision hashes and numerical vectors. Vectors are derived from text and should be treated as sensitive. This cache is separate from vault encryption. Removing the model pack deletes the cache and partial downloads. Without the pack the app uses keyword search.
