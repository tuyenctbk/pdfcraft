package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BrandingWatermark
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.PdfOperationType
import com.example.ui.MainViewModel
import com.example.ui.components.bounceClickable
import com.example.ui.components.staggeredEntrance
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalIsDarkTheme

enum class ToolCategory(val titleRes: Int) {
    ALL(R.string.tools_category_all),
    CONVERT(R.string.tools_category_convert),
    PAGES(R.string.tools_category_pages),
    SECURITY(R.string.tools_category_security),
    OPTIMIZE(R.string.tools_category_optimize)
}

data class ToolItemData(
    val titleRes: Int,
    val descRes: Int,
    val icon: ImageVector,
    val operationType: PdfOperationType,
    val category: ToolCategory,
    val isNew: Boolean = false,
    val isPopular: Boolean = false,
    val iconTint: Color = Color(0xFF10B981),
    val containerColor: Color = Color(0xFF064E3B),
    val keywords: String = ""
)

val ALL_PDF_TOOLS = listOf(
    ToolItemData(
        titleRes = R.string.tool_markup_title,
        descRes = R.string.tool_markup_desc,
        icon = Icons.Default.Gesture,
        operationType = PdfOperationType.MARKUP,
        category = ToolCategory.PAGES,
        isNew = true,
        isPopular = true,
        iconTint = Color(0xFFEF4444),
        containerColor = Color(0xFF7F1D1D),
        keywords = "markup draw pen highlighter arrow box circle ellipse sketch annotate ink"
    ),
    ToolItemData(
        titleRes = R.string.tool_organize_pages_title,
        descRes = R.string.tool_organize_pages_desc,
        icon = Icons.Default.DashboardCustomize,
        operationType = PdfOperationType.ORGANIZE_PAGES,
        category = ToolCategory.PAGES,
        isNew = true,
        isPopular = true,
        iconTint = Color(0xFF0EA5E9),
        containerColor = Color(0xFF0C4A6E),
        keywords = "organize reorder arrange duplicate blank lined grid insert delete rotate pages studio"
    ),
    ToolItemData(
        titleRes = R.string.tool_merge_title,
        descRes = R.string.tool_merge_desc,
        icon = Icons.Default.Merge,
        operationType = PdfOperationType.MERGE,
        category = ToolCategory.CONVERT,
        isPopular = true,
        iconTint = Color(0xFF10B981),
        containerColor = Color(0xFF064E3B),
        keywords = "merge combine concatenate join append bind pdfs"
    ),
    ToolItemData(
        titleRes = R.string.tool_split_title,
        descRes = R.string.tool_split_desc,
        icon = Icons.Default.ContentCut,
        operationType = PdfOperationType.SPLIT,
        category = ToolCategory.PAGES,
        iconTint = Color(0xFF38BDF8),
        containerColor = Color(0xFF075985),
        keywords = "split extract cut separate range pages divide"
    ),
    ToolItemData(
        titleRes = R.string.tool_image_to_pdf_title,
        descRes = R.string.tool_image_to_pdf_desc,
        icon = Icons.Default.AddPhotoAlternate,
        operationType = PdfOperationType.IMAGE_TO_PDF,
        category = ToolCategory.CONVERT,
        isNew = true,
        iconTint = Color(0xFFA78BFA),
        containerColor = Color(0xFF4C1D95),
        keywords = "image images photos camera gallery picture pictures convert snapshot scan"
    ),
    ToolItemData(
        titleRes = R.string.tool_page_number_title,
        descRes = R.string.tool_page_number_desc,
        icon = Icons.Default.FormatListNumbered,
        operationType = PdfOperationType.PAGE_NUMBER,
        category = ToolCategory.PAGES,
        isNew = true,
        iconTint = Color(0xFFFBBF24),
        containerColor = Color(0xFF78350F),
        keywords = "page number numbers header footer stamp numbering count pagination"
    ),
    ToolItemData(
        titleRes = R.string.tool_compress_title,
        descRes = R.string.tool_compress_desc,
        icon = Icons.Default.Compress,
        operationType = PdfOperationType.COMPRESS,
        category = ToolCategory.OPTIMIZE,
        isPopular = true,
        iconTint = Color(0xFF34D399),
        containerColor = Color(0xFF065F46),
        keywords = "compress reduce optimize shrink small smaller size mb kb storage"
    ),
    ToolItemData(
        titleRes = R.string.tool_rotate_title,
        descRes = R.string.tool_rotate_desc,
        icon = Icons.AutoMirrored.Filled.RotateRight,
        operationType = PdfOperationType.ROTATE,
        category = ToolCategory.PAGES,
        iconTint = Color(0xFF60A5FA),
        containerColor = Color(0xFF1E3A8A),
        keywords = "rotate rotation angle orientation 90 180 270 degrees turn flip"
    ),
    ToolItemData(
        titleRes = R.string.tool_watermark_title,
        descRes = R.string.tool_watermark_desc,
        icon = Icons.AutoMirrored.Filled.BrandingWatermark,
        operationType = PdfOperationType.WATERMARK,
        category = ToolCategory.SECURITY,
        iconTint = Color(0xFFF472B6),
        containerColor = Color(0xFF831843),
        keywords = "watermark stamp confidential protect overlay logo text draft"
    ),
    ToolItemData(
        titleRes = R.string.tool_sign_title,
        descRes = R.string.tool_sign_desc,
        icon = Icons.Default.Draw,
        operationType = PdfOperationType.SIGN,
        category = ToolCategory.SECURITY,
        iconTint = Color(0xFFF87171),
        containerColor = Color(0xFF7F1D1D),
        keywords = "sign signature draw autograph legal agreement contract approve"
    ),
    ToolItemData(
        titleRes = R.string.tool_fill_form_title,
        descRes = R.string.tool_fill_form_desc,
        icon = Icons.Default.EditNote,
        operationType = PdfOperationType.FILL_FORM,
        category = ToolCategory.PAGES,
        isNew = true,
        isPopular = true,
        iconTint = Color(0xFF10B981),
        containerColor = Color(0xFF065F46),
        keywords = "fill form annotate text date checkmark cross highlight edit write comment"
    ),
    ToolItemData(
        titleRes = R.string.tool_redact_title,
        descRes = R.string.tool_redact_desc,
        icon = Icons.Default.VisibilityOff,
        operationType = PdfOperationType.REDACT,
        category = ToolCategory.SECURITY,
        isNew = true,
        isPopular = true,
        iconTint = Color(0xFFEF4444),
        containerColor = Color(0xFF7F1D1D),
        keywords = "redact blackout hide mask censor privacy sensitive flatten remove text"
    ),
    ToolItemData(
        titleRes = R.string.tool_crop_title,
        descRes = R.string.tool_crop_desc,
        icon = Icons.Default.Crop,
        operationType = PdfOperationType.CROP,
        category = ToolCategory.PAGES,
        isNew = true,
        isPopular = true,
        iconTint = Color(0xFF14B8A6),
        containerColor = Color(0xFF134E4A),
        keywords = "crop trim margins cut borders resize frame page bounds"
    ),
    ToolItemData(
        titleRes = R.string.tool_encrypt_title,
        descRes = R.string.tool_encrypt_desc,
        icon = Icons.Default.Lock,
        operationType = PdfOperationType.ENCRYPT,
        category = ToolCategory.SECURITY,
        iconTint = Color(0xFFFB923C),
        containerColor = Color(0xFF7C2D12),
        keywords = "encrypt password lock protection protect secure security pin code"
    ),
    ToolItemData(
        titleRes = R.string.tool_unlock_title,
        descRes = R.string.tool_unlock_desc,
        icon = Icons.Default.LockOpen,
        operationType = PdfOperationType.UNLOCK,
        category = ToolCategory.SECURITY,
        isNew = true,
        iconTint = Color(0xFF34D399),
        containerColor = Color(0xFF065F46),
        keywords = "unlock decrypt remove password unprotect restrictions owner user security"
    ),
    ToolItemData(
        titleRes = R.string.tool_doc_info_title,
        descRes = R.string.tool_doc_info_desc,
        icon = Icons.Default.Info,
        operationType = PdfOperationType.DOCUMENT_INFO,
        category = ToolCategory.OPTIMIZE,
        isPopular = true,
        iconTint = Color(0xFF06B6D4),
        containerColor = Color(0xFF164E63),
        keywords = "info document metadata author created date pages properties inspector details size encryption"
    ),
    ToolItemData(
        titleRes = R.string.tool_metadata_title,
        descRes = R.string.tool_metadata_desc,
        icon = Icons.Default.Tune,
        operationType = PdfOperationType.METADATA,
        category = ToolCategory.OPTIMIZE,
        iconTint = Color(0xFF2DD4BF),
        containerColor = Color(0xFF134E4A),
        keywords = "metadata edit properties title author subject keywords tags info"
    ),
    ToolItemData(
        titleRes = R.string.tool_text_to_pdf_title,
        descRes = R.string.tool_text_to_pdf_desc,
        icon = Icons.Default.TextFields,
        operationType = PdfOperationType.TEXT_TO_PDF,
        category = ToolCategory.CONVERT,
        isNew = true,
        iconTint = Color(0xFF38BDF8),
        containerColor = Color(0xFF0C4A6E),
        keywords = "text markdown csv txt notes code txt to pdf convert editor source"
    ),
    ToolItemData(
        titleRes = R.string.tool_pdf_to_text_title,
        descRes = R.string.tool_pdf_to_text_desc,
        icon = Icons.Default.Description,
        operationType = PdfOperationType.PDF_TO_TEXT,
        category = ToolCategory.CONVERT,
        isNew = true,
        iconTint = Color(0xFFF59E0B),
        containerColor = Color(0xFF78350F),
        keywords = "pdf to text extract text stripper copy export ocr readable words"
    ),
    ToolItemData(
        titleRes = R.string.tool_pdf_to_images_title,
        descRes = R.string.tool_pdf_to_images_desc,
        icon = Icons.Default.PhotoLibrary,
        operationType = PdfOperationType.PDF_TO_IMAGES,
        category = ToolCategory.CONVERT,
        isNew = true,
        iconTint = Color(0xFFEC4899),
        containerColor = Color(0xFF831843),
        keywords = "pdf to images photos render pages png jpeg jpg gallery pictures"
    ),
    ToolItemData(
        titleRes = R.string.tool_html_to_pdf_title,
        descRes = R.string.tool_html_to_pdf_desc,
        icon = Icons.Default.Code,
        operationType = PdfOperationType.HTML_TO_PDF,
        category = ToolCategory.CONVERT,
        isNew = true,
        iconTint = Color(0xFF8B5CF6),
        containerColor = Color(0xFF4C1D95),
        keywords = "html to pdf web markup website page css convert table"
    )
)

