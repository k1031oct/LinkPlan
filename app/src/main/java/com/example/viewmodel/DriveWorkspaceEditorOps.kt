package com.example.viewmodel

import android.content.Context
import com.example.data.gws.DriveFileAccessException
import com.example.data.gws.DriveMediaCache
import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.NoteBodyLoadState
import com.example.data.gws.isHttpUnauthorized401
import com.example.model.DriveAccessState
import com.example.model.DriveCreationBoardReducer
import com.example.model.DriveCreationBoardState
import com.example.model.DriveFolderTreeLogic
import com.example.model.FolderCreateAttribute
import com.example.model.ManagedFolderNode
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.SyncSource
import com.example.model.UnifiedNoteListItem
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Handles Picker file-reference imports, Fixed-Board item creation actions, live Drive note
 * body load/save, and binary preview state transitions for [DriveWorkspaceController].
 */
internal object DriveWorkspaceEditorOps {

    fun onPickerFilesSelected(
        controller: DriveWorkspaceController,
        pickerToken: String?,
        fileIds: List<String>,
        existingNotes: List<NoteItem>,
        onImported: (List<NoteItem>) -> Unit
    ) {
        val effectiveToken = pickerToken?.takeIf { it.isNotBlank() } ?: controller.getAccessToken()
        if (effectiveToken.isNullOrBlank() || fileIds.isEmpty()) {
            controller.onMessage("取り込むファイルまたは認証情報を取得できませんでした。")
            return
        }
        controller._workspaceState.update { it.copy(isImportingFromPicker = true) }
        controller.scope.launch {
            controller.driveRepository.importPickedFiles(
                controller.currentUserId, effectiveToken, fileIds, existingNotes
            ).fold(
                onSuccess = { summary ->
                    controller._workspaceState.update { it.copy(isImportingFromPicker = false) }
                    val msg = buildString {
                        append("${summary.importedNotes.size}件を取り込みました")
                        if (summary.skippedFolders > 0) append("（フォルダ${summary.skippedFolders}件を除外）")
                        if (summary.failedCount > 0) append("（取得不可${summary.failedCount}件）")
                    }
                    controller.onMessage(msg)
                    onImported(summary.importedNotes)
                },
                onFailure = { err ->
                    controller._workspaceState.update { it.copy(isImportingFromPicker = false) }
                    controller.onMessage(DriveRemoteMapper.friendlyDriveError(err, "ファイルの取り込みに失敗しました。"))
                }
            )
        }
    }

    fun openCreateBoard(
        controller: DriveWorkspaceController,
        folderId: String,
        foldersById: Map<String, ManagedFolderNode>
    ) {
        val rootId = controller._workspaceState.value.effectiveRootFolderId
        val resolvedId = folderId.ifBlank { rootId }
        val path = DriveFolderTreeLogic.formatFolderPath(rootId, folderId = resolvedId, foldersById = foldersById)
        controller._creationBoardState.value = DriveCreationBoardReducer.openForFolder(resolvedId, path)
    }

    fun openMemoToPdfBoard(
        controller: DriveWorkspaceController,
        note: NoteItem,
        foldersById: Map<String, ManagedFolderNode>
    ) {
        val rootId = controller._workspaceState.value.effectiveRootFolderId
        val targetFolder = note.v2Meta?.parentFolderId ?: controller._workspaceState.value.activeFolderId.ifBlank { rootId }
        val path = DriveFolderTreeLogic.formatFolderPath(rootId, folderId = targetFolder, foldersById = foldersById)
        controller._creationBoardState.value = DriveCreationBoardReducer.openForMemoToPdf(
            targetFolder, path, note.id, note.title
        )
    }

    fun executeBoardSave(
        controller: DriveWorkspaceController,
        appContext: Context,
        allNotes: List<NoteItem>
    ) {
        val token = controller.getAccessToken()
        if (token.isNullOrBlank()) {
            controller._creationBoardState.update { it.copy(errorMessage = "Driveへ保存するにはGoogleアカウント連携が必要です。") }
            return
        }
        val safeContext = appContext.applicationContext
        controller.scope.launch {
            if (!controller.boardMutex.tryLock()) return@launch
            try {
                controller._creationBoardState.update { it.copy(isBusy = true, errorMessage = null, statusMessage = null) }
                val outcome = controller.executor.execute(
                    safeContext, token, controller._creationBoardState.value, allNotes, controller._noteBodyState.value
                )
                controller._creationBoardState.value = outcome.nextState
                outcome.authExpiredMessage?.let(controller.onAuthExpired)
                outcome.nextState.statusMessage?.let(controller.onMessage)
            } finally {
                controller.boardMutex.unlock()
            }
        }
    }

