package com.example.data.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Modularized service for permanently flattening form-filling annotations
 * (text, dates, checkmarks, cross marks, and translucent highlight bars) onto PDF pages.
 */
object PdfFormAnnotationService {

    suspend fun applyFormAnnotations(
        context: Context,
        sourceUri: Uri,
        annotations: List<PdfFormAnnotation>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        require(annotations.isNotEmpty()) { "At least one annotation is required." }
        val localFile = PdfEngine.getLocalFileFromUri(context, sourceUri)
        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(outputDir, PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Filled"))

        fun toSafeWinAnsi(raw: String): String {
            val sb = StringBuilder(raw.length)
            for (ch in raw) {
                if (ch.code in 32..126 || ch.code in 160..255) {
                    sb.append(ch)
                } else if (ch == '\t') {
                    sb.append("    ")
                } else {
                    sb.append('?')
                }
            }
            return sb.toString()
        }

        PDDocument.load(localFile).use { doc ->
            require(doc.numberOfPages > 0) { "PDF has no pages to annotate." }
            val byPage = annotations.groupBy { it.pageIndex }
            val fontRegular = PDType1Font.HELVETICA
            val fontBold = PDType1Font.HELVETICA_BOLD

            for ((pageIdx, pageAnnotations) in byPage) {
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

                    for (ann in pageAnnotations) {
                        val cx = visualW * ann.normalizedX.coerceIn(0.02f, 0.98f)
                        val cy = visualH * (1f - ann.normalizedY.coerceIn(0.02f, 0.98f))
                        val r = ((ann.colorRgb.getOrNull(0) ?: 15).coerceIn(0, 255)) / 255f
                        val g = ((ann.colorRgb.getOrNull(1) ?: 23).coerceIn(0, 255)) / 255f
                        val b = ((ann.colorRgb.getOrNull(2) ?: 42).coerceIn(0, 255)) / 255f
                        val ptSize = ann.fontSizePt.coerceIn(8f, 36f)

                        when (ann.type) {
                            PdfAnnotationType.HIGHLIGHT -> {
                                cs.saveGraphicsState()
                                val gs = PDExtendedGraphicsState().apply {
                                    nonStrokingAlphaConstant = 0.36f
                                }
                                cs.setGraphicsStateParameters(gs)
                                cs.setNonStrokingColor(r, g, b)
                                val rectW = (visualW * ann.highlightWidthFraction.coerceIn(0.08f, 0.85f)).coerceAtLeast(32f)
                                val rectH = (ptSize * 1.45f).coerceIn(12f, 54f)
                                val left = (cx - rectW / 2f).coerceIn(4f, (visualW - rectW - 4f).coerceAtLeast(4f))
                                val bottom = (cy - rectH / 2f).coerceIn(4f, (visualH - rectH - 4f).coerceAtLeast(4f))
                                cs.addRect(left, bottom, rectW, rectH)
                                cs.fill()
                                cs.restoreGraphicsState()
                            }

                            PdfAnnotationType.CHECKMARK -> {
                                cs.saveGraphicsState()
                                cs.setStrokingColor(r, g, b)
                                cs.setLineWidth((ptSize * 0.16f).coerceIn(1.6f, 5.5f))
                                cs.setLineCapStyle(1)
                                cs.setLineJoinStyle(1)
                                val s = ptSize * 0.58f
                                cs.moveTo(cx - s * 0.85f, cy + s * 0.05f)
                                cs.lineTo(cx - s * 0.15f, cy - s * 0.70f)
                                cs.lineTo(cx + s * 0.95f, cy + s * 0.78f)
                                cs.stroke()
                                cs.restoreGraphicsState()
                            }

                            PdfAnnotationType.CROSS -> {
                                cs.saveGraphicsState()
                                cs.setStrokingColor(r, g, b)
                                cs.setLineWidth((ptSize * 0.15f).coerceIn(1.6f, 5.0f))
                                cs.setLineCapStyle(1)
                                val s = ptSize * 0.48f
                                cs.moveTo(cx - s, cy - s)
                                cs.lineTo(cx + s, cy + s)
                                cs.moveTo(cx - s, cy + s)
                                cs.lineTo(cx + s, cy - s)
                                cs.stroke()
                                cs.restoreGraphicsState()
                            }

                            PdfAnnotationType.TEXT, PdfAnnotationType.DATE -> {
                                val rawLines = ann.text.split("\n").map { toSafeWinAnsi(it).trimEnd() }
                                if (rawLines.all { it.isBlank() }) continue
                                val font = if (ann.isBold || ann.type == PdfAnnotationType.DATE) fontBold else fontRegular
                                val lineHeight = ptSize * 1.25f
                                val maxLineWidth = rawLines.maxOfOrNull { line ->
                                    try {
                                        font.getStringWidth(line) / 1000f * ptSize
                                    } catch (_: Exception) {
                                        line.length * ptSize * 0.55f
                                    }
                                } ?: 0f
                                val totalBlockHeight = lineHeight * rawLines.size
                                val startX = (cx - maxLineWidth / 2f).coerceIn(6f, (visualW - maxLineWidth - 6f).coerceAtLeast(6f))
                                val topBaselineY = (cy + totalBlockHeight / 2f - ptSize * 0.82f)
                                    .coerceIn(6f + (rawLines.size - 1) * lineHeight, (visualH - 8f).coerceAtLeast(10f))

                                cs.saveGraphicsState()
                                cs.setNonStrokingColor(r, g, b)
                                cs.setFont(font, ptSize)
                                rawLines.forEachIndexed { lineIdx, line ->
                                    if (line.isNotEmpty()) {
                                        cs.beginText()
                                        cs.newLineAtOffset(startX, topBaselineY - lineIdx * lineHeight)
                                        try {
                                            cs.showText(line)
                                        } catch (_: Exception) {
                                            val asciiOnly = line.map { if (it.code in 32..126) it else '?' }.joinToString("")
                                            if (asciiOnly.isNotEmpty()) cs.showText(asciiOnly)
                                        }
                                        cs.endText()
                                    }
                                }
                                cs.restoreGraphicsState()
                            }
                        }
                    }

                    cs.restoreGraphicsState()
                }
            }

            doc.save(outputFile)
        }
        outputFile
    }
}
