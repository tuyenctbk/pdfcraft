package com.example.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.pdf.PdfOutlineEntry
import com.example.ui.screens.PdfRendererController
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Modularized page cards, dual-page spread card, auto-scroll floating pill, reader dialogs,
 * and share/print helpers extracted from PdfViewerDialog.kt.
 */
@Composable
internal fun ViewerRenderedPageCard(
    rendererController: PdfRendererController,
    pageIndex: Int,
    totalPages: Int,
    targetWidthPx: Int,
    readingMode: ViewerReadingMode,
    pageColorFilter: ColorFilter?,
    outlineColor: Color,
    accentColor: Color,
    errorTextColor: Color,
    modifier: Modifier = Modifier
) {
    var pageBitmap by remember(rendererController, pageIndex, targetWidthPx) {
        mutableStateOf(rendererController.getCachedHighRes(pageIndex, targetWidthPx))
    }
    var isPageLoading by remember(rendererController, pageIndex, targetWidthPx) {
        mutableStateOf(pageBitmap == null)
    }

    LaunchedEffect(rendererController, pageIndex, targetWidthPx) {
        val cached = rendererController.getCachedHighRes(pageIndex, targetWidthPx)
        if (cached != null) {
            pageBitmap = cached
            isPageLoading = false
        } else {
            isPageLoading = true
            try {
                val (bmp, _) = rendererController.renderPage(
                    pageIndex = pageIndex,
                    targetWidthPx = targetWidthPx,
                    highRes = true
                )
                pageBitmap = bmp
            } catch (_: Throwable) {
                pageBitmap = null
            } finally {
                isPageLoading = false
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = when (readingMode) {
                ViewerReadingMode.DAY -> Color.White
                ViewerReadingMode.NIGHT -> Color(0xFF14181F)
                ViewerReadingMode.SEPIA -> Color(0xFFF6EFE2)
            }
        ),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, outlineColor),
        modifier = modifier
    ) {
        val bmp = pageBitmap
        when {
            bmp != null -> {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = stringResource(
                        R.string.viewer_page_of_total,
                        pageIndex + 1,
                        totalPages.coerceAtLeast(1)
                    ),
                    contentScale = ContentScale.Fit,
                    colorFilter = pageColorFilter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp)
                )
            }
            isPageLoading -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                ) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
            else -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .padding(16.dp)
                ) {
                    Text(
                        text = stringResource(R.string.preview_could_not_render),
                        color = errorTextColor
                    )
                }
            }
        }
    }
}

