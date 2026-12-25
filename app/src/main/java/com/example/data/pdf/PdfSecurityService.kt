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
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Secure"))

        PDDocument.load(localFile).use { doc ->
            val ap = AccessPermission().apply {
                setCanExtractContent(true)
                setCanAssembleDocument(true)
                setCanPrint(true)
            }
            val spp = StandardProtectionPolicy(ownerPassword, userPassword, ap).apply {
                encryptionKeyLength = 128
            }
            doc.protect(spp)
            doc.save(outputFile)
        }
        outputFile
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
            PDDocument.load(localFile, password).use { doc ->
                if (doc.isEncrypted) {
                    doc.isAllSecurityToBeRemoved = true
                }
                doc.save(outputFile)
            }
        } catch (_: InvalidPasswordException) {
            if (outputFile.exists()) outputFile.delete()
            throw PdfEngine.InvalidPdfPasswordException("Incorrect PDF password")
        }
        outputFile
    }
}
