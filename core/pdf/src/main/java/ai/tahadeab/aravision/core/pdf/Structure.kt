package ai.tahadeab.aravision.core.pdf

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import java.io.File

data class SheetRef(val source:Int, val index:Int, val turn:Int=0)

fun ranges(input:String, count:Int):List<IntRange> {
    require(count in 1..500 && input.length<=3000)
    var total=0
    return input.split(',','،').map {
        val ends=it.split('-').map { s -> s.trim().toInt() }
        require(ends.size<=2 && ends.first() in 1..count && ends.last() in ends.first()..count)
        total+=ends.last()-ends.first()+1
        require(total<=500)
        ends.first()-1 until ends.last()
    }
}

internal fun openPdf(context:Context,file:File):PDDocument {
    PDFBoxResourceLoader.init(context.applicationContext)
    val doc=PDDocument.load(file)
    try {
        require(!doc.isEncrypted && doc.numberOfPages in 1..500)
        return doc
    } catch(e:Throwable){ doc.close(); throw e }
}

fun inspectPdf(context:Context,file:File)=openPdf(context,file).use { it.numberOfPages }

fun organize(context:Context, files:List<File>, pages:List<SheetRef>, target:File,
             progress:(Int)->Unit={}) {
    require(pages.size in 1..500 && files.size in 1..20)
    val sources=mutableMapOf<Int,PDDocument>()
    require(target.createNewFile())
    try {
        PDDocument().use { out ->
            pages.forEachIndexed { i,ref ->
                progress(i)
                val doc=sources.getOrPut(ref.source){openPdf(context,files[ref.source])}
                val original=doc.getPage(ref.index)
                require(ref.turn%90==0)
                // Keep compressed content streams and inherited resources alive until save.
                // Leave annotation back-links, actions and form fields outside the new tree.
                require(original.annotations.none { it.subtype=="Redact" })
                val dict=COSDictionary(original.cosObject)
                listOf(COSName.PARENT,COSName.ANNOTS,COSName.AA,COSName.STRUCT_PARENTS).forEach { dict.removeItem(it) }
                val page=PDPage(dict)
                page.resources=original.resources
                page.mediaBox=original.mediaBox
                page.cropBox=original.cropBox
                page.rotation=(original.rotation+ref.turn)%360
                out.addPage(page)
            }
            progress(pages.size)
            out.save(target)
        }
        openPdf(context,target).use { check(it.pages.count()==pages.size && it.numberOfPages==pages.size) }
    } catch(e:Throwable){ target.delete(); throw e }
    finally { sources.values.forEach { it.close() } }
}
