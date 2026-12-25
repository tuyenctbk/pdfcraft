package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.pdf.BlankPageStyle
import com.example.data.pdf.OrganizerPageItem
import com.example.ui.MainViewModel
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun PageOrganizerScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val controller = viewModel.pageOrganizerController
    val pages by controller.pages.collectAsStateWithLifecycle()
    val selectedIds by controller.selectedIds.collectAsStateWithLifecycle()
    val thumbnails by controller.thumbnails.collectAsStateWithLifecycle()
    val isLoadingThumbnails by controller.isLoadingThumbnails.collectAsStateWithLifecycle()
    val outputName by controller.outputName.collectAsStateWithLifecycle()
    val canUndo by controller.canUndo.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()

    var showInsertBlankDialog by remember { mutableStateOf(false) }
    var insertAfterIndex by remember { mutableStateOf<Int?>(null) }

    val openPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { controller.loadPdf(it) }
    }

    val appendPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { controller.appendPdf(it) }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 960.dp)
                .align(Alignment.TopCenter)
        ) {
            // Top Studio Header Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { viewModel.setActiveTool(null) },
                            modifier = Modifier.testTag("organizer_back_button")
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
                                text = stringResource(R.string.tool_organize_pages_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (pages.isEmpty()) {
                                    stringResource(R.string.tool_organize_pages_desc)
                                } else if (selectedIds.isNotEmpty()) {
                                    stringResource(R.string.organizer_selected_summary, selectedIds.size, pages.size)
                                } else {
                                    stringResource(R.string.organizer_pages_summary, pages.size)
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 11.sp
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { controller.undo() },
                            enabled = canUndo,
                            modifier = Modifier.testTag("organizer_undo_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Undo,
                                contentDescription = stringResource(R.string.action_undo),
                                tint = if (canUndo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                        IconButton(
                            onClick = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.testTag("organizer_pick_pdf_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = stringResource(R.string.action_select_pdf),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (pages.isEmpty()) {
                // Empty State Onboarding Card
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 460.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(72.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.DashboardCustomize,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(18.dp))
                            Text(
                                text = stringResource(R.string.organizer_empty_title),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.organizer_empty_desc),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(22.dp))
                            Button(
                                onClick = { openPdfLauncher.launch(arrayOf("application/pdf")) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("organizer_select_pdf_cta")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.organizer_select_pdf_btn),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = {
                                    insertAfterIndex = null
                                    showInsertBlankDialog = true
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("organizer_start_blank_cta")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.organizer_start_blank_btn),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            } else {
                // Quick Action Toolbar Ribbon
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        AssistChip(
                            onClick = {
                                insertAfterIndex = null
                                showInsertBlankDialog = true
                            },
                            label = { Text(stringResource(R.string.organizer_insert_blank), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.testTag("organizer_insert_blank_chip")
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { appendPdfLauncher.launch(arrayOf("application/pdf")) },
                            label = { Text(stringResource(R.string.organizer_append_pdf), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = { Icon(Icons.Default.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.testTag("organizer_append_pdf_chip")
                        )
                    }
                    item {
                        AssistChip(
                            onClick = { controller.reverseOrder() },
                            enabled = pages.size > 1,
                            label = { Text(stringResource(R.string.organizer_reverse_order), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                            leadingIcon = { Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.testTag("organizer_reverse_chip")
                        )
                    }
                    item {
                        val allSelected = selectedIds.size == pages.size && pages.isNotEmpty()
                        FilterChip(
                            selected = allSelected,
                            onClick = {
                                if (allSelected) controller.clearSelection() else controller.selectAll()
                            },
                            label = {
                                Text(
                                    text = if (allSelected) stringResource(R.string.action_clear) else stringResource(R.string.action_select_all),
                                    fontSize = 12.sp
                                )
                            },
                            modifier = Modifier.testTag("organizer_select_all_chip")
                        )
                    }
                }

                // Batch Selection Bar
                AnimatedVisibility(visible = selectedIds.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.organizer_batch_count, selectedIds.size),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { controller.rotateSelected(90) },
                                    modifier = Modifier.testTag("organizer_batch_rotate")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.RotateRight,
                                        contentDescription = stringResource(R.string.organizer_rotate_page),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { controller.duplicateSelected() },
                                    modifier = Modifier.testTag("organizer_batch_duplicate")
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = stringResource(R.string.organizer_duplicate_page),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { controller.deleteSelected() },
                                    modifier = Modifier.testTag("organizer_batch_delete")
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { controller.clearSelection() },
                                    modifier = Modifier.testTag("organizer_batch_clear")
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.action_clear),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLoadingThumbnails) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(3.dp)
                    )
                }

                // Visual Page Grid
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("organizer_page_grid")
                ) {
                    itemsIndexed(pages, key = { _, item -> item.id }) { index, item ->
                        val isSelected = selectedIds.contains(item.id)
                        val thumb = item.sourceFile?.let { file ->
                            thumbnails[controller.thumbnailKey(file, item.sourcePageIndex)]
                        }
                        OrganizerPageCard(
                            item = item,
                            displayNumber = index + 1,
                            totalCount = pages.size,
                            isSelected = isSelected,
                            thumbnail = thumb,
                            isLoadingThumbnails = isLoadingThumbnails,
                            onToggleSelect = { controller.toggleSelection(item.id) },
                            onMoveLeft = { controller.movePage(index, index - 1) },
                            onMoveRight = { controller.movePage(index, index + 1) },
                            onRotate = { controller.rotatePage(item.id, 90) },
                            onDuplicate = { controller.duplicatePage(item.id) },
                            onInsertAfter = {
                                insertAfterIndex = index
                                showInsertBlankDialog = true
                            },
                            onDelete = { controller.deletePage(item.id) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }

                // Sticky Bottom Export Dock
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = outputName,
                            onValueChange = { controller.setOutputName(it) },
                            label = { Text(stringResource(R.string.common_output_filename), fontSize = 12.sp) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("organizer_output_name_input")
                        )
                        Button(
                            onClick = { controller.executeOrganize() },
                            enabled = pages.isNotEmpty() && !isProcessing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("organizer_export_button")
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.organizer_export_cta, pages.size),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }

    // Insert Blank / Lined / Grid Page Dialog
    if (showInsertBlankDialog) {
        AlertDialog(
            onDismissRequest = { showInsertBlankDialog = false },
            icon = { Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.organizer_insert_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.organizer_insert_dialog_desc),
                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                    BlankStyleOptionRow(
                        title = stringResource(R.string.organizer_style_blank),
                        subtitle = stringResource(R.string.organizer_style_blank_desc),
                        style = BlankPageStyle.BLANK,
                        onClick = {
                            controller.insertBlankPage(BlankPageStyle.BLANK, insertAfterIndex)
                            showInsertBlankDialog = false
                        }
                    )
                    BlankStyleOptionRow(
                        title = stringResource(R.string.organizer_style_lined),
                        subtitle = stringResource(R.string.organizer_style_lined_desc),
                        style = BlankPageStyle.LINED,
                        onClick = {
                            controller.insertBlankPage(BlankPageStyle.LINED, insertAfterIndex)
                            showInsertBlankDialog = false
                        }
                    )
                    BlankStyleOptionRow(
                        title = stringResource(R.string.organizer_style_grid),
                        subtitle = stringResource(R.string.organizer_style_grid_desc),
                        style = BlankPageStyle.GRID,
                        onClick = {
                            controller.insertBlankPage(BlankPageStyle.GRID, insertAfterIndex)
                            showInsertBlankDialog = false
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showInsertBlankDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun OrganizerPageCard(
    item: OrganizerPageItem,
    displayNumber: Int,
    totalCount: Int,
    isSelected: Boolean,
    thumbnail: android.graphics.Bitmap?,
    isLoadingThumbnails: Boolean,
    onToggleSelect: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onRotate: () -> Unit,
    onDuplicate: () -> Unit,
    onInsertAfter: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedRotation by animateFloatAsState(
        targetValue = item.rotationDegrees.toFloat(),
        animationSpec = tween(220),
        label = "page_rotation_${item.id}"
    )

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("organizer_page_card_$displayNumber")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Thumbnail Preview Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                    .clickable { onToggleSelect() }
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (item.isBlankPage) {
                    BlankPagePreviewMini(
                        style = item.blankStyle,
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(0.72f)
                            .rotate(animatedRotation)
                    )
                } else if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail.asImageBitmap(),
                        contentDescription = stringResource(R.string.organizer_page_preview_cd, displayNumber),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .rotate(animatedRotation)
                            .clip(RoundedCornerShape(6.dp))
                    )
                } else if (isLoadingThumbnails) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.viewer_outline_page_short, item.sourcePageIndex + 1),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.viewer_outline_page_short, item.sourcePageIndex + 1),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Top-left Position Badge
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopStart)
                ) {
                    Text(
                        text = "#$displayNumber",
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }

                // Top-right Selection Indicator
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                // Bottom-left Origin / Rotation Badge
                Row(
                    modifier = Modifier.align(Alignment.BottomStart),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val originText = if (item.isBlankPage) {
                        when (item.blankStyle) {
                            BlankPageStyle.BLANK -> stringResource(R.string.organizer_style_blank)
                            BlankPageStyle.LINED -> stringResource(R.string.organizer_style_lined)
                            BlankPageStyle.GRID -> stringResource(R.string.organizer_style_grid)
                        }
                    } else {
                        stringResource(R.string.viewer_outline_page_short, item.sourcePageIndex + 1)
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ) {
                        Text(
                            text = originText,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    if (item.normalizedRotation != 0) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = "${item.normalizedRotation}°",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // Row 1: Reorder Left / Rotate 90° / Reorder Right (full 48dp IconButtons)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onMoveLeft,
                    enabled = displayNumber > 1,
                    modifier = Modifier.testTag("organizer_move_left_$displayNumber")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.organizer_move_earlier),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onRotate,
                    modifier = Modifier.testTag("organizer_rotate_$displayNumber")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                        contentDescription = stringResource(R.string.organizer_rotate_page),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onMoveRight,
                    enabled = displayNumber < totalCount,
                    modifier = Modifier.testTag("organizer_move_right_$displayNumber")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.organizer_move_later),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Row 2: Duplicate / Insert Blank After / Delete (full 48dp IconButtons)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDuplicate,
                    modifier = Modifier.testTag("organizer_duplicate_$displayNumber")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.organizer_duplicate_page),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onInsertAfter,
                    modifier = Modifier.testTag("organizer_insert_after_$displayNumber")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                        contentDescription = stringResource(R.string.organizer_insert_blank),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    enabled = totalCount > 1,
                    modifier = Modifier.testTag("organizer_delete_$displayNumber")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = if (totalCount > 1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BlankPagePreviewMini(
    style: BlankPageStyle,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        shadowElevation = 2.dp,
        modifier = modifier
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            when (style) {
                BlankPageStyle.BLANK -> Unit
                BlankPageStyle.LINED -> {
                    val marginX = size.width * 0.14f
                    drawLine(
                        color = Color(0xFFFCA5A5),
                        start = Offset(marginX, size.height * 0.1f),
                        end = Offset(marginX, size.height * 0.9f),
                        strokeWidth = 1.5f
                    )
                    val lines = 9
                    for (i in 1..lines) {
                        val y = size.height * (0.12f + i * 0.085f)
                        drawLine(
                            color = Color(0xFFCBD5E1),
                            start = Offset(size.width * 0.08f, y),
                            end = Offset(size.width * 0.92f, y),
                            strokeWidth = 1.2f
                        )
                    }
                }
                BlankPageStyle.GRID -> {
                    val cols = 6
                    val rows = 8
                    for (c in 1 until cols) {
                        val x = size.width * c / cols
                        drawLine(
                            color = Color(0xFFCBD5E1),
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 1f
                        )
                    }
                    for (r in 1 until rows) {
                        val y = size.height * r / rows
                        drawLine(
                            color = Color(0xFFCBD5E1),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1f
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BlankStyleOptionRow(
    title: String,
    subtitle: String,
    style: BlankPageStyle,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("organizer_blank_style_${style.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BlankPagePreviewMini(
                style = style,
                modifier = Modifier.size(width = 36.dp, height = 48.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
            Icon(
                imageVector = Icons.Default.AddCircleOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}
