package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.NoteBodyLoadState
import com.example.model.DocumentHtmlCodec
import com.example.model.FormatAction
import com.example.model.LinkedItemSummary
import com.example.model.ManagedFolderNode
import com.example.model.NoteFormat
import com.example.model.NoteFormattingLogic
import com.example.model.NoteItem
import com.example.model.EntityType
import com.example.ui.components.DriveFolderPickerSheet
import com.example.ui.components.InsertLinkDialog
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.MarkdownPreviewView
import com.example.ui.components.NoteFormatBadge
import com.example.ui.components.NoteFormatSelectorBar
import com.example.ui.components.NoteFormattingToolbar
import com.example.ui.components.RichDocumentDisplayView
import com.example.ui.components.RichDocumentEditorBox
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorSheet(
    initialNote: NoteItem,
    bodyLoadState: NoteBodyLoadState,
    snapshot: WorkspaceSnapshot,
    gwsConnected: Boolean,
    destinationFolderId: String,
    destinationFolderPath: String,
    rootFolderId: String,
    foldersById: Map<String, ManagedFolderNode>,
    onSelectDestinationFolder: (String) -> Unit,
    onRetryLoadBody: (NoteItem) -> Unit,
    onExportToPdf: (NoteItem) -> Unit,
    onSave: (draft: NoteItem, bodyText: String, targetFolderId: String, format: NoteFormat) -> Unit,
    onDelete: ((NoteItem) -> Unit)? = null,
    onAddLinkClick: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isEditing = initialNote.id.isNotBlank() || !initialNote.gwsFileId.isNullOrBlank()

    var noteFormat by remember(initialNote.id, initialNote.gwsMimeType) {
        mutableStateOf(
            if (isEditing || initialNote.gwsMimeType != null) initialNote.noteFormat else NoteFormat.DOCUMENT
        )
    }
    var title by remember(initialNote.id) { mutableStateOf(initialNote.title) }
    var pinned by remember(initialNote.id) { mutableStateOf(initialNote.pinned) }
    var colorKey by remember(initialNote.id) { mutableStateOf(initialNote.colorKey) }
    var tagsInput by remember(initialNote.id) { mutableStateOf(initialNote.tags.joinToString(", ")) }

    var richDocState by remember(initialNote.id) { mutableStateOf(com.example.model.RichDocState()) }
    var docTextFieldValue by remember(initialNote.id) { mutableStateOf(TextFieldValue("")) }
    var rawTextFieldValue by remember(initialNote.id) { mutableStateOf(TextFieldValue("")) }
    var showPreviewMode by remember(initialNote.id) { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }

    // Populate editor strictly from live Drive body load result (zero body comes from Firestore)
    LaunchedEffect(initialNote.id, bodyLoadState) {
        if (bodyLoadState is NoteBodyLoadState.Loaded &&
            bodyLoadState.noteId == initialNote.id
        ) {
            if (noteFormat == NoteFormat.DOCUMENT) {
                val parsed = DocumentHtmlCodec.fromDriveHtml(bodyLoadState.body)
                richDocState = parsed
                docTextFieldValue = TextFieldValue(parsed.text)
            } else {
                rawTextFieldValue = TextFieldValue(bodyLoadState.body)
            }
        }
    }

    val linkedItems = remember(snapshot, initialNote.id) {
        if (initialNote.id.isNotBlank()) snapshot.linkedItemsFor(EntityType.NOTE, initialNote.id) else emptyList()
    }
    val activeLineIndex = remember(docTextFieldValue.selection, docTextFieldValue.text) {
        val pos = docTextFieldValue.selection.start.coerceIn(0, docTextFieldValue.text.length)
        docTextFieldValue.text.substring(0, pos).count { it == '\n' }
    }
    val isBodyLoaded = DriveNoteBodyManager.canSaveBody(bodyLoadState, !isEditing)
    val isLoadingBody = isEditing && bodyLoadState is NoteBodyLoadState.Loading
    val lockedFailure = if (isEditing) bodyLoadState as? NoteBodyLoadState.FailedLocked else null

    fun applyFormattingAction(action: FormatAction, linkLabel: String? = null, linkUrl: String? = null) {
        if (action == FormatAction.LINK && linkUrl == null) {
            showLinkDialog = true
            return
        }
        if (noteFormat == NoteFormat.DOCUMENT) {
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
            docTextFieldValue = TextFieldValue(nextDoc.text, TextRange(nextRange.first, nextRange.second))
        } else {
            val sel = rawTextFieldValue.selection
            val res = NoteFormattingLogic.applyMarkdownFormat(
                text = rawTextFieldValue.text,
                selectionStart = minOf(sel.start, sel.end),
                selectionEnd = maxOf(sel.start, sel.end),
                action = action,
                linkUrl = linkUrl,
                linkLabel = linkLabel
            )
            rawTextFieldValue = TextFieldValue(res.text, TextRange(res.selectionStart, res.selectionEnd))
        }
    }

    if (showLinkDialog) {
        val currentSelectionText = if (noteFormat == NoteFormat.DOCUMENT) {
            val s = minOf(docTextFieldValue.selection.start, docTextFieldValue.selection.end).coerceIn(0, docTextFieldValue.text.length)
            val e = maxOf(docTextFieldValue.selection.start, docTextFieldValue.selection.end).coerceIn(s, docTextFieldValue.text.length)
            docTextFieldValue.text.substring(s, e)
        } else {
            val s = minOf(rawTextFieldValue.selection.start, rawTextFieldValue.selection.end).coerceIn(0, rawTextFieldValue.text.length)
            val e = maxOf(rawTextFieldValue.selection.start, rawTextFieldValue.selection.end).coerceIn(s, rawTextFieldValue.text.length)
            rawTextFieldValue.text.substring(s, e)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isEditing) "資料を編集" else "新しいメモを作成",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    NoteFormatBadge(format = noteFormat)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isEditing && isBodyLoaded) {
                        IconButton(onClick = { onDismiss(); onExportToPdf(initialNote) }) {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = "PDFへ出力", tint = colors.noteAccent)
                        }
                    }
                    IconButton(onClick = { pinned = !pinned }) {
                        Icon(
                            imageVector = if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = "ピン留め切替",
                            tint = if (pinned) colors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isEditing && onDelete != null) {
                        IconButton(
                            onClick = { onDelete(initialNote); onDismiss() },
                            modifier = Modifier.testTag("delete_note_button")
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "削除", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (!isEditing) {
                NoteFormatSelectorBar(
                    selectedFormat = noteFormat,
                    onSelectFormat = { chosen ->
                        if (chosen != noteFormat) {
                            if (chosen == NoteFormat.DOCUMENT) {
                                richDocState = DocumentHtmlCodec.fromHtml(rawTextFieldValue.text)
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

            TextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タイトル") },
                singleLine = true,
                enabled = !isLoadingBody && lockedFailure == null,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("note_title_input")
            )

            when {
                isLoadingBody -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Driveから最新の本文を読み込み中…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                lockedFailure != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer, RectangleShape)
                            .padding(14.dp)
                            .testTag("note_body_locked_banner"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = lockedFailure.reason,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = { onRetryLoadBody(initialNote) },
                            shape = RectangleShape,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) { Text("再読み込み") }
                    }
                }
                else -> {
                    if (noteFormat == NoteFormat.DOCUMENT || noteFormat == NoteFormat.MARKDOWN) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (noteFormat == NoteFormat.DOCUMENT) "Googleドキュメント" else "Markdown (.md)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(false to "編集", true to "プレビュー").forEach { (isPrev, label) ->
                                    Surface(
                                        onClick = { showPreviewMode = isPrev },
                                        shape = RectangleShape,
                                        color = if (showPreviewMode == isPrev) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (showPreviewMode == isPrev) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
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
                        NoteFormat.DOCUMENT -> if (showPreviewMode) {
                            RichDocumentDisplayView(
                                docState = richDocState,
                                onToggleChecklistLine = { idx ->
                                    richDocState = NoteFormattingLogic.toggleDocumentChecklistLine(richDocState, idx)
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
                        else -> if (showPreviewMode && noteFormat == NoteFormat.MARKDOWN) {
                            MarkdownPreviewView(
                                markdown = rawTextFieldValue.text,
                                onToggleChecklistLine = { idx ->
                                    rawTextFieldValue = rawTextFieldValue.copy(
                                        text = NoteFormattingLogic.toggleMarkdownChecklistLine(rawTextFieldValue.text, idx)
                                    )
                                }
                            )
                        } else {
                            TextField(
                                value = rawTextFieldValue,
                                onValueChange = { rawTextFieldValue = it },
                                label = { Text("本文") },
                                minLines = 6,
                                maxLines = 14,
                                shape = RectangleShape,
                                colors = flatTextFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("note_content_input")
                            )
                        }
                    }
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("紙の色", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf("IVORY" to colors.noteIvory, "AMBER" to colors.noteAmber, "TEAL" to colors.noteTeal, "INDIGO" to colors.noteIndigo, "CORAL" to colors.noteCoral).forEach { (key, col) ->
                    Box(
                        modifier = Modifier.size(30.dp).background(col, RectangleShape).clickable { colorKey = key },
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (colorKey == key) {
                            Box(modifier = Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.primary))
                        }
                    }
                }
            }

            if (!isEditing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
                        .clickable(enabled = rootFolderId.isNotBlank()) { showFolderPicker = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.Folder, contentDescription = null, tint = colors.noteAccent, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("保存先フォルダ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(destinationFolderPath, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (rootFolderId.isNotBlank()) {
                        Text("変更", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            if (!gwsConnected) {
                Text(
                    "本文はGoogleドライブへ直接保存されます。保存するにはGoogle連携を行ってください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (initialNote.id.isNotBlank()) {
                LinkedItemsSection(
                    linkedItems = linkedItems,
                    onAddLinkClick = { onAddLinkClick(initialNote) },
                    onItemClick = { item -> if (!item.isBroken) { onDismiss(); onLinkedItemClick(item) } },
                    onUnlinkClick = onUnlinkClick
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) { Text("キャンセル", style = MaterialTheme.typography.labelLarge) }
                }
                Button(
                    onClick = {
                        val parsedTags = tagsInput.split(",", "、").map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(10)
                        val bodyText = if (noteFormat == NoteFormat.DOCUMENT) DocumentHtmlCodec.toHtml(richDocState) else rawTextFieldValue.text
                        val targetMime = if (noteFormat == NoteFormat.DOCUMENT) NoteFormat.GOOGLE_DOC_MIME else NoteFormat.MARKDOWN_MIME
                        onSave(
                            initialNote.copy(title = title.trim(), pinned = pinned, colorKey = colorKey, tags = parsedTags, gwsMimeType = targetMime),
                            bodyText,
                            destinationFolderId,
                            noteFormat
                        )
                        onDismiss()
                    },
                    enabled = gwsConnected && title.isNotBlank() && isBodyLoaded && !isLoadingBody,
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("save_note_button")
                ) { Text("Driveへ保存") }
            }
        }
    }

    if (showFolderPicker && rootFolderId.isNotBlank()) {
        DriveFolderPickerSheet(
            rootFolderId = rootFolderId,
            currentSelectedFolderId = destinationFolderId.ifBlank { rootFolderId },
            foldersById = foldersById,
            onSelectFolder = { chosenId -> onSelectDestinationFolder(chosenId); showFolderPicker = false },
            onDismiss = { showFolderPicker = false }
        )
    }
}
