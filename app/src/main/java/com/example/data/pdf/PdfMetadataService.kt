package com.example.data.pdf

import android.content.Context
import android.net.Uri
import android.util.Log
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Modularized service for PDF metadata inspection/editing and embedded Table of Contents
 * outline extraction. Extracted from PdfEngine to keep engine modules compact.
 */
object PdfMetadataService {

    private const val TAG = "PdfMetadataService"

    suspend fun extractDocumentOutline(file: File): List<PdfOutlineEntry> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext emptyList()
        val entries = mutableListOf<PdfOutlineEntry>()
        try {
            PDDocument.load(file).use { doc ->
                val outline = doc.documentCatalog?.documentOutline ?: return@withContext emptyList()
                val pageMap = HashMap<COSBase, Int>(doc.numberOfPages)
                doc.pages.forEachIndexed { idx, page ->
                    pageMap[page.cosObject] = idx
                }
                val visited = HashSet<COSBase>()

                fun walk(item: PDOutlineItem?, depth: Int) {
                    var current = item
                    while (current != null && entries.size < 500) {
                        val cosObj = current.cosObject
                        if (cosObj != null && !visited.add(cosObj)) {
                            break
                        }
                        val title = current.title?.trim().orEmpty()
                        val resolvedPageIndex = try {
                            val destPage = current.findDestinationPage(doc)
                            if (destPage != null) pageMap[destPage.cosObject] else null
                        } catch (_: Throwable) {
                            null
                        }
                        if (title.isNotEmpty() && resolvedPageIndex != null && resolvedPageIndex in 0 until doc.numberOfPages) {
                            entries.add(PdfOutlineEntry(title = title, pageIndex = resolvedPageIndex, depth = depth))
                        }
                        if (depth < 4) {
                            walk(current.firstChild, depth + 1)
                        }
                        current = current.nextSibling
                    }
                }

                walk(outline.firstChild, 0)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "extractDocumentOutline skipped for ${file.name}: ${t.localizedMessage}")
        }
        entries
    }

    suspend fun readPdfMetadata(
        context: Context,
        sourceUri: Uri
    ): PdfMetadata = withContext(Dispatchers.IO) {
        val file = PdfEngine.getLocalFileFromUri(context, sourceUri)
        var metadata = PdfMetadata(
            fileName = file.name,
            filePath = file.absolutePath,
            fileSizeFormatted = PdfEngine.formatFileSize(file.length()),
            fileSizeBytes = file.length(),
            title = "",
            author = "",
            subject = "",
            keywords = "",
            creator = "",
            producer = "",
            pageCount = 0,
            creationDateFormatted = "Unknown",
            modDateFormatted = "Unknown",
            isEncrypted = false
        )
        try {
            PDDocument.load(file).use { doc ->
                val info = doc.documentInformation
                val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                val cDateStr = info?.creationDate?.time?.let { dateFormat.format(it) } ?: "Unknown"
                val mDateStr = info?.modificationDate?.time?.let { dateFormat.format(it) } ?: "Unknown"

                metadata = PdfMetadata(
                    fileName = file.name,
                    filePath = file.absolutePath,
                    fileSizeFormatted = PdfEngine.formatFileSize(file.length()),
                    fileSizeBytes = file.length(),
                    title = info?.title ?: "",
                    author = info?.author ?: "",
                    subject = info?.subject ?: "",
                    keywords = info?.keywords ?: "",
                    creator = info?.creator ?: "",
                    producer = info?.producer ?: "",
                    pageCount = doc.numberOfPages,
                    creationDateFormatted = cDateStr,
                    modDateFormatted = mDateStr,
                    isEncrypted = doc.isEncrypted
                )
            }
        } catch (_: InvalidPasswordException) {
            metadata = metadata.copy(isEncrypted = true)
        } catch (e: Exception) {
            Log.e(TAG, "Error reading PDF metadata", e)
        }
        metadata
    }

    suspend fun updatePdfMetadata(
        context: Context,
        sourceUri: Uri,
        metadata: PdfMetadata,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Metadata"))

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            PDDocument.load(localFile).use { doc ->
                var info = doc.documentInformation
                if (info == null) {
                    info = PDDocumentInformation()
                }
                info.title = metadata.title
                info.author = metadata.author
                info.subject = metadata.subject
                info.keywords = metadata.keywords
                info.modificationDate = Calendar.getInstance()
                doc.documentInformation = info
                // Clear stale XMP metadata stream so external viewers display the updated Info dictionary
                doc.documentCatalog?.metadata = null
                doc.save(tempOutput)
            }
        }
    }
}
