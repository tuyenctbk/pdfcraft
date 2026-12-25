package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PdfPageSourceItem(
    val id: String,
    val sourceTitle: String,
    val sourceUri: Uri,
    val originalPageIndex: Int,
    var rotationDegrees: Int = 0
)

data class CompressionPreset(
    val id: String,
    val title: String,
    val description: String,
    @param:androidx.annotation.StringRes val titleRes: Int,
    @param:androidx.annotation.StringRes val descRes: Int,
    val targetDpi: Int,
    val jpegQuality: Int,
    val estimatedSavings: String
)

data class PdfMetadata(
    val fileName: String,
    val filePath: String,
    val fileSizeFormatted: String,
    val fileSizeBytes: Long,
    val title: String?,
    val author: String?,
    val subject: String?,
    val keywords: String?,
    val creator: String?,
    val producer: String?,
    val pageCount: Int,
    val creationDateFormatted: String?,
    val modDateFormatted: String?,
    val isEncrypted: Boolean,
    val pdfVersion: String? = "1.7",
    val pageSizeFormat: String? = null,
    val pageDimensions: String? = null,
    val canPrint: Boolean = true,
    val canCopyContent: Boolean = true,
    val canModify: Boolean = true
)

object PdfEngine {
    private const val TAG = "PdfEngine"
    private val thumbnailCache = LruCache<String, Bitmap>(35)

    val COMPRESSION_PRESETS = listOf(
        CompressionPreset(
            id = "max_quality",
            title = "Max Quality",
            description = "High resolution for printing (300 DPI)",
            titleRes = com.example.R.string.compress_quality_max,
            descRes = com.example.R.string.compress_preset_max_desc,
            targetDpi = 240,
            jpegQuality = 90,
            estimatedSavings = "~15-30%"
        ),
        CompressionPreset(
            id = "balanced",
            title = "Balanced",
            description = "Ideal for sharing and email (150 DPI)",
            titleRes = com.example.R.string.compress_quality_balanced,
            descRes = com.example.R.string.compress_preset_balanced_desc,
            targetDpi = 140,
            jpegQuality = 70,
            estimatedSavings = "~50-65%"
        ),
        CompressionPreset(
            id = "compact",
            title = "Compact / Web",
            description = "Maximum size reduction (100 DPI)",
            titleRes = com.example.R.string.compress_quality_compact,
            descRes = com.example.R.string.compress_preset_compact_desc,
            targetDpi = 96,
            jpegQuality = 45,
            estimatedSavings = "~75-85%"
        )
    )

    /**
     * Sanitizes a user-provided output filename so it cannot contain path traversal segments
     * or illegal filesystem characters and always ends cleanly with [extension].
     */
    fun sanitizeOutputFileName(
        rawName: String,
        fallbackBase: String = "PDFCraft_Output",
        extension: String = ".pdf"
    ): String {
        val ext = if (extension.isBlank()) "" else if (extension.startsWith(".")) extension else ".$extension"
        val baseOnly = rawName.replace('\\', '/').substringAfterLast('/').trim()
        val strippedExt = if (ext.isNotEmpty() && baseOnly.endsWith(ext, ignoreCase = true)) {
            baseOnly.dropLast(ext.length)
        } else {
            baseOnly
        }
        val cleaned = strippedExt
            .replace(Regex("[^a-zA-Z0-9._\\- ()]"), "_")
            .replace(Regex("\\.{2,}"), "_")
            .trim('.', ' ', '_')
            .take(120)
        val safeBase = if (cleaned.isBlank() || cleaned == "." || cleaned == "..") fallbackBase else cleaned
        return "$safeBase$ext"
    }

