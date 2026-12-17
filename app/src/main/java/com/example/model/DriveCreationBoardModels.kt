package com.example.model

/**
 * Pure models for the Fixed-Board Stepper ("すごろくの固定台紙＋コマ移動") creation flow:
 * - All steps stay fixed in their canonical slots on one board; the viewpoint never shifts.
 * - Exactly ONE step is active (`ACTIVE`) and expanded at any moment (`stepIndex == activeStepIndex`).
 */
enum class BoardStepStatus {
    COMPLETED,
    ACTIVE,
    UPCOMING
}

enum class FolderCreateAttribute(val displayLabel: String) {
    GOOGLE_DOC("Googleドキュメント"),
    MARKDOWN("Markdown"),
    PHOTO("写真"),
    PDF("PDF"),
    FILE("ファイル")
}

enum class PdfCreateMethod(val displayLabel: String, val subtitle: String) {
    SCAN_TO_PDF("スキャンしてPDF", "複数ページの撮影・台形や色の自動補正"),
    PHOTOS_TO_PDF("写真からPDF", "複数の写真を選んで順番を並び替え"),
    MEMO_TO_PDF("メモをPDFへ", "ドキュメント・Markdownを確定版PDFに出力"),
    EXISTING_PDF("既存のPDFを取り込む", "端末内のPDF、またはDrive資料を追加")
}

enum class PhotoSourceMethod { CAMERA, GALLERY }
enum class FileSourceMethod { DEVICE_LOCAL, GOOGLE_PICKER }

data class BoardStepDescriptor(
    val stepIndex: Int,
    val title: String,
    val summary: String? = null,
    val status: BoardStepStatus
) {
    val isExpanded: Boolean
        get() = status == BoardStepStatus.ACTIVE
}

data class DriveCreationPendingFile(
    val id: String,
    val localUriString: String,
    val editableName: String,
    val mimeType: String,
    val sizeBytes: Long? = null,
    val duplicateSuggestion: String? = null,
    val allowSameNameConfirmed: Boolean = false,
    val errorMessage: String? = null,
    val status: CreationSaveStatus = CreationSaveStatus.READY
)

enum class CreationSaveStatus {
    READY,
    DUPLICATE_CONFLICT,
    GENERATING,
    UPLOADING,
    SUCCEEDED,
    FAILED
}

data class DriveCreationBoardState(
    val isOpen: Boolean = false,
    val targetFolderId: String = "",
    val targetFolderPath: String = DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME,
    val activeStepIndex: Int = 0,
    val selectedAttribute: FolderCreateAttribute? = null,
    val pdfMethod: PdfCreateMethod? = null,
    val photoSourceMethod: PhotoSourceMethod? = null,
    val fileSourceMethod: FileSourceMethod? = null,
    val photoPdfPages: List<PhotoPdfPageDraft> = emptyList(),
    val selectedMemoNoteId: String? = null,
    val selectedMemoTitle: String? = null,
    val scannedPageCount: Int? = null,
    val pendingFiles: List<DriveCreationPendingFile> = emptyList(),
    val editableOutputName: String = "",
    val outputDuplicateSuggestion: String? = null,
    val allowOutputSameNameConfirmed: Boolean = false,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val completedSuccessfully: Boolean = false
) {
    fun buildStepCells(): List<BoardStepDescriptor> {
        val rawDefs: List<Pair<String, String?>> = when (selectedAttribute) {
            null -> listOf(
                "保存先と種類" to null,
                "素材の準備" to null,
                "保存設定・完了" to null
            )
            FolderCreateAttribute.PDF -> listOf(
                "保存先と種類" to "$targetFolderPath ・ PDF",
                "作成方法と素材の選択" to (pdfMethod?.displayLabel),
                "ページ順・内容の確認" to contentSummaryLabel(),
                "ファイル名と保存" to saveSummaryLabel()
            )
            FolderCreateAttribute.PHOTO -> listOf(
                "保存先と種類" to "$targetFolderPath ・ 写真",
                "写真を用意" to (pendingFiles.firstOrNull()?.editableName ?: when (photoSourceMethod) {
                    PhotoSourceMethod.CAMERA -> "撮影"
                    PhotoSourceMethod.GALLERY -> "端末から選択"
                    null -> null
                }),
                "ファイル名と保存" to saveSummaryLabel()
            )
            FolderCreateAttribute.FILE -> listOf(
                "保存先と種類" to "$targetFolderPath ・ ファイル",
                "ファイルを選択" to when (fileSourceMethod) {
                    FileSourceMethod.GOOGLE_PICKER -> "Driveから取り込む（参照）"
                    FileSourceMethod.DEVICE_LOCAL -> "${pendingFiles.size}件選択中"
                    null -> null
                },
                "保存と完了" to saveSummaryLabel()
            )
            FolderCreateAttribute.GOOGLE_DOC, FolderCreateAttribute.MARKDOWN -> listOf(
                "保存先と種類" to "$targetFolderPath ・ ${selectedAttribute.displayLabel}"
            )
        }
        val clampedActive = activeStepIndex.coerceIn(0, rawDefs.lastIndex)
        return rawDefs.mapIndexed { idx, (title, summary) ->
            val st = when {
                idx < clampedActive -> BoardStepStatus.COMPLETED
                idx == clampedActive -> BoardStepStatus.ACTIVE
                else -> BoardStepStatus.UPCOMING
            }
            BoardStepDescriptor(
                stepIndex = idx,
                title = title,
                summary = if (st == BoardStepStatus.COMPLETED) summary else null,
                status = st
            )
        }
    }

    private fun contentSummaryLabel(): String? = when (pdfMethod) {
        PdfCreateMethod.PHOTOS_TO_PDF -> if (photoPdfPages.isEmpty()) null else "写真 ${photoPdfPages.size}枚（順序設定済み）"
        PdfCreateMethod.SCAN_TO_PDF -> scannedPageCount?.let { "スキャン ${it}ページ" } ?: pendingFiles.firstOrNull()?.editableName
        PdfCreateMethod.MEMO_TO_PDF -> selectedMemoTitle?.let { "メモ「$it」" }
        PdfCreateMethod.EXISTING_PDF -> pendingFiles.firstOrNull()?.editableName
        null -> null
    }

    private fun saveSummaryLabel(): String? = when {
        completedSuccessfully -> "保存完了"
        editableOutputName.isNotBlank() -> editableOutputName
        else -> pendingFiles.firstOrNull()?.editableName
    }
}
