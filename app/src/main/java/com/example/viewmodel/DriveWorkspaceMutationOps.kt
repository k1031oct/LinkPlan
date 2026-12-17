package com.example.viewmodel

import com.example.data.gws.DriveRemoteMapper
import com.example.model.DriveEntryKind
import com.example.model.EntityLink
import com.example.model.NoteItem
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Folder/entry creation, rename, move dialog, and trash/unlink mutations
 * delegated from [DriveWorkspaceController].
 */
internal object DriveWorkspaceMutationOps {

    fun createSubfolder(
        controller: DriveWorkspaceController,
        parentId: String,
        rawName: String,
        siblingFolderNames: Collection<String>,
        onDone: (NoteItem) -> Unit
    ) {
        val token = controller.getAccessToken() ?: run {
            controller.onMessage("Googleアカウントと連携してください。")
            return
        }
        controller.scope.launch {
            controller.driveRepository.createSubfolder(
                controller.currentUserId,
                token,
                parentId,
                rawName,
                siblingFolderNames
            ).fold(
                onSuccess = { folder ->
                    controller.onMessage("フォルダ「${folder.title}」を作成しました")
                    onDone(folder)
                },
                onFailure = { err ->
                    controller.onMessage(DriveRemoteMapper.friendlyDriveError(err, "フォルダの作成に失敗しました。"))
                }
            )
        }
    }

    fun renameEntry(
        controller: DriveWorkspaceController,
        note: NoteItem,
        newName: String,
        siblingFolderNames: Collection<String>
    ) {
        val token = controller.getAccessToken() ?: run {
            controller.onMessage("Googleアカウントと連携してください。")
            return
        }
        controller.scope.launch {
            controller.driveRepository.renameEntry(
                controller.currentUserId,
                token,
                note,
                newName,
                siblingFolderNames
            ).fold(
                onSuccess = { updated ->
                    controller.onMessage("「${updated.title}」に名前を変更しました")
                },
                onFailure = { err ->
                    controller.onMessage(DriveRemoteMapper.friendlyDriveError(err, "名前の変更に失敗しました。"))
                }
            )
        }
    }

    fun openMoveDialog(controller: DriveWorkspaceController, note: NoteItem) {
        val st = controller._workspaceState.value
        val defaultParent = note.v2Meta?.parentFolderId ?: st.activeFolderId.ifBlank { st.effectiveRootFolderId }
        controller._moveDialogState.value = FolderMoveDialogState(targetNote = note, selectedParentId = defaultParent)
    }

    fun confirmMove(controller: DriveWorkspaceController, allNotes: List<NoteItem>) {
        val dlg = controller._moveDialogState.value ?: return
        val token = controller.getAccessToken() ?: run {
            controller._moveDialogState.update { it?.copy(errorMessage = "Googleアカウントと連携してください。") }
            return
        }
        val rootId = controller._workspaceState.value.effectiveRootFolderId
        controller._moveDialogState.update { it?.copy(isMoving = true, errorMessage = null) }
        controller.scope.launch {
            controller.driveRepository.moveEntry(
                controller.currentUserId,
                token,
                dlg.targetNote,
                dlg.selectedParentId,
                rootId,
                allNotes
            ).fold(
                onSuccess = {
                    controller._moveDialogState.value = null
                    controller.onMessage("「${dlg.targetNote.title}」を移動しました")
                },
                onFailure = { err ->
                    controller._moveDialogState.update {
                        it?.copy(
                            isMoving = false,
                            errorMessage = DriveRemoteMapper.friendlyDriveError(err, "移動に失敗しました。")
                        )
                    }
                }
            )
        }
    }

    fun deleteEntry(
        controller: DriveWorkspaceController,
        note: NoteItem,
        allNotes: List<NoteItem>,
        allLinks: List<EntityLink>
    ) {
        val token = controller.getAccessToken()
        controller.scope.launch {
            controller.driveRepository.trashEntry(
                controller.currentUserId,
                token,
                note,
                allNotes,
                allLinks
            ).fold(
                onSuccess = {
                    val msg = if (note.v2Meta?.kind == DriveEntryKind.IMPORTED_FILE) {
                        "「${note.title}」をリンク一覧から外しました（Drive上の元ファイルは削除されません）"
                    } else {
                        "「${note.title}」を削除しました"
                    }
                    controller.onMessage(msg)
                },
                onFailure = { err ->
                    controller.onMessage(DriveRemoteMapper.friendlyDriveError(err, "削除に失敗しました。"))
                }
            )
        }
    }
}