    /**
     * Safely reads the page count of a local PDF file using PdfRenderer with PDFBox fallback.
     */
    suspend fun getPageCount(file: File): Int = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext 0
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount > 0) return@withContext renderer.pageCount
        } catch (_: Throwable) {
        } finally {
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
        }
        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { doc ->
                return@withContext doc.numberOfPages
            }
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * Writes PDF output to a sibling temp file first and atomically replaces [outputFile]
     * only after [writer] finishes cleanly (and all source handles inside [writer] are closed).
     * Prevents in-place truncation/corruption when source and output resolve to the same path.
     */
    internal inline fun writeAtomically(outputFile: File, writer: (File) -> Unit): File {
        val parent = outputFile.parentFile
            ?: throw java.io.IOException("Invalid output path: ${outputFile.path}")
        parent.mkdirs()
        val tempFile = File.createTempFile(".tmp_", ".pdf", parent)
        try {
            writer(tempFile)
            if (!tempFile.exists() || tempFile.length() <= 0L) {
                throw java.io.IOException("Failed to write PDF output: ${outputFile.name}")
            }
            if (!tempFile.renameTo(outputFile)) {
                tempFile.copyTo(outputFile, overwrite = true)
                tempFile.delete()
            }
            return outputFile
        } catch (t: Throwable) {
            try { tempFile.delete() } catch (_: Throwable) {}
            throw t
        }
    }

    internal data class VisualPageTransform(
        val visualWidth: Float,
        val visualHeight: Float,
        val matrix: com.tom_roush.pdfbox.util.Matrix
    )

    internal fun computeVisualPageTransform(
        page: com.tom_roush.pdfbox.pdmodel.PDPage
    ): VisualPageTransform {
        val box = page.cropBox ?: page.mediaBox
        val pageRot = ((page.rotation % 360) + 360) % 360
        val visualW = if (pageRot == 90 || pageRot == 270) box.height else box.width
        val visualH = if (pageRot == 90 || pageRot == 270) box.width else box.height
        val visualMatrix = when (pageRot) {
            90 -> com.tom_roush.pdfbox.util.Matrix.getRotateInstance(
                Math.toRadians(90.0),
                box.lowerLeftX + box.width,
                box.lowerLeftY
            )
            180 -> com.tom_roush.pdfbox.util.Matrix.getRotateInstance(
                Math.toRadians(180.0),
                box.lowerLeftX + box.width,
                box.lowerLeftY + box.height
            )
            270 -> com.tom_roush.pdfbox.util.Matrix.getRotateInstance(
                Math.toRadians(-90.0),
                box.lowerLeftX,
                box.lowerLeftY + box.height
            )
            else -> com.tom_roush.pdfbox.util.Matrix.getTranslateInstance(
                box.lowerLeftX,
                box.lowerLeftY
            )
        }
        return VisualPageTransform(visualW, visualH, visualMatrix)
    }

    /**
     * Copies a Uri content stream to a temporary local cache file while preserving file name and extension.
     * Uses a per-URI hash directory and atomic temp-file replacement to prevent partial reads and collisions.
     */
    suspend fun getLocalFileFromUri(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        if (uri.scheme == "file" && uri.path != null) {
            return@withContext File(uri.path!!)
        }
        val uriHash = uri.toString().hashCode().toUInt().toString(16)
        val cacheDir = File(File(context.cacheDir, "imported_pdfs"), uriHash).apply { mkdirs() }
        var resolvedName: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1) {
                        resolvedName = cursor.getString(nameIdx)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving display name for URI", e)
        }

        val rawCandidate = resolvedName
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.replace(Regex("[^a-zA-Z0-9._\\- ()]"), "_")
            ?.replace(Regex("\\.{2,}"), "_")
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "." && it != ".." }
        val sanitizedName = if (rawCandidate != null) {
            val dotIdx = rawCandidate.lastIndexOf('.')
            if (dotIdx > 0 && dotIdx < rawCandidate.length - 1 && rawCandidate.length - dotIdx <= 12) {
                val base = rawCandidate.substring(0, dotIdx).take(100).ifBlank { "doc" }
                val ext = rawCandidate.substring(dotIdx)
                "$base$ext"
            } else {
                rawCandidate.take(100)
            }
        } else {
            "doc_${System.currentTimeMillis()}_${(1000..9999).random()}.pdf"
        }

        val targetFile = File(cacheDir, sanitizedName)
        val stagingFile = File.createTempFile(".import_", ".tmp", cacheDir)
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: run {
                stagingFile.delete()
                throw java.io.IOException("Unable to open input stream for URI: $uri")
            }
        try {
            inputStream.use { input ->
                FileOutputStream(stagingFile).use { output ->
                    input.copyTo(output)
                }
            }
            if (!stagingFile.renameTo(targetFile)) {
                stagingFile.copyTo(targetFile, overwrite = true)
                stagingFile.delete()
            }
        } catch (t: Throwable) {
            try { stagingFile.delete() } catch (_: Throwable) {}
            throw t
        }
        targetFile
    }

    /**
     * Renders a specific page thumbnail from PDF File with safe max-dimension clamping
     * that preserves true page aspect ratio and prevents OOM / GPU texture overflow.
     */
    suspend fun renderPageThumbnail(
        context: Context,
        file: File,
        pageIndex: Int,
        targetWidthDp: Int = 220
    ): Bitmap? = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return@withContext null

            page = renderer.openPage(pageIndex)
            val density = context.resources.displayMetrics.density
            val maxSidePx = 1600
            val requestedWidthPx = (targetWidthDp * density).toInt().coerceIn(60, maxSidePx)
            val pw = page.width.coerceAtLeast(1)
            val ph = page.height.coerceAtLeast(1)
            val scale = minOf(
                requestedWidthPx.toFloat() / pw.toFloat(),
                maxSidePx.toFloat() / maxOf(pw, ph).toFloat()
            )
            val targetWidthPx = (pw * scale).toInt().coerceIn(60, maxSidePx)
            val targetHeightPx = (ph * scale).toInt().coerceIn(60, maxSidePx)

            val bitmap = Bitmap.createBitmap(targetWidthPx, targetHeightPx, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE) // White page background
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (t: Throwable) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw t
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error rendering page thumbnail", e)
            null
        } finally {
            try { page?.close() } catch (_: Throwable) {}
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
        }
    }

    /**
     * Renders up to [maxPages] page thumbnails from a single [PdfRenderer] session to avoid
     * repeatedly reopening the PDF file descriptor in loops.
     */
    suspend fun renderPageThumbnailsBatch(
        context: Context,
        file: File,
        maxPages: Int = 60,
        targetWidthDp: Int = 180
    ): Map<Int, Bitmap> = withContext(Dispatchers.IO) {
        if (!file.exists() || maxPages <= 0) return@withContext emptyMap()
        val result = LinkedHashMap<Int, Bitmap>()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount.coerceAtMost(maxPages)
            val density = context.resources.displayMetrics.density
            val maxSidePx = 1000
            val baseWidthPx = (targetWidthDp * density).toInt().coerceIn(80, maxSidePx)
            val requestedWidthPx = if (total > 30) (baseWidthPx * 0.75f).toInt().coerceAtLeast(80) else baseWidthPx

            for (pageIndex in 0 until total) {
                var page: PdfRenderer.Page? = null
                try {
                    page = renderer.openPage(pageIndex)
                    val pw = page.width.coerceAtLeast(1)
                    val ph = page.height.coerceAtLeast(1)
                    val scale = minOf(
                        requestedWidthPx.toFloat() / pw.toFloat(),
                        maxSidePx.toFloat() / maxOf(pw, ph).toFloat()
                    )
                    val targetWidthPx = (pw * scale).toInt().coerceIn(60, maxSidePx)
                    val targetHeightPx = (ph * scale).toInt().coerceIn(60, maxSidePx)

                    val bitmap = Bitmap.createBitmap(targetWidthPx, targetHeightPx, Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        result[pageIndex] = bitmap
                    } catch (t: Throwable) {
                        if (!bitmap.isRecycled) bitmap.recycle()
                        throw t
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "Skipping thumbnail for page $pageIndex: ${e.localizedMessage}")
                } finally {
                    try { page?.close() } catch (_: Throwable) {}
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error rendering batch thumbnails", e)
        } finally {
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
        }
        result
    }

    /**
     * Copies an Image Uri content stream to a temporary local cache file.
     */
    suspend fun getLocalImageFileFromUri(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        if (uri.scheme == "file" && uri.path != null) {
            return@withContext File(uri.path!!)
        }
        val cacheDir = File(context.cacheDir, "imported_images").apply { mkdirs() }
        val ext = when (context.contentResolver.getType(uri)) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "jpg"
        }
        val tempFile = File(cacheDir, "img_${System.currentTimeMillis()}_${(1000..9999).random()}.$ext")
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw java.io.IOException("Unable to open image stream for URI: $uri")
        try {
            inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }
        } catch (t: Throwable) {
            try { tempFile.delete() } catch (_: Throwable) {}
            throw t
        }
        tempFile
    }

    /**
     * Renders/downscales an image file into a thumbnail bitmap with EXIF orientation applied.
     */
    suspend fun renderImageThumbnail(
        context: Context,
        file: File,
        targetWidthDp: Int = 220
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val density = context.resources.displayMetrics.density
            val targetWidthPx = (targetWidthDp * density).toInt().coerceAtLeast(60)
            decodeScaledOrientedBitmap(file, maxDimension = targetWidthPx * 2)
        } catch (e: Exception) {
            Log.e(TAG, "Error rendering image thumbnail", e)
            null
        }
    }

    /**
     * Merges a list of ordered PdfPageSourceItems into a unified PDF file.
     * Supports both PDF page sources and Image sources (originalPageIndex = -1).
     */
    suspend fun mergeAndReorderPages(
        context: Context,
        pageItems: List<PdfPageSourceItem>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        require(pageItems.isNotEmpty()) { "At least one page is required." }
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, sanitizeOutputFileName(outputFileName, "PDFCraft_Merged"))

        writeAtomically(outputFile) { tempOutput ->
            val pdfDocument = PdfDocument()
            // Cache file descriptors and renderers per source file to avoid reopening
            val rendererMap = mutableMapOf<Uri, Pair<ParcelFileDescriptor, PdfRenderer>>()
            var addedPages = 0

            try {
                pageItems.forEach { item ->
                    if (item.originalPageIndex == -1) {
                        // This item is an Image source!
                        try {
                            val localImgFile = getLocalImageFileFromUri(context, item.sourceUri)
                            val bitmap = decodeScaledOrientedBitmap(localImgFile, maxDimension = 2400)
                                ?: context.contentResolver.openInputStream(item.sourceUri)?.use { input ->
                                    android.graphics.BitmapFactory.decodeStream(input)
                                }

                            if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                                val finalBitmap = if (item.rotationDegrees % 360 != 0) {
                                    val matrix = Matrix().apply { postRotate(item.rotationDegrees.toFloat()) }
                                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                                } else {
                                    bitmap
                                }

                                try {
                                    if (finalBitmap.width > 0 && finalBitmap.height > 0) {
                                        addedPages++
                                        val pageInfo = PdfDocument.PageInfo.Builder(finalBitmap.width, finalBitmap.height, addedPages).create()
                                        val pdfPage = pdfDocument.startPage(pageInfo)
                                        pdfPage.canvas.drawColor(Color.WHITE)
                                        pdfPage.canvas.drawBitmap(finalBitmap, 0f, 0f, null)
                                        pdfDocument.finishPage(pdfPage)
                                    }
                                } finally {
                                    if (finalBitmap !== bitmap && !finalBitmap.isRecycled) finalBitmap.recycle()
                                    if (!bitmap.isRecycled) bitmap.recycle()
                                }
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to write image item to PDF page", e)
                        }
                    } else {
                        // This item is a PDF page source!
                        var pair = rendererMap[item.sourceUri]
                        if (pair == null) {
                            val localFile = getLocalFileFromUri(context, item.sourceUri)
                            val pfd = ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
                            try {
                                val renderer = PdfRenderer(pfd)
                                pair = Pair(pfd, renderer)
                                rendererMap[item.sourceUri] = pair
                            } catch (t: Throwable) {
                                try { pfd.close() } catch (_: Throwable) {}
                                throw t
                            }
                        }

                        val renderer = pair.second
                        if (item.originalPageIndex >= 0 && item.originalPageIndex < renderer.pageCount) {
                            val page = renderer.openPage(item.originalPageIndex)
                            val bitmap: Bitmap
                            try {
                                val rawW = page.width.coerceAtLeast(1)
                                val rawH = page.height.coerceAtLeast(1)
                                val maxDim = 2400
                                val scale = if (maxOf(rawW, rawH) > maxDim) {
                                    maxDim.toFloat() / maxOf(rawW, rawH).toFloat()
                                } else {
                                    1f
                                }
                                val pageWidth = (rawW * scale).toInt().coerceAtLeast(1)
                                val pageHeight = (rawH * scale).toInt().coerceAtLeast(1)
                                bitmap = Bitmap.createBitmap(pageWidth, pageHeight, Bitmap.Config.ARGB_8888)
                                try {
                                    val canvas = Canvas(bitmap)
                                    canvas.drawColor(Color.WHITE)
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                } catch (t: Throwable) {
                                    if (!bitmap.isRecycled) bitmap.recycle()
                                    throw t
                                }
                            } finally {
                                try { page.close() } catch (_: Throwable) {}
                            }

                            val finalBitmap = try {
                                if (item.rotationDegrees % 360 != 0) {
                                    val matrix = Matrix().apply { postRotate(item.rotationDegrees.toFloat()) }
                                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                                } else {
                                    bitmap
                                }
                            } catch (t: Throwable) {
                                if (!bitmap.isRecycled) bitmap.recycle()
                                throw t
                            }

                            try {
                                addedPages++
                                val pageInfo = PdfDocument.PageInfo.Builder(finalBitmap.width, finalBitmap.height, addedPages).create()
                                val pdfPage = pdfDocument.startPage(pageInfo)
                                pdfPage.canvas.drawBitmap(finalBitmap, 0f, 0f, null)
                                pdfDocument.finishPage(pdfPage)
                            } finally {
                                if (finalBitmap !== bitmap && !finalBitmap.isRecycled) finalBitmap.recycle()
                                if (!bitmap.isRecycled) bitmap.recycle()
                            }
                        }
                    }
                }

                require(addedPages > 0) { "No valid pages were exported." }
                FileOutputStream(tempOutput).use { out ->
                    pdfDocument.writeTo(out)
                }
            } finally {
                try { pdfDocument.close() } catch (_: Throwable) {}
                rendererMap.values.forEach { (pfd, renderer) ->
                    try { renderer.close() } catch (_: Throwable) {}
                    try { pfd.close() } catch (_: Throwable) {}
                }
            }
        }
    }

    /**
     * Splits a PDF file by selecting specific page indices (with optional per-page rotations).
     */
    suspend fun splitPdf(
        context: Context,
        sourceUri: Uri,
        selectedPageIndices: List<Int>,
        outputFileName: String,
        pageRotations: Map<Int, Int> = emptyMap()
    ): File = withContext(Dispatchers.IO) {
        require(selectedPageIndices.isNotEmpty()) { "Select at least one page to split." }
        val localFile = getLocalFileFromUri(context, sourceUri)
        val localUri = Uri.fromFile(localFile)
        val pageItems = selectedPageIndices.mapIndexed { index, pageIdx ->
            PdfPageSourceItem(
                id = "split_$index",
                sourceTitle = localFile.name,
                sourceUri = localUri,
                originalPageIndex = pageIdx,
                rotationDegrees = pageRotations[pageIdx] ?: 0
            )
        }
        mergeAndReorderPages(context, pageItems, outputFileName)
    }

    /**
     * Splits a PDF file into individual page PDF files (with optional per-page rotations).
     * Returns a list of generated individual page files.
     */
    suspend fun splitPdfToIndividualPages(
        context: Context,
        sourceUri: Uri,
        selectedPageIndices: List<Int>,
        baseOutputName: String,
        pageRotations: Map<Int, Int> = emptyMap()
    ): List<File> = withContext(Dispatchers.IO) {
        require(selectedPageIndices.isNotEmpty()) { "Select at least one page to split." }
        val localFile = getLocalFileFromUri(context, sourceUri)
        val localUri = Uri.fromFile(localFile)
        val generatedFiles = mutableListOf<File>()
        val baseWithoutPdf = baseOutputName.replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "")
        val cleanBaseName = sanitizeOutputFileName(baseWithoutPdf, "Split", "").ifBlank { "Split" }

        selectedPageIndices.forEach { pageIdx ->
            val pageItem = PdfPageSourceItem(
                id = "split_single_$pageIdx",
                sourceTitle = localFile.name,
                sourceUri = localUri,
                originalPageIndex = pageIdx,
                rotationDegrees = pageRotations[pageIdx] ?: 0
            )
            val outputFileName = "${cleanBaseName}_Page_${pageIdx + 1}.pdf"
            val file = mergeAndReorderPages(context, listOf(pageItem), outputFileName)
            generatedFiles.add(file)
        }

        generatedFiles
    }

    /**
     * Compresses a PDF file by re-sampling pages at a target DPI & embedding genuine JPEG streams via PDFBox.
     * Ensures output is never larger than the source PDF by falling back to a clean lossless copy if already compact.
     */
    suspend fun compressPdf(
        context: Context,
        sourceUri: Uri,
        preset: CompressionPreset,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val localFile = getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, sanitizeOutputFileName(outputFileName, "PDFCraft_Compressed"))
        val tempCandidate = File.createTempFile(".tmp_compress_", ".pdf", outputDir)

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var useCompressed = false
        try {
            pfd = ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            require(renderer.pageCount > 0) { "PDF has no pages to compress." }

            val scaleFactor = (preset.targetDpi.toFloat() / 72f).coerceIn(0.6f, 3.0f)
            val maxDim = 2400

            com.tom_roush.pdfbox.pdmodel.PDDocument().use { pdDoc ->
                for (i in 0 until renderer.pageCount) {
                    val page = renderer.openPage(i)
                    val pageW: Int
                    val pageH: Int
                    val bitmap: Bitmap
                    try {
                        pageW = page.width.coerceAtLeast(1)
                        pageH = page.height.coerceAtLeast(1)
                        var targetW = (pageW * scaleFactor).toInt().coerceAtLeast(100)
                        var targetH = (pageH * scaleFactor).toInt().coerceAtLeast(100)
                        if (targetW > maxDim || targetH > maxDim) {
                            val clampScale = maxDim.toFloat() / maxOf(targetW, targetH)
                            targetW = (targetW * clampScale).toInt().coerceAtLeast(100)
                            targetH = (targetH * clampScale).toInt().coerceAtLeast(100)
                        }

                        // PdfRenderer.Page.render strictly requires ARGB_8888 on Android devices
                        bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        try {
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        } catch (t: Throwable) {
                            if (!bitmap.isRecycled) bitmap.recycle()
                            throw t
                        }
                    } finally {
                        try { page.close() } catch (_: Throwable) {}
                    }

                    val compressedBytes = try {
                        val compressedStream = java.io.ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.JPEG, preset.jpegQuality.coerceIn(20, 95), compressedStream)
                        compressedStream.toByteArray()
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }

                    val pdImage = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory.createFromByteArray(pdDoc, compressedBytes)
                    val pdPage = com.tom_roush.pdfbox.pdmodel.PDPage(
                        com.tom_roush.pdfbox.pdmodel.common.PDRectangle(pageW.toFloat(), pageH.toFloat())
                    )
                    pdDoc.addPage(pdPage)
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                        pdDoc,
                        pdPage,
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.OVERWRITE,
                        true,
                        true
                    ).use { content ->
                        content.drawImage(pdImage, 0f, 0f, pageW.toFloat(), pageH.toFloat())
                    }
                }
                pdDoc.save(tempCandidate)
            }

            useCompressed = tempCandidate.exists() && tempCandidate.length() > 0 && tempCandidate.length() < localFile.length()
        } catch (t: Throwable) {
            try { tempCandidate.delete() } catch (_: Throwable) {}
            throw t
        } finally {
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
        }

        try {
            if (useCompressed) {
                if (!tempCandidate.renameTo(outputFile)) {
                    tempCandidate.copyTo(outputFile, overwrite = true)
                    tempCandidate.delete()
                }
            } else {
                tempCandidate.delete()
                // Already compact (e.g. text-only vector PDF) — preserve lossless original without truncating in-place
                if (localFile.canonicalFile != outputFile.canonicalFile) {
                    writeAtomically(outputFile) { tmp ->
                        localFile.copyTo(tmp, overwrite = true)
                    }
                }
            }
        } catch (t: Throwable) {
            try { tempCandidate.delete() } catch (_: Throwable) {}
            throw t
        }

        outputFile
    }

    /**
     * Extracts images from specified pages of a PDF and saves them as PNG/JPG files.
     */
    suspend fun extractImages(
        context: Context,
        sourceUri: Uri,
        selectedPageIndices: List<Int>,
        format: String = "PNG" // PNG or JPEG
    ): List<File> = withContext(Dispatchers.IO) {
        val localFile = getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "extracted_images").apply { mkdirs() }
        val extractedFiles = mutableListOf<File>()

        val ext = if (format.equals("JPEG", ignoreCase = true)) "jpg" else "png"
        val mimeType = if (ext == "jpg") "image/jpeg" else "image/png"
        val compressFormat = if (format.equals("JPEG", ignoreCase = true)) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
        val safeBaseName = sanitizeOutputFileName(localFile.nameWithoutExtension, "Page", "")

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)

            selectedPageIndices.forEach { pageIdx ->
                if (pageIdx in 0 until renderer.pageCount) {
                    val page = renderer.openPage(pageIdx)
                    val bitmap: Bitmap
                    try {
                        val rawW = page.width.coerceAtLeast(1)
                        val rawH = page.height.coerceAtLeast(1)
                        val maxSide = 3200f
                        val scale = minOf(2f, maxSide / maxOf(rawW, rawH).toFloat())
                        val width = (rawW * scale).toInt().coerceIn(100, 3200)
                        val height = (rawH * scale).toInt().coerceIn(100, 3200)
                        bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        try {
                            val canvas = Canvas(bitmap)
                            canvas.drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        } catch (t: Throwable) {
                            if (!bitmap.isRecycled) bitmap.recycle()
                            throw t
                        }
                    } finally {
                        try { page.close() } catch (_: Throwable) {}
                    }

                    try {
                        val imageFileName = "${safeBaseName}_page_${pageIdx + 1}_${System.currentTimeMillis()}.$ext"
                        val imageFile = File(outputDir, imageFileName)
                        FileOutputStream(imageFile).use { out ->
                            bitmap.compress(compressFormat, 95, out)
                        }
                        extractedFiles.add(imageFile)

                        // Save copy to public Pictures/PDFCraft via Scoped Storage MediaStore on API 29+
                        try {
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                val values = android.content.ContentValues().apply {
                                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, imageFileName)
                                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, mimeType)
                                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "${android.os.Environment.DIRECTORY_PICTURES}/PDFCraft")
                                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                                }
                                val resolver = context.contentResolver
                                val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                if (uri != null) {
                                    try {
                                        val outStream = resolver.openOutputStream(uri)
                                            ?: throw java.io.IOException("Unable to open MediaStore output stream")
                                        outStream.use { out ->
                                            bitmap.compress(compressFormat, 95, out)
                                        }
                                        values.clear()
                                        values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                                        resolver.update(uri, values, null, null)
                                    } catch (writeErr: Exception) {
                                        try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                                        throw writeErr
                                    }
                                }
                            } else {
                                @Suppress("DEPRECATION")
                                val galleryDir = File(
                                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES),
                                    "PDFCraft"
                                ).apply { mkdirs() }
                                val galleryFile = File(galleryDir, imageFileName)
                                FileOutputStream(galleryFile).use { out ->
                                    bitmap.compress(compressFormat, 95, out)
                                }
                                android.media.MediaScannerConnection.scanFile(
                                    context,
                                    arrayOf(galleryFile.absolutePath),
                                    arrayOf(mimeType),
                                    null
                                )
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error saving image to Gallery folder", e)
                        }
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
            }
        } finally {
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
        }

        extractedFiles
    }

    /**
     * Helper to format bytes to human readable string.
     */
    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.2f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.1f KB", kb)
            else -> "$bytes B"
        }
    }

    /**
     * Data class for PDF text search results.
     */
    data class PdfSearchResult(
        val pageIndex: Int,
        val pageNumber: Int,
        val matchCount: Int,
        val snippet: String
    )

    /**
     * Performs text search across non-scanned PDF pages using PDFBox PDFTextStripper.
     */
    suspend fun searchTextInPdf(file: File, query: String): List<PdfSearchResult> = withContext(Dispatchers.IO) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty() || !file.exists()) return@withContext emptyList()
        val results = mutableListOf<PdfSearchResult>()
        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { pdDocument ->
                val stripper = com.tom_roush.pdfbox.text.PDFTextStripper()
                for (i in 0 until pdDocument.numberOfPages) {
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    val text = stripper.getText(pdDocument) ?: ""
                    val firstMatchIdx = text.indexOf(trimmedQuery, startIndex = 0, ignoreCase = true)
                    if (firstMatchIdx >= 0) {
                        var count = 0
                        var idx = firstMatchIdx
                        while (idx >= 0 && idx < text.length) {
                            count++
                            val nextStart = idx + trimmedQuery.length.coerceAtLeast(1)
                            if (nextStart >= text.length) break
                            idx = text.indexOf(trimmedQuery, startIndex = nextStart, ignoreCase = true)
                        }

                        val start = (firstMatchIdx - 30).coerceIn(0, text.length)
                        val end = (firstMatchIdx + trimmedQuery.length + 30).coerceIn(start, text.length)
                        val snippet = "..." + text.substring(start, end).replace("\r", " ").replace("\n", " ").trim() + "..."

                        results.add(PdfSearchResult(pageIndex = i, pageNumber = i + 1, matchCount = count, snippet = snippet))
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error performing text search in PDF", e)
        }
        return@withContext results
    }

    /**
     * Saves an image file to the device's public Gallery (Pictures/PDFCraft) via MediaStore API.
     */
    suspend fun saveImageToGallery(context: Context, imageFile: File): Uri? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val contentValues = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, imageFile.name)
                put(
                    android.provider.MediaStore.MediaColumns.MIME_TYPE,
                    if (imageFile.extension.equals("png", true)) "image/png" else "image/jpeg"
                )
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    put(
                        android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_PICTURES + "/PDFCraft"
                    )
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val collection = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                android.provider.MediaStore.Images.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val uri = resolver.insert(collection, contentValues)
            if (uri != null) {
                try {
                    val output = resolver.openOutputStream(uri)
                        ?: throw java.io.IOException("Unable to open gallery output stream")
                    output.use { out ->
                        imageFile.inputStream().use { input ->
                            input.copyTo(out)
                        }
                    }
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        contentValues.clear()
                        contentValues.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(uri, contentValues, null, null)
                    }
                    return@withContext uri
                } catch (writeErr: Exception) {
                    try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                    throw writeErr
                }
            }
            null
        } catch (e: Exception) {
            Log.e(TAG, "Error saving image to gallery", e)
            null
        }
    }

    /**
     * Saves a generated PDF file to the device's public Downloads folder (Downloads/PDFCraft)
     * so users can immediately access their files in the system Files / Downloads app.
     */
    suspend fun savePdfToDownloads(context: Context, pdfFile: File): Uri? = withContext(Dispatchers.IO) {
        if (!pdfFile.exists()) return@withContext null
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val displayName = sanitizeOutputFileName(pdfFile.name, "PDFCraft_Document")
                val contentValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                    put(
                        android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/PDFCraft"
                    )
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val collection = android.provider.MediaStore.Downloads.getContentUri(
                    android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
                val uri = resolver.insert(collection, contentValues)
                if (uri != null) {
                    try {
                        val output = resolver.openOutputStream(uri)
                            ?: throw java.io.IOException("Unable to open Downloads output stream")
                        output.use { out ->
                            pdfFile.inputStream().use { input ->
                                input.copyTo(out)
                            }
                        }
                        contentValues.clear()
                        contentValues.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(uri, contentValues, null, null)
                        return@withContext uri
                    } catch (writeErr: Exception) {
                        try { resolver.delete(uri, null, null) } catch (_: Exception) {}
                        throw writeErr
                    }
                }
            } else {
                val downloadsDir = File(
                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                    "PDFCraft"
                ).apply { mkdirs() }
                val destFile = File(downloadsDir, sanitizeOutputFileName(pdfFile.name, "PDFCraft_Document"))
                pdfFile.copyTo(destFile, overwrite = true)
                return@withContext Uri.fromFile(destFile)
            }
            null
        } catch (e: Exception) {
            Log.e(TAG, "Error saving PDF to public Downloads", e)
            null
        }
    }

    /**
     * Extracts document metadata (Title, Author, Subject, Keywords, Creator, Producer, Page Count, Dates)
     * using PDFBox with fallback to android.graphics.pdf.PdfRenderer.
     */
    suspend fun extractMetadata(file: File): PdfMetadata = withContext(Dispatchers.IO) {
        if (!file.exists()) {
            return@withContext PdfMetadata(
                fileName = file.name,
                filePath = file.absolutePath,
                fileSizeFormatted = "0 B",
                fileSizeBytes = 0L,
                title = null,
                author = null,
                subject = null,
                keywords = null,
                creator = null,
                producer = null,
                pageCount = 0,
                creationDateFormatted = null,
                modDateFormatted = null,
                isEncrypted = false
            )
        }

        val fileSize = file.length()
        val formattedSize = formatFileSize(fileSize)
        val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())

        var docTitle: String? = null
        var docAuthor: String? = null
        var docSubject: String? = null
        var docKeywords: String? = null
        var docCreator: String? = null
        var docProducer: String? = null
        var pageCount = 0
        var creationDateStr: String? = null
        var modDateStr: String? = null
        var encrypted = false
        var pdfVersionStr: String? = null
        var pageSizeFormatStr: String? = null
        var pageDimensionsStr: String? = null
        var canPrintPerm = true
        var canCopyPerm = true
        var canModifyPerm = true

        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { doc ->
                encrypted = doc.isEncrypted
                pageCount = doc.numberOfPages
                pdfVersionStr = doc.version.toString()

                val ap = doc.currentAccessPermission
                if (ap != null) {
                    canPrintPerm = ap.canPrint()
                    canCopyPerm = ap.canExtractContent()
                    canModifyPerm = ap.canModify()
                }

                if (pageCount > 0) {
                    try {
                        val firstPage = doc.getPage(0)
                        val box = firstPage.cropBox ?: firstPage.mediaBox
                        if (box != null) {
                            val pageRot = ((firstPage.rotation % 360) + 360) % 360
                            val w = (if (pageRot == 90 || pageRot == 270) box.height else box.width).toInt()
                            val h = (if (pageRot == 90 || pageRot == 270) box.width else box.height).toInt()
                            pageDimensionsStr = "$w × $h pt"
                            pageSizeFormatStr = when {
                                (w in 590..600 && h in 838..848) || (h in 590..600 && w in 838..848) -> "A4 (${if (w > h) "Landscape" else "Portrait"})"
                                (w in 608..616 && h in 788..796) || (h in 608..616 && w in 788..796) -> "US Letter (${if (w > h) "Landscape" else "Portrait"})"
                                (w in 608..616 && h in 1004..1012) || (h in 608..616 && w in 1004..1012) -> "US Legal"
                                else -> "Custom ($w × $h pt)"
                            }
                        }
                    } catch (_: Exception) {}
                }

                val info = doc.documentInformation
                if (info != null) {
                    docTitle = info.title?.takeIf { it.isNotBlank() }
                    docAuthor = info.author?.takeIf { it.isNotBlank() }
                    docSubject = info.subject?.takeIf { it.isNotBlank() }
                    docKeywords = info.keywords?.takeIf { it.isNotBlank() }
                    docCreator = info.creator?.takeIf { it.isNotBlank() }
                    docProducer = info.producer?.takeIf { it.isNotBlank() }

                    info.creationDate?.let { cal ->
                        creationDateStr = dateFormat.format(cal.time)
                    }
                    info.modificationDate?.let { cal ->
                        modDateStr = dateFormat.format(cal.time)
                    }
                }
            }
        } catch (_: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) {
            encrypted = true
            canPrintPerm = false
            canCopyPerm = false
            canModifyPerm = false
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting PDFBox metadata: ${e.localizedMessage}")
            var fallbackPfd: ParcelFileDescriptor? = null
            var fallbackRenderer: PdfRenderer? = null
            try {
                fallbackPfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                fallbackRenderer = PdfRenderer(fallbackPfd)
                pageCount = fallbackRenderer.pageCount
                if (pageCount > 0) {
                    val p = fallbackRenderer.openPage(0)
                    try {
                        pageDimensionsStr = "${p.width} × ${p.height} pt"
                    } finally {
                        p.close()
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Fallback PdfRenderer error: ${t.localizedMessage}")
            } finally {
                try { fallbackRenderer?.close() } catch (_: Throwable) {}
                try { fallbackPfd?.close() } catch (_: Throwable) {}
            }
        }

        if (modDateStr == null && file.lastModified() > 0) {
            modDateStr = dateFormat.format(Date(file.lastModified()))
        }

        PdfMetadata(
            fileName = file.name,
            filePath = file.absolutePath,
            fileSizeFormatted = formattedSize,
            fileSizeBytes = fileSize,
            title = docTitle,
            author = docAuthor,
            subject = docSubject,
            keywords = docKeywords,
            creator = docCreator,
            producer = docProducer,
            pageCount = pageCount,
            creationDateFormatted = creationDateStr,
            modDateFormatted = modDateStr,
            isEncrypted = encrypted,
            pdfVersion = pdfVersionStr ?: "1.7",
            pageSizeFormat = pageSizeFormatStr,
            pageDimensions = pageDimensionsStr,
            canPrint = canPrintPerm,
            canCopyContent = canCopyPerm,
            canModify = canModifyPerm
        )
    }

    /**
     * Renders page 0 of a PDF file into a crisp thumbnail Bitmap with memory caching.
     */
    suspend fun generateFirstPageThumbnail(file: File, widthPx: Int = 220): Bitmap? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext null

        val safeWidthPx = widthPx.coerceIn(40, 800)
        val cacheKey = "${file.absolutePath}_${file.lastModified()}_$safeWidthPx"
        thumbnailCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount > 0) {
                page = renderer.openPage(0)
                val pw = page.width.coerceAtLeast(1)
                val ph = page.height.coerceAtLeast(1)
                val maxSidePx = 500
                val scale = minOf(
                    safeWidthPx.toFloat() / pw.toFloat(),
                    maxSidePx.toFloat() / maxOf(pw, ph).toFloat()
                )
                val targetWidth = (pw * scale).toInt().coerceIn(40, maxSidePx)
                val targetHeight = (ph * scale).toInt().coerceIn(40, maxSidePx)

                val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                } catch (t: Throwable) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    throw t
                }

                thumbnailCache.put(cacheKey, bitmap)
                return@withContext bitmap
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error generating page 1 thumbnail for ${file.name}: ${t.localizedMessage}")
        } finally {
            try { page?.close() } catch (_: Throwable) {}
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
        }
        return@withContext null
    }

    /**
     * Encrypts and password-protects a PDF file with 128-bit AES encryption.
     */
    suspend fun encryptPdf(
        context: Context,
        sourceUri: Uri,
        userPassword: String,
        ownerPassword: String,
        outputFileName: String
    ): File = PdfSecurityService.encryptPdf(context, sourceUri, userPassword, ownerPassword, outputFileName)

    enum class PdfLockStatus {
        UNLOCKED,
        RESTRICTED_OWNER_ONLY,
        PASSWORD_REQUIRED
    }

    data class PdfLockInspection(
        val lockStatus: PdfLockStatus,
        val pageCount: Int
    )

    class InvalidPdfPasswordException(message: String) : Exception(message)

    /**
     * Inspects whether a PDF requires an open password, has owner permission restrictions only,
     * or is unencrypted, without crashing on encrypted files.
     */
    suspend fun inspectPdfLock(file: File): PdfLockInspection = PdfSecurityService.inspectPdfLock(file)

    /**
     * Decrypts a password-protected or permission-restricted PDF and strips all security
     * protections so the resulting PDF opens freely on any reader.
     */
    suspend fun decryptPdf(
        context: Context,
        sourceUri: Uri,
        password: String,
        outputFileName: String
    ): File = PdfSecurityService.decryptPdf(context, sourceUri, password, outputFileName)
    /**
     * Watermarks all pages of a PDF with text.
     */
    suspend fun watermarkPdf(
        context: Context,
        sourceUri: Uri,
        watermarkText: String,
        outputFileName: String
    ): File = watermarkPdf(
        context = context,
        sourceUri = sourceUri,
        options = WatermarkOptions(text = watermarkText),
        outputFileName = outputFileName
    )

    suspend fun watermarkPdf(
        context: Context,
        sourceUri: Uri,
        options: WatermarkOptions,
        outputFileName: String
    ): File = PdfWatermarkService.watermarkPdf(context, sourceUri, options, outputFileName)

    suspend fun generateWatermarkedPreview(
        context: Context,
        sourceUri: Uri,
        options: WatermarkOptions,
        widthPx: Int = 400
    ): Bitmap? = PdfWatermarkService.generateWatermarkedPreview(context, sourceUri, options, widthPx)

    /**
     * Extracts the embedded PDF Table of Contents / Outline bookmarks with O(1) page index lookup.
     */
    suspend fun extractDocumentOutline(file: File): List<PdfOutlineEntry> =
        PdfMetadataService.extractDocumentOutline(file)

    /**
     * Applies vector freehand ink, highlighter, arrow, box, and ellipse markups onto PDF pages.
     */
    suspend fun applyMarkups(
        context: Context,
        sourceUri: Uri,
        strokes: List<MarkupStroke>,
        outputFileName: String
    ): File = PdfMarkupService.applyMarkups(context, sourceUri, strokes, outputFileName)

    /**
     * Adds a handwritten drawn signature and/or digital signature stamp to any page at visual coordinates.
     */
    suspend fun signPdf(
        context: Context,
        sourceUri: Uri,
        signerName: String,
        reason: String,
        outputFileName: String
    ): File = signPdf(
        context = context,
        sourceUri = sourceUri,
        options = SignOptions(
            signerName = signerName,
            reason = reason
        ),
        outputFileName = outputFileName
    )

    private fun fitTextToWidth(
        text: String,
        font: com.tom_roush.pdfbox.pdmodel.font.PDFont,
        fontSize: Float,
        maxWidthPt: Float
    ): String {
        if (text.isEmpty() || maxWidthPt <= 0f) return ""
        fun widthOf(s: String): Float = try {
            (font.getStringWidth(s) / 1000f) * fontSize
        } catch (_: Exception) {
            s.length * fontSize * 0.55f
        }
        if (widthOf(text) <= maxWidthPt) return text
        val ellipsis = "..."
        var end = text.length
        while (end > 1 && widthOf(text.substring(0, end) + ellipsis) > maxWidthPt) {
            end--
        }
        return text.substring(0, end.coerceAtLeast(1)) + ellipsis
    }

    suspend fun signPdf(
        context: Context,
        sourceUri: Uri,
        options: SignOptions,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val localFile = getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, sanitizeOutputFileName(outputFileName, "PDFCraft_Signed"))

        writeAtomically(outputFile) { tempOutput ->
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(localFile).use { doc ->
                require(doc.numberOfPages > 0) { "PDF has no pages to sign." }
                val targetIdx = if (options.pageIndex in 0 until doc.numberOfPages) {
                    options.pageIndex
                } else {
                    doc.numberOfPages - 1
                }
                val targetPage = doc.getPage(targetIdx)
                val (visualW, visualH, visualMatrix) = computeVisualPageTransform(targetPage)

                val fontBold = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD
                val fontRegular = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA
                val sigBitmap = options.signatureBitmap
                val targetWidth = (visualW * options.widthFraction.coerceIn(0.15f, 0.65f)).coerceAtLeast(90f)

                val normX = if (options.normalizedCenterX.isFinite()) options.normalizedCenterX else 0.72f
                val normY = if (options.normalizedCenterY.isFinite()) options.normalizedCenterY else 0.84f
                val centerX = visualW * normX.coerceIn(0.08f, 0.92f)
                val centerYFromBottom = visualH * (1f - normY.coerceIn(0.08f, 0.92f))

                com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                    doc,
                    targetPage,
                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { contentStream ->
                    contentStream.saveGraphicsState()
                    contentStream.transform(visualMatrix)

                    if (sigBitmap != null && !sigBitmap.isRecycled && sigBitmap.width > 0 && sigBitmap.height > 0) {
                        val pdSigImage = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, sigBitmap)
                        val aspect = sigBitmap.height.toFloat() / sigBitmap.width.toFloat()
                        val imgW = targetWidth
                        val imgH = (imgW * aspect).coerceIn(28f, visualH * 0.35f)
                        val showCaption = options.includeSignerStamp && (options.signerName.isNotBlank() || options.includeDate || options.reason.isNotBlank())
                        val captionH = if (showCaption) 22f else 0f
                        val totalH = imgH + captionH

                        val drawLeft = (centerX - imgW / 2f).coerceIn(8f, (visualW - imgW - 8f).coerceAtLeast(8f))
                        val drawBottom = (centerYFromBottom - totalH / 2f).coerceIn(8f, (visualH - totalH - 8f).coerceAtLeast(8f))

                        contentStream.drawImage(pdSigImage, drawLeft, drawBottom + captionH, imgW, imgH)

                        if (showCaption) {
                            contentStream.setStrokingColor(16f / 255f, 185f / 255f, 129f / 255f)
                            contentStream.setLineWidth(0.75f)
                            contentStream.moveTo(drawLeft, drawBottom + captionH - 2f)
                            contentStream.lineTo(drawLeft + imgW, drawBottom + captionH - 2f)
                            contentStream.stroke()

                            val signerPart = options.signerName.takeIf { it.isNotBlank() }?.let {
                                toWinAnsiSafeText(it, fontBold)
                            } ?: ""
                            val datePart = if (options.includeDate) {
                                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            } else ""
                            val lineOneRaw = listOf(signerPart, datePart).filter { it.isNotBlank() }.joinToString(" • ")
                            val lineOne = fitTextToWidth(lineOneRaw, fontBold, 7.5f, imgW)

                            if (lineOne.isNotBlank()) {
                                contentStream.beginText()
                                contentStream.setFont(fontBold, 7.5f)
                                contentStream.setNonStrokingColor(15f / 255f, 23f / 255f, 42f / 255f)
                                contentStream.newLineAtOffset(drawLeft, drawBottom + captionH - 11f)
                                contentStream.showText(lineOne)
                                contentStream.endText()
                            }
                            val reasonRaw = options.reason.takeIf { it.isNotBlank() }?.let {
                                toWinAnsiSafeText(it, fontRegular)
                            } ?: ""
                            val reasonPart = fitTextToWidth(reasonRaw, fontRegular, 7f, imgW)
                            if (reasonPart.isNotBlank()) {
                                contentStream.beginText()
                                contentStream.setFont(fontRegular, 7f)
                                contentStream.setNonStrokingColor(71f / 255f, 85f / 255f, 105f / 255f)
                                contentStream.newLineAtOffset(drawLeft, drawBottom + 1f)
                                contentStream.showText(reasonPart)
                                contentStream.endText()
                            }
                        }
                    } else {
                        val boxW = maxOf(targetWidth, 185f).coerceAtMost((visualW - 16f).coerceAtLeast(185f))
                        val boxH = 56f
                        val boxX = (centerX - boxW / 2f).coerceIn(8f, (visualW - boxW - 8f).coerceAtLeast(8f))
                        val boxY = (centerYFromBottom - boxH / 2f).coerceIn(8f, (visualH - boxH - 8f).coerceAtLeast(8f))
                        val maxStampTextW = (boxW - 18f).coerceAtLeast(60f)

                        val safeSigner = fitTextToWidth(
                            "Signed by: " + toWinAnsiSafeText(options.signerName.ifBlank { "Authorized Signer" }, fontBold),
                            fontBold,
                            9.2f,
                            maxStampTextW
                        )
                        val safeReason = fitTextToWidth(
                            "Reason: " + toWinAnsiSafeText(options.reason.ifBlank { "Approved" }, fontRegular),
                            fontRegular,
                            8.2f,
                            maxStampTextW
                        )
                        val dateLine = fitTextToWidth(
                            toWinAnsiSafeText(
                                "Date: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}",
                                fontRegular
                            ),
                            fontRegular,
                            8.2f,
                            maxStampTextW
                        )

                        contentStream.setNonStrokingColor(246f / 255f, 252f / 255f, 249f / 255f)
                        contentStream.addRect(boxX, boxY, boxW, boxH)
                        contentStream.fill()

                        contentStream.setNonStrokingColor(16f / 255f, 185f / 255f, 129f / 255f)
                        contentStream.addRect(boxX, boxY, 4f, boxH)
                        contentStream.fill()

                        contentStream.setStrokingColor(16f / 255f, 185f / 255f, 129f / 255f)
                        contentStream.setLineWidth(0.8f)
                        contentStream.addRect(boxX, boxY, boxW, boxH)
                        contentStream.stroke()

                        contentStream.beginText()
                        contentStream.setFont(fontBold, 9.2f)
                        contentStream.setNonStrokingColor(15f / 255f, 23f / 255f, 42f / 255f)
                        contentStream.newLineAtOffset(boxX + 10f, boxY + 40f)
                        contentStream.showText(safeSigner)
                        contentStream.setFont(fontRegular, 8.2f)
                        contentStream.setNonStrokingColor(51f / 255f, 65f / 255f, 85f / 255f)
                        contentStream.newLineAtOffset(0f, -13f)
                        contentStream.showText(safeReason)
                        if (options.includeDate) {
                            contentStream.newLineAtOffset(0f, -12f)
                            contentStream.showText(dateLine)
                        }
                        contentStream.endText()
                    }

                    contentStream.restoreGraphicsState()
                }

                doc.save(tempOutput)
            }
        }
    }

    /**
     * Converts any input file (PDF, Images like JPG/PNG/WEBP/BMP/GIF/HEIC, or Text/Document files) into a standard PDF file.
     */
    suspend fun convertAnyFileToPdf(context: Context, sourceUri: Uri): File = withContext(Dispatchers.IO) {
        val mimeType = context.contentResolver.getType(sourceUri) ?: ""
        val localFile = getLocalFileFromUri(context, sourceUri)

        if (mimeType.contains("pdf", ignoreCase = true) || localFile.name.lowercase().endsWith(".pdf")) {
            return@withContext localFile
        }

        val outputDir = File(context.cacheDir, "converted_pdfs").apply { mkdirs() }
        val outputFile = File(outputDir, sanitizeOutputFileName("Converted_${localFile.nameWithoutExtension}_${System.currentTimeMillis()}", "Converted"))

        writeAtomically(outputFile) { tempOutput ->
            val pdfDocument = android.graphics.pdf.PdfDocument()
            try {
                val isImage = mimeType.startsWith("image/", ignoreCase = true) ||
                    localFile.name.lowercase().matches(Regex(".*\\.(jpg|jpeg|png|webp|bmp|gif|heic|heif)$"))

                if (isImage) {
                    var bitmap = decodeScaledOrientedBitmap(localFile, maxDimension = 2400)
                    if (bitmap == null) {
                        context.contentResolver.openInputStream(sourceUri)?.use { input ->
                            bitmap = android.graphics.BitmapFactory.decodeStream(input)
                        }
                    }

                    val bmp = bitmap ?: throw java.io.IOException("Unable to decode image file: ${localFile.name}")
                    if (bmp.width <= 0 || bmp.height <= 0) {
                        try { bmp.recycle() } catch (_: Exception) {}
                        throw java.io.IOException("Invalid image dimensions for: ${localFile.name}")
                    }
                    try {
                        val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(bmp.width, bmp.height, 1).create()
                        val page = pdfDocument.startPage(pageInfo)
                        page.canvas.drawColor(Color.WHITE)
                        page.canvas.drawBitmap(bmp, 0f, 0f, null)
                        pdfDocument.finishPage(page)
                    } finally {
                        try { bmp.recycle() } catch (_: Exception) {}
                    }
                } else {
                    val maxTextBytes = 2 * 1024 * 1024
                    val bytes = localFile.inputStream().use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (total < maxTextBytes) {
                            val read = input.read(buf, 0, minOf(buf.size, maxTextBytes - total))
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            total += read
                        }
                        out.toByteArray()
                    }
                    val probeLen = minOf(bytes.size, 4096)
                    var hasNulByte = false
                    for (i in 0 until probeLen) {
                        if (bytes[i].toInt() == 0) {
                            hasNulByte = true
                            break
                        }
                    }
                    if (hasNulByte) {
                        throw IllegalArgumentException("Unsupported binary file format: ${localFile.name}")
                    }

                    val text = bytes.toString(Charsets.UTF_8)
                    val paint = android.text.TextPaint().apply {
                        textSize = 13f
                        color = android.graphics.Color.BLACK
                        isAntiAlias = true
                    }
                    val pageWidth = 595
                    val pageHeight = 842
                    val margin = 40f
                    val maxTextWidth = pageWidth - 2 * margin

                    // Word wrap text lines
                    val wrappedLines = mutableListOf<String>()
                    val rawLines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
                    for (rawLine in rawLines) {
                        if (rawLine.isEmpty()) {
                            wrappedLines.add("")
                            continue
                        }
                        var currentLine = StringBuilder()
                        val words = rawLine.split(Regex("\\s+"))
                        for (word in words) {
                            val testString = if (currentLine.isEmpty()) word else "$currentLine $word"
                            if (paint.measureText(testString) <= maxTextWidth) {
                                if (currentLine.isNotEmpty()) currentLine.append(" ")
                                currentLine.append(word)
                            } else {
                                if (currentLine.isNotEmpty()) {
                                    wrappedLines.add(currentLine.toString())
                                    currentLine = StringBuilder(word)
                                } else {
                                    wrappedLines.add(word)
                                }
                            }
                        }
                        if (currentLine.isNotEmpty()) {
                            wrappedLines.add(currentLine.toString())
                        }
                    }

                    var pageNum = 1
                    val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
                    var page = pdfDocument.startPage(pageInfo)
                    var canvas = page.canvas
                    canvas.drawColor(Color.WHITE)

                    var y = 50f
                    val lineHeight = 18f

                    for (line in wrappedLines) {
                        if (y > pageHeight - margin) {
                            pdfDocument.finishPage(page)
                            pageNum++
                            val nextPageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
                            page = pdfDocument.startPage(nextPageInfo)
                            canvas = page.canvas
                            canvas.drawColor(Color.WHITE)
                            y = 50f
                        }
                        canvas.drawText(line, margin, y, paint)
                        y += lineHeight
                    }
                    pdfDocument.finishPage(page)
                }

                FileOutputStream(tempOutput).use { fos ->
                    pdfDocument.writeTo(fos)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to convert file to PDF: ${e.localizedMessage}", e)
                throw e
            } finally {
                pdfDocument.close()
            }
        }
    }

    suspend fun readPdfMetadata(
        context: Context,
        sourceUri: Uri
    ): PdfMetadata = PdfMetadataService.readPdfMetadata(context, sourceUri)

    suspend fun updatePdfMetadata(
        context: Context,
        sourceUri: Uri,
        metadata: PdfMetadata,
        outputFileName: String
    ): File = PdfMetadataService.updatePdfMetadata(context, sourceUri, metadata, outputFileName)

    suspend fun rotatePdfPages(
        context: Context,
        sourceUri: Uri,
        pageRotations: Map<Int, Int>,
        outputName: String = "PDFCraft_Rotated.pdf",
        deletedPages: Set<Int> = emptySet()
    ): File = withContext(Dispatchers.IO) {
        val file = getLocalFileFromUri(context, sourceUri)
        applyPageRotationsAndDeletions(
            context = context,
            sourceFile = file,
            pageRotations = pageRotations,
            deletedPages = deletedPages,
            outputName = outputName
        )
    }

    /**
     * Applies per-page rotations and removes any deleted pages from a PDF document losslessly via PDFBox.
     */
    suspend fun applyPageRotationsAndDeletions(
        context: Context,
        sourceFile: File,
        pageRotations: Map<Int, Int>,
        deletedPages: Set<Int>,
        outputName: String = "Modified_${sourceFile.name}"
    ): File = withContext(Dispatchers.IO) {
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, sanitizeOutputFileName(outputName, "PDFCraft_Modified"))

        writeAtomically(outputFile) { tempOutput ->
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(sourceFile).use { doc ->
                val pageCount = doc.numberOfPages
                for (i in 0 until pageCount) {
                    val additionalDegrees = pageRotations[i] ?: 0
                    val snapped = ((additionalDegrees / 90) * 90) % 360
                    if (snapped != 0) {
                        val page = doc.getPage(i)
                        val newRotation = (((page.rotation + snapped) % 360) + 360) % 360
                        page.rotation = newRotation
                    }
                }
                if (deletedPages.isNotEmpty()) {
                    val sortedToDelete = deletedPages.filter { it in 0 until pageCount }.sortedDescending()
                    for (delIdx in sortedToDelete) {
                        if (doc.numberOfPages > 1) {
                            doc.removePage(delIdx)
                        }
                    }
                }
                doc.save(tempOutput)
            }
        }
    }

    /**
     * Converts a list of image Uris into a multi-page PDF document with default Auto-Fit sizing.
     */
    suspend fun convertImagesToPdf(
        context: Context,
        imageUris: List<Uri>,
        outputName: String = "PDFCraft_Images.pdf"
    ): File = convertImagesToPdf(
        context = context,
        items = imageUris.map { ScannedImageItem(uri = it) },
        options = ImageToPdfOptions(),
        outputName = outputName
    )

    /**
     * Applies optional rotation and scan enhancement filter (Doc Boost, Grayscale, High-Contrast B&W)
     * to a source Bitmap, returning a newly allocated processed Bitmap.
     */
    fun applyScanFilterAndRotation(
        source: Bitmap,
        rotationDegrees: Int,
        filter: ScanFilter
    ): Bitmap = PdfScanService.applyScanFilterAndRotation(source, rotationDegrees, filter)

    fun buildScanColorMatrix(filter: ScanFilter): android.graphics.ColorMatrix? =
        PdfScanService.buildScanColorMatrix(filter)

    /**
     * Converts scanned/selected images with optional rotation, scan filter, paper size (Auto/A4/Letter),
     * orientation, and page margins into a clean multi-page PDF.
     */
    suspend fun convertImagesToPdf(
        context: Context,
        items: List<ScannedImageItem>,
        options: ImageToPdfOptions,
        outputName: String = "PDFCraft_Images.pdf"
    ): File = PdfScanService.convertImagesToPdf(context, items, options, outputName)

    /**
     * Decodes a local image file safely within maxDimension and applies EXIF orientation to prevent OOM and rotated photos.
     */
    internal fun decodeScaledOrientedBitmap(
        file: File,
        maxDimension: Int,
        preserveAlpha: Boolean = false
    ): Bitmap? {
        val safeMax = maxDimension.coerceAtLeast(1)
        val boundsOpts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while ((boundsOpts.outWidth / sampleSize) > safeMax || (boundsOpts.outHeight / sampleSize) > safeMax) {
            sampleSize *= 2
        }

        val decodeOpts = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = if (preserveAlpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        val decoded = android.graphics.BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val orientation = try {
            android.media.ExifInterface(file.absolutePath).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL
            )
        } catch (_: Exception) {
            android.media.ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = android.graphics.Matrix()
        val needsTransform = when (orientation) {
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                matrix.setScale(-1f, 1f); true
            }
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> {
                matrix.setRotate(180f); true
            }
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setScale(1f, -1f); true
            }
            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f); matrix.postScale(-1f, 1f); true
            }
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> {
                matrix.setRotate(90f); true
            }
            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f); matrix.postScale(-1f, 1f); true
            }
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> {
                matrix.setRotate(270f); true
            }
            else -> false
        }

        if (!needsTransform) return decoded
        val transformed = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (transformed !== decoded) {
            decoded.recycle()
        }
        return transformed
    }

    /**
     * Sanitizes text so standard PDF Type1 WinAnsi fonts never throw IllegalArgumentException on unsupported Unicode glyphs,
     * while preserving all valid WinAnsi characters (é, ñ, ü, €, —, “”, •) and cleanly transliterating extended Latin (Đ/đ, Ł/ł, Ø/ø, Vietnamese).
     */
    internal fun toWinAnsiSafeText(
        input: String,
        font: com.tom_roush.pdfbox.pdmodel.font.PDFont,
        trimResult: Boolean = true
    ): String {
        val cleanedInput = input.replace("\r\n", "\n").replace("\r", "\n")
        val sb = StringBuilder(cleanedInput.length)
        for (ch in cleanedInput) {
            if (ch == '\n') {
                sb.append(' ')
                continue
            }
            if (ch == '\t') {
                sb.append("    ")
                continue
            }
            if (ch.code < 32) continue

            val s = ch.toString()
            val directlyEncodable = try {
                font.encode(s)
                true
            } catch (_: Exception) {
                false
            }
            if (directlyEncodable) {
                sb.append(ch)
                continue
            }

            val mapped = when (ch) {
                'Đ' -> "D"
                'đ' -> "d"
                'Ł' -> "L"
                'ł' -> "l"
                'Ø' -> "O"
                'ø' -> "o"
                '–' -> "-"
                '—' -> "-"
                '’', '‘' -> "'"
                '“', '”' -> "\""
                '…' -> "..."
                else -> java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD)
                    .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            }

            var appendedAny = false
            for (m in mapped) {
                if (m.code < 32) continue
                try {
                    font.encode(m.toString())
                    sb.append(m)
                    appendedAny = true
                } catch (_: Exception) {
                }
            }
            if (!appendedAny && ch.code > 127) {
                sb.append('?')
            }
        }
        val out = sb.toString()
        return if (trimResult) out.trim() else out
    }

    /**
     * Overlays customizable page numbers onto the header or footer of existing PDF documents,
     * respecting 0/90/180/270-degree page rotations.
     */
    suspend fun addPageNumbersToPdf(
        context: Context,
        sourceUri: Uri,
        options: PageNumberOptions,
        outputName: String = "PDFCraft_Numbered.pdf"
    ): File = withContext(Dispatchers.IO) {
        val file = getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, sanitizeOutputFileName(outputName, "PDFCraft_Numbered"))

        writeAtomically(outputFile) { tempOutput ->
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(file).use { pdDoc ->
                require(pdDoc.numberOfPages > 0) { "PDF has no pages to number." }
                val totalPages = pdDoc.numberOfPages
                val font = com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD
                val rgb = options.textColorRgb
                val rFloat = (rgb.getOrElse(0) { 80 }.coerceIn(0, 255)) / 255f
                val gFloat = (rgb.getOrElse(1) { 80 }.coerceIn(0, 255)) / 255f
                val bFloat = (rgb.getOrElse(2) { 80 }.coerceIn(0, 255)) / 255f
                val fontSize = options.fontSize.coerceIn(6f, 48f)
                val capHeight = font.fontDescriptor?.capHeight ?: 718f

                for (i in 0 until totalPages) {
                    val pageNum = i + options.startPageNumber
                    val rawPageText = options.formatPattern
                        .replace("{P}", pageNum.toString())
                        .replace("{N}", totalPages.toString())
                    val pageText = toWinAnsiSafeText(rawPageText, font).ifBlank { "$pageNum" }

                    val page = pdDoc.getPage(i)
                    val (visualW, visualH, visualMatrix) = computeVisualPageTransform(page)

                    val textWidth = (font.getStringWidth(pageText) / 1000f) * fontSize
                    val textHeight = (capHeight / 1000f) * fontSize
                    val margin = options.marginPt.coerceIn(6f, minOf(visualW, visualH) * 0.4f)

                    val isHeader = options.position in listOf(
                        PageNumberPosition.HEADER_LEFT,
                        PageNumberPosition.HEADER_CENTER,
                        PageNumberPosition.HEADER_RIGHT
                    )

                    val x = when (options.position) {
                        PageNumberPosition.HEADER_LEFT, PageNumberPosition.FOOTER_LEFT -> margin
                        PageNumberPosition.HEADER_CENTER, PageNumberPosition.FOOTER_CENTER -> (visualW - textWidth) / 2f
                        PageNumberPosition.HEADER_RIGHT, PageNumberPosition.FOOTER_RIGHT -> visualW - margin - textWidth
                    }.coerceIn(4f, (visualW - textWidth - 4f).coerceAtLeast(4f))

                    val y = (if (isHeader) visualH - margin - textHeight else margin)
                        .coerceIn(4f, (visualH - textHeight - 4f).coerceAtLeast(4f))

                    com.tom_roush.pdfbox.pdmodel.PDPageContentStream(
                        pdDoc,
                        page,
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream.AppendMode.APPEND,
                        true,
                        true
                    ).use { contentStream ->
                        contentStream.saveGraphicsState()
                        contentStream.transform(visualMatrix)
                        contentStream.setNonStrokingColor(rFloat, gFloat, bFloat)
                        contentStream.setFont(font, fontSize)
                        contentStream.beginText()
                        contentStream.newLineAtOffset(x, y)
                        contentStream.showText(pageText)
                        contentStream.endText()
                        contentStream.restoreGraphicsState()
                    }
                }
                pdDoc.save(tempOutput)
            }
        }
    }

    /**
     * Permanently flattens interactive form-filling annotations (text, dates, checkmarks,
     * cross marks, and translucent highlight bars) onto PDF pages at visual coordinates,
     * properly handling 0/90/180/270-degree page rotation.
     */
    suspend fun applyFormAnnotations(
        context: Context,
        sourceUri: Uri,
        annotations: List<PdfFormAnnotation>,
        outputFileName: String
    ): File = PdfFormAnnotationService.applyFormAnnotations(context, sourceUri, annotations, outputFileName)

    /**
     * Permanently redacts selected visual regions by rasterizing affected pages with opaque
     * blackout rectangles while preserving unredacted pages losslessly.
     */
    suspend fun applyRedactions(
        context: Context,
        sourceUri: Uri,
        boxes: List<PdfRedactionBox>,
        outputFileName: String
    ): File = PdfRedactCropService.applyRedactions(context, sourceUri, boxes, outputFileName)

    /**
     * Crops page bounds using normalized visual top-left margins with rotation-aware
     * CropBox and MediaBox updates.
     */
    suspend fun applyCrop(
        context: Context,
        sourceUri: Uri,
        pageIndex: Int,
        applyToAllPages: Boolean,
        margins: PdfCropMargins,
        outputFileName: String
    ): File = PdfRedactCropService.applyCrop(context, sourceUri, pageIndex, applyToAllPages, margins, outputFileName)

    /**
     * Reorders, duplicates, rotates, deletes, merges, and inserts blank/lined/grid pages
     * into a newly exported PDF document.
     */
    suspend fun organizePages(
        context: Context,
        items: List<OrganizerPageItem>,
        outputFileName: String
    ): File = PdfPageOrganizerService.organizePages(context, items, outputFileName)
}

