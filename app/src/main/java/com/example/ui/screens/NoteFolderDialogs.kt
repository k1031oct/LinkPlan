package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.example.model.DriveEntryKind
import com.example.model.DriveFolderTreeLogic
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.NoteItem

@Composable
fun CreateSubfolderDialog(
    parentFolderName: String,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        title = { Text("新しいフォルダを作成") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("作成先: $parentFolderName", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("フォルダ名") },
                    singleLine = true,
                    shape = RectangleShape,
                    colors = dialogFlatTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name); onDismiss() },
                enabled = name.trim().isNotEmpty(),
                shape = RectangleShape
            ) { Text("作成") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RectangleShape) { Text("キャンセル") }
        }
    )
}

@Composable
fun RenameEntryDialog(
    entry: NoteItem,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember(entry.id) { mutableStateOf(entry.title) }
    val isFolder = entry.isV2Folder
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        title = { Text(if (isFolder) "フォルダ名を変更" else "ファイル名を変更") },
        text = {
            TextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("新しい名前") },
                singleLine = true,
                shape = RectangleShape,
                colors = dialogFlatTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onRename(newName); onDismiss() },
                enabled = newName.trim().isNotEmpty(),
                shape = RectangleShape
            ) { Text("変更") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RectangleShape) { Text("キャンセル") }
        }
    )
}

@Composable
fun DeleteEntryConfirmDialog(
    entry: NoteItem,
    allNotes: List<NoteItem>,
    allLinks: List<EntityLink>,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val meta = entry.v2Meta
    val directRefCount = remember(entry.id, allLinks) {
        allLinks.count { it.connects(EntityType.NOTE, entry.id) }
    }
    val subtree = remember(entry.gwsFileId, meta?.kind, allNotes, allLinks) {
        val fid = entry.gwsFileId
        if (meta?.kind == DriveEntryKind.FOLDER && !fid.isNullOrBlank()) {
            DriveFolderTreeLogic.collectSubtree(fid, allNotes, allLinks)
        } else {
            null
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        title = {
            Text(
                when (meta?.kind) {
                    DriveEntryKind.IMPORTED_FILE -> "「${entry.title}」を一覧から外しますか？"
                    DriveEntryKind.FOLDER -> "フォルダ「${entry.title}」を削除しますか？"
                    else -> "「${entry.title}」を削除しますか？"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when (meta?.kind) {
                    DriveEntryKind.IMPORTED_FILE -> {
                        Text("「取り込んだ資料」から参照を外します。Googleドライブ上の元ファイル自体は削除・移動されません。")
                        if (directRefCount > 0) {
                            Text(
                                "注意: 予定・タスク・場所に${directRefCount}件の添付が残ります（リンク先では削除済み参照として表示され、解除できます）。",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    DriveEntryKind.FOLDER -> {
                        val subFolderCount = (subtree?.folderNotes?.size ?: 1) - 1
                        val subFileCount = subtree?.fileNotes?.size ?: 0
                        Text("このフォルダ（配下のサブフォルダ${subFolderCount.coerceAtLeast(0)}件・ファイル${subFileCount}件）をGoogleドライブのゴミ箱に移動します。")
                        val totalRefs = subtree?.attachedReferenceCount ?: 0
                        if (totalRefs > 0) {
                            Text(
                                "注意: 配下のファイルに合計${totalRefs}件の予定・タスク・場所への添付があります。削除後は壊れた参照として表示され、添付解除できるようになります。",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    else -> {
                        Text("このファイルをGoogleドライブのゴミ箱に移動します。")
                        if (directRefCount > 0) {
                            Text(
                                "注意: ${directRefCount}件の予定・タスク・場所に添付されています。削除後はリンク先で「ゴミ箱に移動済み」と表示され、添付解除できます。",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmDelete(); onDismiss() },
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(if (meta?.kind == DriveEntryKind.IMPORTED_FILE) "一覧から外す" else "削除する")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RectangleShape) { Text("キャンセル") }
        }
    )
}

@Composable
private fun dialogFlatTextFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent
)
