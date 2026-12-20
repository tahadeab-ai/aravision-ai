# AraVision AI · 0.2.4 (6) · Release candidate

ماسح مستندات محلي لنظام Android 8 فأحدث على أجهزة ARM64. صوّر الصفحات أو استوردها، واضبط الحواف وحسّن الصورة، ثم رتّب المستندات وصدّر نسخة PDF. تعمل أدوات المستندات دون اتصال. لا يتضمن التطبيق تعرّفًا على النصوص أو نماذج ذكاء اصطناعي.

**نسخة اختبار غير نهائية.** لا تحذف النسخة السابقة أو تمسح بياناتها عند اختلاف التوقيع. ملف الإصدار غير موقّع. [نتائج الاختبار](VERIFICATION.md) · [ملاحظات الإصدار](docs/RELEASE.md)

## Scan, organize and export

1. Choose a scan mode, or import photos for editing. Use manual capture if automatic capture struggles. Adjust corners and enhancement before saving. Check the book gutter and reading order for spreads. Capture receipt sections as separate pages.
2. Find saved documents by title or tags, switch list/grid views and organize nested folders. Review the [library rules](docs/LIBRARY.md) before restoring trashed items.
3. Create a PDF from ordered pages, browse thumbnails, merge files or split ranges. Check text and image quality after conversion or compression. Save annotations to a copy. A drawn signature provides no identity verification. An overlay cannot securely redact underlying content.
4. Use the [Android picker and sharing guide](docs/INTEROPERABILITY.md) to import PDFs or export copies. Reopen the destination before deleting any source.

| Library · English | Library grid · العربية |
| --- | --- |
| ![Library list with test documents](docs/screens/library-list.png) | ![شبكة المكتبة بالوضع الداكن](docs/screens/library-grid-ar-dark.png) |

Actual app screens from the API 31 emulator with synthetic documents. See the [verification report](VERIFICATION.md) for provenance and hardware limits.

## Installation

Use an ARM64 device on Android 8.0+ and the [Android M2 run](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50614142467). Extract ARM64-candidate and compare the APK with SHA256SUMS using PowerShell `Get-FileHash .\app-debug.apk -Algorithm SHA256`. Verify the run and source commit independently.

For testing only, install with `adb install app-debug.apk` on a separate test device. The debug package ends in `.preview23` and uses a temporary signer. Stop on any signature conflict. Keep the existing installation and its data. The unsigned release APK cannot be installed. No approved production upgrade is available.

## Privacy and recovery

Camera processing, library search and PDF tools work locally without an account. No OCR or model inference is included. Imports and saved documents can contain sensitive originals. Hiding thumbnails does not encrypt files. Temporary inputs can be evicted. External viewers, share recipients and cloud-backed picker providers may retain or upload copies. The direct build includes network and installation permissions for updates. The feed is unconfigured.

### Backup between installations
In Settings, enter a unique passphrase of 12–256 characters and create an [encrypted AVB2 backup](docs/BACKUP.md) in local storage. Keep the passphrase separately. Reopen the file and verify the preview before relying on it. Restore adds copies and can optionally apply workspace settings. Keep the old installation until you have compared the restored pages. Legacy plaintext files cannot be opened here. Export from the updated source installation where possible.

## Engineering

See [architecture](ARCHITECTURE.md), [build and test instructions](VERIFICATION.md), [release gates and acknowledgments](docs/RELEASE.md) and [changes](CHANGELOG.md).
