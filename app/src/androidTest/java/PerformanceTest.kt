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
                    val hwm=File("/proc/self/status").useLines { rows -> rows.firstOrNull { it.startsWith("VmHWM") } }
                    Log.i("AraPerf","pages=$n generateMs=$generate renderMs=$render thumbHit=$hit startPssKiB=$start sampledMaxPssKiB=$peak bytes=${pdf.length()} $hwm")
                }
                check(pdf.delete() && dir.listFiles()?.size==1)
            }
        } finally { dir.deleteRecursively() }
    }
}
