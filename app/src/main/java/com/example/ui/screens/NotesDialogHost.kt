package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DriveBreadcrumbSegment
import com.example.model.DriveFolderTreeLogic
import com.example.model.EntityLink
import com.example.model.ManagedFolderNode
import com.example.model.NoteItem
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.FolderMoveDialogState

@Composable
internal fun DriveFolderBreadcrumbBar(
    breadcrumbs: List<DriveBreadcrumbSegment>,
    onOpenFolder: (String) -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        breadcrumbs.forEachIndexed { idx, seg ->
            val isLast = idx == breadcrumbs.lastIndex
            Text(
                text = seg.name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                color = if (isLast) MaterialTheme.colorScheme.onSurface else lpColors.noteAccent,
                modifier = Modifier
                    .clickable(enabled = !isLast) { onOpenFolder(seg.folderId) }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            )
            if (!isLast) {
                Text("/", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun NotesWorkspaceDialogHost(
    showCreateFolderDialog: Boolean,
    activeFolderId: String,
    rootId: String,
    foldersById: Map<String, ManagedFolderNode>,
    siblingFolderNames: Collection<String>,
    renameTarget: NoteItem?,
    deleteTarget: NoteItem?,
    moveDialogState: FolderMoveDialogState?,
    allNotes: List<NoteItem>,
    allLinks: List<EntityLink>,
    onCreateSubfolder: (parentId: String, name: String, siblingNames: Collection<String>) -> Unit,
    onDismissCreateFolder: () -> Unit,
    onRenameEntry: (NoteItem, String, Collection<String>) -> Unit,
    onDismissRename: () -> Unit,
    onDeleteEntry: (NoteItem) -> Unit,
    onDismissDelete: () -> Unit,
    onSelectMoveTargetParent: (String) -> Unit,
    onConfirmMove: () -> Unit,
    onDismissMoveDialog: () -> Unit
) {
    if (showCreateFolderDialog && activeFolderId.isNotBlank()) {
        CreateSubfolderDialog(
            parentFolderName = DriveFolderTreeLogic.formatFolderPath(rootId, folderId = activeFolderId, foldersById = foldersById),
            onCreate = { name -> onCreateSubfolder(activeFolderId, name, siblingFolderNames) },
            onDismiss = onDismissCreateFolder
        )
    }
    renameTarget?.let { target ->
        RenameEntryDialog(
            entry = target,
            onRename = { next -> onRenameEntry(target, next, siblingFolderNames) },
            onDismiss = onDismissRename
        )
    }
    deleteTarget?.let { target ->
        DeleteEntryConfirmDialog(
            entry = target,
            allNotes = allNotes,
            allLinks = allLinks,
            onConfirmDelete = { onDeleteEntry(target) },
            onDismiss = onDismissDelete
        )
    }
    moveDialogState?.let { mvState ->
        MoveEntryFolderDialog(
            state = mvState,
            rootFolderId = rootId,
            foldersById = foldersById,
            onSelectTargetParent = onSelectMoveTargetParent,
            onConfirmMove = onConfirmMove,
            onDismiss = onDismissMoveDialog
        )
    }
}
