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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import com.example.data.pdf.MarkupStroke
import com.example.data.pdf.MarkupTool
import com.example.data.pdf.PdfEngine
import com.example.ui.MainViewModel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private data class MarkupInkColor(
    val rgb: IntArray,
    val color: Color,
    val labelRes: Int
)

private val MARKUP_INK_COLORS = listOf(
    MarkupInkColor(intArrayOf(239, 68, 68), Color(0xFFEF4444), R.string.markup_color_red),
    MarkupInkColor(intArrayOf(250, 204, 21), Color(0xFFFACC15), R.string.markup_color_yellow),
    MarkupInkColor(intArrayOf(16, 185, 129), Color(0xFF10B981), R.string.markup_color_green),
    MarkupInkColor(intArrayOf(59, 130, 246), Color(0xFF3B82F6), R.string.markup_color_blue),
    MarkupInkColor(intArrayOf(139, 92, 246), Color(0xFF8B5CF6), R.string.markup_color_violet),
    MarkupInkColor(intArrayOf(249, 115, 22), Color(0xFFF97316), R.string.markup_color_orange),
    MarkupInkColor(intArrayOf(15, 23, 42), Color(0xFF0F172A), R.string.markup_color_ink),
    MarkupInkColor(intArrayOf(255, 255, 255), Color(0xFFFFFFFF), R.string.markup_color_white)
)