@Composable
internal fun ViewerDualSpreadCard(
    rendererController: PdfRendererController,
    leftPageIndex: Int,
    rightPageIndex: Int?,
    totalPages: Int,
    targetWidthPx: Int,
    readingMode: ViewerReadingMode,
    pageColorFilter: ColorFilter?,
    outlineColor: Color,
    accentColor: Color,
    errorTextColor: Color,
    modifier: Modifier = Modifier
) {
    val spreadWidth = (targetWidthPx * 0.68f).toInt().coerceIn(320, 1100)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ViewerRenderedPageCard(
            rendererController = rendererController,
            pageIndex = leftPageIndex,
            totalPages = totalPages,
            targetWidthPx = spreadWidth,
            readingMode = readingMode,
            pageColorFilter = pageColorFilter,
            outlineColor = outlineColor,
            accentColor = accentColor,
            errorTextColor = errorTextColor,
            modifier = Modifier.weight(1f)
        )
        if (rightPageIndex != null && rightPageIndex in 0 until totalPages) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(140.dp)
                    .background(outlineColor.copy(alpha = 0.55f))
            )
            ViewerRenderedPageCard(
                rendererController = rendererController,
                pageIndex = rightPageIndex,
                totalPages = totalPages,
                targetWidthPx = spreadWidth,
                readingMode = readingMode,
                pageColorFilter = pageColorFilter,
                outlineColor = outlineColor,
                accentColor = accentColor,
                errorTextColor = errorTextColor,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ViewerAutoScrollPill(
    isPlaying: Boolean,
    speedIndex: Int,
    onTogglePlay: () -> Unit,
    onCycleSpeed: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val speedLabel = when (speedIndex) {
        0 -> stringResource(R.string.viewer_autoscroll_slow)
        2 -> stringResource(R.string.viewer_autoscroll_fast)
        else -> stringResource(R.string.viewer_autoscroll_medium)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        shadowElevation = 6.dp,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.testTag("viewer_autoscroll_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = onTogglePlay,
                modifier = Modifier.testTag("viewer_autoscroll_toggle_play")
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) {
                        stringResource(R.string.viewer_autoscroll_pause)
                    } else {
                        stringResource(R.string.viewer_autoscroll_play)
                    },
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Surface(
                onClick = onCycleSpeed,
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.testTag("viewer_autoscroll_speed_btn")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = speedLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("viewer_autoscroll_close")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun ViewerBookmarksDialog(
    bookmarks: Set<Int>,
    currentPageIndex: Int,
    totalPages: Int,
    onSelectPage: (Int) -> Unit,
    onRemoveBookmark: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sortedBookmarks = remember(bookmarks) { bookmarks.sorted() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Bookmarks,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(stringResource(R.string.viewer_bookmarks_count, sortedBookmarks.size)) },
        text = {
            if (sortedBookmarks.isEmpty()) {
                Text(
                    text = stringResource(R.string.viewer_bookmarks_empty),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                ) {
                    items(sortedBookmarks) { bookmarkedPage ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (bookmarkedPage == currentPageIndex) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPage(bookmarkedPage) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.viewer_page_of_total,
                                            bookmarkedPage + 1,
                                            totalPages.coerceAtLeast(1)
                                        ),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                IconButton(onClick = { onRemoveBookmark(bookmarkedPage) }) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.viewer_bookmark_remove),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
internal fun ViewerOutlineDialog(
    outlineEntries: List<PdfOutlineEntry>,
    isLoading: Boolean,
    currentPageIndex: Int,
    onSelectPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val activeChapterIdx = remember(outlineEntries, currentPageIndex) {
        outlineEntries.indexOfLast { it.pageIndex <= currentPageIndex }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(stringResource(R.string.viewer_outline_title)) },
        text = {
            when {
                isLoading -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxWidth().height(120.dp)
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                outlineEntries.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.viewer_outline_empty),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                else -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().height(280.dp)
                    ) {
                        items(outlineEntries.size) { idx ->
                            val entry = outlineEntries[idx]
                            val isCurrentChapter = idx == activeChapterIdx
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isCurrentChapter) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isCurrentChapter) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectPage(entry.pageIndex) }
                                    .testTag("viewer_outline_entry_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(
                                        start = (12 + entry.depth.coerceAtMost(3) * 14).dp,
                                        end = 12.dp,
                                        top = 10.dp,
                                        bottom = 10.dp
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = entry.title,
                                        fontSize = if (entry.depth == 0) 13.sp else 12.sp,
                                        fontWeight = if (isCurrentChapter || entry.depth == 0) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrentChapter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.viewer_outline_page_short, entry.pageIndex + 1),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

@Composable
internal fun ViewerJumpToPageDialog(
    currentPageIndex: Int,
    totalPages: Int,
    onJumpToPage: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var pageInput by remember(currentPageIndex) { mutableStateOf((currentPageIndex + 1).toString()) }
    val parsedPage = pageInput.toIntOrNull()
    val isValidPage = parsedPage != null && parsedPage in 1..totalPages.coerceAtLeast(1)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.viewer_jump_page_title)) },
        text = {
            OutlinedTextField(
                value = pageInput,
                onValueChange = { input -> pageInput = input.filter { it.isDigit() } },
                label = {
                    Text(
                        stringResource(
                            R.string.viewer_jump_page_hint,
                            totalPages.coerceAtLeast(1)
                        )
                    )
                },
                isError = pageInput.isNotEmpty() && !isValidPage,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().testTag("viewer_jump_page_input")
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedPage != null && isValidPage) {
                        onJumpToPage(parsedPage - 1)
                    }
                },
                enabled = isValidPage
            ) {
                Text(stringResource(R.string.viewer_action_go))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

internal suspend fun extractSinglePageText(file: File, pageNumber1Based: Int): String = withContext(Dispatchers.IO) {
    try {
        PDDocument.load(file).use { doc ->
            val stripper = PDFTextStripper().apply {
                startPage = pageNumber1Based
                endPage = pageNumber1Based
            }
            stripper.getText(doc).trim()
        }
    } catch (_: Throwable) {
        ""
    }
}

internal fun sharePdfFile(context: Context, file: File) {
    if (!file.exists()) {
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.picker_error_reading_file),
            android.widget.Toast.LENGTH_SHORT
        ).show()
        return
    }
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, file.name).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (t: Throwable) {
        android.util.Log.e("PdfViewerDialog", "Share error: ${t.localizedMessage}")
    }
}

internal fun printPdfFile(context: Context, file: File) {
    if (!file.exists()) {
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.picker_error_reading_file),
            android.widget.Toast.LENGTH_SHORT
        ).show()
        return
    }
    try {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val jobName = "PDFCraft_${file.nameWithoutExtension}"
        printManager.print(
            jobName,
            object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes?,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback?,
                    extras: Bundle?
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback?.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder(file.name)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build()
                    callback?.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor?,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback?
                ) {
                    if (destination == null) {
                        callback?.onWriteFailed(context.getString(R.string.viewer_print_no_destination))
                        return
                    }
                    try {
                        FileInputStream(file).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        }
                        callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback?.onWriteFailed(e.localizedMessage)
                    }
                }
            },
            null
        )
    } catch (t: Throwable) {
        android.util.Log.e("PdfViewerDialog", "Print error: ${t.localizedMessage}")
    }
}
