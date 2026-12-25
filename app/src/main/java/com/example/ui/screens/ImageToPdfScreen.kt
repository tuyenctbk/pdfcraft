package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.pdf.PdfEngine
import com.example.data.pdf.PdfPageMargin
import com.example.data.pdf.PdfPageOrientation
import com.example.data.pdf.PdfPageSizePreset
import com.example.data.pdf.ScanFilter
import com.example.data.pdf.ScannedImageItem
import com.example.ui.MainViewModel
import java.io.File

@Composable
fun ImageToPdfScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scannedItems by viewModel.scannedImageItems.collectAsStateWithLifecycle()
    val options by viewModel.imageToPdfOptions.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val outputName by viewModel.imageToPdfOutputName.collectAsStateWithLifecycle()

    var tempCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showPageSettings by remember { mutableStateOf(false) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addImagesToPdf(uris)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success && tempCameraUri != null) {
            viewModel.addImagesToPdf(listOf(tempCameraUri!!))
        }
    }

    fun launchCamera() {
        try {
            val photoFile = File.createTempFile("camera_photo_", ".jpg", context.cacheDir)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                photoFile
            )
            tempCameraUri = uri
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            viewModel.showUserMessage(context.getString(R.string.image_to_pdf_camera_error, e.localizedMessage ?: ""))
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .align(Alignment.TopCenter)
                .padding(16.dp)
        ) {
            // Header Bar
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = { viewModel.setActiveTool(null) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onSurface)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.image_to_pdf_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            Text(
                                text = stringResource(R.string.image_to_pdf_subtitle),
                                style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (scannedItems.isNotEmpty()) {
                        TextButton(
                            onClick = { viewModel.clearImagesToPdf() },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(stringResource(R.string.action_clear_all), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Select / Capture Options
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { imagePickerLauncher.launch("image/*") },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("select_images_button")
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.image_to_pdf_select_photos), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                OutlinedButton(
                    onClick = { launchCamera() },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("capture_camera_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.image_to_pdf_capture_photo), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (scannedItems.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DocumentScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(56.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.image_to_pdf_empty_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.image_to_pdf_empty_desc),
                                style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    // Header count + Page Layout Settings Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.image_to_pdf_selected_count, scannedItems.size),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        )

                        FilterChip(
                            selected = showPageSettings,
                            onClick = { showPageSettings = !showPageSettings },
                            label = {
                                Text(
                                    text = if (options.pageSize == PdfPageSizePreset.AUTO_FIT) {
                                        pageSizeLabel(options.pageSize)
                                    } else {
                                        "${pageSizeLabel(options.pageSize)} • ${marginLabel(options.margin)}"
                                    },
                                    fontSize = 11.sp
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                            modifier = Modifier.testTag("scan_page_settings_chip")
                        )
                    }

                    // Expandable Paper Size / Orientation / Margin Config
                    if (showPageSettings) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.scan_paper_size_label),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PdfPageSizePreset.entries.forEach { preset ->
                                        FilterChip(
                                            selected = options.pageSize == preset,
                                            onClick = { viewModel.setImageToPdfOptions(options.copy(pageSize = preset)) },
                                            label = { Text(pageSizeLabel(preset), fontSize = 11.sp) }
                                        )
                                    }
                                }

                                if (options.pageSize != PdfPageSizePreset.AUTO_FIT) {
                                    Text(
                                        text = stringResource(R.string.scan_orientation_label),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        PdfPageOrientation.entries.forEach { orient ->
                                            FilterChip(
                                                selected = options.orientation == orient,
                                                onClick = { viewModel.setImageToPdfOptions(options.copy(orientation = orient)) },
                                                label = { Text(orientationLabel(orient), fontSize = 11.sp) }
                                            )
                                        }
                                    }

                                    Text(
                                        text = stringResource(R.string.scan_margin_label),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        PdfPageMargin.entries.forEach { margin ->
                                            FilterChip(
                                                selected = options.margin == margin,
                                                onClick = { viewModel.setImageToPdfOptions(options.copy(margin = margin)) },
                                                label = { Text(marginLabel(margin), fontSize = 11.sp) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Batch Filter Bar (Apply to all pages)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.scan_filter_all_label),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        ScanFilter.entries.forEach { filter ->
                            val allMatch = scannedItems.all { it.filter == filter }
                            FilterChip(
                                selected = allMatch,
                                onClick = { viewModel.applyFilterToAllScannedImages(filter) },
                                label = { Text(scanFilterLabel(filter), fontSize = 11.sp) },
                                modifier = Modifier.testTag("scan_batch_filter_${filter.name}")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 128.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        itemsIndexed(scannedItems, key = { _, item -> item.id }) { index, item ->
                            val composeFilter = remember(item.filter) {
                                PdfEngine.buildScanColorMatrix(item.filter)?.let { androidCm ->
                                    ColorFilter.colorMatrix(ColorMatrix(androidCm.array))
                                }
                            }
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(166.dp)
                                    .clickable { editingIndex = index }
                                    .testTag("scan_page_card_$index")
                            ) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .background(Color(0xFF0F172A).copy(alpha = 0.06f))
                                    ) {
                                        AsyncImage(
                                            model = item.uri,
                                            contentDescription = stringResource(R.string.common_page_number, index + 1),
                                            contentScale = ContentScale.Crop,
                                            colorFilter = composeFilter,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer { rotationZ = item.rotationDegrees.toFloat() }
                                        )

                                        // Page Number Badge
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(bottomEnd = 8.dp),
                                            modifier = Modifier.align(Alignment.TopStart)
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }

                                        // Delete Action (48dp touch target)
                                        IconButton(
                                            onClick = { viewModel.removeImageFromPdf(index) },
                                            modifier = Modifier.align(Alignment.TopEnd)
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .background(
                                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                                        CircleShape
                                                    )
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = stringResource(R.string.action_remove),
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }

                                    // Card Footer: Filter badge + Quick Rotate button
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 8.dp, end = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = scanFilterLabel(item.filter),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { viewModel.rotateScannedImage(index, 90) },
                                            modifier = Modifier.testTag("rotate_scan_page_$index")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                                contentDescription = stringResource(R.string.rotate_page_cd, index + 1),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = outputName,
                        onValueChange = { viewModel.setImageToPdfOutputName(it) },
                        label = { Text(stringResource(R.string.output_file_name_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("image_to_pdf_output_name_input")
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Button(
                        onClick = { viewModel.executeImagesToPdf() },
                        enabled = !isProcessing && scannedItems.isNotEmpty(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("generate_image_pdf_button")
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.image_to_pdf_create_button, scannedItems.size), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }
        }
    }

    val activeEditIdx = editingIndex
    val activeItem = activeEditIdx?.let { scannedItems.getOrNull(it) }
    if (activeEditIdx != null && activeItem != null) {
        ScanPageEditorDialog(
            index = activeEditIdx,
            total = scannedItems.size,
            item = activeItem,
            onRotate = { viewModel.rotateScannedImage(activeEditIdx, 90) },
            onSelectFilter = { filter -> viewModel.setScannedImageFilter(activeEditIdx, filter) },
            onMoveEarlier = {
                if (activeEditIdx > 0) {
                    viewModel.moveImageToPdf(activeEditIdx, activeEditIdx - 1)
                    editingIndex = activeEditIdx - 1
                }
            },
            onMoveLater = {
                if (activeEditIdx < scannedItems.lastIndex) {
                    viewModel.moveImageToPdf(activeEditIdx, activeEditIdx + 1)
                    editingIndex = activeEditIdx + 1
                }
            },
            onDismiss = { editingIndex = null }
        )
    }
}

@Composable
private fun ScanPageEditorDialog(
    index: Int,
    total: Int,
    item: ScannedImageItem,
    onRotate: () -> Unit,
    onSelectFilter: (ScanFilter) -> Unit,
    onMoveEarlier: () -> Unit,
    onMoveLater: () -> Unit,
    onDismiss: () -> Unit
) {
    val composeFilter = remember(item.filter) {
        PdfEngine.buildScanColorMatrix(item.filter)?.let { androidCm ->
            ColorFilter.colorMatrix(ColorMatrix(androidCm.array))
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.viewer_page_of_total, index + 1, total),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = stringResource(R.string.common_page_number, index + 1),
                        contentScale = ContentScale.Fit,
                        colorFilter = composeFilter,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                            .graphicsLayer { rotationZ = item.rotationDegrees.toFloat() }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ScanFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = item.filter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(scanFilterLabel(filter), fontSize = 11.sp) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onMoveEarlier, enabled = index > 0) {
                        Icon(Icons.Default.ChevronLeft, contentDescription = stringResource(R.string.thumb_move_earlier))
                    }
                    OutlinedButton(onClick = onRotate, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.thumb_rotate_90), fontSize = 12.sp)
                    }
                    IconButton(onClick = onMoveLater, enabled = index < total - 1) {
                        Icon(Icons.Default.ChevronRight, contentDescription = stringResource(R.string.thumb_move_later))
                    }
                }
            }
        }
    }
}

@Composable
private fun scanFilterLabel(filter: ScanFilter): String = when (filter) {
    ScanFilter.ORIGINAL -> stringResource(R.string.scan_filter_original)
    ScanFilter.DOC_ENHANCED -> stringResource(R.string.scan_filter_enhanced)
    ScanFilter.GRAYSCALE -> stringResource(R.string.scan_filter_grayscale)
    ScanFilter.BLACK_AND_WHITE -> stringResource(R.string.scan_filter_bw)
}

@Composable
private fun pageSizeLabel(preset: PdfPageSizePreset): String = when (preset) {
    PdfPageSizePreset.AUTO_FIT -> stringResource(R.string.scan_size_auto)
    PdfPageSizePreset.A4 -> stringResource(R.string.scan_size_a4)
    PdfPageSizePreset.US_LETTER -> stringResource(R.string.scan_size_letter)
}

@Composable
private fun orientationLabel(orientation: PdfPageOrientation): String = when (orientation) {
    PdfPageOrientation.AUTO -> stringResource(R.string.scan_orient_auto)
    PdfPageOrientation.PORTRAIT -> stringResource(R.string.scan_orient_portrait)
    PdfPageOrientation.LANDSCAPE -> stringResource(R.string.scan_orient_landscape)
}

@Composable
private fun marginLabel(margin: PdfPageMargin): String = when (margin) {
    PdfPageMargin.NONE -> stringResource(R.string.scan_margin_none)
    PdfPageMargin.STANDARD -> stringResource(R.string.scan_margin_standard)
    PdfPageMargin.WIDE -> stringResource(R.string.scan_margin_wide)
}
