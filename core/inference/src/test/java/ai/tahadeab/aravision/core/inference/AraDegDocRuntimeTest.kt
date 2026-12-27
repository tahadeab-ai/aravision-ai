package ai.tahadeab.aravision.core.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AraDegDocRuntimeTest {
    @Test
    fun modelsReadyValidatesExpectedSizesAndMarker() {
        val root = Files.createTempDirectory("aravision-vlm-test-").toFile()
        try {
            val modelsDir = File(root, "models/aradegdoc").apply { mkdirs() }
            val runtime = AraDegDocRuntime(
                nativeLibDir = root,
                modelsDir = modelsDir,
                cacheDir = root,
                expectedModelSize = 10L,
                expectedMmprojSize = 12L,
            )
            assertFalse(runtime.areModelsReady())
            File(modelsDir, AraDegDocRuntime.MODEL_Q4_FILENAME).writeBytes(ByteArray(5))
            File(modelsDir, AraDegDocRuntime.MMPROJ_FILENAME).writeBytes(ByteArray(12))
            assertFalse("Mismatched size must fail readiness check", runtime.areModelsReady())

            File(modelsDir, AraDegDocRuntime.MODEL_Q4_FILENAME).writeBytes(ByteArray(10))
            assertFalse(runtime.areModelsReady())
            val marker = File(modelsDir, ".verified_sha256")
            marker.writeText(AraDegDocRuntime.MODEL_Q4_FILENAME + AraDegDocRuntime.MMPROJ_FILENAME)
            assertFalse(runtime.areModelsReady())
            marker.writeText(ai.tahadeab.aravision.core.common.VlmManifest.expectedMarker)
            assertTrue(runtime.areModelsReady())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun awaitProcessDrainsStdoutAndStderrConcurrentlyAndEnforcesTimeout() {
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        val echoCmd = if (isWindows) listOf("cmd", "/c", "echo ok-output") else listOf("sh", "-c", "echo ok-output")
        val tempFile = File.createTempFile("vlm-img-", ".jpg")
        val output = AraDegDocRuntime.awaitProcess(
            process = ProcessBuilder(echoCmd).start(),
            timeoutSeconds = 10L,
            tempFile = tempFile,
        )
        assertEquals("ok-output", output)
        assertFalse("Temp image file must be deleted in finally", tempFile.exists())

        val sleepCmd = if (isWindows) listOf("cmd", "/c", "ping -n 10 127.0.0.1 >nul") else listOf("sh", "-c", "sleep 10")
        var timedOut = false
        val temp2 = File.createTempFile("vlm-img-timeout-", ".jpg")
        try {
            AraDegDocRuntime.awaitProcess(
                process = ProcessBuilder(sleepCmd).start(),
                timeoutSeconds = 1L,
                tempFile = temp2,
            )
        } catch (e: IllegalStateException) {
            timedOut = e.message?.contains("timed out") == true
        }
        assertTrue("Expected timeout exception", timedOut)
        assertFalse("Temp image file must be deleted on timeout", temp2.exists())
    }
}
