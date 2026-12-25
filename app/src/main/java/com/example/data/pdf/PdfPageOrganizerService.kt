package com.example.data.pdf

import android.content.Context
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class BlankPageStyle {
    BLANK,
    LINED,
    GRID
}

/**
 * Represents a single page slot inside the Visual Page Organizer studio.
 * Can reference any page from one or more source PDFs, or an inserted Blank/Lined/Grid page.
 */
data class OrganizerPageItem(
    val id: String = UUID.randomUUID().toString(),
    val sourceFile: File? = null,
    val sourcePageIndex: Int = 0,
    val rotationDegrees: Int = 0,
    val isBlankPage: Boolean = false,
    val blankStyle: BlankPageStyle = BlankPageStyle.BLANK,
    val sourceLabel: String = ""
) {
    val normalizedRotation: Int
        get() = ((((rotationDegrees / 90) * 90) % 360) + 360) % 360
}

/**
 * Modularized Visual Page Organizer engine.
 * Rebuilds a clean output PDF from an arbitrary sequence of reordered, duplicated,
 * independently rotated, cross-document, and newly inserted blank/lined/grid pages.
 */
object PdfPageOrganizerService {

    suspend fun organizePages(
        context: Context,
        items: List<OrganizerPageItem>,
        outputFileName: String
    ): File = withContext(Dispatchers.IO) {
        require(items.isNotEmpty()) { "At least one page is required to build a PDF." }

        val outputDir = File(context.filesDir, "exports").apply { mkdirs() }
        val outputFile = File(
            outputDir,
            PdfEngine.sanitizeOutputFileName(outputFileName, "PDFCraft_Organized")
        )

        PdfEngine.writeAtomically(outputFile) { tempOutput ->
            val openSourceDocs = linkedMapOf<String, PDDocument>()
            try {
                // Open every distinct source PDF once and keep open until outDoc.save() completes
                for (item in items) {
                    if (item.isBlankPage) continue
                    val src = item.sourceFile
                        ?: throw IllegalArgumentException("Missing source PDF reference for page slot.")
                    if (!src.exists()) {
                        throw IllegalArgumentException("Source PDF is no longer available: ${src.name}")
                    }
                    if (!openSourceDocs.containsKey(src.absolutePath)) {
                        openSourceDocs[src.absolutePath] = PDDocument.load(src)
                    }
                }

                // Pick a sensible visual reference page size for inserted blank pages (matches first real page or A4)
                var referenceRect: PDRectangle = PDRectangle.A4
                for (item in items) {
                    val src = item.sourceFile ?: continue
                    if (!item.isBlankPage) {
                        val srcDoc = openSourceDocs[src.absolutePath]
                        if (srcDoc != null && item.sourcePageIndex in 0 until srcDoc.numberOfPages) {
                            val refPage = srcDoc.getPage(item.sourcePageIndex)
                            val rawBox = refPage.cropBox ?: refPage.mediaBox ?: PDRectangle.A4
                            val refRot = ((refPage.rotation % 360) + 360) % 360
                            referenceRect = if (refRot == 90 || refRot == 270) {
                                PDRectangle(rawBox.height, rawBox.width)
                            } else {
                                PDRectangle(rawBox.width, rawBox.height)
                            }
                            break
                        }
                    }
                }

                PDDocument().use { outDoc ->
                    for (item in items) {
                        if (item.isBlankPage || item.sourceFile == null) {
                            val blankPage = PDPage(
                                PDRectangle(referenceRect.width, referenceRect.height)
                            )
                            if (item.normalizedRotation != 0) {
                                blankPage.rotation = item.normalizedRotation
                            }
                            outDoc.addPage(blankPage)
                            drawBlankPageStyle(outDoc, blankPage, item.blankStyle)
                        } else {
                            val srcDoc = openSourceDocs[item.sourceFile.absolutePath]
                                ?: throw IllegalArgumentException("Source PDF could not be loaded: ${item.sourceFile.name}")
                            if (item.sourcePageIndex !in 0 until srcDoc.numberOfPages) {
                                throw IllegalArgumentException(
                                    "Page ${item.sourcePageIndex + 1} is out of bounds for ${item.sourceFile.name}."
                                )
                            }
                            val srcPage = srcDoc.getPage(item.sourcePageIndex)
                            val imported = outDoc.importPage(srcPage)
                            if (srcPage.resources != null && !imported.cosObject.containsKey(COSName.RESOURCES)) {
                                imported.resources = srcPage.resources
                            }
                            val baseRot = ((srcPage.rotation % 360) + 360) % 360
                            val finalRot = (baseRot + item.normalizedRotation) % 360
                            imported.rotation = finalRot
                        }
                    }
                    require(outDoc.numberOfPages > 0) { "No valid pages were exported." }
                    outDoc.save(tempOutput)
                }
            } finally {
                openSourceDocs.values.forEach { doc ->
                    try {
                        doc.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun drawBlankPageStyle(
        doc: PDDocument,
        page: PDPage,
        style: BlankPageStyle
    ) {
        val box = page.mediaBox ?: PDRectangle.A4
        val w = box.width.coerceAtLeast(1f)
        val h = box.height.coerceAtLeast(1f)

        PDPageContentStream(
            doc,
            page,
            PDPageContentStream.AppendMode.OVERWRITE,
            true,
            true
        ).use { cs ->
            // Pure white page backdrop
            cs.setNonStrokingColor(1f, 1f, 1f)
            cs.addRect(0f, 0f, w, h)
            cs.fill()

            when (style) {
                BlankPageStyle.BLANK -> Unit
                BlankPageStyle.LINED -> {
                    val marginX = minOf(48f, w * 0.12f)
                    val topMargin = minOf(64f, h * 0.15f)
                    val bottomMargin = minOf(54f, h * 0.12f)
                    val lineSpacing = 24f

                    if (w > marginX * 2f + 24f && h > topMargin + bottomMargin + lineSpacing) {
                        // Subtle margin rule on left
                        cs.setStrokingColor(0.94f, 0.72f, 0.72f)
                        cs.setLineWidth(0.75f)
                        cs.moveTo(marginX + 12f, bottomMargin)
                        cs.lineTo(marginX + 12f, (h - topMargin + 10f).coerceAtMost(h - 4f))
                        cs.stroke()

                        // Soft horizontal notebook lines
                        cs.setStrokingColor(0.80f, 0.85f, 0.90f)
                        cs.setLineWidth(0.6f)
                        var y = h - topMargin
                        while (y >= bottomMargin) {
                            cs.moveTo(marginX, y)
                            cs.lineTo(w - marginX, y)
                            cs.stroke()
                            y -= lineSpacing
                        }
                    }
                }
                BlankPageStyle.GRID -> {
                    val margin = minOf(36f, minOf(w, h) * 0.10f)
                    val step = 20f
                    if (w > margin * 2f + step && h > margin * 2f + step) {
                        cs.setStrokingColor(0.84f, 0.88f, 0.92f)
                        cs.setLineWidth(0.5f)

                        var x = margin
                        while (x <= w - margin) {
                            cs.moveTo(x, margin)
                            cs.lineTo(x, h - margin)
                            cs.stroke()
                            x += step
                        }
                        var y = margin
                        while (y <= h - margin) {
                            cs.moveTo(margin, y)
                            cs.lineTo(w - margin, y)
                            cs.stroke()
                            y += step
                        }
                    }
                }
            }
        }
    }
}