    fun newTextNoteDraft(
        controller: DriveWorkspaceController,
        attribute: FolderCreateAttribute
    ): NoteItem {
        val mime = if (attribute == FolderCreateAttribute.MARKDOWN) NoteFormat.MARKDOWN_MIME else NoteFormat.GOOGLE_DOC_MIME
        controller._noteBodyState.value = NoteBodyLoadState.Loaded("", null, "", null)
        return NoteItem(userId = controller.currentUserId, syncSource = SyncSource.GWS_DRIVE.wireValue, gwsMimeType = mime)
    }

    fun loadNoteBodyForEdit(controller: DriveWorkspaceController, note: NoteItem) {
        if (note.id.isBlank() && note.gwsFileId.isNullOrBlank()) {
            controller._noteBodyState.value = NoteBodyLoadState.Loaded("", null, "", null)
            return
        }
        controller._noteBodyState.value = NoteBodyLoadState.Loading(note.id)
        controller.scope.launch {
            val loaded = controller.noteBodyManager.loadNoteBodyFromDrive(
                controller.currentUserId, controller.getAccessToken(), note
            )
            if (loaded is NoteBodyLoadState.FailedLocked && loaded.isAuthExpired) {
                controller.onAuthExpired(loaded.reason)
            }
            controller._noteBodyState.value = loaded
        }
    }

    fun saveTextNote(
        controller: DriveWorkspaceController,
        draft: NoteItem,
        bodyText: String,
        targetFolderId: String,
        format: NoteFormat,
        onSaved: (NoteItem) -> Unit
    ) {
        val token = controller.getAccessToken() ?: run {
            controller.onMessage("Googleアカウントと連携してください。")
            return
        }
        val resolvedFolder = targetFolderId.ifBlank { controller._workspaceState.value.activeFolderId }
        controller.scope.launch {
            controller.noteBodyManager.saveTextNoteToDriveAndFirestore(
                userId = controller.currentUserId,
                accessToken = token,
                noteDraft = draft,
                bodyText = bodyText,
                targetFolderId = resolvedFolder,
                format = format,
                currentLoadState = controller._noteBodyState.value
            ).fold(
                onSuccess = { saved ->
                    controller._noteBodyState.value = NoteBodyLoadState.Loaded(
                        saved.id, saved.gwsFileId, bodyText, saved.v2Meta?.modifiedEpochMillis
                    )
                    controller.onMessage("「${saved.title}」をDriveに保存しました")
                    onSaved(saved)
                },
                onFailure = { err ->
                    if (isHttpUnauthorized401(err)) controller.onAuthExpired("認証期限が切れました。再連携してください。")
                    controller.onMessage(DriveRemoteMapper.friendlyDriveError(err, "保存に失敗しました。"))
                }
            )
        }
    }

    fun openMediaPreview(
        controller: DriveWorkspaceController,
        appContext: Context,
        item: UnifiedNoteListItem
    ) {
        val safeContext = appContext.applicationContext
        val fileId = item.gwsFileId
        if (fileId.isNullOrBlank()) {
            controller._mediaPreviewState.value = MediaPreviewUiState(
                item, false, errorMessage = "DriveファイルIDが見つかりません。", isBrokenOrMissing = true
            )
            return
        }
        val targetFile = DriveMediaCache.getPreviewCacheFile(safeContext, fileId, item.mimeType, item.title)
        val token = controller.getAccessToken()
        if (token.isNullOrBlank()) {
            controller._mediaPreviewState.value = if (targetFile.exists() && targetFile.length() > 0L && item.format != NoteFormat.FILE) {
                MediaPreviewUiState(item, isLoading = false, cachedFile = targetFile)
            } else {
                MediaPreviewUiState(item, isLoading = false, errorMessage = "Googleアカウントと連携するとファイルを開けます。")
            }
            return
        }
        controller._mediaPreviewState.value = MediaPreviewUiState(item, isLoading = true)
        controller.scope.launch {
            controller.driveRepository.inspectOrDownloadMediaForPreview(
                controller.currentUserId, token, item.noteItem, fileId, item.mimeType, targetFile
            ).fold(
                onSuccess = { downloaded ->
                    controller._mediaPreviewState.update { cur ->
                        if (cur?.item?.gwsFileId == fileId) {
                            cur.copy(isLoading = false, cachedFile = downloaded, errorMessage = null, isBrokenOrMissing = false)
                        } else cur
                    }
                },
                onFailure = { err ->
                    val missing = (err as? DriveFileAccessException)?.isMissingOrForbidden == true
                    if (!missing && isHttpUnauthorized401(err)) {
                        controller.onAuthExpired("認証期限が切れました。再連携してください。")
                    }
                    controller._mediaPreviewState.update { cur ->
                        if (cur?.item?.gwsFileId == fileId) {
                            cur.copy(
                                isLoading = false,
                                errorMessage = DriveRemoteMapper.friendlyDriveError(err, "ファイルを読み込めませんでした。"),
                                isBrokenOrMissing = missing,
                                accessState = DriveRemoteMapper.classifyHttpAccessState(err) ?: DriveAccessState.OK
                            )
                        } else cur
                    }
                }
            )
        }
    }
}
