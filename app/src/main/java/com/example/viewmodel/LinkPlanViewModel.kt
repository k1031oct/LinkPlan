package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.WorkspaceRepository
import com.example.data.gws.GwsSyncService
import com.example.data.map.PlaceGeocodingRepository
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.GwsSyncState
import com.example.model.LinkedItemSummary
import com.example.model.NoteItem
import com.example.model.PlaceSearchResult
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface WorkspaceUiState {
    data object Loading : WorkspaceUiState
    data class Ready(val snapshot: WorkspaceSnapshot) : WorkspaceUiState
    data class Error(val message: String) : WorkspaceUiState
}

data class WorkspaceSnapshot(
    val events: List<ScheduleEvent> = emptyList(),
    val tasks: List<TaskItem> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val places: List<SavedPlace> = emptyList(),
    val links: List<EntityLink> = emptyList()
) {
    fun linkedItemsFor(type: EntityType, id: String): List<LinkedItemSummary> {
        if (id.isBlank()) return emptyList()
        val timeFmt = SimpleDateFormat("M/d HH:mm", Locale.JAPAN)
        val dateFmt = SimpleDateFormat("M/d", Locale.JAPAN)
        return links.mapNotNull { link ->
            val other = link.otherEnd(type, id) ?: return@mapNotNull null
            val (otherType, otherId) = other
            when (otherType) {
                EntityType.EVENT -> events.firstOrNull { it.id == otherId }?.let { evt ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.EVENT,
                        entityId = evt.id,
                        title = evt.title,
                        subtitle = if (evt.allDay) {
                            "${dateFmt.format(Date(evt.startEpochMillis))} 終日"
                        } else {
                            timeFmt.format(Date(evt.startEpochMillis))
                        }
                    )
                }
                EntityType.TASK -> tasks.firstOrNull { it.id == otherId }?.let { task ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.TASK,
                        entityId = task.id,
                        title = task.title,
                        subtitle = if (task.completed) "完了済み" else task.dueEpochMillis?.let {
                            "期限 ${dateFmt.format(Date(it))}"
                        } ?: "優先度: ${task.priorityEnum.displayLabel}"
                    )
                }
                EntityType.NOTE -> notes.firstOrNull { it.id == otherId }?.let { note ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.NOTE,
                        entityId = note.id,
                        title = note.title,
                        subtitle = note.content.lineSequence().firstOrNull()?.take(40)?.ifBlank { "メモ" } ?: "メモ"
                    )
                }
                EntityType.PLACE -> places.firstOrNull { it.id == otherId }?.let { place ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.PLACE,
                        entityId = place.id,
                        title = place.name,
                        subtitle = place.address.ifBlank { place.categoryEnum.displayLabel }
                    )
                }
            }
        }
    }

    fun linkCountFor(type: EntityType, id: String): Int {
        if (id.isBlank()) return 0
        return links.count { it.connects(type, id) }
    }
}

