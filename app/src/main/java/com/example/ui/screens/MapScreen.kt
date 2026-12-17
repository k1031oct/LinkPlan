package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.PlaceAutocompleteSuggestion
import com.example.model.PlaceCategory
import com.example.model.PlaceDomainLogic
import com.example.model.PlaceSearchResult
import com.example.model.PlaceSearchSource
import com.example.model.PlaceSource
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.PlaceSearchUiState
import com.example.viewmodel.WorkspaceSnapshot
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private val TILE_SIZE_DP = 256.dp
private const val DEFAULT_TOKYO_LAT = 35.681236
private const val DEFAULT_TOKYO_LNG = 139.767125
private const val MAP_TILE_USER_AGENT = "LinkPlanAndroid/1.0 (Android)"

private enum class MapTileStyle(val label: String) {
    GSI_PALE("淡色地図"),
    GSI_STD("標準地図"),
    OSM("OSM地図");

    fun next(): MapTileStyle = when (this) {
        GSI_PALE -> GSI_STD
        GSI_STD -> OSM
        OSM -> GSI_PALE
    }
}

private enum class GoogleMapStyle(val label: String, val mapType: MapType) {
    NORMAL("標準", MapType.NORMAL),
    HYBRID("航空写真", MapType.HYBRID),
    TERRAIN("地形", MapType.TERRAIN);

