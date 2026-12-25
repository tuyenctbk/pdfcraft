package com.example.data.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

enum class MarkupTool {
    PEN,
    HIGHLIGHTER,
    ARROW,
    BOX,
    ELLIPSE
}

/**
 * Normalized vector markup element drawn on a PDF page.
 * All coordinates in [points] are normalized (0f..1f) relative to the visual page bounds
 * (top-left origin), so rendering matches Compose Canvas preview across all page rotations.
 */
data class MarkupStroke(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int,
    val tool: MarkupTool,
    val points: List<Pair<Float, Float>>,
    val colorRgb: IntArray = intArrayOf(239, 68, 68),
    val strokeWidthPt: Float = 3.5f,
    val opacity: Float = 1f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MarkupStroke) return false
        return id == other.id &&
            pageIndex == other.pageIndex &&
            tool == other.tool &&
            points == other.points &&
            colorRgb.contentEquals(other.colorRgb) &&
            strokeWidthPt == other.strokeWidthPt &&
            opacity == other.opacity
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + pageIndex
        result = 31 * result + tool.hashCode()
        result = 31 * result + points.hashCode()
        result = 31 * result + colorRgb.contentHashCode()
        result = 31 * result + strokeWidthPt.hashCode()
        result = 31 * result + opacity.hashCode()
        return result
    }
}

/**
 * Modularized service for permanently embedding vector freehand ink, translucent highlighter
 * strokes, directional arrows, boxes, and ellipses onto PDF pages.
 */
object PdfMarkupService {

    private const val BEZIER_KAPPA = 0.55228475f

