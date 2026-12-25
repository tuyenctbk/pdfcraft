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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.pdf.PdfAnnotationType
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.PdfFormAnnotation
import com.example.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private data class FormInkColor(
    val nameRes: Int,
    val rgb: IntArray,
    val color: Color
)

private val FORM_INK_COLORS = listOf(
    FormInkColor(R.string.fill_color_ink, intArrayOf(15, 23, 42), Color(0xFF0F172A)),
    FormInkColor(R.string.fill_color_blue, intArrayOf(29, 78, 216), Color(0xFF1D4ED8)),
    FormInkColor(R.string.fill_color_red, intArrayOf(220, 38, 38), Color(0xFFDC2626)),
    FormInkColor(R.string.fill_color_green, intArrayOf(5, 150, 105), Color(0xFF059669)),
    FormInkColor(R.string.fill_color_amber, intArrayOf(250, 204, 21), Color(0xFFFACC15))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillFormScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceUri by viewModel.fillFormSourceUri.collectAsStateWithLifecycle()
    val sourceFile by viewModel.fillFormSourceFile.collectAsStateWithLifecycle()
    val pageCount by viewModel.fillFormPageCount.collectAsStateWithLifecycle()
    val annotations by viewModel.fillFormAnnotations.collectAsStateWithLifecycle()
    val outputName by viewModel.fillFormOutputName.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val processingMessage by viewModel.processingMessage.collectAsStateWithLifecycle()

    var currentPageIndex by remember(sourceFile?.absolutePath) { mutableIntStateOf(0) }
    var activeTool by remember { mutableStateOf(PdfAnnotationType.TEXT) }
    var selectedColorIndex by remember { mutableIntStateOf(0) }
    var selectedAnnotationId by remember { mutableStateOf<String?>(null) }

    // Pending tap-to-place text dialog state
    var pendingTextCoords by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var editingAnnotation by remember { mutableStateOf<PdfFormAnnotation?>(null) }
    var textDialogInput by remember { mutableStateOf("") }
    var textDialogBold by remember { mutableStateOf(false) }

    // Rendered page bitmap
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPage by remember { mutableStateOf(false) }

    LaunchedEffect(sourceFile?.absolutePath, currentPageIndex) {
        val file = sourceFile
        if (file == null || !file.exists()) {
            pageBitmap = null
            return@LaunchedEffect
        }
        isRenderingPage = true
        pageBitmap = PdfEngine.renderPageThumbnail(
            context = context,
            file = file,
            pageIndex = currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
            targetWidthDp = 960
        )
        isRenderingPage = false
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.loadPdfForFillForm(it) }
    }

    val selectedAnnotation = remember(annotations, selectedAnnotationId) {
        annotations.firstOrNull { it.id == selectedAnnotationId }
    }
    val pageAnnotations = remember(annotations, currentPageIndex) {
        annotations.filter { it.pageIndex == currentPageIndex }
    }

    val todayFormatted = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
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
            // Top Header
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
                            modifier = Modifier.testTag("fill_form_back_button")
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
                                text = stringResource(R.string.fill_form_title),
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
                                } ?: stringResource(R.string.fill_form_subtitle),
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
                        modifier = Modifier.testTag("select_fill_form_pdf_button")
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
                // Empty state
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.EditNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = stringResource(R.string.fill_form_empty_title),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.fill_form_empty_desc),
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
                        modifier = Modifier.testTag("fill_form_open_empty_button")
                    ) {
                        Icon(imageVector = Icons.Default.UploadFile, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.fill_form_open_file),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                // Active interactive form-filling workspace
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Tool mode palette
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FormToolChip(
                                    label = stringResource(R.string.fill_tool_text),
                                    icon = Icons.Default.Title,
                                    selected = activeTool == PdfAnnotationType.TEXT,
                                    testTag = "fill_tool_text",
                                    onClick = { activeTool = PdfAnnotationType.TEXT }
                                )
                                FormToolChip(
                                    label = stringResource(R.string.fill_tool_date),
                                    icon = Icons.Default.CalendarToday,
                                    selected = activeTool == PdfAnnotationType.DATE,
                                    testTag = "fill_tool_date",
                                    onClick = { activeTool = PdfAnnotationType.DATE }
                                )
                                FormToolChip(
                                    label = stringResource(R.string.fill_tool_check),
                                    icon = Icons.Default.Check,
                                    selected = activeTool == PdfAnnotationType.CHECKMARK,
                                    testTag = "fill_tool_check",
                                    onClick = { activeTool = PdfAnnotationType.CHECKMARK }
                                )
                                FormToolChip(
                                    label = stringResource(R.string.fill_tool_cross),
                                    icon = Icons.Default.Close,
                                    selected = activeTool == PdfAnnotationType.CROSS,
                                    testTag = "fill_tool_cross",
                                    onClick = { activeTool = PdfAnnotationType.CROSS }
                                )
                                FormToolChip(
                                    label = stringResource(R.string.fill_tool_highlight),
                                    icon = Icons.Default.BorderColor,
                                    selected = activeTool == PdfAnnotationType.HIGHLIGHT,
                                    testTag = "fill_tool_highlight",
                                    onClick = {
                                        activeTool = PdfAnnotationType.HIGHLIGHT
                                        // Default highlight ink to warm amber if currently black
                                        if (selectedColorIndex == 0) selectedColorIndex = 4
                                    }
                                )
                            }

                            // Ink color dots + Undo / Clear controls
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    FORM_INK_COLORS.forEachIndexed { idx, ink ->
                                        val isSelected = idx == selectedColorIndex
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(ink.color)
                                                .border(
                                                    width = if (isSelected) 3.dp else 1.dp,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                    shape = CircleShape
                                                )
                                                .clickable {
                                                    selectedColorIndex = idx
                                                    selectedAnnotation?.let { sel ->
                                                        viewModel.updateFormAnnotation(sel.copy(colorRgb = ink.rgb.copyOf()))
                                                    }
                                                }
                                                .testTag("fill_color_$idx"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = stringResource(ink.nameRes),
                                                    tint = if (idx == 4) Color.Black else Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            val last = annotations.lastOrNull()
                                            if (last != null) {
                                                viewModel.removeFormAnnotation(last.id)
                                                if (selectedAnnotationId == last.id) selectedAnnotationId = null
                                            }
                                        },
                                        enabled = annotations.isNotEmpty(),
                                        modifier = Modifier.testTag("fill_form_undo_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Undo,
                                            contentDescription = stringResource(R.string.action_undo)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            viewModel.clearFormAnnotations()
                                            selectedAnnotationId = null
                                        },
                                        enabled = annotations.isNotEmpty(),
                                        modifier = Modifier.testTag("fill_form_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteSweep,
                                            contentDescription = stringResource(R.string.fill_form_clear_all),
                                            tint = if (annotations.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Tap instruction helper banner
                    Text(
                        text = stringResource(R.string.fill_form_tap_hint),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )

                    // Interactive Rendered PDF Page Surface
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        shadowElevation = 4.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val bmp = pageBitmap
                        val aspectRatio = remember(bmp) {
                            if (bmp != null && bmp.height > 0) {
                                (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.45f, 2.0f)
                            } else {
                                0.707f // Standard A4 ratio
                            }
                        }
                        var canvasSizePx by remember { mutableStateOf(IntSize.Zero) }
                        val density = LocalDensity.current

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspectRatio)
                                .onSizeChanged { canvasSizePx = it }
                                .pointerInput(activeTool, selectedColorIndex, currentPageIndex, canvasSizePx) {
                                    detectTapGestures { offset ->
                                        if (canvasSizePx.width <= 0 || canvasSizePx.height <= 0) return@detectTapGestures
                                        val nx = (offset.x / canvasSizePx.width.toFloat()).coerceIn(0.04f, 0.96f)
                                        val ny = (offset.y / canvasSizePx.height.toFloat()).coerceIn(0.04f, 0.96f)
                                        val inkRgb = FORM_INK_COLORS[selectedColorIndex].rgb.copyOf()

                                        when (activeTool) {
                                            PdfAnnotationType.TEXT -> {
                                                pendingTextCoords = nx to ny
                                                editingAnnotation = null
                                                textDialogInput = ""
                                                textDialogBold = false
                                            }
                                            PdfAnnotationType.DATE -> {
                                                val ann = PdfFormAnnotation(
                                                    pageIndex = currentPageIndex,
                                                    type = PdfAnnotationType.DATE,
                                                    text = todayFormatted,
                                                    normalizedX = nx,
                                                    normalizedY = ny,
                                                    fontSizePt = 13f,
                                                    colorRgb = inkRgb,
                                                    isBold = true
                                                )
                                                viewModel.addFormAnnotation(ann)
                                                selectedAnnotationId = ann.id
                                            }
                                            PdfAnnotationType.CHECKMARK -> {
                                                val ann = PdfFormAnnotation(
                                                    pageIndex = currentPageIndex,
                                                    type = PdfAnnotationType.CHECKMARK,
                                                    normalizedX = nx,
                                                    normalizedY = ny,
                                                    fontSizePt = 16f,
                                                    colorRgb = inkRgb
                                                )
                                                viewModel.addFormAnnotation(ann)
                                                selectedAnnotationId = ann.id
                                            }
                                            PdfAnnotationType.CROSS -> {
                                                val ann = PdfFormAnnotation(
                                                    pageIndex = currentPageIndex,
                                                    type = PdfAnnotationType.CROSS,
                                                    normalizedX = nx,
                                                    normalizedY = ny,
                                                    fontSizePt = 15f,
                                                    colorRgb = inkRgb
                                                )
                                                viewModel.addFormAnnotation(ann)
                                                selectedAnnotationId = ann.id
                                            }
                                            PdfAnnotationType.HIGHLIGHT -> {
                                                val ann = PdfFormAnnotation(
                                                    pageIndex = currentPageIndex,
                                                    type = PdfAnnotationType.HIGHLIGHT,
                                                    normalizedX = nx,
                                                    normalizedY = ny,
                                                    fontSizePt = 14f,
                                                    colorRgb = inkRgb,
                                                    highlightWidthFraction = 0.30f
                                                )
                                                viewModel.addFormAnnotation(ann)
                                                selectedAnnotationId = ann.id
                                            }
                                        }
                                    }
                                }
                                .testTag("fill_form_page_canvas")
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.preview_doc_title),
                                    contentScale = ContentScale.FillBounds,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else if (isRenderingPage) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }

                            // Render placed annotations for the active page
                            if (canvasSizePx.width > 0 && canvasSizePx.height > 0) {
                                val pageWidthDp = with(density) { canvasSizePx.width.toDp().value }
                                // Scale factor matching 595pt A4 width to rendered canvas dp
                                val ptToDpScale = (pageWidthDp / 595f).coerceIn(0.45f, 1.8f)

                                pageAnnotations.forEach { ann ->
                                    key(ann.id) {
                                        val isSelected = ann.id == selectedAnnotationId
                                        val annColor = Color(
                                            red = (ann.colorRgb.getOrNull(0) ?: 15).coerceIn(0, 255),
                                            green = (ann.colorRgb.getOrNull(1) ?: 23).coerceIn(0, 255),
                                            blue = (ann.colorRgb.getOrNull(2) ?: 42).coerceIn(0, 255)
                                        )
                                        var itemSizePx by remember { mutableStateOf(IntSize.Zero) }
                                        val currentAnn by rememberUpdatedState(ann)

                                        val cxPx = (ann.normalizedX * canvasSizePx.width).roundToInt()
                                        val cyPx = (ann.normalizedY * canvasSizePx.height).roundToInt()

                                        Box(
                                            modifier = Modifier
                                                .offset {
                                                    IntOffset(
                                                        x = cxPx - itemSizePx.width / 2,
                                                        y = cyPx - itemSizePx.height / 2
                                                    )
                                                }
                                                .onSizeChanged { itemSizePx = it }
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(
                                                            width = 1.5.dp,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            shape = RoundedCornerShape(6.dp)
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .padding(4.dp)
                                                .pointerInput(ann.id, canvasSizePx) {
                                                    detectTapGestures(
                                                        onTap = {
                                                            selectedAnnotationId = currentAnn.id
                                                        },
                                                        onDoubleTap = {
                                                            if (currentAnn.type == PdfAnnotationType.TEXT || currentAnn.type == PdfAnnotationType.DATE) {
                                                                editingAnnotation = currentAnn
                                                                pendingTextCoords = null
                                                                textDialogInput = currentAnn.text
                                                                textDialogBold = currentAnn.isBold
                                                            }
                                                        }
                                                    )
                                                }
                                                .pointerInput(ann.id, canvasSizePx) {
                                                    detectDragGestures(
                                                        onDragStart = { selectedAnnotationId = currentAnn.id }
                                                    ) { change, dragAmount ->
                                                        change.consume()
                                                        if (canvasSizePx.width > 0 && canvasSizePx.height > 0) {
                                                            val nextX = (currentAnn.normalizedX + dragAmount.x / canvasSizePx.width.toFloat())
                                                                .coerceIn(0.03f, 0.97f)
                                                            val nextY = (currentAnn.normalizedY + dragAmount.y / canvasSizePx.height.toFloat())
                                                                .coerceIn(0.03f, 0.97f)
                                                            viewModel.updateFormAnnotation(
                                                                currentAnn.copy(normalizedX = nextX, normalizedY = nextY)
                                                            )
                                                        }
                                                    }
                                                }
                                        ) {
                                            when (ann.type) {
                                                PdfAnnotationType.TEXT, PdfAnnotationType.DATE -> {
                                                    Text(
                                                        text = ann.text,
                                                        color = annColor,
                                                        fontSize = (ann.fontSizePt * ptToDpScale).coerceIn(8f, 32f).sp,
                                                        fontWeight = if (ann.isBold || ann.type == PdfAnnotationType.DATE) FontWeight.Bold else FontWeight.Normal,
                                                        lineHeight = (ann.fontSizePt * ptToDpScale * 1.25f).coerceIn(10f, 40f).sp
                                                    )
                                                }
                                                PdfAnnotationType.CHECKMARK -> {
                                                    val boxDp = (ann.fontSizePt * ptToDpScale * 1.4f).coerceIn(18f, 46f).dp
                                                    Canvas(modifier = Modifier.size(boxDp)) {
                                                        val strokeW = (size.minDimension * 0.14f).coerceAtLeast(2.5f)
                                                        val path = androidx.compose.ui.graphics.Path().apply {
                                                            moveTo(size.width * 0.12f, size.height * 0.52f)
                                                            lineTo(size.width * 0.40f, size.height * 0.80f)
                                                            lineTo(size.width * 0.88f, size.height * 0.20f)
                                                        }
                                                        drawPath(
                                                            path = path,
                                                            color = annColor,
                                                            style = Stroke(
                                                                width = strokeW,
                                                                cap = StrokeCap.Round,
                                                                join = StrokeJoin.Round
                                                            )
                                                        )
                                                    }
                                                }
                                                PdfAnnotationType.CROSS -> {
                                                    val boxDp = (ann.fontSizePt * ptToDpScale * 1.3f).coerceIn(18f, 44f).dp
                                                    Canvas(modifier = Modifier.size(boxDp)) {
                                                        val strokeW = (size.minDimension * 0.14f).coerceAtLeast(2.5f)
                                                        drawLine(
                                                            color = annColor,
                                                            start = Offset(size.width * 0.18f, size.height * 0.18f),
                                                            end = Offset(size.width * 0.82f, size.height * 0.82f),
                                                            strokeWidth = strokeW,
                                                            cap = StrokeCap.Round
                                                        )
                                                        drawLine(
                                                            color = annColor,
                                                            start = Offset(size.width * 0.82f, size.height * 0.18f),
                                                            end = Offset(size.width * 0.18f, size.height * 0.82f),
                                                            strokeWidth = strokeW,
                                                            cap = StrokeCap.Round
                                                        )
                                                    }
                                                }
                                                PdfAnnotationType.HIGHLIGHT -> {
                                                    val wDp = (pageWidthDp * ann.highlightWidthFraction.coerceIn(0.08f, 0.85f)).coerceAtLeast(36f).dp
                                                    val hDp = (ann.fontSizePt * ptToDpScale * 1.45f).coerceIn(12f, 44f).dp
                                                    Box(
                                                        modifier = Modifier
                                                            .width(wDp)
                                                            .height(hDp)
                                                            .clip(RoundedCornerShape(3.dp))
                                                            .background(annColor.copy(alpha = 0.36f))
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Selected Annotation Inspector Bar
                    AnimatedVisibility(visible = selectedAnnotation != null) {
                        selectedAnnotation?.let { sel ->
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (sel.type == PdfAnnotationType.TEXT || sel.type == PdfAnnotationType.DATE) {
                                            IconButton(
                                                onClick = {
                                                    editingAnnotation = sel
                                                    pendingTextCoords = null
                                                    textDialogInput = sel.text
                                                    textDialogBold = sel.isBold
                                                },
                                                modifier = Modifier.testTag("fill_selected_edit_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = stringResource(R.string.fill_form_edit_text)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    viewModel.updateFormAnnotation(sel.copy(isBold = !sel.isBold))
                                                },
                                                modifier = Modifier.testTag("fill_selected_bold_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.FormatBold,
                                                    contentDescription = stringResource(R.string.fill_form_bold),
                                                    tint = if (sel.isBold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }
                                        }

                                        IconButton(
                                            onClick = {
                                                if (sel.type == PdfAnnotationType.HIGHLIGHT) {
                                                    viewModel.updateFormAnnotation(
                                                        sel.copy(highlightWidthFraction = (sel.highlightWidthFraction - 0.06f).coerceIn(0.10f, 0.85f))
                                                    )
                                                } else {
                                                    viewModel.updateFormAnnotation(
                                                        sel.copy(fontSizePt = (sel.fontSizePt - 2f).coerceIn(8f, 34f))
                                                    )
                                                }
                                            },
                                            modifier = Modifier.testTag("fill_selected_smaller_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Remove,
                                                contentDescription = stringResource(R.string.fill_form_size_down)
                                            )
                                        }

                                        Text(
                                            text = if (sel.type == PdfAnnotationType.HIGHLIGHT) {
                                                "${(sel.highlightWidthFraction * 100).roundToInt()}%"
                                            } else {
                                                "${sel.fontSizePt.roundToInt()}pt"
                                            },
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                        )

                                        IconButton(
                                            onClick = {
                                                if (sel.type == PdfAnnotationType.HIGHLIGHT) {
                                                    viewModel.updateFormAnnotation(
                                                        sel.copy(highlightWidthFraction = (sel.highlightWidthFraction + 0.06f).coerceIn(0.10f, 0.85f))
                                                    )
                                                } else {
                                                    viewModel.updateFormAnnotation(
                                                        sel.copy(fontSizePt = (sel.fontSizePt + 2f).coerceIn(8f, 34f))
                                                    )
                                                }
                                            },
                                            modifier = Modifier.testTag("fill_selected_larger_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = stringResource(R.string.fill_form_size_up)
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            viewModel.removeFormAnnotation(sel.id)
                                            selectedAnnotationId = null
                                        },
                                        modifier = Modifier.testTag("fill_selected_delete_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.action_delete),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Page navigation controls
                    if (pageCount > 1) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        if (currentPageIndex > 0) {
                                            currentPageIndex--
                                            selectedAnnotationId = null
                                        }
                                    },
                                    enabled = currentPageIndex > 0,
                                    modifier = Modifier.testTag("fill_form_prev_page")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = stringResource(R.string.viewer_previous_page)
                                    )
                                }

                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = stringResource(R.string.viewer_page_of_total, currentPageIndex + 1, pageCount),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                    Text(
                                        text = stringResource(R.string.fill_form_annotations_count, annotations.size),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        if (currentPageIndex < pageCount - 1) {
                                            currentPageIndex++
                                            selectedAnnotationId = null
                                        }
                                    },
                                    enabled = currentPageIndex < pageCount - 1,
                                    modifier = Modifier.testTag("fill_form_next_page")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = stringResource(R.string.viewer_next_page)
                                    )
                                }
                            }
                        }
                    }

                    // Output Filename + Save Action
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedTextField(
                                value = outputName,
                                onValueChange = { viewModel.setFillFormOutputName(it) },
                                label = { Text(stringResource(R.string.common_output_filename)) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("fill_form_output_name_field")
                            )

                            Button(
                                onClick = { viewModel.executeFillForm() },
                                enabled = annotations.isNotEmpty() && !isProcessing,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(vertical = 14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("fill_form_save_button")
                            ) {
                                Icon(imageVector = Icons.Default.Save, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.fill_form_save_button, annotations.size),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    // Add / Edit Text Annotation Dialog
    if (pendingTextCoords != null || editingAnnotation != null) {
        AlertDialog(
            onDismissRequest = {
                pendingTextCoords = null
                editingAnnotation = null
            },
            title = {
                Text(
                    text = if (editingAnnotation != null) {
                        stringResource(R.string.fill_form_edit_text)
                    } else {
                        stringResource(R.string.fill_form_add_text_title)
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = textDialogInput,
                        onValueChange = { textDialogInput = it },
                        label = { Text(stringResource(R.string.fill_form_text_label)) },
                        placeholder = { Text(stringResource(R.string.fill_form_text_placeholder)) },
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fill_form_text_dialog_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = {
                                textDialogInput = if (textDialogInput.isBlank()) todayFormatted else "$textDialogInput $todayFormatted"
                            },
                            label = { Text(stringResource(R.string.fill_form_insert_today)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.CalendarToday,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                        FilterChip(
                            selected = textDialogBold,
                            onClick = { textDialogBold = !textDialogBold },
                            label = { Text(stringResource(R.string.fill_form_bold)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.FormatBold,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = textDialogInput.trim()
                        if (cleaned.isNotEmpty()) {
                            val existing = editingAnnotation
                            if (existing != null) {
                                viewModel.updateFormAnnotation(existing.copy(text = cleaned, isBold = textDialogBold))
                                selectedAnnotationId = existing.id
                            } else {
                                val (nx, ny) = pendingTextCoords ?: (0.5f to 0.5f)
                                val ann = PdfFormAnnotation(
                                    pageIndex = currentPageIndex,
                                    type = PdfAnnotationType.TEXT,
                                    text = cleaned,
                                    normalizedX = nx,
                                    normalizedY = ny,
                                    fontSizePt = 14f,
                                    colorRgb = FORM_INK_COLORS[selectedColorIndex].rgb.copyOf(),
                                    isBold = textDialogBold
                                )
                                viewModel.addFormAnnotation(ann)
                                selectedAnnotationId = ann.id
                            }
                        }
                        pendingTextCoords = null
                        editingAnnotation = null
                    },
                    enabled = textDialogInput.isNotBlank(),
                    modifier = Modifier.testTag("fill_form_text_dialog_confirm")
                ) {
                    Text(stringResource(R.string.action_apply))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingTextCoords = null
                        editingAnnotation = null
                    }
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun FormToolChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        },
        modifier = Modifier.testTag(testTag)
    )
}
