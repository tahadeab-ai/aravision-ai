# Privacy Policy

AraVision AI is designed to be **offline-first** and keep your documents strictly on your device.

## 100% On-Device Document Processing
- **Zero Document Upload:** Scans, imported PDFs, OCR text, RAG queries, receipt ledger exports, document diffs, and metadata **never leave your device**.
- **Zero Telemetry & No Accounts:** AraVision AI does not require an account and does not collect analytics, usage metrics, or crash telemetry.
- **No Cloud App Backups:** `android:allowBackup="false"` prevents Android from uploading app data to cloud backup services.
- **Local Encryption & Privacy Controls:** Optional encrypted AVB2 backups use a user-chosen passphrase (12–256 characters), and the biometric Private Vault applies `FLAG_SECURE` to hide previews and block screenshots.

## Optional User-Initiated HTTPS Downloads
The app requests `android.permission.INTERNET` **solely** for optional, user-initiated downloads:
1. **OTA AI Model Weights:**
   - **YOLO11n-seg NCNN page detector** (`~5.7 MB`) from Hugging Face, pinned via `edge-modelops-registry` with exact commit revision, byte size, and `SHA-256` verification.
   - **Tesseract `ara+eng` OCR models** (`~5.5 MB`) with pinned commit revision, byte size, and `SHA-256` verification.
   - **AraDegDoc VLM 2B GGUF pack** (`~1.98 GB`) from Hugging Face with pinned commit revision, byte size, and `SHA-256` verification.
   - **Google ML Kit Translation** language packs downloaded on-device on first translation request.
2. **Direct App Updates:** Optional signed release checks and downloads from GitHub Releases (`tahadeab-ai/aravision-ai`), verified against the pinned release signing certificate.

External viewers, share recipients, and cloud-backed Android document pickers chosen by the user operate under their own privacy policies.
