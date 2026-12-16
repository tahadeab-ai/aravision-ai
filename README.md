# AraVision AI • Android M2

Offline scanning foundation. Open the Scan tab, grant camera access or select one or more photos. Choose Auto, Document / Book, Receipt / ID or Batch. Auto shutter is optional. The camera uses a shared CameraX viewport. Capture is manual when there is no stable quad. Batch stays in the viewfinder until Review is tapped.

Drag a corner to crop. Full frame restores the uncropped image. Preview applies the warp. Choose one of four presets, rotate, or hold to compare against the original. Accept each queued capture to commit the document. Book splits occur in the upright warped spread before rotating each leaf. Arabic starts on the right. Each leaf stores a byte copy of the same original spread. Imported photo bytes are preserved, even if their actual encoding differs from the private _orig.jpg filename. Library lists saved titles. Preview is downsampled and the saved image is rendered again at source resolution. Sources or warped targets over 32 megapixels are rejected to bound memory. Unsaved review sessions are in memory and do not survive process death.

## Build gates
Use JDK 17 and Android SDK 35. The Actions workflow checks locale parity, debug assembly, JVM tests, ABI, size and R8 release assembly. Release is unsigned. Debug is for testing only. See ARCHITECTURE.md for locked decisions.

## Physical device sign-off
1. On ARM64, check camera denial, settings return and multi-select without broad storage grants. Test English and Arabic, portrait and landscape, dark and light.
2. Check overlay registration on all four corners near each screen edge. Test glare, motion, no border, tilted documents, manually cropped photos and changing orientation.
3. Hold a page still for 1.5 seconds. Verify a single shutter event, remove it and present another. In batch check counts, thumbnail, order and last-page commit.
4. Compare a book spread with an odd width in both reading directions. Check each preset on Arabic text, a faded receipt and a page in shadow. Compare original hashes with the input.
5. Verify Room positions, distinct private paths, untouched AI fields, persistence after restart, immediate Library refresh, and behavior under low space.
6. In a debug session enable AraVisionCV debug logging. Capture analysis_ns after warmup for 300 frames. Report median, p95 and fraction above 25 ms, total PSS and native allocation trend over 50 captures. Test with a release-like build too. Do not treat JVM tests as camera or leak measurements.

No M3 PDF work, OCR, model downloads or inference.
