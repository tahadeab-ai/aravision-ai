# AraVision AI · 0.2.1 (3)

[![Android CI](https://github.com/tahadeab-ai/aravision-ai/actions/workflows/android.yml/badge.svg?branch=feat%2Fm2-1-scanner-experience)](https://github.com/tahadeab-ai/aravision-ai/actions/workflows/android.yml)

ماسح ضوئي يعمل محليًا على Android 8 فأحدث بمعمارية ARM64. اختر الكاميرا أو استورد صورًا، ثم صحّح الزوايا واحفظ الصفحات. يتيح وضع الكتاب تقسيم الصفحتين حسب اتجاه القراءة. تعرض المكتبة الصور الأصلية والمعالجة وتتيح البحث والتسمية والمشاركة. يمكنك إخفاء المصغرات في الإعدادات.

Offline ARM64 scanner for Android 8+. Choose Document, Book, Receipt, ID card, Business card, Whiteboard, Photo, Auto or Batch. Capture receipt sections in order as separate pages. Review the card front alone or capture the back second. Photos start at full frame in original color. Drag corners, compare by holding the preview, and save after reviewing the last shot. Search, favorite, rename and page through scans. JPEG exports use the system picker or a temporary share grant.

## Privacy and recovery / الخصوصية والاستعادة

Original bytes remain in private storage. Render and export inputs are sampled to 2560 px on the long side. Room v1 commits ordered pages together. Android may restore cached inputs after interruption, restarting review. Cache eviction can lose unsaved work. Hide previews affects Home and Library only. Shared JPEGs leave the app. No OTA, inference, OCR or PDF tools.

لا تحذف تطبيق M2 أو بياناته عند اختلاف التوقيع. استخدم جهاز اختبار منفصلًا. قد تفقد الصور غير المحفوظة إذا مسح النظام الذاكرة المؤقتة. لا توجد تحديثات تلقائية.

## Build and contribute / البناء والمساهمة

Use GitHub Actions with JDK 17, SDK 35 and the checked-in Gradle 8.11.1 wrapper. The workflow defines all commands. Debug APKs use temporary test keys. Unsigned release builds validate R8 and resource shrinking only. Submit reviewed PRs with synthetic fixtures, both locales, passing checks and device notes. Never attach private scans.

Compose and Hilt host the workspace. CameraX sends cropped luma frames to OpenCV. Room stores paths and metadata. See [verification](VERIFICATION.md) and [architecture](ARCHITECTURE.md).

## Attribution / التراخيص

AndroidX, CameraX, Room, Hilt and [OpenCV 4.12](https://opencv.org/license/) use Apache-2.0 compatible terms. Preserve upstream notices and check bundled third-party notices before redistribution. GRADLE-LICENSE applies to the wrapper. No license for the application source is granted here.

## Device matrix / الأجهزة

| Device | Status |
|---|---|
| Galaxy Note10 · Android 12 | Pending physical verification / بانتظار الاختبار |
| Galaxy Tab S8 | Pending tablet verification / بانتظار الاختبار |

### Backup between installations
In Settings, enter a unique passphrase of 12–256 characters and create an [encrypted AVB2 backup](docs/BACKUP.md) in local storage. Keep the passphrase separately. Reopen the file and verify the preview before relying on it. Restore adds copies and can optionally apply workspace settings. Keep the old installation until you have compared the restored pages. Legacy plaintext files cannot be opened here. Export from the updated source installation where possible.

Production signing requires protected main and environment production with owner approval, restricted branches and environment-only signing secrets. Keep an independent encrypted offline keystore backup and verify recovery before setting SIGNING_BACKUP_CONFIRMED=yes. Pin ANDROID_CERT_SHA256 and advance LAST_RELEASE_CODE after each approved publication. No publication is automatic.

For direct builds set binaryRepo to an approved public binary-only owner/repo and metadataPin to the Base64 DER RSA public key. Keep the private key offline and separate from the APK key. Run scripts/metadata.py with signed APK, repository, stable or beta, Unix expiry seconds, bilingual notes JSON and RSA PEM path in a private output directory. Attach AraVision.apk, manifest.json and manifest.sig to android-CODE only after approval. Rotate the pin with an APK signed by the existing app key and advertised under the previous metadata key before switching feeds. Use a trusted manual APK if the old metadata key is compromised.
