package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Modularized document scanning & Image-to-PDF service supporting rotation,
 * contrast/grayscale/B&W scan filters, paper presets (Auto/A4/US Letter), and margins.
 */
object PdfScanService {
    private const val TAG = "PdfScanService"

    fun applyScanFilterAndRotation(
        source: Bitmap,
        rotationDegrees: Int,
        filter: ScanFilter
    ): Bitmap {
        val normRot = ((rotationDegrees % 360) + 360) % 360
        if (normRot == 0 && filter == ScanFilter.ORIGINAL) {
            return source
        }

        val matrix = Matrix().apply {
            if (normRot != 0) postRotate(normRot.toFloat())
        }
        val rotated = if (normRot != 0) {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source
        }

        if (filter == ScanFilter.ORIGINAL) {
            return rotated
        }

        val out = Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cm = buildScanColorMatrix(filter)
        if (cm != null) {
            paint.colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(rotated, 0f, 0f, paint)
        if (rotated !== source) {
            try { rotated.recycle() } catch (_: Exception) {}
        }
        return out
    }

    fun buildScanColorMatrix(filter: ScanFilter): ColorMatrix? {
        return when (filter) {
            ScanFilter.ORIGINAL -> null
            ScanFilter.DOC_ENHANCED -> {
                val contrast = 1.38f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 14f
                ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            ScanFilter.GRAYSCALE -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val contrast = 1.18f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 8f
                val boost = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                boost.postConcat(gray)
                boost
            }
            ScanFilter.BLACK_AND_WHITE -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val contrast = 3.2f
                val translate = (-0.5f * contrast + 0.5f) * 255f + 35f
                val bw = ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                bw.postConcat(gray)
                bw
            }
        }
    }

    suspend fun convertImagesToPdf(
        context: Context,
        items: List<ScannedImageItem>,
        options: ImageToPdfOptions,
        outputName: String = "PDFCraft_Images.pdf"
    ): File = withContext(Dispatchers.IO) {
        require(items.isNotEmpty()) { "Select at least one image to convert." }
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputName, "PDFCraft_Images"))

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            PDDocument().use { pdDoc ->
                var addedCount = 0
                for (item in items) {
                    var rawBitmap: Bitmap? = null
                    var processedBitmap: Bitmap? = null
                    var opaqueBitmap: Bitmap? = null
                    try {
                        val localFile = PdfEngine.getLocalImageFileFromUri(context, item.uri)
                        rawBitmap = PdfEngine.decodeScaledOrientedBitmap(
                            localFile,
                            maxDimension = 2400,
                            preserveAlpha = true
                        ) ?: context.contentResolver.openInputStream(item.uri)?.use {
                            BitmapFactory.decodeStream(it)
                        }

                        val baseBmp = rawBitmap ?: continue
                        processedBitmap = applyScanFilterAndRotation(baseBmp, item.rotationDegrees, item.filter)
                        if (processedBitmap.width <= 0 || processedBitmap.height <= 0) continue

                        // Flatten onto opaque white canvas so transparent PNGs never turn black
                        // and JPEG encoding avoids PDFBox's heavy /SMask RAM spike
                        opaqueBitmap = Bitmap.createBitmap(
                            processedBitmap.width,
                            processedBitmap.height,
                            Bitmap.Config.ARGB_8888
                        )
                        Canvas(opaqueBitmap).apply {
                            drawColor(Color.WHITE)
                            drawBitmap(processedBitmap, 0f, 0f, null)
                        }

                        val jpegBytes = ByteArrayOutputStream().use { baos ->
                            opaqueBitmap.compress(Bitmap.CompressFormat.JPEG, 90, baos)
                            baos.toByteArray()
                        }
                        val pdImage = JPEGFactory.createFromByteArray(pdDoc, jpegBytes)

                        val imgW = processedBitmap.width.toFloat()
                        val imgH = processedBitmap.height.toFloat()

                        val (pageW, pageH) = when (options.pageSize) {
                            PdfPageSizePreset.AUTO_FIT -> {
                                // Cap AUTO_FIT max side to 842pt (A4 height) preserving exact aspect ratio
                                val maxPt = 842f
                                if (maxOf(imgW, imgH) > maxPt) {
                                    val fitScale = maxPt / maxOf(imgW, imgH)
                                    Pair((imgW * fitScale).coerceAtLeast(32f), (imgH * fitScale).coerceAtLeast(32f))
                                } else {
                                    Pair(imgW, imgH)
                                }
                            }
                            PdfPageSizePreset.A4 -> {
                                val landscape = when (options.orientation) {
                                    PdfPageOrientation.AUTO -> imgW > imgH
                                    PdfPageOrientation.PORTRAIT -> false
                                    PdfPageOrientation.LANDSCAPE -> true
                                }
                                if (landscape) Pair(841.89f, 595.28f) else Pair(595.28f, 841.89f)
                            }
                            PdfPageSizePreset.US_LETTER -> {
                                val landscape = when (options.orientation) {
                                    PdfPageOrientation.AUTO -> imgW > imgH
                                    PdfPageOrientation.PORTRAIT -> false
                                    PdfPageOrientation.LANDSCAPE -> true
                                }
                                if (landscape) Pair(792f, 612f) else Pair(612f, 792f)
                            }
                        }

                        val marginPt = if (options.pageSize == PdfPageSizePreset.AUTO_FIT) {
                            0f
                        } else {
                            when (options.margin) {
                                PdfPageMargin.NONE -> 0f
                                PdfPageMargin.STANDARD -> 24f
                                PdfPageMargin.WIDE -> 48f
                            }
                        }

                        val page = PDPage(PDRectangle(pageW, pageH))
                        pdDoc.addPage(page)

                        val availW = (pageW - marginPt * 2f).coerceAtLeast(32f)
                        val availH = (pageH - marginPt * 2f).coerceAtLeast(32f)
                        val scale = minOf(availW / imgW, availH / imgH)
                        val drawW = imgW * scale
                        val drawH = imgH * scale
                        val drawX = (pageW - drawW) / 2f
                        val drawY = (pageH - drawH) / 2f

                        PDPageContentStream(
                            pdDoc,
                            page,
                            PDPageContentStream.AppendMode.OVERWRITE,
                            true,
                            true
                        ).use { content ->
                            content.setNonStrokingColor(1f, 1f, 1f)
                            content.addRect(0f, 0f, pageW, pageH)
                            content.fill()
                            content.drawImage(pdImage, drawX, drawY, drawW, drawH)
                        }
                        addedCount++
                    } catch (e: Exception) {
                        Log.e(TAG, "Error adding image to PDF: ${item.uri}", e)
                    } finally {
                        if (opaqueBitmap != null && !opaqueBitmap.isRecycled) {
                            try { opaqueBitmap.recycle() } catch (_: Exception) {}
                        }
                        if (processedBitmap != null && processedBitmap !== rawBitmap && !processedBitmap.isRecycled) {
                            try { processedBitmap.recycle() } catch (_: Exception) {}
                        }
                        if (rawBitmap != null && !rawBitmap.isRecycled) {
                            try { rawBitmap.recycle() } catch (_: Exception) {}
                        }
                    }
                }
                require(addedCount > 0) { "No valid images could be converted to PDF." }
                pdDoc.save(tempOutput)
            }
        }
    }
}
