package com.example.viewmodel

import com.example.model.DriveAccessState
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveScopedSearchLogic
import com.example.model.NoteFilterCategory
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.RootFolderStatus
import com.example.model.UnifiedNoteListItem
import java.io.File

enum class NotesSectionTab(val label: String) {
    FOLDERS("LinkPlanフォルダ"),
    IMPORTED("取り込んだ資料")
}

data class DriveWorkspaceUiState(
    val rootStatus: RootFolderStatus = RootFolderStatus.NotConnected,
    val sectionTab: NotesSectionTab = NotesSectionTab.FOLDERS,
    val currentFolderId: String = "",
    val filterCategory: NoteFilterCategory = NoteFilterCategory.ALL,
    val searchQuery: String = "",
    val searchMode: NoteSearchScopeMode = NoteSearchScopeMode.FILENAME_ONLY,
    val fullTextHitIds: Set<String> = emptySet(),
    val isFullTextTruncated: Boolean = false,
    val isRefreshingFolder: Boolean = false,
    val isSearchingFullText: Boolean = false,
    val isImportingFromPicker: Boolean = false,
    val bannerMessage: String? = null
) {
    val effectiveRootFolderId: String
        get() = (rootStatus as? RootFolderStatus.Ready)?.rootFolderId.orEmpty()

    val activeFolderId: String
        get() = currentFolderId.takeIf { it.isNotBlank() } ?: effectiveRootFolderId
}

data class FolderMoveDialogState(
    val targetNote: NoteItem,
    val selectedParentId: String,
    val isMoving: Boolean = false,
    val errorMessage: String? = null
)

data class RootRecoveryBoardState(
    val activeStepIndex: Int = 0,
    val isWorking: Boolean = false,
    val errorMessage: String? = null
)

data class MediaPreviewUiState(
    val item: UnifiedNoteListItem,
    val isLoading: Boolean = true,
    val cachedFile: File? = null,
    val errorMessage: String? = null,
    val isBrokenOrMissing: Boolean = false,
    val accessState: DriveAccessState = DriveAccessState.OK
)
