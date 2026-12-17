package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.NoteBodyLoadState
import com.example.model.DocumentHtmlCodec
import com.example.model.EntityType
import com.example.model.FormatAction
import com.example.model.LinkedItemSummary
import com.example.model.ManagedFolderNode
import com.example.model.NoteFormat
import com.example.model.NoteFormattingLogic
import com.example.model.NoteItem
import com.example.model.RichDocState
import com.example.ui.components.DriveFolderPickerSheet
import com.example.ui.components.InsertLinkDialog
import com.example.ui.components.NoteFormatBadge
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

    var richDocState by remember(initialNote.id) { mutableStateOf(RichDocState()) }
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
                com.example.ui.components.NoteFormatSelectorBar(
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

            NoteEditorBodySection(
                initialNote = initialNote,
                noteFormat = noteFormat,
                richDocState = richDocState,
                docTextFieldValue = docTextFieldValue,
                rawTextFieldValue = rawTextFieldValue,
                activeLineIndex = activeLineIndex,
                showPreviewMode = showPreviewMode,
                isLoadingBody = isLoadingBody,
                lockedFailure = lockedFailure,
                onTogglePreviewMode = { showPreviewMode = it },
                onApplyFormatting = { action -> applyFormattingAction(action) },
                onRichDocChange = { nextDoc, nextVal ->
                    richDocState = nextDoc
                    docTextFieldValue = nextVal
                },
                onRawTextChange = { rawTextFieldValue = it },
                onRetryLoadBody = onRetryLoadBody
            )

            NoteEditorFooterSection(
                isEditing = isEditing,
                initialNote = initialNote,
                title = title,
                tagsInput = tagsInput,
                colorKey = colorKey,
                destinationFolderPath = destinationFolderPath,
                rootFolderId = rootFolderId,
                gwsConnected = gwsConnected,
                isBodyLoaded = isBodyLoaded,
                isLoadingBody = isLoadingBody,
                linkedItems = linkedItems,
                onTagsChange = { tagsInput = it },
                onColorKeyChange = { colorKey = it },
                onOpenFolderPicker = { showFolderPicker = true },
                onAddLinkClick = onAddLinkClick,
                onLinkedItemClick = onLinkedItemClick,
                onUnlinkClick = onUnlinkClick,
                onDismiss = onDismiss,
                onSaveClick = {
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
                }
            )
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
