package com.example

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.findActivity
import com.example.auth.signOutUser
import com.example.data.WorkspaceRepository
import com.example.data.gws.GwsAuthManager
import com.example.data.gws.GwsAuthResult
import com.example.data.gws.GwsSyncService
import com.example.data.map.PlaceGeocodingRepository
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.NoteItem
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.example.ui.components.GwsStatusChip
import com.example.ui.components.GwsSyncSheet
import com.example.ui.components.LinkPickerSheet
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CalendarScreen
import com.example.ui.screens.EventEditorSheet
import com.example.ui.screens.MapScreen
import com.example.ui.screens.NoteEditorSheet
import com.example.ui.screens.NotesScreen
import com.example.ui.screens.TaskEditorSheet
import com.example.ui.screens.TasksScreen
import com.example.ui.screens.TodayHubScreen
import com.example.ui.theme.LinkPlanTheme
import com.example.viewmodel.LinkPlanViewModel
import com.example.viewmodel.WorkspaceSnapshot
import com.example.viewmodel.WorkspaceUiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LinkPlanTheme {
                LinkPlanRoot()
            }
        }
    }
}

private data class NavDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_DESTINATIONS = listOf(
    NavDestination(R.string.nav_today, Icons.Filled.Home, Icons.Outlined.Home, "nav_tab_home"),
    NavDestination(R.string.nav_calendar, Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_tab_calendar"),
    NavDestination(R.string.nav_tasks, Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle, "nav_tab_tasks"),
    NavDestination(R.string.nav_notes, Icons.Filled.Description, Icons.Outlined.Description, "nav_tab_notes"),
    NavDestination(R.string.nav_map, Icons.Filled.LocationOn, Icons.Outlined.LocationOn, "nav_tab_map")
)

private data class LinkPickerRequest(
    val sourceType: EntityType,
    val sourceId: String,
    val initialTab: EntityType? = null
)

@Composable
private fun LinkPlanRoot() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            LinkPlanAuthenticatedApp(
                currentUserId = user.uid,
                userEmail = user.email
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkPlanAuthenticatedApp(
    currentUserId: String,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: LinkPlanViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repo = WorkspaceRepository(db)
                val gwsService = GwsSyncService(repo)
                val geocodingRepo = PlaceGeocodingRepository()
                LinkPlanViewModel(repo, gwsService, geocodingRepo, currentUserId)
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gwsSyncState by viewModel.gwsSyncState.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val isSearchingPlaces by viewModel.isSearchingPlaces.collectAsStateWithLifecycle()
    val pendingDroppedPin by viewModel.pendingDroppedPin.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showGwsSheet by remember { mutableStateOf(false) }

    var editingEvent by remember { mutableStateOf<ScheduleEvent?>(null) }
    var editingTask by remember { mutableStateOf<TaskItem?>(null) }
    var editingNote by remember { mutableStateOf<NoteItem?>(null) }
    var linkPickerRequest by remember { mutableStateOf<LinkPickerRequest?>(null) }
    var pendingEventForLocationPick by remember { mutableStateOf<ScheduleEvent?>(null) }
    var focusedMapPlaceId by remember { mutableStateOf<String?>(null) }

    // Back navigation returns to Home tab when on a secondary tab
    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    // Google Workspace OAuth AuthorizationClient resolution launcher
    val gwsResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val activity = context.findActivity()
        if (activityResult.resultCode == Activity.RESULT_OK && activity != null) {
            when (val res = GwsAuthManager.extractTokenFromResolutionIntent(activity, activityResult.data)) {
                is GwsAuthResult.Authorized -> viewModel.onGwsAuthorized(res.accessToken, triggerSync = true)
                is GwsAuthResult.Failure -> viewModel.onGwsAuthError(res.message)
                is GwsAuthResult.NeedsResolution -> viewModel.onGwsAuthError("追加の承認が必要です。")
            }
        } else {
            viewModel.onGwsAuthError("Google Workspace連携の承認がキャンセルされました。")
        }
    }

    fun launchGwsAuthorization() {
        val activity = context.findActivity()
        if (activity == null) {
            viewModel.onGwsAuthError("Activityコンテキストを取得できませんでした。")
            return
        }
        scope.launch {
            when (val authRes = GwsAuthManager.requestWorkspaceAuthorization(activity)) {
                is GwsAuthResult.Authorized -> viewModel.onGwsAuthorized(authRes.accessToken, triggerSync = true)
                is GwsAuthResult.NeedsResolution -> {
                    gwsResolutionLauncher.launch(
                        IntentSenderRequest.Builder(authRes.pendingIntent.intentSender).build()
                    )
                }
                is GwsAuthResult.Failure -> viewModel.onGwsAuthError(authRes.message)
            }
        }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val snapshot = (uiState as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()

    fun openLinkedItem(item: LinkedItemSummary) {
        when (item.entityType) {
            EntityType.EVENT -> {
                snapshot.events.firstOrNull { it.id == item.entityId }?.let { evt ->
                    selectedDateMillis = evt.startEpochMillis
                    selectedTab = 1
                    editingEvent = evt
                }
            }
            EntityType.TASK -> {
                snapshot.tasks.firstOrNull { it.id == item.entityId }?.let { task ->
                    selectedTab = 2
                    editingTask = task
                }
            }
            EntityType.NOTE -> {
                snapshot.notes.firstOrNull { it.id == item.entityId }?.let { note ->
                    selectedTab = 3
                    editingNote = note
                }
            }
            EntityType.PLACE -> {
                focusedMapPlaceId = item.entityId
                selectedTab = 4
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedWidth = maxWidth >= 700.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isExpandedWidth) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    Spacer(modifier = Modifier.height(16.dp))
                    NAV_DESTINATIONS.forEachIndexed { index, dest ->
                        val selected = selectedTab == index
                        NavigationRailItem(
                            selected = selected,
                            onClick = { selectedTab = index },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes)
                                )
                            },
                            label = { Text(stringResource(dest.labelRes)) },
                            modifier = Modifier.testTag(dest.testTag)
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        actions = {
                            GwsStatusChip(
                                syncState = gwsSyncState,
                                onClick = { showGwsSheet = true },
                                modifier = Modifier.padding(end = 10.dp)
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                },
                bottomBar = {
                    if (!isExpandedWidth) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            NAV_DESTINATIONS.forEachIndexed { index, dest ->
                                val selected = selectedTab == index
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { selectedTab = index },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                },
                floatingActionButton = {
                    if (selectedTab != 4) {
                        FloatingActionButton(
                            onClick = {
                                when (selectedTab) {
                                    0, 1 -> editingEvent = ScheduleEvent(
                                        startEpochMillis = selectedDateMillis,
                                        endEpochMillis = selectedDateMillis + 3_600_000L
                                    )
                                    2 -> editingTask = TaskItem()
                                    3 -> editingNote = NoteItem()
                                }
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.testTag("main_fab_add")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = when (selectedTab) {
                                    0, 1 -> "新しい予定を追加"
                                    2 -> "新しいタスクを追加"
                                    else -> "新しいメモを追加"
                                }
                            )
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    when (val state = uiState) {
                        is WorkspaceUiState.Loading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(34.dp))
                                    Text(
                                        text = "ワークスペースを読み込み中…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is WorkspaceUiState.Error -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "読み込みエラー: ${state.message}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        is WorkspaceUiState.Ready -> {
                            val contentModifier = if (selectedTab == 4) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 720.dp)
                            }
                            when (selectedTab) {
                                0 -> TodayHubScreen(
                                    snapshot = state.snapshot,
                                    syncState = gwsSyncState,
                                    onOpenGwsSync = { showGwsSheet = true },
                                    onNavigateTab = { selectedTab = it },
                                    onQuickAddEvent = {
                                        editingEvent = ScheduleEvent(
                                            startEpochMillis = System.currentTimeMillis(),
                                            endEpochMillis = System.currentTimeMillis() + 3_600_000L
                                        )
                                    },
                                    onQuickAddTask = { editingTask = TaskItem() },
                                    onQuickAddNote = { editingNote = NoteItem() },
                                    onEventClick = { editingEvent = it },
                                    onTaskClick = { editingTask = it },
                                    onToggleTask = { viewModel.toggleTaskCompleted(it) },
                                    onNoteClick = { editingNote = it },
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                1 -> CalendarScreen(
                                    snapshot = state.snapshot,
                                    selectedDateMillis = selectedDateMillis,
                                    onSelectDate = { selectedDateMillis = it },
                                    onEditEvent = { editingEvent = it },
                                    onCreateEventForDate = { dayMs ->
                                        editingEvent = ScheduleEvent(
                                            startEpochMillis = dayMs,
                                            endEpochMillis = dayMs + 3_600_000L
                                        )
                                    },
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                2 -> TasksScreen(
                                    snapshot = state.snapshot,
                                    onToggleTask = { viewModel.toggleTaskCompleted(it) },
                                    onEditTask = { editingTask = it },
                                    onQuickLinkNoteToTask = { task ->
                                        linkPickerRequest = LinkPickerRequest(
                                            sourceType = EntityType.TASK,
                                            sourceId = task.id,
                                            initialTab = EntityType.NOTE
                                        )
                                    },
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                3 -> NotesScreen(
                                    snapshot = state.snapshot,
                                    onEditNote = { editingNote = it },
                                    onTogglePin = { viewModel.toggleNotePinned(it) },
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                4 -> MapScreen(
                                    snapshot = state.snapshot,
                                    searchResults = searchResults,
                                    isSearching = isSearchingPlaces,
                                    pendingDroppedPin = pendingDroppedPin,
                                    pendingEventForLocationPick = pendingEventForLocationPick,
                                    focusedPlaceId = focusedMapPlaceId,
                                    onSearchPlaces = { viewModel.searchPlaces(it) },
                                    onClearSearch = { viewModel.clearSearchResults() },
                                    onDropPin = { lat, lng -> viewModel.dropPinAt(lat, lng) },
                                    onClearDroppedPin = { viewModel.clearDroppedPin() },
                                    onSavePlace = { place, onSaved -> viewModel.savePlace(place, onSaved) },
                                    onDeletePlace = { viewModel.deletePlace(it) },
                                    onAttachPlaceToEvent = { evt, place ->
                                        viewModel.attachPlaceToEvent(evt, place)
                                    },
                                    onCreateEventAtPlace = { place ->
                                        val now = System.currentTimeMillis()
                                        selectedTab = 1
                                        editingEvent = ScheduleEvent(
                                            title = "${place.name}での予定",
                                            startEpochMillis = now,
                                            endEpochMillis = now + 3_600_000L,
                                            locationName = place.name,
                                            locationAddress = place.address,
                                            latitude = place.latitude,
                                            longitude = place.longitude,
                                            placeId = place.id
                                        )
                                    },
                                    onAddLinkToPlace = { place ->
                                        linkPickerRequest = LinkPickerRequest(
                                            sourceType = EntityType.PLACE,
                                            sourceId = place.id,
                                            initialTab = EntityType.EVENT
                                        )
                                    },
                                    onLinkedItemClick = ::openLinkedItem,
                                    onUnlinkClick = { viewModel.unlinkEntities(it) },
                                    onCancelLocationPickMode = { pendingEventForLocationPick = null },
                                    onNotify = { viewModel.showMessage(it) },
                                    modifier = contentModifier
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // --- GLOBAL MODAL SHEETS ---

    if (showGwsSheet) {
        GwsSyncSheet(
            userEmail = userEmail,
            syncState = gwsSyncState,
            onConnectGws = { launchGwsAuthorization() },
            onSyncNow = { viewModel.syncNowWithGws() },
            onSignOut = {
                signOutUser(credentialManager, scope)
            },
            onDismiss = { showGwsSheet = false }
        )
    }

    editingEvent?.let { evt ->
        EventEditorSheet(
            initialEvent = evt,
            snapshot = snapshot,
            gwsConnected = gwsSyncState.connected,
            onSave = { updated, sync -> viewModel.saveEvent(updated, sync) },
            onDelete = if (evt.id.isNotBlank()) { toDelete -> viewModel.deleteEvent(toDelete) } else null,
            onAddLinkClick = { targetEvent ->
                linkPickerRequest = LinkPickerRequest(
                    sourceType = EntityType.EVENT,
                    sourceId = targetEvent.id,
                    initialTab = EntityType.NOTE
                )
            },
            onLinkedItemClick = ::openLinkedItem,
            onUnlinkClick = { viewModel.unlinkEntities(it) },
            onPickFromMap = { draft ->
                if (draft.id.isNotBlank()) {
                    pendingEventForLocationPick = draft
                    editingEvent = null
                    selectedTab = 4
                } else if (draft.title.isNotBlank()) {
                    viewModel.saveEvent(draft, gwsSyncState.connected) { savedId ->
                        pendingEventForLocationPick = draft.copy(id = savedId)
                        editingEvent = null
                        selectedTab = 4
                    }
                } else {
                    viewModel.showMessage("先に予定タイトルを入力してからマップで場所を選択してください。")
                }
            },
            onDismiss = { editingEvent = null }
        )
    }

    editingTask?.let { task ->
        TaskEditorSheet(
            initialTask = task,
            snapshot = snapshot,
            gwsConnected = gwsSyncState.connected,
            onSave = { updated, sync -> viewModel.saveTask(updated, sync) },
            onDelete = if (task.id.isNotBlank()) { toDelete -> viewModel.deleteTask(toDelete) } else null,
            onAddLinkClick = { targetTask, initialTab ->
                linkPickerRequest = LinkPickerRequest(
                    sourceType = EntityType.TASK,
                    sourceId = targetTask.id,
                    initialTab = initialTab
                )
            },
            onLinkedItemClick = ::openLinkedItem,
            onUnlinkClick = { viewModel.unlinkEntities(it) },
            onDismiss = { editingTask = null }
        )
    }

    editingNote?.let { note ->
        NoteEditorSheet(
            initialNote = note,
            snapshot = snapshot,
            gwsConnected = gwsSyncState.connected,
            onSave = { updated, sync -> viewModel.saveNote(updated, sync) },
            onDelete = if (note.id.isNotBlank()) { toDelete -> viewModel.deleteNote(toDelete) } else null,
            onAddLinkClick = { targetNote ->
                linkPickerRequest = LinkPickerRequest(
                    sourceType = EntityType.NOTE,
                    sourceId = targetNote.id,
                    initialTab = EntityType.TASK
                )
            },
            onLinkedItemClick = ::openLinkedItem,
            onUnlinkClick = { viewModel.unlinkEntities(it) },
            onDismiss = { editingNote = null }
        )
    }

    linkPickerRequest?.let { req ->
        LinkPickerSheet(
            sourceType = req.sourceType,
            sourceId = req.sourceId,
            snapshot = snapshot,
            initialTab = req.initialTab,
            onSelectTarget = { targetType, targetId ->
                viewModel.linkEntities(req.sourceType, req.sourceId, targetType, targetId)
            },
            onDismiss = { linkPickerRequest = null }
        )
    }
}
