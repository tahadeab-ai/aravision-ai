package ai.tahadeab.aravision

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ImageRevisionTest {
    @Test fun modelInputsMustBeNonemptyAndWithinBudget() {
        val file = File.createTempFile("fixture", ".jpg")
        try {
            assertThrows(IllegalArgumentException::class.java) { file.modelBytes(3) }
            file.writeBytes(byteArrayOf(1,2,3))
            assertArrayEquals(byteArrayOf(1,2,3),file.modelBytes(3))
            assertThrows(IllegalArgumentException::class.java) { file.modelBytes(2) }
        } finally { file.delete() }
    }

    @Test fun changedBytesInvalidateTextEvenAtSamePathAndSize() {
        val file = File.createTempFile("page", ".jpg")
        try {
            file.writeText("source")
            val original = ImageRevision.recognize(file) { "old" }
            assertEquals("old", original.textFor(file))
            for (edit in listOf("erased", "rotate", "crop!!", "redact", "filter", "warped", "newimg")) {
                file.writeText(edit)
                assertNull(original.textFor(file))
                assertEquals(edit, ImageRevision.recognize(file) { it.readText() }.textFor(file))
            }
        } finally { file.delete() }
    }

    @Test fun rejectReplacementDuringRecognition() {
        val file = File.createTempFile("page", ".jpg")
        try {
            assertThrows(IllegalStateException::class.java) {
                ImageRevision.recognize(file) { it.writeText("replacement"); "stale" }
            }
        } finally { file.delete() }
    }
}