class LinkPlanViewModel(
    private val repository: WorkspaceRepository,
    private val gwsSyncService: GwsSyncService,
    private val geocodingRepository: PlaceGeocodingRepository,
    val currentUserId: String
) : ViewModel() {

    val uiState: StateFlow<WorkspaceUiState> = combine(
        repository.observeEvents(currentUserId),
        repository.observeTasks(currentUserId),
        repository.observeNotes(currentUserId),
        repository.observePlaces(currentUserId),
        repository.observeLinks(currentUserId)
    ) { events, tasks, notes, places, links ->
        WorkspaceUiState.Ready(
            WorkspaceSnapshot(
                events = events,
                tasks = tasks,
                notes = notes,
                places = places,
                links = links
            )
        ) as WorkspaceUiState
    }.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing workspace data", rootError)
        emit(WorkspaceUiState.Error(rootError.localizedMessage ?: "データの読み込みに失敗しました。"))
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = WorkspaceUiState.Loading
    )

    // Kept strictly in memory (never written to plaintext storage or logged)
    private var gwsAccessToken: String? = null

    private val _gwsSyncState = MutableStateFlow(GwsSyncState())
    val gwsSyncState: StateFlow<GwsSyncState> = _gwsSyncState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _searchResults = MutableStateFlow<List<PlaceSearchResult>>(emptyList())
    val searchResults: StateFlow<List<PlaceSearchResult>> = _searchResults.asStateFlow()

    private val _isSearchingPlaces = MutableStateFlow(false)
    val isSearchingPlaces: StateFlow<Boolean> = _isSearchingPlaces.asStateFlow()

    private val _pendingDroppedPin = MutableStateFlow<PlaceSearchResult?>(null)
    val pendingDroppedPin: StateFlow<PlaceSearchResult?> = _pendingDroppedPin.asStateFlow()

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    private fun currentSnapshot(): WorkspaceSnapshot =
        (uiState.value as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()

    // --- GOOGLE WORKSPACE OAUTH & TWO-WAY SYNC ---

    fun onGwsAuthorized(accessToken: String, triggerSync: Boolean = true) {
        gwsAccessToken = accessToken
        _gwsSyncState.update {
            it.copy(
                connected = true,
                errorMessage = null,
                statusMessage = "Google Workspaceと連携しました"
            )
        }
        if (triggerSync) {
            syncNowWithGws()
        }
    }

    fun onGwsAuthError(message: String) {
        _gwsSyncState.update {
            it.copy(
                syncing = false,
                errorMessage = message
            )
        }
        _snackbarMessage.value = message
    }

    fun syncNowWithGws() {
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            _snackbarMessage.value = "先にGoogle Workspace連携を許可してください。"
            return
        }
        viewModelScope.launch {
            _gwsSyncState.update {
                it.copy(syncing = true, errorMessage = null, statusMessage = "GWSからデータを読み込み中…")
            }
            val snap = currentSnapshot()
            val result = gwsSyncService.syncAllFromGws(
                userId = currentUserId,
                accessToken = token,
                existingEvents = snap.events,
                existingTasks = snap.tasks,
                existingNotes = snap.notes
            )
            result.fold(
                onSuccess = { summary ->
                    _gwsSyncState.update {
                        it.copy(
                            connected = true,
                            syncing = false,
                            lastSyncMillis = System.currentTimeMillis(),
                            calendarCount = summary.calendarSynced,
                            tasksCount = summary.tasksSynced,
                            driveNotesCount = summary.driveNotesSynced,
                            statusMessage = "同期完了: 予定${summary.calendarSynced}件 / タスク${summary.tasksSynced}件 / Driveメモ${summary.driveNotesSynced}件",
                            errorMessage = null
                        )
                    }
                    _snackbarMessage.value = "Google Workspaceとの同期が完了しました"
                },
                onFailure = { err ->
                    val errMsg = err.localizedMessage ?: "同期中にエラーが発生しました。"
                    val tokenExpired = errMsg.contains("401") || errMsg.contains("403")
                    if (tokenExpired) {
                        gwsAccessToken = null
                    }
                    _gwsSyncState.update {
                        it.copy(
                            connected = !tokenExpired,
                            syncing = false,
                            errorMessage = errMsg,
                            statusMessage = null
                        )
                    }
                    _snackbarMessage.value = "GWS同期エラー: $errMsg"
                }
            )
        }
    }

    // --- SCHEDULE EVENTS ---

    fun saveEvent(
        event: ScheduleEvent,
        syncToGws: Boolean = true,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            var toSave = event
            val token = gwsAccessToken
            if (syncToGws && !token.isNullOrBlank()) {
                val gwsResult = gwsSyncService.pushEventToGws(token, event)
                gwsResult.onSuccess { synced -> toSave = synced }
                    .onFailure { err ->
                        _snackbarMessage.value = "クラウド保存済み（Googleカレンダー反映エラー: ${err.localizedMessage}）"
                    }
            }
            repository.saveEvent(currentUserId, toSave).fold(
                onSuccess = { savedId ->
                    val placeId = toSave.placeId
                    if (!placeId.isNullOrBlank()) {
                        repository.createLink(
                            currentUserId,
                            EntityType.EVENT,
                            savedId,
                            EntityType.PLACE,
                            placeId
                        )
                    }
                    if (_snackbarMessage.value == null) {
                        _snackbarMessage.value = if (toSave.isSyncedWithGws) {
                            "予定をGoogleカレンダーとクラウドに保存しました"
                        } else {
                            "予定を保存しました"
                        }
                    }
                    onSaved(savedId)
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "予定の保存に失敗しました。"
                }
            )
        }
    }

    fun deleteEvent(event: ScheduleEvent) {
        viewModelScope.launch {
            val token = gwsAccessToken
            if (event.isSyncedWithGws && !token.isNullOrBlank()) {
                gwsSyncService.deleteEventFromGws(token, event)
            }
            cleanupLinksFor(EntityType.EVENT, event.id)
            repository.deleteEvent(currentUserId, event.id).fold(
                onSuccess = { _snackbarMessage.value = "予定を削除しました" },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "予定の削除に失敗しました。" }
            )
        }
    }

    fun attachPlaceToEvent(event: ScheduleEvent, place: SavedPlace) {
        viewModelScope.launch {
            var updatedEvent = event.copy(
                locationName = place.name,
                locationAddress = place.address,
                latitude = place.latitude,
                longitude = place.longitude,
                placeId = place.id
            )
            val token = gwsAccessToken
            if (updatedEvent.isSyncedWithGws && !token.isNullOrBlank()) {
                gwsSyncService.pushEventToGws(token, updatedEvent)
                    .onSuccess { updatedEvent = it }
            }
            repository.attachPlaceToEvent(currentUserId, event.id, place).fold(
                onSuccess = {
                    if (place.id.isNotBlank()) {
                        repository.createLink(
                            currentUserId,
                            EntityType.EVENT,
                            event.id,
                            EntityType.PLACE,
                            place.id
                        )
                    }
                    _snackbarMessage.value = "「${place.name}」を予定「${event.title}」の場所に設定しました"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "場所の設定に失敗しました。"
                }
            )
        }
    }

    // --- TASKS ---

    fun saveTask(
        task: TaskItem,
        syncToGws: Boolean = true,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            var toSave = task
            val token = gwsAccessToken
            if (syncToGws && !token.isNullOrBlank()) {
                val gwsResult = gwsSyncService.pushTaskToGws(token, task)
                gwsResult.onSuccess { synced -> toSave = synced }
                    .onFailure { err ->
                        _snackbarMessage.value = "クラウド保存済み（Googleタスク反映エラー: ${err.localizedMessage}）"
                    }
            }
            repository.saveTask(currentUserId, toSave).fold(
                onSuccess = { savedId ->
                    val placeId = toSave.placeId
                    if (!placeId.isNullOrBlank()) {
                        repository.createLink(
                            currentUserId,
                            EntityType.TASK,
                            savedId,
                            EntityType.PLACE,
                            placeId
                        )
                    }
                    if (_snackbarMessage.value == null) {
                        _snackbarMessage.value = if (toSave.isSyncedWithGws) {
                            "タスクをGoogleタスクとクラウドに保存しました"
                        } else {
                            "タスクを保存しました"
                        }
                    }
                    onSaved(savedId)
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "タスクの保存に失敗しました。"
                }
            )
        }
    }

    fun toggleTaskCompleted(task: TaskItem) {
        val nextCompleted = !task.completed
        viewModelScope.launch {
            repository.toggleTaskCompleted(currentUserId, task.id, nextCompleted).fold(
                onSuccess = {
                    val token = gwsAccessToken
                    if (task.isSyncedWithGws && !token.isNullOrBlank()) {
                        gwsSyncService.pushTaskToGws(token, task.copy(completed = nextCompleted))
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "タスク状態の更新に失敗しました。"
                }
            )
        }
    }

    fun deleteTask(task: TaskItem) {
        viewModelScope.launch {
            val token = gwsAccessToken
            if (task.isSyncedWithGws && !token.isNullOrBlank()) {
                gwsSyncService.deleteTaskFromGws(token, task)
            }
            cleanupLinksFor(EntityType.TASK, task.id)
            repository.deleteTask(currentUserId, task.id).fold(
                onSuccess = { _snackbarMessage.value = "タスクを削除しました" },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "タスクの削除に失敗しました。" }
            )
        }
    }

    // --- NOTES ---

    fun saveNote(
        note: NoteItem,
        syncToGws: Boolean = true,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            var toSave = note
            val token = gwsAccessToken
            if (syncToGws && !token.isNullOrBlank()) {
                val gwsResult = gwsSyncService.pushNoteToGws(token, note)
                gwsResult.onSuccess { synced -> toSave = synced }
                    .onFailure { err ->
                        _snackbarMessage.value = "クラウド保存済み（Googleドライブ反映エラー: ${err.localizedMessage}）"
                    }
            }
            repository.saveNote(currentUserId, toSave).fold(
                onSuccess = { savedId ->
                    if (_snackbarMessage.value == null) {
                        _snackbarMessage.value = if (toSave.isSyncedWithGws) {
                            "メモをGoogleドライブとクラウドに保存しました"
                        } else {
                            "メモを保存しました"
                        }
                    }
                    onSaved(savedId)
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "メモの保存に失敗しました。"
                }
            )
        }
    }

    fun toggleNotePinned(note: NoteItem) {
        viewModelScope.launch {
            repository.toggleNotePinned(currentUserId, note.id, !note.pinned).onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "ピン留め更新に失敗しました。"
            }
        }
    }

    fun deleteNote(note: NoteItem) {
        viewModelScope.launch {
            val token = gwsAccessToken
            if (note.isSyncedWithGws && !token.isNullOrBlank()) {
                gwsSyncService.trashNoteInGws(token, note)
            }
            cleanupLinksFor(EntityType.NOTE, note.id)
            repository.deleteNote(currentUserId, note.id).fold(
                onSuccess = { _snackbarMessage.value = "メモを削除しました" },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "メモの削除に失敗しました。" }
            )
        }
    }

    // --- SAVED PLACES & MAP GEOCODING ---

    fun savePlace(place: SavedPlace, onSaved: (String) -> Unit = {}) {
        viewModelScope.launch {
            repository.savePlace(currentUserId, place).fold(
                onSuccess = { savedId ->
                    _snackbarMessage.value = "場所「${place.name}」を保存しました"
                    onSaved(savedId)
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "場所の保存に失敗しました。"
                }
            )
        }
    }

    fun deletePlace(place: SavedPlace) {
        viewModelScope.launch {
            cleanupLinksFor(EntityType.PLACE, place.id)
            repository.deletePlace(currentUserId, place.id).fold(
                onSuccess = { _snackbarMessage.value = "保存場所を削除しました" },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "場所の削除に失敗しました。" }
            )
        }
    }

    fun searchPlaces(query: String) {
        if (query.isBlank()) {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _isSearchingPlaces.value = true
            geocodingRepository.search(query).fold(
                onSuccess = { _searchResults.value = it },
                onFailure = { err ->
                    _snackbarMessage.value = "場所検索エラー: ${err.localizedMessage ?: "ネットワークを確認してください"}"
                }
            )
            _isSearchingPlaces.value = false
        }
    }

    fun clearSearchResults() {
        _searchResults.value = emptyList()
    }

    fun dropPinAt(latitude: Double, longitude: Double) {
        _pendingDroppedPin.value = PlaceSearchResult(
            displayName = "住所を取得中…",
            shortName = "%.4f, %.4f".format(latitude, longitude),
            latitude = latitude,
            longitude = longitude
        )
        viewModelScope.launch {
            geocodingRepository.reverse(latitude, longitude).onSuccess { result ->
                _pendingDroppedPin.value = result
            }
        }
    }

    fun clearDroppedPin() {
        _pendingDroppedPin.value = null
    }

    // --- SEAMLESS BIDIRECTIONAL LINKING ---

    fun linkEntities(
        sourceType: EntityType,
        sourceId: String,
        targetType: EntityType,
        targetId: String
    ) {
        viewModelScope.launch {
            repository.createLink(currentUserId, sourceType, sourceId, targetType, targetId).fold(
                onSuccess = {
                    // When linking a SavedPlace to a ScheduleEvent, also populate the event's location!
                    val snap = currentSnapshot()
                    if (sourceType == EntityType.EVENT && targetType == EntityType.PLACE) {
                        val evt = snap.events.firstOrNull { it.id == sourceId }
                        val place = snap.places.firstOrNull { it.id == targetId }
                        if (evt != null && place != null && evt.locationName.isNullOrBlank()) {
                            attachPlaceToEvent(evt, place)
                            return@fold
                        }
                    } else if (sourceType == EntityType.PLACE && targetType == EntityType.EVENT) {
                        val evt = snap.events.firstOrNull { it.id == targetId }
                        val place = snap.places.firstOrNull { it.id == sourceId }
                        if (evt != null && place != null && evt.locationName.isNullOrBlank()) {
                            attachPlaceToEvent(evt, place)
                            return@fold
                        }
                    }
                    _snackbarMessage.value = "${sourceType.displayLabel}と${targetType.displayLabel}をリンクしました"
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "リンクの作成に失敗しました。"
                }
            )
        }
    }

    fun unlinkEntities(linkId: String) {
        viewModelScope.launch {
            repository.deleteLink(currentUserId, linkId).fold(
                onSuccess = { _snackbarMessage.value = "リンクを解除しました" },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "リンク解除に失敗しました。" }
            )
        }
    }

    private suspend fun cleanupLinksFor(type: EntityType, id: String) {
        val snap = currentSnapshot()
        snap.links.filter { it.connects(type, id) }.forEach { link ->
            if (link.id.isNotBlank()) {
                repository.deleteLink(currentUserId, link.id)
            }
        }
    }

    companion object {
        private const val TAG = "LinkPlanVM"
    }
}