@Composable
fun MarkupScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceUri by viewModel.markupSourceUri.collectAsStateWithLifecycle()
    val sourceFile by viewModel.markupSourceFile.collectAsStateWithLifecycle()
    val pageCount by viewModel.markupPageCount.collectAsStateWithLifecycle()
    val strokes by viewModel.markupStrokes.collectAsStateWithLifecycle()
    val activeTool by viewModel.markupActiveTool.collectAsStateWithLifecycle()
    val outputName by viewModel.markupOutputName.collectAsStateWithLifecycle()
    val canUndo by viewModel.markupCanUndo.collectAsStateWithLifecycle()
    val canRedo by viewModel.markupCanRedo.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val processingMessage by viewModel.processingMessage.collectAsStateWithLifecycle()

    var currentPageIndex by remember(sourceFile?.absolutePath) { mutableIntStateOf(0) }
    var selectedColorIdx by remember { mutableIntStateOf(0) }
    var penWidthPt by remember { mutableFloatStateOf(3.5f) }
    var highlighterWidthPt by remember { mutableFloatStateOf(16f) }

    var draftPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPage by remember { mutableStateOf(false) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val currentStrokeWidth = if (activeTool == MarkupTool.HIGHLIGHTER) highlighterWidthPt else penWidthPt
    val currentOpacity = if (activeTool == MarkupTool.HIGHLIGHTER) 0.36f else 1f
    val currentInk = MARKUP_INK_COLORS.getOrElse(selectedColorIdx) { MARKUP_INK_COLORS.first() }

    LaunchedEffect(sourceFile?.absolutePath, currentPageIndex, activeTool) {
        draftPoints = emptyList()
    }

    LaunchedEffect(sourceFile?.absolutePath, currentPageIndex) {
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
        uri?.let { viewModel.loadPdfForMarkup(it) }
    }

    val pageStrokes = remember(strokes, currentPageIndex) {
        strokes.filter { it.pageIndex == currentPageIndex }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 920.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { viewModel.setActiveTool(null) },
                            modifier = Modifier.testTag("markup_back_button")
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
                                text = stringResource(R.string.tool_markup_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (sourceFile != null) {
                                    stringResource(R.string.markup_marks_count, strokes.size, pageStrokes.size)
                                } else {
                                    stringResource(R.string.tool_markup_desc)
                                },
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
                        modifier = Modifier.testTag("markup_select_pdf_button")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (sourceFile == null) {
                                stringResource(R.string.action_select_pdf)
                            } else {
                                stringResource(R.string.action_change)
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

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
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Gesture,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = stringResource(R.string.markup_empty_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.markup_empty_desc),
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
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("markup_empty_select_btn")
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.markup_select_pdf_cta),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                // Tool Selector & History Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tools = listOf(
                                Triple(MarkupTool.PEN, R.string.markup_tool_pen, Icons.Default.Gesture),
                                Triple(MarkupTool.HIGHLIGHTER, R.string.markup_tool_highlighter, Icons.Default.BorderColor),
                                Triple(MarkupTool.ARROW, R.string.markup_tool_arrow, Icons.Default.NorthEast),
                                Triple(MarkupTool.BOX, R.string.markup_tool_box, Icons.Default.CropSquare),
                                Triple(MarkupTool.ELLIPSE, R.string.markup_tool_ellipse, Icons.Default.Circle)
                            )
                            tools.forEach { (tool, labelRes, icon) ->
                                FilterChip(
                                    selected = activeTool == tool,
                                    onClick = {
                                        viewModel.setMarkupActiveTool(tool)
                                        if (tool == MarkupTool.HIGHLIGHTER && selectedColorIdx == 0) {
                                            selectedColorIdx = 1 // Default Highlighter to crisp Yellow
                                        }
                                    },
                                    label = { Text(stringResource(labelRes), fontSize = 12.sp) },
                                    leadingIcon = {
                                        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier.testTag("markup_tool_${tool.name.lowercase()}")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MARKUP_INK_COLORS.forEachIndexed { idx, ink ->
                                    val selected = idx == selectedColorIdx
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(34.dp)
                                            .clickable { selectedColorIdx = idx }
                                            .testTag("markup_color_$idx")
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(if (selected) 26.dp else 22.dp)
                                                .clip(CircleShape)
                                                .background(ink.color)
                                                .border(
                                                    width = if (selected) 2.5.dp else 1.dp,
                                                    color = if (selected) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.outlineVariant
                                                    },
                                                    shape = CircleShape
                                                )
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = stringResource(ink.labelRes),
                                                    tint = if (idx == 1 || idx == 7) Color.Black else Color.White,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { viewModel.undoMarkup() },
                                    enabled = canUndo,
                                    modifier = Modifier.testTag("markup_undo_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Undo,
                                        contentDescription = stringResource(R.string.action_undo),
                                        tint = if (canUndo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.redoMarkup() },
                                    enabled = canRedo,
                                    modifier = Modifier.testTag("markup_redo_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Redo,
                                        contentDescription = stringResource(R.string.markup_redo),
                                        tint = if (canRedo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.clearMarkupPage(currentPageIndex) },
                                    enabled = pageStrokes.isNotEmpty(),
                                    modifier = Modifier.testTag("markup_clear_page_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteSweep,
                                        contentDescription = stringResource(R.string.markup_clear_page),
                                        tint = if (pageStrokes.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                    )
                                }
                            }
                        }

                        // Compact Thickness Slider
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.markup_stroke_size, currentStrokeWidth.toInt()),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.width(86.dp)
                            )
                            Slider(
                                value = currentStrokeWidth,
                                onValueChange = { value ->
                                    if (activeTool == MarkupTool.HIGHLIGHTER) {
                                        highlighterWidthPt = value
                                    } else {
                                        penWidthPt = value
                                    }
                                },
                                valueRange = if (activeTool == MarkupTool.HIGHLIGHTER) 8f..32f else 1.5f..12f,
                                modifier = Modifier.weight(1f).height(30.dp)
                            )
                        }
                    }
                }

                // Scrollable Interactive Drawing Canvas
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val bmp = pageBitmap
                    val aspectRatio = remember(bmp) {
                        if (bmp != null && bmp.height > 0) {
                            (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.45f, 2.2f)
                        } else {
                            0.707f
                        }
                    }

                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val maxCanvasHeight = 420.dp
                        val widthBasedHeight = maxWidth / aspectRatio
                        val fittedHeight = if (widthBasedHeight <= maxCanvasHeight) widthBasedHeight else maxCanvasHeight
                        val fittedWidth = if (widthBasedHeight <= maxCanvasHeight) maxWidth else maxCanvasHeight * aspectRatio

                        Box(
                            modifier = Modifier
                                .size(width = fittedWidth, height = fittedHeight)
                                .shadow(6.dp, RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .onSizeChanged { canvasSize = it }
                            .pointerInput(currentPageIndex, activeTool, selectedColorIdx, currentStrokeWidth) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        if (size.width > 0 && size.height > 0) {
                                            val pt = (start.x / size.width).coerceIn(0f, 1f) to
                                                (start.y / size.height).coerceIn(0f, 1f)
                                            draftPoints = listOf(pt)
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        if (size.width > 0 && size.height > 0) {
                                            val pt = (change.position.x / size.width).coerceIn(0f, 1f) to
                                                (change.position.y / size.height).coerceIn(0f, 1f)
                                            draftPoints = if (activeTool == MarkupTool.PEN || activeTool == MarkupTool.HIGHLIGHTER) {
                                                val prev = draftPoints.lastOrNull()
                                                if (prev == null || abs(pt.first - prev.first) + abs(pt.second - prev.second) > 0.004f) {
                                                    draftPoints + pt
                                                } else draftPoints
                                            } else {
                                                listOf(draftPoints.firstOrNull() ?: pt, pt)
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        if (draftPoints.size >= 2) {
                                            viewModel.addMarkupStroke(
                                                MarkupStroke(
                                                    pageIndex = currentPageIndex,
                                                    tool = activeTool,
                                                    points = draftPoints,
                                                    colorRgb = currentInk.rgb.copyOf(),
                                                    strokeWidthPt = currentStrokeWidth,
                                                    opacity = currentOpacity
                                                )
                                            )
                                        }
                                        draftPoints = emptyList()
                                    },
                                    onDragCancel = { draftPoints = emptyList() }
                                )
                            }
                            .pointerInput(currentPageIndex, activeTool, selectedColorIdx, currentStrokeWidth) {
                                detectTapGestures { offset ->
                                    if ((activeTool == MarkupTool.PEN || activeTool == MarkupTool.HIGHLIGHTER) &&
                                        size.width > 0 && size.height > 0
                                    ) {
                                        val pt = (offset.x / size.width).coerceIn(0f, 1f) to
                                            (offset.y / size.height).coerceIn(0f, 1f)
                                        viewModel.addMarkupStroke(
                                            MarkupStroke(
                                                pageIndex = currentPageIndex,
                                                tool = activeTool,
                                                points = listOf(pt),
                                                colorRgb = currentInk.rgb.copyOf(),
                                                strokeWidthPt = currentStrokeWidth,
                                                opacity = currentOpacity
                                            )
                                        )
                                    }
                                }
                            }
                            .testTag("markup_drawing_canvas")
                    ) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(
                                    R.string.viewer_page_of_total,
                                    currentPageIndex + 1,
                                    pageCount.coerceAtLeast(1)
                                ),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (isRenderingPage) {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }

                        // Live vector overlay matching PDFBox export coordinates 1:1
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val scaleFactor = if (canvasSize.width > 0) canvasSize.width / 595f else 1f
                            pageStrokes.forEach { stroke ->
                                drawMarkupStroke(stroke, scaleFactor)
                            }
                            if (draftPoints.isNotEmpty()) {
                                drawMarkupStroke(
                                    MarkupStroke(
                                        pageIndex = currentPageIndex,
                                        tool = activeTool,
                                        points = draftPoints,
                                        colorRgb = currentInk.rgb,
                                        strokeWidthPt = currentStrokeWidth,
                                        opacity = currentOpacity
                                    ),
                                    scaleFactor
                                )
                            }
                        }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Page Navigation Strip
                    if (pageCount > 1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconButton(
                                onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                                enabled = currentPageIndex > 0,
                                modifier = Modifier.testTag("markup_prev_page")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.preview_action_previous))
                            }
                            Text(
                                text = stringResource(R.string.viewer_page_of_total, currentPageIndex + 1, pageCount),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            IconButton(
                                onClick = { if (currentPageIndex < pageCount - 1) currentPageIndex++ },
                                enabled = currentPageIndex < pageCount - 1,
                                modifier = Modifier.testTag("markup_next_page")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.preview_action_next))
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.markup_canvas_hint),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        textAlign = TextAlign.Center
                    )
                }

                // Sticky Bottom Export Dock
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = outputName,
                            onValueChange = { viewModel.setMarkupOutputName(it) },
                            label = { Text(stringResource(R.string.common_output_filename)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("markup_output_name_input")
                        )
                        Button(
                            onClick = { viewModel.executeMarkup() },
                            enabled = strokes.isNotEmpty() && !isProcessing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("markup_save_button")
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.markup_save_cta, strokes.size),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawMarkupStroke(
    stroke: MarkupStroke,
    scaleFactor: Float
) {
    if (stroke.points.isEmpty()) return
    val r = (stroke.colorRgb.getOrNull(0) ?: 239).coerceIn(0, 255)
    val g = (stroke.colorRgb.getOrNull(1) ?: 68).coerceIn(0, 255)
    val b = (stroke.colorRgb.getOrNull(2) ?: 68).coerceIn(0, 255)
    val color = Color(r / 255f, g / 255f, b / 255f, stroke.opacity.coerceIn(0.1f, 1f))
    val widthPx = (stroke.strokeWidthPt * scaleFactor).coerceAtLeast(2f)
    val strokeStyle = Stroke(width = widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)

    fun toPx(pt: Pair<Float, Float>) = Offset(pt.first * size.width, pt.second * size.height)

    when (stroke.tool) {
        MarkupTool.PEN, MarkupTool.HIGHLIGHTER -> {
            if (stroke.points.size == 1) {
                drawCircle(color = color, radius = widthPx / 2f, center = toPx(stroke.points.first()))
            } else {
                val path = Path().apply {
                    val start = toPx(stroke.points.first())
                    moveTo(start.x, start.y)
                    for (i in 1 until stroke.points.size) {
                        val pt = toPx(stroke.points[i])
                        lineTo(pt.x, pt.y)
                    }
                }
                drawPath(path = path, color = color, style = strokeStyle)
            }
        }
        MarkupTool.ARROW -> {
            if (stroke.points.size >= 2) {
                val start = toPx(stroke.points.first())
                val end = toPx(stroke.points.last())
                drawLine(color = color, start = start, end = end, strokeWidth = widthPx, cap = StrokeCap.Round)

                val angle = atan2((end.y - start.y).toDouble(), (end.x - start.x).toDouble())
                val headLen = (widthPx * 3.8f).coerceIn(14f, 44f)
                val spread = Math.toRadians(28.0)
                val wing1 = Offset(
                    end.x - (headLen * cos(angle - spread)).toFloat(),
                    end.y - (headLen * sin(angle - spread)).toFloat()
                )
                val wing2 = Offset(
                    end.x - (headLen * cos(angle + spread)).toFloat(),
                    end.y - (headLen * sin(angle + spread)).toFloat()
                )
                drawLine(color = color, start = wing1, end = end, strokeWidth = widthPx, cap = StrokeCap.Round)
                drawLine(color = color, start = wing2, end = end, strokeWidth = widthPx, cap = StrokeCap.Round)
            }
        }
        MarkupTool.BOX -> {
            if (stroke.points.size >= 2) {
                val p1 = toPx(stroke.points.first())
                val p2 = toPx(stroke.points.last())
                val left = minOf(p1.x, p2.x)
                val top = minOf(p1.y, p2.y)
                drawRect(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(abs(p2.x - p1.x), abs(p2.y - p1.y)),
                    style = strokeStyle
                )
            }
        }
        MarkupTool.ELLIPSE -> {
            if (stroke.points.size >= 2) {
                val p1 = toPx(stroke.points.first())
                val p2 = toPx(stroke.points.last())
                val left = minOf(p1.x, p2.x)
                val top = minOf(p1.y, p2.y)
                drawOval(
                    color = color,
                    topLeft = Offset(left, top),
                    size = Size(abs(p2.x - p1.x), abs(p2.y - p1.y)),
                    style = strokeStyle
                )
            }
        }
    }
}
