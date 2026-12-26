package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.database.DocumentEntity
import ai.tahadeab.aravision.core.database.Folder
import ai.tahadeab.aravision.core.database.PageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID
import javax.crypto.BadPaddingException

class EncryptedBackupPreviewTest {
    @Test fun inspectReturnsAccurateCountsAndRejectsWrongPassphrase() {
        val dir = Files.createTempDirectory("avb-preview-").toFile()
        try {
            val scans = File(dir, "scans").apply { mkdirs() }
            val pageFile = File(scans, "p1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4, 5)) }
            val docId = UUID.randomUUID().toString()
            val pageId = UUID.randomUUID().toString()
            val folderId = UUID.randomUUID().toString()
            val ts = 1_760_000_000_000L

            val snapshot = Snapshot(
                docs = listOf(DocumentEntity(docId, "Invoice", ts)),
                pages = listOf(PageEntity(pageId, docId, 0, pageFile.path)),
                theme = 1,
                language = 0,
                auto = false,
                hide = false,
                stars = emptySet(),
                folders = listOf(Folder(folderId, "", "Work", "work")),
            )

            val archiveFile = File(dir, "test.avb")
            val pass = "strong-passphrase-123"
            archiveFile.outputStream().use { out ->
                EncryptedBackup.write(out, pass.toCharArray(), {}) { plain ->
                    Archive.write(snapshot, scans, plain)
                }
            }

            val preview = EncryptedBackup.inspect(archiveFile, pass)
            assertEquals(1, preview.documentCount)
            assertEquals(1, preview.pageCount)
            assertEquals(1, preview.folderCount)
            assertEquals(ts, preview.createdAtMs)
            // Source file untouched
            assertTrue(pageFile.exists())
            assertEquals(5L, pageFile.length())

            var rejected = false
            try {
                EncryptedBackup.inspect(archiveFile, "wrong-passphrase-999")
            } catch (_: BadPaddingException) {
                rejected = true
            }
            assertTrue("Wrong passphrase must be rejected", rejected)
        } finally {
            dir.deleteRecursively()
        }
    }
}
