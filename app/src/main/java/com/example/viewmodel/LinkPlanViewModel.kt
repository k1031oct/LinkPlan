package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppThemePreferencesStore
import com.example.data.CalendarPreferencesStore
import com.example.data.CalendarViewModeStore
import com.example.data.DriveFolderPreferencesStore
import com.example.data.NoOpAppThemePreferencesStore
import com.example.data.NoOpCalendarPreferencesStore
import com.example.data.NoOpCalendarViewModeStore
import com.example.data.NoOpDriveFolderPreferencesStore
import com.example.data.NoOpWorkspaceLocalCacheStore
import com.example.data.WorkspaceLocalCacheStore
import com.example.data.WorkspaceRepository
import com.example.data.gws.DriveFileAccessException
import com.example.data.gws.DriveFolderAccessException
import com.example.data.gws.DriveMediaCache
import com.example.data.gws.GwsAuthManager
import com.example.data.gws.GwsLinkStore
import com.example.data.gws.GwsStartupSyncController
import com.example.data.gws.GwsStartupSyncCoordinator
import com.example.data.gws.GwsSyncService
import com.example.data.gws.LocalPickedFile
import com.example.data.gws.NoOpGwsLinkStore
import com.example.data.gws.isGwsAuthError
import com.example.data.map.PlaceGeocodingRepository
import com.example.data.map.PlaceOutcome
import com.example.data.map.PlacesSearchRepository
import com.example.model.AppThemeId
import com.example.model.CalendarDisplayCache
import com.example.model.CalendarDomainLogic
import com.example.model.CalendarViewMode
import com.example.model.CalendarViewRenderState
import com.example.model.CanonicalCalendarDataset
import com.example.model.DriveDomainLogic
import com.example.model.DriveFileMeta
import com.example.model.DriveFolderRef
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.GwsCalendarInfo
import com.example.model.GwsSyncState
import com.example.model.HolidayCountry
import com.example.model.HolidayDayEntry
import com.example.model.HomeHubDisplayModel
import com.example.model.HomeScheduleDisplayModel
import com.example.model.HomeSwipeNavigationLogic
import com.example.model.LinkedItemSummary
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.PlaceAutocompleteSuggestion
import com.example.model.PlaceDomainLogic
import com.example.model.PlaceSearchResult
import com.example.model.PlaceSearchSource
import com.example.model.PlaceSource
import com.example.model.RecurrenceFrequency
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.ThemeMode
import com.example.model.UnifiedNoteListItem
import com.example.model.WeekStartDay
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

sealed interface WorkspaceUiState {
    data object Loading : WorkspaceUiState
    data class Ready(val snapshot: WorkspaceSnapshot) : WorkspaceUiState
    data class Error(val message: String) : WorkspaceUiState
}

data class PlaceSearchUiState(
    val query: String = "",
    val suggestions: List<PlaceAutocompleteSuggestion> = emptyList(),
    val results: List<PlaceSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val isFetchingSuggestions: Boolean = false,
    val isResolvingDetails: Boolean = false,
    val provider: PlaceSearchSource? = null,
    val statusNote: String? = null,
    val errorMessage: String? = null,
    val sessionToken: String = UUID.randomUUID().toString()
)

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
                EntityType.NOTE -> {
                    val foundNote = notes.firstOrNull { it.id == otherId }
                    if (foundNote != null) {
                        val isMissingFile = foundNote.fileMeta?.isTrashedOrMissing == true
                        if (isMissingFile) {
                            LinkedItemSummary(
                                linkId = link.id,
                                entityType = EntityType.NOTE,
                                entityId = foundNote.id,
                                title = foundNote.title.ifBlank { "削除済み・取得できないファイル" },
                                subtitle = "Driveで削除済みまたは権限がありません（添付解除できます）",
                                isBroken = true
                            )
                        } else if (foundNote.isBinaryMedia) {
                            LinkedItemSummary(
                                linkId = link.id,
                                entityType = EntityType.NOTE,
                                entityId = foundNote.id,
                                title = foundNote.title,
                                subtitle = foundNote.plainPreviewText(48)
                            )
                        } else {
                            val preview = foundNote.plainPreviewText(40).ifBlank { foundNote.noteFormat.displayLabel }
                            LinkedItemSummary(
                                linkId = link.id,
                                entityType = EntityType.NOTE,
                                entityId = foundNote.id,
                                title = foundNote.title,
                                subtitle = "${foundNote.noteFormat.displayLabel}・$preview"
                            )
                        }
                    } else {
                        // Missing / deleted note or file: render safely as a broken attachment that can be detached
                        LinkedItemSummary(
                            linkId = link.id,
                            entityType = EntityType.NOTE,
                            entityId = otherId,
                            title = "削除済み・取得できないメモ／ファイル",
                            subtitle = "本体が見つかりません（添付解除できます）",
                            isBroken = true
                        )
                    }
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

    fun attachedNotesFor(type: EntityType, id: String): List<LinkedItemSummary> =
        linkedItemsFor(type, id).filter { it.entityType == EntityType.NOTE }

    fun linkCountFor(type: EntityType, id: String): Int {
        if (id.isBlank()) return 0
        return links.count { it.connects(type, id) }
    }

    fun subtasksOf(parentId: String): List<TaskItem> =
        TaskDomainLogic.subtasksOf(parentId, tasks)

    val hasGwsSyncedData: Boolean
        get() = events.any { it.isSyncedWithGws } ||
            tasks.any { it.isSyncedWithGws } ||
            notes.any { it.isSyncedWithGws }
}

