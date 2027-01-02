package ai.tahadeab.aravision.core.inference

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class MiniFilesTest {
    @Test fun missingPartialAndWrongDigestNeverEnableRanking() {
        val dir = Files.createTempDirectory("mini-ota").toFile()
        try {
            val root = MiniFiles.root(dir)
            assertFalse(MiniFiles.verified(root))
            check(root.mkdir())
            val part = File(root, "tokenizer.json.part")
            part.writeText("partial")
            assertEquals(7L, MiniFiles.bytes(root))
            val token = File(root, "tokenizer.json")
            RandomAccessFile(token, "rw").use { it.setLength(9081518L) }
            RandomAccessFile(File(root, "model.onnx"), "rw").use { it.setLength(118412398L) }
            assertEquals(MiniFiles.total, MiniFiles.bytes(root))
            assertFalse(MiniFiles.verified(root))
            val cancelled = Job().apply { cancel() }
            assertTrue(runCatching { MiniFiles.install(root, cancelled) {} }
                .exceptionOrNull() is java.util.concurrent.CancellationException)
            assertEquals("partial", part.readText())
            val other = File(root, "untouched").apply { writeText("unrelated") }
            MiniFiles.delete(root)
            MiniFiles.delete(root)
            assertEquals(0L, MiniFiles.bytes(root))
            assertFalse(part.exists())
            assertEquals("unrelated", other.readText())
        } finally { dir.deleteRecursively() }
    }
}
