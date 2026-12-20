package ai.tahadeab.aravision.feature.scanner

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

const val PDF_TYPE = "application/pdf"
const val INPUT_LIMIT = 32L * 1024 * 1024

fun mediaSignature(bytes: ByteArray): String {
    fun matches(offset: Int, vararg signature: Int) = signature.indices.all {
        offset + it < bytes.size && (bytes[offset + it].toInt() and 255) == signature[it]
    }
    fun ascii(offset: Int, text: String) = matches(offset, *text.map { it.code }.toIntArray())
    return when {
        ascii(0,"%PDF-") -> PDF_TYPE
        matches(0,255,216,255) -> "image/jpeg"
        matches(0,137,80,78,71,13,10,26,10) -> "image/png"
        ascii(0,"RIFF") && ascii(8,"WEBP") -> "image/webp"
        ascii(4,"ftyp") && listOf("heic","heix","mif1","hevc").any { ascii(8,it) } -> "image/heic"
        ascii(4,"ftyp") && ascii(8,"avif") -> "image/avif"
        else -> error("Unsupported media signature")
    }
}

fun checkMediaType(declared: String?, actual: String) {
    val mime = declared?.substringBefore(';')?.trim()?.lowercase()
    require(mime == null || mime == "*/*" || mime == "application/octet-stream" ||
        mime == actual || (mime == "image/*" && actual.startsWith("image/")) ||
        (mime == "image/heif" && actual == "image/heic") ||
        (mime == "image/jpg" && actual == "image/jpeg"))
}

// Metadata is only a cross-check. Enforce the limit on bytes actually read.
suspend fun readMedia(resolver: ContentResolver, uri: Uri, target: File, limit: Long = INPUT_LIMIT): String {
    require(uri.scheme == "content" && !uri.authority.isNullOrEmpty() && limit > 0)
    val declared = resolver.getType(uri)
    try {
        requireNotNull(resolver.openInputStream(uri)).use { input ->
            target.outputStream().use { output ->
                var size = 0L
                val buffer = ByteArray(65536)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    size += n
                    require(n > 0 && size <= minOf(limit, INPUT_LIMIT))
                    output.write(buffer,0,n)
                }
                output.fd.sync()
            }
        }
        val type = target.inputStream().use { mediaSignature(java.io.DataInputStream(it).let { stream ->
            ByteArray(12).also { stream.readFully(it) }
        }) }
        checkMediaType(declared,type)
        if (type != PDF_TYPE) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(target.path,bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0 &&
                bounds.outWidth.toLong() * bounds.outHeight <= 80000000L)
            checkMediaType(requireNotNull(bounds.outMimeType), type)
            decode(target,512).recycle()
        }
        return type
    } catch (failure: Throwable) {
        target.delete()
        throw failure
    }
}
