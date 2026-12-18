package com.example

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.findActivity
import com.example.auth.signOutUser
import com.example.data.FileWorkspaceLocalCacheStore
import com.example.data.SharedPrefsAppThemePreferencesStore
import com.example.data.SharedPrefsCalendarPreferencesStore
import com.example.data.SharedPrefsCalendarViewModeStore
import com.example.data.SharedPrefsDriveFolderPreferencesStore
import com.example.data.SharedPrefsPlacesQuotaStore
import com.example.data.WorkspaceRepository
import com.example.data.gws.DriveMediaCache
import com.example.data.gws.DrivePickerClient
import com.example.data.gws.DrivePickerLaunchResult
import com.example.data.gws.DrivePickerOutcome
import com.example.data.gws.GwsAuthManager
import com.example.data.gws.GwsAuthResult
import com.example.data.gws.GwsSyncService
import com.example.data.gws.SharedPrefsGwsLinkStore
import com.example.data.gws.SharedPrefsGwsSyncStateStore
import com.example.data.gws.SharedPrefsLinkPlanRootFolderStore
import com.example.data.map.PlaceGeocodingRepository
import com.example.data.map.PlacesSearchRepository
import com.example.data.pdf.DocumentScannerClient
import com.example.data.pdf.ScanLaunchResult
import com.example.data.pdf.ScanOutcome
import com.example.model.AppThemeId
import com.example.model.BottomNavSummaryDisplayModel
import com.example.model.DriveCreationBoardReducer
import com.example.model.DriveCreationPendingFile
import com.example.model.DriveDomainLogic
import com.example.model.DriveFolderTreeLogic
import com.example.model.EntityType
import com.example.model.FileSourceMethod
import com.example.model.FolderCreateAttribute
import com.example.model.LinkedItemSummary
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.PdfCreateMethod
import com.example.model.PhotoPdfPageDraft
import com.example.model.PhotoSourceMethod
import com.example.model.ScheduleEvent
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.ThemeMode
import com.example.model.UnifiedNoteListItem
import com.example.ui.components.FolderItemCreateBoardSheet
import com.example.ui.components.LinkPickerSheet
import com.example.ui.components.MediaPreviewDialog
import com.example.ui.components.MinimalGwsStatusAction
import com.example.ui.components.NoteAttachmentPickerSheet
import com.example.ui.components.SettingsSheet
import java.io.File
import java.util.UUID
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
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.LinkPlanViewModel
import com.example.viewmodel.WorkspaceSnapshot
import com.example.viewmodel.WorkspaceUiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val themePrefs = SharedPrefsAppThemePreferencesStore(applicationContext)
        val initialUid = Firebase.auth.currentUser?.uid.orEmpty()
        val initialTheme = themePrefs.getTheme(initialUid)
        val initialThemeMode = themePrefs.getThemeMode(initialUid)
        setContent {
            LinkPlanAppHost(
                themePrefs = themePrefs,
                initialTheme = initialTheme,
                initialThemeMode = initialThemeMode
            )
        }
    }
}

