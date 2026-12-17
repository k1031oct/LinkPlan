package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CalendarDomainLogic
import com.example.model.CalendarViewMode
import com.example.model.CalendarViewRenderState
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.flatTextFieldColors
import com.example.ui.components.horizontalSwipeAction
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CalendarScreen(
    renderState: CalendarViewRenderState,
    calendarColorsById: Map<String, String> = emptyMap(),
    onSelectViewMode: (CalendarViewMode) -> Unit,
    onSelectDate: (Long) -> Unit,
    onEditEvent: (ScheduleEvent) -> Unit,
    onCreateEventForDate: (Long) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val bodySwipeThresholdPx = remember(density) { with(density) { 56.dp.toPx() } }
    val palette = rememberResolvedCalendarPalette(calendarColorsById)
    val viewMode = renderState.viewMode
    val selectedDateMillis = renderState.selectedDateMillis

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        CalendarCompactHeader(
            title = renderState.periodTitle,
            selectedMode = viewMode,
            onSelectMode = onSelectViewMode,
            onPrev = {
                onSelectDate(CalendarDomainLogic.shiftSelectedDate(selectedDateMillis, viewMode, -1))
            },
            onNext = {
                onSelectDate(CalendarDomainLogic.shiftSelectedDate(selectedDateMillis, viewMode, 1))
            },
            onToday = {
                onSelectDate(System.currentTimeMillis())
            }
        )

        // Calendar body: horizontal swipe shifts prev/next period without blocking vertical scroll or taps
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .horizontalSwipeAction(
                    key1 = viewMode,
                    key2 = selectedDateMillis,
                    thresholdPx = bodySwipeThresholdPx,
                    onSwipeLeft = {
                        onSelectDate(CalendarDomainLogic.shiftSelectedDate(selectedDateMillis, viewMode, +1))
                    },
                    onSwipeRight = {
                        onSelectDate(CalendarDomainLogic.shiftSelectedDate(selectedDateMillis, viewMode, -1))
                    }
                )
        ) {
            when (viewMode) {
                CalendarViewMode.LIST -> renderState.listModel?.let { listModel ->
                    CalendarListView(
                        model = listModel,
                        palette = palette,
                        onSelectDate = onSelectDate,
                        onEditEvent = onEditEvent,
                        onCreateEventForDate = onCreateEventForDate,
                        onLinkedItemClick = onLinkedItemClick
                    )
                }
                CalendarViewMode.DAY -> renderState.dayModel?.let { dayModel ->
                    CalendarDayTimelineView(
                        model = dayModel,
                        palette = palette,
                        onEditEvent = onEditEvent,
                        onCreateEventAtMillis = onCreateEventForDate
                    )
                }
                CalendarViewMode.WEEK -> renderState.weekModel?.let { weekModel ->
                    CalendarWeekTimelineView(
                        model = weekModel,
                        palette = palette,
                        onSelectDate = onSelectDate,
                        onEditEvent = onEditEvent,
                        onCreateEventAtMillis = onCreateEventForDate
                    )
                }
                CalendarViewMode.MONTH -> renderState.monthModel?.let { monthModel ->
                    CalendarMonthGridView(
                        model = monthModel,
                        selectedDateMillis = selectedDateMillis,
                        palette = palette,
                        onSelectDate = onSelectDate,
                        onOpenDayView = { dayMs ->
                            onSelectDate(dayMs)
                            onSelectViewMode(CalendarViewMode.DAY)
                        },
                        onEditEvent = onEditEvent,
                        onCreateEventForDate = onCreateEventForDate,
                        onLinkedItemClick = onLinkedItemClick
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EventEditorSheet(
    initialEvent: ScheduleEvent,
    snapshot: WorkspaceSnapshot,
    gwsConnected: Boolean,
    onSave: (ScheduleEvent, Boolean) -> Unit,
    onDelete: ((ScheduleEvent) -> Unit)?,
    onAddLinkClick: (ScheduleEvent) -> Unit,
    onAttachNotesClick: (ScheduleEvent) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onPickFromMap: (ScheduleEvent) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isEditing = initialEvent.id.isNotBlank()

    var title by remember(initialEvent) { mutableStateOf(initialEvent.title) }
    var description by remember(initialEvent) { mutableStateOf(initialEvent.description.orEmpty()) }
    var allDay by remember(initialEvent) { mutableStateOf(initialEvent.allDay) }
    var startMillis by remember(initialEvent) { mutableLongStateOf(initialEvent.startEpochMillis) }
    var endMillis by remember(initialEvent) { mutableLongStateOf(initialEvent.endEpochMillis) }
    var colorKey by remember(initialEvent) { mutableStateOf(initialEvent.colorKey) }
    var locationName by remember(initialEvent) { mutableStateOf(initialEvent.locationName.orEmpty()) }
    var locationAddress by remember(initialEvent) { mutableStateOf(initialEvent.locationAddress.orEmpty()) }
    var latitude by remember(initialEvent) { mutableStateOf(initialEvent.latitude) }
    var longitude by remember(initialEvent) { mutableStateOf(initialEvent.longitude) }
    var placeId by remember(initialEvent) { mutableStateOf(initialEvent.placeId) }
    var syncToGws by remember(initialEvent, gwsConnected) {
        mutableStateOf(gwsConnected || initialEvent.isSyncedWithGws)
    }

    val dateTimeFmt = remember { SimpleDateFormat("yyyy/M/d (E) HH:mm", Locale.JAPAN) }
    val dateOnlyFmt = remember { SimpleDateFormat("yyyy/M/d (E)", Locale.JAPAN) }
    val linkedItems = remember(snapshot, initialEvent.id) {
        if (isEditing) snapshot.linkedItemsFor(EntityType.EVENT, initialEvent.id) else emptyList()
    }

    fun buildDraft(): ScheduleEvent {
        val normalizedStart = if (allDay) CalendarDomainLogic.startOfDayMillis(startMillis) else startMillis
        val normalizedEnd = if (allDay) {
            CalendarDomainLogic.endOfDayInclusiveMillis(endMillis.coerceAtLeast(normalizedStart))
        } else {
            endMillis.coerceAtLeast(normalizedStart)
        }
        return initialEvent.copy(
            title = title.trim(),
            description = description.trim().takeIf { it.isNotEmpty() },
            startEpochMillis = normalizedStart,
            endEpochMillis = normalizedEnd,
            allDay = allDay,
            colorKey = colorKey,
            locationName = locationName.trim().takeIf { it.isNotEmpty() },
            locationAddress = locationAddress.trim().takeIf { it.isNotEmpty() },
            latitude = latitude,
            longitude = longitude,
            placeId = placeId
        )
    }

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
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEditing) "予定を編集" else "新しい予定",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (isEditing && onDelete != null) {
                    IconButton(
                        onClick = {
                            onDelete(initialEvent)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("delete_event_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "予定を削除",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            TextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タイトル") },
                singleLine = true,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("event_title_input")
            )

            // Time adjustment block (borderless flat tonal plane)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RectangleShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("終日イベント", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Switch(checked = allDay, onCheckedChange = { allDay = it })
                }
                Text(
                    text = "開始: ${if (allDay) dateOnlyFmt.format(Date(startMillis)) else dateTimeFmt.format(Date(startMillis))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "終了: ${if (allDay) dateOnlyFmt.format(Date(endMillis)) else dateTimeFmt.format(Date(endMillis))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "-1日" to -86_400_000L,
                        "+1日" to 86_400_000L,
                        "-1時間" to -3_600_000L,
                        "+1時間" to 3_600_000L
                    ).forEach { (label, delta) ->
                        Surface(
                            onClick = {
                                startMillis += delta
                                endMillis += delta
                            },
                            shape = RectangleShape,
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { endMillis += 1_800_000L },
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = "終了+30分",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                    Surface(
                        onClick = { endMillis += 86_400_000L },
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Text(
                            text = "終了+1日",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            TextField(
                value = locationName,
                onValueChange = { locationName = it },
                label = { Text("場所（マップまたは保存場所から設定可）") },
                leadingIcon = { Icon(Icons.Filled.LocationOn, contentDescription = null, tint = colors.mapAccent) },
                singleLine = true,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("event_location_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { onPickFromMap(buildDraft()) },
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("event_pick_map_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Filled.Map, contentDescription = null, tint = colors.mapAccent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("マップから選ぶ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                if (isEditing) {
                    Surface(
                        onClick = { onAttachNotesClick(initialEvent) },
                        shape = RectangleShape,
                        color = colors.noteContainer,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .testTag("event_attach_notes_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Filled.Description, contentDescription = null, tint = colors.noteAccent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("メモ添付", style = MaterialTheme.typography.labelLarge, color = colors.noteAccent)
                        }
                    }
                }
            }

            if (snapshot.places.isNotEmpty()) {
                Text(
                    text = "保存済みの場所",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    snapshot.places.take(3).forEach { savedPlace: SavedPlace ->
                        val selected = placeId == savedPlace.id
                        Surface(
                            onClick = {
                                locationName = savedPlace.name
                                locationAddress = savedPlace.address
                                latitude = savedPlace.latitude
                                longitude = savedPlace.longitude
                                placeId = savedPlace.id
                            },
                            shape = RectangleShape,
                            color = if (selected) colors.mapAccent else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = savedPlace.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) colors.onMapAccent else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            TextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("詳細・メモ") },
                minLines = 3,
                maxLines = 5,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("event_description_input")
            )

            // Sharp square color selector
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("カラー", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(
                    "INDIGO" to colors.calendarAccent,
                    "TEAL" to colors.taskAccent,
                    "AMBER" to colors.noteAccent,
                    "CORAL" to colors.mapAccent
                ).forEach { (key, col) ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(col, RectangleShape)
                            .clickable { colorKey = key },
                        contentAlignment = Alignment.Center
                    ) {
                        if (colorKey == key) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(Color.White, RectangleShape)
                            )
                        }
                    }
                }
            }

            // GWS Calendar Sync toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Googleカレンダーに保存・同期", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (gwsConnected) "保存時にGoogleカレンダーへ即時反映されます" else "GWS未連携時はクラウドのみに保存されます",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = syncToGws, onCheckedChange = { syncToGws = it })
            }

            if (isEditing) {
                LinkedItemsSection(
                    linkedItems = linkedItems,
                    onAddLinkClick = { onAddLinkClick(initialEvent) },
                    onAttachNotesClick = { onAttachNotesClick(initialEvent) },
                    onItemClick = { item ->
                        if (!item.isBroken) {
                            onDismiss()
                            onLinkedItemClick(item)
                        }
                    },
                    onUnlinkClick = onUnlinkClick
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "キャンセル",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            onSave(buildDraft(), syncToGws)
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank(),
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_event_button")
                ) {
                    Text("保存")
                }
            }
        }
    }
}
