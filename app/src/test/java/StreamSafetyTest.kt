package ai.tahadeab.aravision

import ai.tahadeab.aravision.feature.scanner.*
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class StreamSafetyTest {
    @Test fun signaturesAndMetadata() {
        assertEquals(PDF_TYPE,mediaSignature("%PDF-1.7".toByteArray()))
        assertEquals("image/webp",mediaSignature("RIFF1234WEBP".toByteArray()))
        assertEquals("image/jpeg",mediaSignature(byteArrayOf(-1,-40,-1)))
        assertTrue(runCatching { mediaSignature("not a PDF".toByteArray()) }.isFailure)
        assertTrue(runCatching { checkMediaType("image/jpeg",PDF_TYPE) }.isFailure)
        assertTrue(runCatching { checkMediaType("text/html","image/png") }.isFailure)
        checkMediaType("IMAGE/PNG; charset=binary","image/png")
    }

    @Test fun interruptedAndOversizedWritesStopBeforeNextChunk() {
        val bytes=ByteArray(65537)
        val target=ByteArrayOutputStream()
        val overflow=runCatching { transferBytes(bytes.inputStream(),target,65536) {} }
        assertTrue(overflow.exceptionOrNull() is IllegalArgumentException)
        assertEquals(65536,target.size())
        target.reset()
        val cancelled=runCatching {
            transferBytes(bytes.inputStream(),target,bytes.size.toLong()) {
                if (target.size()>0) throw CancellationException()
            }
        }
        assertTrue(cancelled.exceptionOrNull() is CancellationException)
        assertEquals(65536,target.size())
        target.reset()
        val denied=object:InputStream() { override fun read():Int = throw SecurityException("revoked") }
        assertTrue(runCatching { transferBytes(denied,target,10) {} }.exceptionOrNull() is SecurityException)
        assertEquals(0,target.size())
    }
}