enum class PageNumberPosition {
    HEADER_LEFT, HEADER_CENTER, HEADER_RIGHT,
    FOOTER_LEFT, FOOTER_CENTER, FOOTER_RIGHT
}

data class PageNumberOptions(
    val formatPattern: String = "Page {P} of {N}",
    val position: PageNumberPosition = PageNumberPosition.FOOTER_CENTER,
    val startPageNumber: Int = 1,
    val fontSize: Float = 10f,
    val marginPt: Float = 25f,
    val textColorRgb: IntArray = intArrayOf(80, 80, 80)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PageNumberOptions
        if (formatPattern != other.formatPattern) return false
        if (position != other.position) return false
        if (startPageNumber != other.startPageNumber) return false
        if (fontSize != other.fontSize) return false
        if (marginPt != other.marginPt) return false
        if (!textColorRgb.contentEquals(other.textColorRgb)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = formatPattern.hashCode()
        result = 31 * result + position.hashCode()
        result = 31 * result + startPageNumber
        result = 31 * result + fontSize.hashCode()
        result = 31 * result + marginPt.hashCode()
        result = 31 * result + textColorRgb.contentHashCode()
        return result
    }
}

enum class WatermarkType { TEXT, IMAGE }

enum class WatermarkPosition {
    CENTER,
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    TILE
}

