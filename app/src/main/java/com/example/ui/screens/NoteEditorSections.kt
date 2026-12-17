package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.gws.NoteBodyLoadState
import com.example.model.FormatAction
import com.example.model.LinkedItemSummary
import com.example.model.NoteFormat
import com.example.model.NoteFormattingLogic
import com.example.model.NoteItem
import com.example.model.RichDocState
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.MarkdownPreviewView
import com.example.ui.components.NoteFormattingToolbar
import com.example.ui.components.RichDocumentDisplayView
import com.example.ui.components.RichDocumentEditorBox
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors

@Composable
internal fun NoteEditorBodySection(
    initialNote: NoteItem,
    noteFormat: NoteFormat,
    richDocState: RichDocState,
    docTextFieldValue: TextFieldValue,
    rawTextFieldValue: TextFieldValue,
    activeLineIndex: Int,
    showPreviewMode: Boolean,
    isLoadingBody: Boolean,
    lockedFailure: NoteBodyLoadState.FailedLocked?,
    onTogglePreviewMode: (Boolean) -> Unit,
    onApplyFormatting: (FormatAction) -> Unit,
    onRichDocChange: (RichDocState, TextFieldValue) -> Unit,
    onRawTextChange: (TextFieldValue) -> Unit,
    onRetryLoadBody: (NoteItem) -> Unit
) {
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
                                onClick = { onTogglePreviewMode(isPrev) },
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
                    onAction = onApplyFormatting
                )
            }

            when (noteFormat) {
                NoteFormat.DOCUMENT -> if (showPreviewMode) {
                    RichDocumentDisplayView(
                        docState = richDocState,
                        onToggleChecklistLine = { idx ->
                            onRichDocChange(
                                NoteFormattingLogic.toggleDocumentChecklistLine(richDocState, idx),
                                docTextFieldValue
                            )
                        }
                    )
                } else {
                    RichDocumentEditorBox(
                        value = docTextFieldValue,
                        docState = richDocState,
                        onValueChange = { nextVal ->
                            val nextDoc = if (nextVal.text != richDocState.text) {
                                NoteFormattingLogic.applyDocumentTextEdit(richDocState, nextVal.text)
                            } else {
                                richDocState
                            }
                            onRichDocChange(nextDoc, nextVal)
                        }
                    )
                }
                else -> if (showPreviewMode && noteFormat == NoteFormat.MARKDOWN) {
                    MarkdownPreviewView(
                        markdown = rawTextFieldValue.text,
                        onToggleChecklistLine = { idx ->
                            onRawTextChange(
                                rawTextFieldValue.copy(
                                    text = NoteFormattingLogic.toggleMarkdownChecklistLine(rawTextFieldValue.text, idx)
                                )
                            )
                        }
                    )
                } else {
                    TextField(
                        value = rawTextFieldValue,
                        onValueChange = onRawTextChange,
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
}

@Composable
internal fun NoteEditorFooterSection(
    isEditing: Boolean,
    initialNote: NoteItem,
    title: String,
    tagsInput: String,
    colorKey: String,
    destinationFolderPath: String,
    rootFolderId: String,
    gwsConnected: Boolean,
    isBodyLoaded: Boolean,
    isLoadingBody: Boolean,
    linkedItems: List<LinkedItemSummary>,
    onTagsChange: (String) -> Unit,
    onColorKeyChange: (String) -> Unit,
    onOpenFolderPicker: () -> Unit,
    onAddLinkClick: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onDismiss: () -> Unit,
    onSaveClick: () -> Unit
) {
    val colors = LocalLinkPlanColors.current

    TextField(
        value = tagsInput,
        onValueChange = onTagsChange,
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
                modifier = Modifier.size(30.dp).background(col, RectangleShape).clickable { onColorKeyChange(key) },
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
                .clickable(enabled = rootFolderId.isNotBlank()) { onOpenFolderPicker() }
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
            onClick = onSaveClick,
            enabled = gwsConnected && title.isNotBlank() && isBodyLoaded && !isLoadingBody,
            shape = RectangleShape,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            modifier = Modifier.weight(1f).height(48.dp).testTag("save_note_button")
        ) { Text("Driveへ保存") }
    }
}
