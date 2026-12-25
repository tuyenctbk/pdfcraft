package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.pdf.PdfEngine
import com.example.ui.MainViewModel
import com.example.ui.components.PdfDocumentPreviewCard
import com.example.ui.components.SignaturePadDialog
import com.example.ui.components.VisualSignaturePlacementDialog
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sourceUri by viewModel.signSourceUri.collectAsStateWithLifecycle()
    val sourceFile by viewModel.signSourceFile.collectAsStateWithLifecycle()
    val pageCount by viewModel.signPageCount.collectAsStateWithLifecycle()
    val signerName by viewModel.signerName.collectAsStateWithLifecycle()
    val signReason by viewModel.signReason.collectAsStateWithLifecycle()
    val outputName by viewModel.signOutputName.collectAsStateWithLifecycle()
    val targetPageIndex by viewModel.signPageIndex.collectAsStateWithLifecycle()
    val normX by viewModel.signNormalizedX.collectAsStateWithLifecycle()
    val normY by viewModel.signNormalizedY.collectAsStateWithLifecycle()
    val widthFraction by viewModel.signWidthFraction.collectAsStateWithLifecycle()
    val drawnBitmap by viewModel.signSignatureBitmap.collectAsStateWithLifecycle()
    val includeStamp by viewModel.signIncludeStamp.collectAsStateWithLifecycle()
    val includeDate by viewModel.signIncludeDate.collectAsStateWithLifecycle()
    val savedSignatureFiles by viewModel.savedSignatureFiles.collectAsStateWithLifecycle()
    val isProcessing by viewModel.isProcessing.collectAsStateWithLifecycle()
    val processingMessage by viewModel.processingMessage.collectAsStateWithLifecycle()

    var showSignaturePad by remember { mutableStateOf(false) }
    var showPlacementDialog by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.loadPdfForSign(it) }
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
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { viewModel.setActiveTool(null) },
                                modifier = Modifier.testTag("sign_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.sign_title),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                )
                                Text(
                                    text = sourceFile?.let {
                                        stringResource(R.string.common_file_pages_size, it.name, pageCount, PdfEngine.formatFileSize(it.length()))
                                    } ?: stringResource(R.string.sign_subtitle),
                                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Button(
                            onClick = { filePickerLauncher.launch(arrayOf("application/pdf", "image/*", "text/plain", "*/*")) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("select_sign_pdf_button")
                        ) {
                            Icon(imageVector = Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (sourceFile == null) stringResource(R.string.action_select_pdf) else stringResource(R.string.action_change),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isProcessing, enter = fadeIn(), exit = fadeOut()) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(text = processingMessage, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (sourceFile == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(32.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(imageVector = Icons.Default.Draw, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                            }

                            Spacer(modifier = Modifier.height(18.dp))

                            Text(
                                text = stringResource(R.string.sign_empty_title),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = stringResource(R.string.sign_empty_desc),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            )

                            Spacer(modifier = Modifier.height(24.dp))

                            Button(
                                onClick = { filePickerLauncher.launch(arrayOf("application/pdf", "image/*", "text/plain", "*/*")) },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sign_empty_import_button")
                            ) {
                                Icon(imageVector = Icons.Default.FileUpload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.sign_open_file), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item {
                        PdfDocumentPreviewCard(
                            file = sourceFile,
                            uri = sourceUri,
                            title = stringResource(R.string.preview_doc_title)
                        )
                    }

                    // Drawable Handwritten Signature Pad & Saved Signatures Card
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Gesture, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.sign_handwritten_section_title),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                    if (drawnBitmap != null) {
                                        TextButton(
                                            onClick = { viewModel.setSignSignatureBitmap(null) },
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                                        ) {
                                            Text(stringResource(R.string.action_clear), fontSize = 12.sp)
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                val activeSig = drawnBitmap
                                if (activeSig != null) {
                                    Surface(
                                        color = Color(0xFFFAFAFA),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(110.dp)
                                            .clickable { showSignaturePad = true }
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(12.dp)) {
                                            Image(
                                                bitmap = activeSig.asImageBitmap(),
                                                contentDescription = stringResource(R.string.sign_handwritten_section_title),
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                }

                                Button(
                                    onClick = { showSignaturePad = true },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("open_signature_pad_button")
                                ) {
                                    Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (activeSig != null) stringResource(R.string.sign_redraw_button) else stringResource(R.string.sign_draw_button),
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (savedSignatureFiles.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text(
                                        text = stringResource(R.string.sign_saved_signatures_label),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        items(savedSignatureFiles, key = { it.absolutePath }) { sigFile ->
                                            Surface(
                                                color = Color(0xFFFAFAFA),
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier
                                                    .size(width = 148.dp, height = 58.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { viewModel.selectSavedSignature(sigFile) }
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxSize(),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    AsyncImage(
                                                        model = sigFile,
                                                        contentDescription = stringResource(R.string.sign_saved_signatures_label),
                                                        contentScale = ContentScale.Fit,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight()
                                                            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 2.dp)
                                                    )
                                                    IconButton(
                                                        onClick = { viewModel.deleteSavedSignature(sigFile) }
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Default.Close,
                                                            contentDescription = stringResource(R.string.action_remove),
                                                            tint = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Visual Placement & Target Page Card
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.OpenWith, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.sign_placement_section_title),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.viewer_page_of_total, targetPageIndex + 1, pageCount.coerceAtLeast(1)),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                if (pageCount > 1) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = { viewModel.setSignTargetPage(targetPageIndex - 1) },
                                            enabled = targetPageIndex > 0,
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(Icons.Default.ChevronLeft, contentDescription = stringResource(R.string.preview_action_previous))
                                        }
                                        Text(
                                            text = stringResource(R.string.sign_target_page_label, targetPageIndex + 1, pageCount),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        OutlinedButton(
                                            onClick = { viewModel.setSignTargetPage(targetPageIndex + 1) },
                                            enabled = targetPageIndex < pageCount - 1,
                                            modifier = Modifier.height(48.dp)
                                        ) {
                                            Icon(Icons.Default.ChevronRight, contentDescription = stringResource(R.string.preview_action_next))
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))
                                }

                                OutlinedButton(
                                    onClick = { showPlacementDialog = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("open_visual_placement_button")
                                ) {
                                    Icon(Icons.Default.TouchApp, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.sign_place_visually_button),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val presets = listOf(
                                        Triple(R.string.sign_preset_bottom_left, 0.24f, 0.86f),
                                        Triple(R.string.sign_preset_bottom_center, 0.50f, 0.86f),
                                        Triple(R.string.sign_preset_bottom_right, 0.76f, 0.86f),
                                        Triple(R.string.sign_preset_center, 0.50f, 0.50f)
                                    )
                                    presets.forEach { (labelRes, px, py) ->
                                        val isNear = kotlin.math.abs(normX - px) < 0.05f && kotlin.math.abs(normY - py) < 0.05f
                                        FilterChip(
                                            selected = isNear,
                                            onClick = { viewModel.setSignPlacement(px, py) },
                                            label = {
                                                Text(
                                                    text = stringResource(labelRes),
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.sign_size_label),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Slider(
                                        value = widthFraction,
                                        onValueChange = { viewModel.setSignWidthFraction(it) },
                                        valueRange = 0.18f..0.55f,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${(widthFraction * 100).roundToInt()}%",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    // Signatory Details & Stamp Options Card
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(imageVector = Icons.Default.Badge, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.sign_details_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.sign_include_stamp_label),
                                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = includeStamp,
                                        onCheckedChange = { viewModel.setSignIncludeStamp(it) }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.sign_include_date_label),
                                        style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = includeDate,
                                        onCheckedChange = { viewModel.setSignIncludeDate(it) }
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                OutlinedTextField(
                                    value = signerName,
                                    onValueChange = { viewModel.setSignerName(it) },
                                    label = { Text(stringResource(R.string.sign_signer_name_label)) },
                                    placeholder = { Text(stringResource(R.string.sign_signer_name_placeholder)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("signer_name_input")
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                OutlinedTextField(
                                    value = signReason,
                                    onValueChange = { viewModel.setSignReason(it) },
                                    label = { Text(stringResource(R.string.sign_reason_label)) },
                                    placeholder = { Text(stringResource(R.string.sign_reason_placeholder)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("sign_reason_input")
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                OutlinedTextField(
                                    value = outputName,
                                    onValueChange = { viewModel.setSignOutputName(it) },
                                    label = { Text(stringResource(R.string.output_file_name_label)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("sign_output_name_input")
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.padding(16.dp)) {
                        Button(
                            onClick = { viewModel.executeSign() },
                            enabled = !isProcessing && sourceFile != null && (drawnBitmap != null || signerName.isNotBlank()),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("execute_sign_button")
                        ) {
                            Icon(imageVector = Icons.Default.Draw, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.sign_button), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (showSignaturePad) {
        SignaturePadDialog(
            onApplySignature = { bmp, saveToLibrary ->
                viewModel.setSignSignatureBitmap(bmp)
                if (saveToLibrary) {
                    viewModel.saveDrawnSignatureToLibrary(bmp)
                }
                showSignaturePad = false
            },
            onDismiss = { showSignaturePad = false }
        )
    }

    val activeSource = sourceFile
    if (showPlacementDialog && activeSource != null) {
        VisualSignaturePlacementDialog(
            sourceFile = activeSource,
            pageCount = pageCount,
            initialPageIndex = targetPageIndex,
            initialNormalizedX = normX,
            initialNormalizedY = normY,
            initialWidthFraction = widthFraction,
            signatureBitmap = drawnBitmap,
            signerName = signerName,
            onConfirm = { pIdx, px, py, wFrac ->
                viewModel.setSignTargetPage(pIdx)
                viewModel.setSignPlacement(px, py)
                viewModel.setSignWidthFraction(wFrac)
                showPlacementDialog = false
            },
            onDismiss = { showPlacementDialog = false }
        )
    }
}
