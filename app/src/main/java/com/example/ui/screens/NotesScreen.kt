package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DriveDomainLogic
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveScopedSearchLogic
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.NoteFilterCategory
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.RootFolderStatus
import com.example.model.UnifiedNoteListItem
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.DriveWorkspaceUiState
import com.example.viewmodel.FolderMoveDialogState
import com.example.viewmodel.NotesSectionTab
import com.example.viewmodel.RootRecoveryBoardState
import com.example.viewmodel.WorkspaceSnapshot

@Composable
fun NotesScreen(
    snapshot: WorkspaceSnapshot,
    workspaceState: DriveWorkspaceUiState,
    recoveryBoardState: RootRecoveryBoardState,
    moveDialogState: FolderMoveDialogState?,
    gwsConnected: Boolean,
    gwsAuthHeader: String?,
    onConnectGws: () -> Unit,
    onRefreshRoot: () -> Unit,
    onRecoveryStep: (Int) -> Unit,
    onRecoverMissingRoot: () -> Unit,
    onSelectSectionTab: (NotesSectionTab) -> Unit,
    onOpenFolder: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefreshCurrentFolder: () -> Unit,
    onCreateSubfolder: (parentId: String, name: String, siblingNames: Collection<String>) -> Unit,
    onRenameEntry: (NoteItem, String, Collection<String>) -> Unit,
    onOpenMoveDialog: (NoteItem) -> Unit,
    onSelectMoveTargetParent: (String) -> Unit,
    onConfirmMove: () -> Unit,
    onDismissMoveDialog: () -> Unit,
    onDeleteEntry: (NoteItem) -> Unit,
    onFilterCategoryChange: (NoteFilterCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchModeChange: (NoteSearchScopeMode) -> Unit,
    onOpenCreateBoard: (folderId: String) -> Unit,
    onLaunchPickerImport: () -> Unit,
    onOpenMediaPreview: (UnifiedNoteListItem) -> Unit,
    onOpenTextEditor: (NoteItem) -> Unit,
    onExportMemoToPdf: (NoteItem) -> Unit,
    onOpenInDrive: (String) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val lpColors = LocalLinkPlanColors.current
    val foldersById = remember(snapshot.notes) { DriveFolderTreeLogic.buildFoldersById(snapshot.notes) }
    val rootId = workspaceState.effectiveRootFolderId
    val activeFolderId = workspaceState.activeFolderId
    val searchActive = workspaceState.searchQuery.isNotBlank()

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<NoteItem?>(null) }
    var deleteTarget by remember { mutableStateOf<NoteItem?>(null) }

    BackHandler(
        enabled = workspaceState.sectionTab == NotesSectionTab.FOLDERS &&
            !searchActive && rootId.isNotBlank() && activeFolderId.isNotBlank() && activeFolderId != rootId
    ) { onNavigateUp() }

    val breadcrumbs = remember(rootId, activeFolderId, foldersById) {
        DriveFolderTreeLogic.buildBreadcrumb(rootId, currentFolderId = activeFolderId, foldersById = foldersById)
    }
    val directoryListing = remember(activeFolderId, snapshot.notes, workspaceState.filterCategory) {
        DriveFolderTreeLogic.listDirectChildren(activeFolderId, snapshot.notes, workspaceState.filterCategory)
    }
    val importedList = remember(snapshot.notes, workspaceState.filterCategory) {
        DriveFolderTreeLogic.listImportedMaterials(snapshot.notes, workspaceState.filterCategory)
    }
    val searchHits = remember(
        snapshot.notes, workspaceState.searchQuery, workspaceState.filterCategory,
        workspaceState.searchMode, workspaceState.fullTextHitIds, foldersById, rootId
    ) {
        if (!searchActive) emptyList()
        else DriveScopedSearchLogic.searchKnownItems(
            snapshot.notes, workspaceState.searchQuery, workspaceState.filterCategory,
            workspaceState.searchMode, workspaceState.fullTextHitIds, foldersById, rootId
        )
    }
    val siblingFolderNames = remember(directoryListing.subfolders) { directoryListing.subfolders.map { it.title } }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("notes_screen_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "section_switch_and_actions") {
            NotesSectionHeaderBar(
                workspaceState = workspaceState,
                gwsConnected = gwsConnected,
                activeFolderId = activeFolderId,
                onSelectSectionTab = onSelectSectionTab,
                onNewSubfolder = { showCreateFolderDialog = true },
                onOpenCreateBoard = onOpenCreateBoard,
                onRefreshCurrentFolder = onRefreshCurrentFolder,
                onLaunchPickerImport = onLaunchPickerImport
            )
        }

        if (!gwsConnected || workspaceState.rootStatus is RootFolderStatus.AuthExpired ||
            workspaceState.rootStatus is RootFolderStatus.OfflineOrError ||
            workspaceState.rootStatus is RootFolderStatus.MissingNeedsRecovery ||
            !workspaceState.bannerMessage.isNullOrBlank()
        ) {
            item(key = "drive_status_banner") {
                DriveRootAndErrorBanner(
                    gwsConnected = gwsConnected,
                    rootStatus = workspaceState.rootStatus,
                    recoveryBoardState = recoveryBoardState,
                    bannerMessage = workspaceState.bannerMessage,
                    onConnectGws = onConnectGws,
                    onRefreshRoot = onRefreshRoot,
                    onRecoveryStep = onRecoveryStep,
                    onRecoverMissingRoot = onRecoverMissingRoot
                )
            }
        }

        if (workspaceState.sectionTab == NotesSectionTab.FOLDERS && !searchActive && workspaceState.rootStatus is RootFolderStatus.Ready) {
            item(key = "breadcrumbs") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    breadcrumbs.forEachIndexed { idx, seg ->
                        val isLast = idx == breadcrumbs.lastIndex
                        Text(
                            text = seg.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                            color = if (isLast) MaterialTheme.colorScheme.onSurface else lpColors.noteAccent,
                            modifier = Modifier.clickable(enabled = !isLast) { onOpenFolder(seg.folderId) }.padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                        if (!isLast) Text("/", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item(key = "search_and_category") {
            NotesSearchAndFilterBar(
                workspaceState = workspaceState,
                searchActive = searchActive,
                onSearchQueryChange = onSearchQueryChange,
                onSearchModeChange = onSearchModeChange,
                onFilterCategoryChange = onFilterCategoryChange
            )
        }

        when {
            searchActive -> {
                if (searchHits.isEmpty()) {
                    item(key = "empty_search") {
                        EmptyStateCard(
                            icon = Icons.Filled.Search,
                            accentColor = lpColors.noteAccent,
                            title = "一致する資料がありません",
                            subtitle = "検索対象はLinkPlanフォルダ内と取り込んだ資料のみです。",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    items(searchHits, key = { "hit_${it.note.id}" }) { hit ->
                        val note = hit.note
                        val loc = if (hit.matchedByBodyFullText) "${hit.locationLabel}・本文一致" else hit.locationLabel
                        DriveWorkspaceFileRow(
                            note = note, locationLabel = loc, linkedItems = snapshot.linkedItemsFor(EntityType.NOTE, note.id),
                            gwsAuthHeader = gwsAuthHeader,
                            onOpen = {
                                if (note.noteFormat.isTextEditableNote) onOpenTextEditor(note)
                                else onOpenMediaPreview(DriveDomainLogic.noteToUnified(note, loc))
                            },
                            onTogglePin = { onTogglePin(note) }, onRename = { renameTarget = note }, onMove = { onOpenMoveDialog(note) },
                            onExportPdf = if (note.noteFormat.isTextEditableNote && !hit.v2Meta.isBrokenOrInaccessible) ({ onExportMemoToPdf(note) }) else null,
                            onOpenInDrive = note.gwsWebViewLink?.let { url -> ({ onOpenInDrive(url) }) },
                            onDeleteOrRemoveRef = { deleteTarget = note }, onLinkedItemClick = onLinkedItemClick
                        )
                    }
                }
            }
            workspaceState.sectionTab == NotesSectionTab.IMPORTED -> {
                if (importedList.isEmpty()) {
                    item(key = "empty_imported") {
                        EmptyStateCard(
                            icon = Icons.Filled.FolderOpen,
                            accentColor = lpColors.noteAccent,
                            title = "取り込んだ資料はまだありません",
                            subtitle = "「Driveからファイルを取り込む」を使うと、元のDriveフォルダを動かさずにリンクやプレビューができます。",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    items(importedList, key = { "imp_${it.id}" }) { note ->
                        DriveWorkspaceFileRow(
                            note = note, locationLabel = "取り込んだ資料", linkedItems = snapshot.linkedItemsFor(EntityType.NOTE, note.id),
                            gwsAuthHeader = gwsAuthHeader,
                            onOpen = {
                                if (note.noteFormat.isTextEditableNote) onOpenTextEditor(note)
                                else onOpenMediaPreview(DriveDomainLogic.noteToUnified(note, "取り込んだ資料"))
                            },
                            onTogglePin = { onTogglePin(note) }, onRename = {}, onMove = {},
                            onExportPdf = if (note.noteFormat.isTextEditableNote && note.v2Meta?.isBrokenOrInaccessible != true) ({ onExportMemoToPdf(note) }) else null,
                            onOpenInDrive = note.gwsWebViewLink?.let { url -> ({ onOpenInDrive(url) }) },
                            onDeleteOrRemoveRef = { deleteTarget = note }, onLinkedItemClick = onLinkedItemClick
                        )
                    }
                }
            }
            else -> {
                if (directoryListing.subfolders.isNotEmpty()) {
                    items(directoryListing.subfolders, key = { "dir_${it.id}" }) { folderNote ->
                        val fid = folderNote.gwsFileId.orEmpty()
                        val directChildCount = remember(snapshot.notes, fid) {
                            snapshot.notes.count { it.v2Meta?.parentFolderId == fid && it.v2Meta?.isActiveInListing == true }
                        }
                        ManagedFolderRow(
                            folderNote = folderNote, childCount = directChildCount,
                            onOpen = { if (fid.isNotBlank()) onOpenFolder(fid) },
                            onRename = { renameTarget = folderNote }, onMove = { onOpenMoveDialog(folderNote) },
                            onDelete = { deleteTarget = folderNote }
                        )
                    }
                }
                if (directoryListing.files.isNotEmpty()) {
                    items(directoryListing.files, key = { "file_${it.id}" }) { note ->
                        val locPath = remember(rootId, activeFolderId, foldersById) {
                            DriveFolderTreeLogic.formatFolderPath(rootId, folderId = activeFolderId, foldersById = foldersById)
                        }
                        DriveWorkspaceFileRow(
                            note = note, locationLabel = locPath, linkedItems = snapshot.linkedItemsFor(EntityType.NOTE, note.id),
                            gwsAuthHeader = gwsAuthHeader,
                            onOpen = {
                                if (note.noteFormat.isTextEditableNote) onOpenTextEditor(note)
                                else onOpenMediaPreview(DriveDomainLogic.noteToUnified(note, locPath))
                            },
                            onTogglePin = { onTogglePin(note) }, onRename = { renameTarget = note }, onMove = { onOpenMoveDialog(note) },
                            onExportPdf = if (note.noteFormat.isTextEditableNote && note.v2Meta?.isBrokenOrInaccessible != true) ({ onExportMemoToPdf(note) }) else null,
                            onOpenInDrive = note.gwsWebViewLink?.let { url -> ({ onOpenInDrive(url) }) },
                            onDeleteOrRemoveRef = { deleteTarget = note }, onLinkedItemClick = onLinkedItemClick
                        )
                    }
                }
                if (directoryListing.subfolders.isEmpty() && directoryListing.files.isEmpty()) {
                    item(key = "empty_dir") {
                        EmptyStateCard(
                            icon = Icons.Filled.FolderOpen,
                            accentColor = lpColors.noteAccent,
                            title = if (workspaceState.filterCategory == NoteFilterCategory.ALL) "このフォルダは空です" else "${workspaceState.filterCategory.displayLabel}はまだありません",
                            subtitle = "「新規フォルダ」や「資料を追加・作成」からGoogleドキュメント、Markdown、写真、PDFを追加できます。",
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog && activeFolderId.isNotBlank()) {
        CreateSubfolderDialog(
            parentFolderName = DriveFolderTreeLogic.formatFolderPath(rootId, folderId = activeFolderId, foldersById = foldersById),
            onCreate = { name -> onCreateSubfolder(activeFolderId, name, siblingFolderNames) },
            onDismiss = { showCreateFolderDialog = false }
        )
    }
    renameTarget?.let { target ->
        RenameEntryDialog(entry = target, onRename = { next -> onRenameEntry(target, next, siblingFolderNames) }, onDismiss = { renameTarget = null })
    }
    deleteTarget?.let { target ->
        DeleteEntryConfirmDialog(target, snapshot.notes, snapshot.links, onConfirmDelete = { onDeleteEntry(target) }, onDismiss = { deleteTarget = null })
    }
    moveDialogState?.let { mvState ->
        MoveEntryFolderDialog(mvState, rootId, foldersById, onSelectMoveTargetParent, onConfirmMove, onDismissMoveDialog)
    }
}
