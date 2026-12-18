package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.example.model.AppThemeId
import com.example.model.DriveEntryKind
import com.example.model.DriveEntryMetaV2
import com.example.model.DriveMetaCodec
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.RootFolderStatus
import com.example.model.SyncSource
import com.example.model.ThemeMode
import com.example.ui.screens.NotesScreen
import com.example.ui.theme.LinkPlanTheme
import com.example.viewmodel.DriveWorkspaceUiState
import com.example.viewmodel.RootRecoveryBoardState
import com.example.viewmodel.WorkspaceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class NotesSwipeRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun fictionalDriveNotes(): List<NoteItem> = listOf(
        NoteItem(
            id = "drv_gdoc_1",
            userId = "u_fake",
            title = "議事録ドラフト",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_fake")),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "f_gdoc_1",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        ),
        NoteItem(
            id = "drv_md_1",
            userId = "u_fake",
            title = "readme.md",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_fake")),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "f_md_1",
            gwsMimeType = NoteFormat.MARKDOWN_MIME
        ),
        NoteItem(
            id = "drv_pdf_1",
            userId = "u_fake",
            title = "手順書.pdf",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_fake")),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "f_pdf_1",
            gwsMimeType = NoteFormat.PDF_MIME
        ),
        NoteItem(
            id = "drv_img_1",
            userId = "u_fake",
            title = "配線図.jpg",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_fake")),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "f_img_1",
            gwsMimeType = "image/jpeg"
        ),
        NoteItem(
            id = "drv_zip_1",
            userId = "u_fake",
            title = "backup.zip",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_fake")),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "f_zip_1",
            gwsMimeType = "application/zip"
        )
    )

    @Test
    fun notesScreen_detectionListSwipesLeftRightAcrossExtensionCategories_andIgnoresVerticalAndChromeDrags() {
        val baseState = DriveWorkspaceUiState(
            rootStatus = RootFolderStatus.Ready(rootFolderId = "root_fake", rootName = "LinkPlan"),
            currentFolderId = "root_fake",
            filterCategory = NoteFilterCategory.ALL
        )
        var observedState by mutableStateOf(baseState)
        var openEditorCalls = 0
        val snapshot = WorkspaceSnapshot(notes = fictionalDriveNotes())

        composeRule.setContent {
            LinkPlanTheme(appTheme = AppThemeId.PAPER, themeMode = ThemeMode.LIGHT) {
                NotesScreen(
                    snapshot = snapshot,
                    workspaceState = observedState,
                    recoveryBoardState = RootRecoveryBoardState(),
                    moveDialogState = null,
                    gwsConnected = true,
                    gwsAuthHeader = null,
                    onConnectGws = {},
                    onRefreshRoot = {},
                    onRecoveryStep = {},
                    onRecoverMissingRoot = {},
                    onSelectSectionTab = {},
                    onOpenFolder = {},
                    onNavigateUp = {},
                    onRefreshCurrentFolder = {},
                    onCreateSubfolder = { _, _, _ -> },
                    onRenameEntry = { _, _, _ -> },
                    onOpenMoveDialog = {},
                    onSelectMoveTargetParent = {},
                    onConfirmMove = {},
                    onDismissMoveDialog = {},
                    onDeleteEntry = {},
                    onFilterCategoryChange = { cat -> observedState = observedState.copy(filterCategory = cat) },
                    onSearchQueryChange = {},
                    onSearchModeChange = {},
                    onOpenCreateBoard = {},
                    onLaunchPickerImport = {},
                    onOpenMediaPreview = {},
                    onOpenTextEditor = { openEditorCalls++ },
                    onExportMemoToPdf = {},
                    onOpenInDrive = {},
                    onTogglePin = {},
                    onLinkedItemClick = {}
                )
            }
        }

        val listNode = composeRule.onNodeWithTag("notes_screen_list")

        // Left swipe in the detection list area advances ALL -> DOCUMENT
        listNode.performTouchInput {
            val y = height * 0.65f
            swipe(
                start = Offset(width * 0.85f, y),
                end = Offset(width * 0.15f, y),
                durationMillis = 120L
            )
        }
        composeRule.waitForIdle()
        assertEquals(NoteFilterCategory.DOCUMENT, observedState.filterCategory)

        // Swiping directly over a clickable file row transitions DOCUMENT -> MARKDOWN without opening the row
        composeRule.onNodeWithTag("drive_file_row_drv_gdoc_1").performTouchInput {
            val y = height * 0.50f
            swipe(
                start = Offset(width * 0.85f, y),
                end = Offset(width * 0.15f, y),
                durationMillis = 120L
            )
        }
        composeRule.waitForIdle()
        assertEquals(NoteFilterCategory.MARKDOWN, observedState.filterCategory)
        assertEquals(0, openEditorCalls)

        // Vertical scroll gesture in detection list area MUST NOT change category
        listNode.performTouchInput {
            val x = width * 0.50f
            swipe(
                start = Offset(x, height * 0.80f),
                end = Offset(x, height * 0.35f),
                durationMillis = 150L
            )
        }
        composeRule.waitForIdle()
        assertEquals(NoteFilterCategory.MARKDOWN, observedState.filterCategory)

        // Horizontal drag in the top section-tab chrome MUST NOT change category
        listNode.performTouchInput {
            val y = height * 0.03f
            swipe(
                start = Offset(width * 0.85f, y),
                end = Offset(width * 0.15f, y),
                durationMillis = 120L
            )
        }
        composeRule.waitForIdle()
        assertEquals(NoteFilterCategory.MARKDOWN, observedState.filterCategory)

        // Right swipe in the detection list area returns MARKDOWN -> DOCUMENT
        listNode.performTouchInput {
            val y = height * 0.65f
            swipe(
                start = Offset(width * 0.15f, y),
                end = Offset(width * 0.85f, y),
                durationMillis = 120L
            )
        }
        composeRule.waitForIdle()
        assertEquals(NoteFilterCategory.DOCUMENT, observedState.filterCategory)
        assertEquals(0, openEditorCalls)
    }
}