enum class WatermarkPageRange {
    ALL_PAGES,
    FIRST_PAGE_ONLY,
    EVEN_PAGES,
    ODD_PAGES
}

data class WatermarkOptions(
    val type: WatermarkType = WatermarkType.TEXT,
    val text: String = "CONFIDENTIAL",
    val textSize: Float = 36f,
    val textColorRgb: IntArray = intArrayOf(180, 180, 180),
    val imageUri: Uri? = null,
    val imageScale: Float = 0.4f,
    val opacity: Float = 0.3f,
    val rotationAngle: Float = 45f,
    val position: WatermarkPosition = WatermarkPosition.CENTER,
    val pageRange: WatermarkPageRange = WatermarkPageRange.ALL_PAGES
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as WatermarkOptions

        if (type != other.type) return false
        if (text != other.text) return false
        if (textSize != other.textSize) return false
        if (!textColorRgb.contentEquals(other.textColorRgb)) return false
        if (imageUri != other.imageUri) return false
        if (imageScale != other.imageScale) return false
        if (opacity != other.opacity) return false
        if (rotationAngle != other.rotationAngle) return false
        if (position != other.position) return false
        if (pageRange != other.pageRange) return false

        return true
    }

    override fun hashCode(): Int {
        var result = type.hashCode()
        result = 31 * result + text.hashCode()
        result = 31 * result + textSize.hashCode()
        result = 31 * result + textColorRgb.contentHashCode()
        result = 31 * result + (imageUri?.hashCode() ?: 0)
        result = 31 * result + imageScale.hashCode()
        result = 31 * result + opacity.hashCode()
        result = 31 * result + rotationAngle.hashCode()
        result = 31 * result + position.hashCode()
        result = 31 * result + pageRange.hashCode()
        return result
    }
}

