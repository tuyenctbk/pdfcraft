package com.example.ui.components

import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BrandingWatermark
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DashboardCustomize
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.PdfOperationType
import com.example.data.pdf.PdfEngine
import com.example.ui.screens.PdfPreviewOperationMode
import com.example.ui.screens.PdfPreviewScreenDialog
import com.example.ui.screens.PdfRendererController
import com.example.ui.util.ReaderProgressStore
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal enum class ViewerReadingMode {
    DAY,
    NIGHT,
    SEPIA
}

@Composable
fun PdfViewerDialog(
    file: File,
    onDismiss: () -> Unit,
    onSendToTool: ((File, PdfOperationType) -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val progressStore = remember(context) { ReaderProgressStore.getInstance(context) }

    var activeFile by remember(file) { mutableStateOf(file) }
    var totalPages by remember(activeFile) { mutableIntStateOf(0) }
    val initialSavedPage = remember(activeFile.absolutePath) {
        progressStore.getLastPageIndex(activeFile.absolutePath)
    }
    var currentPageIndex by remember(activeFile) { mutableIntStateOf(initialSavedPage) }
    var isInitializing by remember(activeFile) { mutableStateOf(true) }
    var isPasswordLocked by remember(activeFile) { mutableStateOf(false) }

    // Reading eye-comfort mode & layout mode (remembered across sessions)
    var readingMode by remember {
        mutableStateOf(
            progressStore.getSavedReadingModeName()?.let { saved ->
                ViewerReadingMode.entries.firstOrNull { it.name == saved }
            } ?: ViewerReadingMode.DAY
        )
    }
    var isVerticalScrollMode by remember {
        mutableStateOf(progressStore.isVerticalScrollMode())
    }
    var isDualPageMode by remember {
        mutableStateOf(progressStore.isDualPageMode())
    }
    var isAutoScrollVisible by remember { mutableStateOf(false) }
    var isAutoScrollPlaying by remember { mutableStateOf(false) }
    var autoScrollSpeedIndex by remember {
        mutableIntStateOf(progressStore.getAutoScrollSpeedIndex())
    }
    var isControlsVisible by remember { mutableStateOf(true) }

    // Resume-at-saved-page pill + bookmarks + outline + Go-to-Page dialog
    var resumedFromPage by remember(activeFile) { mutableStateOf<Int?>(null) }
    var bookmarks by remember(activeFile) {
        mutableStateOf(progressStore.getBookmarks(activeFile.absolutePath))
    }
    var outlineEntries by remember(activeFile) { mutableStateOf<List<com.example.data.pdf.PdfOutlineEntry>>(emptyList()) }
    var isOutlineLoading by remember(activeFile) { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showOutlineDialog by remember { mutableStateOf(false) }
    var showJumpToPageDialog by remember { mutableStateOf(false) }

    // Zoom & Pan state (reset whenever activeFile changes)
    var zoomScale by remember(activeFile.absolutePath) { mutableFloatStateOf(1f) }
    var panOffsetX by remember(activeFile.absolutePath) { mutableFloatStateOf(0f) }
    var panOffsetY by remember(activeFile.absolutePath) { mutableFloatStateOf(0f) }

    // Search state (reset whenever activeFile changes)
    var isSearchActive by remember(activeFile.absolutePath) { mutableStateOf(false) }
    var searchQuery by remember(activeFile.absolutePath) { mutableStateOf("") }
    var searchResults by remember(activeFile.absolutePath) { mutableStateOf<List<PdfEngine.PdfSearchResult>>(emptyList()) }
    var currentMatchIndex by remember(activeFile.absolutePath) { mutableIntStateOf(0) }
    var isSearching by remember(activeFile.absolutePath) { mutableStateOf(false) }

    // Offline Text-To-Speech (Read Aloud) state
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }
    var isTtsReady by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    var showThumbnailGridDialog by remember { mutableStateOf(false) }
    var sliderDragPage by remember(activeFile) { mutableStateOf<Float?>(null) }

    val rendererController = remember(activeFile.absolutePath, activeFile.lastModified()) {
        PdfRendererController(activeFile)
    }
    val renderWidthPx = remember(context) {
        val density = context.resources.displayMetrics.density
        (380 * density).toInt().coerceIn(360, 1600)
    }

    val latestPageIndex by rememberUpdatedState(currentPageIndex)
    val latestFilePath by rememberUpdatedState(activeFile.absolutePath)

    DisposableEffect(rendererController) {
        onDispose {
            // Only persist if this controller still matches the active file so switching files never clobbers the prior file's page
            if (rendererController.file.absolutePath == latestFilePath) {
                progressStore.saveLastPageIndex(rendererController.file.absolutePath, latestPageIndex)
            }
            CoroutineScope(Dispatchers.IO).launch {
                rendererController.close()
            }
        }
    }

    DisposableEffect(context) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var isDisposed = false
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (isDisposed) return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                engine?.language = Locale.getDefault()
                engine?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        if (!isDisposed) mainHandler.post { if (!isDisposed) isSpeaking = true }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (!isDisposed) mainHandler.post { if (!isDisposed) isSpeaking = false }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (!isDisposed) mainHandler.post { if (!isDisposed) isSpeaking = false }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (!isDisposed) mainHandler.post { if (!isDisposed) isSpeaking = false }
                    }
                })
                mainHandler.post { if (!isDisposed) isTtsReady = true }
            }
        }
        ttsEngine = engine
        onDispose {
            isDisposed = true
            try {
                engine?.stop()
                engine?.shutdown()
            } catch (_: Throwable) {}
        }
    }

    // Initialize renderer once per file and restore remembered reading position
    LaunchedEffect(rendererController) {
        isInitializing = true
        isPasswordLocked = false
        val count = try {
            rendererController.initialize()
        } catch (_: Throwable) {
            0
        }
        if (count <= 0) {
            val lockInfo = PdfEngine.inspectPdfLock(activeFile)
            isPasswordLocked = lockInfo.lockStatus == PdfEngine.PdfLockStatus.PASSWORD_REQUIRED
            totalPages = 0
        } else {
            totalPages = count
            val clampedSaved = initialSavedPage.coerceIn(0, count - 1)
            currentPageIndex = clampedSaved
            if (clampedSaved > 0) {
                resumedFromPage = clampedSaved
            }
        }
        isInitializing = false
    }

    LaunchedEffect(activeFile.absolutePath, isPasswordLocked) {
        if (!isPasswordLocked) {
            isOutlineLoading = true
            outlineEntries = PdfEngine.extractDocumentOutline(activeFile)
            isOutlineLoading = false
        } else {
            outlineEntries = emptyList()
            isOutlineLoading = false
        }
    }

    // Auto-dismiss the "Resumed at page X" notice after a few seconds
    LaunchedEffect(resumedFromPage) {
        if (resumedFromPage != null) {
            delay(4500)
            resumedFromPage = null
        }
    }

    // Persist reading position as the user reads and stop TTS if active on page change
    LaunchedEffect(activeFile.absolutePath, currentPageIndex, totalPages) {
        if (totalPages > 0) {
            progressStore.saveLastPageIndex(activeFile.absolutePath, currentPageIndex)
        }
        if (isSpeaking) {
            ttsEngine?.stop()
            isSpeaking = false
        }
    }

    val spreadCount = remember(totalPages, isDualPageMode) {
        if (isDualPageMode) ((totalPages + 1) / 2).coerceAtLeast(1) else totalPages.coerceAtLeast(1)
    }

    val pagerState = rememberPagerState(
        initialPage = (if (isDualPageMode) currentPageIndex / 2 else currentPageIndex).coerceIn(0, (spreadCount - 1).coerceAtLeast(0)),
        pageCount = { spreadCount }
    )
    val verticalListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (if (isDualPageMode) currentPageIndex / 2 else currentPageIndex).coerceIn(0, (spreadCount - 1).coerceAtLeast(0))
    )

    // Smooth continuous auto-scroll loop (pauses cleanly on user drag or end of document)
    LaunchedEffect(isAutoScrollPlaying, autoScrollSpeedIndex, isVerticalScrollMode, totalPages, isPasswordLocked) {
        if (!isAutoScrollPlaying || !isVerticalScrollMode || totalPages <= 0 || isPasswordLocked) return@LaunchedEffect
        val pixelsPerFrame = when (autoScrollSpeedIndex) {
            0 -> 1.15f
            2 -> 4.2f
            else -> 2.35f
        }
        while (isAutoScrollPlaying) {
            if (verticalListState.isScrollInProgress) {
                delay(120)
                continue
            }
            if (!verticalListState.canScrollForward) {
                isAutoScrollPlaying = false
                break
            }
            verticalListState.dispatchRawDelta(pixelsPerFrame)
            delay(16L)
        }
    }

    // Keep Pager / LazyColumn synchronized with external page changes (slider, buttons, search, bookmarks)
    LaunchedEffect(currentPageIndex, totalPages, isVerticalScrollMode, isDualPageMode) {
        if (totalPages <= 0) return@LaunchedEffect
        val target = currentPageIndex.coerceIn(0, totalPages - 1)
        val slotTarget = if (isDualPageMode) (target / 2).coerceIn(0, spreadCount - 1) else target
        if (isVerticalScrollMode) {
            if (verticalListState.firstVisibleItemIndex != slotTarget && !isAutoScrollPlaying) {
                verticalListState.scrollToItem(slotTarget)
            }
        } else {
            if (pagerState.currentPage != slotTarget) {
                if (abs(pagerState.currentPage - slotTarget) == 1) {
                    pagerState.animateScrollToPage(slotTarget)
                } else {
                    pagerState.scrollToPage(slotTarget)
                }
            }
        }
    }

    // Sync user swipe in HorizontalPager back to currentPageIndex
    LaunchedEffect(pagerState, isVerticalScrollMode, isDualPageMode, totalPages) {
        if (!isVerticalScrollMode && totalPages > 0) {
            snapshotFlow { pagerState.settledPage }
                .distinctUntilChanged()
                .collect { slot ->
                    val mappedPage = (if (isDualPageMode) slot * 2 else slot).coerceIn(0, totalPages - 1)
                    if (mappedPage != currentPageIndex && (!isDualPageMode || currentPageIndex / 2 != slot)) {
                        currentPageIndex = mappedPage
                        zoomScale = 1f
                        panOffsetX = 0f
                        panOffsetY = 0f
                    }
                }
        }
    }

    // Sync user scrolling in Vertical Scroll mode back to currentPageIndex
    LaunchedEffect(verticalListState, isVerticalScrollMode, isDualPageMode, totalPages) {
        if (isVerticalScrollMode && totalPages > 0) {
            snapshotFlow { verticalListState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .collect { slot ->
                    val mappedPage = (if (isDualPageMode) slot * 2 else slot).coerceIn(0, totalPages - 1)
                    if (mappedPage != currentPageIndex && (!isDualPageMode || currentPageIndex / 2 != slot)) {
                        currentPageIndex = mappedPage
                    }
                }
        }
    }

    // Pre-warm adjacent pages matching active single/dual-page render width
    LaunchedEffect(rendererController, currentPageIndex, totalPages, isDualPageMode) {
        if (totalPages <= 0) return@LaunchedEffect
        val effectiveRenderWidth = if (isDualPageMode) {
            (renderWidthPx * 0.68f).toInt().coerceIn(320, 1100)
        } else {
            renderWidthPx
        }
        val targets = if (isDualPageMode) {
            val spreadStart = (currentPageIndex / 2) * 2
            listOf(spreadStart + 2, spreadStart + 3, spreadStart - 2, spreadStart - 1)
        } else {
            listOf(currentPageIndex + 1, currentPageIndex - 1)
        }
        targets.forEach { adj ->
            if (adj in 0 until totalPages && rendererController.getCachedHighRes(adj, effectiveRenderWidth) == null) {
                rendererController.renderPage(adj, effectiveRenderWidth, highRes = true)
            }
        }
    }

    LaunchedEffect(activeFile, searchQuery) {
        if (searchQuery.isBlank()) {
            searchResults = emptyList()
            currentMatchIndex = 0
            isSearching = false
        } else {
            delay(250)
            isSearching = true
            val results = PdfEngine.searchTextInPdf(activeFile, searchQuery)
            searchResults = results
            currentMatchIndex = 0
            isSearching = false
            if (results.isNotEmpty()) {
                isAutoScrollPlaying = false
                currentPageIndex = results[0].pageIndex
            }
        }
    }

    val pageColorFilter: ColorFilter? = remember(readingMode) {
        when (readingMode) {
            ViewerReadingMode.DAY -> null
            ViewerReadingMode.NIGHT -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        -0.88f, 0f, 0f, 0f, 245f,
                        0f, -0.88f, 0f, 0f, 245f,
                        0f, 0f, -0.85f, 0f, 248f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            ViewerReadingMode.SEPIA -> ColorFilter.colorMatrix(
                ColorMatrix(
                    floatArrayOf(
                        0.96f, 0.04f, 0f, 0f, 8f,
                        0.02f, 0.90f, 0.02f, 0f, 4f,
                        0f, 0.04f, 0.76f, 0f, -12f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val colorScheme = MaterialTheme.colorScheme
        val isCurrentPageBookmarked = currentPageIndex in bookmarks

        Surface(
            color = colorScheme.background,
            modifier = Modifier.fillMaxSize().testTag("pdf_viewer_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header & Reading Toolbar (Collapsible via center tap for distraction-free reading)
                AnimatedVisibility(
                    visible = isControlsVisible || isSearchActive || isPasswordLocked,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Surface(
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp).fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                                    Text(
                                        text = activeFile.name,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${PdfEngine.formatFileSize(activeFile.length())} • ${
                                            stringResource(
                                                R.string.viewer_page_of_total,
                                                currentPageIndex + 1,
                                                totalPages.coerceAtLeast(1)
                                            )
                                        }",
                                        fontSize = 11.sp,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            bookmarks = progressStore.toggleBookmark(
                                                activeFile.absolutePath,
                                                currentPageIndex
                                            )
                                        },
                                        enabled = totalPages > 0,
                                        modifier = Modifier.testTag("viewer_bookmark_toggle")
                                    ) {
                                        Icon(
                                            imageVector = if (isCurrentPageBookmarked) {
                                                Icons.Default.Bookmark
                                            } else {
                                                Icons.Default.BookmarkBorder
                                            },
                                            contentDescription = if (isCurrentPageBookmarked) {
                                                stringResource(R.string.viewer_bookmark_remove)
                                            } else {
                                                stringResource(R.string.viewer_bookmark_add)
                                            },
                                            tint = if (isCurrentPageBookmarked) colorScheme.primary else colorScheme.onSurface
                                        )
                                    }

                                    IconButton(
                                        onClick = { showThumbnailGridDialog = true },
                                        enabled = !isPasswordLocked,
                                        modifier = Modifier.testTag("viewer_thumbnail_grid_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.GridView,
                                            contentDescription = stringResource(R.string.action_preview),
                                            tint = colorScheme.primary
                                        )
                                    }

                                    IconButton(
                                        onClick = { isSearchActive = !isSearchActive },
                                        enabled = !isPasswordLocked,
                                        modifier = Modifier.testTag("toggle_viewer_search")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Search,
                                            contentDescription = stringResource(R.string.preview_search_text_hint),
                                            tint = if (isSearchActive) colorScheme.primary else colorScheme.onSurface
                                        )
                                    }

                                    IconButton(
                                        onClick = { printPdfFile(context, activeFile) },
                                        modifier = Modifier.testTag("viewer_print_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Print,
                                            contentDescription = stringResource(R.string.viewer_print_pdf),
                                            tint = colorScheme.onSurface
                                        )
                                    }

                                    IconButton(
                                        onClick = { sharePdfFile(context, activeFile) },
                                        modifier = Modifier.testTag("viewer_share_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = stringResource(R.string.viewer_share_pdf),
                                            tint = colorScheme.onSurface
                                        )
                                    }

                                    IconButton(
                                        onClick = onDismiss,
                                        modifier = Modifier.testTag("close_viewer_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.action_close),
                                            tint = colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            // Layout Toggle, Bookmarks, Eye-Comfort Modes & Read Aloud Bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = isVerticalScrollMode,
                                    onClick = {
                                        val next = !isVerticalScrollMode
                                        isVerticalScrollMode = next
                                        progressStore.setVerticalScrollMode(next)
                                        if (!next) {
                                            isAutoScrollPlaying = false
                                        }
                                        zoomScale = 1f
                                        panOffsetX = 0f
                                        panOffsetY = 0f
                                    },
                                    label = {
                                        Text(
                                            text = if (isVerticalScrollMode) {
                                                stringResource(R.string.viewer_layout_scroll)
                                            } else {
                                                stringResource(R.string.viewer_layout_paged)
                                            },
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isVerticalScrollMode) {
                                                Icons.Default.SwapVert
                                            } else {
                                                Icons.Default.SwapHoriz
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("viewer_layout_toggle_chip")
                                )

                                FilterChip(
                                    selected = isDualPageMode,
                                    onClick = {
                                        val next = !isDualPageMode
                                        isDualPageMode = next
                                        progressStore.setDualPageMode(next)
                                        zoomScale = 1f
                                        panOffsetX = 0f
                                        panOffsetY = 0f
                                    },
                                    enabled = totalPages > 1 && !isPasswordLocked,
                                    label = {
                                        Text(
                                            text = if (isDualPageMode) {
                                                stringResource(R.string.viewer_layout_dual)
                                            } else {
                                                stringResource(R.string.viewer_layout_single)
                                            },
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("viewer_dual_page_chip")
                                )

                                FilterChip(
                                    selected = isAutoScrollVisible,
                                    onClick = {
                                        if (isAutoScrollVisible) {
                                            isAutoScrollPlaying = false
                                            isAutoScrollVisible = false
                                        } else {
                                            if (!isVerticalScrollMode) {
                                                isVerticalScrollMode = true
                                                progressStore.setVerticalScrollMode(true)
                                            }
                                            isAutoScrollVisible = true
                                            isAutoScrollPlaying = true
                                        }
                                    },
                                    enabled = totalPages > 1 && !isPasswordLocked,
                                    label = {
                                        Text(
                                            text = stringResource(R.string.viewer_autoscroll_label),
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (isAutoScrollPlaying) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("viewer_autoscroll_chip")
                                )

                                FilterChip(
                                    selected = bookmarks.isNotEmpty(),
                                    onClick = { showBookmarksDialog = true },
                                    label = {
                                        Text(
                                            stringResource(R.string.viewer_bookmarks_count, bookmarks.size),
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(14.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("viewer_bookmarks_chip")
                                )

                                FilterChip(
                                    selected = outlineEntries.isNotEmpty(),
                                    onClick = { showOutlineDialog = true },
                                    enabled = !isPasswordLocked,
                                    label = {
                                        Text(
                                            text = if (outlineEntries.isNotEmpty()) {
                                                stringResource(R.string.viewer_outline_count, outlineEntries.size)
                                            } else {
                                                stringResource(R.string.viewer_outline_label)
                                            },
                                            fontSize = 11.sp
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Filled.FormatListBulleted,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("viewer_outline_chip")
                                )

                                FilterChip(
                                    selected = readingMode == ViewerReadingMode.DAY,
                                    onClick = {
                                        readingMode = ViewerReadingMode.DAY
                                        progressStore.saveReadingModeName(ViewerReadingMode.DAY.name)
                                    },
                                    label = { Text(stringResource(R.string.viewer_mode_day), fontSize = 11.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Default.LightMode, contentDescription = null, modifier = Modifier.size(14.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    )
                                )
                                FilterChip(
                                    selected = readingMode == ViewerReadingMode.NIGHT,
                                    onClick = {
                                        readingMode = ViewerReadingMode.NIGHT
                                        progressStore.saveReadingModeName(ViewerReadingMode.NIGHT.name)
                                    },
                                    label = { Text(stringResource(R.string.viewer_mode_night), fontSize = 11.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Default.DarkMode, contentDescription = null, modifier = Modifier.size(14.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    )
                                )
                                FilterChip(
                                    selected = readingMode == ViewerReadingMode.SEPIA,
                                    onClick = {
                                        readingMode = ViewerReadingMode.SEPIA
                                        progressStore.saveReadingModeName(ViewerReadingMode.SEPIA.name)
                                    },
                                    label = { Text(stringResource(R.string.viewer_mode_sepia), fontSize = 11.sp) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(14.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = colorScheme.primary,
                                        selectedLeadingIconColor = colorScheme.primary
                                    )
                                )

                                if (isTtsReady && !isPasswordLocked) {
                                    FilterChip(
                                        selected = isSpeaking,
                                        onClick = {
                                            if (isSpeaking) {
                                                ttsEngine?.stop()
                                                isSpeaking = false
                                            } else {
                                                coroutineScope.launch {
                                                    val pageText = extractSinglePageText(activeFile, currentPageIndex + 1)
                                                    if (pageText.isBlank()) {
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(R.string.viewer_read_aloud_empty),
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    } else {
                                                        val speakRes = ttsEngine?.speak(
                                                            pageText.take(3800),
                                                            TextToSpeech.QUEUE_FLUSH,
                                                            null,
                                                            "pdf_page_${currentPageIndex}"
                                                        )
                                                        if (speakRes == TextToSpeech.SUCCESS) {
                                                            isSpeaking = true
                                                        } else {
                                                            isSpeaking = false
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.viewer_read_aloud_error),
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = if (isSpeaking) {
                                                    stringResource(R.string.viewer_stop_reading)
                                                } else {
                                                    stringResource(R.string.viewer_read_aloud)
                                                },
                                                fontSize = 11.sp
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (isSpeaking) {
                                                    Icons.AutoMirrored.Filled.VolumeOff
                                                } else {
                                                    Icons.AutoMirrored.Filled.VolumeUp
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = colorScheme.primary.copy(alpha = 0.22f),
                                            selectedLabelColor = colorScheme.primary,
                                            selectedLeadingIconColor = colorScheme.primary
                                        )
                                    )
                                }
                            }

                            // Expandable Search Bar
                            AnimatedVisibility(visible = isSearchActive) {
                                Column(modifier = Modifier.padding(top = 10.dp)) {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        placeholder = {
                                            Text(
                                                stringResource(R.string.preview_search_text_hint),
                                                fontSize = 12.sp,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.Search,
                                                contentDescription = null,
                                                tint = colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        },
                                        trailingIcon = if (searchQuery.isNotEmpty()) {
                                            {
                                                IconButton(onClick = { searchQuery = "" }) {
                                                    Icon(
                                                        Icons.Default.Close,
                                                        contentDescription = stringResource(R.string.action_clear),
                                                        tint = colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        } else null,
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = colorScheme.primary,
                                            unfocusedBorderColor = colorScheme.outlineVariant,
                                            focusedContainerColor = colorScheme.background,
                                            unfocusedContainerColor = colorScheme.background,
                                            focusedTextColor = colorScheme.onSurface,
                                            unfocusedTextColor = colorScheme.onSurface
                                        ),
                                        modifier = Modifier.fillMaxWidth().testTag("pdf_search_input")
                                    )

                                    if (isSearching) {
                                        Text(
                                            stringResource(R.string.preview_searching),
                                            fontSize = 11.sp,
                                            color = colorScheme.primary,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    } else if (searchQuery.isNotBlank()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (searchResults.isEmpty()) {
                                                Text(
                                                    stringResource(R.string.preview_no_matches, searchQuery),
                                                    fontSize = 11.sp,
                                                    color = colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                val currentMatch = searchResults.getOrNull(currentMatchIndex)
                                                Text(
                                                    text = stringResource(
                                                        R.string.viewer_match_of_total,
                                                        currentMatchIndex + 1,
                                                        searchResults.size,
                                                        currentMatch?.pageNumber ?: 1
                                                    ),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colorScheme.primary
                                                )

                                                Row {
                                                    IconButton(
                                                        onClick = {
                                                            if (currentMatchIndex > 0) {
                                                                isAutoScrollPlaying = false
                                                                currentMatchIndex--
                                                                currentPageIndex = searchResults[currentMatchIndex].pageIndex
                                                            }
                                                        },
                                                        enabled = currentMatchIndex > 0,
                                                        modifier = Modifier.testTag("prev_search_match")
                                                    ) {
                                                        Icon(
                                                            Icons.Default.ChevronLeft,
                                                            contentDescription = stringResource(R.string.preview_action_previous),
                                                            tint = if (currentMatchIndex > 0) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                        )
                                                    }

                                                    IconButton(
                                                        onClick = {
                                                            if (currentMatchIndex < searchResults.size - 1) {
                                                                isAutoScrollPlaying = false
                                                                currentMatchIndex++
                                                                currentPageIndex = searchResults[currentMatchIndex].pageIndex
                                                            }
                                                        },
                                                        enabled = currentMatchIndex < searchResults.size - 1,
                                                        modifier = Modifier.testTag("next_search_match")
                                                    ) {
                                                        Icon(
                                                            Icons.Default.ChevronRight,
                                                            contentDescription = stringResource(R.string.preview_action_next),
                                                            tint = if (currentMatchIndex < searchResults.size - 1) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        val currentSnippet = searchResults.getOrNull(currentMatchIndex)?.snippet
                                        if (currentSnippet != null) {
                                            Text(
                                                text = currentSnippet,
                                                fontSize = 10.sp,
                                                color = colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Reader Canvas Viewport (Swipe Pager or Continuous Vertical Scroll)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds(),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isInitializing -> {
                            CircularProgressIndicator(color = colorScheme.primary)
                        }
                        isPasswordLocked -> {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = colorScheme.surface),
                                border = BorderStroke(1.dp, colorScheme.outlineVariant),
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .padding(24.dp)
                                    .fillMaxWidth()
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(28.dp)
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = colorScheme.errorContainer.copy(alpha = 0.5f),
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = null,
                                                tint = colorScheme.error,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = stringResource(R.string.unlock_viewer_cta),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        ),
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = stringResource(R.string.unlock_empty_desc),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = colorScheme.onSurfaceVariant
                                        ),
                                        textAlign = TextAlign.Center
                                    )
                                    if (onSendToTool != null) {
                                        Spacer(modifier = Modifier.height(20.dp))
                                        Button(
                                            onClick = { onSendToTool(activeFile, PdfOperationType.UNLOCK) },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("viewer_unlock_pdf_button")
                                        ) {
                                            Icon(Icons.Default.LockOpen, contentDescription = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.unlock_viewer_action),
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        totalPages > 0 -> {
                            val currentZoom by rememberUpdatedState(zoomScale)
                            val zoomGestureModifier = Modifier
                                .pointerInput(rendererController) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        var panUnlocked = false
                                        var cumulativePan = Offset.Zero
                                        val touchSlop = viewConfiguration.touchSlop
                                        do {
                                            val event = awaitPointerEvent()
                                            val pressedCount = event.changes.count { it.pressed }
                                            if (pressedCount >= 2) {
                                                val zoomChange = event.calculateZoom()
                                                val panChange = event.calculatePan()
                                                val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                                if (centroidSize > 0f || zoomChange != 1f) {
                                                    val newScale = (zoomScale * zoomChange).coerceIn(1f, 4.5f)
                                                    zoomScale = newScale
                                                    if (newScale > 1.02f) {
                                                        val maxPanX = size.width * 0.55f * (newScale - 1f)
                                                        val maxPanY = size.height * 0.55f * (newScale - 1f)
                                                        panOffsetX = (panOffsetX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                                        panOffsetY = (panOffsetY + panChange.y).coerceIn(-maxPanY, maxPanY)
                                                    } else {
                                                        panOffsetX = 0f
                                                        panOffsetY = 0f
                                                    }
                                                    event.changes.forEach {
                                                        if (it.positionChanged()) it.consume()
                                                    }
                                                }
                                            } else if (pressedCount == 1 && currentZoom > 1.02f) {
                                                // Only intercept single-finger drag after exceeding touch slop so single/double taps still work
                                                val panChange = event.calculatePan()
                                                if (!panUnlocked) {
                                                    cumulativePan += panChange
                                                    if (cumulativePan.getDistance() > touchSlop) {
                                                        panUnlocked = true
                                                    }
                                                }
                                                if (panUnlocked) {
                                                    val maxPanX = size.width * 0.55f * (zoomScale - 1f)
                                                    val maxPanY = size.height * 0.55f * (zoomScale - 1f)
                                                    panOffsetX = (panOffsetX + panChange.x).coerceIn(-maxPanX, maxPanX)
                                                    panOffsetY = (panOffsetY + panChange.y).coerceIn(-maxPanY, maxPanY)
                                                    event.changes.forEach {
                                                        if (it.positionChanged()) it.consume()
                                                    }
                                                }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                                .pointerInput(totalPages, isVerticalScrollMode, isDualPageMode) {
                                    detectTapGestures(
                                        onDoubleTap = {
                                            if (zoomScale > 1.2f) {
                                                zoomScale = 1f
                                                panOffsetX = 0f
                                                panOffsetY = 0f
                                            } else {
                                                zoomScale = 2.4f
                                            }
                                        },
                                        onTap = { tapOffset ->
                                            if (zoomScale <= 1.02f && !isVerticalScrollMode) {
                                                val leftThreshold = size.width * 0.18f
                                                val rightThreshold = size.width * 0.82f
                                                val prevPage = if (isDualPageMode) ((currentPageIndex / 2) - 1) * 2 else currentPageIndex - 1
                                                val nextPage = if (isDualPageMode) ((currentPageIndex / 2) + 1) * 2 else currentPageIndex + 1
                                                when {
                                                    tapOffset.x < leftThreshold && prevPage >= 0 -> {
                                                        isAutoScrollPlaying = false
                                                        currentPageIndex = prevPage
                                                    }
                                                    tapOffset.x > rightThreshold && nextPage < totalPages -> {
                                                        isAutoScrollPlaying = false
                                                        currentPageIndex = nextPage
                                                    }
                                                    else -> {
                                                        isControlsVisible = !isControlsVisible
                                                    }
                                                }
                                            } else {
                                                isControlsVisible = !isControlsVisible
                                            }
                                        }
                                    )
                                }

                            if (isVerticalScrollMode) {
                                LazyColumn(
                                    state = verticalListState,
                                    userScrollEnabled = zoomScale <= 1.02f,
                                    contentPadding = PaddingValues(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(zoomGestureModifier)
                                        .graphicsLayer {
                                            scaleX = zoomScale
                                            scaleY = zoomScale
                                            translationX = panOffsetX
                                            translationY = panOffsetY
                                        }
                                ) {
                                    items(
                                        count = spreadCount,
                                        key = { slot -> "${activeFile.absolutePath}_${if (isDualPageMode) "d" else "s"}_$slot" }
                                    ) { slot ->
                                        if (isDualPageMode) {
                                            val leftIdx = slot * 2
                                            val rightIdx = (leftIdx + 1).takeIf { it < totalPages }
                                            ViewerDualSpreadCard(
                                                rendererController = rendererController,
                                                leftPageIndex = leftIdx,
                                                rightPageIndex = rightIdx,
                                                totalPages = totalPages,
                                                targetWidthPx = renderWidthPx,
                                                readingMode = readingMode,
                                                pageColorFilter = pageColorFilter,
                                                outlineColor = colorScheme.outlineVariant,
                                                accentColor = colorScheme.primary,
                                                errorTextColor = colorScheme.onSurfaceVariant
                                            )
                                        } else {
                                            ViewerRenderedPageCard(
                                                rendererController = rendererController,
                                                pageIndex = slot,
                                                totalPages = totalPages,
                                                targetWidthPx = renderWidthPx,
                                                readingMode = readingMode,
                                                pageColorFilter = pageColorFilter,
                                                outlineColor = colorScheme.outlineVariant,
                                                accentColor = colorScheme.primary,
                                                errorTextColor = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            } else {
                                HorizontalPager(
                                    state = pagerState,
                                    userScrollEnabled = zoomScale <= 1.02f,
                                    beyondViewportPageCount = 1,
                                    contentPadding = PaddingValues(12.dp),
                                    pageSpacing = 12.dp,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .then(zoomGestureModifier)
                                ) { slot ->
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                if (slot == pagerState.currentPage) {
                                                    scaleX = zoomScale
                                                    scaleY = zoomScale
                                                    translationX = panOffsetX
                                                    translationY = panOffsetY
                                                }
                                            }
                                    ) {
                                        if (isDualPageMode) {
                                            val leftIdx = slot * 2
                                            val rightIdx = (leftIdx + 1).takeIf { it < totalPages }
                                            ViewerDualSpreadCard(
                                                rendererController = rendererController,
                                                leftPageIndex = leftIdx,
                                                rightPageIndex = rightIdx,
                                                totalPages = totalPages,
                                                targetWidthPx = renderWidthPx,
                                                readingMode = readingMode,
                                                pageColorFilter = pageColorFilter,
                                                outlineColor = colorScheme.outlineVariant,
                                                accentColor = colorScheme.primary,
                                                errorTextColor = colorScheme.onSurfaceVariant
                                            )
                                        } else {
                                            ViewerRenderedPageCard(
                                                rendererController = rendererController,
                                                pageIndex = slot,
                                                totalPages = totalPages,
                                                targetWidthPx = renderWidthPx,
                                                readingMode = readingMode,
                                                pageColorFilter = pageColorFilter,
                                                outlineColor = colorScheme.outlineVariant,
                                                accentColor = colorScheme.primary,
                                                errorTextColor = colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            if (isAutoScrollVisible) {
                                ViewerAutoScrollPill(
                                    isPlaying = isAutoScrollPlaying,
                                    speedIndex = autoScrollSpeedIndex,
                                    onTogglePlay = {
                                        if (!isAutoScrollPlaying && !verticalListState.canScrollForward) {
                                            currentPageIndex = 0
                                        }
                                        isAutoScrollPlaying = !isAutoScrollPlaying
                                    },
                                    onCycleSpeed = {
                                        val next = (autoScrollSpeedIndex + 1) % 3
                                        autoScrollSpeedIndex = next
                                        progressStore.setAutoScrollSpeedIndex(next)
                                    },
                                    onDismiss = {
                                        isAutoScrollPlaying = false
                                        isAutoScrollVisible = false
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 12.dp)
                                )
                            }

                            // Floating "Resumed at page X" banner with 1-tap Page 1 reset
                            val resumedIdx = resumedFromPage
                            if (resumedIdx != null && resumedIdx > 0) {
                                Surface(
                                    color = colorScheme.surface.copy(alpha = 0.96f),
                                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.4f)),
                                    shadowElevation = 4.dp,
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 10.dp)
                                        .testTag("viewer_resumed_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.viewer_resumed_page, resumedIdx + 1),
                                            color = colorScheme.onSurface,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        TextButton(
                                            onClick = {
                                                isAutoScrollPlaying = false
                                                resumedFromPage = null
                                                currentPageIndex = 0
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.viewer_start_over),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            } else if (zoomScale > 1.05f) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.75f),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = stringResource(R.string.preview_double_tap_to_reset, (zoomScale * 100).toInt()),
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        else -> {
                            Text(
                                stringResource(R.string.preview_could_not_render),
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Bottom Controls: Page Scrubber, Page Switcher, Go-to-Page, Zoom Bar, and Tool Shortcuts
                AnimatedVisibility(
                    visible = (isControlsVisible || isSearchActive) && !isPasswordLocked,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Surface(
                        color = colorScheme.surface,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            if (totalPages > 1) {
                                Slider(
                                    value = sliderDragPage ?: currentPageIndex.toFloat(),
                                    onValueChange = { newIdx ->
                                        sliderDragPage = newIdx
                                    },
                                    onValueChangeFinished = {
                                        val target = (sliderDragPage ?: currentPageIndex.toFloat())
                                            .toInt()
                                            .coerceIn(0, totalPages - 1)
                                        sliderDragPage = null
                                        if (target != currentPageIndex) {
                                            isAutoScrollPlaying = false
                                            currentPageIndex = target
                                        }
                                    },
                                    valueRange = 0f..(totalPages - 1).coerceAtLeast(1).toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = colorScheme.primary,
                                        activeTrackColor = colorScheme.primary,
                                        inactiveTrackColor = colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(24.dp)
                                        .testTag("viewer_page_slider")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val prevPageTarget = if (isDualPageMode) ((currentPageIndex / 2) - 1) * 2 else currentPageIndex - 1
                                val nextPageTarget = if (isDualPageMode) ((currentPageIndex / 2) + 1) * 2 else currentPageIndex + 1
                                val canGoPrev = prevPageTarget >= 0
                                val canGoNext = nextPageTarget < totalPages
                                IconButton(
                                    onClick = {
                                        if (canGoPrev) {
                                            isAutoScrollPlaying = false
                                            currentPageIndex = prevPageTarget
                                        }
                                    },
                                    enabled = canGoPrev,
                                    modifier = Modifier.testTag("viewer_prev_page")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChevronLeft,
                                        contentDescription = stringResource(R.string.preview_action_previous),
                                        tint = if (canGoPrev) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    )
                                }

                                val displayedPage = ((sliderDragPage?.toInt() ?: currentPageIndex) + 1)
                                    .coerceIn(1, totalPages.coerceAtLeast(1))
                                Surface(
                                    onClick = { if (totalPages > 1) showJumpToPageDialog = true },
                                    shape = RoundedCornerShape(10.dp),
                                    color = colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.testTag("viewer_page_pill")
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.viewer_page_of_total,
                                            displayedPage,
                                            totalPages.coerceAtLeast(1)
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onSurface,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        if (canGoNext) {
                                            isAutoScrollPlaying = false
                                            currentPageIndex = nextPageTarget
                                        }
                                    },
                                    enabled = canGoNext,
                                    modifier = Modifier.testTag("viewer_next_page")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ChevronRight,
                                        contentDescription = stringResource(R.string.preview_action_next),
                                        tint = if (canGoNext) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    )
                                }
                            }

                            // Zoom Controls Toolbar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        zoomScale = (zoomScale - 0.35f).coerceAtLeast(1f)
                                        if (zoomScale <= 1f) {
                                            panOffsetX = 0f
                                            panOffsetY = 0f
                                        }
                                    },
                                    enabled = zoomScale > 1f,
                                    modifier = Modifier.testTag("viewer_zoom_out")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ZoomOut,
                                        contentDescription = stringResource(R.string.preview_zoom_out),
                                        tint = if (zoomScale > 1f) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, colorScheme.outlineVariant),
                                    onClick = {
                                        zoomScale = 1f
                                        panOffsetX = 0f
                                        panOffsetY = 0f
                                    },
                                    modifier = Modifier.testTag("viewer_reset_zoom")
                                ) {
                                    Text(
                                        text = "${(zoomScale * 100).toInt()}%",
                                        color = if (zoomScale > 1.05f) colorScheme.primary else colorScheme.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                IconButton(
                                    onClick = {
                                        zoomScale = (zoomScale + 0.5f).coerceAtMost(4.5f)
                                    },
                                    enabled = zoomScale < 4.5f,
                                    modifier = Modifier.testTag("viewer_zoom_in")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ZoomIn,
                                        contentDescription = stringResource(R.string.preview_zoom_in),
                                        tint = if (zoomScale < 4.5f) colorScheme.primary else colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                if (zoomScale > 1.05f || panOffsetX != 0f || panOffsetY != 0f) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    IconButton(
                                        onClick = {
                                            zoomScale = 1f
                                            panOffsetX = 0f
                                            panOffsetY = 0f
                                        },
                                        modifier = Modifier.testTag("viewer_reset_all")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.RestartAlt,
                                            contentDescription = stringResource(R.string.preview_reset_zoom),
                                            tint = colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            // Direct "Edit This PDF" Tool Shortcuts
                            if (onSendToTool != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.DOCUMENT_INFO) },
                                        label = { Text(stringResource(R.string.tool_doc_info_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.SIGN) },
                                        label = { Text(stringResource(R.string.viewer_send_to_sign), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Draw, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.FILL_FORM) },
                                        label = { Text(stringResource(R.string.tool_fill_form_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.EditNote, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.REDACT) },
                                        label = { Text(stringResource(R.string.tool_redact_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.VisibilityOff, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.MARKUP) },
                                        label = { Text(stringResource(R.string.tool_markup_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Gesture, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.ORGANIZE_PAGES) },
                                        label = { Text(stringResource(R.string.tool_organize_pages_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.DashboardCustomize, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.SPLIT) },
                                        label = { Text(stringResource(R.string.tool_split_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.CROP) },
                                        label = { Text(stringResource(R.string.tool_crop_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Crop, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.COMPRESS) },
                                        label = { Text(stringResource(R.string.viewer_send_to_compress), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Compress, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.ROTATE) },
                                        label = { Text(stringResource(R.string.viewer_send_to_rotate), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.WATERMARK) },
                                        label = { Text(stringResource(R.string.tool_watermark_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.BrandingWatermark, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.PAGE_NUMBER) },
                                        label = { Text(stringResource(R.string.tool_page_number_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.FormatListNumbered, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.ENCRYPT) },
                                        label = { Text(stringResource(R.string.tool_encrypt_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.UNLOCK) },
                                        label = { Text(stringResource(R.string.tool_unlock_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.METADATA) },
                                        label = { Text(stringResource(R.string.tool_metadata_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.PDF_TO_TEXT) },
                                        label = { Text(stringResource(R.string.viewer_send_to_text), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                    AssistChip(
                                        onClick = { onSendToTool(activeFile, PdfOperationType.PDF_TO_IMAGES) },
                                        label = { Text(stringResource(R.string.tool_pdf_to_images_title), fontSize = 11.sp, color = colorScheme.onSurface) },
                                        leadingIcon = { Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp)) },
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = colorScheme.outlineVariant)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showThumbnailGridDialog) {
        PdfPreviewScreenDialog(
            file = activeFile,
            documentTitle = activeFile.name,
            operationMode = PdfPreviewOperationMode.GENERAL,
            initialPageIndex = currentPageIndex,
            initialGridMode = true,
            onPageSelected = { selectedPage ->
                isAutoScrollPlaying = false
                currentPageIndex = selectedPage
            },
            onModifiedPdfSaved = { savedFile ->
                isAutoScrollPlaying = false
                activeFile = savedFile
                currentPageIndex = 0
                showThumbnailGridDialog = false
            },
            onDismissRequest = { showThumbnailGridDialog = false }
        )
    }

    if (showBookmarksDialog) {
        ViewerBookmarksDialog(
            bookmarks = bookmarks,
            currentPageIndex = currentPageIndex,
            totalPages = totalPages,
            onSelectPage = { page ->
                isAutoScrollPlaying = false
                currentPageIndex = page.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                showBookmarksDialog = false
            },
            onRemoveBookmark = { page ->
                bookmarks = progressStore.toggleBookmark(activeFile.absolutePath, page)
            },
            onDismiss = { showBookmarksDialog = false }
        )
    }

    if (showOutlineDialog) {
        ViewerOutlineDialog(
            outlineEntries = outlineEntries,
            isLoading = isOutlineLoading,
            currentPageIndex = currentPageIndex,
            onSelectPage = { page ->
                isAutoScrollPlaying = false
                currentPageIndex = page.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
                showOutlineDialog = false
            },
            onDismiss = { showOutlineDialog = false }
        )
    }

    if (showJumpToPageDialog) {
        ViewerJumpToPageDialog(
            currentPageIndex = currentPageIndex,
            totalPages = totalPages,
            onJumpToPage = { page ->
                isAutoScrollPlaying = false
                currentPageIndex = page
                showJumpToPageDialog = false
            },
            onDismiss = { showJumpToPageDialog = false }
        )
    }
}
