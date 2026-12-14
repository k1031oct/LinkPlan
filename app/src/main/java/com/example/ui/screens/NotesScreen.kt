package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.NoteItem
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.SyncSourcePill
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import com.google.firebase.Timestamp
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesScreen(
    snapshot: WorkspaceSnapshot,
    onEditNote: (NoteItem) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    var searchQuery by remember { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("M/d HH:mm", Locale.JAPAN) }

    val filteredNotes = remember(snapshot.notes, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) snapshot.notes
        else snapshot.notes.filter { note ->
            note.title.lowercase().contains(q) ||
                note.content.lowercase().contains(q) ||
                note.tags.any { it.lowercase().contains(q) }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("メモ・Googleドライブ文書を検索…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "メモ検索") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("notes_search_input")
            )
        }

        if (filteredNotes.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.Description,
                    accentColor = colors.noteAccent,
                    title = if (searchQuery.isBlank()) "メモがありません" else "一致するメモがありません",
                    subtitle = "新しいメモを作成するか、Googleドライブから既存ドキュメントを読み込んでタスクや予定に紐づけましょう。"
                )
            }
        } else {
            items(filteredNotes, key = { it.id }) { note ->
                val linked = remember(snapshot, note.id) {
                    snapshot.linkedItemsFor(EntityType.NOTE, note.id)
                }
                val tint = noteCardTint(note.colorKey)
                val updatedDate = (note.updatedAt ?: note.createdAt ?: Timestamp.now()).toDate()

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = tint,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onEditNote(note) }
                        .testTag("note_card_${note.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = note.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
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

                        if (note.content.isNotBlank()) {
                            Text(
                                text = note.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                        }

                        if (note.tags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                note.tags.forEach { tag ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    ) {
                                        Text(
                                            text = "#$tag",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SyncSourcePill(
                                syncedWithGws = note.isSyncedWithGws,
                                label = if (note.isSyncedWithGws) "Googleドライブ" else "クラウド保存"
                            )
                            Text(
                                text = dateFmt.format(updatedDate),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (linked.isNotEmpty()) {
                            Box(modifier = Modifier.padding(end = 8.dp)) {
                                LinkedItemsChipStrip(
                                    linkedItems = linked,
                                    onItemClick = onLinkedItemClick
                                )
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
    onSave: (NoteItem, Boolean) -> Unit,
    onDelete: ((NoteItem) -> Unit)?,
    onAddLinkClick: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isEditing = initialNote.id.isNotBlank()

    var title by remember(initialNote) { mutableStateOf(initialNote.title) }
    var content by remember(initialNote) { mutableStateOf(initialNote.content) }
    var pinned by remember(initialNote) { mutableStateOf(initialNote.pinned) }
    var colorKey by remember(initialNote) { mutableStateOf(initialNote.colorKey) }
    var tagsInput by remember(initialNote) { mutableStateOf(initialNote.tags.joinToString(", ")) }
    var syncToGws by remember(initialNote, gwsConnected) {
        mutableStateOf(gwsConnected || initialNote.isSyncedWithGws)
    }

    val linkedItems = remember(snapshot, initialNote.id) {
        if (isEditing) snapshot.linkedItemsFor(EntityType.NOTE, initialNote.id) else emptyList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEditing) "メモを編集" else "新しいメモ",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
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

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タイトル") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_title_input")
            )

            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("本文（議事録・アイデア・チェック項目など）") },
                minLines = 6,
                maxLines = 12,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_content_input")
            )

            OutlinedTextField(
                value = tagsInput,
                onValueChange = { tagsInput = it },
                label = { Text("タグ（カンマ区切り、最大10個）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Paper tint picker
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("紙の色:", style = MaterialTheme.typography.labelLarge)
                listOf(
                    "IVORY" to colors.noteIvory,
                    "AMBER" to colors.noteAmber,
                    "TEAL" to colors.noteTeal,
                    "INDIGO" to colors.noteIndigo,
                    "CORAL" to colors.noteCoral
                ).forEach { (key, col) ->
                    Surface(
                        onClick = { colorKey = key },
                        shape = CircleShape,
                        color = col,
                        border = BorderStroke(
                            width = if (colorKey == key) 2.5.dp else 1.dp,
                            color = if (colorKey == key) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.size(30.dp)
                    ) {}
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Googleドライブに保存・同期", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (gwsConnected) "保存時にGoogleドライブへテキストファイルとして反映されます" else "GWS未連携時はクラウドのみに保存されます",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = syncToGws, onCheckedChange = { syncToGws = it })
            }

            if (isEditing) {
                LinkedItemsSection(
                    linkedItems = linkedItems,
                    onAddLinkClick = { onAddLinkClick(initialNote) },
                    onItemClick = { item ->
                        onDismiss()
                        onLinkedItemClick(item)
                    },
                    onUnlinkClick = onUnlinkClick
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("キャンセル")
                }
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val parsedTags = tagsInput.split(",", "、")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .distinct()
                                .take(10)
                            onSave(
                                initialNote.copy(
                                    title = title.trim(),
                                    content = content,
                                    pinned = pinned,
                                    colorKey = colorKey,
                                    tags = parsedTags
                                ),
                                syncToGws
                            )
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank(),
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
