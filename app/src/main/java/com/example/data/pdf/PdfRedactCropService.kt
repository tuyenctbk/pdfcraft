package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
        val l = minOf(left, right).coerceIn(0f, 0.98f)
        val r = maxOf(left, right).coerceIn(l + 0.02f, 1f)
        val t = minOf(top, bottom).coerceIn(0f, 0.985f)
        val b = maxOf(top, bottom).coerceIn(t + 0.015f, 1f)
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
 * Normalized visual top-left crop margins (0f..0.45f) trimmed from each edge.
 */
data class PdfCropMargins(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
) {
    fun clamped(): PdfCropMargins {
        var l = left.coerceIn(0f, 0.45f)
        var r = right.coerceIn(0f, 0.45f)
        var t = top.coerceIn(0f, 0.45f)
        var b = bottom.coerceIn(0f, 0.45f)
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

    fun isEmpty(): Boolean = left <= 0.001f && top <= 0.001f && right <= 0.001f && bottom <= 0.001f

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
 * 1. Irreversible privacy redaction — flattens redacted pages into raster images with opaque
 *    blackout rectangles so underlying text and vector content cannot be selected or recovered,
 *    while preserving unredacted pages losslessly.
 * 2. Rotation-aware visual page cropping — updates both CropBox and MediaBox cleanly.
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

        PDDocument.load(localFile).use { doc ->
            require(doc.numberOfPages > 0) { "PDF has no pages to redact." }
            val renderer = PDFRenderer(doc)

            // Collect target indices in descending or snapshot order so page replacement is stable
            val targetIndices = grouped.keys
                .filter { it in 0 until doc.numberOfPages }
                .sorted()

            for (pageIdx in targetIndices) {
                val pageBoxes = grouped[pageIdx].orEmpty()
                if (pageBoxes.isEmpty()) continue

                val oldPage = doc.getPage(pageIdx)
                val cropBox = oldPage.cropBox ?: oldPage.mediaBox
                val pageRot = ((oldPage.rotation % 360) + 360) % 360
                val visualW = if (pageRot == 90 || pageRot == 270) cropBox.height else cropBox.width
                val visualH = if (pageRot == 90 || pageRot == 270) cropBox.width else cropBox.height

                var renderedBitmap: Bitmap? = null
                var mutableBitmap: Bitmap? = null
                try {
                    // Render at 160 DPI for crisp readability while staying memory-safe
                    renderedBitmap = renderer.renderImageWithDPI(pageIdx, 160f, ImageType.RGB)
                    mutableBitmap = if (renderedBitmap.isMutable && renderedBitmap.config == Bitmap.Config.ARGB_8888) {
                        renderedBitmap
                    } else {
                        renderedBitmap.copy(Bitmap.Config.ARGB_8888, true)
                    }

                    val canvas = Canvas(mutableBitmap)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.FILL
                    }
                    val bmpW = mutableBitmap.width.toFloat()
                    val bmpH = mutableBitmap.height.toFloat()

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

                    val newPage = PDPage(PDRectangle(visualW, visualH))
                    val pdImage = try {
                        JPEGFactory.createFromImage(doc, mutableBitmap, 0.90f)
                    } catch (_: Exception) {
                        LosslessFactory.createFromImage(doc, mutableBitmap)
                    }

                    PDPageContentStream(
                        doc,
                        newPage,
                        PDPageContentStream.AppendMode.OVERWRITE,
                        true,
                        true
                    ).use { cs ->
                        cs.drawImage(pdImage, 0f, 0f, visualW, visualH)
                    }

                    doc.pages.insertBefore(newPage, oldPage)
                    doc.pages.remove(oldPage)
                } finally {
                    if (mutableBitmap != null && mutableBitmap !== renderedBitmap && !mutableBitmap.isRecycled) {
                        mutableBitmap.recycle()
                    }
                    if (renderedBitmap != null && !renderedBitmap.isRecycled) {
                        renderedBitmap.recycle()
                    }
                }
            }

            doc.save(outputFile)
        }
        outputFile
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

        PDDocument.load(localFile).use { doc ->
            require(doc.numberOfPages > 0) { "PDF has no pages to crop." }
            val indices = if (applyToAllPages) {
                (0 until doc.numberOfPages).toList()
            } else {
                listOf(pageIndex.coerceIn(0, doc.numberOfPages - 1))
            }

            for (idx in indices) {
                val page = doc.getPage(idx)
                val baseBox = page.cropBox ?: page.mediaBox
                val x0 = baseBox.lowerLeftX
                val y0 = baseBox.lowerLeftY
                val w = baseBox.width
                val h = baseBox.height
                val x1 = x0 + w
                val y1 = y0 + h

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
                val finalX0 = rawX0.coerceIn(x0, x1 - minSpan)
                val finalX1 = rawX1.coerceIn(finalX0 + minSpan, x1)
                val finalY0 = rawY0.coerceIn(y0, y1 - minSpan)
                val finalY1 = rawY1.coerceIn(finalY0 + minSpan, y1)

                val croppedRect = PDRectangle(finalX0, finalY0, finalX1 - finalX0, finalY1 - finalY0)
                page.cropBox = croppedRect
                page.mediaBox = croppedRect
                page.trimBox = croppedRect
                page.bleedBox = croppedRect
            }

            doc.save(outputFile)
        }
        outputFile
    }
}
