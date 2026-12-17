package com.example.viewmodel

import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.isHttpUnauthorized401
import com.example.model.DriveFolderTreeLogic
import com.example.model.EntityLink
import com.example.model.NoteItem
import com.example.model.RootFolderStatus
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Handles `LinkPlan` root folder verification and explicit recovery flow
 * delegated from [DriveWorkspaceController].
 */
internal object DriveWorkspaceRootOps {

    fun verifyAndOpenRoot(
        controller: DriveWorkspaceController,
        notes: List<NoteItem>,
        links: List<EntityLink>
    ) {
        val token = controller.getAccessToken()
        if (token.isNullOrBlank()) {
            controller._workspaceState.update { it.copy(rootStatus = RootFolderStatus.NotConnected) }
            return
        }
        controller.rootVerifyJob?.cancel()
        controller._workspaceState.update { it.copy(rootStatus = RootFolderStatus.Checking, bannerMessage = null) }
        controller.rootVerifyJob = controller.scope.launch {
            val status = controller.driveRepository.ensureOrVerifyRootFolder(controller.currentUserId, token)
            when (status) {
                is RootFolderStatus.Ready -> {
                    val existingFolders = DriveFolderTreeLogic.buildFoldersById(notes)
                    val curId = controller._workspaceState.value.currentFolderId
                    val validFolderId = if (curId.isNotBlank() && (curId == status.rootFolderId || curId in existingFolders)) {
                        curId
                    } else {
                        status.rootFolderId
                    }
                    controller._workspaceState.update {
                        it.copy(rootStatus = status, currentFolderId = validFolderId, bannerMessage = null)
                    }
                    controller.refreshFolderChildrenInternal(token, validFolderId, notes, links)
                }
                is RootFolderStatus.MissingNeedsRecovery -> {
                    controller._rootRecoveryState.value = RootRecoveryBoardState(activeStepIndex = 0)
                    controller._workspaceState.update { it.copy(rootStatus = status) }
                }
                is RootFolderStatus.AuthExpired -> {
                    controller._workspaceState.update { it.copy(rootStatus = status) }
                    controller.onAuthExpired(status.message)
                }
                else -> controller._workspaceState.update { it.copy(rootStatus = status) }
            }
        }
    }

    fun recoverMissingRoot(
        controller: DriveWorkspaceController,
        notes: List<NoteItem>,
        links: List<EntityLink>
    ) {
        val token = controller.getAccessToken() ?: run {
            controller._rootRecoveryState.update { it.copy(errorMessage = "Googleアカウントと連携してから再作成してください。") }
            return
        }
        controller._rootRecoveryState.update { it.copy(isWorking = true, errorMessage = null) }
        controller.scope.launch {
            controller.driveRepository.recreateRootFolderForRecovery(controller.currentUserId, token).fold(
                onSuccess = { ready ->
                    controller._rootRecoveryState.value = RootRecoveryBoardState()
                    controller._workspaceState.update {
                        it.copy(rootStatus = ready, currentFolderId = ready.rootFolderId, bannerMessage = null)
                    }
                    controller.refreshFolderChildrenInternal(token, ready.rootFolderId, notes, links)
                    controller.onMessage("新しいLinkPlanルートフォルダを作成しました")
                },
                onFailure = { err ->
                    if (isHttpUnauthorized401(err)) controller.onAuthExpired("認証期限が切れました。再連携してください。")
                    controller._rootRecoveryState.update {
                        it.copy(isWorking = false, errorMessage = DriveRemoteMapper.friendlyDriveError(err, "ルート復旧に失敗しました。"))
                    }
                }
            )
        }
    }
}