    fun next(): GoogleMapStyle = when (this) {
        NORMAL -> HYBRID
        HYBRID -> TERRAIN
        TERRAIN -> NORMAL
    }
}

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("MissingPermission")
@Composable
fun MapScreen(
    snapshot: WorkspaceSnapshot,
    placeSearchUiState: PlaceSearchUiState,
    refreshFailuresByPlaceId: Map<String, String>,
    pendingDroppedPin: PlaceSearchResult?,
    pendingEventForLocationPick: ScheduleEvent?,
    focusedPlaceId: String?,
    onQueryChange: (String, Double?, Double?) -> Unit,
    onSelectSuggestion: (PlaceAutocompleteSuggestion, (Double, Double) -> Unit) -> Unit,
    onSubmitSearch: (String, Double?, Double?) -> Unit,
    onSelectSearchResult: (PlaceSearchResult) -> Unit,
    onClearSearch: () -> Unit,
    onDropPin: (Double, Double) -> Unit,
    onClearDroppedPin: () -> Unit,
    onRefreshExpiredPlaces: (List<SavedPlace>) -> Unit,
    onRetryPlaceRefresh: (SavedPlace) -> Unit,
    onSavePlace: (SavedPlace, (String) -> Unit) -> Unit,
    onDeletePlace: (SavedPlace) -> Unit,
    onAttachPlaceToEvent: (ScheduleEvent, SavedPlace) -> Unit,
    onCreateEventAtPlace: (SavedPlace) -> Unit,
    onAddLinkToPlace: (SavedPlace) -> Unit,
    onAttachNotesToPlace: (SavedPlace) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onCancelLocationPickMode: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalLinkPlanColors.current
    val coroutineScope = rememberCoroutineScope()
    val fusedLocationClient = remember(context) {
        LocationServices.getFusedLocationProviderClient(context)
    }

    val hasValidMapsApiKey = remember {
        val key = BuildConfig.MAPS_API_KEY.trim()
        key.isNotEmpty() && key != "YOUR_GOOGLE_MAPS_API_KEY" && !key.startsWith("MY_")
    }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(
            LatLng(DEFAULT_TOKYO_LAT, DEFAULT_TOKYO_LNG),
            14f
        )
    }

    var centerLat by remember { mutableDoubleStateOf(DEFAULT_TOKYO_LAT) }
    var centerLng by remember { mutableDoubleStateOf(DEFAULT_TOKYO_LNG) }
    var zoomLevel by remember { mutableIntStateOf(14) }
    var selectedPlace by remember { mutableStateOf<SavedPlace?>(null) }
    var showAttachEventPickerFor by remember { mutableStateOf<SavedPlace?>(null) }
    var showEventsPins by remember { mutableStateOf(true) }
    var showTasksPins by remember { mutableStateOf(true) }
    var mapTileStyle by remember { mutableStateOf(MapTileStyle.GSI_PALE) }
    var googleMapStyle by remember { mutableStateOf(GoogleMapStyle.NORMAL) }
    var placesPanelExpanded by remember { mutableStateOf(false) }

    fun focusMapOn(lat: Double, lng: Double, zoom: Float) {
        centerLat = lat.coerceIn(-85.0, 85.0)
        centerLng = wrapLongitude(lng)
        zoomLevel = zoom.roundToInt().coerceIn(3, 18)
        if (hasValidMapsApiKey) {
            coroutineScope.launch {
                cameraPositionState.animate(
                    update = CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), zoom),
                    durationMs = 450
                )
            }
        }
    }

    LaunchedEffect(snapshot.places) {
        onRefreshExpiredPlaces(snapshot.places)
    }

    val pinValidation = remember(snapshot.places, refreshFailuresByPlaceId) {
        PlaceDomainLogic.evaluatePinAvailability(snapshot.places, refreshFailuresByPlaceId)
    }
    val groupedPlaces = remember(snapshot.places) {
        PlaceDomainLogic.groupPlacesByCategory(snapshot.places)
    }

    LaunchedEffect(focusedPlaceId, snapshot.places, pinValidation) {
        if (!focusedPlaceId.isNullOrBlank()) {
            snapshot.places.firstOrNull { it.id == focusedPlaceId }?.let { place ->
                val isUnavailable = pinValidation.expiredOrUnavailableReasons.containsKey(place.id)
                if (!isUnavailable) {
                    focusMapOn(place.latitude, place.longitude, 16f)
                    selectedPlace = place
                } else {
                    placesPanelExpanded = true
                    onNotify(pinValidation.expiredOrUnavailableReasons[place.id] ?: "座標の再取得が必要です")
                }
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocationPermission = granted
        if (granted) {
            fusedLocationClient.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        focusMapOn(loc.latitude, loc.longitude, 15f)
                        onNotify("現在地にマップを移動しました")
                    } else {
                        onNotify("現在地を取得できませんでした（位置情報を有効にしてください）")
                    }
                }
                .addOnFailureListener {
                    onNotify("位置情報の取得に失敗しました")
                }
        } else {
            onNotify("位置情報権限が許可されていません。マップのタップや検索で場所を指定できます。")
        }
    }

    fun moveToCurrentLocation() {
        val hasFine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        hasLocationPermission = hasFine
        if (hasFine) {
            fusedLocationClient.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        focusMapOn(loc.latitude, loc.longitude, 15f)
                    } else {
                        onNotify("現在地を取得できませんでした")
                    }
                }
        } else {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    val visibleEvents = remember(snapshot.events, showEventsPins) {
        if (showEventsPins) snapshot.events.filter { !it.isWorkingLocation && it.hasCoordinates } else emptyList()
    }
    val visibleTasks = remember(snapshot.tasks, showTasksPins) {
        if (showTasksPins) snapshot.tasks.filter { it.hasCoordinates } else emptyList()
    }

    val showingPlacesAttribution = remember(placeSearchUiState, pendingDroppedPin) {
        placeSearchUiState.provider == PlaceSearchSource.GOOGLE_PLACES ||
            placeSearchUiState.suggestions.isNotEmpty() ||
            placeSearchUiState.results.any { it.source == PlaceSearchSource.GOOGLE_PLACES } ||
            pendingDroppedPin?.source == PlaceSearchSource.GOOGLE_PLACES
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Full-bleed Map Canvas (excluded expired Google Places from pins!)
        if (hasValidMapsApiKey) {
            NativeGoogleMapCanvas(
                cameraPositionState = cameraPositionState,
                mapType = googleMapStyle.mapType,
                isMyLocationEnabled = hasLocationPermission,
                places = pinValidation.validPinPlaces,
                events = visibleEvents,
                tasks = visibleTasks,
                droppedPin = pendingDroppedPin,
                onMapTapped = { lat, lng ->
                    selectedPlace = null
                    onDropPin(lat, lng)
                },
                onPlacePinTapped = { place ->
                    onClearDroppedPin()
                    selectedPlace = place
                    focusMapOn(place.latitude, place.longitude, 16f)
                },
                onEventPinTapped = { evt ->
                    if (evt.latitude != null && evt.longitude != null) {
                        val linkedPlace = pinValidation.validPinPlaces.firstOrNull { it.id == evt.placeId }
                        if (linkedPlace != null) {
                            selectedPlace = linkedPlace
                        } else {
                            onDropPin(evt.latitude, evt.longitude)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            InteractiveSlippyMap(
                centerLat = centerLat,
                centerLng = centerLng,
                zoom = zoomLevel,
                tileStyle = mapTileStyle,
                places = pinValidation.validPinPlaces,
                events = visibleEvents,
                tasks = visibleTasks,
                droppedPin = pendingDroppedPin,
                onCenterChanged = { newLat, newLng ->
                    centerLat = newLat.coerceIn(-85.0, 85.0)
                    centerLng = wrapLongitude(newLng)
                },
                onZoomChanged = { delta ->
                    zoomLevel = (zoomLevel + delta).coerceIn(3, 18)
                },
                onMapTapped = { lat, lng ->
                    selectedPlace = null
                    onDropPin(lat, lng)
                },
                onPlacePinTapped = { place ->
                    onClearDroppedPin()
                    selectedPlace = place
                    centerLat = place.latitude
                    centerLng = place.longitude
                },
                onEventPinTapped = { evt ->
                    if (evt.latitude != null && evt.longitude != null) {
                        val linkedPlace = pinValidation.validPinPlaces.firstOrNull { it.id == evt.placeId }
                        if (linkedPlace != null) {
                            selectedPlace = linkedPlace
                        } else {
                            onDropPin(evt.latitude, evt.longitude)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Top Sharp Floating Search & Filters (zero rounded corners / zero borders)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (pendingEventForLocationPick != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.calendarAccent, RectangleShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.EventAvailable,
                        contentDescription = null,
                        tint = colors.onCalendarAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "「${pendingEventForLocationPick.title.ifBlank { "予定" }}」の場所を選択中",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onCalendarAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onCancelLocationPickMode,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "選択終了", tint = colors.onCalendarAccent)
                    }
                }
            }

            // Sharp Flat Search Field
            val searchLoading = placeSearchUiState.isSearching ||
                placeSearchUiState.isFetchingSuggestions ||
                placeSearchUiState.isResolvingDetails
            TextField(
                value = placeSearchUiState.query,
                onValueChange = { onQueryChange(it, centerLat, centerLng) },
                placeholder = { Text("施設・店名・駅・住所を検索…") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "場所検索") },
                trailingIcon = {
                    if (searchLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (placeSearchUiState.query.isNotEmpty()) {
                        IconButton(onClick = onClearSearch) {
                            Icon(Icons.Filled.Close, contentDescription = "クリア")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = { onSubmitSearch(placeSearchUiState.query, centerLat, centerLng) }
                ),
                shape = RectangleShape,
                colors = flatTextFieldColors(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("map_search_input")
            )

            // Search status / error / provider note banner
            val activeNotice = placeSearchUiState.errorMessage ?: placeSearchUiState.statusNote
            if (!activeNotice.isNullOrBlank()) {
                val isError = !placeSearchUiState.errorMessage.isNullOrBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isError) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                            RectangleShape
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isError) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = "検索エラー",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = activeNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Google Places Autocomplete Suggestions Dropdown
            if (placeSearchUiState.suggestions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface, RectangleShape)
                ) {
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(placeSearchUiState.suggestions, key = { it.placeId }) { sug ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectSuggestion(sug) { lat, lng ->
                                            focusMapOn(lat, lng, 16f)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("map_suggestion_${sug.placeId}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = sug.primaryText,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!sug.secondaryText.isNullOrBlank()) {
                                        Text(
                                            text = sug.secondaryText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (!sug.typeLabel.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .background(MaterialTheme.colorScheme.primaryContainer, RectangleShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = sug.typeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "Powered by Google",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Explicit Search Results Dropdown (Places Text Search or Nominatim fallback)
            if (placeSearchUiState.results.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface, RectangleShape)
                ) {
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(placeSearchUiState.results) { res ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusMapOn(res.latitude, res.longitude, 16f)
                                        onSelectSearchResult(res)
                                        onClearSearch()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = colors.mapAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = res.shortName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (!res.typeLabel.isNullOrBlank()) {
                                            Box(
                                                modifier = Modifier
                                                    .background(colors.mapContainer, RectangleShape)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = res.typeLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.mapAccent
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = res.displayName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val isPlaces = placeSearchUiState.results.any { it.source == PlaceSearchSource.GOOGLE_PLACES }
                        Text(
                            text = if (isPlaces) "検索: Google Places" else "検索: OpenStreetMap Nominatim",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isPlaces) {
                            Text(
                                text = "Powered by Google",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Sharp borderless layer toggles
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MapSharpFilterToggle(
                    selected = showEventsPins,
                    onClick = { showEventsPins = !showEventsPins },
                    icon = Icons.Filled.CalendarMonth,
                    accent = colors.calendarAccent,
                    label = "予定ピン",
                    modifier = Modifier.testTag("map_toggle_event_pins")
                )
                MapSharpFilterToggle(
                    selected = showTasksPins,
                    onClick = { showTasksPins = !showTasksPins },
                    icon = Icons.Filled.CheckCircle,
                    accent = colors.taskAccent,
                    label = "タスクピン",
                    modifier = Modifier.testTag("map_toggle_task_pins")
                )
                MapSharpFilterToggle(
                    selected = false,
                    onClick = {
                        if (hasValidMapsApiKey) {
                            googleMapStyle = googleMapStyle.next()
                        } else {
                            mapTileStyle = mapTileStyle.next()
                        }
                    },
                    icon = Icons.Filled.Layers,
                    accent = colors.mapAccent,
                    label = if (hasValidMapsApiKey) googleMapStyle.label else mapTileStyle.label,
                    modifier = Modifier.testTag("map_style_toggle_chip")
                )
            }

            if (!hasValidMapsApiKey) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f), RectangleShape)
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "Googleマップを表示するには、AI Studio の Secrets パネルに MAPS_API_KEY を設定して再ビルドしてください（現在は代替マップを表示中）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // 3. Right-side Sharp Square Zoom & GPS Controls (no circles / no borders)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MapControlButton(
                icon = Icons.Filled.Add,
                contentDescription = "ズームイン",
                onClick = {
                    if (hasValidMapsApiKey) {
                        coroutineScope.launch {
                            cameraPositionState.animate(CameraUpdateFactory.zoomIn(), 250)
                        }
                    } else {
                        zoomLevel = (zoomLevel + 1).coerceAtMost(18)
                    }
                },
                testTag = "map_zoom_in"
            )
            MapControlButton(
                icon = Icons.Filled.Remove,
                contentDescription = "ズームアウト",
                onClick = {
                    if (hasValidMapsApiKey) {
                        coroutineScope.launch {
                            cameraPositionState.animate(CameraUpdateFactory.zoomOut(), 250)
                        }
                    } else {
                        zoomLevel = (zoomLevel - 1).coerceAtLeast(3)
                    }
                },
                testTag = "map_zoom_out"
            )
            MapControlButton(
                icon = Icons.Filled.MyLocation,
                contentDescription = "現在地へ移動",
                onClick = { moveToCurrentLocation() },
                testTag = "map_my_location"
            )
        }

        // 4. Bottom Dropped Pin Card OR Collapsible Category-Grouped Places Panel
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (pendingDroppedPin != null) {
                DroppedPinActionCard(
                    pin = pendingDroppedPin,
                    pendingEventForLocationPick = pendingEventForLocationPick,
                    onSavePin = { name, category, memo ->
                        val isPlaces = pendingDroppedPin.source == PlaceSearchSource.GOOGLE_PLACES
                        val draftPlace = SavedPlace(
                            name = name,
                            // Never persist Google Places-supplied address to Firestore
                            address = if (isPlaces) "" else pendingDroppedPin.displayName,
                            latitude = pendingDroppedPin.latitude,
                            longitude = pendingDroppedPin.longitude,
                            category = category.wireValue,
                            memo = memo.takeIf { it.isNotBlank() },
                            placeSource = if (isPlaces) PlaceSource.PLACES else PlaceSource.MANUAL,
                            googlePlaceId = pendingDroppedPin.googlePlaceId,
                            coordCachedAtEpochMillis = if (isPlaces) pendingDroppedPin.fetchedAtEpochMillis else null
                        )
                        onSavePlace(draftPlace) { savedId ->
                            val persisted = draftPlace.copy(id = savedId)
                            if (pendingEventForLocationPick != null && pendingEventForLocationPick.id.isNotBlank()) {
                                onAttachPlaceToEvent(pendingEventForLocationPick, persisted)
                                onCancelLocationPickMode()
                            } else {
                                selectedPlace = persisted
                            }
                            onClearDroppedPin()
                        }
                    },
                    onCreateEventDirectly = { name ->
                        val isPlaces = pendingDroppedPin.source == PlaceSearchSource.GOOGLE_PLACES
                        val draftPlace = SavedPlace(
                            name = name,
                            address = if (isPlaces) "" else pendingDroppedPin.displayName,
                            latitude = pendingDroppedPin.latitude,
                            longitude = pendingDroppedPin.longitude,
                            category = PlaceCategory.OTHER.wireValue,
                            placeSource = if (isPlaces) PlaceSource.PLACES else PlaceSource.MANUAL,
                            googlePlaceId = pendingDroppedPin.googlePlaceId,
                            coordCachedAtEpochMillis = if (isPlaces) pendingDroppedPin.fetchedAtEpochMillis else null
                        )
                        onSavePlace(draftPlace) { savedId ->
                            onClearDroppedPin()
                            onCreateEventAtPlace(draftPlace.copy(id = savedId))
                        }
                    },
                    onDismiss = onClearDroppedPin,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            } else if (snapshot.places.isNotEmpty()) {
                GroupedPlacesBottomPanel(
                    groups = groupedPlaces,
                    snapshot = snapshot,
                    unavailableReasons = pinValidation.expiredOrUnavailableReasons,
                    expanded = placesPanelExpanded,
                    onToggleExpanded = { placesPanelExpanded = !placesPanelExpanded },
                    onSelectPlace = { place ->
                        focusMapOn(place.latitude, place.longitude, 16f)
                        selectedPlace = place
                    },
                    onRetryRefresh = onRetryPlaceRefresh,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f), RectangleShape)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "マップをタップするか検索してピンを立て、保存した場所を4カテゴリに整理できます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!hasValidMapsApiKey || showingPlacesAttribution) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showingPlacesAttribution) {
                        Box(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RectangleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Powered by Google",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    if (!hasValidMapsApiKey) {
                        val attributionText = remember(mapTileStyle, centerLat, centerLng) {
                            when {
                                mapTileStyle == MapTileStyle.OSM -> "© OpenStreetMap contributors"
                                isInsideJapan(centerLat, centerLng) -> "出典: 地理院タイル"
                                else -> "© OpenStreetMap contributors"
                            }
                        }
                        Box(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RectangleShape)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = attributionText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // Selected SavedPlace Detail Bottom Sheet
    selectedPlace?.let { activePlace ->
        val freshPlace = snapshot.places.firstOrNull { it.id == activePlace.id } ?: activePlace
        val linkedItems = remember(snapshot, freshPlace.id) {
            snapshot.linkedItemsFor(EntityType.PLACE, freshPlace.id)
        }
        val unavailableReason = pinValidation.expiredOrUnavailableReasons[freshPlace.id]
        SavedPlaceDetailSheet(
            place = freshPlace,
            unavailableReason = unavailableReason,
            linkedItems = linkedItems,
            pendingEventForLocationPick = pendingEventForLocationPick,
            onRetryRefresh = { onRetryPlaceRefresh(freshPlace) },
            onAttachToPendingEvent = {
                if (pendingEventForLocationPick != null && pendingEventForLocationPick.id.isNotBlank()) {
                    onAttachPlaceToEvent(pendingEventForLocationPick, freshPlace)
                    onCancelLocationPickMode()
                    selectedPlace = null
                }
            },
            onChooseEventToAttach = {
                selectedPlace = null
                showAttachEventPickerFor = freshPlace
            },
            onCreateEventHere = {
                selectedPlace = null
                onCreateEventAtPlace(freshPlace)
            },
            onAddLinkClick = {
                onAddLinkToPlace(freshPlace)
            },
            onAttachNotesClick = {
                onAttachNotesToPlace(freshPlace)
            },
            onLinkedItemClick = { item ->
                if (!item.isBroken) selectedPlace = null
                onLinkedItemClick(item)
            },
            onUnlinkClick = onUnlinkClick,
            onOpenInGoogleMaps = {
                val uri = Uri.parse(
                    "geo:${freshPlace.latitude},${freshPlace.longitude}?q=${freshPlace.latitude},${freshPlace.longitude}(${Uri.encode(freshPlace.name)})"
                )
                val intent = Intent(Intent.ACTION_VIEW, uri)
                runCatching { context.startActivity(intent) }
                    .onFailure { onNotify("地図アプリを起動できませんでした") }
            },
            onDelete = {
                onDeletePlace(freshPlace)
                selectedPlace = null
            },
            onDismiss = { selectedPlace = null }
        )
    }

    // Event Picker Sheet
    showAttachEventPickerFor?.let { placeToAttach ->
        AttachPlaceToEventSheet(
            place = placeToAttach,
            events = remember(snapshot.events) { snapshot.events.filter { !it.isWorkingLocation } },
            onSelectEvent = { evt ->
                onAttachPlaceToEvent(evt, placeToAttach)
                showAttachEventPickerFor = null
            },
            onCreateNewEvent = {
                showAttachEventPickerFor = null
                onCreateEventAtPlace(placeToAttach)
            },
            onDismiss = { showAttachEventPickerFor = null }
        )
    }
}

@Composable
private fun MapSharpFilterToggle(
    selected: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    label: String,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
    }
    Surface(
        onClick = onClick,
        shape = RectangleShape,
        color = bg,
        modifier = modifier.height(36.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupedPlacesBottomPanel(
    groups: List<com.example.model.PlaceCategoryGroup>,
    snapshot: WorkspaceSnapshot,
    unavailableReasons: Map<String, String>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectPlace: (SavedPlace) -> Unit,
    onRetryRefresh: (SavedPlace) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val totalCount = groups.sumOf { it.places.size }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f), RectangleShape)
            .testTag("map_grouped_places_panel")
    ) {
        // Collapsible / Expandable sharp header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("map_places_panel_toggle"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "保存した場所 ($totalCount)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    groups.forEach { grp ->
                        Text(
                            text = "${grp.category.displayLabel} ${grp.places.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.mapAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                contentDescription = if (expanded) "パネルを閉じる" else "パネルを開く",
                tint = MaterialTheme.colorScheme.primary
            )
        }

        if (expanded) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                groups.forEach { group ->
                    item(key = "place_grp_${group.category.name}") {
                        Text(
                            text = "${group.category.displayLabel}（${group.places.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.mapAccent,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    items(group.places, key = { it.id }) { place ->
                        val linkCount = snapshot.linkCountFor(EntityType.PLACE, place.id)
                        val unavailableReason = unavailableReasons[place.id]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (unavailableReason != null) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    RectangleShape
                                )
                                .clickable(enabled = unavailableReason == null) { onSelectPlace(place) }
                                .padding(horizontal = 10.dp, vertical = 9.dp)
                                .testTag("map_saved_place_row_${place.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(26.dp)
                                    .background(if (unavailableReason != null) MaterialTheme.colorScheme.error else colors.mapAccent)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (unavailableReason != null) {
                                    Text(
                                        text = unavailableReason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    val subtitle = buildList {
                                        if (place.placeSource == PlaceSource.PLACES) add("Places座標")
                                        if (linkCount > 0) add("リンク${linkCount}件")
                                        if (place.address.isNotBlank()) add(place.address)
                                    }.joinToString("・")
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            if (unavailableReason != null) {
                                Surface(
                                    onClick = { onRetryRefresh(place) },
                                    shape = RectangleShape,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.testTag("map_retry_place_${place.id}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = "座標再取得",
                                            tint = MaterialTheme.colorScheme.onError,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "再取得",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onError
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeGoogleMapCanvas(
    cameraPositionState: CameraPositionState,
    mapType: MapType,
    isMyLocationEnabled: Boolean,
    places: List<SavedPlace>,
    events: List<ScheduleEvent>,
    tasks: List<com.example.model.TaskItem>,
    droppedPin: PlaceSearchResult?,
    onMapTapped: (Double, Double) -> Unit,
    onPlacePinTapped: (SavedPlace) -> Unit,
    onEventPinTapped: (ScheduleEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val mapProperties = remember(mapType, isMyLocationEnabled) {
        MapProperties(
            mapType = mapType,
            isMyLocationEnabled = isMyLocationEnabled,
            isBuildingEnabled = true
        )
    }
    val mapUiSettings = remember {
        MapUiSettings(
            zoomControlsEnabled = false,
            myLocationButtonEnabled = false,
            compassEnabled = true,
            mapToolbarEnabled = false
        )
    }

    GoogleMap(
        modifier = modifier,
        cameraPositionState = cameraPositionState,
        properties = mapProperties,
        uiSettings = mapUiSettings,
        contentPadding = PaddingValues(top = 128.dp, bottom = 76.dp),
        onMapClick = { latLng ->
            onMapTapped(latLng.latitude, latLng.longitude)
        },
        onPOIClick = { poi ->
            onMapTapped(poi.latLng.latitude, poi.latLng.longitude)
        }
    ) {
        places.forEach { place ->
            key("gmap_place_${place.id}") {
                val markerState = rememberUpdatedMarkerState(
                    position = LatLng(place.latitude, place.longitude)
                )
                Marker(
                    state = markerState,
                    title = place.name,
                    snippet = place.address.ifBlank { place.categoryEnum.displayLabel },
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_CYAN),
                    onClick = {
                        onPlacePinTapped(place)
                        true
                    }
                )
            }
        }

        events.forEach { evt ->
            val lat = evt.latitude ?: return@forEach
            val lng = evt.longitude ?: return@forEach
            key("gmap_event_${evt.id}") {
                val markerState = rememberUpdatedMarkerState(position = LatLng(lat, lng))
                Marker(
                    state = markerState,
                    title = evt.title,
                    snippet = evt.locationName ?: "予定の場所",
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE),
                    onClick = {
                        onEventPinTapped(evt)
                        true
                    }
                )
            }
        }

        tasks.forEach { task ->
            val lat = task.latitude ?: return@forEach
            val lng = task.longitude ?: return@forEach
            key("gmap_task_${task.id}") {
                val markerState = rememberUpdatedMarkerState(position = LatLng(lat, lng))
                Marker(
                    state = markerState,
                    title = task.title,
                    snippet = "タスクの場所",
                    icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN),
                    onClick = {
                        onMapTapped(lat, lng)
                        true
                    }
                )
            }
        }

        droppedPin?.let { pin ->
            val markerState = rememberUpdatedMarkerState(
                position = LatLng(pin.latitude, pin.longitude)
            )
            Marker(
                state = markerState,
                title = pin.shortName,
                snippet = pin.displayName,
                icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED)
            )
        }
    }
}

@Composable
private fun InteractiveSlippyMap(
    centerLat: Double,
    centerLng: Double,
    zoom: Int,
    tileStyle: MapTileStyle,
    places: List<SavedPlace>,
    events: List<ScheduleEvent>,
    tasks: List<com.example.model.TaskItem>,
    droppedPin: PlaceSearchResult?,
    onCenterChanged: (Double, Double) -> Unit,
    onZoomChanged: (Int) -> Unit,
    onMapTapped: (Double, Double) -> Unit,
    onPlacePinTapped: (SavedPlace) -> Unit,
    onEventPinTapped: (ScheduleEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val colors = LocalLinkPlanColors.current
    val tileSizePx = with(density) { TILE_SIZE_DP.toPx() }.toDouble()

    val tileImageLoader = remember(context) {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", MAP_TILE_USER_AGENT)
                    .header("Accept", "image/png,image/*")
                    .build()
                chain.proceed(req)
            }
            .build()
        ImageLoader.Builder(context)
            .okHttpClient(okHttp)
            .respectCacheHeaders(false)
            .build()
    }
    DisposableEffect(tileImageLoader) {
        onDispose { tileImageLoader.shutdown() }
    }

    BoxWithConstraints(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clipToBounds()
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.toDouble()
        val heightPx = with(density) { maxHeight.toPx() }.toDouble()
        val worldPixels = tileSizePx * 2.0.pow(zoom)
        val centerWorldX = lngToWorldX(centerLng, zoom, tileSizePx)
        val centerWorldY = latToWorldY(centerLat, zoom, tileSizePx)
        val topLeftWorldX = centerWorldX - widthPx / 2.0
        val topLeftWorldY = centerWorldY - heightPx / 2.0

        val minTileX = floor(topLeftWorldX / tileSizePx).toInt()
        val maxTileX = floor((topLeftWorldX + widthPx) / tileSizePx).toInt()
        val minTileY = floor(topLeftWorldY / tileSizePx).toInt()
        val maxTileY = floor((topLeftWorldY + heightPx) / tileSizePx).toInt()
        val maxTileIndex = (1 shl zoom) - 1

        var pinchAccumulator by remember { mutableDoubleStateOf(1.0) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(zoom, centerLat, centerLng, tileSizePx) {
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        if (pan.x != 0f || pan.y != 0f) {
                            val nextWorldX = centerWorldX - pan.x
                            val nextWorldY = (centerWorldY - pan.y).coerceIn(0.0, worldPixels)
                            onCenterChanged(
                                worldYToLat(nextWorldY, zoom, tileSizePx),
                                worldXToLng(nextWorldX, zoom, tileSizePx)
                            )
                        }
                        if (zoomChange != 1f) {
                            pinchAccumulator *= zoomChange
                            if (pinchAccumulator > 1.35) {
                                pinchAccumulator = 1.0
                                onZoomChanged(1)
                            } else if (pinchAccumulator < 0.72) {
                                pinchAccumulator = 1.0
                                onZoomChanged(-1)
                            }
                        }
                    }
                }
                .pointerInput(zoom, centerLat, centerLng, widthPx, heightPx, tileSizePx) {
                    detectTapGestures { offset ->
                        val tapWorldX = topLeftWorldX + offset.x
                        val tapWorldY = (topLeftWorldY + offset.y).coerceIn(0.0, worldPixels)
                        onMapTapped(
                            worldYToLat(tapWorldY, zoom, tileSizePx),
                            wrapLongitude(worldXToLng(tapWorldX, zoom, tileSizePx))
                        )
                    }
                }
        ) {
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    if (ty < 0 || ty > maxTileIndex) continue
                    val wrappedX = ((tx % (maxTileIndex + 1)) + (maxTileIndex + 1)) % (maxTileIndex + 1)
                    val offsetX = (tx * tileSizePx - topLeftWorldX).roundToInt()
                    val offsetY = (ty * tileSizePx - topLeftWorldY).roundToInt()
                    val tileUrl = resolveTileUrl(tileStyle, zoom, wrappedX, ty)

                    key(tileStyle, zoom, tx, ty) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(tileUrl)
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .crossfade(false)
                                .build(),
                            imageLoader = tileImageLoader,
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier
                                .offset { IntOffset(offsetX, offsetY) }
                                .size(TILE_SIZE_DP)
                        )
                    }
                }
            }

            events.forEach { evt ->
                val lat = evt.latitude ?: return@forEach
                val lng = evt.longitude ?: return@forEach
                val px = (lngToWorldX(lng, zoom, tileSizePx) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(lat, zoom, tileSizePx) - topLeftWorldY).roundToInt()
                if (px in -100..(widthPx.toInt() + 100) && py in -100..(heightPx.toInt() + 100)) {
                    MapMarkerPin(
                        label = evt.title,
                        color = colors.calendarAccent,
                        offsetX = px,
                        offsetY = py,
                        onClick = { onEventPinTapped(evt) }
                    )
                }
            }

            tasks.forEach { task ->
                val lat = task.latitude ?: return@forEach
                val lng = task.longitude ?: return@forEach
                val px = (lngToWorldX(lng, zoom, tileSizePx) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(lat, zoom, tileSizePx) - topLeftWorldY).roundToInt()
                if (px in -100..(widthPx.toInt() + 100) && py in -100..(heightPx.toInt() + 100)) {
                    MapMarkerPin(
                        label = task.title,
                        color = colors.taskAccent,
                        offsetX = px,
                        offsetY = py,
                        onClick = { onMapTapped(lat, lng) }
                    )
                }
            }

            places.forEach { place ->
                val px = (lngToWorldX(place.longitude, zoom, tileSizePx) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(place.latitude, zoom, tileSizePx) - topLeftWorldY).roundToInt()
                if (px in -100..(widthPx.toInt() + 100) && py in -100..(heightPx.toInt() + 100)) {
                    MapMarkerPin(
                        label = place.name,
                        color = colors.mapAccent,
                        offsetX = px,
                        offsetY = py,
                        onClick = { onPlacePinTapped(place) }
                    )
                }
            }

            droppedPin?.let { pin ->
                val px = (lngToWorldX(pin.longitude, zoom, tileSizePx) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(pin.latitude, zoom, tileSizePx) - topLeftWorldY).roundToInt()
                MapMarkerPin(
                    label = pin.shortName,
                    color = MaterialTheme.colorScheme.primary,
                    offsetX = px,
                    offsetY = py,
                    onClick = {}
                )
            }
        }
    }
}

@Composable
private fun MapMarkerPin(
    label: String,
    color: Color,
    offsetX: Int,
    offsetY: Int,
    onClick: () -> Unit
) {
    var pinSize by remember { mutableStateOf(IntSize.Zero) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .offset {
                IntOffset(
                    x = offsetX - pinSize.width / 2,
                    y = offsetY - pinSize.height
                )
            }
            .onSizeChanged { pinSize = it }
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .background(color, RectangleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.LocationOn,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
private fun MapControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RectangleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DroppedPinActionCard(
    pin: PlaceSearchResult,
    pendingEventForLocationPick: ScheduleEvent?,
    onSavePin: (String, PlaceCategory, String) -> Unit,
    onCreateEventDirectly: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val isGooglePlaces = pin.source == PlaceSearchSource.GOOGLE_PLACES
    // Policy requirement: NEVER auto-populate persisted name from Google Places API fields
    var name by remember(pin) { mutableStateOf(if (isGooglePlaces) "" else pin.shortName) }
    var category by remember { mutableStateOf(PlaceCategory.OTHER) }
    var memo by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.LocationOn, contentDescription = null, tint = colors.mapAccent)
                Column {
                    Text(
                        text = if (isGooglePlaces) pin.shortName else "選択した場所",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isGooglePlaces) "${pin.displayName} (Powered by Google)" else pin.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "閉じる")
            }
        }

        TextField(
            value = name,
            onValueChange = { name = it },
            label = {
                Text(if (isGooglePlaces) "自分の登録名を入力（施設名は保存されません）" else "場所の名前")
            },
            placeholder = {
                if (isGooglePlaces) Text("例: 最寄り駅、取引先、よく行くカフェ")
            },
            singleLine = true,
            shape = RectangleShape,
            colors = flatTextFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dropped_pin_name_input")
        )

        // Strict 4-category sharp row: 自宅 / 職場 / よく使う場所 / その他
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PlaceCategory.DISPLAY_ORDER.forEach { cat ->
                val selected = category == cat
                Surface(
                    onClick = { category = cat },
                    shape = RectangleShape,
                    color = if (selected) colors.mapAccent else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("place_cat_${cat.name}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            text = cat.displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) colors.onMapAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    if (name.isNotBlank()) onSavePin(name.trim(), category, memo.trim())
                },
                enabled = name.isNotBlank(),
                shape = RectangleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_pin_button")
            ) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (pendingEventForLocationPick != null) "この場所を予定に設定" else "場所を保存",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (pendingEventForLocationPick == null) {
                Surface(
                    onClick = {
                        if (name.isNotBlank()) onCreateEventDirectly(name.trim())
                    },
                    enabled = name.isNotBlank(),
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("pin_create_event_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                        Icon(
                            Icons.Filled.CalendarMonth,
                            contentDescription = null,
                            tint = colors.calendarAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "ここで予定作成",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedPlaceDetailSheet(
    place: SavedPlace,
    unavailableReason: String?,
    linkedItems: List<LinkedItemSummary>,
    pendingEventForLocationPick: ScheduleEvent?,
    onRetryRefresh: () -> Unit,
    onAttachToPendingEvent: () -> Unit,
    onChooseEventToAttach: () -> Unit,
    onCreateEventHere: () -> Unit,
    onAddLinkClick: () -> Unit,
    onAttachNotesClick: () -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onOpenInGoogleMaps: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = colors.mapAccent,
                        modifier = Modifier.size(28.dp)
                    )
                    Column {
                        Text(place.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = buildList {
                                add(place.categoryEnum.displayLabel)
                                if (place.address.isNotBlank()) add(place.address)
                                else add("%.4f, %.4f".format(place.latitude, place.longitude))
                            }.joinToString("・"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_place_button")) {
                    Icon(Icons.Filled.Delete, contentDescription = "場所を削除", tint = MaterialTheme.colorScheme.error)
                }
            }

            if (unavailableReason != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer, RectangleShape)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = unavailableReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = onRetryRefresh,
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.error
                    ) {
                        Text(
                            text = "再取得",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (pendingEventForLocationPick != null && pendingEventForLocationPick.id.isNotBlank()) {
                Button(
                    onClick = onAttachToPendingEvent,
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("attach_to_pending_event_button")
                ) {
                    Icon(Icons.Filled.EventAvailable, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("「${pendingEventForLocationPick.title}」の場所に設定")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onChooseEventToAttach,
                        shape = RectangleShape,
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("set_as_event_location_button")
                    ) {
                        Icon(Icons.Filled.EventAvailable, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("予定の場所に設定", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Surface(
                        onClick = onCreateEventHere,
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("create_event_at_place_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = colors.calendarAccent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("新規予定を作成", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Surface(
                onClick = onOpenInGoogleMaps,
                shape = RectangleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_google_maps_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Filled.Directions, contentDescription = null, tint = colors.mapAccent, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Googleマップで経路案内を開く", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            LinkedItemsSection(
                linkedItems = linkedItems,
                onAddLinkClick = onAddLinkClick,
                onAttachNotesClick = onAttachNotesClick,
                onItemClick = onLinkedItemClick,
                onUnlinkClick = onUnlinkClick
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AttachPlaceToEventSheet(
    place: SavedPlace,
    events: List<ScheduleEvent>,
    onSelectEvent: (ScheduleEvent) -> Unit,
    onCreateNewEvent: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFmt = remember { java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.JAPAN) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "「${place.name}」を設定する予定を選択",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Button(
                onClick = onCreateNewEvent,
                shape = RectangleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("この場所で新しい予定を作成する")
            }

            if (events.isEmpty()) {
                Text(
                    text = "既存の予定がまだありません。上のボタンから新しい予定を作成できます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(events, key = { it.id }) { evt ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RectangleShape)
                                .clickable { onSelectEvent(evt) }
                                .padding(14.dp)
                        ) {
                            Text(evt.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = dateFmt.format(java.util.Date(evt.startEpochMillis)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- WEB MERCATOR PROJECTION & TILE URL HELPERS ---

private fun isInsideJapan(lat: Double, lng: Double): Boolean {
    return lat in 20.0..46.5 && lng in 122.0..154.0
}

private fun resolveTileUrl(style: MapTileStyle, zoom: Int, x: Int, y: Int): String {
    if (style == MapTileStyle.OSM) {
        return "https://tile.openstreetmap.org/$zoom/$x/$y.png"
    }
    val tileCount = 2.0.pow(zoom)
    val tileCenterLng = ((x + 0.5) / tileCount) * 360.0 - 180.0
    val n = PI - (2.0 * PI * (y + 0.5)) / tileCount
    val tileCenterLat = Math.toDegrees(atan(sinh(n)))
    if (zoom >= 5 && !isInsideJapan(tileCenterLat, tileCenterLng)) {
        return "https://tile.openstreetmap.org/$zoom/$x/$y.png"
    }
    val layer = when (style) {
        MapTileStyle.GSI_PALE -> if (zoom >= 5) "pale" else "std"
        MapTileStyle.GSI_STD -> "std"
        MapTileStyle.OSM -> "std"
    }
    return "https://cyberjapandata.gsi.go.jp/xyz/$layer/$zoom/$x/$y.png"
}

private fun lngToWorldX(lng: Double, zoom: Int, tileSizePx: Double): Double {
    val scale = tileSizePx * 2.0.pow(zoom)
    return ((lng + 180.0) / 360.0) * scale
}

private fun latToWorldY(lat: Double, zoom: Int, tileSizePx: Double): Double {
    val clamped = lat.coerceIn(-85.05112878, 85.05112878)
    val rad = Math.toRadians(clamped)
    val scale = tileSizePx * 2.0.pow(zoom)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * scale
}

private fun worldXToLng(x: Double, zoom: Int, tileSizePx: Double): Double {
    val scale = tileSizePx * 2.0.pow(zoom)
    return (x / scale) * 360.0 - 180.0
}

private fun worldYToLat(y: Double, zoom: Int, tileSizePx: Double): Double {
    val scale = tileSizePx * 2.0.pow(zoom)
    val n = PI - (2.0 * PI * y) / scale
    return Math.toDegrees(atan(sinh(n)))
}

private fun wrapLongitude(lng: Double): Double {
    var result = ((lng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    if (result == -180.0 && lng > 0) result = 180.0
    return result
}
