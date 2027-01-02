package ai.tahadeab.aravision

import ai.tahadeab.aravision.core.pdf.*
import ai.tahadeab.aravision.feature.scanner.decode
import android.graphics.*
import android.os.Debug
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.system.measureTimeMillis
import org.junit.Test

class PerformanceTest {
    @Test fun documentSweep() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        check(ctx.packageName.endsWith(".emulator"))
        val dir=java.nio.file.Files.createTempDirectory(ctx.cacheDir.toPath(),"perf").toFile()
        try {
            val src=File(dir,"scan.jpg")
            val b=Bitmap.createBitmap(960,1280,Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.WHITE)
            val ink=Paint().apply { textSize=24f }
            val canvas=Canvas(b)
            for(y in 50..1230 step 36) canvas.drawText("Document line $y   0123456789   AraVision",40f,y.toFloat(),ink)
            src.outputStream().use { check(b.compress(Bitmap.CompressFormat.JPEG,95,it)) }
            b.recycle()
            for(n in listOf(1,8,32)){
                val pdf=File(dir,"result.pdf")
                val start=Debug.getPss()
                val generate=measureTimeMillis { createPdf(pdf,List(n){src},PdfOptions(),::decode) }
                var peak=Debug.getPss()
                ReadingSession(pdf).use { reader ->
                    check(reader.count==n)
                    val thumb=reader.image(0,144)
                    var render=0L
                    repeat(n){ i ->
                        render+=measureTimeMillis { reader.image(i,1080) }
                        peak=maxOf(peak,Debug.getPss())
                    }
                    val hit=reader.image(0,144)===thumb
                    check(hit && reader.cachedBytes()<=16*1024*1024)
                    val hwm=File("/proc/self/status").useLines { rows -> rows.firstOrNull { it.startsWith("VmHWM") } }
                    Log.i("AraPerf","pages=$n generateMs=$generate renderMs=$render thumbHit=$hit startPssKiB=$start sampledMaxPssKiB=$peak bytes=${pdf.length()} $hwm")
                }
                if(n==32) {
                    val small=ReadingSession(pdf,lowRam=true)
                    small.use {
                        val first=it.image(0,144)
                        for(i in 0 until 8) {
                            it.image(i,1080)
                            check(it.cachedBytes()<=8*1024*1024)
                        }
                        check(it.image(0,144)===first)
                        val before=it.cachedBytes()
                        val cancelled=runCatching { it.image(1,720){ throw java.util.concurrent.CancellationException() } }
                        check(cancelled.exceptionOrNull() is java.util.concurrent.CancellationException && it.cachedBytes()==before)
                    }
                    check(small.cachedBytes()==0)
                }
                check(pdf.delete() && dir.listFiles()?.size==1)
            }
            // Exercise the full standard decode edge separately from the 960x1280 sweep.
            val large = File(dir, "large.jpg")
            val image = Bitmap.createBitmap(1536, 2048, Bitmap.Config.ARGB_8888)
            try {
                image.eraseColor(Color.WHITE)
                val paper = Canvas(image)
                for (y in 48..1990 step 36) {
                    paper.drawText("تقرير المصروفات  -  Expense report  $y", 50f, y.toFloat(), ink)
                }
                large.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            } finally { image.recycle() }
            val output = File(dir, "large.pdf")
            val input = List(100) { large }
            var completed = 0
            val interrupted = runCatching {
                createPdf(output, input, PdfOptions(), ::decode, checkActive = {
                    if (completed >= 5) throw java.util.concurrent.CancellationException()
                }, progress = { completed = it })
            }
            check(interrupted.exceptionOrNull() is java.util.concurrent.CancellationException)
            check(!output.exists() && dir.listFiles()?.size == 2)
            var sampled = Debug.getPss()
            completed = 0
            val elapsed = measureTimeMillis {
                createPdf(output, input, PdfOptions(), ::decode, progress = {
                    check(it == ++completed)
                    if (it % 10 == 0) sampled = maxOf(sampled, Debug.getPss())
                })
            }
            check(completed == 100)
            val renderMs = measureTimeMillis {
                ReadingSession(output, lowRam = true).use { reader ->
                    check(reader.count == 100)
                    repeat(reader.count) { page ->
                        reader.image(page, 1080)
                        check(reader.cachedBytes() <= 8 * 1024 * 1024)
                        if (page % 10 == 0) sampled = maxOf(sampled, Debug.getPss())
                    }
                }
            }
            Log.i("AraPerf", "pages=100 source=1536x2048 generateMs=$elapsed renderMs=$renderMs sampledMaxPssKiB=$sampled bytes=${output.length()}")
            check(output.delete() && large.delete())
            val report = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Default) {
                OnDeviceBenchmark.run(ctx,android.net.Uri.fromFile(src)).toMarkdown()
            }
            check(report.contains("Quality 480x640") && report.contains("Erase 960x1280"))
            check(report.contains("10-page PDF") && report.contains("Sampled peaks"))
            check(!report.contains(src.name) && !report.contains(src.path))
            report.lines().forEach { Log.i("AraPerf",it) }
        } finally { dir.deleteRecursively() }
    }
}
