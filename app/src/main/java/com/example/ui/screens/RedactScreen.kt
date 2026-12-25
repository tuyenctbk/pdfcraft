package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.PdfRedactionBox
import com.example.ui.MainViewModel
import kotlin.math.abs

private data class RedactMaskColor(
    val nameRes: Int,
    val rgb: IntArray,
    val color: Color
)

private val REDACT_MASK_COLORS = listOf(
    RedactMaskColor(R.string.redact_color_black, intArrayOf(10, 12, 16), Color(0xFF0A0C10)),
    RedactMaskColor(R.string.redact_color_slate, intArrayOf(30, 41, 59), Color(0xFF1E293B)),
    RedactMaskColor(R.string.redact_color_whiteout, intArrayOf(255, 255, 255), Color(0xFFFFFFFF))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedactScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceUri by viewModel.redactSourceUri.collectAsStateWithLifecycle()
    val sourceFile by viewModel.redactSourceFile.collectAsStateWithLifecycle()
    val pageCount by viewModel.redactPageCount.collectAsStateWithLifecycle()
    val boxes by viewModel.redactBoxes.collectAsStateWithLifecycle()
    val outputName by viewModel.redactOutputName.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val processingMessage by viewModel.processingMessage.collectAsStateWithLifecycle()

    var currentPageIndex by remember(sourceFile?.absolutePath) { mutableIntStateOf(0) }
    var selectedColorIndex by remember { mutableIntStateOf(0) }
    var selectedBoxId by remember { mutableStateOf<String?>(null) }

    // Live rubber-band drawing state (normalized 0f..1f)
    var draftStart by remember { mutableStateOf<Offset?>(null) }
    var draftEnd by remember { mutableStateOf<Offset?>(null) }
    var draggingExistingBoxId by remember { mutableStateOf<String?>(null) }

    // Rendered page bitmap
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPage by remember { mutableStateOf(false) }

    LaunchedEffect(sourceFile?.absolutePath, currentPageIndex) {
        draftStart = null
        draftEnd = null
        draggingExistingBoxId = null
        val file = sourceFile
        if (file == null || !file.exists()) {
            pageBitmap = null
            return@LaunchedEffect
        }
        isRenderingPage = true
        pageBitmap = null
        pageBitmap = PdfEngine.renderPageThumbnail(
            context = context,
            file = file,
            pageIndex = currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
            targetWidthDp = 420
        )
        isRenderingPage = false
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.loadPdfForRedact(it) }
    }

    val pageBoxes = remember(boxes, currentPageIndex) {
        boxes.filter { it.pageIndex == currentPageIndex }
    }
    val selectedBox = remember(boxes, selectedBoxId) {
        boxes.firstOrNull { it.id == selectedBoxId }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 900.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { viewModel.setActiveTool(null) },
                            modifier = Modifier.testTag("redact_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.redact_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sourceFile?.let {
                                    stringResource(
                                        R.string.common_file_pages_size,
                                        it.name,
                                        pageCount,
                                        PdfEngine.formatFileSize(it.length())
                                    )
                                } ?: stringResource(R.string.redact_subtitle),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Button(
                        onClick = { filePickerLauncher.launch(arrayOf("application/pdf")) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("select_redact_pdf_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (sourceFile == null) stringResource(R.string.action_select_pdf) else stringResource(R.string.action_change),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Processing banner
            AnimatedVisibility(visible = isProcessing, enter = fadeIn(), exit = fadeOut()) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = processingMessage.ifBlank { stringResource(R.string.common_processing) },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
            }

            if (sourceUri == null || sourceFile == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = stringResource(R.string.redact_empty_title),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.redact_empty_desc),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 420.dp)
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = { filePickerLauncher.launch(arrayOf("application/pdf")) },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                        modifier = Modifier.testTag("redact_open_empty_button")
                    ) {
                        Icon(imageVector = Icons.Default.UploadFile, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.action_select_pdf), fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Privacy Guarantee Banner
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.redact_privacy_banner),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Color Swatches & Quick Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            REDACT_MASK_COLORS.forEachIndexed { idx, maskColor ->
                                val isSelected = selectedColorIndex == idx
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(maskColor.color)
                                        .border(
                                            width = if (isSelected) 3.dp else 1.5.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = CircleShape
                                        )
                                        .clickable {
                                            selectedColorIndex = idx
                                            selectedBox?.let { existing ->
                                                viewModel.updateRedactionBox(existing.copy(colorRgb = maskColor.rgb.copyOf()))
                                            }
                                        }
                                        .testTag("redact_color_$idx")
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = stringResource(maskColor.nameRes),
                                            tint = if (idx == 2) Color.Black else Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val last = boxes.lastOrNull()
                                    if (last != null) {
                                        if (selectedBoxId == last.id) selectedBoxId = null
                                        viewModel.removeRedactionBox(last.id)
                                    }
                                },
                                enabled = boxes.isNotEmpty(),
                                modifier = Modifier.testTag("redact_undo_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Undo,
                                    contentDescription = stringResource(R.string.action_undo),
                                    tint = if (boxes.isNotEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                )
                            }
                            IconButton(
                                onClick = {
                                    selectedBoxId = null
                                    viewModel.clearRedactionBoxes()
                                },
                                enabled = boxes.isNotEmpty(),
                                modifier = Modifier.testTag("redact_clear_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteSweep,
                                    contentDescription = stringResource(R.string.action_clear_all),
                                    tint = if (boxes.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                )
                            }
                        }
                    }

                    // Instruction Hint & Count
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.redact_drag_hint),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.redact_boxes_count, boxes.size),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Interactive Page Preview Canvas
                    val aspectRatio = remember(pageBitmap) {
                        val bmp = pageBitmap
                        if (bmp != null && bmp.height > 0) {
                            (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.55f, 1.85f)
                        } else {
                            0.72f
                        }
                    }

                    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
                    val latestPageBoxes by rememberUpdatedState(pageBoxes)
                    val latestColorIndex by rememberUpdatedState(selectedColorIndex)
                    val latestPageIndex by rememberUpdatedState(currentPageIndex)

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            val maxCanvasHeight = 400.dp
                            val widthBasedHeight = maxWidth / aspectRatio
                            val fittedHeight = if (widthBasedHeight <= maxCanvasHeight) widthBasedHeight else maxCanvasHeight
                            val fittedWidth = if (widthBasedHeight <= maxCanvasHeight) maxWidth else maxCanvasHeight * aspectRatio

                            Box(
                                modifier = Modifier
                                    .size(width = fittedWidth, height = fittedHeight)
                                    .onSizeChanged { canvasSize = it }
                                .pointerInput(sourceFile?.absolutePath, currentPageIndex) {
                                    detectTapGestures { tapOffset ->
                                        if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectTapGestures
                                        val nx = (tapOffset.x / canvasSize.width.toFloat()).coerceIn(0f, 1f)
                                        val ny = (tapOffset.y / canvasSize.height.toFloat()).coerceIn(0f, 1f)

                                        val hit = latestPageBoxes.lastOrNull { box ->
                                            nx in box.left..box.right && ny in box.top..box.bottom
                                        }
                                        if (hit != null) {
                                            selectedBoxId = hit.id
                                        } else {
                                            // Single tap quickly places a default blackout bar
                                            val defaultW = 0.34f
                                            val defaultH = 0.055f
                                            val l = (nx - defaultW / 2f).coerceIn(0.01f, 0.99f - defaultW)
                                            val t = (ny - defaultH / 2f).coerceIn(0.01f, 0.99f - defaultH)
                                            val newBox = PdfRedactionBox(
                                                pageIndex = latestPageIndex,
                                                left = l,
                                                top = t,
                                                right = l + defaultW,
                                                bottom = t + defaultH,
                                                colorRgb = REDACT_MASK_COLORS[latestColorIndex].rgb.copyOf()
                                            )
                                            viewModel.addRedactionBox(newBox)
                                            selectedBoxId = newBox.id
                                        }
                                    }
                                }
                                .pointerInput(sourceFile?.absolutePath, currentPageIndex) {
                                    detectDragGestures(
                                        onDragStart = { startOffset ->
                                            if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                                            val nx = (startOffset.x / canvasSize.width.toFloat()).coerceIn(0f, 1f)
                                            val ny = (startOffset.y / canvasSize.height.toFloat()).coerceIn(0f, 1f)
                                            val hit = latestPageBoxes.lastOrNull { box ->
                                                nx in box.left..box.right && ny in box.top..box.bottom
                                            }
                                            if (hit != null) {
                                                selectedBoxId = hit.id
                                                draggingExistingBoxId = hit.id
                                                draftStart = null
                                                draftEnd = null
                                            } else {
                                                draggingExistingBoxId = null
                                                draftStart = Offset(nx, ny)
                                                draftEnd = Offset(nx, ny)
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                                            val dx = dragAmount.x / canvasSize.width.toFloat()
                                            val dy = dragAmount.y / canvasSize.height.toFloat()
                                            val dragId = draggingExistingBoxId
                                            if (dragId != null) {
                                                viewModel.translateRedactionBox(dragId, dx, dy)
                                            } else if (draftStart != null) {
                                                val cur = draftEnd ?: draftStart!!
                                                draftEnd = Offset(
                                                    (cur.x + dx).coerceIn(0f, 1f),
                                                    (cur.y + dy).coerceIn(0f, 1f)
                                                )
                                            }
                                        },
                                        onDragEnd = {
                                            val start = draftStart
                                            val end = draftEnd
                                            if (draggingExistingBoxId == null && start != null && end != null) {
                                                if (abs(end.x - start.x) > 0.025f || abs(end.y - start.y) > 0.015f) {
                                                    val newBox = PdfRedactionBox(
                                                        pageIndex = latestPageIndex,
                                                        left = minOf(start.x, end.x),
                                                        top = minOf(start.y, end.y),
                                                        right = maxOf(start.x, end.x),
                                                        bottom = maxOf(start.y, end.y),
                                                        colorRgb = REDACT_MASK_COLORS[latestColorIndex].rgb.copyOf()
                                                    ).normalized()
                                                    viewModel.addRedactionBox(newBox)
                                                    selectedBoxId = newBox.id
                                                }
                                            }
                                            draggingExistingBoxId = null
                                            draftStart = null
                                            draftEnd = null
                                        },
                                        onDragCancel = {
                                            draggingExistingBoxId = null
                                            draftStart = null
                                            draftEnd = null
                                        }
                                    )
                                }
                                .testTag("redact_page_canvas"),
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = pageBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.common_page_of, currentPageIndex + 1, pageCount),
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else if (isRenderingPage) {
                                CircularProgressIndicator()
                            }

                            // Draw existing boxes + active rubber-band draft
                            val primaryColor = MaterialTheme.colorScheme.primary
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                for (box in pageBoxes) {
                                    val fill = Color(
                                        red = (box.colorRgb.getOrNull(0) ?: 10) / 255f,
                                        green = (box.colorRgb.getOrNull(1) ?: 12) / 255f,
                                        blue = (box.colorRgb.getOrNull(2) ?: 16) / 255f,
                                        alpha = 0.96f
                                    )
                                    val topLeft = Offset(box.left * w, box.top * h)
                                    val rectSize = Size((box.right - box.left) * w, (box.bottom - box.top) * h)
                                    drawRect(color = fill, topLeft = topLeft, size = rectSize)
                                    val isSelected = box.id == selectedBoxId
                                    drawRect(
                                        color = if (isSelected) primaryColor else Color.Gray.copy(alpha = 0.5f),
                                        topLeft = topLeft,
                                        size = rectSize,
                                        style = Stroke(width = if (isSelected) 3.dp.toPx() else 1.dp.toPx())
                                    )
                                }

                                val s = draftStart
                                val e = draftEnd
                                if (s != null && e != null) {
                                    val l = minOf(s.x, e.x) * w
                                    val t = minOf(s.y, e.y) * h
                                    val rw = abs(e.x - s.x) * w
                                    val rh = abs(e.y - s.y) * h
                                    drawRect(
                                        color = REDACT_MASK_COLORS[selectedColorIndex].color.copy(alpha = 0.72f),
                                        topLeft = Offset(l, t),
                                        size = Size(rw, rh)
                                    )
                                    drawRect(
                                        color = primaryColor,
                                        topLeft = Offset(l, t),
                                        size = Size(rw, rh),
                                        style = Stroke(
                                            width = 2.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                                        )
                                    )
                                }
                            }
                            }
                        }
                    }

                    // Multi-page navigator
                    if (pageCount > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    selectedBoxId = null
                                    currentPageIndex = (currentPageIndex - 1).coerceAtLeast(0)
                                },
                                enabled = currentPageIndex > 0,
                                modifier = Modifier.testTag("redact_prev_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.action_previous)
                                )
                            }
                            Text(
                                text = stringResource(R.string.common_page_of, currentPageIndex + 1, pageCount),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            IconButton(
                                onClick = {
                                    selectedBoxId = null
                                    currentPageIndex = (currentPageIndex + 1).coerceAtMost(pageCount - 1)
                                },
                                enabled = currentPageIndex < pageCount - 1,
                                modifier = Modifier.testTag("redact_next_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.action_next)
                                )
                            }
                        }
                    }

                    // Selected Box Inspector
                    if (selectedBox != null && selectedBox.pageIndex == currentPageIndex) {
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.redact_selected_box_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    IconButton(
                                        onClick = {
                                            viewModel.removeRedactionBox(selectedBox.id)
                                            selectedBoxId = null
                                        },
                                        modifier = Modifier.testTag("redact_delete_selected_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.action_delete),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.redact_box_width),
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.width(64.dp)
                                    )
                                    Slider(
                                        value = selectedBox.width.coerceIn(0.05f, 0.96f),
                                        onValueChange = { newW ->
                                            val cx = (selectedBox.left + selectedBox.right) / 2f
                                            val newL = (cx - newW / 2f).coerceIn(0f, (1f - newW).coerceAtLeast(0f))
                                            viewModel.updateRedactionBox(
                                                selectedBox.copy(left = newL, right = (newL + newW).coerceAtMost(1f))
                                            )
                                        },
                                        valueRange = 0.05f..0.96f,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.redact_box_height),
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.width(64.dp)
                                    )
                                    Slider(
                                        value = selectedBox.height.coerceIn(0.02f, 0.65f),
                                        onValueChange = { newH ->
                                            val cy = (selectedBox.top + selectedBox.bottom) / 2f
                                            val newT = (cy - newH / 2f).coerceIn(0f, (1f - newH).coerceAtLeast(0f))
                                            viewModel.updateRedactionBox(
                                                selectedBox.copy(top = newT, bottom = (newT + newH).coerceAtMost(1f))
                                            )
                                        },
                                        valueRange = 0.02f..0.65f,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    // Output Filename & Save Button
                    OutlinedTextField(
                        value = outputName,
                        onValueChange = { viewModel.setRedactOutputName(it) },
                        label = { Text(stringResource(R.string.common_output_filename)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("redact_output_name_input")
                    )

                    Button(
                        onClick = { viewModel.executeRedact() },
                        enabled = !isProcessing && boxes.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("execute_redact_button")
                    ) {
                        Icon(imageVector = Icons.Default.VisibilityOff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.redact_apply_button),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
