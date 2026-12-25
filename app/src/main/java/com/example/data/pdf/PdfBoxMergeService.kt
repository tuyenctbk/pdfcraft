package com.example.data.pdf

import android.content.Context
import android.net.Uri
import android.util.Log
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object PdfBoxMergeService {

    private const val TAG = "PdfBoxMergeService"

    /**
     * Merges multiple PDF/image/text files specified by URIs into a single PDF output file
     * using PDFBox PDFMergerUtility with lossless importPage fallback and atomic output writes.
     */
    suspend fun mergePdfFiles(
        context: Context,
        pdfUris: List<Uri>,
        outputName: String
    ): File = withContext(Dispatchers.IO) {
        require(pdfUris.isNotEmpty()) { "At least one PDF file must be provided for merging." }

        val finalFileName = PdfEngine.sanitizeOutputFileName(outputName, "PDFCraft_Merged")
        val outputDir = File(context.filesDir, "pdfbox_merged").apply { mkdirs() }
        val outputFile = File(outputDir, finalFileName)

        val resolvedSources = mutableListOf<File>()
        val tempFilesToClean = mutableListOf<File>()

        try {
            for (uri in pdfUris) {
                val localPdf = PdfEngine.convertAnyFileToPdf(context, uri)
                resolvedSources.add(localPdf)
                val parentName = localPdf.parentFile?.name
                if (parentName == "pdf_temp_sources" || parentName == "converted_pdfs") {
                    tempFilesToClean.add(localPdf)
                }
            }

            PdfEngine.writeAtomically(outputFile) { tempOutput ->
                var mergedViaUtility = false
                try {
                    val merger = PDFMergerUtility()
                    merger.destinationFileName = tempOutput.absolutePath
                    for (src in resolvedSources) {
                        merger.addSource(src)
                    }
                    merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
                    mergedViaUtility = tempOutput.exists() && tempOutput.length() > 0L
                } catch (e: Exception) {
                    Log.w(TAG, "PDFMergerUtility failed; falling back to importPage merge: ${e.localizedMessage}")
                }

                if (!mergedViaUtility) {
                    val openedSources = mutableListOf<PDDocument>()
                    try {
                        PDDocument().use { destinationDoc ->
                            for (file in resolvedSources) {
                                val sourceDoc = PDDocument.load(file)
                                openedSources.add(sourceDoc)
                                for (i in 0 until sourceDoc.numberOfPages) {
                                    val srcPage = sourceDoc.getPage(i)
                                    val imported = destinationDoc.importPage(srcPage)
                                    if (srcPage.resources != null && !imported.cosObject.containsKey(COSName.RESOURCES)) {
                                        imported.resources = srcPage.resources
                                    }
                                }
                            }
                            require(destinationDoc.numberOfPages > 0) { "No valid pages could be merged." }
                            destinationDoc.save(tempOutput)
                        }
                    } finally {
                        for (src in openedSources) {
                            try { src.close() } catch (_: Exception) {}
                        }
                    }
                }
            }
        } finally {
            for (temp in tempFilesToClean) {
                try { temp.delete() } catch (_: Exception) {}
            }
        }
    }
}
