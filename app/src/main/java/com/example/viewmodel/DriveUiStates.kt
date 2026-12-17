package com.example.viewmodel

import com.example.data.gws.LocalPickedFile
import com.example.model.DriveFolderRef
import com.example.model.DriveRemoteFile
import com.example.model.NoteFilterCategory
import com.example.model.UnifiedNoteListItem
import java.io.File

data class DriveBrowseUiState(
    val remoteFiles: List<DriveRemoteFile> = emptyList(),
    val nextPageToken: String? = null,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val searchQuery: String = "",
    val filterCategory: NoteFilterCategory = NoteFilterCategory.ALL,
    val driveFullTextHitIds: Set<String> = emptySet(),
    val errorMessage: String? = null
)

data class DriveFolderPickerUiState(
    val breadcrumbs: List<DriveFolderRef> = listOf(DriveFolderRef.MY_DRIVE_ROOT),
    val childFolders: List<DriveFolderRef> = emptyList(),
    val sharedFolders: List<DriveFolderRef> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<DriveFolderRef> = emptyList(),
    val isLoading: Boolean = false,
    val isCreatingFolder: Boolean = false,
    val errorMessage: String? = null
) {
    val currentFolder: DriveFolderRef
        get() = breadcrumbs.lastOrNull() ?: DriveFolderRef.MY_DRIVE_ROOT

    val isSearching: Boolean
        get() = searchQuery.isNotBlank()
}

enum class UploadItemStatus {
    PENDING,
    DUPLICATE_CONFLICT,
    UPLOADING,
    SUCCEEDED,
    FAILED
}

data class PendingUploadItem(
    val picked: LocalPickedFile,
    val editableName: String = picked.displayName,
    val duplicateSuggestion: String? = null,
    val allowSameNameConfirmed: Boolean = false,
    val status: UploadItemStatus = UploadItemStatus.PENDING,
    val errorMessage: String? = null,
    val uploadedDriveFileId: String? = null
)

data class DriveUploadUiState(
    val items: List<PendingUploadItem> = emptyList(),
    val destinationFolder: DriveFolderRef = DriveFolderRef.MY_DRIVE_ROOT,
    val isUploading: Boolean = false,
    val needsFolderReselect: Boolean = false,
    val folderErrorMessage: String? = null,
    val summaryMessage: String? = null,
    val allFinishedSuccessfully: Boolean = false
) {
    val hasItems: Boolean
        get() = items.isNotEmpty()

    val hasPendingOrFailed: Boolean
        get() = items.any {
            it.status == UploadItemStatus.PENDING ||
                it.status == UploadItemStatus.FAILED ||
                it.status == UploadItemStatus.DUPLICATE_CONFLICT
        }

    val hasDuplicateConflict: Boolean
        get() = items.any { it.status == UploadItemStatus.DUPLICATE_CONFLICT }

    val succeededCount: Int
        get() = items.count { it.status == UploadItemStatus.SUCCEEDED }

    val failedCount: Int
        get() = items.count { it.status == UploadItemStatus.FAILED }
}

data class MediaPreviewUiState(
    val item: UnifiedNoteListItem,
    val isLoading: Boolean = true,
    val cachedFile: File? = null,
    val errorMessage: String? = null,
    val isBrokenOrMissing: Boolean = false
)
