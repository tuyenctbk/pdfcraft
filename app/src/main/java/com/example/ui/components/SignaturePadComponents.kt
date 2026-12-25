package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.pdf.PdfEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

data class SignatureStroke(
    val points: List<Offset>,
    val color: Color,
    val strokeWidthPx: Float
)

@Composable
fun SignaturePadDialog(
    onApplySignature: (bitmap: Bitmap, saveToLibrary: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val inkColors = remember {
        listOf(
            Color(0xFF0F172A),
            Color(0xFF1E3A8A),
            Color(0xFFB91C1C),
            Color(0xFF047857)
        )
    }
    var selectedColor by remember { mutableStateOf(inkColors.first()) }
    var selectedThicknessDp by remember { mutableFloatStateOf(4.5f) }
    var saveToLibrary by remember { mutableStateOf(true) }

    val strokes = remember { mutableStateListOf<SignatureStroke>() }
    var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val strokeWidthPx = with(density) { selectedThicknessDp.dp.toPx() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .padding(16.dp)
                .testTag("signature_pad_dialog")
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Draw,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.sign_pad_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_signature_pad_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                    }
                }

                Text(
                    text = stringResource(R.string.sign_pad_hint),
                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Ink Color & Thickness Controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        inkColors.forEach { ink ->
                            val isSelected = ink == selectedColor
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(ink)
                                    .border(
                                        width = if (isSelected) 2.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.6f),
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = ink }
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3.0f, 4.5f, 7.0f).forEach { widthDp ->
                            val active = abs(selectedThicknessDp - widthDp) < 0.2f
                            Surface(
                                onClick = { selectedThicknessDp = widthDp },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.size(width = 36.dp, height = 32.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size((widthDp * 1.8f).dp.coerceIn(5.dp, 14.dp))
                                            .clip(CircleShape)
                                            .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Interactive Drawing Canvas (Crisp Paper Pad)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFFAFAFA))
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        .onSizeChanged { padSize = it }
                        .pointerInput(selectedColor, strokeWidthPx) {
                            detectTapGestures { tapOffset ->
                                val clamped = Offset(
                                    tapOffset.x.coerceIn(0f, size.width.toFloat()),
                                    tapOffset.y.coerceIn(0f, size.height.toFloat())
                                )
                                strokes.add(
                                    SignatureStroke(
                                        points = listOf(clamped),
                                        color = selectedColor,
                                        strokeWidthPx = strokeWidthPx
                                    )
                                )
                            }
                        }
                        .pointerInput(selectedColor, strokeWidthPx) {
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    activePoints = listOf(startOffset)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val clamped = Offset(
                                        change.position.x.coerceIn(0f, size.width.toFloat()),
                                        change.position.y.coerceIn(0f, size.height.toFloat())
                                    )
                                    activePoints = activePoints + clamped
                                },
                                onDragEnd = {
                                    if (activePoints.isNotEmpty()) {
                                        strokes.add(
                                            SignatureStroke(
                                                points = activePoints,
                                                color = selectedColor,
                                                strokeWidthPx = strokeWidthPx
                                            )
                                        )
                                        activePoints = emptyList()
                                    }
                                },
                                onDragCancel = {
                                    activePoints = emptyList()
                                }
                            )
                        }
                        .testTag("signature_drawing_canvas")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Subtle signature baseline
                        val lineY = size.height * 0.74f
                        drawLine(
                            color = Color(0xFFCBD5E1),
                            start = Offset(24.dp.toPx(), lineY),
                            end = Offset(size.width - 24.dp.toPx(), lineY),
                            strokeWidth = 1.2.dp.toPx()
                        )

                        fun drawStroke(pts: List<Offset>, color: Color, width: Float) {
                            if (pts.isEmpty()) return
                            if (pts.size == 1) {
                                drawCircle(color = color, radius = width / 2f, center = pts.first())
                                return
                            }
                            val path = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                for (i in 1 until pts.size) {
                                    val prev = pts[i - 1]
                                    val curr = pts[i]
                                    val midX = (prev.x + curr.x) / 2f
                                    val midY = (prev.y + curr.y) / 2f
                                    quadraticTo(prev.x, prev.y, midX, midY)
                                }
                                lineTo(pts.last().x, pts.last().y)
                            }
                            drawPath(
                                path = path,
                                color = color,
                                style = Stroke(
                                    width = width,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }

                        strokes.forEach { s -> drawStroke(s.points, s.color, s.strokeWidthPx) }
                        if (activePoints.isNotEmpty()) {
                            drawStroke(activePoints, selectedColor, strokeWidthPx)
                        }
                    }

                    if (strokes.isEmpty() && activePoints.isEmpty()) {
                        Text(
                            text = stringResource(R.string.sign_pad_placeholder),
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (strokes.isNotEmpty()) {
                                    strokes.removeAt(strokes.lastIndex)
                                }
                            },
                            enabled = strokes.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).testTag("signature_undo_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_undo), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = {
                                strokes.clear()
                                activePoints = emptyList()
                            },
                            enabled = strokes.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).testTag("signature_clear_button")
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_clear), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { saveToLibrary = !saveToLibrary }
                    ) {
                        Checkbox(
                            checked = saveToLibrary,
                            onCheckedChange = { saveToLibrary = it },
                            modifier = Modifier.testTag("signature_save_checkbox")
                        )
                        Text(
                            text = stringResource(R.string.sign_save_for_reuse),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Button(
                    onClick = {
                        val rendered = renderStrokesToCroppedBitmap(strokes.toList(), padSize)
                        if (rendered != null) {
                            onApplySignature(rendered, saveToLibrary)
                        }
                    },
                    enabled = strokes.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("apply_signature_button")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_pad_apply), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun renderStrokesToCroppedBitmap(
    strokes: List<SignatureStroke>,
    padSize: IntSize
): Bitmap? {
    val allPoints = strokes.flatMap { it.points }
    if (allPoints.isEmpty()) return null

    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxX = Float.MIN_VALUE
    var maxY = Float.MIN_VALUE
    var maxStroke = 8f

    strokes.forEach { stroke ->
        maxStroke = maxOf(maxStroke, stroke.strokeWidthPx)
        stroke.points.forEach { p ->
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
    }

    val padding = maxStroke + 18f
    val left = (minX - padding).coerceAtLeast(0f)
    val top = (minY - padding).coerceAtLeast(0f)
    val right = (maxX + padding).coerceAtMost(padSize.width.toFloat().coerceAtLeast(maxX + padding))
    val bottom = (maxY + padding).coerceAtMost(padSize.height.toFloat().coerceAtLeast(maxY + padding))

    val rawW = (right - left).coerceAtLeast(48f)
    val rawH = (bottom - top).coerceAtLeast(24f)

    // Scale up 2x for crisp edges inside PDFBox
    val scale = 2.0f
    val bmpW = (rawW * scale).roundToInt().coerceIn(80, 1800)
    val bmpH = (rawH * scale).roundToInt().coerceIn(40, 1000)

    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    canvas.translate(-left, -top)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    strokes.forEach { stroke ->
        paint.color = stroke.color.toArgb()
        paint.strokeWidth = stroke.strokeWidthPx
        val pts = stroke.points
        if (pts.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(pts.first().x, pts.first().y, stroke.strokeWidthPx / 2f, paint)
            paint.style = Paint.Style.STROKE
        } else {
            val path = AndroidPath().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val curr = pts[i]
                    quadTo(prev.x, prev.y, (prev.x + curr.x) / 2f, (prev.y + curr.y) / 2f)
                }
                lineTo(pts.last().x, pts.last().y)
            }
            canvas.drawPath(path, paint)
        }
    }
    return bitmap
}

@Composable
fun VisualSignaturePlacementDialog(
    sourceFile: File,
    pageCount: Int,
    initialPageIndex: Int,
    initialNormalizedX: Float,
    initialNormalizedY: Float,
    initialWidthFraction: Float,
    signatureBitmap: Bitmap?,
    signerName: String,
    onConfirm: (pageIndex: Int, normX: Float, normY: Float, widthFraction: Float) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var pageIdx by remember(initialPageIndex) { mutableIntStateOf(initialPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))) }
    var normX by remember(initialNormalizedX) { mutableFloatStateOf(initialNormalizedX) }
    var normY by remember(initialNormalizedY) { mutableFloatStateOf(initialNormalizedY) }
    var widthFrac by remember(initialWidthFraction) { mutableFloatStateOf(initialWidthFraction) }
    var pageBitmap by remember(sourceFile.absolutePath, pageIdx) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(sourceFile.absolutePath, pageIdx) { mutableStateOf(true) }
    var previewBoxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(sourceFile.absolutePath, pageIdx) {
        isLoading = true
        pageBitmap = PdfEngine.renderPageThumbnail(context, sourceFile, pageIdx, targetWidthDp = 420)
        isLoading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize().testTag("visual_signature_placement_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.sign_place_dialog_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = stringResource(R.string.sign_place_dialog_hint),
                                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Button(
                            onClick = { onConfirm(pageIdx, normX, normY, widthFrac) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("confirm_signature_placement_button")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_done), fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Interactive Page Stage
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    } else if (pageBitmap != null) {
                        val bmp = pageBitmap!!
                        val pageAspect = (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.4f, 2.5f)
                        val widthBasedHeight = maxWidth / pageAspect
                        val fittedWidth = if (widthBasedHeight <= maxHeight) maxWidth else maxHeight * pageAspect
                        val fittedHeight = if (widthBasedHeight <= maxHeight) widthBasedHeight else maxHeight
                        Box(
                            modifier = Modifier
                                .size(width = fittedWidth, height = fittedHeight)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White)
                                .border(1.dp, MaterialTheme.colorScheme.outline)
                                .onSizeChanged { previewBoxSize = it }
                                .pointerInput(Unit) {
                                    detectTapGestures { tap ->
                                        if (size.width > 0 && size.height > 0) {
                                            normX = (tap.x / size.width.toFloat()).coerceIn(0.10f, 0.90f)
                                            normY = (tap.y / size.height.toFloat()).coerceIn(0.08f, 0.92f)
                                        }
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        if (size.width > 0 && size.height > 0) {
                                            normX = (normX + dragAmount.x / size.width.toFloat()).coerceIn(0.10f, 0.90f)
                                            normY = (normY + dragAmount.y / size.height.toFloat()).coerceIn(0.08f, 0.92f)
                                        }
                                    }
                                }
                                .testTag("signature_placement_stage")
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(R.string.viewer_page_of_total, pageIdx + 1, pageCount.coerceAtLeast(1)),
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )

                            // Live Draggable Signature Box Overlay
                            if (previewBoxSize.width > 0 && previewBoxSize.height > 0) {
                                val boxWidthPx = (previewBoxSize.width * widthFrac).roundToInt().coerceAtLeast(60)
                                val sigAspect = if (signatureBitmap != null && signatureBitmap.width > 0) {
                                    (signatureBitmap.height.toFloat() / signatureBitmap.width.toFloat()).coerceIn(0.22f, 0.85f)
                                } else {
                                    0.32f
                                }
                                val boxHeightPx = (boxWidthPx * sigAspect).roundToInt().coerceAtLeast(36)
                                val offsetX = (normX * previewBoxSize.width - boxWidthPx / 2f)
                                    .roundToInt()
                                    .coerceIn(0, (previewBoxSize.width - boxWidthPx).coerceAtLeast(0))
                                val offsetY = (normY * previewBoxSize.height - boxHeightPx / 2f)
                                    .roundToInt()
                                    .coerceIn(0, (previewBoxSize.height - boxHeightPx).coerceAtLeast(0))

                                val boxWidthDp = with(LocalDensity.current) { boxWidthPx.toDp() }
                                val boxHeightDp = with(LocalDensity.current) { boxHeightPx.toDp() }

                                Surface(
                                    color = if (signatureBitmap != null) Color.Transparent else Color(0xFFF6FCF9).copy(alpha = 0.92f),
                                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .offset { IntOffset(offsetX, offsetY) }
                                        .size(width = boxWidthDp, height = boxHeightDp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.fillMaxSize().padding(3.dp)
                                    ) {
                                        if (signatureBitmap != null) {
                                            Image(
                                                bitmap = signatureBitmap.asImageBitmap(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = signerName.ifBlank { stringResource(R.string.sign_preview_stamp_label) },
                                                    color = Color(0xFF0F172A),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = stringResource(R.string.sign_drag_hint),
                                                    color = Color(0xFF047857),
                                                    fontSize = 8.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Controls: Page Switcher + Size Slider + Presets
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { if (pageIdx > 0) pageIdx-- },
                                enabled = pageIdx > 0
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = stringResource(R.string.preview_action_previous))
                            }
                            Text(
                                text = stringResource(R.string.viewer_page_of_total, pageIdx + 1, pageCount.coerceAtLeast(1)),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            IconButton(
                                onClick = { if (pageIdx < pageCount - 1) pageIdx++ },
                                enabled = pageIdx < pageCount - 1
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = stringResource(R.string.preview_action_next))
                            }
                        }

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
                                value = widthFrac,
                                onValueChange = { widthFrac = it },
                                valueRange = 0.18f..0.55f,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(widthFrac * 100).roundToInt()}%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val presets = listOf(
                                Triple(R.string.sign_preset_bottom_left, 0.24f, 0.86f),
                                Triple(R.string.sign_preset_bottom_center, 0.50f, 0.86f),
                                Triple(R.string.sign_preset_bottom_right, 0.76f, 0.86f),
                                Triple(R.string.sign_preset_center, 0.50f, 0.50f)
                            )
                            presets.forEach { (labelRes, px, py) ->
                                OutlinedButton(
                                    onClick = {
                                        normX = px
                                        normY = py
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = stringResource(labelRes),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
