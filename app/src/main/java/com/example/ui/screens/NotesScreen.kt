package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.DocumentHtmlCodec
import com.example.model.DriveDomainLogic
import com.example.model.DriveFolderRef
import com.example.model.EntityType
import com.example.model.FormatAction
import com.example.model.LinkedItemSummary
import com.example.model.NoteDomainLogic
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteFormattingLogic
import com.example.model.NoteItem
import com.example.model.UnifiedNoteListItem
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.InsertLinkDialog
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.MarkdownPreviewView
import com.example.ui.components.MinimalNoteCategoryIndicator
import com.example.ui.components.NoteFormatBadge
import com.example.ui.components.NoteFormatSelectorBar
import com.example.ui.components.NoteFormattingToolbar
import com.example.ui.components.RichDocumentDisplayView
import com.example.ui.components.RichDocumentEditorBox
import com.example.ui.components.SyncSourcePill
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.DriveBrowseUiState
import com.example.viewmodel.WorkspaceSnapshot
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesScreen(
    snapshot: WorkspaceSnapshot,
    driveBrowseState: DriveBrowseUiState,
    gwsConnected: Boolean,
    gwsAuthHeader: String?,
    onRefreshDriveBrowse: (String, NoteFilterCategory) -> Unit,
    onLoadMoreDriveFiles: () -> Unit,
    onOpenItem: (UnifiedNoteListItem) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 56.dp.toPx() } }
    var searchQuery by remember { mutableStateOf(driveBrowseState.searchQuery) }
    var selectedCategory by remember { mutableStateOf(driveBrowseState.filterCategory) }
    val dateFmt = remember { SimpleDateFormat("M/d HH:mm", Locale.JAPAN) }

    LaunchedEffect(gwsConnected, searchQuery) {
        if (gwsConnected) {
            if (searchQuery.isNotBlank()) delay(300L)
            onRefreshDriveBrowse(searchQuery, NoteFilterCategory.ALL)
        }
    }

    val unifiedItems = remember(
        snapshot.notes,
        driveBrowseState.remoteFiles,
        driveBrowseState.driveFullTextHitIds,
        selectedCategory,
        searchQuery
    ) {
        DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            notes = snapshot.notes,
            remoteDriveFiles = driveBrowseState.remoteFiles,
            filterCategory = selectedCategory,
            searchQuery = searchQuery,
            driveFullTextHitIds = driveBrowseState.driveFullTextHitIds
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .horizontalSwipeAction(
                key1 = selectedCategory,
                thresholdPx = swipeThresholdPx,
                onSwipeLeft = {
                    val next = NoteDomainLogic.adjacentNoteCategory(selectedCategory, +1)
                    if (next != selectedCategory) selectedCategory = next
                },
                onSwipeRight = {
                    val prev = NoteDomainLogic.adjacentNoteCategory(selectedCategory, -1)
                    if (prev != selectedCategory) selectedCategory = prev
                }
            )
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("メモ・ドキュメント・PDF・画像を検索…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "メモ・ファイル検索") },
                    trailingIcon = if (driveBrowseState.isLoading) {
                        { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) }
                    } else null,
                    singleLine = true,
                    shape = RectangleShape,
                    colors = flatTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notes_search_input")
                )
            }

            item {
                MinimalNoteCategoryIndicator(
                    selectedCategory = selectedCategory,
                    onSelectCategory = { selectedCategory = it }
                )
            }

        if (!driveBrowseState.errorMessage.isNullOrBlank()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer, RectangleShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = driveBrowseState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        if (unifiedItems.isEmpty() && !driveBrowseState.isLoading) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.Description,
                    accentColor = colors.noteAccent,
                    title = if (searchQuery.isBlank() && selectedCategory == NoteFilterCategory.ALL) {
                        "メモ・ファイルがありません"
                    } else {
                        "一致する項目がありません"
                    },
                    subtitle = "右下の＋ボタンから写真・ファイル（PDF/画像等）・テキストメモを追加できます。"
                )
            }
        } else {
            items(unifiedItems, key = { it.stableKey }) { item ->
                val note = item.noteItem
                val linked = remember(snapshot, note?.id) {
                    if (note != null && note.id.isNotBlank()) {
                        snapshot.linkedItemsFor(EntityType.NOTE, note.id).filter { !it.isBroken }
                    } else {
                        emptyList()
                    }
                }
                val tint = noteCardTint(item.colorKey)
                val sizeLabel = remember(item.fileSizeBytes) { DriveDomainLogic.formatFileSize(item.fileSizeBytes) }
                val updatedLabel = remember(item.updatedEpochMillis) {
                    if (item.updatedEpochMillis > 0L) dateFmt.format(Date(item.updatedEpochMillis)) else ""
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tint, RectangleShape)
                        .clickable { onOpenItem(item) }
                        .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 14.dp)
                        .testTag("note_card_${item.stableKey}"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (item.format.isBinaryMedia) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RectangleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (item.format == NoteFormat.PDF) {
                                        Icons.Filled.PictureAsPdf
                                    } else {
                                        Icons.Filled.Image
                                    },
                                    contentDescription = item.format.displayLabel,
                                    tint = if (item.format == NoteFormat.PDF) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        colors.taskAccent
                                    },
                                    modifier = Modifier.size(28.dp)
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
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (note != null) {
                                    IconButton(
                                        onClick = { onTogglePin(note) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("note_pin_${note.id}")
                                    ) {
                                        Icon(
                                            imageVector = if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                            contentDescription = if (note.pinned) "ピン留め解除" else "ピン留め",
                                            tint = if (note.pinned) colors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            if (!item.format.isBinaryMedia && item.previewText.isNotBlank()) {
                                Text(
                                    text = item.previewText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            } else if (item.format.isBinaryMedia && !item.parentFolderName.isNullOrBlank()) {
                                Text(
                                    text = "保存先: ${item.parentFolderName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (item.tags.isNotEmpty() && !item.format.isBinaryMedia) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            item.tags.forEach { tag ->
                                Box(
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f), RectangleShape)
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "#$tag",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NoteFormatBadge(format = item.format)
                            SyncSourcePill(
                                syncedWithGws = item.syncedWithGws,
                                label = if (item.syncedWithGws) "Drive" else "クラウド"
                            )
                            if (sizeLabel != null) {
                                Text(
                                    text = sizeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (updatedLabel.isNotBlank()) {
                            Text(
                                text = updatedLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (linked.isNotEmpty()) {
                        Box(modifier = Modifier.padding(end = 6.dp)) {
                            LinkedItemsChipStrip(
                                linkedItems = linked,
                                onItemClick = onLinkedItemClick
                            )
                        }
                    }
                }
            }

            if (gwsConnected && driveBrowseState.nextPageToken != null) {
                item {
                    Surface(
                        onClick = onLoadMoreDriveFiles,
                        enabled = !driveBrowseState.isLoadingMore,
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("notes_load_more_drive_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            if (driveBrowseState.isLoadingMore) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("読み込み中…")
                            } else {
                                Text(
                                    text = "さらに読み込む",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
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

@Composable
private fun noteCardTint(colorKey: String): Color {
    val c = LocalLinkPlanColors.current
    return when (colorKey) {
        "AMBER" -> c.noteAmber
        "TEAL" -> c.noteTeal
        "INDIGO" -> c.noteIndigo
        "CORAL" -> c.noteCoral
        else -> c.noteIvory
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorSheet(
    initialNote: NoteItem,
    snapshot: WorkspaceSnapshot,
    gwsConnected: Boolean,
    destinationFolder: DriveFolderRef = DriveFolderRef.MY_DRIVE_ROOT,
    onChangeDestinationFolder: () -> Unit = {},
    onSave: (NoteItem, Boolean, String?) -> Unit,
    onDelete: ((NoteItem) -> Unit)?,
    onAddLinkClick: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isEditing = initialNote.id.isNotBlank()

    var noteFormat by remember(initialNote) {
        mutableStateOf(
            if (isEditing) initialNote.noteFormat
            else if (initialNote.gwsMimeType != null) initialNote.noteFormat
            else NoteFormat.DOCUMENT
        )
    }

    var title by remember(initialNote) { mutableStateOf(initialNote.title) }
    var pinned by remember(initialNote) { mutableStateOf(initialNote.pinned) }
    var colorKey by remember(initialNote) { mutableStateOf(initialNote.colorKey) }
    var tagsInput by remember(initialNote) { mutableStateOf(initialNote.tags.joinToString(", ")) }
    var syncToGws by remember(initialNote, gwsConnected) {
        mutableStateOf(gwsConnected || initialNote.isSyncedWithGws)
    }

    var richDocState by remember(initialNote) {
        val normalized = com.example.model.HtmlEntityDecoder.normalizeDriveNoteOnRead(initialNote)
        mutableStateOf(DocumentHtmlCodec.fromHtml(normalized.content))
    }
    var docTextFieldValue by remember(initialNote) {
        mutableStateOf(TextFieldValue(richDocState.text))
    }
    var rawTextFieldValue by remember(initialNote) {
        mutableStateOf(TextFieldValue(initialNote.content))
    }

    var showPreviewMode by remember(initialNote) { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }

    val linkedItems = remember(snapshot, initialNote.id) {
        if (isEditing) snapshot.linkedItemsFor(EntityType.NOTE, initialNote.id) else emptyList()
    }

    val activeLineIndex = remember(docTextFieldValue.selection, docTextFieldValue.text) {
        val pos = docTextFieldValue.selection.start.coerceIn(0, docTextFieldValue.text.length)
        docTextFieldValue.text.substring(0, pos).count { it == '\n' }
    }

    fun applyFormattingAction(action: FormatAction, linkLabel: String? = null, linkUrl: String? = null) {
        if (action == FormatAction.LINK && linkUrl == null) {
            showLinkDialog = true
            return
        }
        when (noteFormat) {
            NoteFormat.DOCUMENT -> {
                val sel = docTextFieldValue.selection
                val (nextDoc, nextRange) = NoteFormattingLogic.applyDocumentFormat(
                    state = richDocState,
                    selectionStart = minOf(sel.start, sel.end),
                    selectionEnd = maxOf(sel.start, sel.end),
                    action = action,
                    linkUrl = linkUrl,
                    linkLabel = linkLabel
                )
                richDocState = nextDoc
                docTextFieldValue = TextFieldValue(
                    text = nextDoc.text,
                    selection = TextRange(nextRange.first, nextRange.second)
                )
            }
            NoteFormat.MARKDOWN, NoteFormat.LEGACY_TEXT, NoteFormat.PDF, NoteFormat.IMAGE -> {
                val sel = rawTextFieldValue.selection
                val res = NoteFormattingLogic.applyMarkdownFormat(
                    text = rawTextFieldValue.text,
                    selectionStart = minOf(sel.start, sel.end),
                    selectionEnd = maxOf(sel.start, sel.end),
                    action = action,
                    linkUrl = linkUrl,
                    linkLabel = linkLabel
                )
                rawTextFieldValue = TextFieldValue(
                    text = res.text,
                    selection = TextRange(res.selectionStart, res.selectionEnd)
                )
            }
        }
    }

    if (showLinkDialog) {
        val currentSelectionText = when (noteFormat) {
            NoteFormat.DOCUMENT -> {
                val s = minOf(docTextFieldValue.selection.start, docTextFieldValue.selection.end).coerceIn(0, docTextFieldValue.text.length)
                val e = maxOf(docTextFieldValue.selection.start, docTextFieldValue.selection.end).coerceIn(s, docTextFieldValue.text.length)
                docTextFieldValue.text.substring(s, e)
            }
            else -> {
                val s = minOf(rawTextFieldValue.selection.start, rawTextFieldValue.selection.end).coerceIn(0, rawTextFieldValue.text.length)
                val e = maxOf(rawTextFieldValue.selection.start, rawTextFieldValue.selection.end).coerceIn(s, rawTextFieldValue.text.length)
                rawTextFieldValue.text.substring(s, e)
            }
        }
        InsertLinkDialog(
            initialLabel = currentSelectionText,
            onConfirm = { label, url ->
                showLinkDialog = false
                applyFormattingAction(FormatAction.LINK, linkLabel = label, linkUrl = url)
            },
            onDismiss = { showLinkDialog = false }
        )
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (isEditing) "メモを編集" else "新しいメモ",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isEditing) {
                        NoteFormatBadge(format = noteFormat)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { pinned = !pinned }) {
                        Icon(
                            imageVector = if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = "ピン留め切替",
                            tint = if (pinned) colors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isEditing && onDelete != null) {
                        IconButton(
                            onClick = {
                                onDelete(initialNote)
                                onDismiss()
                            },
                            modifier = Modifier.testTag("delete_note_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "メモを削除",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (!isEditing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "メモ形式",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NoteFormatSelectorBar(
                        selectedFormat = noteFormat,
                        onSelectFormat = { chosen ->
                            if (chosen != noteFormat) {
                                if (chosen == NoteFormat.DOCUMENT) {
                                    val plain = rawTextFieldValue.text
                                    richDocState = DocumentHtmlCodec.fromHtml(plain)
                                    docTextFieldValue = TextFieldValue(richDocState.text)
                                } else {
                                    rawTextFieldValue = TextFieldValue(richDocState.text)
                                }
                                noteFormat = chosen
                                showPreviewMode = false
                            }
                        }
                    )
                }
            }

            TextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タイトル") },
                singleLine = true,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_title_input")
            )

            if (noteFormat == NoteFormat.DOCUMENT || noteFormat == NoteFormat.MARKDOWN) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (noteFormat == NoteFormat.DOCUMENT) "書式付きドキュメント" else "Markdown (.md)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            onClick = { showPreviewMode = false },
                            shape = RectangleShape,
                            color = if (!showPreviewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.testTag("note_mode_edit")
                        ) {
                            Text(
                                text = "編集",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (!showPreviewMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        Surface(
                            onClick = { showPreviewMode = true },
                            shape = RectangleShape,
                            color = if (showPreviewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.testTag("note_mode_preview")
                        ) {
                            Text(
                                text = if (noteFormat == NoteFormat.DOCUMENT) "表示" else "プレビュー",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (showPreviewMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            if (!showPreviewMode) {
                NoteFormattingToolbar(
                    activeInlineStyles = if (noteFormat == NoteFormat.DOCUMENT) richDocState.activeInlineStyles else emptySet(),
                    activeBlockType = if (noteFormat == NoteFormat.DOCUMENT) richDocState.lineBlocks[activeLineIndex] else null,
                    onAction = { action -> applyFormattingAction(action) }
                )
            }

            when (noteFormat) {
                NoteFormat.DOCUMENT -> {
                    if (showPreviewMode) {
                        RichDocumentDisplayView(
                            docState = richDocState,
                            onToggleChecklistLine = { lineIdx ->
                                richDocState = NoteFormattingLogic.toggleDocumentChecklistLine(richDocState, lineIdx)
                            }
                        )
                    } else {
                        RichDocumentEditorBox(
                            value = docTextFieldValue,
                            docState = richDocState,
                            onValueChange = { nextVal ->
                                if (nextVal.text != richDocState.text) {
                                    richDocState = NoteFormattingLogic.applyDocumentTextEdit(richDocState, nextVal.text)
                                }
                                docTextFieldValue = nextVal
                            }
                        )
                    }
                }
                NoteFormat.MARKDOWN -> {
                    if (showPreviewMode) {
                        MarkdownPreviewView(
                            markdown = rawTextFieldValue.text,
                            onToggleChecklistLine = { lineIdx ->
                                val toggled = NoteFormattingLogic.toggleMarkdownChecklistLine(rawTextFieldValue.text, lineIdx)
                                rawTextFieldValue = rawTextFieldValue.copy(text = toggled)
                            }
                        )
                    } else {
                        TextField(
                            value = rawTextFieldValue,
                            onValueChange = { rawTextFieldValue = it },
                            label = { Text("Markdown原文（# 見出し / **太字** / - [ ] チェック 等）") },
                            minLines = 7,
                            maxLines = 14,
                            shape = RectangleShape,
                            colors = flatTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("note_content_input")
                        )
                    }
                }
                NoteFormat.LEGACY_TEXT, NoteFormat.PDF, NoteFormat.IMAGE -> {
                    TextField(
                        value = rawTextFieldValue,
                        onValueChange = { rawTextFieldValue = it },
                        label = { Text("本文（既存テキスト形式を維持して編集）") },
                        minLines = 6,
                        maxLines = 12,
                        shape = RectangleShape,
                        colors = flatTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("note_content_input")
                    )
                }
            }

            TextField(
                value = tagsInput,
                onValueChange = { tagsInput = it },
                label = { Text("タグ（カンマ区切り、最大10個）") },
                singleLine = true,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            // Sharp square paper tint picker (zero borders/circles)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("紙の色", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(
                    "IVORY" to colors.noteIvory,
                    "AMBER" to colors.noteAmber,
                    "TEAL" to colors.noteTeal,
                    "INDIGO" to colors.noteIndigo,
                    "CORAL" to colors.noteCoral
                ).forEach { (key, col) ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(col, RectangleShape)
                            .clickable { colorKey = key },
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (colorKey == key) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Googleドライブに保存・同期", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = when {
                            !gwsConnected -> "GWS未連携時はアプリ内（クラウド）のみに保存されます"
                            noteFormat == NoteFormat.DOCUMENT -> "Googleドキュメントとして同期します"
                            noteFormat == NoteFormat.MARKDOWN -> ".mdファイルとして同期します"
                            else -> "既存テキストファイルとして同期します"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = syncToGws, onCheckedChange = { syncToGws = it })
            }

            if (!isEditing && syncToGws && gwsConnected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RectangleShape)
                        .clickable { onChangeDestinationFolder() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("note_editor_destination_folder_card"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = "Drive保存先フォルダ",
                        tint = colors.noteAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Drive保存先フォルダ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = destinationFolder.pathDisplay,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "変更",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }

            if (isEditing) {
                LinkedItemsSection(
                    linkedItems = linkedItems,
                    onAddLinkClick = { onAddLinkClick(initialNote) },
                    onItemClick = { item ->
                        if (!item.isBroken) {
                            onDismiss()
                            onLinkedItemClick(item)
                        }
                    },
                    onUnlinkClick = onUnlinkClick
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "キャンセル",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val parsedTags = tagsInput.split(",", "、")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .distinct()
                                .take(10)
                            val finalContent = when (noteFormat) {
                                NoteFormat.DOCUMENT -> DocumentHtmlCodec.toHtml(richDocState)
                                NoteFormat.MARKDOWN, NoteFormat.LEGACY_TEXT, NoteFormat.PDF, NoteFormat.IMAGE -> rawTextFieldValue.text
                            }
                            val finalMime = when (noteFormat) {
                                NoteFormat.DOCUMENT -> NoteFormat.GOOGLE_DOC_MIME
                                NoteFormat.MARKDOWN -> NoteFormat.MARKDOWN_MIME
                                NoteFormat.LEGACY_TEXT, NoteFormat.PDF, NoteFormat.IMAGE -> initialNote.gwsMimeType ?: NoteFormat.PLAIN_TEXT_MIME
                            }
                            onSave(
                                initialNote.copy(
                                    title = title.trim(),
                                    content = finalContent,
                                    pinned = pinned,
                                    colorKey = colorKey,
                                    tags = parsedTags,
                                    gwsMimeType = finalMime
                                ),
                                syncToGws,
                                if (!isEditing && syncToGws && gwsConnected) destinationFolder.id else null
                            )
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank(),
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_note_button")
                ) {
                    Text("保存")
                }
            }
        }
    }
}
