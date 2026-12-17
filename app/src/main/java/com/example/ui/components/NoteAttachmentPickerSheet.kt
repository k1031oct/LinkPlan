package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.DriveDomainLogic
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveScopedSearchLogic
import com.example.model.EntityType
import com.example.model.NoteDomainLogic
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteSearchScopeMode
import com.example.model.UnifiedNoteListItem
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot

/**
 * Multi-select picker for attaching active v2 documents, Markdown, PDFs, photos, and files
 * (by reference ID only, never duplicating or moving files) to an Event, Task, or Place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteAttachmentPickerSheet(
    sourceType: EntityType,
    sourceId: String,
    snapshot: WorkspaceSnapshot,
    rootFolderId: String,
    gwsConnected: Boolean,
    gwsAuthHeader: String?,
    onLaunchPickerToImport: (() -> Unit)? = null,
    onAttachItems: (List<UnifiedNoteListItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(NoteFilterCategory.ALL) }
    var selectedKeys by remember { mutableStateOf(setOf<String>()) }

    val alreadyAttachedNoteIds = remember(snapshot.links, sourceType, sourceId) {
        snapshot.links.mapNotNull { link ->
            val other = link.otherEnd(sourceType, sourceId)
            if (other?.first == EntityType.NOTE) other.second else null
        }.toSet()
    }

    val alreadyAttachedGwsIds = remember(snapshot.notes, alreadyAttachedNoteIds) {
        snapshot.notes.filter { it.id in alreadyAttachedNoteIds }
            .mapNotNull { it.gwsFileId?.takeIf { fid -> fid.isNotBlank() } }
            .toSet()
    }

    val foldersById = remember(snapshot.notes) {
        DriveFolderTreeLogic.buildFoldersById(snapshot.notes)
    }

    val unifiedItems = remember(
        snapshot.notes,
        foldersById,
        rootFolderId,
        selectedCategory,
        searchQuery
    ) {
        DriveScopedSearchLogic.searchKnownItems(
            allNotes = snapshot.notes,
            query = searchQuery,
            filterCategory = selectedCategory,
            mode = NoteSearchScopeMode.FILENAME_ONLY,
            foldersById = foldersById,
            rootFolderId = rootFolderId
        ).map { hit ->
            DriveDomainLogic.noteToUnified(hit.note, locationLabel = hit.locationLabel)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "資料を添付",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (gwsConnected && onLaunchPickerToImport != null) {
                    androidx.compose.material3.TextButton(
                        onClick = onLaunchPickerToImport,
                        shape = RectangleShape
                    ) {
                        Text("Driveから取り込む", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Text(
                text = "複数選択できます。元の保存先を変えずに参照で添付します（解除してもファイルは削除されません）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("LinkPlan内のファイル名を検索…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "検索") },
                singleLine = true,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_attach_search_input")
            )

            MinimalNoteCategoryIndicator(
                selectedCategory = selectedCategory,
                onSelectCategory = { selectedCategory = it }
            )

            if (unifiedItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(16.dp)
                ) {
                    Text(
                        text = "一致するLinkPlan内の資料がありません。フォルダ画面や「Driveから取り込む」から追加してください。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(unifiedItems, key = { it.stableKey }) { item ->
                        val deterministicId = item.gwsFileId?.let {
                            DriveDomainLogic.buildDeterministicDriveNoteDocId(it)
                        }
                        val isAlreadyAttached = (item.noteItem?.id in alreadyAttachedNoteIds) ||
                            (deterministicId != null && deterministicId in alreadyAttachedNoteIds) ||
                            (item.gwsFileId != null && item.gwsFileId in alreadyAttachedGwsIds)
                        val isChecked = isAlreadyAttached || item.stableKey in selectedKeys

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isChecked) colors.noteContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .clickable(enabled = !isAlreadyAttached) {
                                    selectedKeys = if (item.stableKey in selectedKeys) {
                                        selectedKeys - item.stableKey
                                    } else {
                                        selectedKeys + item.stableKey
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                                .testTag("note_attach_candidate_${item.stableKey}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                enabled = !isAlreadyAttached,
                                onCheckedChange = { checked ->
                                    if (!isAlreadyAttached) {
                                        selectedKeys = if (checked) {
                                            selectedKeys + item.stableKey
                                        } else {
                                            selectedKeys - item.stableKey
                                        }
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            if (item.format.isBinaryMedia) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (item.format == NoteFormat.PDF) Icons.Filled.PictureAsPdf else Icons.Filled.Image,
                                        contentDescription = item.format.displayLabel,
                                        tint = if (item.format == NoteFormat.PDF) MaterialTheme.colorScheme.error else colors.taskAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    if (!item.thumbnailLink.isNullOrBlank()) {
                                        val req = remember(item.thumbnailLink, gwsAuthHeader) {
                                            ImageRequest.Builder(context)
                                                .data(item.thumbnailLink)
                                                .apply {
                                                    if (!gwsAuthHeader.isNullOrBlank()) {
                                                        addHeader("Authorization", gwsAuthHeader)
                                                    }
                                                }
                                                .crossfade(true)
                                                .build()
                                        }
                                        AsyncImage(
                                            model = req,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    NoteFormatBadge(format = item.format)
                                }
                                Text(
                                    text = if (isAlreadyAttached) {
                                        "添付済み"
                                    } else {
                                        listOfNotNull(
                                            item.parentFolderName?.takeIf { it.isNotBlank() },
                                            item.format.displayLabel,
                                            DriveDomainLogic.formatFileSize(item.fileSizeBytes)
                                        ).joinToString("・")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("キャンセル")
                }
                Button(
                    onClick = {
                        val chosen = unifiedItems.filter { it.stableKey in selectedKeys }
                        onAttachItems(chosen)
                        onDismiss()
                    },
                    enabled = selectedKeys.isNotEmpty(),
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("confirm_attach_notes_button")
                ) {
                    Text(
                        if (selectedKeys.isEmpty()) "添付する" else "${selectedKeys.size}件を添付"
                    )
                }
            }
        }
    }
}

/**
 * Minimal, borderless swipeable category indicator shared by NotesScreen & NoteAttachmentPickerSheet:
 * `すべて / ドキュメント / Markdown / PDF / 画像` (clamped at ends).
 */
