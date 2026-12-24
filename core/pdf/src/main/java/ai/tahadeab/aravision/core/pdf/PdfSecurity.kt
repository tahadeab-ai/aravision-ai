package ai.tahadeab.aravision.core.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File

/**
 * Encrypts and unlocks PDFs locally using the bundled PDFBox-Android library.
 */
object PdfSecurity {
    fun protect(source: File, target: File, userPassword: String, ownerPassword: String = userPassword): File {
        require(userPassword.isNotBlank()) { "Password must not be blank" }
        target.parentFile?.mkdirs()
        PDDocument.load(source).use { doc ->
            val ap = AccessPermission()
            val policy = StandardProtectionPolicy(ownerPassword, userPassword, ap).apply {
                encryptionKeyLength = 128
            }
            doc.protect(policy)
            doc.save(target)
        }
        return target
    }

    fun unlock(source: File, target: File, password: String): File {
        target.parentFile?.mkdirs()
        PDDocument.load(source, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(target)
        }
        return target
    }
}
