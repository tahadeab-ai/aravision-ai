# Android file exchange

Use **Import files** from Home, Library or Tools for a mixed SAF selection.
Each distinct URI becomes one document. Use **Import photos** to edit through
Photo Picker and its AndroidX fallback. External VIEW, SEND and SEND_MULTIPLE
requests require readable content grants and user confirmation. The receiver
rejects its own FileProvider and never uses sender filenames as paths.

Library limits are 20 selections, 32 MiB per input, 64 MiB of sources, 100 pages
and 128 MiB of PDF previews per batch. Image headers must match a supported
platform decoder (JPEG, PNG, WebP, HEIC/HEIF or AVIF where available), up to
80 megapixels. PDF rendering requires an unlocked file supported by PdfRenderer.
Copies use generated identifiers and numbered titles. The library publishes
the batch in one Room transaction. Startup recovery removes abandoned batches.

For an imported PDF, **Open original PDF** retains the source bytes for reading
and saving. The normal page export and **Share as PDFs** use rendered images,
so searchable text, signatures and vector content are not preserved in those
new PDFs. Select at most 20 documents for sharing, up to 100 pages each.
Only completed JPEG/PDF exports under the dedicated cache directory are
shared. The Sharesheet receives temporary read grants for those URIs only.
Exports are eligible for cache cleanup after a day. Recipients can keep copies.

SAF destinations come from CreateDocument. Output is staged privately before
the final bounded copy (256 MiB maximum). Source URI equality checks protect
known inputs. Reliable descriptors receive an error on failed writes.
Android providers control commit and replacement semantics. An interrupted
write can leave a partial destination on providers without transactional
support. AraVision does not delete a returned destination to simulate rollback.
Keep the original until the exported file has been checked.