data class SignOptions(
    val signerName: String = "",
    val reason: String = "",
    val pageIndex: Int = -1,
    val normalizedCenterX: Float = 0.72f,
    val normalizedCenterY: Float = 0.84f,
    val widthFraction: Float = 0.34f,
    val signatureBitmap: Bitmap? = null,
    val includeSignerStamp: Boolean = true,
    val includeDate: Boolean = true
)

enum class ScanFilter {
    ORIGINAL,
    DOC_ENHANCED,
    GRAYSCALE,
    BLACK_AND_WHITE
}

enum class PdfPageSizePreset {
    AUTO_FIT,
    A4,
    US_LETTER
}

enum class PdfPageOrientation {
    AUTO,
    PORTRAIT,
    LANDSCAPE
}

enum class PdfPageMargin {
    NONE,
    STANDARD,
    WIDE
}

data class ScannedImageItem(
    val uri: Uri,
    val rotationDegrees: Int = 0,
    val filter: ScanFilter = ScanFilter.ORIGINAL,
    val id: String = java.util.UUID.randomUUID().toString()
)

data class ImageToPdfOptions(
    val pageSize: PdfPageSizePreset = PdfPageSizePreset.A4,
    val orientation: PdfPageOrientation = PdfPageOrientation.AUTO,
    val margin: PdfPageMargin = PdfPageMargin.STANDARD
)

