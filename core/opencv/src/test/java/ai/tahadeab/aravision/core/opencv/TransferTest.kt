package ai.tahadeab.aravision.core.opencv

import java.net.URL
import java.nio.file.Files
import org.junit.Test

class TransferTest {
    @Test fun redirects() {
        val seen = mutableListOf<String>()
        follow(URL("https://a/path/file")) {
            seen.add(it.toString())
            when(seen.size) {
                1 -> 307 to "../next"
                2 -> 302 to "https://b/blob"
                else -> 200 to null
            }
        }
        check(seen == listOf("https://a/path/file","https://a/next","https://b/blob"))
        check(runCatching { follow(URL("https://a")) { 308 to "http://b" } }.isFailure)
        var hops = 0
        check(runCatching { follow(URL("https://a")) { hops++; 301 to "/loop" } }.isFailure && hops == 7)
    }

    @Test fun existingDirectoryAndCancellation() {
        val dir = Files.createTempDirectory("detector").toFile()
        try {
            val file = dir.resolve(".tmp-file")
            val target = dir.resolve("file")
            repeat(2) {
                file.writeText("$it")
                publish(file,target)
                check(target.readText()=="$it")
            }
            val error = runCatching {
                stageVerified("abc".byteInputStream(),file,"0".repeat(64),3L,
                    { throw kotlinx.coroutines.CancellationException() })
            }.exceptionOrNull()
            check(error is kotlinx.coroutines.CancellationException)
            check(runCatching { stageVerified("abc".byteInputStream(),file,"0".repeat(64),3L) }.isFailure)
            check(target.readText()=="1")
        } finally { dir.deleteRecursively() }
    }
}
