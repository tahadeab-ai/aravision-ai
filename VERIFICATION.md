# Candidate verification
M2 main [49845194599](https://github.com/tahadeab-ai/aravision-ai/actions/runs/49845194599) passed. Debug 22,897,430 bytes. Release unsigned 11,809,471 bytes.
Candidate evidence is attached to the PR. Host OpenCV results use synthetic grayscale inputs and a static false-lock proxy. They cannot establish real shutter timing. Check compressed native libraries separately for ELF alignment.
Pending physical testing / مطلوب اختبار جهاز حقيقي
Review 20 pages and track 50 captures. Test launcher masks, stock and themed. Keep M2 intact. Roll back by closing the candidate PR and retaining main. Use a spare device for test builds.
## Physical device sign-off
1. On ARM64, check camera denial, settings return and multi-select without broad storage grants. Test English and Arabic, portrait and landscape, dark and light.
2. Check overlay registration on all four corners near each screen edge. Test glare, motion, no border, tilted documents, manually cropped photos and changing orientation.
3. Hold a page still for 1.5 seconds. Verify a single shutter event, remove it and present another. In batch check counts, thumbnail, order and last-page commit.
4. Compare a book spread with an odd width in both reading directions. Check each preset on Arabic text, a faded receipt and a page in shadow. Compare original hashes with the input.
5. Verify Room positions, distinct private paths, untouched AI fields, persistence after restart, immediate Library refresh, and behavior under low space.
6. In a debug session enable AraVisionCV debug logging. Capture analysis_ns after warmup for 300 frames. Report median, p95 and fraction above 25 ms, total PSS and native allocation trend over 50 captures. Test with a release-like build too. Do not treat JVM tests as camera or leak measurements.

No M3 PDF work, OCR, model downloads or inference.

## Note10 and Tab S8 acceptance
- Keep the installed copy. Confirm the separate test label, package and version before testing.
- Deny camera access, import a synthetic image, rotate, save and reopen after restarting.
- Grant access in Settings, return, test each Scan shortcut and Back. Check torch and single stable capture.
- Check library bounds, keyboard, 200% text, both languages and both orientations. Record build and outcome per device.