@Composable
fun MinimalNoteCategoryIndicator(
    selectedCategory: NoteFilterCategory,
    onSelectCategory: (NoteFilterCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    var menuExpanded by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 36.dp.toPx() } }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalSwipeAction(
                    key1 = selectedCategory,
                    thresholdPx = swipeThresholdPx,
                    onSwipeLeft = {
                        val next = NoteDomainLogic.adjacentNoteCategory(selectedCategory, +1)
                        if (next != selectedCategory) onSelectCategory(next)
                    },
                    onSwipeRight = {
                        val prev = NoteDomainLogic.adjacentNoteCategory(selectedCategory, -1)
                        if (prev != selectedCategory) onSelectCategory(prev)
                    }
                )
                .clickable { menuExpanded = true }
                .padding(vertical = 4.dp)
                .testTag("note_category_indicator"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedCategory.displayLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.noteAccent
                    )
                    Text(
                        text = "⇄",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NoteFilterCategory.entries.forEach { category ->
                        val active = category == selectedCategory
                        Box(
                            modifier = Modifier
                                .width(if (active) 20.dp else 10.dp)
                                .height(2.dp)
                                .background(
                                    if (active) colors.noteAccent
                                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                                )
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NoteFilterCategory.entries.forEach { category ->
                    val active = category == selectedCategory
                    Text(
                        text = category.displayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) colors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clickable { onSelectCategory(category) }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                            .testTag("note_filter_${category.name}")
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            shape = RectangleShape,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            NoteFilterCategory.entries.forEach { category ->
                val active = category == selectedCategory
                DropdownMenuItem(
                    text = {
                        Text(
                            text = category.displayLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) colors.noteAccent else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onSelectCategory(category)
                    }
                )
            }
        }
    }
}
