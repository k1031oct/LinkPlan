package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.NoteFormat
import com.example.ui.components.NoteFormatBadge
import com.example.ui.theme.LocalLinkPlanColors

@Composable
internal fun NoteEditorHeaderRow(
    isEditing: Boolean,
    noteFormat: NoteFormat,
    isBodyLoaded: Boolean,
    pinned: Boolean,
    showDelete: Boolean,
    onExportToPdf: () -> Unit,
    onTogglePinned: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalLinkPlanColors.current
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
                IconButton(onClick = onExportToPdf) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = "PDFへ出力", tint = colors.noteAccent)
                }
            }
            IconButton(onClick = onTogglePinned) {
                Icon(
                    imageVector = if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = "ピン留め切替",
                    tint = if (pinned) colors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isEditing && showDelete) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_note_button")
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = "削除", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
