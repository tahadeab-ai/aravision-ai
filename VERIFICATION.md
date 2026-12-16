# M2 cloud build verification

JDK 17, Gradle 8.11.1, Android SDK 35. Isolated cloud build. No GitHub Actions run or hardware test.

AraVision-M2-debug.apk | 22897430 bytes | SHA-256 aaa6488ad449f572cf7105138376d52f635c74a057bf0bbc5d504ba0281c6148

app-release-unsigned.apk | 11809407 bytes | SHA-256 a8a13f5e493da326fc0858dff722efb0700c5b24e3b723f3c18ec9d3fb149658

## ai.tahadeab.aravision.core.database.PageTest

- invalidStatus
- defaults
- protectSource

## ai.tahadeab.aravision.core.opencv.GeometryTest

- preview
- book
- permutations
- invalid

## ai.tahadeab.aravision.core.opencv.TrackerTest

- movingOrDisabled
- stableLockOnlyOnce

SQL smoke test passed for the exported v1 schema using host SQLite. Locale check passed on 38 entries. Debug v2 signature verified. Test keys are not release credentials. See README.md for acceptance steps.
