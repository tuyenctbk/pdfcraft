package com.example.data.pdf

import android.content.Context
import android.net.Uri
import android.util.Log
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Modularized PDF security service handling 128-bit AES encryption, lock inspection,
 * and full password/permission stripping.
 */
object PdfSecurityService {
    private const val TAG = "PdfSecurityService"

    suspend fun encryptPdf(
        context: Context,
        sourceUri: Uri,
        userPassword: String,
        ownerPassword: String,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        require(userPassword.isNotEmpty() || ownerPassword.isNotEmpty()) {
            "A password is required to protect this PDF."
        }
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Secure"))

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            PDDocument.load(localFile).use { doc ->
                val effectiveOwner = ownerPassword.ifEmpty { userPassword }
                val hasDistinctOwnerRestriction = ownerPassword.isNotEmpty() && ownerPassword != userPassword
                val ap = AccessPermission().apply {
                    setCanPrint(true)
                    setCanExtractContent(!hasDistinctOwnerRestriction)
                    setCanAssembleDocument(!hasDistinctOwnerRestriction)
                    setCanModify(!hasDistinctOwnerRestriction)
                    setCanModifyAnnotations(!hasDistinctOwnerRestriction)
                    setCanFillInForm(!hasDistinctOwnerRestriction)
                }
                val spp = StandardProtectionPolicy(effectiveOwner, userPassword, ap).apply {
                    encryptionKeyLength = 128
                    isPreferAES = true
                }
                doc.protect(spp)
                doc.save(tempOutput)
            }
        }
    }

    suspend fun inspectPdfLock(file: File): PdfEngine.PdfLockInspection = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext PdfEngine.PdfLockInspection(PdfEngine.PdfLockStatus.UNLOCKED, 0)
        try {
            PDDocument.load(file, "").use { doc ->
                val count = doc.numberOfPages.coerceAtLeast(0)
                val status = if (doc.isEncrypted) {
                    PdfEngine.PdfLockStatus.RESTRICTED_OWNER_ONLY
                } else {
                    PdfEngine.PdfLockStatus.UNLOCKED
                }
                PdfEngine.PdfLockInspection(status, count)
            }
        } catch (_: InvalidPasswordException) {
            PdfEngine.PdfLockInspection(PdfEngine.PdfLockStatus.PASSWORD_REQUIRED, 0)
        } catch (t: Throwable) {
            Log.w(TAG, "inspectPdfLock failed for ${file.name}: ${t.localizedMessage}")
            PdfEngine.PdfLockInspection(PdfEngine.PdfLockStatus.UNLOCKED, PdfEngine.getPageCount(file))
        }
    }

    suspend fun decryptPdf(
        context: Context,
        sourceUri: Uri,
        password: String,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Unlocked"))

        try {
            PdfEngine.writeAtomically(outputFile) { tempOutput ->
                PDDocument.load(localFile, password).use { doc ->
                    if (doc.isEncrypted) {
                        doc.isAllSecurityToBeRemoved = true
                    }
                    doc.save(tempOutput)
                }
            }
        } catch (_: InvalidPasswordException) {
            throw PdfEngine.InvalidPdfPasswordException("Incorrect PDF password")
        }
    }
}
