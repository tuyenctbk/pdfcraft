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

/**
 * Modularized service for applying text and image watermarks and generating watermark previews.
 * Extracted from PdfEngine to keep PDF processing modules focused and maintainable.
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

        PDDocument.load(localFile).use { doc ->
            applyWatermarkToDocument(context, doc, options)
            doc.save(outputFile)
        }
        outputFile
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
        try {
            val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
            val tempDir = File(context.cacheDir, "preview_watermark").apply { mkdirs() }
            tempWatermarkedFile = File(tempDir, "preview_temp_${System.currentTimeMillis()}.pdf")

            PDDocument.load(localFile).use { doc ->
                if (doc.numberOfPages == 0) return@withContext null
                while (doc.numberOfPages > 1) {
                    doc.removePage(1)
                }
                applyWatermarkToDocument(context, doc, options)
                doc.save(tempWatermarkedFile)
            }

            pfd = ParcelFileDescriptor.open(tempWatermarkedFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount == 0) return@withContext null

            val page = renderer.openPage(0)
            try {
                val pw = page.width.coerceAtLeast(1)
                val ph = page.height.coerceAtLeast(1)
                val targetHeight = (widthPx * (ph.toFloat() / pw.toFloat())).toInt().coerceIn(80, 1200)
                val bitmap = Bitmap.createBitmap(widthPx, targetHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error generating watermarked preview", e)
            null
        } finally {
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
        if (options.type == WatermarkType.IMAGE && options.imageUri != null) {
            try {
                val imgFile = PdfEngine.getLocalImageFileFromUri(context, options.imageUri)
                rawBitmap = PdfEngine.decodeScaledOrientedBitmap(imgFile, maxDimension = 1600, preserveAlpha = true)
                    ?: context.contentResolver.openInputStream(options.imageUri)?.use { BitmapFactory.decodeStream(it) }
                if (rawBitmap != null) {
                    pdImage = LosslessFactory.createFromImage(doc, rawBitmap)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load watermark image", e)
            }
        }

        val font = PDType1Font.HELVETICA_BOLD
        val rgb = options.textColorRgb
        val rFloat = (rgb.getOrElse(0) { 180 }.coerceIn(0, 255)) / 255f
        val gFloat = (rgb.getOrElse(1) { 180 }.coerceIn(0, 255)) / 255f
        val bFloat = (rgb.getOrElse(2) { 180 }.coerceIn(0, 255)) / 255f

        for (i in 0 until pageCount) {
            val shouldApply = when (options.pageRange) {
                WatermarkPageRange.ALL_PAGES -> true
                WatermarkPageRange.FIRST_PAGE_ONLY -> i == 0
                WatermarkPageRange.EVEN_PAGES -> (i + 1) % 2 == 0
                WatermarkPageRange.ODD_PAGES -> (i + 1) % 2 != 0
            }
            if (!shouldApply) continue

            val page = doc.getPage(i)
            val box = page.cropBox ?: page.mediaBox
            val originX = box.lowerLeftX
            val originY = box.lowerLeftY
            val width = box.width
            val height = box.height

            PDPageContentStream(
                doc,
                page,
                PDPageContentStream.AppendMode.APPEND,
                true,
                true
            ).use { contentStream ->
                val gState = PDExtendedGraphicsState().apply {
                    nonStrokingAlphaConstant = options.opacity.coerceIn(0.05f, 1.0f)
                    strokingAlphaConstant = options.opacity.coerceIn(0.05f, 1.0f)
                }
                contentStream.setGraphicsStateParameters(gState)

                if (options.type == WatermarkType.TEXT) {
                    val rawText = options.text.ifBlank { "CONFIDENTIAL" }
                    val textToDraw = PdfEngine.toWinAnsiSafeText(rawText, font).ifBlank { "CONFIDENTIAL" }
                    contentStream.setNonStrokingColor(rFloat, gFloat, bFloat)
                    contentStream.setFont(font, options.textSize)

                    val textWidth = (font.getStringWidth(textToDraw) / 1000f) * options.textSize
                    val capHeight = font.fontDescriptor?.capHeight ?: 718f
                    val textHeight = (capHeight / 1000f) * options.textSize
                    val rad = Math.toRadians(options.rotationAngle.toDouble())

                    if (options.position == WatermarkPosition.TILE) {
                        val xStep = maxOf(textWidth * 1.4f, 160f)
                        val yStep = maxOf(textHeight * 3.5f, 120f)
                        var y = originY + 40f
                        while (y < originY + height) {
                            var x = originX + 30f
                            while (x < originX + width) {
                                contentStream.beginText()
                                val matrix = Matrix.getRotateInstance(rad, x, y)
                                contentStream.setTextMatrix(matrix)
                                contentStream.showText(textToDraw)
                                contentStream.endText()
                                x += xStep
                            }
                            y += yStep
                        }
                    } else {
                        val (relX, relY) = calculateTextCoordinates(options.position, width, height, textWidth, textHeight)
                        val matrix = if (options.position == WatermarkPosition.CENTER) {
                            val centerX = originX + width / 2f
                            val centerY = originY + height / 2f
                            Matrix.getTranslateInstance(centerX, centerY).apply {
                                concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
                                concatenate(Matrix.getTranslateInstance(-textWidth / 2f, -textHeight / 2f))
                            }
                        } else {
                            Matrix.getRotateInstance(rad, originX + relX, originY + relY)
                        }
                        contentStream.beginText()
                        contentStream.setTextMatrix(matrix)
                        contentStream.showText(textToDraw)
                        contentStream.endText()
                    }
                } else if (options.type == WatermarkType.IMAGE && pdImage != null && rawBitmap != null && rawBitmap.width > 0 && rawBitmap.height > 0) {
                    val imgAspect = rawBitmap.height.toFloat() / rawBitmap.width.toFloat()
                    var imgWidth = (width * options.imageScale.coerceIn(0.08f, 1.0f)).coerceAtLeast(24f)
                    var imgHeight = imgWidth * imgAspect
                    if (imgHeight > height * 0.9f) {
                        val clamp = (height * 0.9f) / imgHeight
                        imgWidth *= clamp
                        imgHeight *= clamp
                    }
                    val rad = Math.toRadians(options.rotationAngle.toDouble())

                    if (options.position == WatermarkPosition.TILE) {
                        val xStep = maxOf(imgWidth * 1.5f, 120f)
                        val yStep = maxOf(imgHeight * 1.5f, 120f)
                        var y = originY + 40f
                        while (y < originY + height) {
                            var x = originX + 40f
                            while (x < originX + width) {
                                val matrix = Matrix.getRotateInstance(rad, x, y)
                                matrix.scale(imgWidth, imgHeight)
                                contentStream.drawImage(pdImage, matrix)
                                x += xStep
                            }
                            y += yStep
                        }
                    } else {
                        val (relX, relY) = calculateImageCoordinates(options.position, width, height, imgWidth, imgHeight)
                        val matrix = if (options.position == WatermarkPosition.CENTER) {
                            val centerX = originX + width / 2f
                            val centerY = originY + height / 2f
                            Matrix.getTranslateInstance(centerX, centerY).apply {
                                concatenate(Matrix.getRotateInstance(rad, 0f, 0f))
                                concatenate(Matrix.getTranslateInstance(-imgWidth / 2f, -imgHeight / 2f))
                                scale(imgWidth, imgHeight)
                            }
                        } else {
                            Matrix.getRotateInstance(rad, originX + relX, originY + relY).apply {
                                scale(imgWidth, imgHeight)
                            }
                        }
                        contentStream.drawImage(pdImage, matrix)
                    }
                }
            }
        }

        rawBitmap?.let {
            try { it.recycle() } catch (_: Exception) {}
        }
    }

    private fun calculateTextCoordinates(
        position: WatermarkPosition,
        width: Float,
        height: Float,
        textWidth: Float,
        textHeight: Float
    ): Pair<Float, Float> = when (position) {
        WatermarkPosition.CENTER -> Pair((width - textWidth) / 2f, (height - textHeight) / 2f)
        WatermarkPosition.TOP_LEFT -> Pair(40f, height - 60f)
        WatermarkPosition.TOP_RIGHT -> Pair(maxOf(40f, width - textWidth - 40f), height - 60f)
        WatermarkPosition.BOTTOM_LEFT -> Pair(40f, 40f)
        WatermarkPosition.BOTTOM_RIGHT -> Pair(maxOf(40f, width - textWidth - 40f), 40f)
        WatermarkPosition.TILE -> Pair((width - textWidth) / 2f, (height - textHeight) / 2f)
    }

    private fun calculateImageCoordinates(
        position: WatermarkPosition,
        width: Float,
        height: Float,
        imgWidth: Float,
        imgHeight: Float
    ): Pair<Float, Float> = when (position) {
        WatermarkPosition.CENTER -> Pair((width - imgWidth) / 2f, maxOf(40f, (height - imgHeight) / 2f))
        WatermarkPosition.TOP_LEFT -> Pair(40f, maxOf(40f, height - imgHeight - 40f))
        WatermarkPosition.TOP_RIGHT -> Pair(maxOf(40f, width - imgWidth - 40f), maxOf(40f, height - imgHeight - 40f))
        WatermarkPosition.BOTTOM_LEFT -> Pair(40f, 40f)
        WatermarkPosition.BOTTOM_RIGHT -> Pair(maxOf(40f, width - imgWidth - 40f), 40f)
        WatermarkPosition.TILE -> Pair((width - imgWidth) / 2f, maxOf(40f, (height - imgHeight) / 2f))
    }
}
