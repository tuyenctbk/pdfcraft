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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import com.example.data.pdf.PdfCropMargins
import com.example.data.pdf.PdfEngine
import com.example.ui.MainViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CropScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceUri by viewModel.cropSourceUri.collectAsStateWithLifecycle()
    val sourceFile by viewModel.cropSourceFile.collectAsStateWithLifecycle()
    val pageCount by viewModel.cropPageCount.collectAsStateWithLifecycle()
    val margins by viewModel.cropMargins.collectAsStateWithLifecycle()
    val applyToAllPages by viewModel.cropApplyToAllPages.collectAsStateWithLifecycle()
    val outputName by viewModel.cropOutputName.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val processingMessage by viewModel.processingMessage.collectAsStateWithLifecycle()

    var currentPageIndex by remember(sourceFile?.absolutePath) { mutableIntStateOf(0) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRenderingPage by remember { mutableStateOf(false) }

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
        uri?.let { viewModel.loadPdfForCrop(it) }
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
                            modifier = Modifier.testTag("crop_back_button")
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
                                text = stringResource(R.string.crop_title),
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
                                } ?: stringResource(R.string.crop_subtitle),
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
                        modifier = Modifier.testTag("select_crop_pdf_button")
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
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.size(84.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Crop,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = stringResource(R.string.crop_empty_title),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.crop_empty_desc),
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
                        modifier = Modifier.testTag("crop_open_empty_button")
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
                    // Scope Toggle + Kept Area Pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = applyToAllPages,
                                onClick = { viewModel.setCropApplyToAllPages(true) },
                                label = { Text(stringResource(R.string.crop_scope_all_pages)) },
                                modifier = Modifier.testTag("crop_scope_all_chip")
                            )
                            FilterChip(
                                selected = !applyToAllPages,
                                onClick = { viewModel.setCropApplyToAllPages(false) },
                                label = { Text(stringResource(R.string.crop_scope_current_page)) },
                                modifier = Modifier.testTag("crop_scope_current_chip")
                            )
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.crop_kept_percent, margins.keptAreaPercent),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // 1-tap Presets Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = { viewModel.updateCropMargins(PdfCropMargins(0f, 0f, 0f, 0f)) },
                            label = { Text(stringResource(R.string.crop_preset_reset)) },
                            leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("crop_preset_reset")
                        )
                        AssistChip(
                            onClick = { viewModel.updateCropMargins(PdfCropMargins(0.05f, 0.05f, 0.05f, 0.05f)) },
                            label = { Text(stringResource(R.string.crop_preset_trim_5)) },
                            modifier = Modifier.testTag("crop_preset_trim_5")
                        )
                        AssistChip(
                            onClick = { viewModel.updateCropMargins(PdfCropMargins(0.10f, 0.10f, 0.10f, 0.10f)) },
                            label = { Text(stringResource(R.string.crop_preset_trim_10)) },
                            modifier = Modifier.testTag("crop_preset_trim_10")
                        )
                        AssistChip(
                            onClick = { viewModel.updateCropMargins(PdfCropMargins(0.04f, 0.14f, 0.04f, 0.14f)) },
                            label = { Text(stringResource(R.string.crop_preset_header_footer)) },
                            modifier = Modifier.testTag("crop_preset_header_footer")
                        )
                    }

                    // Interactive Crop Preview Canvas
                    val aspectRatio = remember(pageBitmap) {
                        val bmp = pageBitmap
                        if (bmp != null && bmp.height > 0) {
                            (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.55f, 1.85f)
                        } else {
                            0.72f
                        }
                    }

                    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
                    var dragOrigin by remember { mutableStateOf<Offset?>(null) }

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
                                .pointerInput(sourceFile?.absolutePath) {
                                    detectDragGestures(
                                        onDragStart = { start ->
                                            if (canvasSize.width > 0 && canvasSize.height > 0) {
                                                dragOrigin = Offset(
                                                    (start.x / canvasSize.width.toFloat()).coerceIn(0f, 1f),
                                                    (start.y / canvasSize.height.toFloat()).coerceIn(0f, 1f)
                                                )
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val origin = dragOrigin ?: return@detectDragGestures
                                            if (canvasSize.width <= 0 || canvasSize.height <= 0) return@detectDragGestures
                                            val curX = (change.position.x / canvasSize.width.toFloat()).coerceIn(0f, 1f)
                                            val curY = (change.position.y / canvasSize.height.toFloat()).coerceIn(0f, 1f)
                                            val l = minOf(origin.x, curX)
                                            val r = 1f - maxOf(origin.x, curX)
                                            val t = minOf(origin.y, curY)
                                            val b = 1f - maxOf(origin.y, curY)
                                            viewModel.updateCropMargins(PdfCropMargins(l, t, r, b).clamped())
                                        },
                                        onDragEnd = { dragOrigin = null },
                                        onDragCancel = { dragOrigin = null }
                                    )
                                }
                                .testTag("crop_page_canvas"),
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

                            // Darkened trim veil + crisp crop frame + rule-of-thirds guides
                            val frameColor = MaterialTheme.colorScheme.primary
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val safe = margins.clamped()
                                val cropLeft = safe.left * w
                                val cropTop = safe.top * h
                                val cropRight = (1f - safe.right) * w
                                val cropBottom = (1f - safe.bottom) * h
                                val cropW = (cropRight - cropLeft).coerceAtLeast(8f)
                                val cropH = (cropBottom - cropTop).coerceAtLeast(8f)

                                val veil = Color.Black.copy(alpha = 0.52f)
                                // Top veil
                                if (cropTop > 0f) drawRect(veil, Offset.Zero, Size(w, cropTop))
                                // Bottom veil
                                if (cropBottom < h) drawRect(veil, Offset(0f, cropBottom), Size(w, h - cropBottom))
                                // Left veil
                                if (cropLeft > 0f) drawRect(veil, Offset(0f, cropTop), Size(cropLeft, cropH))
                                // Right veil
                                if (cropRight < w) drawRect(veil, Offset(cropRight, cropTop), Size(w - cropRight, cropH))

                                // Rule-of-thirds guides inside frame
                                val guideColor = Color.White.copy(alpha = 0.45f)
                                drawLine(guideColor, Offset(cropLeft + cropW / 3f, cropTop), Offset(cropLeft + cropW / 3f, cropBottom), strokeWidth = 1.dp.toPx())
                                drawLine(guideColor, Offset(cropLeft + cropW * 2f / 3f, cropTop), Offset(cropLeft + cropW * 2f / 3f, cropBottom), strokeWidth = 1.dp.toPx())
                                drawLine(guideColor, Offset(cropLeft, cropTop + cropH / 3f), Offset(cropRight, cropTop + cropH / 3f), strokeWidth = 1.dp.toPx())
                                drawLine(guideColor, Offset(cropLeft, cropTop + cropH * 2f / 3f), Offset(cropRight, cropTop + cropH * 2f / 3f), strokeWidth = 1.dp.toPx())

                                // Outer crop border
                                drawRect(
                                    color = frameColor,
                                    topLeft = Offset(cropLeft, cropTop),
                                    size = Size(cropW, cropH),
                                    style = Stroke(width = 2.5.dp.toPx())
                                )

                                // Bold corner L-handles
                                val handleLen = 16.dp.toPx().coerceAtMost(minOf(cropW, cropH) / 3f)
                                val handleStroke = 4.dp.toPx()
                                // Top-Left
                                drawLine(frameColor, Offset(cropLeft, cropTop), Offset(cropLeft + handleLen, cropTop), handleStroke)
                                drawLine(frameColor, Offset(cropLeft, cropTop), Offset(cropLeft, cropTop + handleLen), handleStroke)
                                // Top-Right
                                drawLine(frameColor, Offset(cropRight, cropTop), Offset(cropRight - handleLen, cropTop), handleStroke)
                                drawLine(frameColor, Offset(cropRight, cropTop), Offset(cropRight, cropTop + handleLen), handleStroke)
                                // Bottom-Left
                                drawLine(frameColor, Offset(cropLeft, cropBottom), Offset(cropLeft + handleLen, cropBottom), handleStroke)
                                drawLine(frameColor, Offset(cropLeft, cropBottom), Offset(cropLeft, cropBottom - handleLen), handleStroke)
                                // Bottom-Right
                                drawLine(frameColor, Offset(cropRight, cropBottom), Offset(cropRight - handleLen, cropBottom), handleStroke)
                                drawLine(frameColor, Offset(cropRight, cropBottom), Offset(cropRight, cropBottom - handleLen), handleStroke)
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
                                onClick = { currentPageIndex = (currentPageIndex - 1).coerceAtLeast(0) },
                                enabled = currentPageIndex > 0,
                                modifier = Modifier.testTag("crop_prev_page_button")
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
                                onClick = { currentPageIndex = (currentPageIndex + 1).coerceAtMost(pageCount - 1) },
                                enabled = currentPageIndex < pageCount - 1,
                                modifier = Modifier.testTag("crop_next_page_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.action_next)
                                )
                            }
                        }
                    }

                    // Precision Margin Sliders Card
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.crop_margins_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            CropMarginSliderRow(
                                label = stringResource(R.string.crop_margin_top),
                                value = margins.top,
                                onValueChange = { viewModel.updateCropMargins(margins.copy(top = it).clamped()) }
                            )
                            CropMarginSliderRow(
                                label = stringResource(R.string.crop_margin_bottom),
                                value = margins.bottom,
                                onValueChange = { viewModel.updateCropMargins(margins.copy(bottom = it).clamped()) }
                            )
                            CropMarginSliderRow(
                                label = stringResource(R.string.crop_margin_left),
                                value = margins.left,
                                onValueChange = { viewModel.updateCropMargins(margins.copy(left = it).clamped()) }
                            )
                            CropMarginSliderRow(
                                label = stringResource(R.string.crop_margin_right),
                                value = margins.right,
                                onValueChange = { viewModel.updateCropMargins(margins.copy(right = it).clamped()) }
                            )
                        }
                    }

                    // Output Filename & Save Button
                    OutlinedTextField(
                        value = outputName,
                        onValueChange = { viewModel.setCropOutputName(it) },
                        label = { Text(stringResource(R.string.common_output_filename)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("crop_output_name_input")
                    )

                    Button(
                        onClick = { viewModel.executeCrop(currentPageIndex) },
                        enabled = !isProcessing && !margins.isEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("execute_crop_button")
                    ) {
                        Icon(imageVector = Icons.Default.Crop, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.crop_apply_button),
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

@Composable
private fun CropMarginSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.width(64.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Slider(
            value = value.coerceIn(0f, 0.45f),
            onValueChange = onValueChange,
            valueRange = 0f..0.45f,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${(value * 100f).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.End,
            modifier = Modifier.width(40.dp)
        )
    }
}
