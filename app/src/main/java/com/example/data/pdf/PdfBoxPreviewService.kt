package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class PdfBoxDocumentMetadata(
    val title: String,
    val totalPages: Int,
    val fileSizeFormatted: String,
    val fileSizeBytes: Long,
    val isEncrypted: Boolean,
    val version: Float
)

object PdfBoxPreviewService {

    private const val TAG = "PdfBoxPreviewService"

    /**
     * Renders a specific page using PDFBox PDFRenderer into a memory-safe Bitmap.
     */
    suspend fun renderPageBitmapWithPdfBox(
        context: Context,
        pdfUri: Uri,
        pageIndex: Int,
        scale: Float = 1.5f
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val file = PdfEngine.convertAnyFileToPdf(context, pdfUri)
            PDDocument.load(file).use { pdDocument ->
                if (pageIndex in 0 until pdDocument.numberOfPages) {
                    val page = pdDocument.getPage(pageIndex)
                    val box = page.cropBox ?: page.mediaBox
                    val maxPt = maxOf(box?.width ?: 612f, box?.height ?: 792f).coerceAtLeast(1f)
                    val safeScale = minOf(scale.coerceIn(0.25f, 3.0f), 2000f / maxPt).coerceAtLeast(0.2f)
                    val pdfRenderer = PDFRenderer(pdDocument)
                    return@withContext pdfRenderer.renderImage(pageIndex, safeScale)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "renderPageBitmapWithPdfBox failed: ${t.localizedMessage}")
        }
        return@withContext null
    }

    /**
     * Extract metadata of a PDF document using Apache PDFBox.
     */
    suspend fun getDocumentMetadataWithPdfBox(
        context: Context,
        pdfUri: Uri
    ): PdfBoxDocumentMetadata? = withContext(Dispatchers.IO) {
        try {
            val file = PdfEngine.convertAnyFileToPdf(context, pdfUri)
            PDDocument.load(file).use { pdDocument ->
                val info = pdDocument.documentInformation
                return@withContext PdfBoxDocumentMetadata(
                    title = info?.title?.takeIf { it.isNotBlank() } ?: file.name,
                    totalPages = pdDocument.numberOfPages,
                    fileSizeFormatted = PdfEngine.formatFileSize(file.length()),
                    fileSizeBytes = file.length(),
                    isEncrypted = pdDocument.isEncrypted,
                    version = pdDocument.version
                )
            }
        } catch (t: Throwable) {
            Log.e(TAG, "getDocumentMetadataWithPdfBox failed: ${t.localizedMessage}")
            return@withContext null
        }
    }

    /**
     * Scans a selected PDF file for embedded images using PDFBox resources (including nested Form XObjects).
     * Cache-only: never writes to public Gallery during scanning.
     */
    suspend fun scanEmbeddedImagesWithPdfBox(
        context: Context,
        pdfUri: Uri
    ): List<File> = withContext(Dispatchers.IO) {
        val extractedFiles = mutableListOf<File>()
        var localPdfFile: File? = null
        var outputDir: File? = null
        try {
            val file = PdfEngine.convertAnyFileToPdf(context, pdfUri)
            localPdfFile = file
            val docHash = file.absolutePath.hashCode().toUInt().toString(16)
            outputDir = File(File(context.cacheDir, "scanned_embedded_images"), docHash).apply { mkdirs() }
            var imgCounter = 0

            fun extractFromResources(
                resources: PDResources?,
                pageIndex: Int,
                visited: MutableSet<COSBase>,
                depth: Int
            ) {
                if (resources == null || depth > 6 || extractedFiles.size >= 120) return
                for (xObjectName in resources.xObjectNames) {
                    if (extractedFiles.size >= 120) break
                    var bitmap: Bitmap? = null
                    try {
                        val xObject = resources.getXObject(xObjectName) ?: continue
                        val cosObj = xObject.cosObject
                        if (cosObj != null && !visited.add(cosObj)) continue

                        when (xObject) {
                            is PDImageXObject -> {
                                bitmap = xObject.image
                                if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                                    val safeObjName = xObjectName.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                    imgCounter++
                                    val imgFile = File(outputDir, "embedded_p${pageIndex + 1}_${imgCounter}_$safeObjName.png")
                                    FileOutputStream(imgFile).use { out ->
                                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                                    }
                                    extractedFiles.add(imgFile)
                                }
                            }
                            is PDFormXObject -> {
                                extractFromResources(xObject.resources, pageIndex, visited, depth + 1)
                            }
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "Skipping XObject ${xObjectName.name} on page ${pageIndex + 1}: ${t.localizedMessage}")
                    } finally {
                        try {
                            if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                        } catch (_: Exception) {}
                    }
                }
            }

            PDDocument.load(file).use { pdDocument ->
                for (pageIndex in 0 until pdDocument.numberOfPages) {
                    val page = pdDocument.getPage(pageIndex)
                    extractFromResources(page.resources, pageIndex, HashSet(), 0)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "scanEmbeddedImagesWithPdfBox failed: ${t.localizedMessage}")
        }

        // Cache-only fallback: if no embedded image objects were found (e.g. vector/flattened PDF),
        // render page previews directly to cacheDir without writing to public Gallery.
        if (extractedFiles.isEmpty()) {
            val targetFile = localPdfFile
            val cacheDir = outputDir
            if (targetFile != null && targetFile.exists() && cacheDir != null) {
                var pfd: ParcelFileDescriptor? = null
                var renderer: PdfRenderer? = null
                try {
                    pfd = ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    renderer = PdfRenderer(pfd)
                    val total = renderer.pageCount.coerceAtMost(30)
                    for (pageIdx in 0 until total) {
                        var page: PdfRenderer.Page? = null
                        var bitmap: Bitmap? = null
                        try {
                            page = renderer.openPage(pageIdx)
                            val pw = page.width.coerceAtLeast(1)
                            val ph = page.height.coerceAtLeast(1)
                            val maxSide = 1600f
                            val scale = minOf(2f, maxSide / maxOf(pw, ph).toFloat())
                            val w = (pw * scale).toInt().coerceIn(80, 1600)
                            val h = (ph * scale).toInt().coerceIn(80, 1600)
                            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val outFile = File(cacheDir, "rendered_page_${pageIdx + 1}.png")
                            FileOutputStream(outFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                            }
                            extractedFiles.add(outFile)
                        } catch (t: Throwable) {
                            Log.w(TAG, "Fallback preview render failed on page ${pageIdx + 1}: ${t.localizedMessage}")
                        } finally {
                            try { page?.close() } catch (_: Throwable) {}
                            try {
                                if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
                            } catch (_: Throwable) {}
                        }
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Fallback cache page render failed: ${t.localizedMessage}")
                } finally {
                    try { renderer?.close() } catch (_: Throwable) {}
                    try { pfd?.close() } catch (_: Throwable) {}
                }
            }
        }

        return@withContext extractedFiles
    }
}
