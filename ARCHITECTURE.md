# Locked decisions • M1 approval
1. Preserve Room schema export. Archive v1 from CI. Introduce FTS5 virtual tables and folder/tag tables through explicit versioned Room Migration classes with upgrade tests, never destructive fallback. Check fresh installs too.
2. M3 only. Generate scanned PDFs using Android PdfDocument. Use PDFBox-Android for structural page merge and split. Regression-test selectable text, vectors and link targets. Remap internal links or fail explicitly if targets are absent. Never rasterize existing pages silently.
3. M4 only. Sample Debug.MemoryInfo.getTotalPss(), VmRSS from /proc/self/status, native and JVM heaps separately. Report sampling interval and units. mmap makes heap totals inadequate. Never add overlapping metrics.
4. Release R8 and resource shrinking are mandatory. Use Room and Hilt consumer rules plus JNI name preservation. Check both APKs. Debug gate is strictly below 40,000,000 bytes.
