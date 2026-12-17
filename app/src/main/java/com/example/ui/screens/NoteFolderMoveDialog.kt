package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DriveFolderTreeLogic
import com.example.model.FolderMoveCheck
import com.example.model.ManagedFolderNode
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.FolderMoveDialogState
import java.util.Locale

@Composable
fun MoveEntryFolderDialog(
    state: FolderMoveDialogState,
    rootFolderId: String,
    foldersById: Map<String, ManagedFolderNode>,
    onSelectTargetParent: (String) -> Unit,
    onConfirmMove: () -> Unit,
    onDismiss: () -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    val targets = remember(rootFolderId, foldersById) {
        buildList {
            add(Triple(rootFolderId, DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME, 0))
            fun walk(parentId: String, depth: Int, visited: MutableSet<String>) {
                foldersById.values
                    .filter { it.parentFolderId == parentId }
                    .sortedBy { it.name.lowercase(Locale.ROOT) }
                    .forEach { child ->
                        if (visited.add(child.driveFolderId)) {
                            add(Triple(child.driveFolderId, child.name, depth))
                            walk(child.driveFolderId, (depth + 1).coerceAtMost(8), visited)
                        }
                    }
            }
            if (rootFolderId.isNotBlank()) walk(rootFolderId, 1, hashSetOf(rootFolderId))
        }
    }

    val selectedCheck = remember(state.targetNote, state.selectedParentId, rootFolderId, foldersById) {
        if (state.targetNote.isV2Folder) {
            DriveFolderTreeLogic.canMoveFolder(
                folderId = state.targetNote.gwsFileId.orEmpty(),
                targetParentId = state.selectedParentId,
                rootFolderId = rootFolderId,
                foldersById = foldersById
            )
        } else {
            DriveFolderTreeLogic.canMoveFile(state.targetNote, state.selectedParentId, rootFolderId, foldersById)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!state.isMoving) onDismiss() },
        shape = RectangleShape,
        title = { Text("「${state.targetNote.title}」の移動先") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(targets, key = { it.first }) { (fid, name, depth) ->
                        val check = if (state.targetNote.isV2Folder) {
                            DriveFolderTreeLogic.canMoveFolder(state.targetNote.gwsFileId.orEmpty(), fid, rootFolderId, foldersById)
                        } else {
                            DriveFolderTreeLogic.canMoveFile(state.targetNote, fid, rootFolderId, foldersById)
                        }
                        val allowed = check is FolderMoveCheck.Allowed
                        val selected = fid == state.selectedParentId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 42.dp)
                                .background(
                                    if (selected) lpColors.noteContainer else MaterialTheme.colorScheme.surfaceContainer,
                                    RectangleShape
                                )
                                .clickable(enabled = allowed && !state.isMoving) { onSelectTargetParent(fid) }
                                .padding(start = (10 + depth * 16).dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (allowed) lpColors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            )
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (allowed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected && allowed) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = lpColors.noteAccent)
                            }
                        }
                    }
                }
                if (selectedCheck is FolderMoveCheck.Rejected) {
                    Text(selectedCheck.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.errorMessage?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmMove,
                enabled = !state.isMoving && selectedCheck is FolderMoveCheck.Allowed,
                shape = RectangleShape
            ) { Text(if (state.isMoving) "移動中…" else "移動する") }
        },
        dismissButton = {
            TextButton(onClick = { if (!state.isMoving) onDismiss() }, shape = RectangleShape) { Text("キャンセル") }
        }
    )
}
