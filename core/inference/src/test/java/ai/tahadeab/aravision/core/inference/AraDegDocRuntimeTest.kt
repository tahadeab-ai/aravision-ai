package ai.tahadeab.aravision.core.inference

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AraDegDocRuntimeTest {
    @Test
    fun mtmdUsesSupportedArgumentsAndKeepsPromptIntact() {
        val root = File("models with spaces")
        val runtime = AraDegDocRuntime(root, root, root)
        val image = File(root, "page 1.jpg")
        val prompt = "Read total -- only"
        val args = runtime.mtmdCommand(image, prompt, 32, 2)
        assertEquals(runtime.binaryFile.absolutePath, args.first())
        assertEquals(listOf("-m", "--mmproj", "--image", "--jinja", "--chat-template", "-p", "-n", "--temp", "-t"),
            args.filter { it.startsWith("-") })
        assertEquals(image.absolutePath, args[6])
        assertTrue(args[9].contains("</think>"))
        assertEquals(listOf("-p", prompt, "-n", "32", "--temp", "0.0", "-t", "2"), args.takeLast(8))
    }

    @Test
    fun rejectUnfinishedModelOutput() {
        for (value in listOf("  ", " <think>incomplete")) {
            assertTrue(runCatching { AraDegDocRuntime.directAnswer(value) }.isFailure)
        }
        assertEquals("138.00", AraDegDocRuntime.directAnswer(" 138.00 "))
    }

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

        val partial = File.createTempFile("vlm-img-overflow-", ".jpg")
        val failure = runCatching {
            AraDegDocRuntime.awaitProcess(ProcessBuilder(echoCmd).start(), 10L, partial, maxBytes = 2)
        }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertEquals("Incomplete VLM response", failure?.message)
        assertFalse(partial.exists())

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