private data class NavDestination(
    val tabIndex: Int,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val WORKSPACE_NAV_DESTINATIONS = listOf(
    NavDestination(1, R.string.nav_calendar, Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth, "nav_tab_calendar"),
    NavDestination(2, R.string.nav_tasks, Icons.Filled.CheckCircle, Icons.Outlined.CheckCircle, "nav_tab_tasks"),
    NavDestination(3, R.string.nav_notes, Icons.Filled.Description, Icons.Outlined.Description, "nav_tab_notes"),
    NavDestination(4, R.string.nav_map, Icons.Filled.LocationOn, Icons.Outlined.LocationOn, "nav_tab_map")
)

private data class LinkPickerRequest(
    val sourceType: EntityType,
    val sourceId: String,
    val initialTab: EntityType? = null
)

@Composable
private fun LinkPlanAppHost(
    themePrefs: SharedPrefsAppThemePreferencesStore,
    initialTheme: AppThemeId,
    initialThemeMode: ThemeMode
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var appTheme by remember { mutableStateOf(initialTheme) }
    var themeMode by remember { mutableStateOf(initialThemeMode) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(currentUser?.uid) {
        val uid = currentUser?.uid.orEmpty()
        appTheme = themePrefs.getTheme(uid)
        themeMode = themePrefs.getThemeMode(uid)
    }

    LinkPlanTheme(
        appTheme = appTheme,
        themeMode = themeMode
    ) {
        val isDark = LocalIsDarkTheme.current
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val activity = view.context.findActivity() ?: return@SideEffect
                val controller = WindowCompat.getInsetsController(activity.window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }

        val user = currentUser
        if (user == null) {
            AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
        } else {
            key(user.uid) {
                LinkPlanAuthenticatedApp(
                    currentUserId = user.uid,
                    userEmail = user.email,
                    onThemeStateChanged = { nextTheme, nextMode ->
                        appTheme = nextTheme
                        themeMode = nextMode
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkPlanAuthenticatedApp(
    currentUserId: String,
    userEmail: String?,
    onThemeStateChanged: (AppThemeId, ThemeMode) -> Unit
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
                val syncStateStore = SharedPrefsGwsSyncStateStore(app.applicationContext)
                val gwsService = GwsSyncService(repo, syncStateStore)
                val geocodingRepo = PlaceGeocodingRepository()
                val gwsLinkStore = SharedPrefsGwsLinkStore(app.applicationContext)
                val calendarViewModeStore = SharedPrefsCalendarViewModeStore(app.applicationContext)
                val driveFolderPrefs = SharedPrefsDriveFolderPreferencesStore(app.applicationContext)
                val appThemePrefs = SharedPrefsAppThemePreferencesStore(app.applicationContext)
                val calendarPrefs = SharedPrefsCalendarPreferencesStore(app.applicationContext)
                val placesQuotaStore = SharedPrefsPlacesQuotaStore(app.applicationContext)
                val placesSearchRepo = PlacesSearchRepository(geocodingRepo, placesQuotaStore)
                val workspaceCacheStore = FileWorkspaceLocalCacheStore(app.applicationContext)
                val rootFolderStore = SharedPrefsLinkPlanRootFolderStore(app.applicationContext)
                LinkPlanViewModel(
                    repository = repo,
                    gwsSyncService = gwsService,
                    geocodingRepository = geocodingRepo,
                    currentUserId = currentUserId,
                    gwsLinkStore = gwsLinkStore,
                    calendarViewModeStore = calendarViewModeStore,
                    driveFolderPreferencesStore = driveFolderPrefs,
                    appThemePreferencesStore = appThemePrefs,
                    calendarPreferencesStore = calendarPrefs,
                    placesSearchRepository = placesSearchRepo,
                    workspaceCacheStore = workspaceCacheStore,
                    linkPlanRootFolderStore = rootFolderStore
                )
            }
        }
    )

    // Non-blocking startup GWS auto-sync (at most once per app process when signed in & authorized)
    LaunchedEffect(currentUserId) {
        viewModel.triggerStartupAutoSyncIfEligible(
            appContext = context.applicationContext,
            isSignedIn = Firebase.auth.currentUser?.uid == currentUserId
        )
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gwsSyncState by viewModel.gwsSyncState.collectAsStateWithLifecycle()
    val calendarViewMode by viewModel.calendarViewMode.collectAsStateWithLifecycle()
    val appTheme by viewModel.appTheme.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val calendarsLoading by viewModel.calendarsLoading.collectAsStateWithLifecycle()
    val calendarsError by viewModel.calendarsError.collectAsStateWithLifecycle()
    val visibleCalendarIds by viewModel.visibleCalendarIds.collectAsStateWithLifecycle()
    val writeCalendarId by viewModel.writeCalendarId.collectAsStateWithLifecycle()
    val weekStartDay by viewModel.weekStartDay.collectAsStateWithLifecycle()
    val holidayCountry by viewModel.holidayCountry.collectAsStateWithLifecycle()
    val holidaysByDate by viewModel.holidaysByDate.collectAsStateWithLifecycle()
    val holidayStatusMessage by viewModel.holidayStatusMessage.collectAsStateWithLifecycle()
    val driveWorkspaceState by viewModel.driveWorkspaceState.collectAsStateWithLifecycle()
    val driveCreationBoardState by viewModel.driveCreationBoardState.collectAsStateWithLifecycle()
    val rootRecoveryState by viewModel.rootRecoveryState.collectAsStateWithLifecycle()
    val noteBodyLoadState by viewModel.noteBodyLoadState.collectAsStateWithLifecycle()
    val folderMoveDialogState by viewModel.folderMoveDialogState.collectAsStateWithLifecycle()
    val mediaPreviewState by viewModel.mediaPreviewState.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val placeSearchUiState by viewModel.placeSearchUiState.collectAsStateWithLifecycle()
    val pendingDroppedPin by viewModel.pendingDroppedPin.collectAsStateWithLifecycle()
    val refreshFailuresByPlaceId by viewModel.refreshFailuresByPlaceId.collectAsStateWithLifecycle()
    val selectedDateMillis by viewModel.selectedCalendarDateMillis.collectAsStateWithLifecycle()
    val calendarRenderState by viewModel.calendarRenderState.collectAsStateWithLifecycle()
    val homeHubState by viewModel.homeHubState.collectAsStateWithLifecycle()

    LaunchedEffect(appTheme, themeMode) {
        onThemeStateChanged(appTheme, themeMode)
    }

    val snackbarHostState = remember { SnackbarHostState() }

    var selectedTab by remember { mutableIntStateOf(0) }
    if (selectedTab == 0) {
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            viewModel.refreshHomeClock()
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshHomeClock()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        LaunchedEffect(selectedTab) {
            while (true) {
                viewModel.refreshHomeClock()
                val now = System.currentTimeMillis()
                val waitMs = (60_000L - (now % 60_000L) + 50L).coerceIn(1_000L, 60_050L)
                delay(waitMs)
            }
        }
    }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var pendingTextNoteFolderId by remember { mutableStateOf("") }
    var pendingCameraCapture by remember { mutableStateOf<Pair<File, Uri>?>(null) }
    var pendingAttachAfterPicker by remember { mutableStateOf<Pair<EntityType, String>?>(null) }

    var editingEvent by remember { mutableStateOf<ScheduleEvent?>(null) }
    var editingTask by remember { mutableStateOf<TaskItem?>(null) }
    var editingNote by remember { mutableStateOf<NoteItem?>(null) }
    var linkPickerRequest by remember { mutableStateOf<LinkPickerRequest?>(null) }
    var noteAttachRequest by remember { mutableStateOf<Pair<EntityType, String>?>(null) }
    var pendingParentCompleteTask by remember { mutableStateOf<TaskItem?>(null) }
    var pendingEventForLocationPick by remember { mutableStateOf<ScheduleEvent?>(null) }
    var focusedMapPlaceId by remember { mutableStateOf<String?>(null) }

    val snapshot = (uiState as? WorkspaceUiState.Ready)?.snapshot ?: WorkspaceSnapshot()
    val foldersById = remember(snapshot.notes) { DriveFolderTreeLogic.buildFoldersById(snapshot.notes) }

    // Zero-permission camera capture -> fills FixedStepBoard (PHOTO)
    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val capture = pendingCameraCapture
        pendingCameraCapture = null
        if (success && capture != null && capture.first.exists() && capture.first.length() > 0L) {
            val file = DriveCreationPendingFile(
                id = UUID.randomUUID().toString(),
                localUriString = capture.second.toString(),
                editableName = capture.first.name,
                mimeType = "image/jpeg",
                sizeBytes = capture.first.length()
            )
            viewModel.driveController.updateBoard { cur ->
                DriveCreationBoardReducer.onFilesPickedForBoard(
                    cur.copy(photoSourceMethod = PhotoSourceMethod.CAMERA),
                    listOf(file)
                )
            }
        } else {
            capture?.first?.let { runCatching { it.delete() } }
        }
    }

    // Zero-permission Android single Photo Picker -> FixedStepBoard (PHOTO)
    val pickVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val picked = DriveMediaCache.inspectPickedUri(context, uri, fallbackPrefix = "photo")
            val file = DriveCreationPendingFile(
                id = picked.uploadId,
                localUriString = picked.uri.toString(),
                editableName = picked.displayName,
                mimeType = picked.mimeType,
                sizeBytes = picked.sizeBytes
            )
            viewModel.driveController.updateBoard { cur ->
                DriveCreationBoardReducer.onFilesPickedForBoard(
                    cur.copy(photoSourceMethod = PhotoSourceMethod.GALLERY),
                    listOf(file)
                )
            }
        }
    }

    // Multi-photo picker for Photos -> PDF reorder step
    val pickMultiplePhotosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val drafts = uris.map { uri ->
                val inspected = DriveMediaCache.inspectPickedUri(context, uri, fallbackPrefix = "photo")
                PhotoPdfPageDraft(
                    pageId = UUID.randomUUID().toString(),
                    uriString = inspected.uri.toString(),
                    displayName = inspected.displayName,
                    sizeBytes = inspected.sizeBytes
                )
            }
            viewModel.driveController.updateBoard { cur ->
                DriveCreationBoardReducer.onPhotoPdfPagesAdded(cur, drafts)
            }
        }
    }

    // Zero-permission SAF picker for Existing PDF or Local File -> FixedStepBoard
    val openDocumentsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val inspected = uris.map { uri ->
                DriveMediaCache.inspectPickedUri(context, uri, fallbackPrefix = "file")
            }
            val files = inspected.map {
                DriveCreationPendingFile(
                    id = it.uploadId,
                    localUriString = it.uri.toString(),
                    editableName = it.displayName,
                    mimeType = it.mimeType,
                    sizeBytes = it.sizeBytes
                )
            }
            viewModel.driveController.updateBoard { cur ->
                val prepared = if (cur.selectedAttribute == FolderCreateAttribute.PDF) {
                    cur.copy(pdfMethod = PdfCreateMethod.EXISTING_PDF)
                } else {
                    cur.copy(fileSourceMethod = FileSourceMethod.DEVICE_LOCAL)
                }
                DriveCreationBoardReducer.onFilesPickedForBoard(prepared, files)
            }
        }
    }

    // Official ML Kit Document Scanner result -> FixedStepBoard (SCAN_TO_PDF)
    val documentScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        when (val outcome = DocumentScannerClient.parseScanResult(result.resultCode, result.data)) {
            is ScanOutcome.ScannedPdf -> {
                val picked = DriveMediaCache.inspectPickedUri(context, outcome.pdfUri, fallbackPrefix = "scan")
                val file = DriveCreationPendingFile(
                    id = picked.uploadId,
                    localUriString = outcome.pdfUri.toString(),
                    editableName = picked.displayName,
                    mimeType = NoteFormat.PDF_MIME,
                    sizeBytes = picked.sizeBytes
                )
                viewModel.driveController.updateBoard { cur ->
                    DriveCreationBoardReducer.onScannedPdfReady(cur, file, outcome.pageCount)
                }
            }
            is ScanOutcome.Error -> viewModel.showMessage(outcome.message)
            ScanOutcome.Cancelled -> Unit
        }
    }

    // Official Google Picker (drive.file PICKER_OAUTH_TRIGGER) result -> non-moving reference import
    val drivePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val activity = context.findActivity() ?: return@rememberLauncherForActivityResult
        val attachReq = pendingAttachAfterPicker
        pendingAttachAfterPicker = null
        when (val outcome = DrivePickerClient.extractPickerResult(activity, result.resultCode, result.data)) {
            is DrivePickerOutcome.Picked -> {
                viewModel.handlePickerResult(outcome.accessToken, outcome.fileIds) { imported ->
                    if (attachReq != null && imported.isNotEmpty()) {
                        viewModel.attachUnifiedItemsToEntity(
                            attachReq.first,
                            attachReq.second,
                            imported.map { DriveDomainLogic.noteToUnified(it, "取り込んだ資料") }
                        )
                    }
                }
            }
            DrivePickerOutcome.EmptySelection -> viewModel.showMessage("ファイルが選択されませんでした。")
            is DrivePickerOutcome.Error -> viewModel.showMessage(outcome.message)
            DrivePickerOutcome.Cancelled -> Unit
        }
    }

    fun launchDrivePicker(mimeTypes: List<String> = emptyList(), attachTo: Pair<EntityType, String>? = null) {
        val activity = context.findActivity() ?: return
        pendingAttachAfterPicker = attachTo
        scope.launch {
            when (val res = DrivePickerClient.requestPickerIntent(activity, allowMultiple = true, mimeTypes = mimeTypes)) {
                is DrivePickerLaunchResult.LaunchPendingIntent -> {
                    drivePickerLauncher.launch(IntentSenderRequest.Builder(res.pendingIntent.intentSender).build())
                }
                is DrivePickerLaunchResult.ImmediatePicked -> {
                    val req = pendingAttachAfterPicker
                    pendingAttachAfterPicker = null
                    viewModel.handlePickerResult(res.accessToken, res.fileIds) { imported ->
                        if (req != null && imported.isNotEmpty()) {
                            viewModel.attachUnifiedItemsToEntity(
                                req.first, req.second,
                                imported.map { DriveDomainLogic.noteToUnified(it, "取り込んだ資料") }
                            )
                        }
                    }
                }
                is DrivePickerLaunchResult.Failure -> {
                    pendingAttachAfterPicker = null
                    viewModel.showMessage(res.message)
                }
            }
        }
    }

    fun launchDocumentScanner() {
        val activity = context.findActivity() ?: return
        scope.launch {
            when (val res = DocumentScannerClient.requestStartScanIntent(activity)) {
                is ScanLaunchResult.LaunchScanner -> {
                    documentScannerLauncher.launch(IntentSenderRequest.Builder(res.intentSender).build())
                }
                is ScanLaunchResult.Failure -> viewModel.showMessage(res.message)
            }
        }
    }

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

    fun requestToggleTask(task: TaskItem) {
        if (!task.completed && TaskDomainLogic.parentHasIncompleteSubtasks(task.id, snapshot.tasks)) {
            pendingParentCompleteTask = task
        } else {
            viewModel.toggleTaskCompleted(task, completeSubtasksIfParent = false)
        }
    }

    fun openNoteOrMedia(note: NoteItem) {
        val locLabel = if (note.v2Meta?.isImported == true) "取り込んだ資料" else {
            DriveFolderTreeLogic.formatFolderPath(
                driveWorkspaceState.effectiveRootFolderId,
                folderId = note.v2Meta?.parentFolderId,
                foldersById = foldersById
            )
        }
        if (note.noteFormat.isBinaryMedia) {
            viewModel.driveController.openMediaPreview(context, DriveDomainLogic.noteToUnified(note, locLabel))
        } else {
            pendingTextNoteFolderId = note.v2Meta?.parentFolderId ?: driveWorkspaceState.activeFolderId
            viewModel.driveController.loadNoteBodyForEdit(note)
            editingNote = note
        }
    }

    fun openLinkedItem(item: LinkedItemSummary) {
        if (item.isBroken) {
            viewModel.showMessage("参照先のメモ・ファイルは削除されたか取得できません。添付解除できます。")
            return
        }
        when (item.entityType) {
            EntityType.EVENT -> {
                val evt = snapshot.events.firstOrNull { it.id == item.entityId && !it.isWorkingLocation }
                if (evt != null) {
                    viewModel.setSelectedCalendarDate(evt.startEpochMillis)
                    selectedTab = 1
                    editingEvent = evt
                } else {
                    viewModel.showMessage("参照先の予定が見つかりません。")
                }
            }
            EntityType.TASK -> {
                val task = snapshot.tasks.firstOrNull { it.id == item.entityId }
                if (task != null) {
                    selectedTab = 2
                    editingTask = task
                } else {
                    viewModel.showMessage("参照先のタスクが見つかりません。")
                }
            }
            EntityType.NOTE -> {
                val note = snapshot.notes.firstOrNull { it.id == item.entityId }
                if (note != null) {
                    openNoteOrMedia(note)
                } else {
                    viewModel.showMessage("参照先のメモ・ファイルは削除されたか取得できません。添付解除できます。")
                }
            }
            EntityType.PLACE -> {
                val place = snapshot.places.firstOrNull { it.id == item.entityId }
                if (place != null) {
                    focusedMapPlaceId = place.id
                    selectedTab = 4
                } else {
                    viewModel.showMessage("参照先の場所が見つかりません。")
                }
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
                    NavigationRailItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = {
                            Icon(
                                imageVector = if (selectedTab == 0) Icons.Filled.Home else Icons.Outlined.Home,
                                contentDescription = stringResource(R.string.nav_today)
                            )
                        },
                        label = { Text(stringResource(R.string.nav_today)) },
                        modifier = Modifier.testTag("nav_rail_home")
                    )
                    WORKSPACE_NAV_DESTINATIONS.forEach { dest ->
                        val selected = selectedTab == dest.tabIndex
                        val summary = when (dest.tabIndex) {
                            1 -> homeHubState.bottomSummary.calendarSummaryText
                            2 -> homeHubState.bottomSummary.tasksSummaryText
                            3 -> homeHubState.bottomSummary.notesSummaryText
                            else -> homeHubState.bottomSummary.mapSummaryText
                        }
                        NavigationRailItem(
                            selected = selected,
                            onClick = { selectedTab = dest.tabIndex },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes)
                                )
                            },
                            label = {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(stringResource(dest.labelRes), maxLines = 1)
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            },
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
                            if (selectedTab != 0) {
                                Row(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { selectedTab = 0 }
                                        .padding(end = 8.dp)
                                        .testTag("topbar_home_return"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "ホームへ戻る",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "ホーム",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        actions = {
                            MinimalGwsStatusAction(
                                syncState = gwsSyncState,
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier.padding(end = 2.dp)
                            )
                            IconButton(
                                onClick = { showSettingsSheet = true },
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .testTag("open_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Settings,
                                    contentDescription = "設定",
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background
                        )
                    )
                },
                bottomBar = {
                    if (!isExpandedWidth) {
                        WorkspaceSummaryBottomBar(
                            selectedTab = selectedTab,
                            summary = homeHubState.bottomSummary,
                            onSelectTab = { selectedTab = it }
                        )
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
                                    3 -> viewModel.driveController.openCreateBoard(
                                        driveWorkspaceState.activeFolderId,
                                        foldersById
                                    )
                                }
                            },
                            shape = RectangleShape,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.testTag("main_fab_add")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = when (selectedTab) {
                                    0, 1 -> "新しい予定を追加"
                                    2 -> "新しいタスクを追加"
                                    else -> "資料を追加・作成"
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
                            val calendarColorsById = remember(calendars) {
                                calendars.mapNotNull { cal ->
                                    cal.backgroundColorHex?.takeIf { it.isNotBlank() }?.let { cal.id to it }
                                }.toMap()
                            }
                            when (selectedTab) {
                                0 -> TodayHubScreen(
                                    homeHubState = homeHubState,
                                    calendarColorsById = calendarColorsById,
                                    syncState = gwsSyncState,
                                    onOpenGwsSync = { showSettingsSheet = true },
                                    onNavigateTab = { selectedTab = it },
                                    onSwipeNextDay = { viewModel.shiftHomeAnchorDate(1) },
                                    onSwipePrevDay = { viewModel.shiftHomeAnchorDate(-1) },
                                    onResetToToday = { viewModel.resetHomeAnchorDateToToday() },
                                    onQuickAddEvent = {
                                        editingEvent = ScheduleEvent(
                                            startEpochMillis = System.currentTimeMillis(),
                                            endEpochMillis = System.currentTimeMillis() + 3_600_000L
                                        )
                                    },
                                    onQuickAddTask = { editingTask = TaskItem() },
                                    onQuickAddNote = {
                                        viewModel.driveController.openCreateBoard(
                                            driveWorkspaceState.activeFolderId,
                                            foldersById
                                        )
                                    },
                                    onEventClick = { editingEvent = it },
                                    onTaskClick = { editingTask = it },
                                    onToggleTask = ::requestToggleTask,
                                    onNoteClick = ::openNoteOrMedia,
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                1 -> CalendarScreen(
                                    renderState = calendarRenderState,
                                    calendarColorsById = calendarColorsById,
                                    onSelectViewMode = { viewModel.setCalendarViewMode(it) },
                                    onSelectDate = { viewModel.setSelectedCalendarDate(it) },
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
                                    onToggleTask = ::requestToggleTask,
                                    onEditTask = { editingTask = it },
                                    onAddSubtask = { parent, subTitle ->
                                        viewModel.addSubtask(
                                            parentTask = parent,
                                            title = subTitle,
                                            syncToGws = gwsSyncState.connected || parent.isSyncedWithGws
                                        )
                                    },
                                    onQuickAttachNotesToTask = { task ->
                                        noteAttachRequest = EntityType.TASK to task.id
                                    },
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                3 -> NotesScreen(
                                    snapshot = state.snapshot,
                                    workspaceState = driveWorkspaceState,
                                    recoveryBoardState = rootRecoveryState,
                                    moveDialogState = folderMoveDialogState,
                                    gwsConnected = gwsSyncState.connected,
                                    gwsAuthHeader = viewModel.currentGwsAuthHeader(),
                                    onConnectGws = { launchGwsAuthorization() },
                                    onRefreshRoot = { viewModel.verifyDriveRootFolder() },
                                    onRecoveryStep = { step -> viewModel.driveController.advanceRootRecoveryStep(step) },
                                    onRecoverMissingRoot = {
                                        viewModel.driveController.recoverMissingRoot(state.snapshot.notes, state.snapshot.links)
                                    },
                                    onSelectSectionTab = { tab -> viewModel.driveController.selectSectionTab(tab) },
                                    onOpenFolder = { fid ->
                                        viewModel.driveController.openFolder(fid, state.snapshot.notes, state.snapshot.links)
                                    },
                                    onNavigateUp = {
                                        viewModel.driveController.navigateUp(foldersById, state.snapshot.notes, state.snapshot.links)
                                    },
                                    onRefreshCurrentFolder = {
                                        viewModel.driveController.refreshCurrentFolder(state.snapshot.notes, state.snapshot.links)
                                    },
                                    onCreateSubfolder = { parentId, name, siblings ->
                                        viewModel.driveController.createSubfolder(parentId, name, siblings)
                                    },
                                    onRenameEntry = { note, newName, siblings ->
                                        viewModel.driveController.renameEntry(note, newName, siblings)
                                    },
                                    onOpenMoveDialog = { note -> viewModel.driveController.openMoveDialog(note) },
                                    onSelectMoveTargetParent = { pid -> viewModel.driveController.selectMoveTargetParent(pid) },
                                    onConfirmMove = { viewModel.driveController.confirmMove(state.snapshot.notes) },
                                    onDismissMoveDialog = { viewModel.driveController.dismissMoveDialog() },
                                    onDeleteEntry = { note -> viewModel.deleteNote(note) },
                                    onFilterCategoryChange = { cat -> viewModel.driveController.setFilterCategory(cat) },
                                    onSearchQueryChange = { q -> viewModel.driveController.setSearchQuery(q, state.snapshot.notes) },
                                    onSearchModeChange = { mode -> viewModel.driveController.setSearchMode(mode, state.snapshot.notes) },
                                    onOpenCreateBoard = { folderId -> viewModel.driveController.openCreateBoard(folderId, foldersById) },
                                    onLaunchPickerImport = { launchDrivePicker() },
                                    onOpenMediaPreview = { item -> viewModel.driveController.openMediaPreview(context, item) },
                                    onOpenTextEditor = { note -> openNoteOrMedia(note) },
                                    onExportMemoToPdf = { note -> viewModel.driveController.openMemoToPdfBoard(note, foldersById) },
                                    onOpenInDrive = { url ->
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            .onFailure { viewModel.showMessage("Googleドライブを開けませんでした。") }
                                    },
                                    onTogglePin = { viewModel.toggleNotePinned(it) },
                                    onLinkedItemClick = ::openLinkedItem,
                                    modifier = contentModifier
                                )
                                4 -> MapScreen(
                                    snapshot = state.snapshot,
                                    placeSearchUiState = placeSearchUiState,
                                    refreshFailuresByPlaceId = refreshFailuresByPlaceId,
                                    pendingDroppedPin = pendingDroppedPin,
                                    pendingEventForLocationPick = pendingEventForLocationPick,
                                    focusedPlaceId = focusedMapPlaceId,
                                    onQueryChange = { q, lat, lng -> viewModel.onPlaceQueryChanged(q, lat, lng) },
                                    onSelectSuggestion = { suggestion, onFocused ->
                                        viewModel.selectAutocompleteSuggestion(suggestion, onFocused)
                                    },
                                    onSubmitSearch = { q, lat, lng -> viewModel.submitPlaceSearch(q, lat, lng) },
                                    onSelectSearchResult = { result -> viewModel.setPendingPinFromSearchResult(result) },
                                    onClearSearch = { viewModel.clearSearchResults() },
                                    onDropPin = { lat, lng -> viewModel.dropPinAt(lat, lng) },
                                    onClearDroppedPin = { viewModel.clearDroppedPin() },
                                    onRefreshExpiredPlaces = { places -> viewModel.refreshExpiredPlacesIfNeeded(places) },
                                    onRetryPlaceRefresh = { place -> viewModel.refreshSingleExpiredPlace(place) },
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
                                    onAttachNotesToPlace = { place ->
                                        noteAttachRequest = EntityType.PLACE to place.id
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

    if (showSettingsSheet) {
        SettingsSheet(
            currentTheme = appTheme,
            onSelectTheme = { viewModel.setAppTheme(it) },
            currentThemeMode = themeMode,
            onSelectThemeMode = { viewModel.setThemeMode(it) },
            calendarViewMode = calendarViewMode,
            onSelectDefaultCalendarViewMode = { viewModel.setCalendarViewMode(it) },
            weekStartDay = weekStartDay,
            onSelectWeekStartDay = { viewModel.setWeekStartDay(it) },
            holidayCountry = holidayCountry,
            holidayStatusMessage = holidayStatusMessage,
            onSelectHolidayCountry = { viewModel.setHolidayCountry(it) },
            calendars = calendars,
            calendarsLoading = calendarsLoading,
            calendarsError = calendarsError,
            visibleCalendarIds = visibleCalendarIds,
            writeCalendarId = writeCalendarId,
            onToggleCalendarVisibility = { viewModel.toggleCalendarVisibility(it) },
            onSelectWriteCalendar = { viewModel.setWriteCalendarId(it) },
            onRefreshCalendars = { viewModel.refreshUserCalendars(showFeedbackOnUnlinked = true) },
            syncState = gwsSyncState,
            onConnectGws = { launchGwsAuthorization() },
            onSyncNow = { viewModel.syncNowWithGws() },
            rootFolderStatus = driveWorkspaceState.rootStatus,
            onVerifyRootFolder = { viewModel.verifyDriveRootFolder() },
            userEmail = userEmail,
            appVersionName = BuildConfig.VERSION_NAME,
            onSignOut = {
                signOutUser(credentialManager, scope)
            },
            onDismiss = { showSettingsSheet = false }
        )
    }

    if (driveCreationBoardState.isOpen) {
        FolderItemCreateBoardSheet(
            state = driveCreationBoardState,
            rootFolderId = driveWorkspaceState.effectiveRootFolderId,
            foldersById = foldersById,
            allNotes = snapshot.notes,
            gwsConnected = gwsSyncState.connected,
            onUpdateState = { viewModel.driveController.updateBoard(it) },
            onOpenNewTextEditor = { attr, folderId ->
                pendingTextNoteFolderId = folderId
                editingNote = viewModel.driveController.newTextNoteDraft(attr, folderId)
            },
            onLaunchDocumentScanner = { launchDocumentScanner() },
            onLaunchMultiPhotoPicker = {
                runCatching {
                    pickMultiplePhotosLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }.onFailure { viewModel.showMessage("写真選択画面を開けませんでした。") }
            },
            onLaunchLocalPdfPicker = {
                runCatching {
                    openDocumentsLauncher.launch(arrayOf("application/pdf"))
                }.onFailure { viewModel.showMessage("PDF選択画面を開けませんでした。") }
            },
            onLaunchDrivePicker = { mimes -> launchDrivePicker(mimeTypes = mimes) },
            onLaunchCamera = {
                try {
                    val fileAndUri = DriveMediaCache.createCameraCaptureFileAndUri(context)
                    pendingCameraCapture = fileAndUri
                    takePictureLauncher.launch(fileAndUri.second)
                } catch (_: ActivityNotFoundException) {
                    pendingCameraCapture = null
                    viewModel.showMessage("この端末で利用できるカメラアプリが見つかりませんでした。")
                } catch (_: Exception) {
                    pendingCameraCapture = null
                    viewModel.showMessage("カメラの起動に失敗しました。")
                }
            },
            onLaunchPhotoPicker = {
                runCatching {
                    pickVisualMediaLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }.onFailure { viewModel.showMessage("画像選択画面を開けませんでした。") }
            },
            onLaunchLocalFilePicker = {
                runCatching {
                    openDocumentsLauncher.launch(arrayOf("*/*"))
                }.onFailure { viewModel.showMessage("ファイル選択画面を開けませんでした。") }
            },
            onConnectGws = { launchGwsAuthorization() },
            onExecuteSave = { viewModel.driveController.executeBoardSave(context, snapshot.notes) },
            onDismiss = { viewModel.driveController.closeCreateBoard() }
        )
    }

    mediaPreviewState?.let { preview ->
        MediaPreviewDialog(
            state = preview,
            onRetryDownload = { viewModel.driveController.openMediaPreview(context, preview.item) },
            onOpenInDrive = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure {
                    viewModel.showMessage("Googleドライブを開けませんでした。")
                }
            },
            onOpenInExternalPdfViewer = { file ->
                runCatching {
                    val shareUri = DriveMediaCache.getShareableUriForCacheFile(context, file)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(shareUri, "application/pdf")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(intent)
                }.onFailure {
                    viewModel.showMessage("この端末にPDFを表示できる外部アプリが見つかりませんでした。")
                }
            },
            onDismiss = { viewModel.driveController.dismissMediaPreview() }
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
            onAttachNotesClick = { targetEvent ->
                noteAttachRequest = EntityType.EVENT to targetEvent.id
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
            onDelete = if (task.id.isNotBlank()) { toDelete, stopSeries ->
                viewModel.deleteTask(toDelete, stopSeriesAndDelete = stopSeries)
            } else null,
            onToggleTask = ::requestToggleTask,
            onAddSubtask = { parent, subTitle ->
                viewModel.addSubtask(
                    parentTask = parent,
                    title = subTitle,
                    syncToGws = gwsSyncState.connected || parent.isSyncedWithGws
                )
            },
            onDetachSubtask = { sub -> viewModel.detachSubtask(sub) },
            onOpenSubtask = { sub -> editingTask = sub },
            onStopRecurrence = { target -> viewModel.stopTaskRecurrence(target) },
            onAddLinkClick = { targetTask, initialTab ->
                linkPickerRequest = LinkPickerRequest(
                    sourceType = EntityType.TASK,
                    sourceId = targetTask.id,
                    initialTab = initialTab
                )
            },
            onAttachNotesClick = { targetTask ->
                noteAttachRequest = EntityType.TASK to targetTask.id
            },
            onLinkedItemClick = ::openLinkedItem,
            onUnlinkClick = { viewModel.unlinkEntities(it) },
            onDismiss = { editingTask = null }
        )
    }

    editingNote?.let { note ->
        val resolvedFolderId = pendingTextNoteFolderId.ifBlank { driveWorkspaceState.activeFolderId }
        val resolvedFolderPath = DriveFolderTreeLogic.formatFolderPath(
            driveWorkspaceState.effectiveRootFolderId,
            folderId = resolvedFolderId,
            foldersById = foldersById
        )
        NoteEditorSheet(
            initialNote = note,
            bodyLoadState = noteBodyLoadState,
            snapshot = snapshot,
            gwsConnected = gwsSyncState.connected,
            destinationFolderId = resolvedFolderId,
            destinationFolderPath = resolvedFolderPath,
            rootFolderId = driveWorkspaceState.effectiveRootFolderId,
            foldersById = foldersById,
            onSelectDestinationFolder = { pendingTextNoteFolderId = it },
            onRetryLoadBody = { viewModel.driveController.loadNoteBodyForEdit(it) },
            onExportToPdf = { viewModel.driveController.openMemoToPdfBoard(it, foldersById) },
            onSave = { draft, body, targetFolderId, fmt ->
                viewModel.driveController.saveTextNote(draft, body, targetFolderId, fmt) {}
            },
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
            onDismiss = {
                editingNote = null
                pendingTextNoteFolderId = ""
                viewModel.driveController.resetNoteBodyState()
            }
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

    noteAttachRequest?.let { (sourceType, sourceId) ->
        NoteAttachmentPickerSheet(
            sourceType = sourceType,
            sourceId = sourceId,
            snapshot = snapshot,
            rootFolderId = driveWorkspaceState.effectiveRootFolderId,
            gwsConnected = gwsSyncState.connected,
            gwsAuthHeader = viewModel.currentGwsAuthHeader(),
            onLaunchPickerToImport = {
                noteAttachRequest = null
                launchDrivePicker(attachTo = sourceType to sourceId)
            },
            onAttachItems = { items ->
                viewModel.attachUnifiedItemsToEntity(sourceType, sourceId, items)
            },
            onDismiss = { noteAttachRequest = null }
        )
    }

    pendingParentCompleteTask?.let { parentTask ->
        val incompleteCount = remember(snapshot.tasks, parentTask.id) {
            TaskDomainLogic.subtasksOf(parentTask.id, snapshot.tasks).count { !it.completed }
        }
        AlertDialog(
            onDismissRequest = { pendingParentCompleteTask = null },
            title = { Text("未完了の子タスクがあります") },
            text = {
                Text("「${parentTask.title}」には未完了の子タスクが${incompleteCount}件あります。親タスクと一緒に子タスクもすべて完了にしますか？")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.toggleTaskCompleted(parentTask, completeSubtasksIfParent = true)
                        pendingParentCompleteTask = null
                    },
                    modifier = Modifier.testTag("confirm_complete_parent_and_children_btn")
                ) {
                    Text("子タスクも完了にする")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingParentCompleteTask = null },
                    modifier = Modifier.testTag("cancel_complete_parent_btn")
                ) {
                    Text("キャンセル")
                }
            }
        )
    }
}

@Composable
private fun WorkspaceSummaryBottomBar(
    selectedTab: Int,
    summary: BottomNavSummaryDisplayModel,
    onSelectTab: (Int) -> Unit
) {
    val colors = LocalLinkPlanColors.current
    Surface(
        shape = RectangleShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("workspace_summary_bottom_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            WORKSPACE_NAV_DESTINATIONS.forEach { dest ->
                val selected = selectedTab == dest.tabIndex
                val (accent, container, summaryText) = when (dest.tabIndex) {
                    1 -> Triple(colors.calendarAccent, colors.calendarContainer, summary.calendarSummaryText)
                    2 -> Triple(colors.taskAccent, colors.taskContainer, summary.tasksSummaryText)
                    3 -> Triple(colors.noteAccent, colors.noteContainer, summary.notesSummaryText)
                    else -> Triple(colors.mapAccent, colors.mapContainer, summary.mapSummaryText)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .background(
                            if (selected) container else Color.Transparent,
                            RectangleShape
                        )
                        .clickable { onSelectTab(dest.tabIndex) }
                        .testTag(dest.testTag),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(if (selected) accent else Color.Transparent)
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(dest.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = summaryText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
