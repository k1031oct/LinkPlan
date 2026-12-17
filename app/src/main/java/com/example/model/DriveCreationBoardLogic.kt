package com.example.model

/**
 * Pure reducer transitions for the Fixed-Board Stepper ("すごろくの固定台紙＋コマ移動") flow.
 * Models and step-cell definitions live in [DriveCreationBoardState].
 */
object DriveCreationBoardReducer {

    fun openForFolder(folderId: String, folderPath: String): DriveCreationBoardState =
        DriveCreationBoardState(
            isOpen = true,
            targetFolderId = folderId,
            targetFolderPath = folderPath,
            activeStepIndex = 0
        )

    fun openForMemoToPdf(
        folderId: String,
        folderPath: String,
        noteId: String,
        noteTitle: String
    ): DriveCreationBoardState = DriveCreationBoardState(
        isOpen = true,
        targetFolderId = folderId,
        targetFolderPath = folderPath,
        activeStepIndex = 2,
        selectedAttribute = FolderCreateAttribute.PDF,
        pdfMethod = PdfCreateMethod.MEMO_TO_PDF,
        selectedMemoNoteId = noteId,
        selectedMemoTitle = noteTitle,
        editableOutputName = PdfCreationLogic.normalizePdfFileName(noteTitle, "memo")
    )

    fun updateTargetFolder(
        state: DriveCreationBoardState,
        folderId: String,
        folderPath: String
    ): DriveCreationBoardState = state.copy(
        targetFolderId = folderId,
        targetFolderPath = folderPath,
        errorMessage = null
    )

    fun selectAttribute(
        state: DriveCreationBoardState,
        attribute: FolderCreateAttribute
    ): DriveCreationBoardState {
        if (attribute == FolderCreateAttribute.GOOGLE_DOC || attribute == FolderCreateAttribute.MARKDOWN) {
            // Text notes open NoteEditorSheet cleanly after dismissing the board
            return state.copy(selectedAttribute = attribute)
        }
        return state.copy(
            selectedAttribute = attribute,
            activeStepIndex = 1,
            pdfMethod = null,
            photoSourceMethod = null,
            fileSourceMethod = null,
            photoPdfPages = emptyList(),
            selectedMemoNoteId = null,
            selectedMemoTitle = null,
            scannedPageCount = null,
            pendingFiles = emptyList(),
            editableOutputName = "",
            errorMessage = null,
            statusMessage = null,
            completedSuccessfully = false
        )
    }

    fun selectPdfMethod(
        state: DriveCreationBoardState,
        method: PdfCreateMethod
    ): DriveCreationBoardState = state.copy(
        pdfMethod = method,
        errorMessage = null
    )

    fun onPhotoPdfPagesAdded(
        state: DriveCreationBoardState,
        added: List<PhotoPdfPageDraft>
    ): DriveCreationBoardState {
        if (added.isEmpty()) return state
        val merged = (state.photoPdfPages + added).distinctBy { it.pageId }
        val defaultName = state.editableOutputName.ifBlank {
            PdfCreationLogic.normalizePdfFileName(merged.firstOrNull()?.displayName ?: "photos", "photos")
        }
        return state.copy(
            pdfMethod = PdfCreateMethod.PHOTOS_TO_PDF,
            photoPdfPages = merged,
            activeStepIndex = 2,
            editableOutputName = defaultName,
            errorMessage = null
        )
    }

    fun reorderPhotoPage(
        state: DriveCreationBoardState,
        fromIndex: Int,
        toIndex: Int
    ): DriveCreationBoardState = state.copy(
        photoPdfPages = PdfCreationLogic.movePage(state.photoPdfPages, fromIndex, toIndex),
        errorMessage = null
    )

    fun removePhotoPage(
        state: DriveCreationBoardState,
        pageId: String
    ): DriveCreationBoardState {
        val next = PdfCreationLogic.removePage(state.photoPdfPages, pageId)
        return state.copy(
            photoPdfPages = next,
            activeStepIndex = if (next.isEmpty()) 1 else state.activeStepIndex,
            errorMessage = null
        )
    }

    fun onScannedPdfReady(
        state: DriveCreationBoardState,
        file: DriveCreationPendingFile,
        pageCount: Int
    ): DriveCreationBoardState = state.copy(
        pdfMethod = PdfCreateMethod.SCAN_TO_PDF,
        scannedPageCount = pageCount,
        pendingFiles = listOf(file),
        editableOutputName = PdfCreationLogic.normalizePdfFileName(file.editableName, "scan"),
        activeStepIndex = 2,
        errorMessage = null
    )

    fun onMemoSelectedForPdf(
        state: DriveCreationBoardState,
        noteId: String,
        noteTitle: String
    ): DriveCreationBoardState = state.copy(
        pdfMethod = PdfCreateMethod.MEMO_TO_PDF,
        selectedMemoNoteId = noteId,
        selectedMemoTitle = noteTitle,
        editableOutputName = PdfCreationLogic.normalizePdfFileName(noteTitle, "memo"),
        activeStepIndex = 2,
        errorMessage = null
    )

    fun onFilesPickedForBoard(
        state: DriveCreationBoardState,
        files: List<DriveCreationPendingFile>
    ): DriveCreationBoardState {
        if (files.isEmpty()) return state
        val outName = files.firstOrNull()?.editableName ?: state.editableOutputName
        return state.copy(
            pendingFiles = files,
            editableOutputName = outName,
            activeStepIndex = 2,
            errorMessage = null
        )
    }

    fun proceedToFinalSaveStep(state: DriveCreationBoardState): DriveCreationBoardState {
        val finalIdx = if (state.selectedAttribute == FolderCreateAttribute.PDF) 3 else 2
        val normalizedName = if (state.selectedAttribute == FolderCreateAttribute.PDF) {
            PdfCreationLogic.normalizePdfFileName(state.editableOutputName, "document")
        } else {
            state.editableOutputName
        }
        return state.copy(
            activeStepIndex = finalIdx,
            editableOutputName = normalizedName,
            errorMessage = null
        )
    }

    fun jumpToCompletedStep(
        state: DriveCreationBoardState,
        targetStepIndex: Int
    ): DriveCreationBoardState {
        if (state.isBusy || state.completedSuccessfully) return state
        if (targetStepIndex < 0 || targetStepIndex >= state.activeStepIndex) return state
        return state.copy(
            activeStepIndex = targetStepIndex,
            errorMessage = null,
            statusMessage = null
        )
    }
}
