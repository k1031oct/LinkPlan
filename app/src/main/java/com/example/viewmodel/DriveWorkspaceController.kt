package com.example.viewmodel

import android.content.Context
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.LinkPlanDriveRepository
import com.example.data.gws.NoteBodyLoadState
import com.example.data.gws.isHttpUnauthorized401
import com.example.model.DriveCreationBoardState
import com.example.model.DriveEntryKind
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveScopedSearchLogic
import com.example.model.EntityLink
import com.example.model.FolderCreateAttribute
import com.example.model.ManagedFolderNode
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.RootFolderStatus
import com.example.model.UnifiedNoteListItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

/**
 * Coordinates the `drive.file` folder workspace UI state, Fixed-Board creation flow,
 * Picker imports, scoped search (`FILENAME_ONLY` vs `FILENAME_AND_BODY`), live Drive body
 * loading/saving, and media preview verification.
 */
class DriveWorkspaceController(
    internal val currentUserId: String,
    internal val driveRepository: LinkPlanDriveRepository,
    internal val noteBodyManager: DriveNoteBodyManager,
    internal val scope: CoroutineScope,
    internal val getAccessToken: () -> String?,
    internal val onAuthExpired: (String) -> Unit,
    internal val onMessage: (String) -> Unit
) {
    internal val executor = DriveCreationBoardExecutor(currentUserId, driveRepository, noteBodyManager)
    internal val boardMutex = Mutex()
    private var rootVerifyJob: Job? = null
    private var fullTextSearchJob: Job? = null

    internal val _workspaceState = MutableStateFlow(DriveWorkspaceUiState())
    val workspaceState: StateFlow<DriveWorkspaceUiState> = _workspaceState.asStateFlow()

    internal val _creationBoardState = MutableStateFlow(DriveCreationBoardState())
    val creationBoardState: StateFlow<DriveCreationBoardState> = _creationBoardState.asStateFlow()

    private val _rootRecoveryState = MutableStateFlow(RootRecoveryBoardState())
    val rootRecoveryState: StateFlow<RootRecoveryBoardState> = _rootRecoveryState.asStateFlow()

    internal val _noteBodyState = MutableStateFlow<NoteBodyLoadState>(NoteBodyLoadState.Idle)
    val noteBodyState: StateFlow<NoteBodyLoadState> = _noteBodyState.asStateFlow()

    private val _moveDialogState = MutableStateFlow<FolderMoveDialogState?>(null)
    val moveDialogState: StateFlow<FolderMoveDialogState?> = _moveDialogState.asStateFlow()

    internal val _mediaPreviewState = MutableStateFlow<MediaPreviewUiState?>(null)
    val mediaPreviewState: StateFlow<MediaPreviewUiState?> = _mediaPreviewState.asStateFlow()

    fun verifyAndOpenRootIfNeeded(notes: List<NoteItem>, links: List<EntityLink>) {
        if (_workspaceState.value.rootStatus is RootFolderStatus.Ready) return
        verifyAndOpenRoot(notes, links)
    }

    fun verifyAndOpenRoot(notes: List<NoteItem>, links: List<EntityLink>) {
        val token = getAccessToken()
        if (token.isNullOrBlank()) {
            _workspaceState.update { it.copy(rootStatus = RootFolderStatus.NotConnected) }
            return
        }
        rootVerifyJob?.cancel()
        _workspaceState.update { it.copy(rootStatus = RootFolderStatus.Checking, bannerMessage = null) }
        rootVerifyJob = scope.launch {
            val status = driveRepository.ensureOrVerifyRootFolder(currentUserId, token)
            when (status) {
                is RootFolderStatus.Ready -> {
                    val existingFolders = DriveFolderTreeLogic.buildFoldersById(notes)
                    val curId = _workspaceState.value.currentFolderId
                    val validFolderId = if (curId.isNotBlank() && (curId == status.rootFolderId || curId in existingFolders)) {
                        curId
                    } else {
                        status.rootFolderId
                    }
                    _workspaceState.update {
                        it.copy(rootStatus = status, currentFolderId = validFolderId, bannerMessage = null)
                    }
                    refreshFolderChildrenInternal(token, validFolderId, notes, links)
                }
                is RootFolderStatus.MissingNeedsRecovery -> {
                    _rootRecoveryState.value = RootRecoveryBoardState(activeStepIndex = 0)
                    _workspaceState.update { it.copy(rootStatus = status) }
                }
                is RootFolderStatus.AuthExpired -> {
                    _workspaceState.update { it.copy(rootStatus = status) }
                    onAuthExpired(status.message)
                }
                else -> _workspaceState.update { it.copy(rootStatus = status) }
            }
        }
    }

    fun advanceRootRecoveryStep(stepIndex: Int) {
        _rootRecoveryState.update { it.copy(activeStepIndex = stepIndex.coerceIn(0, 1), errorMessage = null) }
    }

    fun recoverMissingRoot(notes: List<NoteItem>, links: List<EntityLink>) {
        val token = getAccessToken() ?: run {
            _rootRecoveryState.update { it.copy(errorMessage = "Googleアカウントと連携してから再作成してください。") }
            return
        }
        _rootRecoveryState.update { it.copy(isWorking = true, errorMessage = null) }
        scope.launch {
            driveRepository.recreateRootFolderForRecovery(currentUserId, token).fold(
                onSuccess = { ready ->
                    _rootRecoveryState.value = RootRecoveryBoardState()
                    _workspaceState.update {
                        it.copy(rootStatus = ready, currentFolderId = ready.rootFolderId, bannerMessage = null)
                    }
                    refreshFolderChildrenInternal(token, ready.rootFolderId, notes, links)
                    onMessage("新しいLinkPlanルートフォルダを作成しました")
                },
                onFailure = { err ->
                    if (isHttpUnauthorized401(err)) onAuthExpired("認証期限が切れました。再連携してください。")
                    _rootRecoveryState.update {
                        it.copy(isWorking = false, errorMessage = DriveRemoteMapper.friendlyDriveError(err, "ルート復旧に失敗しました。"))
                    }
                }
            )
        }
    }

    fun selectSectionTab(tab: NotesSectionTab) {
        _workspaceState.update { it.copy(sectionTab = tab) }
    }

    fun openFolder(folderId: String, notes: List<NoteItem>, links: List<EntityLink>) {
        _workspaceState.update {
            it.copy(sectionTab = NotesSectionTab.FOLDERS, currentFolderId = folderId, bannerMessage = null)
        }
        val token = getAccessToken() ?: return
        scope.launch { refreshFolderChildrenInternal(token, folderId, notes, links) }
    }

    fun navigateUp(foldersById: Map<String, ManagedFolderNode>, notes: List<NoteItem>, links: List<EntityLink>): Boolean {
        val st = _workspaceState.value
        if (st.sectionTab != NotesSectionTab.FOLDERS) return false
        val rootId = st.effectiveRootFolderId
        val activeId = st.activeFolderId
        if (rootId.isBlank() || activeId.isBlank() || activeId == rootId) return false
        val parentId = foldersById[activeId]?.parentFolderId?.takeIf { it.isNotBlank() } ?: rootId
        openFolder(parentId, notes, links)
        return true
    }

    fun refreshCurrentFolder(notes: List<NoteItem>, links: List<EntityLink>) {
        val token = getAccessToken() ?: return
        val folderId = _workspaceState.value.activeFolderId
        if (folderId.isBlank()) {
            verifyAndOpenRoot(notes, links)
            return
        }
        scope.launch { refreshFolderChildrenInternal(token, folderId, notes, links) }
    }

    private suspend fun refreshFolderChildrenInternal(
        token: String,
        folderId: String,
        notes: List<NoteItem>,
        links: List<EntityLink>
    ) {
        if (folderId.isBlank()) return
        _workspaceState.update { it.copy(isRefreshingFolder = true, bannerMessage = null) }
        driveRepository.refreshFolderChildren(currentUserId, token, folderId, notes, links).fold(
            onSuccess = { _workspaceState.update { it.copy(isRefreshingFolder = false) } },
            onFailure = { err ->
                if (isHttpUnauthorized401(err)) onAuthExpired("認証期限が切れました。再連携してください。")
                _workspaceState.update {
                    it.copy(isRefreshingFolder = false, bannerMessage = DriveRemoteMapper.friendlyDriveError(err, "フォルダ同期に失敗しました。"))
                }
            }
        )
    }

    fun setFilterCategory(category: NoteFilterCategory) {
        _workspaceState.update { it.copy(filterCategory = category) }
    }

    fun setSearchQuery(query: String, allNotes: List<NoteItem>) {
        _workspaceState.update {
            it.copy(
                searchQuery = query,
                fullTextHitIds = if (query.isBlank()) emptySet() else it.fullTextHitIds
            )
        }
        triggerScopedFullTextIfActive(query, _workspaceState.value.searchMode, allNotes)
    }

    fun setSearchMode(mode: NoteSearchScopeMode, allNotes: List<NoteItem>) {
        _workspaceState.update {
            it.copy(
                searchMode = mode,
                fullTextHitIds = if (mode == NoteSearchScopeMode.FILENAME_ONLY) emptySet() else it.fullTextHitIds
            )
        }
        triggerScopedFullTextIfActive(_workspaceState.value.searchQuery, mode, allNotes)
    }

    private fun triggerScopedFullTextIfActive(
        query: String,
        mode: NoteSearchScopeMode,
        allNotes: List<NoteItem>
    ) {
        fullTextSearchJob?.cancel()
        if (mode != NoteSearchScopeMode.FILENAME_AND_BODY || query.isBlank()) {
            _workspaceState.update { it.copy(isSearchingFullText = false) }
            return
        }
        val token = getAccessToken() ?: return
        val knownIds = DriveScopedSearchLogic.buildSearchableFileIds(allNotes)
        if (knownIds.isEmpty()) return

        fullTextSearchJob = scope.launch {
            delay(280L)
            _workspaceState.update { it.copy(isSearchingFullText = true) }
            driveRepository.queryScopedFullTextIds(token, query, knownIds).fold(
                onSuccess = { hits ->
                    _workspaceState.update { st ->
                        if (st.searchQuery == query && st.searchMode == mode) {
                            st.copy(fullTextHitIds = hits, isSearchingFullText = false)
                        } else st
                    }
                },
                onFailure = {
                    _workspaceState.update { it.copy(isSearchingFullText = false) }
                }
            )
        }
    }

    fun createSubfolder(parentId: String, rawName: String, siblingFolderNames: Collection<String>, onDone: (NoteItem) -> Unit = {}) {
        val token = getAccessToken() ?: run { onMessage("Googleアカウントと連携してください。"); return }
        scope.launch {
            driveRepository.createSubfolder(currentUserId, token, parentId, rawName, siblingFolderNames).fold(
                onSuccess = { folder -> onMessage("フォルダ「${folder.title}」を作成しました"); onDone(folder) },
                onFailure = { err -> onMessage(DriveRemoteMapper.friendlyDriveError(err, "フォルダの作成に失敗しました。")) }
            )
        }
    }

    fun renameEntry(note: NoteItem, newName: String, siblingFolderNames: Collection<String> = emptyList()) {
        val token = getAccessToken() ?: run { onMessage("Googleアカウントと連携してください。"); return }
        scope.launch {
            driveRepository.renameEntry(currentUserId, token, note, newName, siblingFolderNames).fold(
                onSuccess = { updated -> onMessage("「${updated.title}」に名前を変更しました") },
                onFailure = { err -> onMessage(DriveRemoteMapper.friendlyDriveError(err, "名前の変更に失敗しました。")) }
            )
        }
    }

    fun openMoveDialog(note: NoteItem) {
        val st = _workspaceState.value
        val defaultParent = note.v2Meta?.parentFolderId ?: st.activeFolderId.ifBlank { st.effectiveRootFolderId }
        _moveDialogState.value = FolderMoveDialogState(targetNote = note, selectedParentId = defaultParent)
    }

    fun selectMoveTargetParent(folderId: String) {
        _moveDialogState.update { it?.copy(selectedParentId = folderId, errorMessage = null) }
    }

    fun dismissMoveDialog() {
        _moveDialogState.value = null
    }

    fun confirmMove(allNotes: List<NoteItem>) {
        val dlg = _moveDialogState.value ?: return
        val token = getAccessToken() ?: run {
            _moveDialogState.update { it?.copy(errorMessage = "Googleアカウントと連携してください。") }
            return
        }
        val rootId = _workspaceState.value.effectiveRootFolderId
        _moveDialogState.update { it?.copy(isMoving = true, errorMessage = null) }
        scope.launch {
            driveRepository.moveEntry(currentUserId, token, dlg.targetNote, dlg.selectedParentId, rootId, allNotes).fold(
                onSuccess = {
                    _moveDialogState.value = null
                    onMessage("「${dlg.targetNote.title}」を移動しました")
                },
                onFailure = { err ->
                    _moveDialogState.update {
                        it?.copy(isMoving = false, errorMessage = DriveRemoteMapper.friendlyDriveError(err, "移動に失敗しました。"))
                    }
                }
            )
        }
    }

    fun deleteEntry(note: NoteItem, allNotes: List<NoteItem>, allLinks: List<EntityLink>) {
        val token = getAccessToken()
        scope.launch {
            driveRepository.trashEntry(currentUserId, token, note, allNotes, allLinks).fold(
                onSuccess = {
                    val msg = if (note.v2Meta?.kind == DriveEntryKind.IMPORTED_FILE) {
                        "「${note.title}」をリンク一覧から外しました（Drive上の元ファイルは削除されません）"
                    } else {
                        "「${note.title}」を削除しました"
                    }
                    onMessage(msg)
                },
                onFailure = { err -> onMessage(DriveRemoteMapper.friendlyDriveError(err, "削除に失敗しました。")) }
            )
        }
    }

    fun onPickerFilesSelected(
        pickerToken: String?,
        fileIds: List<String>,
        existingNotes: List<NoteItem>,
        onImported: (List<NoteItem>) -> Unit = {}
    ) = DriveWorkspaceEditorOps.onPickerFilesSelected(this, pickerToken, fileIds, existingNotes, onImported)

    fun openCreateBoard(folderId: String, foldersById: Map<String, ManagedFolderNode>) =
        DriveWorkspaceEditorOps.openCreateBoard(this, folderId, foldersById)

    fun openMemoToPdfBoard(note: NoteItem, foldersById: Map<String, ManagedFolderNode>) =
        DriveWorkspaceEditorOps.openMemoToPdfBoard(this, note, foldersById)

    fun updateBoard(transform: (DriveCreationBoardState) -> DriveCreationBoardState) {
        _creationBoardState.update(transform)
    }

    fun closeCreateBoard() {
        _creationBoardState.value = DriveCreationBoardState()
    }

    fun executeBoardSave(appContext: Context, allNotes: List<NoteItem>) =
        DriveWorkspaceEditorOps.executeBoardSave(this, appContext, allNotes)

    fun newTextNoteDraft(attribute: FolderCreateAttribute, @Suppress("UNUSED_PARAMETER") targetFolderId: String): NoteItem =
        DriveWorkspaceEditorOps.newTextNoteDraft(this, attribute)

    fun loadNoteBodyForEdit(note: NoteItem) =
        DriveWorkspaceEditorOps.loadNoteBodyForEdit(this, note)

    fun resetNoteBodyState() {
        _noteBodyState.value = NoteBodyLoadState.Idle
    }

    fun saveTextNote(draft: NoteItem, bodyText: String, targetFolderId: String, format: NoteFormat, onSaved: (NoteItem) -> Unit) =
        DriveWorkspaceEditorOps.saveTextNote(this, draft, bodyText, targetFolderId, format, onSaved)

    fun openMediaPreview(appContext: Context, item: UnifiedNoteListItem) =
        DriveWorkspaceEditorOps.openMediaPreview(this, appContext, item)

    fun dismissMediaPreview() {
        _mediaPreviewState.value = null
    }
}
