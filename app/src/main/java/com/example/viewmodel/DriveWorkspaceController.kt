package com.example.viewmodel

import android.content.Context
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.LinkPlanDriveRepository
import com.example.data.gws.NoteBodyLoadState
import com.example.data.gws.isHttpUnauthorized401
import com.example.model.DriveCreationBoardState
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
    internal var rootVerifyJob: Job? = null
    private var fullTextSearchJob: Job? = null

    internal val _workspaceState = MutableStateFlow(DriveWorkspaceUiState())
    val workspaceState: StateFlow<DriveWorkspaceUiState> = _workspaceState.asStateFlow()

    internal val _creationBoardState = MutableStateFlow(DriveCreationBoardState())
    val creationBoardState: StateFlow<DriveCreationBoardState> = _creationBoardState.asStateFlow()

    internal val _rootRecoveryState = MutableStateFlow(RootRecoveryBoardState())
    val rootRecoveryState: StateFlow<RootRecoveryBoardState> = _rootRecoveryState.asStateFlow()

    internal val _noteBodyState = MutableStateFlow<NoteBodyLoadState>(NoteBodyLoadState.Idle)
    val noteBodyState: StateFlow<NoteBodyLoadState> = _noteBodyState.asStateFlow()

    internal val _moveDialogState = MutableStateFlow<FolderMoveDialogState?>(null)
    val moveDialogState: StateFlow<FolderMoveDialogState?> = _moveDialogState.asStateFlow()

    internal val _mediaPreviewState = MutableStateFlow<MediaPreviewUiState?>(null)
    val mediaPreviewState: StateFlow<MediaPreviewUiState?> = _mediaPreviewState.asStateFlow()

    fun verifyAndOpenRootIfNeeded(notes: List<NoteItem>, links: List<EntityLink>) {
        if (_workspaceState.value.rootStatus is RootFolderStatus.Ready) return
        verifyAndOpenRoot(notes, links)
    }

    fun verifyAndOpenRoot(notes: List<NoteItem>, links: List<EntityLink>) =
        DriveWorkspaceRootOps.verifyAndOpenRoot(this, notes, links)

    fun advanceRootRecoveryStep(stepIndex: Int) {
        _rootRecoveryState.update { it.copy(activeStepIndex = stepIndex.coerceIn(0, 1), errorMessage = null) }
    }

    fun recoverMissingRoot(notes: List<NoteItem>, links: List<EntityLink>) =
        DriveWorkspaceRootOps.recoverMissingRoot(this, notes, links)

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

    internal suspend fun refreshFolderChildrenInternal(
        token: String,
        folderId: String,
        notes: List<NoteItem>,
        links: List<EntityLink>
    ) {
        if (folderId.isBlank()) return
        _workspaceState.update { it.copy(isRefreshingFolder = true, bannerMessage = null) }
        driveRepository.refreshFolderChildren(currentUserId, token, folderId, notes, links).fold(
            onSuccess = { res ->
                _workspaceState.update { it.copy(isRefreshingFolder = false, bannerMessage = res.warningMessage) }
            },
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
                fullTextHitIds = if (query.isBlank()) emptySet() else it.fullTextHitIds,
                isFullTextTruncated = false
            )
        }
        triggerScopedFullTextIfActive(query, _workspaceState.value.searchMode, allNotes)
    }

    fun setSearchMode(mode: NoteSearchScopeMode, allNotes: List<NoteItem>) {
        _workspaceState.update {
            it.copy(
                searchMode = mode,
                fullTextHitIds = if (mode == NoteSearchScopeMode.FILENAME_ONLY) emptySet() else it.fullTextHitIds,
                isFullTextTruncated = false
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
            _workspaceState.update { it.copy(isSearchingFullText = false, isFullTextTruncated = false) }
            return
        }
        val token = getAccessToken() ?: return
        val knownIds = DriveScopedSearchLogic.buildSearchableFileIds(allNotes)
        if (knownIds.isEmpty()) return

        fullTextSearchJob = scope.launch {
            delay(280L)
            _workspaceState.update { it.copy(isSearchingFullText = true, isFullTextTruncated = false) }
            driveRepository.queryScopedFullTextIds(token, query, knownIds).fold(
                onSuccess = { res ->
                    _workspaceState.update { st ->
                        if (st.searchQuery == query && st.searchMode == mode) {
                            st.copy(
                                fullTextHitIds = res.matchedIds,
                                isFullTextTruncated = res.isTruncated,
                                isSearchingFullText = false
                            )
                        } else st
                    }
                },
                onFailure = {
                    _workspaceState.update { it.copy(isSearchingFullText = false, isFullTextTruncated = false) }
                }
            )
        }
    }

    fun createSubfolder(parentId: String, rawName: String, siblingFolderNames: Collection<String>, onDone: (NoteItem) -> Unit = {}) =
        DriveWorkspaceMutationOps.createSubfolder(this, parentId, rawName, siblingFolderNames, onDone)

    fun renameEntry(note: NoteItem, newName: String, siblingFolderNames: Collection<String> = emptyList()) =
        DriveWorkspaceMutationOps.renameEntry(this, note, newName, siblingFolderNames)

    fun openMoveDialog(note: NoteItem) = DriveWorkspaceMutationOps.openMoveDialog(this, note)

    fun selectMoveTargetParent(folderId: String) {
        _moveDialogState.update { it?.copy(selectedParentId = folderId, errorMessage = null) }
    }

    fun dismissMoveDialog() {
        _moveDialogState.value = null
    }

    fun confirmMove(allNotes: List<NoteItem>) = DriveWorkspaceMutationOps.confirmMove(this, allNotes)

    fun deleteEntry(note: NoteItem, allNotes: List<NoteItem>, allLinks: List<EntityLink>) =
        DriveWorkspaceMutationOps.deleteEntry(this, note, allNotes, allLinks)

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

    fun loadNoteBodyForEdit(note: NoteItem) = DriveWorkspaceEditorOps.loadNoteBodyForEdit(this, note)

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
