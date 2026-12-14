package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.PlaceCategory
import com.example.model.PlaceSearchResult
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.ui.components.LinkedItemsSection
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import com.google.android.gms.location.LocationServices
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private const val TILE_SIZE_PX = 256.0
private const val DEFAULT_TOKYO_LAT = 35.681236
private const val DEFAULT_TOKYO_LNG = 139.767125

@SuppressLint("MissingPermission")
@Composable
fun MapScreen(
    snapshot: WorkspaceSnapshot,
    searchResults: List<PlaceSearchResult>,
    isSearching: Boolean,
    pendingDroppedPin: PlaceSearchResult?,
    pendingEventForLocationPick: ScheduleEvent?,
    focusedPlaceId: String?,
    onSearchPlaces: (String) -> Unit,
    onClearSearch: () -> Unit,
    onDropPin: (Double, Double) -> Unit,
    onClearDroppedPin: () -> Unit,
    onSavePlace: (SavedPlace, (String) -> Unit) -> Unit,
    onDeletePlace: (SavedPlace) -> Unit,
    onAttachPlaceToEvent: (ScheduleEvent, SavedPlace) -> Unit,
    onCreateEventAtPlace: (SavedPlace) -> Unit,
    onAddLinkToPlace: (SavedPlace) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onCancelLocationPickMode: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalLinkPlanColors.current
    val fusedLocationClient = remember(context) {
        LocationServices.getFusedLocationProviderClient(context)
    }

    var centerLat by remember { mutableDoubleStateOf(DEFAULT_TOKYO_LAT) }
    var centerLng by remember { mutableDoubleStateOf(DEFAULT_TOKYO_LNG) }
    var zoomLevel by remember { mutableIntStateOf(14) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedPlace by remember { mutableStateOf<SavedPlace?>(null) }
    var showAttachEventPickerFor by remember { mutableStateOf<SavedPlace?>(null) }
    var showEventsPins by remember { mutableStateOf(true) }
    var showTasksPins by remember { mutableStateOf(true) }

    LaunchedEffect(focusedPlaceId, snapshot.places) {
        if (!focusedPlaceId.isNullOrBlank()) {
            snapshot.places.firstOrNull { it.id == focusedPlaceId }?.let { place ->
                centerLat = place.latitude
                centerLng = place.longitude
                zoomLevel = 16
                selectedPlace = place
            }
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            fusedLocationClient.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        centerLat = loc.latitude
                        centerLng = loc.longitude
                        zoomLevel = 15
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
        if (hasFine) {
            fusedLocationClient.lastLocation
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        centerLat = loc.latitude
                        centerLng = loc.longitude
                        zoomLevel = 15
                    } else {
                        onNotify("現在地を取得できませんでした")
                    }
                }
        } else {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Full-bleed Interactive Slippy Tile Map Canvas
        InteractiveSlippyMap(
            centerLat = centerLat,
            centerLng = centerLng,
            zoom = zoomLevel,
            places = snapshot.places,
            events = if (showEventsPins) snapshot.events.filter { it.hasCoordinates } else emptyList(),
            tasks = if (showTasksPins) snapshot.tasks.filter { it.hasCoordinates } else emptyList(),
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
                    val linkedPlace = snapshot.places.firstOrNull { it.id == evt.placeId }
                    if (linkedPlace != null) {
                        selectedPlace = linkedPlace
                    } else {
                        onDropPin(evt.latitude, evt.longitude)
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Floating Search & Location-Pick Banner
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pendingEventForLocationPick != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.calendarAccent,
                    shadowElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.EventAvailable,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "「${pendingEventForLocationPick.title.ifBlank { "予定" }}」の場所をマップから選択中",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onCancelLocationPickMode,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "選択終了", tint = Color.White)
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("場所・駅・住所を検索してピン設定…") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "場所検索") },
                        trailingIcon = {
                            if (isSearching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    onClearSearch()
                                }) {
                                    Icon(Icons.Filled.Close, contentDescription = "クリア")
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchPlaces(searchQuery) }),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("map_search_input")
                    )
                }
            }

            if (searchResults.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                        items(searchResults) { res ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        centerLat = res.latitude
                                        centerLng = res.longitude
                                        zoomLevel = 16
                                        onDropPin(res.latitude, res.longitude)
                                        onClearSearch()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                    Text(
                                        text = res.shortName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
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
                }
            }

            // Layer toggle chips
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = showEventsPins,
                    onClick = { showEventsPins = !showEventsPins },
                    label = { Text("予定ピン") },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.CalendarMonth,
                            contentDescription = null,
                            tint = colors.calendarAccent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
                FilterChip(
                    selected = showTasksPins,
                    onClick = { showTasksPins = !showTasksPins },
                    label = { Text("タスクピン") },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = colors.taskAccent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                )
            }
        }

        // 3. Right-side Zoom & GPS Controls
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapControlButton(
                icon = Icons.Filled.Add,
                contentDescription = "ズームイン",
                onClick = { zoomLevel = (zoomLevel + 1).coerceAtMost(18) },
                testTag = "map_zoom_in"
            )
            MapControlButton(
                icon = Icons.Filled.Remove,
                contentDescription = "ズームアウト",
                onClick = { zoomLevel = (zoomLevel - 1).coerceAtLeast(3) },
                testTag = "map_zoom_out"
            )
            MapControlButton(
                icon = Icons.Filled.MyLocation,
                contentDescription = "現在地へ移動",
                onClick = { moveToCurrentLocation() },
                testTag = "map_my_location"
            )
        }

        // 4. Bottom Saved Places Horizontal Strip & Tap Hint
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pendingDroppedPin != null) {
                DroppedPinActionCard(
                    pin = pendingDroppedPin,
                    pendingEventForLocationPick = pendingEventForLocationPick,
                    onSavePin = { name, category, memo ->
                        val draftPlace = SavedPlace(
                            name = name,
                            address = pendingDroppedPin.displayName,
                            latitude = pendingDroppedPin.latitude,
                            longitude = pendingDroppedPin.longitude,
                            category = category.wireValue,
                            memo = memo.takeIf { it.isNotBlank() }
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
                        val draftPlace = SavedPlace(
                            name = name,
                            address = pendingDroppedPin.displayName,
                            latitude = pendingDroppedPin.latitude,
                            longitude = pendingDroppedPin.longitude,
                            category = PlaceCategory.MEETING.wireValue
                        )
                        onSavePlace(draftPlace) { savedId ->
                            onClearDroppedPin()
                            onCreateEventAtPlace(draftPlace.copy(id = savedId))
                        }
                    },
                    onDismiss = onClearDroppedPin,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            } else if (snapshot.places.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(snapshot.places, key = { it.id }) { place ->
                        val linkCount = snapshot.linkCountFor(EntityType.PLACE, place.id)
                        Surface(
                            onClick = {
                                centerLat = place.latitude
                                centerLng = place.longitude
                                zoomLevel = 16
                                selectedPlace = place
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                            shadowElevation = 4.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.testTag("map_saved_place_chip_${place.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = colors.mapAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = place.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (linkCount > 0) "${place.categoryEnum.displayLabel}・リンク${linkCount}件" else place.categoryEnum.displayLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                ) {
                    Text(
                        text = "マップの好きな場所をタップするか検索してピンを立て、予定の場所として設定できます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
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
        SavedPlaceDetailSheet(
            place = freshPlace,
            linkedItems = linkedItems,
            pendingEventForLocationPick = pendingEventForLocationPick,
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
            onLinkedItemClick = { item ->
                selectedPlace = null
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

    // Event Picker Sheet for "既存の予定の場所に設定"
    showAttachEventPickerFor?.let { placeToAttach ->
        AttachPlaceToEventSheet(
            place = placeToAttach,
            events = snapshot.events,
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
private fun InteractiveSlippyMap(
    centerLat: Double,
    centerLng: Double,
    zoom: Int,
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
    val tileSizeDp = with(density) { TILE_SIZE_PX.toFloat().toDp() }

    BoxWithConstraints(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clipToBounds()
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.toDouble()
        val heightPx = with(density) { maxHeight.toPx() }.toDouble()
        val worldPixels = TILE_SIZE_PX * 2.0.pow(zoom)
        val centerWorldX = lngToWorldX(centerLng, zoom)
        val centerWorldY = latToWorldY(centerLat, zoom)
        val topLeftWorldX = centerWorldX - widthPx / 2.0
        val topLeftWorldY = centerWorldY - heightPx / 2.0

        val minTileX = floor(topLeftWorldX / TILE_SIZE_PX).toInt()
        val maxTileX = floor((topLeftWorldX + widthPx) / TILE_SIZE_PX).toInt()
        val minTileY = floor(topLeftWorldY / TILE_SIZE_PX).toInt()
        val maxTileY = floor((topLeftWorldY + heightPx) / TILE_SIZE_PX).toInt()
        val maxTileIndex = (1 shl zoom) - 1

        var pinchAccumulator by remember { mutableDoubleStateOf(1.0) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(zoom, centerLat, centerLng) {
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        if (pan.x != 0f || pan.y != 0f) {
                            val nextWorldX = centerWorldX - pan.x
                            val nextWorldY = (centerWorldY - pan.y).coerceIn(0.0, worldPixels)
                            onCenterChanged(
                                worldYToLat(nextWorldY, zoom),
                                worldXToLng(nextWorldX, zoom)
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
                .pointerInput(zoom, centerLat, centerLng, widthPx, heightPx) {
                    detectTapGestures { offset ->
                        val tapWorldX = topLeftWorldX + offset.x
                        val tapWorldY = (topLeftWorldY + offset.y).coerceIn(0.0, worldPixels)
                        onMapTapped(
                            worldYToLat(tapWorldY, zoom),
                            wrapLongitude(worldXToLng(tapWorldX, zoom))
                        )
                    }
                }
        ) {
            // Render visible map tiles (CartoDB Voyager crisp street tiles)
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    if (ty < 0 || ty > maxTileIndex) continue
                    val wrappedX = ((tx % (maxTileIndex + 1)) + (maxTileIndex + 1)) % (maxTileIndex + 1)
                    val offsetX = (tx * TILE_SIZE_PX - topLeftWorldX).roundToInt()
                    val offsetY = (ty * TILE_SIZE_PX - topLeftWorldY).roundToInt()
                    val sub = listOf("a", "b", "c", "d")[((wrappedX + ty) and 3)]
                    val tileUrl = "https://$sub.basemaps.cartocdn.com/rastertiles/voyager/$zoom/$wrappedX/$ty.png"

                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(tileUrl)
                            .addHeader("User-Agent", "LinkPlanAndroid/1.0")
                            .crossfade(false)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .offset { IntOffset(offsetX, offsetY) }
                            .size(tileSizeDp)
                    )
                }
            }

            // Render Event Pins
            events.forEach { evt ->
                val lat = evt.latitude ?: return@forEach
                val lng = evt.longitude ?: return@forEach
                val px = (lngToWorldX(lng, zoom) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(lat, zoom) - topLeftWorldY).roundToInt()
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

            // Render Task Pins
            tasks.forEach { task ->
                val lat = task.latitude ?: return@forEach
                val lng = task.longitude ?: return@forEach
                val px = (lngToWorldX(lng, zoom) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(lat, zoom) - topLeftWorldY).roundToInt()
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

            // Render Saved Places Pins
            places.forEach { place ->
                val px = (lngToWorldX(place.longitude, zoom) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(place.latitude, zoom) - topLeftWorldY).roundToInt()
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

            // Render Active Dropped Pin
            droppedPin?.let { pin ->
                val px = (lngToWorldX(pin.longitude, zoom) - topLeftWorldX).roundToInt()
                val py = (latToWorldY(pin.latitude, zoom) - topLeftWorldY).roundToInt()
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
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .offset { IntOffset(offsetX - 58, offsetY - 56) }
            .clickable(onClick = onClick)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = color,
            shadowElevation = 4.dp
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Icon(
            imageVector = Icons.Filled.LocationOn,
            contentDescription = label,
            tint = color,
            modifier = Modifier.size(30.dp)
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
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
    var name by remember(pin) { mutableStateOf(pin.shortName) }
    var category by remember { mutableStateOf(PlaceCategory.MEETING) }
    var memo by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                        Text("選択した場所", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = pin.displayName,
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

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("場所の名前") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dropped_pin_name_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(PlaceCategory.MEETING, PlaceCategory.OFFICE, PlaceCategory.CAFE, PlaceCategory.CUSTOM).forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat.displayLabel) }
                    )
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
                    OutlinedButton(
                        onClick = {
                            if (name.isNotBlank()) onCreateEventDirectly(name.trim())
                        },
                        enabled = name.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pin_create_event_button")
                    ) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ここで予定作成", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    linkedItems: List<LinkedItemSummary>,
    pendingEventForLocationPick: ScheduleEvent?,
    onAttachToPendingEvent: () -> Unit,
    onChooseEventToAttach: () -> Unit,
    onCreateEventHere: () -> Unit,
    onAddLinkClick: () -> Unit,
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
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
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
                        Text(place.name, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = place.address.ifBlank { "%.4f, %.4f".format(place.latitude, place.longitude) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.testTag("delete_place_button")) {
                    Icon(Icons.Filled.Delete, contentDescription = "場所を削除", tint = MaterialTheme.colorScheme.error)
                }
            }

            if (pendingEventForLocationPick != null && pendingEventForLocationPick.id.isNotBlank()) {
                Button(
                    onClick = onAttachToPendingEvent,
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
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("set_as_event_location_button")
                    ) {
                        Icon(Icons.Filled.EventAvailable, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("予定の場所に設定", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onCreateEventHere,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("create_event_at_place_button")
                    ) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("新規予定を作成", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenInGoogleMaps,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_google_maps_button")
            ) {
                Icon(Icons.Filled.Directions, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Googleマップで経路案内を開く")
            }

            LinkedItemsSection(
                linkedItems = linkedItems,
                onAddLinkClick = onAddLinkClick,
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
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "「${place.name}」を設定する予定を選択",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Button(
                onClick = onCreateNewEvent,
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(events, key = { it.id }) { evt ->
                        Surface(
                            onClick = { onSelectEvent(evt) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(evt.title, style = MaterialTheme.typography.titleSmall)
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
}

// --- WEB MERCATOR PROJECTION HELPERS ---

private fun lngToWorldX(lng: Double, zoom: Int): Double {
    val scale = TILE_SIZE_PX * 2.0.pow(zoom)
    return ((lng + 180.0) / 360.0) * scale
}

private fun latToWorldY(lat: Double, zoom: Int): Double {
    val clamped = lat.coerceIn(-85.05112878, 85.05112878)
    val rad = Math.toRadians(clamped)
    val scale = TILE_SIZE_PX * 2.0.pow(zoom)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * scale
}

private fun worldXToLng(x: Double, zoom: Int): Double {
    val scale = TILE_SIZE_PX * 2.0.pow(zoom)
    return (x / scale) * 360.0 - 180.0
}

private fun worldYToLat(y: Double, zoom: Int): Double {
    val scale = TILE_SIZE_PX * 2.0.pow(zoom)
    val n = PI - (2.0 * PI * y) / scale
    return Math.toDegrees(atan(sinh(n)))
}

private fun wrapLongitude(lng: Double): Double {
    var result = ((lng + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    if (result == -180.0 && lng > 0) result = 180.0
    return result
}
