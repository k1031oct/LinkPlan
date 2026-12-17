package com.example.model

/**
 * Pure models and status types for LinkPlan's `drive.file` folder hierarchy.
 */
data class ManagedFolderNode(
    val driveFolderId: String,
    val noteDocId: String,
    val name: String,
    val parentFolderId: String?,
    val modifiedEpochMillis: Long = 0L,
    val accessState: DriveAccessState = DriveAccessState.OK
)

data class DriveBreadcrumbSegment(
    val folderId: String,
    val name: String
)

sealed interface RootFolderStatus {
    data object NotConnected : RootFolderStatus
    data object Checking : RootFolderStatus
    data class Ready(
        val rootFolderId: String,
        val rootName: String = DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
    ) : RootFolderStatus

    data class MissingNeedsRecovery(
        val previousRootFolderId: String?,
        val reason: String
    ) : RootFolderStatus

    data class AuthExpired(val message: String) : RootFolderStatus
    data class OfflineOrError(val message: String) : RootFolderStatus
}

sealed interface FolderValidationResult {
    data class Valid(val normalizedName: String) : FolderValidationResult
    data class Invalid(val message: String) : FolderValidationResult
}

sealed interface FolderMoveCheck {
    data object Allowed : FolderMoveCheck
    data class Rejected(val reason: String) : FolderMoveCheck
}

data class FolderDirectoryListing(
    val subfolders: List<NoteItem>,
    val files: List<NoteItem>
)

data class SubtreeContents(
    val folderIds: Set<String>,
    val folderNotes: List<NoteItem>,
    val fileNotes: List<NoteItem>,
    val attachedReferenceCount: Int
)
