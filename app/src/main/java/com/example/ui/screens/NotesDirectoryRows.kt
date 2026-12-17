package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveMetaCodec
import com.example.model.LinkedItemSummary
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.NoteFormatBadge
import com.example.ui.theme.LocalLinkPlanColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ManagedFolderRow(
    folderNote: NoteItem,
    childCount: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
            .testTag("drive_folder_row_${folderNote.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Folder,
            contentDescription = "フォルダ",
            tint = lpColors.noteAccent,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = folderNote.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (childCount > 0) "${childCount}項目" else "空のフォルダ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.Filled.MoreVert, contentDescription = "フォルダ操作", modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(text = { Text("名前を変更") }, onClick = { menuExpanded = false; onRename() })
                DropdownMenuItem(text = { Text("別のフォルダへ移動") }, onClick = { menuExpanded = false; onMove() })
                DropdownMenuItem(
                    text = { Text("削除", color = MaterialTheme.colorScheme.error) },
                    onClick = { menuExpanded = false; onDelete() }
                )
            }
        }
    }
}

@Composable
fun DriveWorkspaceFileRow(
    note: NoteItem,
    locationLabel: String?,
    linkedItems: List<LinkedItemSummary>,
    gwsAuthHeader: String?,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onExportPdf: (() -> Unit)?,
    onOpenInDrive: (() -> Unit)?,
    onDeleteOrRemoveRef: () -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    val context = LocalContext.current
    val v2 = note.v2Meta
    val format = note.noteFormat
    val isImported = v2?.kind == DriveEntryKind.IMPORTED_FILE
    val accessLabel = v2?.let { DriveMetaCodec.accessStateLabel(it.accessState) }
    var menuExpanded by remember { mutableStateOf(false) }

    val cardBg = when (note.colorKey) {
        "AMBER" -> lpColors.noteAmber
        "TEAL" -> lpColors.noteTeal
        "INDIGO" -> lpColors.noteIndigo
        "CORAL" -> lpColors.noteCoral
        else -> lpColors.noteIvory
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardBg, RectangleShape)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
            .testTag("drive_file_row_${note.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, RectangleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when (format) {
                        NoteFormat.PDF -> Icons.Filled.PictureAsPdf
                        NoteFormat.IMAGE -> Icons.Filled.Image
                        NoteFormat.DOCUMENT, NoteFormat.MARKDOWN, NoteFormat.LEGACY_TEXT -> Icons.Filled.Description
                        NoteFormat.FILE -> Icons.Filled.InsertDriveFile
                    },
                    contentDescription = format.displayLabel,
                    tint = if (format == NoteFormat.PDF) MaterialTheme.colorScheme.error else lpColors.noteAccent,
                    modifier = Modifier.size(20.dp)
                )
                val thumb = v2?.thumbnailLink
                if (format == NoteFormat.IMAGE && !thumb.isNullOrBlank()) {
                    val req = remember(thumb, gwsAuthHeader) {
                        ImageRequest.Builder(context)
                            .data(thumb)
                            .apply { if (!gwsAuthHeader.isNullOrBlank()) addHeader("Authorization", gwsAuthHeader) }
                            .crossfade(true)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = note.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = note.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    NoteFormatBadge(format = format)
                }
                val dateStr = v2?.modifiedEpochMillis?.takeIf { it > 0L }?.let { ms ->
                    remember(ms) { SimpleDateFormat("M/d HH:mm", Locale.JAPAN).format(Date(ms)) }
                }
                val sizeStr = DriveDomainLogic.formatFileSize(v2?.fileSizeBytes)
                val metaLine = listOfNotNull(locationLabel, sizeStr, dateStr).joinToString("・")
                if (metaLine.isNotBlank()) {
                    Text(
                        text = metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(onClick = onTogglePin, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (note.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = "ピン留め",
                    tint = if (note.pinned) lpColors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "操作", modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    if (!isImported) {
                        DropdownMenuItem(text = { Text("名前を変更") }, onClick = { menuExpanded = false; onRename() })
                        DropdownMenuItem(text = { Text("移動") }, onClick = { menuExpanded = false; onMove() })
                    }
                    if (onExportPdf != null) {
                        DropdownMenuItem(text = { Text("PDFとして出力") }, onClick = { menuExpanded = false; onExportPdf() })
                    }
                    if (onOpenInDrive != null) {
                        DropdownMenuItem(text = { Text("Driveで開く") }, onClick = { menuExpanded = false; onOpenInDrive() })
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isImported) "一覧から外す" else "削除",
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = { menuExpanded = false; onDeleteOrRemoveRef() }
                    )
                }
            }
        }

        if (accessLabel != null) {
            Text(
                text = accessLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (linkedItems.isNotEmpty()) {
            LinkedItemsChipStrip(
                linkedItems = linkedItems,
                onItemClick = onLinkedItemClick,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
    }
}