@Composable
fun ToolsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(ToolCategory.ALL) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val filteredTools = remember(searchQuery, selectedCategory) {
        ALL_PDF_TOOLS.filter { tool ->
            val matchesCategory = selectedCategory == ToolCategory.ALL || tool.category == selectedCategory
            val query = searchQuery.trim().lowercase()
            val matchesSearch = query.isBlank() ||
                    tool.operationType.name.lowercase().contains(query) ||
                    context.getString(tool.category.titleRes).lowercase().contains(query) ||
                    tool.keywords.lowercase().contains(query) ||
                    context.getString(tool.titleRes).lowercase().contains(query) ||
                    context.getString(tool.descRes).lowercase().contains(query)
            matchesCategory && matchesSearch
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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = stringResource(R.string.tools_suite_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.tools_suite_subtitle, ALL_PDF_TOOLS.size),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.tools_badge_offline),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val openPdfLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri ->
                uri?.let { viewModel.openUriInViewer(it) }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .staggeredEntrance(0)
                    .clip(RoundedCornerShape(14.dp))
                    .bounceClickable(focusShape = RoundedCornerShape(14.dp)) { openPdfLauncher.launch(arrayOf("application/pdf")) }
                    .testTag("tools_open_pdf_reader_card")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.hub_open_pdf_reader_title),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                            Text(
                                text = stringResource(R.string.hub_open_pdf_reader_desc),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.tools_search_placeholder), fontSize = 13.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.action_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                },
                trailingIcon = {
                    AnimatedVisibility(
                        visible = searchQuery.isNotEmpty(),
                        enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.7f),
                        exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.7f)
                    ) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_clear), modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tools_search_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            val isDark = LocalIsDarkTheme.current

            // Category Filter Chips
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(ToolCategory.entries) { category ->
                    val isSelected = selectedCategory == category
                    val chipBg by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        animationSpec = tween(180),
                        label = "toolChipBg_${category.name}"
                    )
                    val chipBorder by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        animationSpec = tween(180),
                        label = "toolChipBorder_${category.name}"
                    )
                    val chipText by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        animationSpec = tween(180),
                        label = "toolChipText_${category.name}"
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = chipBg,
                        border = BorderStroke(width = 1.dp, color = chipBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .bounceClickable(focusShape = RoundedCornerShape(12.dp)) { selectedCategory = category }
                            .testTag("tool_category_${category.name}")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(category.titleRes),
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = chipText
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Tool Grid
            if (filteredTools.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.SearchOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.tools_no_match_title, searchQuery),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.tools_no_match_desc),
                            style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredTools, key = { it.operationType.name }) { tool ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, tool.iconTint.copy(alpha = if (isDark) 0.28f else 0.24f)),
                            shape = RoundedCornerShape(18.dp),
                            elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 2.dp else 1.dp),
                            modifier = Modifier
                                .animateItem()
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 164.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .bounceClickable { viewModel.setActiveTool(tool.operationType) }
                                .testTag("tool_card_${tool.operationType.name}")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Surface(
                                        color = tool.iconTint.copy(alpha = if (isDark) 0.16f else 0.13f),
                                        border = BorderStroke(0.5.dp, tool.iconTint.copy(alpha = 0.35f)),
                                        shape = RoundedCornerShape(13.dp),
                                        modifier = Modifier.size(46.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = tool.icon,
                                                contentDescription = null,
                                                tint = tool.iconTint,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }

                                    if (tool.isNew) {
                                        val badgeTint = if (isDark) {
                                            tool.iconTint
                                        } else {
                                            Color(
                                                red = tool.iconTint.red * 0.62f,
                                                green = tool.iconTint.green * 0.62f,
                                                blue = tool.iconTint.blue * 0.62f,
                                                alpha = 1f
                                            )
                                        }
                                        Surface(
                                            color = tool.iconTint.copy(alpha = if (isDark) 0.18f else 0.14f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.hub_badge_new),
                                                fontFamily = JetBrainsMonoFamily,
                                                color = badgeTint,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                                            )
                                        }
                                    } else if (tool.isPopular) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.hub_badge_popular),
                                                fontFamily = JetBrainsMonoFamily,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Column {
                                    Text(
                                        text = stringResource(tool.titleRes),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = stringResource(tool.descRes),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp
                                        ),
                                        maxLines = 2,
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