    suspend fun applyMarkups(
        context: Context,
        sourceUri: Uri,
        strokes: List<MarkupStroke>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        val validStrokes = strokes.filter { it.points.isNotEmpty() }
        require(validStrokes.isNotEmpty()) { "At least one markup stroke is required." }

        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(
            outputDir,
            PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Markup")
        )

        PDDocument.load(localFile).use { doc ->
            require(doc.numberOfPages > 0) { "PDF has no pages to annotate." }
            val byPage = validStrokes.groupBy { it.pageIndex }

            for ((pageIdx, pageStrokes) in byPage) {
                if (pageIdx !in 0 until doc.numberOfPages) continue
                val page = doc.getPage(pageIdx)
                val box = page.cropBox ?: page.mediaBox
                val pageRot = ((page.rotation % 360) + 360) % 360
                val visualW = if (pageRot == 90 || pageRot == 270) box.height else box.width
                val visualH = if (pageRot == 90 || pageRot == 270) box.width else box.height

                val visualMatrix = when (pageRot) {
                    90 -> Matrix.getRotateInstance(
                        Math.toRadians(90.0),
                        box.lowerLeftX + box.width,
                        box.lowerLeftY
                    )
                    180 -> Matrix.getRotateInstance(
                        Math.toRadians(180.0),
                        box.lowerLeftX + box.width,
                        box.lowerLeftY + box.height
                    )
                    270 -> Matrix.getRotateInstance(
                        Math.toRadians(-90.0),
                        box.lowerLeftX,
                        box.lowerLeftY + box.height
                    )
                    else -> Matrix.getTranslateInstance(
                        box.lowerLeftX,
                        box.lowerLeftY
                    )
                }

                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    cs.saveGraphicsState()
                    cs.transform(visualMatrix)

                    for (stroke in pageStrokes) {
                        val r = ((stroke.colorRgb.getOrNull(0) ?: 239).coerceIn(0, 255)) / 255f
                        val g = ((stroke.colorRgb.getOrNull(1) ?: 68).coerceIn(0, 255)) / 255f
                        val b = ((stroke.colorRgb.getOrNull(2) ?: 68).coerceIn(0, 255)) / 255f
                        val alpha = stroke.opacity.coerceIn(
                            0.1f,
                            if (stroke.tool == MarkupTool.HIGHLIGHTER) 0.45f else 1f
                        )
                        val lineWidth = stroke.strokeWidthPt.coerceIn(1f, 36f)

                        cs.saveGraphicsState()
                        val gs = PDExtendedGraphicsState().apply {
                            strokingAlphaConstant = alpha
                            nonStrokingAlphaConstant = alpha
                        }
                        cs.setGraphicsStateParameters(gs)
                        cs.setStrokingColor(r, g, b)
                        cs.setNonStrokingColor(r, g, b)
                        cs.setLineWidth(lineWidth)
                        cs.setLineCapStyle(1) // Round cap
                        cs.setLineJoinStyle(1) // Round join

                        fun toPdfPoint(pt: Pair<Float, Float>): Pair<Float, Float> {
                            val x = visualW * pt.first.coerceIn(0f, 1f)
                            val y = visualH * (1f - pt.second.coerceIn(0f, 1f))
                            return x to y
                        }

                        when (stroke.tool) {
                            MarkupTool.PEN, MarkupTool.HIGHLIGHTER -> {
                                val first = toPdfPoint(stroke.points.first())
                                if (stroke.points.size == 1) {
                                    // Draw a clean dot/tap mark
                                    drawEllipse(
                                        cs = cs,
                                        cx = first.first,
                                        cy = first.second,
                                        rx = lineWidth / 2f,
                                        ry = lineWidth / 2f,
                                        fill = true
                                    )
                                } else {
                                    cs.moveTo(first.first, first.second)
                                    for (i in 1 until stroke.points.size) {
                                        val pt = toPdfPoint(stroke.points[i])
                                        cs.lineTo(pt.first, pt.second)
                                    }
                                    cs.stroke()
                                }
                            }

                            MarkupTool.ARROW -> {
                                if (stroke.points.size >= 2) {
                                    val start = toPdfPoint(stroke.points.first())
                                    val end = toPdfPoint(stroke.points.last())
                                    cs.moveTo(start.first, start.second)
                                    cs.lineTo(end.first, end.second)
                                    cs.stroke()

                                    val angle = atan2(
                                        (end.second - start.second).toDouble(),
                                        (end.first - start.first).toDouble()
                                    )
                                    val headLength = (lineWidth * 3.8f).coerceIn(10f, 36f)
                                    val spread = Math.toRadians(28.0)

                                    val wing1X = end.first - (headLength * cos(angle - spread)).toFloat()
                                    val wing1Y = end.second - (headLength * sin(angle - spread)).toFloat()
                                    val wing2X = end.first - (headLength * cos(angle + spread)).toFloat()
                                    val wing2Y = end.second - (headLength * sin(angle + spread)).toFloat()

                                    cs.moveTo(wing1X, wing1Y)
                                    cs.lineTo(end.first, end.second)
                                    cs.lineTo(wing2X, wing2Y)
                                    cs.stroke()
                                }
                            }

                            MarkupTool.BOX -> {
                                if (stroke.points.size >= 2) {
                                    val p1 = toPdfPoint(stroke.points.first())
                                    val p2 = toPdfPoint(stroke.points.last())
                                    val left = minOf(p1.first, p2.first)
                                    val bottom = minOf(p1.second, p2.second)
                                    val w = kotlin.math.abs(p2.first - p1.first)
                                    val h = kotlin.math.abs(p2.second - p1.second)
                                    if (w > 1f && h > 1f) {
                                        cs.addRect(left, bottom, w, h)
                                        cs.stroke()
                                    }
                                }
                            }

                            MarkupTool.ELLIPSE -> {
                                if (stroke.points.size >= 2) {
                                    val p1 = toPdfPoint(stroke.points.first())
                                    val p2 = toPdfPoint(stroke.points.last())
                                    val cx = (p1.first + p2.first) / 2f
                                    val cy = (p1.second + p2.second) / 2f
                                    val rx = kotlin.math.abs(p2.first - p1.first) / 2f
                                    val ry = kotlin.math.abs(p2.second - p1.second) / 2f
                                    if (rx > 1f && ry > 1f) {
                                        drawEllipse(cs, cx, cy, rx, ry, fill = false)
                                    }
                                }
                            }
                        }
                        cs.restoreGraphicsState()
                    }
                    cs.restoreGraphicsState()
                }
            }
            doc.save(outputFile)
        }

        outputFile
    }

    private fun drawEllipse(
        cs: PDPageContentStream,
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        fill: Boolean
    ) {
        val ox = rx * BEZIER_KAPPA
        val oy = ry * BEZIER_KAPPA
        cs.moveTo(cx - rx, cy)
        cs.curveTo(cx - rx, cy + oy, cx - ox, cy + ry, cx, cy + ry)
        cs.curveTo(cx + ox, cy + ry, cx + rx, cy + oy, cx + rx, cy)
        cs.curveTo(cx + rx, cy - oy, cx + ox, cy - ry, cx, cy - ry)
        cs.curveTo(cx - ox, cy - ry, cx - rx, cy - oy, cx - rx, cy)
        cs.closePath()
        if (fill) cs.fill() else cs.stroke()
    }
}
