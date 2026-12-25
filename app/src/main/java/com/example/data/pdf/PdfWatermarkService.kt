package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Modularized service for applying text and image watermarks and generating watermark previews.
 * Properly handles 0/90/180/270-degree page rotations and keeps rotated corner watermarks inside page bounds.
 */
object PdfWatermarkService {

    private const val TAG = "PdfWatermarkService"

    suspend fun watermarkPdf(
        context: Context,
        sourceUri: Uri,
        options: WatermarkOptions,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Watermarked"))

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            PDDocument.load(localFile).use { doc ->
                require(doc.numberOfPages > 0) { "PDF has no pages to watermark." }
                applyWatermarkToDocument(context, doc, options)
                doc.save(tempOutput)
            }
        }
    }

    suspend fun generateWatermarkedPreview(
        context: Context,
        sourceUri: Uri,
        options: WatermarkOptions,
        widthPx: Int = 400
    ): Bitmap? = withContext(Dispatchers.IO) {
        var tempWatermarkedFile: File? = null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var page: PdfRenderer.Page? = null
        try {
            val safeWidthPx = widthPx.coerceIn(80, 1000)
            val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
            val tempDir = File(context.cacheDir, "preview_watermark").apply { mkdirs() }
            tempWatermarkedFile = File.createTempFile("preview_wm_", ".pdf", tempDir)

            PDDocument.load(localFile).use { doc ->
                if (doc.numberOfPages == 0) return@withContext null
                // If previewing EVEN_PAGES on a 2+ page doc, preview page 2; otherwise always render watermark on preview page
                val previewSourceIdx = if (options.pageRange == WatermarkPageRange.EVEN_PAGES && doc.numberOfPages >= 2) 1 else 0
                val keptPage = doc.getPage(previewSourceIdx)
                for (i in doc.numberOfPages - 1 downTo 0) {
                    if (doc.getPage(i) !== keptPage) {
                        doc.removePage(i)
                    }
                }
                applyWatermarkToDocument(context, doc, options.copy(pageRange = WatermarkPageRange.ALL_PAGES))
                doc.save(tempWatermarkedFile)
            }

            pfd = ParcelFileDescriptor.open(tempWatermarkedFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount == 0) return@withContext null

            page = renderer.openPage(0)
            val pw = page.width.coerceAtLeast(1)
            val ph = page.height.coerceAtLeast(1)
            val maxSidePx = 1200
            val scale = minOf(
                safeWidthPx.toFloat() / pw.toFloat(),
                maxSidePx.toFloat() / maxOf(pw, ph).toFloat()
            )
            val targetWidth = (pw * scale).toInt().coerceIn(80, maxSidePx)
            val targetHeight = (ph * scale).toInt().coerceIn(80, maxSidePx)
            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } catch (t: Throwable) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw t
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Error generating watermarked preview", e)
            null
        } finally {
            try { page?.close() } catch (_: Throwable) {}
            try { renderer?.close() } catch (_: Throwable) {}
            try { pfd?.close() } catch (_: Throwable) {}
            try { tempWatermarkedFile?.delete() } catch (_: Throwable) {}
        }
    }

    private suspend fun applyWatermarkToDocument(
        context: Context,
        doc: PDDocument,
        options: WatermarkOptions
    ) {
        val pageCount = doc.numberOfPages

        var pdImage: PDImageXObject? = null
        var rawBitmap: Bitmap? = null
        if (options.type == WatermarkType.IMAGE) {
            val imageUri = options.imageUri
                ?: throw IllegalArgumentException("Please choose a watermark image first.")
            try {
                val imgFile = PdfEngine.getLocalImageFileFromUri(context, imageUri)
                rawBitmap = PdfEngine.decodeScaledOrientedBitmap(imgFile, maxDimension = 1600, preserveAlpha = true)
                    ?: context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) }
                if (rawBitmap != null && rawBitmap.width > 0 && rawBitmap.height > 0) {
                    pdImage = LosslessFactory.createFromImage(doc, rawBitmap)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load watermark image", e)
            }
            if (pdImage == null || rawBitmap == null) {
                try { rawBitmap?.recycle() } catch (_: Exception) {}
                throw IllegalStateException("Unable to decode the selected watermark image.")
            }
        }

        val font = PDType1Font.HELVETICA_BOLD
        val rgb = options.textColorRgb
        val rFloat = (rgb.getOrElse(0) { 180 }.coerceIn(0, 255)) / 255f
        val gFloat = (rgb.getOrElse(1) { 180 }.coerceIn(0, 255)) / 255f
        val bFloat = (rgb.getOrElse(2) { 180 }.coerceIn(0, 255)) / 255f
        val safeTextSize = (if (options.textSize.isFinite()) options.textSize else 36f).coerceIn(8f, 144f)
        val safeRotation = if (options.rotationAngle.isFinite()) options.rotationAngle else 45f
        val safeOpacity = (if (options.opacity.isFinite()) options.opacity else 0.3f).coerceIn(0.05f, 1.0f)

        try {
            for (i in 0 until pageCount) {
                val shouldApply = when (options.pageRange) {
                    WatermarkPageRange.ALL_PAGES -> true
                    WatermarkPageRange.FIRST_PAGE_ONLY -> i == 0
                    WatermarkPageRange.EVEN_PAGES -> (i + 1) % 2 == 0
                    WatermarkPageRange.ODD_PAGES -> (i + 1) % 2 != 0
                }
                if (!shouldApply) continue

                val page = doc.getPage(i)
                val (width, height, visualMatrix) = PdfEngine.computeVisualPageTransform(page)

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { contentStream ->
                    contentStream.saveGraphicsState()
                    contentStream.transform(visualMatrix)

                    val gState = PDExtendedGraphicsState().apply {
                        nonStrokingAlphaConstant = safeOpacity
                        strokingAlphaConstant = safeOpacity
                    }
                    contentStream.setGraphicsStateParameters(gState)

                    val rad = Math.toRadians(safeRotation.toDouble())
                    val absCos = abs(cos(rad)).toFloat()
                    val absSin = abs(sin(rad)).toFloat()

                    if (options.type == WatermarkType.TEXT) {
                        val rawText = options.text.ifBlank { "CONFIDENTIAL" }
                        val textToDraw = PdfEngine.toWinAnsiSafeText(rawText, font).ifBlank { "CONFIDENTIAL" }
                        contentStream.setNonStrokingColor(rFloat, gFloat, bFloat)
                        contentStream.setFont(font, safeTextSize)

                        val textWidth = (font.getStringWidth(textToDraw) / 1000f) * safeTextSize
                        val capHeight = font.fontDescriptor?.capHeight ?: 718f
                        val textHeight = (capHeight / 1000f) * safeTextSize

                        if (options.position == WatermarkPosition.TILE) {
                            val xStep = maxOf(textWidth * 1.4f, 160f)
                            val yStep = maxOf(textHeight * 3.5f, 120f)
                            var y = -yStep * 0.5f
                            while (y < height + yStep * 0.5f) {
                                var x = -xStep * 0.5f
                                while (x < width + xStep * 0.5f) {
                                    val matrix = centeredRotatedMatrix(x, y, textWidth, textHeight, rad)
                                    contentStream.beginText()
                                    contentStream.setTextMatrix(matrix)
                                    contentStream.showText(textToDraw)
                                    contentStream.endText()
                                    x += xStep
                                }
                                y += yStep
                            }
                        } else {
                            val (cx, cy) = calculateCenterCoordinates(
                                position = options.position,
                                pageW = width,
                                pageH = height,
                                itemW = textWidth,
                                itemH = textHeight,
                                absCos = absCos,
                                absSin = absSin
                            )
                            val matrix = centeredRotatedMatrix(cx, cy, textWidth, textHeight, rad)
                            contentStream.beginText()
                            contentStream.setTextMatrix(matrix)
                            contentStream.showText(textToDraw)
                            contentStream.endText()
                        }
                    } else if (options.type == WatermarkType.IMAGE && pdImage != null && rawBitmap != null) {
                        val imgAspect = rawBitmap.height.toFloat() / rawBitmap.width.toFloat()
                        val safeScale = (if (options.imageScale.isFinite()) options.imageScale else 0.4f).coerceIn(0.08f, 1.0f)
                        var imgWidth = (width * safeScale).coerceAtLeast(24f)
                        var imgHeight = imgWidth * imgAspect
                        if (imgHeight > height * 0.9f) {
                            val clamp = (height * 0.9f) / imgHeight
                            imgWidth *= clamp
                            imgHeight *= clamp
                        }

                        if (options.position == WatermarkPosition.TILE) {
                            val xStep = maxOf(imgWidth * 1.5f, 120f)
                            val yStep = maxOf(imgHeight * 1.5f, 120f)
                            var y = -yStep * 0.5f
                            while (y < height + yStep * 0.5f) {
                                var x = -xStep * 0.5f
                                while (x < width + xStep * 0.5f) {
                                    val matrix = centeredRotatedMatrix(x, y, imgWidth, imgHeight, rad).apply {
                                        scale(imgWidth, imgHeight)
                                    }
                                    contentStream.drawImage(pdImage, matrix)
                                    x += xStep
                                }
                                y += yStep
                            }
                        } else {
                            val (cx, cy) = calculateCenterCoordinates(
                                position = options.position,
                                pageW = width,
                                pageH = height,
                                itemW = imgWidth,
                                itemH = imgHeight,
                                absCos = absCos,
                                absSin = absSin
                            )
                            val matrix = centeredRotatedMatrix(cx, cy, imgWidth, imgHeight, rad).apply {
                                scale(imgWidth, imgHeight)
                            }
                            contentStream.drawImage(pdImage, matrix)
                        }
                    }

                    contentStream.restoreGraphicsState()
                }
            }
        } finally {
            rawBitmap?.let {
                try {
                    if (!it.isRecycled) it.recycle()
                } catch (_: Exception) {}
            }
        }
    }

    private fun centeredRotatedMatrix(
        centerX: Float,
        centerY: Float,
        itemW: Float,
        itemH: Float,
        rad: Double
    ): Matrix {
        return Matrix.getTranslateInstance(centerX, centerY).apply {
            concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
            concatenate(Matrix.getTranslateInstance(-itemW / 2f, -itemH / 2f))
        }
    }

    private fun calculateCenterCoordinates(
        position: WatermarkPosition,
        pageW: Float,
        pageH: Float,
        itemW: Float,
        itemH: Float,
        absCos: Float,
        absSin: Float
    ): Pair<Float, Float> {
        val margin = 32f
        val rotHalfW = (itemW * absCos + itemH * absSin) / 2f
        val rotHalfH = (itemW * absSin + itemH * absCos) / 2f
        val minCx = (margin + rotHalfW).coerceAtMost(pageW / 2f)
        val maxCx = (pageW - margin - rotHalfW).coerceAtLeast(pageW / 2f)
        val minCy = (margin + rotHalfH).coerceAtMost(pageH / 2f)
        val maxCy = (pageH - margin - rotHalfH).coerceAtLeast(pageH / 2f)
        return when (position) {
            WatermarkPosition.CENTER, WatermarkPosition.TILE -> Pair(pageW / 2f, pageH / 2f)
            WatermarkPosition.TOP_LEFT -> Pair(minCx, maxCy)
            WatermarkPosition.TOP_RIGHT -> Pair(maxCx, maxCy)
            WatermarkPosition.BOTTOM_LEFT -> Pair(minCx, minCy)
            WatermarkPosition.BOTTOM_RIGHT -> Pair(maxCx, minCy)
        }
    }
}