class LinkPlanViewModel(
    private val repository: WorkspaceRepository,
    private val gwsSyncService: GwsSyncService,
    private val geocodingRepository: PlaceGeocodingRepository,
    val currentUserId: String,
    private val gwsLinkStore: GwsLinkStore = NoOpGwsLinkStore,
    private val startupSyncController: GwsStartupSyncController = GwsStartupSyncCoordinator.controller,
    private val syncMutex: Mutex = GwsStartupSyncCoordinator.syncMutex,
    private val calendarViewModeStore: CalendarViewModeStore = NoOpCalendarViewModeStore,
    private val driveFolderPreferencesStore: DriveFolderPreferencesStore = NoOpDriveFolderPreferencesStore,
    private val appThemePreferencesStore: AppThemePreferencesStore = NoOpAppThemePreferencesStore,
    private val calendarPreferencesStore: CalendarPreferencesStore = NoOpCalendarPreferencesStore,
    private val placesSearchRepository: PlacesSearchRepository = PlacesSearchRepository(geocodingRepository),
    private val workspaceCacheStore: WorkspaceLocalCacheStore = NoOpWorkspaceLocalCacheStore,
    private val calendarDisplayCache: CalendarDisplayCache = CalendarDisplayCache()
) : ViewModel() {

    private var cachePersistJob: Job? = null

    private val initialCachedState: WorkspaceUiState =
        workspaceCacheStore.loadSnapshot(currentUserId)?.let { cached ->
            WorkspaceUiState.Ready(cached)
        } ?: WorkspaceUiState.Loading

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
    }.onEach { state ->
        if (state is WorkspaceUiState.Ready) {
            schedulePersistWorkspaceCache(state.snapshot)
        }
    }.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing workspace data", rootError)
        // Preserve already-rendered local cache if available instead of wiping the screen on transient error
        if (initialCachedState !is WorkspaceUiState.Ready) {
            emit(WorkspaceUiState.Error(rootError.localizedMessage ?: "データの読み込みに失敗しました。"))
        } else {
            _snackbarMessage.value = "最新の同期データ取得に失敗しました（キャッシュ表示中）"
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = initialCachedState
    )

    private fun schedulePersistWorkspaceCache(snapshot: WorkspaceSnapshot) {
        cachePersistJob?.cancel()
        cachePersistJob = viewModelScope.launch(Dispatchers.IO) {
            delay(650L)
            workspaceCacheStore.saveSnapshot(currentUserId, snapshot)
        }
    }

    // Kept strictly in memory (never written to plaintext storage or logged)
    private var gwsAccessToken: String? = null
    private val uploadMutex = Mutex()
    private var autocompleteJob: Job? = null
    private val refreshingPlaceIds = mutableSetOf<String>()

    private val _gwsSyncState = MutableStateFlow(GwsSyncState())
    val gwsSyncState: StateFlow<GwsSyncState> = _gwsSyncState.asStateFlow()

    private val _calendarViewMode = MutableStateFlow(calendarViewModeStore.getMode(currentUserId))
    val calendarViewMode: StateFlow<CalendarViewMode> = _calendarViewMode.asStateFlow()

    private val _appTheme = MutableStateFlow(appThemePreferencesStore.getTheme(currentUserId))
    val appTheme: StateFlow<AppThemeId> = _appTheme.asStateFlow()

    private val _themeMode = MutableStateFlow(appThemePreferencesStore.getThemeMode(currentUserId))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _calendars = MutableStateFlow(calendarPreferencesStore.getCachedCalendars(currentUserId))
    val calendars: StateFlow<List<GwsCalendarInfo>> = _calendars.asStateFlow()

    private val _calendarsLoading = MutableStateFlow(false)
    val calendarsLoading: StateFlow<Boolean> = _calendarsLoading.asStateFlow()

    private val _calendarsError = MutableStateFlow<String?>(null)
    val calendarsError: StateFlow<String?> = _calendarsError.asStateFlow()

    private val _visibleCalendarIds = MutableStateFlow(calendarPreferencesStore.getVisibleCalendarIds(currentUserId))
    val visibleCalendarIds: StateFlow<Set<String>?> = _visibleCalendarIds.asStateFlow()

    private val _writeCalendarId = MutableStateFlow(calendarPreferencesStore.getWriteCalendarId(currentUserId))
    val writeCalendarId: StateFlow<String> = _writeCalendarId.asStateFlow()

    private val _weekStartDay = MutableStateFlow(calendarPreferencesStore.getWeekStartDay(currentUserId))
    val weekStartDay: StateFlow<WeekStartDay> = _weekStartDay.asStateFlow()

    private val _holidayCountry = MutableStateFlow(calendarPreferencesStore.getHolidayCountry(currentUserId))
    val holidayCountry: StateFlow<HolidayCountry> = _holidayCountry.asStateFlow()

    private val _holidaysByDate = MutableStateFlow(
        calendarPreferencesStore.getCachedHolidays(_holidayCountry.value).groupBy { it.dateKey }
    )
    val holidaysByDate: StateFlow<Map<String, List<HolidayDayEntry>>> = _holidaysByDate.asStateFlow()

    private val _holidayStatusMessage = MutableStateFlow<String?>(null)
    val holidayStatusMessage: StateFlow<String?> = _holidayStatusMessage.asStateFlow()

    private val _defaultDriveFolder = MutableStateFlow(driveFolderPreferencesStore.getDefaultFolder(currentUserId))
    val defaultDriveFolder: StateFlow<DriveFolderRef> = _defaultDriveFolder.asStateFlow()

    private val _driveBrowseState = MutableStateFlow(DriveBrowseUiState())
    val driveBrowseState: StateFlow<DriveBrowseUiState> = _driveBrowseState.asStateFlow()

    private val _folderPickerState = MutableStateFlow(DriveFolderPickerUiState())
    val folderPickerState: StateFlow<DriveFolderPickerUiState> = _folderPickerState.asStateFlow()

    private val _uploadState = MutableStateFlow(
        DriveUploadUiState(destinationFolder = driveFolderPreferencesStore.getDefaultFolder(currentUserId))
    )
    val uploadState: StateFlow<DriveUploadUiState> = _uploadState.asStateFlow()

    private val _mediaPreviewState = MutableStateFlow<MediaPreviewUiState?>(null)
    val mediaPreviewState: StateFlow<MediaPreviewUiState?> = _mediaPreviewState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _placeSearchUiState = MutableStateFlow(PlaceSearchUiState())
    val placeSearchUiState: StateFlow<PlaceSearchUiState> = _placeSearchUiState.asStateFlow()

    private val _pendingDroppedPin = MutableStateFlow<PlaceSearchResult?>(null)
    val pendingDroppedPin: StateFlow<PlaceSearchResult?> = _pendingDroppedPin.asStateFlow()

    private val _refreshFailuresByPlaceId = MutableStateFlow<Map<String, String>>(emptyMap())
    val refreshFailuresByPlaceId: StateFlow<Map<String, String>> = _refreshFailuresByPlaceId.asStateFlow()

    private val _selectedCalendarDateMillis = MutableStateFlow(System.currentTimeMillis())
    val selectedCalendarDateMillis: StateFlow<Long> = _selectedCalendarDateMillis.asStateFlow()

    private val _homeAnchorDateMillis = MutableStateFlow(
        CalendarDomainLogic.startOfDayMillis(System.currentTimeMillis())
    )
    val homeAnchorDateMillis: StateFlow<Long> = _homeAnchorDateMillis.asStateFlow()

    private val calendarColorsByIdFlow: StateFlow<Map<String, String>> = _calendars
        .map { list ->
            list.mapNotNull { cal ->
                cal.backgroundColorHex?.takeIf { it.isNotBlank() }?.let { cal.id to it }
            }.toMap()
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = _calendars.value.mapNotNull { cal ->
                cal.backgroundColorHex?.takeIf { it.isNotBlank() }?.let { cal.id to it }
            }.toMap()
        )

    /**
     * Single canonical calendar source of truth built ONCE per upstream snapshot/filter change
     * off the main thread. Both Calendar views and Home schedule consume this canonical dataset.
     */
    private val canonicalCalendarDataset: StateFlow<CanonicalCalendarDataset> = combine(
        uiState,
        _visibleCalendarIds
    ) { state, visibleIds ->
        val snap = (state as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()
        calendarDisplayCache.getOrBuildCanonicalDataset(
            rawEvents = snap.events,
            tasks = snap.tasks,
            notes = snap.notes,
            places = snap.places,
            links = snap.links,
            visibleCalendarIds = visibleIds
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = run {
                val initSnap = (initialCachedState as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()
                calendarDisplayCache.getOrBuildCanonicalDataset(
                    rawEvents = initSnap.events,
                    tasks = initSnap.tasks,
                    notes = initSnap.notes,
                    places = initSnap.places,
                    links = initSnap.links,
                    visibleCalendarIds = _visibleCalendarIds.value
                )
            }
        )

    private data class CalendarViewConfig(
        val viewMode: CalendarViewMode,
        val selectedDateMillis: Long,
        val weekStartDay: WeekStartDay,
        val calendarColorsById: Map<String, String>,
        val holidaysByDate: Map<String, List<HolidayDayEntry>>
    )

    private val calendarViewConfigFlow = combine(
        _calendarViewMode,
        _selectedCalendarDateMillis,
        _weekStartDay,
        calendarColorsByIdFlow,
        _holidaysByDate
    ) { mode, dateMs, weekStart, calColors, holidays ->
        CalendarViewConfig(mode, dateMs, weekStart, calColors, holidays)
    }

    val calendarRenderState: StateFlow<CalendarViewRenderState> = combine(
        canonicalCalendarDataset,
        calendarViewConfigFlow
    ) { dataset, cfg ->
        calendarDisplayCache.buildCalendarRenderState(
            dataset = dataset,
            viewMode = cfg.viewMode,
            selectedDateMillis = cfg.selectedDateMillis,
            weekStartDay = cfg.weekStartDay,
            calendarColorsById = cfg.calendarColorsById,
            holidaysByDate = cfg.holidaysByDate
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = calendarDisplayCache.buildCalendarRenderState(
                dataset = canonicalCalendarDataset.value,
                viewMode = _calendarViewMode.value,
                selectedDateMillis = _selectedCalendarDateMillis.value,
                weekStartDay = _weekStartDay.value,
                calendarColorsById = calendarColorsByIdFlow.value,
                holidaysByDate = _holidaysByDate.value
            )
        )

    val homeHubState: StateFlow<HomeHubDisplayModel> = combine(
        canonicalCalendarDataset,
        calendarColorsByIdFlow,
        _holidaysByDate,
        _homeAnchorDateMillis
    ) { dataset, calColors, holidays, anchorMillis ->
        calendarDisplayCache.buildHomeHubModel(
            dataset = dataset,
            calendarColorsById = calColors,
            holidaysByDate = holidays,
            anchorDateMillis = anchorMillis
        )
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = calendarDisplayCache.buildHomeHubModel(
                dataset = canonicalCalendarDataset.value,
                calendarColorsById = calendarColorsByIdFlow.value,
                holidaysByDate = _holidaysByDate.value,
                anchorDateMillis = _homeAnchorDateMillis.value
            )
        )

    val homeScheduleState: StateFlow<HomeScheduleDisplayModel> = homeHubState
        .map { it.schedule }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = homeHubState.value.schedule
        )

    fun currentGwsAuthHeader(): String? =
        gwsAccessToken?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    fun setSelectedCalendarDate(millis: Long) {
        _selectedCalendarDateMillis.value = millis
    }

    fun shiftHomeAnchorDate(deltaDays: Int) {
        if (deltaDays == 0) return
        _homeAnchorDateMillis.value = HomeSwipeNavigationLogic.shiftAnchorDayMillis(
            currentAnchorMillis = _homeAnchorDateMillis.value,
            deltaDays = deltaDays
        )
    }

    fun resetHomeAnchorDateToToday() {
        _homeAnchorDateMillis.value = CalendarDomainLogic.startOfDayMillis(System.currentTimeMillis())
    }

    fun setCalendarViewMode(mode: CalendarViewMode) {
        _calendarViewMode.value = mode
        calendarViewModeStore.setMode(currentUserId, mode)
    }

    fun setAppTheme(theme: AppThemeId) {
        _appTheme.value = theme
        appThemePreferencesStore.setTheme(theme, currentUserId)
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        appThemePreferencesStore.setThemeMode(mode, currentUserId)
    }

    fun setWeekStartDay(day: WeekStartDay) {
        _weekStartDay.value = day
        calendarPreferencesStore.setWeekStartDay(currentUserId, day)
    }

    fun toggleCalendarVisibility(calendarId: String) {
        val current = _visibleCalendarIds.value ?: _calendars.value.map { it.id }.toSet()
        val next = if (calendarId in current) current - calendarId else current + calendarId
        _visibleCalendarIds.value = next
        calendarPreferencesStore.setVisibleCalendarIds(currentUserId, next)
    }

    fun setWriteCalendarId(calendarId: String) {
        val target = _calendars.value.firstOrNull { it.id == calendarId }
        if (target != null && !target.isWritable) {
            _snackbarMessage.value = "閲覧専用カレンダーは保存先に指定できません。"
            return
        }
        val safeId = calendarId.ifBlank { "primary" }
        _writeCalendarId.value = safeId
        calendarPreferencesStore.setWriteCalendarId(currentUserId, safeId)
    }

    fun setHolidayCountry(country: HolidayCountry) {
        _holidayCountry.value = country
        calendarPreferencesStore.setHolidayCountry(currentUserId, country)
        if (country == HolidayCountry.NONE) {
            _holidaysByDate.value = emptyMap()
            _holidayStatusMessage.value = null
            return
        }
        val cached = calendarPreferencesStore.getCachedHolidays(country)
        _holidaysByDate.value = cached.groupBy { it.dateKey }
        viewModelScope.launch {
            refreshPublicHolidaysInternal(country)
        }
    }

    fun refreshUserCalendars(showFeedbackOnUnlinked: Boolean = false) {
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            if (showFeedbackOnUnlinked) {
                _calendarsError.value = "Google Workspace連携後にカレンダー一覧を取得できます。"
            }
            return
        }
        viewModelScope.launch {
            refreshUserCalendarsInternal(token)
        }
    }

    fun setDefaultDriveFolder(folder: DriveFolderRef) {
        _defaultDriveFolder.value = folder
        driveFolderPreferencesStore.setDefaultFolder(currentUserId, folder)
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    private fun currentSnapshot(): WorkspaceSnapshot =
        (uiState.value as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()

    // --- GOOGLE WORKSPACE OAUTH & TWO-WAY SYNC ---

    private fun applyAuthorizedState(accessToken: String, statusMessage: String? = null) {
        gwsAccessToken = accessToken
        gwsLinkStore.setLinked(currentUserId, true)
        _gwsSyncState.update {
            it.copy(
                connected = true,
                needsReauth = false,
                errorMessage = null,
                statusMessage = statusMessage ?: it.statusMessage
            )
        }
    }

    fun onGwsAuthorized(accessToken: String, triggerSync: Boolean = true) {
        applyAuthorizedState(accessToken, statusMessage = "Google Workspaceと連携しました")
        if (triggerSync) {
            syncNowWithGws()
        } else {
            viewModelScope.launch {
                refreshUserCalendarsInternal(accessToken)
                refreshPublicHolidaysInternal(_holidayCountry.value)
            }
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

    private fun markNeedsReauth(message: String) {
        gwsAccessToken = null
        _gwsSyncState.update {
            it.copy(
                connected = false,
                syncing = false,
                needsReauth = true,
                errorMessage = message,
                statusMessage = null
            )
        }
    }

    private fun markStartupSyncFailure(message: String) {
        _gwsSyncState.update {
            it.copy(
                syncing = false,
                errorMessage = message
            )
        }
    }

    /**
     * Runs GWS sync automatically at most once per app process launch when Firebase Auth is
     * signed in and GWS authorization is already granted. Waits asynchronously for initial
     * Firestore state without blocking UI rendering, never opens interactive auth/consent UI,
     * and reuses the exact same sync path and lock as manual sync.
     */
    fun triggerStartupAutoSyncIfEligible(appContext: Context, isSignedIn: Boolean) {
        if (!isSignedIn) return
        val safeAppContext = appContext.applicationContext
        viewModelScope.launch {
            val initialState = uiState.first { it !is WorkspaceUiState.Loading }
            val initialSnapshot = (initialState as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()
            val wasPreviouslyLinked = gwsLinkStore.isLinked(currentUserId) || initialSnapshot.hasGwsSyncedData

            startupSyncController.runOnceIfEligible(
                isSignedIn = isSignedIn,
                wasPreviouslyLinked = wasPreviouslyLinked,
                isManualSyncInProgress = { _gwsSyncState.value.syncing || syncMutex.isLocked },
                authorizeSilently = { GwsAuthManager.checkWorkspaceAuthorizationSilently(safeAppContext) },
                onAuthorizedWithoutSync = { token -> applyAuthorizedState(token) },
                onTriggerExistingSync = { token ->
                    applyAuthorizedState(token)
                    performGwsSync(showSnackbar = false)
                },
                onNeedsReauth = { msg -> markNeedsReauth(msg) },
                onSilentFailure = { msg -> markStartupSyncFailure(msg) }
            )
        }
    }

    fun syncNowWithGws() {
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            _snackbarMessage.value = "先にGoogle Workspace連携を許可してください。"
            return
        }
        viewModelScope.launch {
            performGwsSync(showSnackbar = true)
        }
    }

    internal suspend fun performGwsSync(showSnackbar: Boolean): Boolean {
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            if (showSnackbar) {
                _snackbarMessage.value = "先にGoogle Workspace連携を許可してください。"
            }
            return false
        }
        if (!syncMutex.tryLock()) {
            return false
        }
        try {
            _gwsSyncState.update {
                it.copy(
                    syncing = true,
                    needsReauth = false,
                    errorMessage = null,
                    statusMessage = "GWSからデータを読み込み中…"
                )
            }
            refreshUserCalendarsInternal(token)
            val snap = currentSnapshot()
            val result = gwsSyncService.syncAllFromGws(
                userId = currentUserId,
                accessToken = token,
                existingEvents = snap.events,
                existingTasks = snap.tasks,
                existingNotes = snap.notes,
                selectedCalendarIds = _visibleCalendarIds.value,
                primaryCalendarId = _calendars.value.firstOrNull { it.primary }?.id
            )
            refreshPublicHolidaysInternal(_holidayCountry.value)
            result.fold(
                onSuccess = { summary ->
                    val partialErr = summary.partialErrorMessage
                    val reauthNeeded = summary.authExpired
                    if (reauthNeeded) {
                        gwsAccessToken = null
                    }
                    _gwsSyncState.update {
                        it.copy(
                            connected = !reauthNeeded,
                            syncing = false,
                            needsReauth = reauthNeeded,
                            lastSyncMillis = System.currentTimeMillis(),
                            calendarCount = summary.calendarSynced,
                            tasksCount = summary.tasksSynced,
                            driveNotesCount = summary.driveNotesSynced,
                            statusMessage = "同期完了: 予定${summary.calendarSynced}件 / タスク${summary.tasksSynced}件 / Driveメモ${summary.driveNotesSynced}件",
                            errorMessage = partialErr
                        )
                    }
                    if (showSnackbar) {
                        _snackbarMessage.value = if (partialErr == null) {
                            "Google Workspaceとの同期が完了しました"
                        } else {
                            "GWS一部同期完了（エラーあり: $partialErr）"
                        }
                    }
                },
                onFailure = { err ->
                    val errMsg = err.localizedMessage ?: "同期中にエラーが発生しました。"
                    val tokenExpired = isGwsAuthError(err, errMsg)
                    if (tokenExpired) {
                        gwsAccessToken = null
                    }
                    _gwsSyncState.update {
                        it.copy(
                            connected = !tokenExpired && it.connected,
                            syncing = false,
                            needsReauth = tokenExpired,
                            errorMessage = if (tokenExpired) {
                                "Google Workspaceの認証期限が切れました。再連携してください。"
                            } else {
                                errMsg
                            },
                            statusMessage = null
                        )
                    }
                    if (showSnackbar) {
                        _snackbarMessage.value = "GWS同期エラー: $errMsg"
                    }
                }
            )
            return true
        } finally {
            syncMutex.unlock()
        }
    }

    private suspend fun refreshUserCalendarsInternal(token: String) {
        _calendarsLoading.value = true
        gwsSyncService.fetchUserCalendars(token).fold(
            onSuccess = { list ->
                _calendarsLoading.value = false
                _calendarsError.value = null
                _calendars.value = list
                calendarPreferencesStore.setCachedCalendars(currentUserId, list)

                if (calendarPreferencesStore.getVisibleCalendarIds(currentUserId) == null && list.isNotEmpty()) {
                    val defaultVisible = list.map { it.id }.toSet()
                    _visibleCalendarIds.value = defaultVisible
                    calendarPreferencesStore.setVisibleCalendarIds(currentUserId, defaultVisible)
                }

                val currentWrite = _writeCalendarId.value
                val currentMatched = list.firstOrNull { it.id == currentWrite }
                if (list.isNotEmpty() && (currentMatched == null || !currentMatched.isWritable) && currentWrite != "primary") {
                    val fallback = list.firstOrNull { it.primary && it.isWritable }?.id
                        ?: list.firstOrNull { it.isWritable }?.id
                        ?: "primary"
                    _writeCalendarId.value = fallback
                    calendarPreferencesStore.setWriteCalendarId(currentUserId, fallback)
                }
            },
            onFailure = { err ->
                _calendarsLoading.value = false
                // Retain previous calendars and selections on fetch failure
                if (isGwsAuthError(err)) {
                    markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                }
                _calendarsError.value = "カレンダー一覧を取得できませんでした（前回の設定を保持）"
            }
        )
    }

    private suspend fun refreshPublicHolidaysInternal(country: HolidayCountry) {
        val calId = country.calendarId
        if (country == HolidayCountry.NONE || calId.isNullOrBlank()) {
            _holidaysByDate.value = emptyMap()
            _holidayStatusMessage.value = null
            return
        }
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            val hasCache = _holidaysByDate.value.isNotEmpty()
            _holidayStatusMessage.value = if (hasCache) {
                "${country.displayLabel}の祝日（キャッシュ表示中）"
            } else {
                "祝日を表示するにはGoogle Workspaceを連携してください"
            }
            return
        }
        val now = System.currentTimeMillis()
        gwsSyncService.fetchPublicHolidaysReadOnly(
            accessToken = token,
            holidayCalendarId = calId,
            timeMinMillis = now - 180L * 86_400_000L,
            timeMaxMillis = now + 365L * 86_400_000L
        ).fold(
            onSuccess = { entries ->
                calendarPreferencesStore.setCachedHolidays(country, entries)
                if (_holidayCountry.value == country) {
                    _holidaysByDate.value = entries.groupBy { it.dateKey }
                    _holidayStatusMessage.value = "${country.displayLabel}の祝日（Googleカレンダー）${entries.size}件"
                }
            },
            onFailure = { err ->
                if (_holidayCountry.value == country) {
                    val suffix = if (_holidaysByDate.value.isNotEmpty()) "（キャッシュ表示中）" else ""
                    _holidayStatusMessage.value = "祝日を取得できませんでした$suffix: ${err.localizedMessage ?: "通信エラー"}"
                }
            }
        )
    }

    // --- SCHEDULE EVENTS ---

    fun saveEvent(
        event: ScheduleEvent,
        syncToGws: Boolean = true,
        onSaved: (String) -> Unit = {}
    ) {
        if (event.isWorkingLocation) {
            _snackbarMessage.value = "Googleカレンダーの勤務場所は閲覧専用です"
            return
        }
        viewModelScope.launch {
            var toSave = event
            val token = gwsAccessToken
            if (syncToGws && !token.isNullOrBlank()) {
                val gwsResult = gwsSyncService.pushEventToGws(
                    accessToken = token,
                    event = event,
                    defaultWriteCalendarId = _writeCalendarId.value
                )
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
        if (event.isWorkingLocation) {
            _snackbarMessage.value = "Googleカレンダーの勤務場所は閲覧専用です"
            return
        }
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
        if (event.isWorkingLocation) {
            _snackbarMessage.value = "Googleカレンダーの勤務場所は閲覧専用です"
            return
        }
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

    // --- TASKS (PARENT / SUBTASK & RECURRENCE) ---

    fun saveTask(
        task: TaskItem,
        syncToGws: Boolean = true,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            val snap = currentSnapshot()
            val previousTask = snap.tasks.firstOrNull { it.id == task.id }
            val candidateParentId = task.parentTaskId?.takeIf { it.isNotBlank() }

            if (candidateParentId != null &&
                TaskDomainLogic.wouldCreateCycle(task.id, candidateParentId, snap.tasks)
            ) {
                _snackbarMessage.value = "自分自身や循環する親タスクは設定できません。"
                return@launch
            }

            val parentTask = candidateParentId?.let { pid -> snap.tasks.firstOrNull { it.id == pid } }
            val normalizedRecurrence = task.recurrenceRule?.takeIf {
                it.frequency != RecurrenceFrequency.NONE && candidateParentId == null
            }
            val seriesId = if (normalizedRecurrence != null) {
                TaskDomainLogic.ensureSeriesId(task.recurrenceSeriesId, task.id)
            } else {
                task.recurrenceSeriesId
            }
            val occIndex = if (normalizedRecurrence != null) {
                (task.recurrenceOccurrenceIndex ?: 1).coerceAtLeast(1)
            } else {
                task.recurrenceOccurrenceIndex
            }
            val instanceKey = if (seriesId != null && occIndex != null) {
                TaskDomainLogic.buildRecurrenceInstanceKey(seriesId, occIndex)
            } else {
                task.recurrenceInstanceKey
            }

            var toSave = task.copy(
                parentTaskId = candidateParentId,
                gwsParentTaskId = parentTask?.gwsTaskId,
                gwsTaskListId = parentTask?.gwsTaskListId ?: task.gwsTaskListId,
                gwsTaskListTitle = parentTask?.gwsTaskListTitle ?: task.gwsTaskListTitle,
                recurrenceRule = normalizedRecurrence,
                recurrenceSeriesId = seriesId,
                recurrenceOccurrenceIndex = occIndex,
                recurrenceInstanceKey = instanceKey
            )

            val token = gwsAccessToken
            if (syncToGws && !token.isNullOrBlank()) {
                val gwsResult = gwsSyncService.pushTaskToGws(
                    accessToken = token,
                    task = toSave,
                    parentGwsTaskId = parentTask?.gwsTaskId,
                    previousParentGwsTaskId = previousTask?.gwsParentTaskId
                )
                gwsResult.onSuccess { synced -> toSave = synced }
                    .onFailure { err ->
                        _snackbarMessage.value = "クラウド保存済み（Googleタスク反映エラー: ${err.localizedMessage}）"
                    }
            }

            repository.saveTask(currentUserId, toSave).fold(
                onSuccess = { savedId ->
                    val savedTask = toSave.copy(id = savedId)
                    val placeId = savedTask.placeId
                    if (!placeId.isNullOrBlank()) {
                        repository.createLink(
                            currentUserId,
                            EntityType.TASK,
                            savedId,
                            EntityType.PLACE,
                            placeId
                        )
                    }

                    // Re-evaluate parent completion when a subtask is added, edited, or moved
                    val updatedAll = snap.tasks.filterNot { it.id == savedId } + savedTask
                    if (candidateParentId != null) {
                        reconcileParentCompletion(candidateParentId, updatedAll, token)
                    }
                    val oldParentId = previousTask?.parentTaskId
                    if (!oldParentId.isNullOrBlank() && oldParentId != candidateParentId) {
                        reconcileParentCompletion(oldParentId, updatedAll, token)
                    }

                    if (_snackbarMessage.value == null) {
                        _snackbarMessage.value = if (savedTask.isSyncedWithGws) {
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

    fun addSubtask(
        parentTask: TaskItem,
        title: String,
        dueEpochMillis: Long? = null,
        syncToGws: Boolean = true,
        onSaved: (String) -> Unit = {}
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty() || parentTask.id.isBlank()) return
        val draft = TaskItem(
            title = trimmed,
            dueEpochMillis = dueEpochMillis,
            priority = parentTask.priority,
            parentTaskId = parentTask.id,
            gwsParentTaskId = parentTask.gwsTaskId,
            gwsTaskListId = parentTask.gwsTaskListId,
            gwsTaskListTitle = parentTask.gwsTaskListTitle
        )
        saveTask(draft, syncToGws, onSaved)
    }

    fun detachSubtask(subtask: TaskItem) {
        if (subtask.parentTaskId.isNullOrBlank()) return
        saveTask(
            task = subtask.copy(parentTaskId = null, gwsParentTaskId = null),
            syncToGws = subtask.isSyncedWithGws || gwsSyncState.value.connected
        )
    }

    fun toggleTaskCompleted(task: TaskItem, completeSubtasksIfParent: Boolean = false) {
        val nextCompleted = !task.completed
        viewModelScope.launch {
            val snap = currentSnapshot()
            val token = gwsAccessToken
            val subtasks = TaskDomainLogic.subtasksOf(task.id, snap.tasks)

            // Guard: never silently auto-complete incomplete children unless caller confirmed
            if (nextCompleted && subtasks.any { !it.completed } && !completeSubtasksIfParent) {
                _snackbarMessage.value = "未完了の子タスクがあります。確認ダイアログから完了方法を選んでください。"
                return@launch
            }

            repository.toggleTaskCompleted(currentUserId, task.id, nextCompleted).fold(
                onSuccess = {
                    val updatedTask = task.copy(completed = nextCompleted)
                    if (task.isSyncedWithGws && !token.isNullOrBlank()) {
                        gwsSyncService.pushTaskToGws(token, updatedTask)
                    }

                    // If user confirmed completing parent + all incomplete children
                    val mutableTasks = snap.tasks.map { if (it.id == task.id) updatedTask else it }.toMutableList()
                    if (nextCompleted && completeSubtasksIfParent) {
                        for (sub in subtasks.filter { !it.completed }) {
                            repository.toggleTaskCompleted(currentUserId, sub.id, true)
                            val updatedSub = sub.copy(completed = true)
                            if (sub.isSyncedWithGws && !token.isNullOrBlank()) {
                                gwsSyncService.pushTaskToGws(token, updatedSub)
                            }
                            val idx = mutableTasks.indexOfFirst { it.id == sub.id }
                            if (idx >= 0) mutableTasks[idx] = updatedSub
                        }
                    }

                    // If this task is a subtask, update parent completion state accordingly
                    val parentId = task.parentTaskId
                    if (!parentId.isNullOrBlank()) {
                        reconcileParentCompletion(parentId, mutableTasks, token)
                    }

                    // If this task just became completed and has an active recurrence rule, generate next occurrence
                    if (nextCompleted && updatedTask.isRecurringActive) {
                        generateNextOccurrenceIfEligible(updatedTask, mutableTasks, snap.links, token)
                    }
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "タスク状態の更新に失敗しました。"
                }
            )
        }
    }

    private suspend fun reconcileParentCompletion(
        parentId: String,
        allTasks: List<TaskItem>,
        token: String?
    ) {
        val parent = allTasks.firstOrNull { it.id == parentId } ?: return
        val children = TaskDomainLogic.subtasksOf(parentId, allTasks)
        val nextParentCompleted = TaskDomainLogic.evaluateParentCompletionOnSubtaskChange(parent, children)
            ?: return

        repository.toggleTaskCompleted(currentUserId, parent.id, nextParentCompleted).onSuccess {
            val updatedParent = parent.copy(completed = nextParentCompleted)
            if (parent.isSyncedWithGws && !token.isNullOrBlank()) {
                gwsSyncService.pushTaskToGws(token, updatedParent)
            }
            if (nextParentCompleted && updatedParent.isRecurringActive) {
                val snap = currentSnapshot()
                val updatedList = allTasks.map { if (it.id == parent.id) updatedParent else it }
                generateNextOccurrenceIfEligible(updatedParent, updatedList, snap.links, token)
            }
        }
    }

    private suspend fun generateNextOccurrenceIfEligible(
        completedTask: TaskItem,
        allTasks: List<TaskItem>,
        allLinks: List<EntityLink>,
        token: String?
    ) {
        val plan = TaskDomainLogic.planNextRecurringOccurrence(
            completedTask = completedTask,
            allTasks = allTasks,
            allLinks = allLinks,
            nowMillis = System.currentTimeMillis()
        ) ?: return

        var nextParent = plan.nextParentTask
        val shouldPushGws = !token.isNullOrBlank() && (completedTask.isSyncedWithGws || _gwsSyncState.value.connected)
        if (shouldPushGws && token != null) {
            gwsSyncService.pushTaskToGws(
                accessToken = token,
                task = nextParent,
                parentGwsTaskId = null,
                previousParentGwsTaskId = null
            ).onSuccess { nextParent = it }
        }

        val parentResult = repository.saveTask(
            userId = currentUserId,
            task = nextParent,
            createWithExplicitId = true
        )
        if (parentResult.isFailure) return

        // Carry over attached note IDs to the new parent task without duplicating notes
        plan.noteIdsByTaskId[nextParent.id].orEmpty().forEach { noteId ->
            repository.createLink(currentUserId, EntityType.TASK, nextParent.id, EntityType.NOTE, noteId)
        }

        // Clone subtasks as incomplete under the new parent task
        for (subDraft in plan.nextSubtasks) {
            var nextSub = subDraft.copy(
                parentTaskId = nextParent.id,
                gwsParentTaskId = nextParent.gwsTaskId,
                gwsTaskListId = nextParent.gwsTaskListId,
                gwsTaskListTitle = nextParent.gwsTaskListTitle
            )
            if (shouldPushGws && token != null) {
                gwsSyncService.pushTaskToGws(
                    accessToken = token,
                    task = nextSub,
                    parentGwsTaskId = nextParent.gwsTaskId,
                    previousParentGwsTaskId = null
                ).onSuccess { nextSub = it }
            }
            repository.saveTask(
                userId = currentUserId,
                task = nextSub,
                createWithExplicitId = true
            ).onSuccess { savedSubId ->
                plan.noteIdsByTaskId[subDraft.id].orEmpty().forEach { noteId ->
                    repository.createLink(currentUserId, EntityType.TASK, savedSubId, EntityType.NOTE, noteId)
                }
            }
        }
        _snackbarMessage.value = "次回の繰り返しタスクを作成しました"
    }

    fun stopTaskRecurrence(task: TaskItem) {
        val currentRule = task.recurrenceRule ?: return
        val stoppedTask = task.copy(recurrenceRule = currentRule.copy(stopped = true))
        saveTask(
            task = stoppedTask,
            syncToGws = false,
            onSaved = { _snackbarMessage.value = "このタスクの繰り返しを停止しました" }
        )
    }

    fun deleteTask(task: TaskItem, stopSeriesAndDelete: Boolean = false) {
        viewModelScope.launch {
            val snap = currentSnapshot()
            val token = gwsAccessToken
            val children = TaskDomainLogic.subtasksOf(task.id, snap.tasks)

            // Detach children safely so they are not orphaned with dangling parent references
            for (child in children) {
                val detached = child.copy(parentTaskId = null, gwsParentTaskId = null)
                if (child.isSyncedWithGws && !token.isNullOrBlank()) {
                    gwsSyncService.pushTaskToGws(
                        accessToken = token,
                        task = detached,
                        parentGwsTaskId = null,
                        previousParentGwsTaskId = child.gwsParentTaskId
                    )
                }
                repository.saveTask(currentUserId, detached)
            }

            // If stopping the entire series on delete, mark any other active occurrences in the same series stopped
            if (stopSeriesAndDelete && !task.recurrenceSeriesId.isNullOrBlank()) {
                snap.tasks.filter {
                    it.id != task.id && it.recurrenceSeriesId == task.recurrenceSeriesId && it.isRecurringActive
                }.forEach { peer ->
                    val rule = peer.recurrenceRule
                    if (rule != null) {
                        repository.saveTask(currentUserId, peer.copy(recurrenceRule = rule.copy(stopped = true)))
                    }
                }
            }

            if (task.isSyncedWithGws && !token.isNullOrBlank()) {
                gwsSyncService.deleteTaskFromGws(token, task)
            }
            cleanupLinksFor(EntityType.TASK, task.id)
            repository.deleteTask(currentUserId, task.id).fold(
                onSuccess = {
                    val parentId = task.parentTaskId
                    if (!parentId.isNullOrBlank()) {
                        val remaining = snap.tasks.filterNot { it.id == task.id }
                        reconcileParentCompletion(parentId, remaining, token)
                    }
                    _snackbarMessage.value = if (stopSeriesAndDelete) {
                        "繰り返しを停止し、タスクを削除しました"
                    } else {
                        "タスクを削除しました"
                    }
                },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "タスクの削除に失敗しました。" }
            )
        }
    }

    // --- NOTES ---

    fun saveNote(
        note: NoteItem,
        syncToGws: Boolean = true,
        destinationFolderId: String? = null,
        onSaved: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            var toSave = note
            val token = gwsAccessToken
            var driveSyncError: String? = null
            var folderAccessError: String? = null
            if (syncToGws && !token.isNullOrBlank()) {
                val targetFolderId = destinationFolderId?.takeIf { it.isNotBlank() }
                    ?: if (note.gwsFileId.isNullOrBlank()) _defaultDriveFolder.value.id else null
                val gwsResult = gwsSyncService.pushNoteToGws(
                    accessToken = token,
                    note = note,
                    destinationFolderId = targetFolderId
                )
                gwsResult.onSuccess { synced -> toSave = synced }
                    .onFailure { err ->
                        if (err is DriveFolderAccessException) {
                            folderAccessError = err.message
                        } else {
                            if (isGwsAuthError(err)) {
                                markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                            }
                            driveSyncError = err.localizedMessage ?: "通信エラー"
                        }
                    }
            }
            repository.saveNote(currentUserId, toSave).fold(
                onSuccess = { savedId ->
                    _snackbarMessage.value = when {
                        folderAccessError != null -> "アプリ内に保存済み（Drive保存先エラー: $folderAccessError）"
                        driveSyncError != null -> "アプリ内に保存しました（Googleドライブ同期失敗・再試行可: $driveSyncError）"
                        toSave.isSyncedWithGws -> "メモをGoogleドライブとクラウドに保存しました"
                        else -> "メモを保存しました"
                    }
                    onSaved(savedId)
                },
                onFailure = { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "メモの保存に失敗しました。"
                }
            )
        }
    }

    // --- GOOGLE DRIVE MEDIA BROWSING, SEARCH, FOLDER PICKER, UPLOAD & PREVIEW ---

    fun refreshDriveBrowse(
        searchQuery: String = _driveBrowseState.value.searchQuery,
        filterCategory: NoteFilterCategory = _driveBrowseState.value.filterCategory
    ) {
        val token = gwsAccessToken
        _driveBrowseState.update {
            it.copy(
                searchQuery = searchQuery,
                filterCategory = filterCategory,
                errorMessage = null,
                isLoading = !token.isNullOrBlank(),
                driveFullTextHitIds = if (searchQuery.isBlank()) emptySet() else it.driveFullTextHitIds
            )
        }
        if (token.isNullOrBlank()) return

        viewModelScope.launch {
            val result = gwsSyncService.listDriveFilesPage(
                accessToken = token,
                searchQuery = searchQuery.takeIf { it.isNotBlank() },
                filterCategory = filterCategory,
                pageToken = null,
                pageSize = 25
            )
            result.fold(
                onSuccess = { page ->
                    _driveBrowseState.update { state ->
                        if (state.searchQuery != searchQuery || state.filterCategory != filterCategory) {
                            state
                        } else {
                            state.copy(
                                remoteFiles = page.files,
                                nextPageToken = page.nextPageToken,
                                isLoading = false,
                                driveFullTextHitIds = if (searchQuery.isNotBlank()) {
                                    page.files.map { it.id }.toSet()
                                } else {
                                    emptySet()
                                },
                                errorMessage = null
                            )
                        }
                    }
                },
                onFailure = { err ->
                    if (isGwsAuthError(err)) {
                        markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                    }
                    _driveBrowseState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "Googleドライブの読み込みに失敗しました。"
                        )
                    }
                }
            )
        }
    }

    fun loadMoreDriveFiles() {
        val token = gwsAccessToken ?: return
        val current = _driveBrowseState.value
        val nextToken = current.nextPageToken ?: return
        if (current.isLoadingMore || current.isLoading) return

        _driveBrowseState.update { it.copy(isLoadingMore = true, errorMessage = null) }
        viewModelScope.launch {
            val result = gwsSyncService.listDriveFilesPage(
                accessToken = token,
                searchQuery = current.searchQuery.takeIf { it.isNotBlank() },
                filterCategory = current.filterCategory,
                pageToken = nextToken,
                pageSize = 25
            )
            result.fold(
                onSuccess = { page ->
                    _driveBrowseState.update { state ->
                        val mergedFiles = (state.remoteFiles + page.files).distinctBy { it.id }
                        val nextHits = if (state.searchQuery.isNotBlank()) {
                            state.driveFullTextHitIds + page.files.map { it.id }
                        } else {
                            emptySet()
                        }
                        state.copy(
                            remoteFiles = mergedFiles,
                            nextPageToken = page.nextPageToken,
                            isLoadingMore = false,
                            driveFullTextHitIds = nextHits
                        )
                    }
                },
                onFailure = { err ->
                    _driveBrowseState.update {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = err.localizedMessage ?: "追加読み込みに失敗しました。"
                        )
                    }
                }
            )
        }
    }

    fun openFolderPicker() {
        val token = gwsAccessToken
        _folderPickerState.value = DriveFolderPickerUiState(
            breadcrumbs = listOf(DriveFolderRef.MY_DRIVE_ROOT),
            isLoading = !token.isNullOrBlank(),
            errorMessage = if (token.isNullOrBlank()) "Google Workspaceを連携するとDriveフォルダを選択できます。" else null
        )
        if (token.isNullOrBlank()) return
        loadFoldersForCurrentBreadcrumb(token, alsoLoadShared = true)
    }

    fun navigateIntoFolder(folder: DriveFolderRef) {
        val token = gwsAccessToken ?: return
        _folderPickerState.update { state ->
            val nextBreadcrumbs = if (folder.isShared && state.breadcrumbs.none { it.id == folder.id }) {
                listOf(DriveFolderRef.MY_DRIVE_ROOT, folder)
            } else {
                val basePath = state.currentFolder.pathDisplay
                val resolvedFolder = if (folder.pathDisplay == folder.name) {
                    folder.copy(pathDisplay = "$basePath / ${folder.name}")
                } else {
                    folder
                }
                state.breadcrumbs + resolvedFolder
            }
            state.copy(
                breadcrumbs = nextBreadcrumbs,
                searchQuery = "",
                searchResults = emptyList(),
                isLoading = true,
                errorMessage = null
            )
        }
        loadFoldersForCurrentBreadcrumb(token, alsoLoadShared = false)
    }

    fun navigateUpFolder() {
        val token = gwsAccessToken ?: return
        val current = _folderPickerState.value
        if (current.breadcrumbs.size <= 1) return
        _folderPickerState.update {
            it.copy(
                breadcrumbs = it.breadcrumbs.dropLast(1),
                searchQuery = "",
                searchResults = emptyList(),
                isLoading = true,
                errorMessage = null
            )
        }
        loadFoldersForCurrentBreadcrumb(token, alsoLoadShared = false)
    }

    fun navigateToBreadcrumb(index: Int) {
        val token = gwsAccessToken ?: return
        val current = _folderPickerState.value
        if (index < 0 || index >= current.breadcrumbs.size) return
        _folderPickerState.update {
            it.copy(
                breadcrumbs = it.breadcrumbs.take(index + 1),
                searchQuery = "",
                searchResults = emptyList(),
                isLoading = true,
                errorMessage = null
            )
        }
        loadFoldersForCurrentBreadcrumb(token, alsoLoadShared = false)
    }

    fun searchDriveFolders(query: String) {
        val token = gwsAccessToken
        _folderPickerState.update {
            it.copy(
                searchQuery = query,
                searchResults = if (query.isBlank()) emptyList() else it.searchResults,
                isLoading = query.isNotBlank() && !token.isNullOrBlank(),
                errorMessage = null
            )
        }
        if (query.isBlank() || token.isNullOrBlank()) return
        viewModelScope.launch {
            gwsSyncService.searchFolders(token, query).fold(
                onSuccess = { results ->
                    _folderPickerState.update { state ->
                        if (state.searchQuery != query) state
                        else state.copy(searchResults = results, isLoading = false, errorMessage = null)
                    }
                },
                onFailure = { err ->
                    _folderPickerState.update {
                        it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "フォルダ検索に失敗しました。")
                    }
                }
            )
        }
    }

    fun createFolderInCurrent(folderName: String, onCreated: (DriveFolderRef) -> Unit = {}) {
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            _folderPickerState.update { it.copy(errorMessage = "Google Workspaceと連携してください。") }
            return
        }
        val parent = _folderPickerState.value.currentFolder
        _folderPickerState.update { it.copy(isCreatingFolder = true, errorMessage = null) }
        viewModelScope.launch {
            gwsSyncService.createDriveFolder(
                accessToken = token,
                parentFolderId = parent.id,
                parentPathDisplay = parent.pathDisplay,
                folderName = folderName
            ).fold(
                onSuccess = { created ->
                    _folderPickerState.update { state ->
                        state.copy(
                            isCreatingFolder = false,
                            childFolders = (state.childFolders + created).sortedBy { it.name.lowercase(Locale.ROOT) },
                            errorMessage = null
                        )
                    }
                    _snackbarMessage.value = "フォルダ「${created.name}」を作成しました"
                    onCreated(created)
                },
                onFailure = { err ->
                    _folderPickerState.update {
                        it.copy(
                            isCreatingFolder = false,
                            errorMessage = err.localizedMessage ?: "フォルダの作成に失敗しました。"
                        )
                    }
                }
            )
        }
    }

    private fun loadFoldersForCurrentBreadcrumb(token: String, alsoLoadShared: Boolean) {
        val targetFolder = _folderPickerState.value.currentFolder
        viewModelScope.launch {
            val childRes = gwsSyncService.listFoldersInParent(token, targetFolder.id)
            val sharedRes = if (alsoLoadShared) {
                gwsSyncService.listSharedFoldersAndDrives(token)
            } else {
                null
            }
            childRes.fold(
                onSuccess = { folders ->
                    val enriched = folders.map { child ->
                        child.copy(pathDisplay = "${targetFolder.pathDisplay} / ${child.name}")
                    }
                    _folderPickerState.update { state ->
                        state.copy(
                            childFolders = enriched,
                            sharedFolders = sharedRes?.getOrNull() ?: state.sharedFolders,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    if (isGwsAuthError(err)) {
                        markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                    }
                    _folderPickerState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage ?: "フォルダ一覧を取得できませんでした。"
                        )
                    }
                }
            )
        }
    }

    fun preparePickedFilesForUpload(
        files: List<LocalPickedFile>,
        destination: DriveFolderRef = _defaultDriveFolder.value
    ) {
        if (files.isEmpty()) return
        _uploadState.value = DriveUploadUiState(
            items = files.map { PendingUploadItem(picked = it, editableName = it.displayName) },
            destinationFolder = destination,
            isUploading = false,
            needsFolderReselect = false,
            folderErrorMessage = null,
            summaryMessage = null,
            allFinishedSuccessfully = false
        )
    }

    fun updateUploadDestinationFolder(folder: DriveFolderRef, rememberAsDefault: Boolean = true) {
        if (rememberAsDefault) {
            setDefaultDriveFolder(folder)
        }
        _uploadState.update { state ->
            state.copy(
                destinationFolder = folder,
                needsFolderReselect = false,
                folderErrorMessage = null,
                items = state.items.map { item ->
                    if (item.status == UploadItemStatus.DUPLICATE_CONFLICT || item.status == UploadItemStatus.FAILED) {
                        item.copy(
                            status = UploadItemStatus.PENDING,
                            duplicateSuggestion = null,
                            allowSameNameConfirmed = false,
                            errorMessage = null
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun updatePendingUploadFileName(uploadId: String, newName: String) {
        _uploadState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.picked.uploadId == uploadId && item.status != UploadItemStatus.SUCCEEDED) {
                        item.copy(
                            editableName = newName,
                            duplicateSuggestion = null,
                            allowSameNameConfirmed = false,
                            status = UploadItemStatus.PENDING,
                            errorMessage = null
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun applyDuplicateRename(uploadId: String, suggestedName: String) {
        updatePendingUploadFileName(uploadId, suggestedName)
    }

    fun confirmAllowSameName(uploadId: String) {
        _uploadState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.picked.uploadId == uploadId) {
                        item.copy(
                            allowSameNameConfirmed = true,
                            duplicateSuggestion = null,
                            status = UploadItemStatus.PENDING,
                            errorMessage = null
                        )
                    } else {
                        item
                    }
                }
            )
        }
    }

    fun removePendingUploadItem(uploadId: String) {
        _uploadState.update { state ->
            state.copy(items = state.items.filterNot { it.picked.uploadId == uploadId })
        }
    }

    fun clearUploadState() {
        _uploadState.value = DriveUploadUiState(destinationFolder = _defaultDriveFolder.value)
    }

    fun executePendingUploads(appContext: Context) {
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            _uploadState.update {
                it.copy(
                    isUploading = false,
                    summaryMessage = "Googleドライブに保存するにはGoogle Workspace連携が必要です。"
                )
            }
            return
        }
        val safeContext = appContext.applicationContext
        viewModelScope.launch {
            if (!uploadMutex.tryLock()) return@launch
            try {
                val destination = _uploadState.value.destinationFolder
                _uploadState.update {
                    it.copy(
                        isUploading = true,
                        needsFolderReselect = false,
                        folderErrorMessage = null,
                        summaryMessage = null,
                        allFinishedSuccessfully = false
                    )
                }

                // Step 1: Verify destination folder exists and is writable; NEVER silently fall back to root
                val verifyRes = gwsSyncService.verifyWritableFolder(token, destination.id)
                if (verifyRes.isFailure) {
                    val err = verifyRes.exceptionOrNull()
                    if (err != null && isGwsAuthError(err)) {
                        markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                    }
                    _uploadState.update {
                        it.copy(
                            isUploading = false,
                            needsFolderReselect = true,
                            folderErrorMessage = err?.localizedMessage
                                ?: "保存先フォルダを確認できませんでした。別のフォルダを選び直してください。"
                        )
                    }
                    return@launch
                }

                // Step 2: Process each pending or failed item sequentially with duplicate check & idempotency
                val snapshotItems = _uploadState.value.items
                var anyConflictOrFailure = false
                var uploadedNow = 0

                for (item in snapshotItems) {
                    if (item.status == UploadItemStatus.SUCCEEDED) continue
                    val cleanName = DriveDomainLogic.sanitizeDisplayFileName(
                        rawName = item.editableName,
                        fallbackPrefix = "upload",
                        fallbackExt = ""
                    )

                    if (!item.allowSameNameConfirmed) {
                        val dupRes = gwsSyncService.findDuplicateNamesInFolder(token, destination.id, cleanName)
                        if (dupRes.isFailure) {
                            val err = dupRes.exceptionOrNull()
                            if (err is DriveFolderAccessException) {
                                _uploadState.update {
                                    it.copy(
                                        isUploading = false,
                                        needsFolderReselect = true,
                                        folderErrorMessage = err.message
                                    )
                                }
                                return@launch
                            }
                            anyConflictOrFailure = true
                            markUploadItemStatus(
                                uploadId = item.picked.uploadId,
                                status = UploadItemStatus.FAILED,
                                errorMessage = err?.localizedMessage ?: "重複確認に失敗しました。"
                            )
                            continue
                        }
                        val existingNames = dupRes.getOrDefault(emptyList())
                        val hasExactDup = existingNames.any { it.equals(cleanName, ignoreCase = true) }
                        if (hasExactDup) {
                            val suggestion = DriveDomainLogic.suggestUniqueFileName(cleanName, existingNames)
                            anyConflictOrFailure = true
                            _uploadState.update { st ->
                                st.copy(
                                    items = st.items.map { cur ->
                                        if (cur.picked.uploadId == item.picked.uploadId) {
                                            cur.copy(
                                                status = UploadItemStatus.DUPLICATE_CONFLICT,
                                                duplicateSuggestion = suggestion,
                                                errorMessage = "同じファイル名が保存先に存在します（上書きしません）。別名に変更するか確認してください。"
                                            )
                                        } else cur
                                    }
                                )
                            }
                            continue
                        }
                    }

                    markUploadItemStatus(item.picked.uploadId, UploadItemStatus.UPLOADING, null)

                    val bytesResult = runCatching {
                        withContext(Dispatchers.IO) {
                            DriveMediaCache.readBytesFromUri(safeContext, item.picked.uri)
                        }
                    }
                    if (bytesResult.isFailure) {
                        anyConflictOrFailure = true
                        markUploadItemStatus(
                            uploadId = item.picked.uploadId,
                            status = UploadItemStatus.FAILED,
                            errorMessage = bytesResult.exceptionOrNull()?.localizedMessage
                                ?: "ローカルファイルを読み込めませんでした。"
                        )
                        continue
                    }
                    val rawBytes = bytesResult.getOrThrow()

                    val uploadRes = gwsSyncService.uploadBinaryFileToDrive(
                        accessToken = token,
                        parentFolderId = destination.id,
                        fileName = cleanName,
                        mimeType = item.picked.mimeType,
                        bytes = rawBytes,
                        uploadId = item.picked.uploadId
                    )
                    uploadRes.fold(
                        onSuccess = { remoteFile ->
                            uploadedNow++
                            val format = remoteFile.format
                            val contentForFirestore = if (format.isBinaryMedia) {
                                NoteFileMetaCodec.encode(
                                    DriveFileMeta(
                                        fileSizeBytes = remoteFile.sizeBytes ?: rawBytes.size.toLong(),
                                        modifiedEpochMillis = remoteFile.modifiedEpochMillis ?: System.currentTimeMillis(),
                                        parentFolderId = destination.id,
                                        parentFolderName = destination.name,
                                        thumbnailLink = remoteFile.thumbnailLink,
                                        isTrashedOrMissing = false
                                    )
                                )
                            } else {
                                rawBytes.toString(Charsets.UTF_8).take(48_000)
                            }
                            val deterministicId = DriveDomainLogic.buildDeterministicDriveNoteDocId(remoteFile.id)
                            val noteRecord = NoteItem(
                                id = deterministicId,
                                userId = currentUserId,
                                title = remoteFile.name.take(200),
                                content = contentForFirestore,
                                pinned = false,
                                colorKey = "IVORY",
                                tags = listOf("Drive"),
                                syncSource = SyncSource.GWS_DRIVE.wireValue,
                                gwsFileId = remoteFile.id,
                                gwsMimeType = remoteFile.mimeType,
                                gwsWebViewLink = remoteFile.webViewLink
                            )
                            repository.saveNote(
                                userId = currentUserId,
                                note = noteRecord,
                                createWithExplicitId = true
                            )
                            // Immediately reflect uploaded file in list, search, and attachment picker
                            _driveBrowseState.update { st ->
                                st.copy(remoteFiles = (listOf(remoteFile) + st.remoteFiles).distinctBy { it.id })
                            }
                            _uploadState.update { st ->
                                st.copy(
                                    items = st.items.map { cur ->
                                        if (cur.picked.uploadId == item.picked.uploadId) {
                                            cur.copy(
                                                editableName = remoteFile.name,
                                                status = UploadItemStatus.SUCCEEDED,
                                                errorMessage = null,
                                                uploadedDriveFileId = remoteFile.id
                                            )
                                        } else cur
                                    }
                                )
                            }
                        },
                        onFailure = { err ->
                            anyConflictOrFailure = true
                            if (err is DriveFolderAccessException) {
                                _uploadState.update {
                                    it.copy(
                                        isUploading = false,
                                        needsFolderReselect = true,
                                        folderErrorMessage = err.message
                                    )
                                }
                                markUploadItemStatus(item.picked.uploadId, UploadItemStatus.FAILED, err.message)
                                return@launch
                            }
                            if (isGwsAuthError(err)) {
                                markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                            }
                            markUploadItemStatus(
                                uploadId = item.picked.uploadId,
                                status = UploadItemStatus.FAILED,
                                errorMessage = err.localizedMessage ?: "アップロードに失敗しました。再試行できます。"
                            )
                        }
                    )
                }

                if (uploadedNow > 0) {
                    setDefaultDriveFolder(destination)
                }

                val finalItems = _uploadState.value.items
                val allSucceeded = finalItems.isNotEmpty() && finalItems.all { it.status == UploadItemStatus.SUCCEEDED }
                _uploadState.update { st ->
                    st.copy(
                        isUploading = false,
                        allFinishedSuccessfully = allSucceeded,
                        summaryMessage = when {
                            allSucceeded -> "${finalItems.size}件のファイルを「${destination.name}」へ保存しました"
                            st.hasDuplicateConflict -> "同名ファイルが見つかりました。ファイル名を変更するか確認して続行してください。"
                            anyConflictOrFailure -> "一部のファイルでエラーが発生しました。選択を保持したまま再試行できます。"
                            else -> null
                        }
                    )
                }
                if (allSucceeded) {
                    _snackbarMessage.value = "${finalItems.size}件のファイルをGoogleドライブへ保存しました"
                }
            } finally {
                uploadMutex.unlock()
            }
        }
    }

    private fun markUploadItemStatus(uploadId: String, status: UploadItemStatus, errorMessage: String?) {
        _uploadState.update { st ->
            st.copy(
                items = st.items.map { cur ->
                    if (cur.picked.uploadId == uploadId) {
                        cur.copy(status = status, errorMessage = errorMessage)
                    } else cur
                }
            )
        }
    }

    fun openMediaPreview(appContext: Context, item: UnifiedNoteListItem) {
        val safeContext = appContext.applicationContext
        val fileId = item.gwsFileId
        if (fileId.isNullOrBlank()) {
            _mediaPreviewState.value = MediaPreviewUiState(
                item = item,
                isLoading = false,
                errorMessage = "プレビュー対象のDriveファイルIDが見つかりません。",
                isBrokenOrMissing = true
            )
            return
        }
        val targetFile = DriveMediaCache.getPreviewCacheFile(
            context = safeContext,
            fileId = fileId,
            mimeType = item.mimeType,
            fileName = item.title
        )
        val token = gwsAccessToken
        if (token.isNullOrBlank()) {
            if (targetFile.exists() && targetFile.length() > 0L) {
                _mediaPreviewState.value = MediaPreviewUiState(
                    item = item,
                    isLoading = false,
                    cachedFile = targetFile
                )
            } else {
                _mediaPreviewState.value = MediaPreviewUiState(
                    item = item,
                    isLoading = false,
                    errorMessage = "Google Workspaceと連携するとファイル本体を読み込んで表示できます。"
                )
            }
            return
        }

        _mediaPreviewState.value = MediaPreviewUiState(item = item, isLoading = true)
        viewModelScope.launch {
            gwsSyncService.downloadDriveFileToCache(
                accessToken = token,
                fileId = fileId,
                targetFile = targetFile
            ).fold(
                onSuccess = { downloaded ->
                    _mediaPreviewState.update { cur ->
                        if (cur?.item?.gwsFileId == fileId) {
                            cur.copy(isLoading = false, cachedFile = downloaded, errorMessage = null, isBrokenOrMissing = false)
                        } else cur
                    }
                },
                onFailure = { err ->
                    val missing = (err as? DriveFileAccessException)?.isMissingOrForbidden == true
                    if (!missing && isGwsAuthError(err)) {
                        markNeedsReauth("Google Workspaceの認証期限が切れました。再連携してください。")
                    }
                    if (missing && item.noteItem != null && item.noteItem.isBinaryMedia) {
                        // Persist broken flag so referencing attachments reflect safe broken status
                        val brokenMeta = (item.noteItem.fileMeta ?: DriveFileMeta()).copy(isTrashedOrMissing = true)
                        repository.saveNote(
                            userId = currentUserId,
                            note = item.noteItem.copy(content = NoteFileMetaCodec.encode(brokenMeta))
                        )
                    }
                    _mediaPreviewState.update { cur ->
                        if (cur?.item?.gwsFileId == fileId) {
                            cur.copy(
                                isLoading = false,
                                errorMessage = err.localizedMessage ?: "ファイルの読み込みに失敗しました。",
                                isBrokenOrMissing = missing
                            )
                        } else cur
                    }
                }
            )
        }
    }

    fun dismissMediaPreview() {
        _mediaPreviewState.value = null
    }

    fun openUnifiedTextNoteForEdit(
        item: UnifiedNoteListItem,
        onReady: (NoteItem) -> Unit
    ) {
        item.noteItem?.let { existing ->
            onReady(existing)
            return
        }
        val fileId = item.gwsFileId ?: return
        val deterministicId = DriveDomainLogic.buildDeterministicDriveNoteDocId(fileId)
        val draft = NoteItem(
            id = deterministicId,
            userId = currentUserId,
            title = item.title,
            content = "",
            tags = listOf("Drive"),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = fileId,
            gwsMimeType = item.mimeType,
            gwsWebViewLink = item.webViewLink
        )
        onReady(draft)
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
            // Intentionally keep existing entity->note links so entities referencing a deleted note
            // surface a safe "broken attachment" state with an explicit detach action instead of crashing.
            repository.deleteNote(currentUserId, note.id).fold(
                onSuccess = { _snackbarMessage.value = "メモを削除しました" },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "メモの削除に失敗しました。" }
            )
        }
    }

    // --- SAVED PLACES, GOOGLE PLACES (NEW) & MAP GEOCODING ---

    fun savePlace(place: SavedPlace, onSaved: (String) -> Unit = {}) {
        viewModelScope.launch {
            val sanitized = if (place.placeSource == PlaceSource.PLACES) {
                place.copy(address = "")
            } else {
                place
            }
            repository.savePlace(currentUserId, sanitized).fold(
                onSuccess = { savedId ->
                    _refreshFailuresByPlaceId.update { it - savedId }
                    _snackbarMessage.value = "場所「${sanitized.name}」を保存しました"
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
                onSuccess = {
                    _refreshFailuresByPlaceId.update { it - place.id }
                    _snackbarMessage.value = "保存場所を削除しました"
                },
                onFailure = { err -> _snackbarMessage.value = err.localizedMessage ?: "場所の削除に失敗しました。" }
            )
        }
    }

    fun onPlaceQueryChanged(query: String, biasLat: Double?, biasLng: Double?) {
        autocompleteJob?.cancel()
        if (query.isBlank()) {
            _placeSearchUiState.value = PlaceSearchUiState()
            return
        }
        val activeSession = _placeSearchUiState.value.sessionToken.ifBlank { UUID.randomUUID().toString() }
        val trimmed = query.trim()
        _placeSearchUiState.update {
            it.copy(
                query = query,
                sessionToken = activeSession,
                errorMessage = null,
                statusNote = if (trimmed.length < 2) null else it.statusNote,
                isFetchingSuggestions = trimmed.length >= 2 && placesSearchRepository.hasValidPlacesApiKey()
            )
        }
        if (trimmed.length < 2) {
            _placeSearchUiState.update { it.copy(suggestions = emptyList(), isFetchingSuggestions = false) }
            return
        }
        autocompleteJob = viewModelScope.launch {
            delay(280L)
            when (val outcome = placesSearchRepository.autocomplete(trimmed, activeSession, biasLat, biasLng)) {
                is PlaceOutcome.Success -> {
                    _placeSearchUiState.update { state ->
                        if (state.query != query) state
                        else state.copy(
                            suggestions = outcome.data,
                            isFetchingSuggestions = false,
                            provider = if (outcome.usedFallbackNominatim) null else PlaceSearchSource.GOOGLE_PLACES,
                            statusNote = outcome.note
                        )
                    }
                }
                is PlaceOutcome.QuotaExceeded -> {
                    _placeSearchUiState.update { state ->
                        if (state.query != query) state
                        else state.copy(
                            suggestions = emptyList(),
                            isFetchingSuggestions = false,
                            statusNote = outcome.message
                        )
                    }
                }
                is PlaceOutcome.Error -> {
                    _placeSearchUiState.update { state ->
                        if (state.query != query) state
                        else state.copy(
                            suggestions = emptyList(),
                            isFetchingSuggestions = false,
                            errorMessage = outcome.message
                        )
                    }
                }
            }
        }
    }

    fun selectAutocompleteSuggestion(
        suggestion: PlaceAutocompleteSuggestion,
        onFocused: (Double, Double) -> Unit = { _, _ -> }
    ) {
        val token = _placeSearchUiState.value.sessionToken
        _placeSearchUiState.update {
            it.copy(isResolvingDetails = true, errorMessage = null)
        }
        viewModelScope.launch {
            when (val outcome = placesSearchRepository.getPlaceDetailsForSelection(suggestion.placeId, token)) {
                is PlaceOutcome.Success -> {
                    _placeSearchUiState.update {
                        it.copy(
                            suggestions = emptyList(),
                            results = emptyList(),
                            isResolvingDetails = false,
                            provider = PlaceSearchSource.GOOGLE_PLACES,
                            statusNote = null,
                            errorMessage = null,
                            sessionToken = UUID.randomUUID().toString()
                        )
                    }
                    _pendingDroppedPin.value = outcome.data
                    onFocused(outcome.data.latitude, outcome.data.longitude)
                }
                is PlaceOutcome.QuotaExceeded -> {
                    _placeSearchUiState.update {
                        it.copy(isResolvingDetails = false, errorMessage = outcome.message)
                    }
                }
                is PlaceOutcome.Error -> {
                    _placeSearchUiState.update {
                        it.copy(isResolvingDetails = false, errorMessage = outcome.message)
                    }
                }
            }
        }
    }

    fun submitPlaceSearch(query: String, biasLat: Double? = null, biasLng: Double? = null) {
        autocompleteJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            clearSearchResults()
            return
        }
        _placeSearchUiState.update {
            it.copy(
                query = query,
                suggestions = emptyList(),
                isFetchingSuggestions = false,
                isSearching = true,
                errorMessage = null,
                statusNote = null
            )
        }
        viewModelScope.launch {
            when (val outcome = placesSearchRepository.searchPlacesWithFallback(trimmed, biasLat, biasLng)) {
                is PlaceOutcome.Success -> {
                    _placeSearchUiState.update {
                        it.copy(
                            results = outcome.data,
                            isSearching = false,
                            provider = if (outcome.usedFallbackNominatim) {
                                PlaceSearchSource.NOMINATIM
                            } else {
                                PlaceSearchSource.GOOGLE_PLACES
                            },
                            statusNote = outcome.note ?: if (outcome.data.isEmpty()) "該当する場所が見つかりませんでした" else null,
                            errorMessage = null
                        )
                    }
                }
                is PlaceOutcome.QuotaExceeded -> {
                    _placeSearchUiState.update {
                        it.copy(
                            results = emptyList(),
                            isSearching = false,
                            errorMessage = outcome.message
                        )
                    }
                }
                is PlaceOutcome.Error -> {
                    _placeSearchUiState.update {
                        it.copy(
                            results = emptyList(),
                            isSearching = false,
                            errorMessage = outcome.message
                        )
                    }
                }
            }
        }
    }

    fun clearSearchResults() {
        autocompleteJob?.cancel()
        _placeSearchUiState.value = PlaceSearchUiState()
    }

    fun refreshExpiredPlacesIfNeeded(places: List<SavedPlace>) {
        val expired = places.filter { PlaceDomainLogic.isGooglePlaceCoordinateExpired(it) }
        if (expired.isEmpty()) return
        expired.forEach { place ->
            refreshSingleExpiredPlace(place)
        }
    }

    fun refreshSingleExpiredPlace(place: SavedPlace) {
        if (place.id.isBlank() || place.placeSource != PlaceSource.PLACES) return
        if (!PlaceDomainLogic.isGooglePlaceCoordinateExpired(place)) return
        if (!refreshingPlaceIds.add(place.id)) return

        viewModelScope.launch {
            try {
                val gid = place.googlePlaceId?.trim()?.takeIf { it.isNotEmpty() }
                if (gid == null) {
                    _refreshFailuresByPlaceId.update {
                        it + (place.id to "Google Place IDが未保存のため座標を更新できません")
                    }
                    return@launch
                }
                placesSearchRepository.refreshCoordinatesOnly(gid).fold(
                    onSuccess = { (newLat, newLng) ->
                        val updated = place.copy(
                            address = "",
                            latitude = newLat,
                            longitude = newLng,
                            coordCachedAtEpochMillis = System.currentTimeMillis()
                        )
                        repository.savePlace(currentUserId, updated).onSuccess {
                            _refreshFailuresByPlaceId.update { it - place.id }
                        }.onFailure { err ->
                            _refreshFailuresByPlaceId.update {
                                it + (place.id to "座標の保存更新に失敗しました: ${err.localizedMessage ?: "エラー"}")
                            }
                        }
                    },
                    onFailure = { err ->
                        _refreshFailuresByPlaceId.update {
                            it + (place.id to (err.localizedMessage ?: "Google Places座標の再取得に失敗しました"))
                        }
                    }
                )
            } finally {
                refreshingPlaceIds.remove(place.id)
            }
        }
    }

    fun dropPinAt(latitude: Double, longitude: Double) {
        _pendingDroppedPin.value = PlaceSearchResult(
            displayName = "住所を取得中…",
            shortName = "%.4f, %.4f".format(latitude, longitude),
            latitude = latitude,
            longitude = longitude,
            source = PlaceSearchSource.PIN_DROP
        )
        viewModelScope.launch {
            placesSearchRepository.reverseGeocode(latitude, longitude).onSuccess { result ->
                _pendingDroppedPin.value = result
            }
        }
    }

    fun setPendingPinFromSearchResult(result: PlaceSearchResult) {
        _pendingDroppedPin.value = result
    }

    fun clearDroppedPin() {
        _pendingDroppedPin.value = null
    }

    // --- SEAMLESS BIDIRECTIONAL LINKING & MULTI-NOTE ATTACHMENTS ---

    fun attachNotesToEntity(
        sourceType: EntityType,
        sourceId: String,
        noteIds: List<String>
    ) {
        val distinctIds = noteIds.filter { it.isNotBlank() }.distinct()
        if (sourceId.isBlank() || distinctIds.isEmpty()) return
        viewModelScope.launch {
            var addedCount = 0
            for (noteId in distinctIds) {
                repository.createLink(currentUserId, sourceType, sourceId, EntityType.NOTE, noteId)
                    .onSuccess { addedCount++ }
            }
            if (addedCount > 0) {
                _snackbarMessage.value = "メモ・ファイルを${addedCount}件添付しました"
            }
        }
    }

    /**
     * Attaches any selected Note, PDF, or Image (whether already in Firestore or browsed from
     * Google Drive) by reference ID only — never duplicating the Drive file or Note record.
     */
    fun attachUnifiedItemsToEntity(
        sourceType: EntityType,
        sourceId: String,
        items: List<UnifiedNoteListItem>
    ) {
        if (sourceId.isBlank() || items.isEmpty()) return
        viewModelScope.launch {
            val snap = currentSnapshot()
            var addedCount = 0
            for (item in items) {
                val targetNoteId = when {
                    item.noteItem != null && item.noteItem.id.isNotBlank() -> item.noteItem.id
                    !item.gwsFileId.isNullOrBlank() -> {
                        val existing = snap.notes.firstOrNull { it.gwsFileId == item.gwsFileId }
                        if (existing != null && existing.id.isNotBlank()) {
                            existing.id
                        } else {
                            val deterministicId = DriveDomainLogic.buildDeterministicDriveNoteDocId(item.gwsFileId)
                            val contentVal = if (item.format.isBinaryMedia) {
                                NoteFileMetaCodec.encode(
                                    DriveFileMeta(
                                        fileSizeBytes = item.fileSizeBytes,
                                        modifiedEpochMillis = item.updatedEpochMillis.takeIf { it > 0L },
                                        parentFolderId = item.parentFolderId,
                                        parentFolderName = item.parentFolderName,
                                        thumbnailLink = item.thumbnailLink,
                                        isTrashedOrMissing = false
                                    )
                                )
                            } else {
                                item.previewText
                            }
                            val refNote = NoteItem(
                                id = deterministicId,
                                userId = currentUserId,
                                title = item.title.take(200),
                                content = contentVal,
                                pinned = false,
                                colorKey = "IVORY",
                                tags = listOf("Drive"),
                                syncSource = SyncSource.GWS_DRIVE.wireValue,
                                gwsFileId = item.gwsFileId,
                                gwsMimeType = item.mimeType,
                                gwsWebViewLink = item.webViewLink
                            )
                            repository.saveNote(currentUserId, refNote, createWithExplicitId = true)
                                .getOrNull()
                        }
                    }
                    else -> null
                }
                if (!targetNoteId.isNullOrBlank()) {
                    repository.createLink(currentUserId, sourceType, sourceId, EntityType.NOTE, targetNoteId)
                        .onSuccess { addedCount++ }
                }
            }
            if (addedCount > 0) {
                _snackbarMessage.value = "メモ・ファイルを${addedCount}件添付しました"
            }
        }
    }

    fun linkEntities(
        sourceType: EntityType,
        sourceId: String,
        targetType: EntityType,
        targetId: String
    ) {
        viewModelScope.launch {
            repository.createLink(currentUserId, sourceType, sourceId, targetType, targetId).fold(
                onSuccess = {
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
                onSuccess = { _snackbarMessage.value = "添付・リンクを解除しました" },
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
