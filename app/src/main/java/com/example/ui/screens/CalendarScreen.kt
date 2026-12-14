package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.SyncSourcePill
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun CalendarScreen(
    snapshot: WorkspaceSnapshot,
    selectedDateMillis: Long,
    onSelectDate: (Long) -> Unit,
    onEditEvent: (ScheduleEvent) -> Unit,
    onCreateEventForDate: (Long) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val initialCal = remember(selectedDateMillis) {
        Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
    }
    var displayedYear by remember { mutableIntStateOf(initialCal.get(Calendar.YEAR)) }
    var displayedMonth by remember { mutableIntStateOf(initialCal.get(Calendar.MONTH)) }

    val selectedCal = remember(selectedDateMillis) {
        Calendar.getInstance().apply { timeInMillis = selectedDateMillis }
    }
    val todayCal = remember { Calendar.getInstance() }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.JAPAN) }
    val selectedDateTitle = remember(selectedDateMillis) {
        SimpleDateFormat("M月d日 (E) の予定", Locale.JAPAN).format(Date(selectedDateMillis))
    }

    val eventDaysInMonth = remember(snapshot.events, displayedYear, displayedMonth) {
        snapshot.events.mapNotNull { evt ->
            val c = Calendar.getInstance().apply { timeInMillis = evt.startEpochMillis }
            if (c.get(Calendar.YEAR) == displayedYear && c.get(Calendar.MONTH) == displayedMonth) {
                c.get(Calendar.DAY_OF_MONTH)
            } else null
        }.toSet()
    }

    val selectedDayEvents = remember(snapshot.events, selectedDateMillis) {
        val y = selectedCal.get(Calendar.YEAR)
        val d = selectedCal.get(Calendar.DAY_OF_YEAR)
        snapshot.events.filter { evt ->
            val ec = Calendar.getInstance().apply { timeInMillis = evt.startEpochMillis }
            ec.get(Calendar.YEAR) == y && ec.get(Calendar.DAY_OF_YEAR) == d
        }
    }

    val calendarGridDays = remember(displayedYear, displayedMonth) {
        val firstDay = Calendar.getInstance().apply {
            set(displayedYear, displayedMonth, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val leadingEmpty = firstDay.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY
        val daysInMonth = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH)
        buildList<Int?> {
            repeat(leadingEmpty) { add(null) }
            for (day in 1..daysInMonth) add(day)
            while (size % 7 != 0) add(null)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Month Calendar Card
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (displayedMonth == 0) {
                                    displayedMonth = 11
                                    displayedYear -= 1
                                } else displayedMonth -= 1
                            },
                            modifier = Modifier.testTag("calendar_prev_month")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "前の月")
                        }
                        Text(
                            text = "${displayedYear}年 ${displayedMonth + 1}月",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = {
                                if (displayedMonth == 11) {
                                    displayedMonth = 0
                                    displayedYear += 1
                                } else displayedMonth += 1
                            },
                            modifier = Modifier.testTag("calendar_next_month")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "次の月")
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Weekday headers
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("日", "月", "火", "水", "木", "金", "土").forEachIndexed { idx, label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = when (idx) {
                                    0 -> colors.mapAccent
                                    6 -> colors.calendarAccent
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Calendar weeks
                    calendarGridDays.chunked(7).forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            week.forEach { day ->
                                if (day == null) {
                                    Box(modifier = Modifier.weight(1f).aspectRatio(1f))
                                } else {
                                    val isSelected = selectedCal.get(Calendar.YEAR) == displayedYear &&
                                        selectedCal.get(Calendar.MONTH) == displayedMonth &&
                                        selectedCal.get(Calendar.DAY_OF_MONTH) == day
                                    val isToday = todayCal.get(Calendar.YEAR) == displayedYear &&
                                        todayCal.get(Calendar.MONTH) == displayedMonth &&
                                        todayCal.get(Calendar.DAY_OF_MONTH) == day
                                    val hasEvents = day in eventDaysInMonth

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .padding(2.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    isSelected -> colors.calendarAccent
                                                    isToday -> colors.calendarContainer
                                                    else -> Color.Transparent
                                                }
                                            )
                                            .clickable {
                                                val chosen = Calendar.getInstance().apply {
                                                    set(displayedYear, displayedMonth, day, 10, 0, 0)
                                                    set(Calendar.MILLISECOND, 0)
                                                }
                                                onSelectDate(chosen.timeInMillis)
                                            }
                                            .testTag("calendar_day_${displayedYear}_${displayedMonth + 1}_$day"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = day.toString(),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                                                color = when {
                                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                                    isToday -> colors.calendarAccent
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                            if (hasEvents) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(5.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                            else colors.calendarAccent
                                                        )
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

        // Selected Day Header + Quick Add
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedDateTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    onClick = { onCreateEventForDate(selectedDateMillis) },
                    shape = RoundedCornerShape(50),
                    color = colors.calendarContainer,
                    modifier = Modifier.testTag("calendar_add_event_day")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "この日に予定追加",
                            tint = colors.calendarAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "予定を追加",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.calendarAccent
                        )
                    }
                }
            }
        }

        if (selectedDayEvents.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.CalendarMonth,
                    accentColor = colors.calendarAccent,
                    title = "この日の予定はありません",
                    subtitle = "「予定を追加」から作成し、マップ上の場所や関連メモ・タスクをリンクできます。"
                )
            }
        } else {
            items(selectedDayEvents, key = { it.id }) { evt ->
                val linked = remember(snapshot, evt.id) {
                    snapshot.linkedItemsFor(EntityType.EVENT, evt.id)
                }
                val accent = when (evt.colorKey) {
                    "TEAL" -> colors.taskAccent
                    "AMBER" -> colors.noteAccent
                    "CORAL" -> colors.mapAccent
                    else -> colors.calendarAccent
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onEditEvent(evt) }
                        .testTag("calendar_event_card_${evt.id}")
                ) {
                    Row(modifier = Modifier.padding(14.dp)) {
                        Box(
                            modifier = Modifier
                                .width(5.dp)
                                .height(62.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accent)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (evt.allDay) "終日" else "${timeFmt.format(Date(evt.startEpochMillis))} - ${timeFmt.format(Date(evt.endEpochMillis))}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = accent
                                )
                                SyncSourcePill(
                                    syncedWithGws = evt.isSyncedWithGws,
                                    label = if (evt.isSyncedWithGws) "Googleカレンダー" else "ローカル"
                                )
                            }
                            Text(
                                text = evt.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!evt.description.isNullOrBlank()) {
                                Text(
                                    text = evt.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!evt.locationName.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LocationOn,
                                        contentDescription = "場所",
                                        tint = colors.mapAccent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = evt.locationName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.mapAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            LinkedItemsChipStrip(
                                linkedItems = linked,
                                onItemClick = onLinkedItemClick
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorSheet(
    initialEvent: ScheduleEvent,
    snapshot: WorkspaceSnapshot,
    gwsConnected: Boolean,
    onSave: (ScheduleEvent, Boolean) -> Unit,
    onDelete: ((ScheduleEvent) -> Unit)?,
    onAddLinkClick: (ScheduleEvent) -> Unit,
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
    val linkedItems = remember(snapshot, initialEvent.id) {
        if (isEditing) snapshot.linkedItemsFor(EntityType.EVENT, initialEvent.id) else emptyList()
    }

    fun buildDraft(): ScheduleEvent = initialEvent.copy(
        title = title.trim(),
        description = description.trim().takeIf { it.isNotEmpty() },
        startEpochMillis = startMillis,
        endEpochMillis = endMillis.coerceAtLeast(startMillis),
        allDay = allDay,
        colorKey = colorKey,
        locationName = locationName.trim().takeIf { it.isNotEmpty() },
        locationAddress = locationAddress.trim().takeIf { it.isNotEmpty() },
        latitude = latitude,
        longitude = longitude,
        placeId = placeId
    )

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
                Text(
                    text = if (isEditing) "予定を編集" else "新しい予定",
                    style = MaterialTheme.typography.titleLarge,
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

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タイトル") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("event_title_input")
            )

            // Time adjustment card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("終日イベント", style = MaterialTheme.typography.titleSmall)
                        Switch(checked = allDay, onCheckedChange = { allDay = it })
                    }
                    Text(
                        text = "開始: ${dateTimeFmt.format(Date(startMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "終了: ${dateTimeFmt.format(Date(endMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "-1時間" to -3_600_000L,
                            "+1時間" to 3_600_000L,
                            "+1日" to 86_400_000L
                        ).forEach { (label, delta) ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    startMillis += delta
                                    endMillis += delta
                                },
                                label = { Text(label) }
                            )
                        }
                        FilterChip(
                            selected = false,
                            onClick = { endMillis = (endMillis + 1_800_000L) },
                            label = { Text("長さ+30分") }
                        )
                    }
                }
            }

            // Location & Saved Places Picker
            OutlinedTextField(
                value = locationName,
                onValueChange = { locationName = it },
                label = { Text("場所（マップまたは保存場所から設定可）") },
                leadingIcon = { Icon(Icons.Filled.LocationOn, contentDescription = null, tint = colors.mapAccent) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("event_location_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onPickFromMap(buildDraft()) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("event_pick_map_button")
                ) {
                    Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("マップから場所を選ぶ")
                }
            }

            if (snapshot.places.isNotEmpty()) {
                Text(
                    text = "保存済みの場所からクイック選択:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    snapshot.places.take(3).forEach { savedPlace: SavedPlace ->
                        FilterChip(
                            selected = placeId == savedPlace.id,
                            onClick = {
                                locationName = savedPlace.name
                                locationAddress = savedPlace.address
                                latitude = savedPlace.latitude
                                longitude = savedPlace.longitude
                                placeId = savedPlace.id
                            },
                            label = {
                                Text(
                                    text = savedPlace.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("詳細・メモ") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("event_description_input")
            )

            // Color selector
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("カラー:", style = MaterialTheme.typography.labelLarge)
                listOf(
                    "INDIGO" to colors.calendarAccent,
                    "TEAL" to colors.taskAccent,
                    "AMBER" to colors.noteAccent,
                    "CORAL" to colors.mapAccent
                ).forEach { (key, col) ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(col)
                            .clickable { colorKey = key }
                            .padding(3.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (colorKey == key) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                            )
                        }
                    }
                }
            }

            // GWS Calendar Sync toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                    onItemClick = { item ->
                        onDismiss()
                        onLinkedItemClick(item)
                    },
                    onUnlinkClick = onUnlinkClick
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("キャンセル")
                }
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            onSave(buildDraft(), syncToGws)
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank(),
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
