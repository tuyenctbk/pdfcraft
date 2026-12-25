package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Normalized visual top-left redaction rectangle (0f..1f) on a specific PDF page.
 */
data class PdfRedactionBox(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val colorRgb: IntArray = intArrayOf(15, 23, 42)
) {
    val width: Float get() = (right - left).coerceAtLeast(0.02f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.015f)

    fun normalized(): PdfRedactionBox {
        val safeLeft = if (left.isFinite()) left else 0f
        val safeRight = if (right.isFinite()) right else 0.02f
        val safeTop = if (top.isFinite()) top else 0f
        val safeBottom = if (bottom.isFinite()) bottom else 0.015f
        val l = minOf(safeLeft, safeRight).coerceIn(0f, 0.98f)
        val r = maxOf(safeLeft, safeRight).coerceIn(l + 0.02f, 1f)
        val t = minOf(safeTop, safeBottom).coerceIn(0f, 0.985f)
        val b = maxOf(safeTop, safeBottom).coerceIn(t + 0.015f, 1f)
        return copy(left = l, top = t, right = r, bottom = b)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PdfRedactionBox
        if (id != other.id) return false
        if (pageIndex != other.pageIndex) return false
        if (left != other.left) return false
        if (top != other.top) return false
        if (right != other.right) return false
        if (bottom != other.bottom) return false
        if (!colorRgb.contentEquals(other.colorRgb)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + pageIndex
        result = 31 * result + left.hashCode()
        result = 31 * result + top.hashCode()
        result = 31 * result + right.hashCode()
        result = 31 * result + bottom.hashCode()
        result = 31 * result + colorRgb.contentHashCode()
        return result
    }
}

/**
 * Normalized visual top-left crop margins trimmed from each edge (up to 0.85f combined per axis).
 */
data class PdfCropMargins(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
) {
    fun clamped(): PdfCropMargins {
        var l = (if (left.isFinite()) left else 0f).coerceIn(0f, 0.85f)
        var r = (if (right.isFinite()) right else 0f).coerceIn(0f, 0.85f)
        var t = (if (top.isFinite()) top else 0f).coerceIn(0f, 0.85f)
        var b = (if (bottom.isFinite()) bottom else 0f).coerceIn(0f, 0.85f)
        if (l + r > 0.85f) {
            val scale = 0.85f / (l + r)
            l *= scale
            r *= scale
        }
        if (t + b > 0.85f) {
            val scale = 0.85f / (t + b)
            t *= scale
            b *= scale
        }
        return PdfCropMargins(l, t, r, b)
    }

    fun isEmpty(): Boolean = clamped().let {
        it.left <= 0.001f && it.top <= 0.001f && it.right <= 0.001f && it.bottom <= 0.001f
    }

    val keptAreaPercent: Int
        get() {
            val c = clamped()
            val keptW = (1f - c.left - c.right).coerceIn(0.05f, 1f)
            val keptH = (1f - c.top - c.bottom).coerceIn(0.05f, 1f)
            return kotlin.math.round(keptW * keptH * 100f).toInt().coerceIn(1, 100)
        }
}

/**
 * Modularized service providing:
 * 1. Irreversible privacy redaction — builds a clean new PDF document with no AcroForm, StructTreeRoot,
 *    or dangling object references; flattens redacted pages into opaque raster images so underlying text
 *    and vector content cannot be selected or recovered, while preserving unredacted pages losslessly.
 * 2. Rotation-aware visual page cropping — updates CropBox, MediaBox, TrimBox, and BleedBox cleanly.
 */
object PdfRedactCropService {

    suspend fun applyRedactions(
        context: Context,
        sourceUri: Uri,
        boxes: List<PdfRedactionBox>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        require(boxes.isNotEmpty()) { "At least one redaction box is required." }
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Redacted"))

        val grouped = boxes
            .map { it.normalized() }
            .groupBy { it.pageIndex }

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            PDDocument.load(localFile).use { srcDoc ->
                require(srcDoc.numberOfPages > 0) { "PDF has no pages to redact." }
                val targetIndices = grouped.keys
                    .filter { it in 0 until srcDoc.numberOfPages && grouped[it].orEmpty().isNotEmpty() }
                    .toSet()
                require(targetIndices.isNotEmpty()) { "No redaction boxes match valid pages in this PDF." }

                val renderer = PDFRenderer(srcDoc)

                // Build a brand-new PDDocument so AcroForm /V fields, StructTreeRoot accessibility tags,
                // outlines, and unreferenced page streams from redacted pages are completely purged.
                PDDocument().use { outDoc ->
                    for (pageIdx in 0 until srcDoc.numberOfPages) {
                        val srcPage = srcDoc.getPage(pageIdx)
                        val pageBoxes = grouped[pageIdx].orEmpty()

                        if (pageIdx !in targetIndices || pageBoxes.isEmpty()) {
                            val imported = outDoc.importPage(srcPage)
                            if (srcPage.resources != null && !imported.cosObject.containsKey(COSName.RESOURCES)) {
                                imported.resources = srcPage.resources
                            }
                            continue
                        }

                        val cropBox = srcPage.cropBox ?: srcPage.mediaBox
                        val pageRot = ((srcPage.rotation % 360) + 360) % 360
                        val visualW = (if (pageRot == 90 || pageRot == 270) cropBox.height else cropBox.width).coerceAtLeast(1f)
                        val visualH = (if (pageRot == 90 || pageRot == 270) cropBox.width else cropBox.height).coerceAtLeast(1f)
                        val maxPt = maxOf(visualW, visualH)
                        val safeDpi = minOf(160f, (2400f * 72f) / maxPt).coerceIn(36f, 160f)

                        var renderedBitmap: Bitmap? = null
                        var canvasBitmap: Bitmap? = null
                        try {
                            renderedBitmap = renderer.renderImageWithDPI(pageIdx, safeDpi, ImageType.RGB)
                            canvasBitmap = Bitmap.createBitmap(
                                renderedBitmap.width.coerceAtLeast(1),
                                renderedBitmap.height.coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888
                            )
                            val canvas = Canvas(canvasBitmap)
                            canvas.drawColor(Color.WHITE)
                            canvas.drawBitmap(renderedBitmap, 0f, 0f, null)

                            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.FILL
                            }
                            val bmpW = canvasBitmap.width.toFloat()
                            val bmpH = canvasBitmap.height.toFloat()

                            for (box in pageBoxes) {
                                val r = (box.colorRgb.getOrNull(0) ?: 15).coerceIn(0, 255)
                                val g = (box.colorRgb.getOrNull(1) ?: 23).coerceIn(0, 255)
                                val b = (box.colorRgb.getOrNull(2) ?: 42).coerceIn(0, 255)
                                paint.color = Color.rgb(r, g, b)
                                canvas.drawRect(
                                    box.left * bmpW,
                                    box.top * bmpH,
                                    box.right * bmpW,
                                    box.bottom * bmpH,
                                    paint
                                )
                            }

                            val jpegBytes = ByteArrayOutputStream().use { baos ->
                                canvasBitmap.compress(Bitmap.CompressFormat.JPEG, 90, baos)
                                baos.toByteArray()
                            }
                            val pdImage = JPEGFactory.createFromByteArray(outDoc, jpegBytes)
                            val newPage = PDPage(PDRectangle(visualW, visualH))
                            outDoc.addPage(newPage)

                            PDPageContentStream(
                                outDoc,
                                newPage,
                                PDPageContentStream.AppendMode.OVERWRITE,
                                true,
                                true
                            ).use { cs ->
                                cs.drawImage(pdImage, 0f, 0f, visualW, visualH)
                            }
                        } finally {
                            if (canvasBitmap != null && !canvasBitmap.isRecycled) {
                                canvasBitmap.recycle()
                            }
                            if (renderedBitmap != null && !renderedBitmap.isRecycled) {
                                renderedBitmap.recycle()
                            }
                        }
                    }

                    outDoc.save(tempOutput)
                }
            }
        }
    }

    suspend fun applyCrop(
        context: Context,
        sourceUri: Uri,
        pageIndex: Int,
        applyToAllPages: Boolean,
        margins: PdfCropMargins,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val safeMargins = margins.clamped()
        require(!safeMargins.isEmpty()) { "Adjust at least one margin before cropping." }

        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Cropped"))

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            PDDocument.load(localFile).use { doc ->
                require(doc.numberOfPages > 0) { "PDF has no pages to crop." }
                val indices = if (applyToAllPages) {
                    (0 until doc.numberOfPages).toList()
                } else {
                    listOf(pageIndex.coerceIn(0, doc.numberOfPages - 1))
                }

                for (idx in indices) {
                    val page = doc.getPage(idx)
                    val media = page.mediaBox ?: PDRectangle.A4
                    val rawCrop = page.cropBox ?: media

                    val mediaX0 = minOf(media.lowerLeftX, media.upperRightX)
                    val mediaX1 = maxOf(media.lowerLeftX, media.upperRightX)
                    val mediaY0 = minOf(media.lowerLeftY, media.upperRightY)
                    val mediaY1 = maxOf(media.lowerLeftY, media.upperRightY)

                    val cropX0 = minOf(rawCrop.lowerLeftX, rawCrop.upperRightX)
                    val cropX1 = maxOf(rawCrop.lowerLeftX, rawCrop.upperRightX)
                    val cropY0 = minOf(rawCrop.lowerLeftY, rawCrop.upperRightY)
                    val cropY1 = maxOf(rawCrop.lowerLeftY, rawCrop.upperRightY)

                    val x0 = maxOf(mediaX0, cropX0)
                    val y0 = maxOf(mediaY0, cropY0)
                    val x1 = minOf(mediaX1, cropX1)
                    val y1 = minOf(mediaY1, cropY1)
                    val w = (x1 - x0).coerceAtLeast(1f)
                    val h = (y1 - y0).coerceAtLeast(1f)

                    val pageRot = ((page.rotation % 360) + 360) % 360
                    val (rawX0, rawY0, rawX1, rawY1) = when (pageRot) {
                        90 -> floatArrayOf(
                            x0 + safeMargins.top * w,
                            y0 + safeMargins.left * h,
                            x1 - safeMargins.bottom * w,
                            y1 - safeMargins.right * h
                        )
                        180 -> floatArrayOf(
                            x0 + safeMargins.right * w,
                            y0 + safeMargins.top * h,
                            x1 - safeMargins.left * w,
                            y1 - safeMargins.bottom * h
                        )
                        270 -> floatArrayOf(
                            x0 + safeMargins.bottom * w,
                            y0 + safeMargins.right * h,
                            x1 - safeMargins.top * w,
                            y1 - safeMargins.left * h
                        )
                        else -> floatArrayOf(
                            x0 + safeMargins.left * w,
                            y0 + safeMargins.bottom * h,
                            x1 - safeMargins.right * w,
                            y1 - safeMargins.top * h
                        )
                    }

                    val minSpan = 36f.coerceAtMost(minOf(w, h) * 0.5f)
                    val maxX0 = (x1 - minSpan).coerceAtLeast(x0)
                    val finalX0 = rawX0.coerceIn(x0, maxX0)
                    val minX1 = (finalX0 + minSpan).coerceAtMost(x1)
                    val finalX1 = rawX1.coerceIn(minX1, x1)

                    val maxY0 = (y1 - minSpan).coerceAtLeast(y0)
                    val finalY0 = rawY0.coerceIn(y0, maxY0)
                    val minY1 = (finalY0 + minSpan).coerceAtMost(y1)
                    val finalY1 = rawY1.coerceIn(minY1, y1)

                    val croppedRect = PDRectangle(
                        finalX0,
                        finalY0,
                        (finalX1 - finalX0).coerceAtLeast(1f),
                        (finalY1 - finalY0).coerceAtLeast(1f)
                    )
                    page.cropBox = croppedRect
                    page.mediaBox = croppedRect
                    page.trimBox = croppedRect
                    page.bleedBox = croppedRect
                }

                doc.save(tempOutput)
            }
        }
    }
}
