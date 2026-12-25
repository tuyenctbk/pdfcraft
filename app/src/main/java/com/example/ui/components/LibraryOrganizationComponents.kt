package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.util.LibraryFolder
import com.example.ui.util.LibraryOrganizationStore
import com.example.ui.util.LibraryTag

/**
 * Folders shelf + Color Tags strip displayed inside LibraryScreen for instant filtering
 * and creation of custom folders and color tags.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryFoldersAndTagsSection(
    folders: List<LibraryFolder>,
    tags: List<LibraryTag>,
    fileFolderMap: Map<String, String>,
    totalFileCount: Int,
    selectedFolderId: String?,
    selectedTagId: String?,
    onSelectFolder: (String?) -> Unit,
    onSelectTag: (String?) -> Unit,
    onCreateFolderClick: () -> Unit,
    onEditFolder: (LibraryFolder) -> Unit,
    onCreateTagClick: () -> Unit,
    onDeleteTag: (LibraryTag) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Folders Shelf Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.library_folders_section_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
            TextButton(
                onClick = onCreateFolderClick,
                modifier = Modifier.testTag("library_add_folder_button")
            ) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.library_new_folder), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Folders Horizontal Row
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item(key = "folder_all") {
                val isSelected = selectedFolderId == null
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectFolder(null) }
                        .testTag("library_folder_all")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderCopy,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${stringResource(R.string.library_folder_all)} ($totalFileCount)",
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            items(folders, key = { it.id }) { folder ->
                val isSelected = selectedFolderId == folder.id
                val folderColor = Color(folder.colorHex)
                val count = fileFolderMap.values.count { it == folder.id }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) folderColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) folderColor else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(
                            onClick = { onSelectFolder(if (isSelected) null else folder.id) },
                            onLongClick = { onEditFolder(folder) }
                        )
                        .testTag("library_folder_chip_${folder.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = folderColor,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = folder.name,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = CircleShape,
                            color = folderColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = count.toString(),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = folderColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }

        // Color Tags Horizontal Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(tags, key = { it.id }) { tag ->
                    val isSelected = selectedTagId == tag.id
                    val tagColor = Color(tag.colorHex)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) tagColor.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) tagColor else tagColor.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(20.dp))
                            .combinedClickable(
                                onClick = { onSelectTag(if (isSelected) null else tag.id) },
                                onLongClick = { onDeleteTag(tag) }
                            )
                            .testTag("library_tag_chip_${tag.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(tagColor)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = tag.name,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                item(key = "add_tag_pill") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onCreateTagClick() }
                            .testTag("library_add_tag_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.NewLabel,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.library_new_tag),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact folder + color tag pills rendered directly inside each Library document card.
 */
