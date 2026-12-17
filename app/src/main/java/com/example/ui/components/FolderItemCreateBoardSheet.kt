package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DriveCreationBoardReducer
import com.example.model.DriveCreationBoardState
import com.example.model.DriveFolderTreeLogic
import com.example.model.FolderCreateAttribute
import com.example.model.ManagedFolderNode
import com.example.model.NoteFormat
import com.example.model.NoteItem

/**
 * Single fixed-board creation sheet (`FixedStepBoard`) inside LinkPlan's Drive folder tree:
 * choosing Google Doc / Markdown launches the editor immediately; choosing PDF / Photo / File
 * moves the focus piece step-by-step across the fixed board without replacing the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderItemCreateBoardSheet(
    state: DriveCreationBoardState,
    rootFolderId: String,
    foldersById: Map<String, ManagedFolderNode>,
    allNotes: List<NoteItem>,
    gwsConnected: Boolean,
    onUpdateState: ((DriveCreationBoardState) -> DriveCreationBoardState) -> Unit,
    onOpenNewTextEditor: (attribute: FolderCreateAttribute, targetFolderId: String) -> Unit,
    onLaunchDocumentScanner: () -> Unit,
    onLaunchMultiPhotoPicker: () -> Unit,
    onLaunchLocalPdfPicker: () -> Unit,
    onLaunchDrivePicker: (mimeTypes: List<String>) -> Unit,
    onLaunchCamera: () -> Unit,
    onLaunchPhotoPicker: () -> Unit,
    onLaunchLocalFilePicker: () -> Unit,
    onConnectGws: () -> Unit,
    onExecuteSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showFolderPicker by remember { mutableStateOf(false) }

    val exportableMemos = remember(allNotes) {
        allNotes.filter { note ->
            val v2 = note.v2Meta ?: return@filter false
            v2.isActiveInListing && !v2.isFolder && !v2.isBrokenOrInaccessible &&
                (note.noteFormat == NoteFormat.DOCUMENT || note.noteFormat == NoteFormat.MARKDOWN || note.noteFormat == NoteFormat.LEGACY_TEXT)
        }.sortedByDescending { it.v2Meta?.modifiedEpochMillis ?: 0L }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!state.isBusy) onDismiss() },
        sheetState = sheetState,
        shape = RectangleShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "資料を追加・作成",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = { if (!state.isBusy) onDismiss() },
                    shape = RectangleShape,
                    modifier = Modifier.heightIn(min = 40.dp)
                ) {
                    Text("閉じる")
                }
            }

            val cells = remember(state) { state.buildStepCells() }
            FixedStepBoard(
                steps = cells,
                jumpEnabled = !state.isBusy && !state.completedSuccessfully,
                onJumpToCompletedStep = { targetIdx ->
                    onUpdateState { DriveCreationBoardReducer.jumpToCompletedStep(it, targetIdx) }
                }
            ) { activeIdx ->
                when (activeIdx) {
                    0 -> Step0AttributeAndFolderContent(
                        state = state,
                        onChangeTargetFolder = { showFolderPicker = true },
                        onSelectAttribute = { attr ->
                            if (attr == FolderCreateAttribute.GOOGLE_DOC || attr == FolderCreateAttribute.MARKDOWN) {
                                onOpenNewTextEditor(attr, state.targetFolderId)
                                onDismiss()
                            } else {
                                onUpdateState { DriveCreationBoardReducer.selectAttribute(it, attr) }
                            }
                        }
                    )
                    1 -> Step1PrepareSourceContent(
                        state = state,
                        exportableMemos = exportableMemos,
                        onLaunchDocumentScanner = onLaunchDocumentScanner,
                        onLaunchMultiPhotoPicker = onLaunchMultiPhotoPicker,
                        onSelectMemoForPdf = { memo ->
                            onUpdateState { DriveCreationBoardReducer.onMemoSelectedForPdf(it, memo.id, memo.title) }
                        },
                        onLaunchLocalPdfPicker = onLaunchLocalPdfPicker,
                        onLaunchDrivePickerForPdf = {
                            onDismiss()
                            onLaunchDrivePicker(listOf(NoteFormat.PDF_MIME))
                        },
                        onLaunchCamera = onLaunchCamera,
                        onLaunchPhotoPicker = onLaunchPhotoPicker,
                        onLaunchLocalFilePicker = onLaunchLocalFilePicker,
                        onLaunchDrivePickerForAnyFile = {
                            onDismiss()
                            onLaunchDrivePicker(emptyList())
                        }
                    )
                    2 -> if (state.selectedAttribute == FolderCreateAttribute.PDF) {
                        Step2PdfReviewContent(
                            state = state,
                            onUpdateState = onUpdateState,
                            onAddMorePhotos = onLaunchMultiPhotoPicker,
                            onRetakeScan = onLaunchDocumentScanner,
                            onPickDifferentFile = onLaunchLocalPdfPicker
                        )
                    } else {
                        FinalSaveStepContent(
                            state = state,
                            gwsConnected = gwsConnected,
                            onUpdateState = onUpdateState,
                            onConnectGws = onConnectGws,
                            onExecuteSave = onExecuteSave,
                            onDoneClose = onDismiss
                        )
                    }
                    else -> FinalSaveStepContent(
                        state = state,
                        gwsConnected = gwsConnected,
                        onUpdateState = onUpdateState,
                        onConnectGws = onConnectGws,
                        onExecuteSave = onExecuteSave,
                        onDoneClose = onDismiss
                    )
                }
            }
        }
    }

    if (showFolderPicker && rootFolderId.isNotBlank()) {
        DriveFolderPickerSheet(
            rootFolderId = rootFolderId,
            currentSelectedFolderId = state.targetFolderId.ifBlank { rootFolderId },
            foldersById = foldersById,
            onSelectFolder = { chosenId ->
                val path = DriveFolderTreeLogic.formatFolderPath(
                    rootFolderId = rootFolderId,
                    folderId = chosenId,
                    foldersById = foldersById
                )
                onUpdateState { DriveCreationBoardReducer.updateTargetFolder(it, chosenId, path) }
                showFolderPicker = false
            },
            onDismiss = { showFolderPicker = false }
        )
    }
}
