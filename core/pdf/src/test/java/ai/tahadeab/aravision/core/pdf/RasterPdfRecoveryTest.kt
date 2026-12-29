package ai.tahadeab.aravision.core.pdf

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class RasterPdfRecoveryTest {
    private fun inDirectory(test: (File) -> Unit) {
        val directory = Files.createTempDirectory("raster-recovery").toFile()
        try { test(File(directory, "out.pdf")) } finally { directory.deleteRecursively() }
    }

    @Test fun interruptionDoesNotPublishOrLeavePartialPages() = inDirectory { target ->
        for (error in listOf(IOException("full"), CancellationException())) {
            val result = runCatching {
                stageRasterPdf(target) { staged ->
                    staged.writeText("partial")
                    throw error
                }
            }
            assertSame(error, result.exceptionOrNull())
            assertFalse(target.exists())
            assertTrue(requireNotNull(requireNotNull(target.parentFile).list()).isEmpty())
        }
    }

    @Test fun competingDestinationSurvivesAndStagingIsRemoved() = inDirectory { target ->
        val result = runCatching {
            stageRasterPdf(target) { staged ->
                staged.writeText("new")
                target.writeText("existing")
            }
        }
        assertTrue(result.isFailure)
        assertEquals("existing", target.readText())
        assertEquals(1, requireNotNull(requireNotNull(target.parentFile).list()).size)
    }

    @Test fun outputAppearsOnlyAfterSuccessfulWrite() = inDirectory { target ->
        stageRasterPdf(target) { staged ->
            staged.writeText("complete")
            assertFalse(target.exists())
        }
        assertEquals("complete", target.readText())
    }
}
