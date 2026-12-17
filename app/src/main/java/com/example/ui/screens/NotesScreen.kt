package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BoardStepDescriptor
import com.example.model.BoardStepStatus
import com.example.model.DriveDomainLogic
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveScopedSearchLogic
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.RootFolderStatus
import com.example.model.UnifiedNoteListItem
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FixedStepBoard
import com.example.ui.components.MinimalNoteCategoryIndicator
import com.example.ui.components.flatTextFieldColors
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    NotesSectionTab.entries.forEach { tab ->
                        val selected = workspaceState.sectionTab == tab
                        Surface(
                            onClick = { onSelectSectionTab(tab) },
                            shape = RectangleShape,
                            color = if (selected) lpColors.noteAccent else Color.Transparent,
                            modifier = Modifier.weight(1f).height(42.dp).testTag("notes_tab_${tab.name}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) lpColors.onNoteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                if (workspaceState.sectionTab == NotesSectionTab.FOLDERS && workspaceState.rootStatus is RootFolderStatus.Ready) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { showCreateFolderDialog = true },
                            shape = RectangleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(40.dp).testTag("new_subfolder_btn")
                        ) {
                            Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" 新規フォルダ", style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = { onOpenCreateBoard(activeFolderId) },
                            shape = RectangleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(40.dp).testTag("open_create_board_btn")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" 資料を追加・作成", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                        IconButton(onClick = onRefreshCurrentFolder, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Filled.Refresh, contentDescription = "最新のDriveフォルダを反映", modifier = Modifier.size(18.dp))
                        }
                    }
                } else if (workspaceState.sectionTab == NotesSectionTab.IMPORTED && gwsConnected) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onLaunchPickerImport,
                            shape = RectangleShape,
                            modifier = Modifier.weight(1f).height(40.dp).testTag("picker_import_btn")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (workspaceState.isImportingFromPicker) " 取り込み中…" else " Driveからファイルを取り込む",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    value = workspaceState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("LinkPlanフォルダ・取り込んだ資料から検索…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "検索") },
                    singleLine = true,
                    shape = RectangleShape,
                    colors = flatTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("notes_search_input")
                )
                if (searchActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("検索対象: LinkPlan内のみ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(
                                NoteSearchScopeMode.FILENAME_ONLY to "ファイル名",
                                NoteSearchScopeMode.FILENAME_AND_BODY to "本文を含む"
                            ).forEach { (mode, label) ->
                                val active = workspaceState.searchMode == mode
                                Surface(
                                    onClick = { onSearchModeChange(mode) },
                                    shape = RectangleShape,
                                    color = if (active) lpColors.noteAccent else MaterialTheme.colorScheme.surfaceContainer
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) lpColors.onNoteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                MinimalNoteCategoryIndicator(selectedCategory = workspaceState.filterCategory, onSelectCategory = onFilterCategoryChange)
            }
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

@Composable
private fun DriveRootAndErrorBanner(
    gwsConnected: Boolean,
    rootStatus: RootFolderStatus,
    recoveryBoardState: RootRecoveryBoardState,
    bannerMessage: String?,
    onConnectGws: () -> Unit,
    onRefreshRoot: () -> Unit,
    onRecoveryStep: (Int) -> Unit,
    onRecoverMissingRoot: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!gwsConnected) {
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RectangleShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Driveフォルダを使うにはGoogle Workspace連携が必要です", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onConnectGws, shape = RectangleShape) { Text("連携する") }
            }
        }
        when (rootStatus) {
            is RootFolderStatus.AuthExpired -> Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RectangleShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(rootStatus.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                TextButton(onClick = onConnectGws, shape = RectangleShape) { Text("再連携") }
            }
            is RootFolderStatus.OfflineOrError -> Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(rootStatus.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onRefreshRoot, shape = RectangleShape) { Text("再試行") }
            }
            is RootFolderStatus.MissingNeedsRecovery -> {
                val active = recoveryBoardState.activeStepIndex.coerceIn(0, 1)
                val cells = listOf(
                    BoardStepDescriptor(0, "状況の確認", rootStatus.reason, if (active > 0) BoardStepStatus.COMPLETED else BoardStepStatus.ACTIVE),
                    BoardStepDescriptor(1, "LinkPlanルートフォルダ復旧", null, if (active == 1) BoardStepStatus.ACTIVE else BoardStepStatus.UPCOMING)
                )
                FixedStepBoard(steps = cells, jumpEnabled = !recoveryBoardState.isWorking, onJumpToCompletedStep = onRecoveryStep) { idx ->
                    if (idx == 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(rootStatus.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Button(onClick = { onRecoveryStep(1) }, shape = RectangleShape, modifier = Modifier.height(40.dp)) { Text("復旧手順へ進む") }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("既存の他ファイルやゴミ箱データは削除せず、新しい「LinkPlan」ルートフォルダを作成します。", style = MaterialTheme.typography.bodySmall)
                            recoveryBoardState.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            Button(onClick = onRecoverMissingRoot, enabled = !recoveryBoardState.isWorking, shape = RectangleShape, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                                Text(if (recoveryBoardState.isWorking) "作成中…" else "LinkPlanルートフォルダを再作成")
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
        bannerMessage?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RectangleShape).padding(10.dp))
        }
    }
}