data class PdfOutlineEntry(
    val title: String,
    val pageIndex: Int,
    val depth: Int
)

enum class PdfAnnotationType {
    TEXT,
    DATE,
    CHECKMARK,
    CROSS,
    HIGHLIGHT
}

data class PdfFormAnnotation(
    val id: String = java.util.UUID.randomUUID().toString(),
    val pageIndex: Int,
    val type: PdfAnnotationType,
    val text: String = "",
    val normalizedX: Float,
    val normalizedY: Float,
    val fontSizePt: Float = 14f,
    val colorRgb: IntArray = intArrayOf(15, 23, 42),
    val isBold: Boolean = false,
    val highlightWidthFraction: Float = 0.28f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PdfFormAnnotation
        if (id != other.id) return false
        if (pageIndex != other.pageIndex) return false
        if (type != other.type) return false
        if (text != other.text) return false
        if (normalizedX != other.normalizedX) return false
        if (normalizedY != other.normalizedY) return false
        if (fontSizePt != other.fontSizePt) return false
        if (!colorRgb.contentEquals(other.colorRgb)) return false
        if (isBold != other.isBold) return false
        if (highlightWidthFraction != other.highlightWidthFraction) return false
        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + pageIndex
        result = 31 * result + type.hashCode()
        result = 31 * result + text.hashCode()
        result = 31 * result + normalizedX.hashCode()
        result = 31 * result + normalizedY.hashCode()
        result = 31 * result + fontSizePt.hashCode()
        result = 31 * result + colorRgb.contentHashCode()
        result = 31 * result + isBold.hashCode()
        result = 31 * result + highlightWidthFraction.hashCode()
        return result
    }
}



