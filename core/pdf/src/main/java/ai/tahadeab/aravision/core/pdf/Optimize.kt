package ai.tahadeab.aravision.core.pdf

import android.content.Context
import com.tom_roush.pdfbox.cos.COSName
import java.io.File

// Rewrite reachable objects and deflate only plain page instructions.
// Never decode/re-encode images, flatten pages or change drawing operators.
fun optimizePdf(context:Context, source:File, target:File, progress:(Int,Int)->Unit):Long {
    require(source.length() in 1L..33554432L && target.createNewFile())
    try {
        val count=openPdf(context,source).use { doc ->
            require(doc.signatureDictionaries.isEmpty())
            val n=doc.numberOfPages
            doc.pages.forEachIndexed { i,page ->
                progress(i,n)
                require(page.annotations.none { it.subtype=="Redact" })
                val streams=page.contentStreams
                while(streams.hasNext()) {
                    val stream=streams.next().cosObject
                    if(stream.getItem(COSName.FILTER)==null && stream.length in 128L..2097152L) {
                        val data=stream.createRawInputStream().use { it.readBytes() }
                        stream.createOutputStream(COSName.FLATE_DECODE).use { it.write(data) }
                    }
                }
            }
            progress(n,n)
            doc.save(target)
            n
        }
        openPdf(context,target).use { check(it.numberOfPages==count && it.pages.count()==count) }
        progress(count,count)
        val bytes=target.length()
        check(bytes>0)
        if(bytes>=source.length()) check(target.delete())
        return bytes
    } catch(e:Throwable) { target.delete(); throw e }
}
