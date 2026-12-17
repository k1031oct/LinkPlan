package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DriveFolderTreeLogic
import com.example.model.ManagedFolderNode
import com.example.ui.theme.LocalLinkPlanColors
import java.util.Locale

private data class FolderTreeRowItem(
    val folderId: String,
    val name: String,
    val depth: Int
)

/**
 * LinkPlan-scoped folder picker selecting strictly within `drive.file`-managed folders
 * (`LinkPlan` root + subfolders created by LinkPlan). Arbitrary My Drive / Shared Drive browsing
 * is intentionally absent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveFolderPickerSheet(
    rootFolderId: String,
    currentSelectedFolderId: String,
    foldersById: Map<String, ManagedFolderNode>,
    onSelectFolder: (String) -> Unit,
    onDismiss: () -> Unit,
    rootName: String = DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lpColors = LocalLinkPlanColors.current

    val flattened = remember(rootFolderId, foldersById, rootName) {
        buildList {
            add(FolderTreeRowItem(rootFolderId, rootName, 0))
            fun appendChildren(parentId: String, depth: Int, visited: MutableSet<String>) {
                val children = foldersById.values
                    .filter { it.parentFolderId == parentId }
                    .sortedBy { it.name.lowercase(Locale.ROOT) }
                for (child in children) {
                    if (!visited.add(child.driveFolderId)) continue
                    add(FolderTreeRowItem(child.driveFolderId, child.name, depth))
                    appendChildren(child.driveFolderId, (depth + 1).coerceAtMost(8), visited)
                }
            }
            if (rootFolderId.isNotBlank()) {
                appendChildren(rootFolderId, 1, hashSetOf(rootFolderId))
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("LinkPlan フォルダを選択", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) { Text("閉じる") }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(flattened, key = { it.folderId }) { row ->
                    val selected = row.folderId == currentSelectedFolderId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .background(
                                if (selected) lpColors.noteContainer else MaterialTheme.colorScheme.surfaceContainer,
                                RectangleShape
                            )
                            .clickable { onSelectFolder(row.folderId) }
                            .padding(start = (12 + row.depth * 18).dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (selected) lpColors.noteAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = row.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = "選択中", modifier = Modifier.size(16.dp), tint = lpColors.noteAccent)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                shape = RectangleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) { Text("決定") }
        }
    }
}