@Composable
fun LibraryFileBadgesRow(
    folder: LibraryFolder?,
    tags: List<LibraryTag>,
    modifier: Modifier = Modifier
) {
    if (folder == null && tags.isEmpty()) return
    Row(
        modifier = modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        folder?.let { f ->
            val c = Color(f.colorHex)
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = c.copy(alpha = 0.14f),
                border = BorderStroke(0.5.dp, c.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = c,
                        modifier = Modifier.size(11.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = f.name,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = c,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        tags.take(3).forEach { tag ->
            val c = Color(tag.colorHex)
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = c.copy(alpha = 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(c)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = tag.name,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Dialog to create or rename a custom Library folder with an 8-color swatch palette.
 */
@Composable
fun FolderEditorDialog(
    existingFolder: LibraryFolder?,
    onDismiss: () -> Unit,
    onSave: (name: String, colorHex: Long) -> Boolean,
    onDelete: (() -> Unit)? = null
) {
    var nameInput by remember(existingFolder?.id) { mutableStateOf(existingFolder?.name ?: "") }
    var selectedColor by remember(existingFolder?.id) {
        mutableStateOf(existingFolder?.colorHex ?: LibraryOrganizationStore.FOLDER_COLOR_PALETTE.first())
    }
    var showDuplicateError by remember(existingFolder?.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = Color(selectedColor)) },
        title = {
            Text(
                text = if (existingFolder == null) {
                    stringResource(R.string.library_create_folder_title)
                } else {
                    stringResource(R.string.library_edit_folder_title)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        nameInput = it
                        showDuplicateError = false
                    },
                    label = { Text(stringResource(R.string.library_folder_name_label)) },
                    placeholder = { Text(stringResource(R.string.library_folder_name_placeholder)) },
                    isError = showDuplicateError,
                    supportingText = if (showDuplicateError) {
                        { Text(stringResource(R.string.library_folder_duplicate_msg)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("folder_name_input")
                )
                Text(
                    text = stringResource(R.string.library_pick_color),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
                ColorPaletteRow(
                    colors = LibraryOrganizationStore.FOLDER_COLOR_PALETTE,
                    selectedColor = selectedColor,
                    onSelect = { selectedColor = it }
                )
                if (existingFolder != null && onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.library_delete_folder_btn))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val saved = onSave(nameInput.trim(), selectedColor)
                    if (!saved) showDuplicateError = true
                },
                enabled = nameInput.trim().isNotEmpty(),
                modifier = Modifier.testTag("save_folder_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Dialog to create a custom color tag with an 8-color swatch palette.
 */
@Composable
fun CreateTagDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, colorHex: Long) -> Boolean
) {
    var nameInput by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(LibraryOrganizationStore.TAG_COLOR_PALETTE.first()) }
    var showDuplicateError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.NewLabel, contentDescription = null, tint = Color(selectedColor)) },
        title = { Text(stringResource(R.string.library_create_tag_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        nameInput = it
                        showDuplicateError = false
                    },
                    label = { Text(stringResource(R.string.library_tag_name_label)) },
                    placeholder = { Text(stringResource(R.string.library_tag_name_placeholder)) },
                    isError = showDuplicateError,
                    supportingText = if (showDuplicateError) {
                        { Text(stringResource(R.string.library_tag_duplicate_msg)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tag_name_input")
                )
                Text(
                    text = stringResource(R.string.library_pick_color),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
                ColorPaletteRow(
                    colors = LibraryOrganizationStore.TAG_COLOR_PALETTE,
                    selectedColor = selectedColor,
                    onSelect = { selectedColor = it }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val created = onCreate(nameInput.trim(), selectedColor)
                    if (!created) showDuplicateError = true
                },
                enabled = nameInput.trim().isNotEmpty(),
                modifier = Modifier.testTag("save_tag_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Unified Organize Dialog for assigning a file (or a bulk selection of files) to a Folder
 * and toggling Color Tags in one clean flow.
 */
@Composable
fun OrganizeFileDialog(
    title: String,
    folders: List<LibraryFolder>,
    tags: List<LibraryTag>,
    currentFolderId: String?,
    currentTagIds: Set<String>,
    onSelectFolder: (String?) -> Unit,
    onToggleTag: (String) -> Unit,
    onRequestCreateFolder: () -> Unit,
    onRequestCreateTag: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Folder Selection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.library_assign_folder),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(onClick = onRequestCreateFolder) {
                        Text(stringResource(R.string.library_new_folder), fontSize = 11.sp)
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = currentFolderId == null,
                            onClick = { onSelectFolder(null) },
                            label = { Text(stringResource(R.string.library_no_folder), fontSize = 12.sp) }
                        )
                    }
                    items(folders, key = { it.id }) { folder ->
                        val c = Color(folder.colorHex)
                        FilterChip(
                            selected = currentFolderId == folder.id,
                            onClick = { onSelectFolder(folder.id) },
                            leadingIcon = {
                                Icon(Icons.Default.Folder, contentDescription = null, tint = c, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(folder.name, fontSize = 12.sp) }
                        )
                    }
                }

                HorizontalDivider()

                // Color Tags Selection
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.library_assign_tags),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    TextButton(onClick = onRequestCreateTag) {
                        Text(stringResource(R.string.library_new_tag), fontSize = 11.sp)
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tags, key = { it.id }) { tag ->
                        val c = Color(tag.colorHex)
                        val selected = currentTagIds.contains(tag.id)
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleTag(tag.id) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(c)
                                )
                            },
                            label = { Text(tag.name, fontSize = 12.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}

@Composable
private fun ColorPaletteRow(
    colors: List<Long>,
    selectedColor: Long,
    onSelect: (Long) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(colors, key = { it }) { hex ->
            val isSelected = hex == selectedColor
            val swatch = Color(hex)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(hex) }
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .then(
                            if (isSelected) {
                                Modifier.border(2.5.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            } else Modifier
                        )
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
