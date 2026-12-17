package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AllDaySpanBarDisplayModel
import com.example.model.CalendarDayDisplayModel
import com.example.model.CalendarDomainLogic
import com.example.model.CalendarListDisplayModel
import com.example.model.CalendarMonthDisplayModel
import com.example.model.CalendarViewMode
import com.example.model.CalendarWeekDisplayModel
import com.example.model.EventCardDisplayModel
import com.example.model.LinkedItemSummary
import com.example.model.MonthRowDisplayModel
import com.example.model.PositionedEventBlockDisplayModel
import com.example.model.ScheduleEvent
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.SyncSourcePill
import com.example.ui.theme.LinkPlanColors
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLinkPlanColors
import com.example.ui.theme.adjustCalendarColorForSurface
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class ResolvedColorTriplet(
    val accent: Color,
    val onAccent: Color,
    val container: Color
)

/**
 * Pre-resolved calendar color palette computed ONCE per `(calendarColorsById, isDark, themeColors)`
 * so individual event cards, chips, and timeline blocks never run RGB<->HSL math during scroll.
 */
@Immutable
data class ResolvedCalendarPalette(
    private val themeColors: LinkPlanColors,
    private val isDark: Boolean,
    private val byHex: Map<String, ResolvedColorTriplet>
) {
    fun accentFor(colorKey: String, calendarColorHex: String?): Color {
        if (!calendarColorHex.isNullOrBlank()) {
            byHex[calendarColorHex]?.let { return it.accent }
        }
        return when (colorKey.uppercase(Locale.ROOT)) {
            "TEAL", "EMERALD" -> themeColors.taskAccent
            "AMBER", "OCHRE" -> themeColors.noteAccent
            "CORAL", "TERRACOTTA" -> themeColors.mapAccent
            else -> themeColors.calendarAccent
        }
    }

    fun onAccentFor(colorKey: String, calendarColorHex: String?): Color {
        if (!calendarColorHex.isNullOrBlank()) {
            byHex[calendarColorHex]?.let { return it.onAccent }
        }
        return when (colorKey.uppercase(Locale.ROOT)) {
            "TEAL", "EMERALD" -> themeColors.onTaskAccent
            "AMBER", "OCHRE" -> themeColors.onNoteAccent
            "CORAL", "TERRACOTTA" -> themeColors.onMapAccent
            else -> themeColors.onCalendarAccent
        }
    }

    fun containerFor(colorKey: String, calendarColorHex: String?): Color {
        if (!calendarColorHex.isNullOrBlank()) {
            byHex[calendarColorHex]?.let { return it.container }
        }
        return when (colorKey.uppercase(Locale.ROOT)) {
            "TEAL", "EMERALD" -> themeColors.taskContainer
            "AMBER", "OCHRE" -> themeColors.noteContainer
            "CORAL", "TERRACOTTA" -> themeColors.mapContainer
            else -> themeColors.calendarContainer
        }
    }
}

@Composable
fun rememberResolvedCalendarPalette(
    calendarColorsById: Map<String, String>
): ResolvedCalendarPalette {
    val themeColors = LocalLinkPlanColors.current
    val isDark = LocalIsDarkTheme.current
    return remember(calendarColorsById, themeColors, isDark) {
        val resolvedByHex = HashMap<String, ResolvedColorTriplet>(calendarColorsById.size)
        val onAccentForHex = if (isDark) Color(0xFF0E1218) else Color.White
        val containerAlpha = if (isDark) 0.22f else 0.14f
        for (hex in calendarColorsById.values) {
            if (hex.isBlank() || resolvedByHex.containsKey(hex)) continue
            val accent = adjustCalendarColorForSurface(hex, isDark, themeColors.calendarAccent)
            resolvedByHex[hex] = ResolvedColorTriplet(
                accent = accent,
                onAccent = onAccentForHex,
                container = accent.copy(alpha = containerAlpha)
            )
        }
        ResolvedCalendarPalette(
            themeColors = themeColors,
            isDark = isDark,
            byHex = resolvedByHex
        )
    }
}

private val HOUR_LABELS: List<String> = List(24) { hour ->
    String.format(Locale.US, "%02d", hour)
}

/**
 * Detects a deliberate horizontal swipe without interfering with vertical scrolling or taps.
 * Immediately exits the pointer loop once vertical drag exceeds touch slop so vertical scroll
 * frames pay zero pointer-processing overhead.
 */
internal fun Modifier.horizontalSwipeAction(
    key1: Any?,
    key2: Any? = Unit,
    thresholdPx: Float,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
): Modifier = this.pointerInput(key1, key2, thresholdPx) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var totalDx = 0f
        var totalDy = 0f
        var lastX = down.position.x
        var lastY = down.position.y

        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break

            val dx = change.position.x - lastX
            val dy = change.position.y - lastY
            totalDx += dx
            totalDy += dy
            lastX = change.position.x
            lastY = change.position.y

            // Bail out immediately when gesture is predominantly vertical so scroll stays 60fps
            if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                break
            }

            if (abs(totalDx) >= thresholdPx && abs(totalDx) > abs(totalDy) * 1.45f) {
                change.consume()
                if (totalDx < 0f) {
                    onSwipeLeft()
                } else {
                    onSwipeRight()
                }
                break
            }
        }
    }
}

/**
 * Minimal, borderless view-mode indicator.
 * Shows ONLY the active view label + a razor-thin 4-segment position indicator.
 * - Horizontal swipe on this bar switches views: LIST <-> DAY <-> WEEK <-> MONTH.
 * - Tapping opens a compact sharp menu for 1-tap direct switching.
 */
@Composable
fun MinimalCalendarViewIndicator(
    selectedMode: CalendarViewMode,
    onSelectMode: (CalendarViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val swipeThresholdPx = remember(density) { with(density) { 36.dp.toPx() } }

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .horizontalSwipeAction(
                    key1 = selectedMode,
                    thresholdPx = swipeThresholdPx,
                    onSwipeLeft = {
                        val next = CalendarDomainLogic.adjacentViewMode(selectedMode, +1)
                        if (next != selectedMode) onSelectMode(next)
                    },
                    onSwipeRight = {
                        val prev = CalendarDomainLogic.adjacentViewMode(selectedMode, -1)
                        if (prev != selectedMode) onSelectMode(prev)
                    }
                )
                .clickable { menuExpanded = true }
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .testTag("calendar_view_indicator"),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = selectedMode.displayLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "⇄",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CalendarViewMode.entries.forEach { mode ->
                    val active = mode == selectedMode
                    Box(
                        modifier = Modifier
                            .width(if (active) 16.dp else 8.dp)
                            .height(2.dp)
                            .background(
                                if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                            )
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            shape = RectangleShape,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CalendarViewMode.entries.forEach { mode ->
                val active = mode == selectedMode
                DropdownMenuItem(
                    text = {
                        Text(
                            text = mode.displayLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onSelectMode(mode)
                    },
                    modifier = Modifier.testTag("calendar_mode_${mode.wireValue}")
                )
            }
        }
    }
}

/**
 * Compact header combining the minimal view indicator, editorial period title,
 * minimal prev/next arrows, and flat borderless "今日" trigger.
 */
@Composable
fun CalendarCompactHeader(
    title: String,
    selectedMode: CalendarViewMode,
    onSelectMode: (CalendarViewMode) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MinimalCalendarViewIndicator(
                selectedMode = selectedMode,
                onSelectMode = onSelectMode
            )
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onToday)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("calendar_today_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "今日",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
                    .testTag("calendar_period_title")
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPrev,
                    modifier = Modifier.testTag("calendar_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "前の期間",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.testTag("calendar_next_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "次の期間",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/**
 * Skippable, pure-render event card backed by precomputed @Immutable [EventCardDisplayModel].
 * Zero SimpleDateFormat allocations, zero Calendar allocations, zero link graph scans.
 */
@Composable
fun CalendarEventCard(
    item: EventCardDisplayModel,
    palette: ResolvedCalendarPalette,
    onEditEvent: (ScheduleEvent) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier,
    useHomeDateTimeLabel: Boolean = false,
    showDescription: Boolean = true,
    hideLocationWhenAllDay: Boolean = true,
    cardTestTagPrefix: String = "calendar_event_card"
) {
    val event = item.event
    val accent = palette.accentFor(event.colorKey, item.calendarColorHex)
    val timeText = if (useHomeDateTimeLabel) item.homeDateTimeLabel else item.timeLabel

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .clickable { onEditEvent(event) }
            .padding(end = 14.dp, top = 11.dp, bottom = 11.dp)
            .testTag("${cardTestTagPrefix}_${event.id}"),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(42.dp)
                .background(accent)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                if (event.isSyncedWithGws) {
                    SyncSourcePill(syncedWithGws = true, label = "Google")
                }
            }
            Text(
                text = event.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (showDescription) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!event.locationName.isNullOrBlank() && !(hideLocationWhenAllDay && event.allDay)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = event.locationName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (showDescription && !event.description.isNullOrBlank()) {
                Text(
                    text = event.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.linkedItems.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                LinkedItemsChipStrip(linkedItems = item.linkedItems, onItemClick = onLinkedItemClick)
            }
        }
    }
}

/**
 * 1. LIST VIEW: borderless editorial chronological day sections from precomputed display model.
 */
@Composable
fun CalendarListView(
    model: CalendarListDisplayModel,
    palette: ResolvedCalendarPalette,
    onSelectDate: (Long) -> Unit,
    onEditEvent: (ScheduleEvent) -> Unit,
    onCreateEventForDate: (Long) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("calendar_list_view"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (model.sections.isEmpty()) {
            item(key = "list_empty") {
                val selHoliday = model.selectedDayHolidayLabel
                if (!selHoliday.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .background(colors.mapContainer, RectangleShape)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = selHoliday,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.mapAccent
                            )
                        }
                    }
                }
                EmptyStateCard(
                    icon = Icons.Filled.CalendarMonth,
                    accentColor = colors.calendarAccent,
                    title = "この期間の予定はありません",
                    subtitle = "右下の＋ボタンから予定を追加するか、左右スワイプで期間を移動できます。"
                )
            }
        } else {
            model.sections.forEach { section ->
                item(
                    key = "list_hdr_${section.dayStartMillis}",
                    contentType = "list_day_header"
                ) {
                    val hasHoliday = !section.holidayLabel.isNullOrBlank()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 2.dp)
                            .clickable { onSelectDate(section.dayStartMillis) },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = section.dayHeaderLabel,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    hasHoliday -> colors.mapAccent
                                    section.isToday -> colors.calendarAccent
                                    section.isSelected -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onBackground
                                },
                                maxLines = 1
                            )
                            if (section.isToday) {
                                Box(
                                    modifier = Modifier
                                        .background(colors.calendarAccent, RectangleShape)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "今日",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onCalendarAccent
                                    )
                                }
                            }
                            if (hasHoliday) {
                                Text(
                                    text = section.holidayLabel!!,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.mapAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val workingLoc = section.workingLocationLabel
                            if (!workingLoc.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .testTag("list_working_location_${section.dayStartMillis}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LocationOn,
                                        contentDescription = "勤務場所",
                                        tint = colors.mapAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = workingLoc,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.mapAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onCreateEventForDate(section.dayStartMillis) }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+ 追加",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.calendarAccent
                            )
                        }
                    }
                }

                items(
                    items = section.events,
                    key = { it.stableKey },
                    contentType = { "event_card" }
                ) { card ->
                    CalendarEventCard(
                        item = card,
                        palette = palette,
                        onEditEvent = onEditEvent,
                        onLinkedItemClick = onLinkedItemClick
                    )
                }
            }
        }
    }
}

/**
 * 2. DAY VIEW: single-Canvas 24-hour tonal bands + viewport-culled gutter labels & event blocks.
 * Zero BoxWithConstraints subcomposition, zero eager per-hour Row nodes.
 */
@Composable
fun CalendarDayTimelineView(
    model: CalendarDayDisplayModel,
    palette: ResolvedCalendarPalette,
    onEditEvent: (ScheduleEvent) -> Unit,
    onCreateEventAtMillis: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val hourHeight: Dp = 56.dp
    val timeGutterWidth: Dp = 46.dp
    val totalHeight: Dp = hourHeight * 24
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val hourHeightPx = remember(density) { with(density) { hourHeight.toPx() } }
    val gutterTotalPx = remember(density) { with(density) { (timeGutterWidth + 12.dp).toPx() } }
    val endPadPx = remember(density) { with(density) { 12.dp.toPx() } }

    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var containerWidthPx by remember { mutableIntStateOf(0) }

    val currentMinuteOfDay = remember(model.isToday) {
        if (!model.isToday) -1 else {
            val c = Calendar.getInstance()
            c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        }
    }

    LaunchedEffect(model.dayStartMillis) {
        val px = (hourHeightPx * model.initialScrollHour).roundToInt()
        scrollState.scrollTo(px)
    }

    val visibleMinuteRange by remember(hourHeightPx) {
        derivedStateOf {
            val scrollY = scrollState.value.toFloat()
            val vpH = if (viewportHeightPx > 0) viewportHeightPx.toFloat() else hourHeightPx * 14f
            val minStart = (((scrollY / hourHeightPx) * 60f) - 120f).toInt().coerceAtLeast(0)
            val maxEnd = ((((scrollY + vpH) / hourHeightPx) * 60f) + 120f).toInt().coerceAtMost(24 * 60)
            minStart..maxEnd
        }
    }

    val visibleHours by remember {
        derivedStateOf {
            val startHour = (visibleMinuteRange.first / 60).coerceIn(0, 23)
            val endHour = (visibleMinuteRange.last / 60).coerceIn(0, 23)
            startHour..endHour
        }
    }

    val visibleBlocks by remember(model.positionedBlocks) {
        derivedStateOf {
            val range = visibleMinuteRange
            model.positionedBlocks.filter { block ->
                block.endMinuteOfDay >= range.first && block.startMinuteOfDay <= range.last
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("calendar_day_view")
    ) {
        val dayWorkingLoc = model.workingLocationLabel
        if (!model.holidayLabel.isNullOrBlank() || !dayWorkingLoc.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("calendar_day_info_strip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (model.weekdayLabel.isNotBlank()) {
                    Text(
                        text = model.weekdayLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (!model.holidayLabel.isNullOrBlank()) colors.mapAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (!model.holidayLabel.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.testTag("calendar_day_holiday_label")
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(12.dp)
                                .background(colors.mapAccent)
                        )
                        Text(
                            text = model.holidayLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.mapAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!dayWorkingLoc.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("day_working_location")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = "勤務場所",
                            tint = colors.mapAccent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = dayWorkingLoc,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mapAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (model.allDayMetrics.isVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                    .padding(horizontal = 12.dp, vertical = CalendarDomainLogic.ALL_DAY_VERTICAL_PADDING_DP.dp)
                    .testTag("calendar_day_all_day_band"),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .width(timeGutterWidth)
                        .height(CalendarDomainLogic.ALL_DAY_CHIP_HEIGHT_DP.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "終日",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CalendarDomainLogic.ALL_DAY_LANE_GAP_DP.dp)
                ) {
                    model.allDayChips.forEach { chip ->
                        key(chip.stableKey) {
                            val accent = palette.accentFor(chip.event.colorKey, chip.calendarColorHex)
                            val onAccent = palette.onAccentFor(chip.event.colorKey, chip.calendarColorHex)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(CalendarDomainLogic.ALL_DAY_CHIP_HEIGHT_DP.dp)
                                    .background(accent, RectangleShape)
                                    .clickable { onEditEvent(chip.event) }
                                    .padding(horizontal = 8.dp)
                                    .testTag("day_all_day_${chip.event.id}"),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = chip.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = onAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (model.allDayOverflowCount > 0) {
                        Box(
                            modifier = Modifier.height(CalendarDomainLogic.ALL_DAY_OVERFLOW_HEIGHT_DP.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = "+${model.allDayOverflowCount}件",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.calendarAccent
                            )
                        }
                    }
                }
            }
        }

        // Scrollable 24-hour borderless timeline with single Canvas + viewport-culled event blocks
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { sz ->
                    viewportHeightPx = sz.height
                    containerWidthPx = sz.width
                }
                .verticalScroll(scrollState)
                .padding(bottom = 96.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(totalHeight)
                    .pointerInput(model.dayStartMillis, hourHeightPx) {
                        detectTapGestures { offset ->
                            val hour = (offset.y / hourHeightPx).toInt().coerceIn(0, 23)
                            onCreateEventAtMillis(model.dayStartMillis + hour * 3_600_000L)
                        }
                    }
            ) {
                // Single Canvas pass for all 24 alternating tonal bands + current-time indicator bar
                val evenBand = colors.timelineEvenBand
                val oddBand = colors.timelineOddBand
                val nowColor = colors.mapAccent
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val rowH = size.height / 24f
                    for (hour in 0 until 24) {
                        drawRect(
                            color = if (hour % 2 == 0) evenBand else oddBand,
                            topLeft = Offset(0f, hour * rowH),
                            size = Size(size.width, rowH)
                        )
                    }
                    if (currentMinuteOfDay >= 0) {
                        val y = (currentMinuteOfDay / 60f) * rowH
                        val markerSize = 6.dp.toPx()
                        val lineHeight = 2.dp.toPx()
                        drawRect(
                            color = nowColor,
                            topLeft = Offset(gutterTotalPx, y - markerSize / 2f),
                            size = Size(markerSize, markerSize)
                        )
                        drawRect(
                            color = nowColor,
                            topLeft = Offset(gutterTotalPx + markerSize, y - lineHeight / 2f),
                            size = Size((size.width - gutterTotalPx - endPadPx - markerSize).coerceAtLeast(0f), lineHeight)
                        )
                    }
                }

                // Viewport-culled hour labels in gutter
                val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                for (hour in visibleHours) {
                    Text(
                        text = HOUR_LABELS[hour],
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        modifier = Modifier
                            .offset { IntOffset(x = 0, y = (hour * hourHeightPx).roundToInt()) }
                            .width(timeGutterWidth + 12.dp)
                            .padding(start = 12.dp, top = 4.dp)
                    )
                }

                // Viewport-culled timed event blocks (zero BoxWithConstraints)
                val trackWidthPx = (containerWidthPx - gutterTotalPx - endPadPx).coerceAtLeast(1f)
                if (containerWidthPx > 0) {
                    visibleBlocks.forEach { block ->
                        key(block.stableKey) {
                            val topPx = ((block.startMinuteOfDay / 60f) * hourHeightPx).roundToInt()
                            val durationMin = (block.endMinuteOfDay - block.startMinuteOfDay).coerceAtLeast(20)
                            val blockHeightDp = (hourHeight * (durationMin / 60f)).coerceAtLeast(24.dp)
                            val colWidthPx = trackWidthPx / block.columnCount.coerceAtLeast(1)
                            val leftPx = (gutterTotalPx + colWidthPx * block.columnIndex).roundToInt()
                            val blockWidthDp = with(density) { (colWidthPx - 2.dp.toPx()).toDp() }.coerceAtLeast(36.dp)
                            val accent = palette.accentFor(block.event.colorKey, block.calendarColorHex)
                            val container = palette.containerFor(block.event.colorKey, block.calendarColorHex)

                            Row(
                                modifier = Modifier
                                    .offset { IntOffset(x = leftPx, y = topPx) }
                                    .width(blockWidthDp)
                                    .height(blockHeightDp - 1.dp)
                                    .background(container, RectangleShape)
                                    .clickable { onEditEvent(block.event) }
                                    .testTag("day_event_${block.event.id}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(accent)
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = block.event.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = if (blockHeightDp >= 48.dp) 2 else 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (blockHeightDp >= 38.dp && block.timeRangeLabel.isNotEmpty()) {
                                        Text(
                                            text = block.timeRangeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = accent,
                                            maxLines = 1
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

/**
 * 3. WEEK VIEW:
 * - Zero borders, zero circles, zero nested BoxWithConstraints, zero 168 eager empty-slot clickables.
 * - Single Canvas draws all 24 hourly bands + selected day column highlight.
 * - Single pointerInput tap detector resolves `(dayIdx, hour)` in O(1).
 * - Viewport culling composes ONLY visible gutter labels and visible event blocks.
 */
@Composable
fun CalendarWeekTimelineView(
    model: CalendarWeekDisplayModel,
    palette: ResolvedCalendarPalette,
    onSelectDate: (Long) -> Unit,
    onEditEvent: (ScheduleEvent) -> Unit,
    onCreateEventAtMillis: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val hourHeight: Dp = 46.dp
    val timeGutterWidth: Dp = 36.dp
    val totalHeight: Dp = hourHeight * 24
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val hourHeightPx = remember(density) { with(density) { hourHeight.toPx() } }
    val gridStartPx = remember(density) { with(density) { (timeGutterWidth + 6.dp).toPx() } }
    val gridEndPx = remember(density) { with(density) { 6.dp.toPx() } }
    val colInsetPx = remember(density) { with(density) { 1.dp.toPx() } }

    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var containerWidthPx by remember { mutableIntStateOf(0) }

    val selectedColumnIdx = remember(model.headers) {
        model.headers.indexOfFirst { it.isSelected }
    }

    LaunchedEffect(model.weekStartMillis) {
        val px = (hourHeightPx * model.initialScrollHour).roundToInt()
        scrollState.scrollTo(px)
    }

    val visibleMinuteRange by remember(hourHeightPx) {
        derivedStateOf {
            val scrollY = scrollState.value.toFloat()
            val vpH = if (viewportHeightPx > 0) viewportHeightPx.toFloat() else hourHeightPx * 15f
            val minStart = (((scrollY / hourHeightPx) * 60f) - 120f).toInt().coerceAtLeast(0)
            val maxEnd = ((((scrollY + vpH) / hourHeightPx) * 60f) + 120f).toInt().coerceAtMost(24 * 60)
            minStart..maxEnd
        }
    }

    val visibleHours by remember {
        derivedStateOf {
            val startHour = (visibleMinuteRange.first / 60).coerceIn(0, 23)
            val endHour = (visibleMinuteRange.last / 60).coerceIn(0, 23)
            startHour..endHour
        }
    }

    val visibleWeekBlocks by remember(model.timedBlocksByDay) {
        derivedStateOf {
            val range = visibleMinuteRange
            val out = ArrayList<Pair<Int, PositionedEventBlockDisplayModel>>()
            model.timedBlocksByDay.forEachIndexed { dayIdx, dayBlocks ->
                for (block in dayBlocks) {
                    if (block.endMinuteOfDay >= range.first && block.startMinuteOfDay <= range.last) {
                        out += dayIdx to block
                    }
                }
            }
            out
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("calendar_week_view")
    ) {
        // Optional per-day working location strip ABOVE the weekday headers (0dp when no working locations exist)
        if (model.hasAnyWorkingLocationInWeek) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = timeGutterWidth + 6.dp, end = 6.dp, top = 4.dp)
                    .testTag("week_working_locations_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (idx in 0 until 7) {
                    val label = model.workingLocationByDay.getOrNull(idx)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!label.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = "勤務場所",
                                    tint = colors.mapAccent,
                                    modifier = Modifier.size(9.dp)
                                )
                                Text(
                                    text = label,
                                    fontSize = 8.sp,
                                    lineHeight = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.mapAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 7-day borderless typographic header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = timeGutterWidth + 6.dp, end = 6.dp, top = 4.dp, bottom = 6.dp)
        ) {
            model.headers.forEachIndexed { idx, hdr ->
                val isHoliday = !hdr.holidayTitle.isNullOrBlank()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(
                            if (hdr.isSelected && !hdr.isToday) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                            else Color.Transparent,
                            RectangleShape
                        )
                        .clickable { onSelectDate(hdr.dayMillis) }
                        .padding(vertical = 4.dp)
                        .testTag("week_header_day_$idx"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = hdr.weekdayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isHoliday || hdr.dayOfWeek == Calendar.SUNDAY -> colors.mapAccent
                            hdr.dayOfWeek == Calendar.SATURDAY -> colors.calendarAccent
                            hdr.isToday -> colors.calendarAccent
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Text(
                        text = hdr.dayOfMonthLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (hdr.isToday || hdr.isSelected || isHoliday) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            isHoliday -> colors.mapAccent
                            hdr.isToday -> colors.calendarAccent
                            hdr.isSelected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    if (isHoliday) {
                        Text(
                            text = hdr.holidayTitle!!,
                            fontSize = 8.sp,
                            lineHeight = 9.sp,
                            color = colors.mapAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(2.dp)
                                .background(if (hdr.isToday) colors.calendarAccent else Color.Transparent)
                        )
                    }
                }
            }
        }

        // Compact collapsible All-Day band with connected horizontal spans across columns
        if (model.allDayMetrics.isVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                    .padding(
                        start = 6.dp,
                        end = 6.dp,
                        top = CalendarDomainLogic.ALL_DAY_VERTICAL_PADDING_DP.dp,
                        bottom = CalendarDomainLogic.ALL_DAY_VERTICAL_PADDING_DP.dp
                    )
                    .testTag("calendar_week_all_day_band"),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .width(timeGutterWidth)
                        .height(CalendarDomainLogic.ALL_DAY_CHIP_HEIGHT_DP.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "終日",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(CalendarDomainLogic.ALL_DAY_LANE_GAP_DP.dp)
                ) {
                    HorizontalSpanLanesLayout(
                        bars = model.allDaySpanBars,
                        palette = palette,
                        totalColumns = 7,
                        laneCount = model.allDayMetrics.laneCount,
                        laneHeight = CalendarDomainLogic.ALL_DAY_CHIP_HEIGHT_DP.dp,
                        laneGap = CalendarDomainLogic.ALL_DAY_LANE_GAP_DP.dp,
                        colGap = 0.dp,
                        barInset = 1.dp,
                        textSizeSp = 10f,
                        onBarClick = onEditEvent,
                        testTagPrefix = "week_all_day"
                    )
                    if (model.allDayMetrics.hasOverflow) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            model.weekDays.forEachIndexed { idx, dayMs ->
                                val overflow = model.allDayOverflowByDay.getOrElse(idx) { 0 }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(CalendarDomainLogic.ALL_DAY_OVERFLOW_HEIGHT_DP.dp)
                                        .then(
                                            if (overflow > 0) Modifier.clickable { onSelectDate(dayMs) }
                                            else Modifier
                                        )
                                        .padding(horizontal = 2.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (overflow > 0) {
                                        Text(
                                            text = "+$overflow",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.calendarAccent,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Scrollable 7-column borderless timeline: single Canvas + single tap detector + viewport-culled blocks
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { sz ->
                    viewportHeightPx = sz.height
                    containerWidthPx = sz.width
                }
                .verticalScroll(scrollState)
                .padding(bottom = 96.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(totalHeight)
                    .pointerInput(model.weekStartMillis, containerWidthPx, hourHeightPx) {
                        detectTapGestures { offset ->
                            if (offset.x < gridStartPx || containerWidthPx <= 0) return@detectTapGestures
                            val gridWidth = (containerWidthPx - gridStartPx - gridEndPx).coerceAtLeast(1f)
                            val colWidth = gridWidth / 7f
                            val dayIdx = ((offset.x - gridStartPx) / colWidth).toInt().coerceIn(0, 6)
                            val hour = (offset.y / hourHeightPx).toInt().coerceIn(0, 23)
                            val dayMs = model.weekDays.getOrNull(dayIdx) ?: return@detectTapGestures
                            onSelectDate(dayMs)
                            onCreateEventAtMillis(dayMs + hour * 3_600_000L)
                        }
                    }
            ) {
                // Single Canvas pass for all 24 hourly bands + selected column tint
                val evenBand = colors.timelineEvenBand
                val oddBand = colors.timelineOddBand
                val selectedColColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.16f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val rowH = size.height / 24f
                    for (hour in 0 until 24) {
                        drawRect(
                            color = if (hour % 2 == 0) evenBand else oddBand,
                            topLeft = Offset(0f, hour * rowH),
                            size = Size(size.width, rowH)
                        )
                    }
                    if (selectedColumnIdx in 0..6) {
                        val gridWidth = (size.width - gridStartPx - gridEndPx).coerceAtLeast(0f)
                        val colW = gridWidth / 7f
                        drawRect(
                            color = selectedColColor,
                            topLeft = Offset(gridStartPx + colW * selectedColumnIdx, 0f),
                            size = Size(colW, size.height)
                        )
                    }
                }

                // Viewport-culled hour labels
                val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                for (hour in visibleHours) {
                    Text(
                        text = HOUR_LABELS[hour],
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor,
                        modifier = Modifier
                            .offset { IntOffset(x = 0, y = (hour * hourHeightPx).roundToInt()) }
                            .width(timeGutterWidth + 6.dp)
                            .padding(start = 6.dp, top = 3.dp)
                    )
                }

                // Viewport-culled event blocks across all 7 columns (flat overlay, zero nested BoxWithConstraints)
                if (containerWidthPx > 0) {
                    val gridWidthPx = (containerWidthPx - gridStartPx - gridEndPx).coerceAtLeast(1f)
                    val colTotalWidthPx = gridWidthPx / 7f
                    val innerColWidthPx = (colTotalWidthPx - colInsetPx * 2f).coerceAtLeast(14f)
                    visibleWeekBlocks.forEach { (dayIdx, block) ->
                        key(block.stableKey) {
                            val topPx = ((block.startMinuteOfDay / 60f) * hourHeightPx).roundToInt()
                            val durationMin = (block.endMinuteOfDay - block.startMinuteOfDay).coerceAtLeast(25)
                            val blockHeightDp = (hourHeight * (durationMin / 60f)).coerceAtLeast(18.dp)
                            val slotWidthPx = innerColWidthPx / block.columnCount.coerceAtLeast(1)
                            val leftPx = (gridStartPx + dayIdx * colTotalWidthPx + colInsetPx + slotWidthPx * block.columnIndex).roundToInt()
                            val blockWidthDp = with(density) { (slotWidthPx - 1.dp.toPx()).toDp() }.coerceAtLeast(14.dp)
                            val accent = palette.accentFor(block.event.colorKey, block.calendarColorHex)
                            val container = palette.containerFor(block.event.colorKey, block.calendarColorHex)

                            Row(
                                modifier = Modifier
                                    .offset { IntOffset(x = leftPx, y = topPx) }
                                    .width(blockWidthDp)
                                    .height(blockHeightDp - 1.dp)
                                    .background(container, RectangleShape)
                                    .clickable { onEditEvent(block.event) }
                                    .testTag("week_event_${block.event.id}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(accent)
                                )
                                Text(
                                    text = block.event.title,
                                    fontSize = 9.sp,
                                    lineHeight = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = if (blockHeightDp >= 32.dp) 3 else 1,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 4. MONTH VIEW:
 * - Zero rectangular frames, zero grid borders, zero Calendar.getInstance() during composition.
 * - Each week row is emitted as an individual keyed LazyColumn item for smooth lazy rendering.
 */
@Composable
fun CalendarMonthGridView(
    model: CalendarMonthDisplayModel,
    selectedDateMillis: Long,
    palette: ResolvedCalendarPalette,
    onSelectDate: (Long) -> Unit,
    onOpenDayView: (Long) -> Unit,
    onEditEvent: (ScheduleEvent) -> Unit,
    onCreateEventForDate: (Long) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("calendar_month_view"),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "month_weekdays", contentType = "month_weekdays") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp)
            ) {
                model.weekdayLabels.forEachIndexed { idx, label ->
                    val colDow = model.weekdayDows[idx]
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = when (colDow) {
                            Calendar.SUNDAY -> colors.mapAccent
                            Calendar.SATURDAY -> colors.calendarAccent
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        items(
            items = model.rows,
            key = { it.rowKey },
            contentType = { "month_row" }
        ) { row ->
            MonthWeekRow(
                row = row,
                palette = palette,
                onSelectDate = onSelectDate,
                onEditEvent = onEditEvent
            )
        }

        item(key = "month_selected_header", contentType = "month_selected_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.selectedDateTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (!model.selectedDayHolidayLabel.isNullOrBlank()) {
                        Text(
                            text = model.selectedDayHolidayLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.mapAccent
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = { onOpenDayView(selectedDateMillis) },
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.testTag("calendar_month_open_day_view")
                    ) {
                        Text(
                            text = "1日表示",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                    Surface(
                        onClick = { onCreateEventForDate(selectedDateMillis) },
                        shape = RectangleShape,
                        color = colors.calendarAccent,
                        modifier = Modifier.testTag("calendar_add_event_day")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "この日に予定追加",
                                tint = colors.onCalendarAccent,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "追加",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.onCalendarAccent
                            )
                        }
                    }
                }
            }
        }

        if (model.selectedDayEvents.isEmpty()) {
            item(key = "month_selected_empty", contentType = "empty_state") {
                EmptyStateCard(
                    icon = Icons.Filled.CalendarMonth,
                    accentColor = colors.calendarAccent,
                    title = "この日の予定はありません",
                    subtitle = "「追加」から作成し、場所やメモ・タスクを紐づけられます。"
                )
            }
        } else {
            items(
                items = model.selectedDayEvents,
                key = { it.stableKey },
                contentType = { "event_card" }
            ) { card ->
                CalendarEventCard(
                    item = card,
                    palette = palette,
                    onEditEvent = onEditEvent,
                    onLinkedItemClick = onLinkedItemClick
                )
            }
        }
    }
}

@Composable
private fun HorizontalSpanLanesLayout(
    bars: List<AllDaySpanBarDisplayModel>,
    palette: ResolvedCalendarPalette,
    totalColumns: Int,
    laneCount: Int,
    laneHeight: Dp,
    laneGap: Dp,
    colGap: Dp,
    barInset: Dp,
    textSizeSp: Float,
    onBarClick: (ScheduleEvent) -> Unit,
    testTagPrefix: String
) {
    if (laneCount <= 0 || bars.isEmpty()) return
    val density = LocalDensity.current
    val laneHeightPx = remember(density, laneHeight) { with(density) { laneHeight.roundToPx() } }
    val laneGapPx = remember(density, laneGap) { with(density) { laneGap.roundToPx() } }
    val colGapPx = remember(density, colGap) { with(density) { colGap.toPx() } }
    val insetPx = remember(density, barInset) { with(density) { barInset.toPx() } }
    val totalHeightPx = laneCount * laneHeightPx + (laneCount - 1).coerceAtLeast(0) * laneGapPx

    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            bars.forEach { bar ->
                key(bar.stableKey) {
                    val accent = palette.accentFor(bar.event.colorKey, bar.calendarColorHex)
                    val onAccent = palette.onAccentFor(bar.event.colorKey, bar.calendarColorHex)
                    val displayTitle = buildString {
                        if (bar.continuesBefore) append("‹ ")
                        append(bar.title)
                        if (bar.continuesAfter) append(" ›")
                    }
                    Row(
                        modifier = Modifier
                            .background(accent, RectangleShape)
                            .clickable { onBarClick(bar.event) }
                            .testTag("${testTagPrefix}_${bar.event.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!bar.continuesBefore) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .background(onAccent.copy(alpha = 0.45f))
                            )
                        }
                        Text(
                            text = displayTitle,
                            fontSize = textSizeSp.sp,
                            lineHeight = (textSizeSp + 2f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = onAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 3.dp)
                        )
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val maxW = constraints.maxWidth.coerceAtLeast(1)
        val colWidthPx = (maxW - colGapPx * (totalColumns - 1)) / totalColumns.toFloat()
        val placeables = measurables.mapIndexed { idx, measurable ->
            val bar = bars[idx]
            val barW = (bar.spanCols * colWidthPx + (bar.spanCols - 1) * colGapPx - insetPx * 2f)
                .roundToInt()
                .coerceAtLeast(1)
            measurable.measure(Constraints.fixed(barW, laneHeightPx))
        }
        layout(maxW, totalHeightPx) {
            placeables.forEachIndexed { idx, placeable ->
                val bar = bars[idx]
                val x = (bar.startCol * (colWidthPx + colGapPx) + insetPx).roundToInt()
                val y = bar.laneIndex * (laneHeightPx + laneGapPx)
                placeable.placeRelative(x, y)
            }
        }
    }
}

@Composable
private fun MonthWeekRow(
    row: MonthRowDisplayModel,
    palette: ResolvedCalendarPalette,
    onSelectDate: (Long) -> Unit,
    onEditEvent: (ScheduleEvent) -> Unit
) {
    val colors = LocalLinkPlanColors.current
    val selectedBgColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val selectedCols = remember(row.cells) {
        row.cells.mapIndexedNotNull { idx, cell -> if (cell?.isSelected == true) idx else null }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                if (selectedCols.isNotEmpty()) {
                    val colGapPx = 2.dp.toPx()
                    val colW = (size.width - colGapPx * 6f) / 7f
                    selectedCols.forEach { col ->
                        drawRect(
                            color = selectedBgColor,
                            topLeft = Offset(col * (colW + colGapPx), 0f),
                            size = Size(colW, size.height)
                        )
                    }
                }
            }
    ) {
        // Layer 1: Date numbers + inline working location beside date + optional holiday/today marker
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            row.cells.forEach { cell ->
                if (cell == null) {
                    Spacer(modifier = Modifier.weight(1f))
                } else {
                    val isHoliday = !cell.holidayTitle.isNullOrBlank()
                    val workingLoc = cell.workingLocationLabel
                    val hasWorkingLoc = !workingLoc.isNullOrBlank()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectDate(cell.dayMillis) }
                            .padding(horizontal = 2.dp, vertical = 2.dp)
                            .testTag("calendar_day_${cell.cellKey.removePrefix("m_")}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = if (hasWorkingLoc) Arrangement.spacedBy(2.dp) else Arrangement.Center
                        ) {
                            Text(
                                text = cell.dayOfMonth.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (cell.isToday || cell.isSelected || isHoliday) FontWeight.Bold else FontWeight.Normal,
                                color = when {
                                    isHoliday -> colors.mapAccent
                                    cell.isToday -> colors.calendarAccent
                                    cell.isSelected -> MaterialTheme.colorScheme.primary
                                    cell.dayOfWeek == Calendar.SUNDAY -> colors.mapAccent
                                    cell.dayOfWeek == Calendar.SATURDAY -> colors.calendarAccent
                                    else -> MaterialTheme.colorScheme.onBackground
                                },
                                maxLines = 1
                            )
                            if (!workingLoc.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("month_working_location_${cell.dayOfMonth}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LocationOn,
                                        contentDescription = "勤務場所",
                                        tint = colors.mapAccent,
                                        modifier = Modifier.size(8.dp)
                                    )
                                    Text(
                                        text = workingLoc,
                                        fontSize = 7.sp,
                                        lineHeight = 9.sp,
                                        color = colors.mapAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (isHoliday) {
                            Text(
                                text = cell.holidayTitle!!,
                                fontSize = 7.sp,
                                lineHeight = 9.sp,
                                color = colors.mapAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else if (cell.isToday) {
                            Box(
                                modifier = Modifier
                                    .width(12.dp)
                                    .height(2.dp)
                                    .background(colors.calendarAccent)
                            )
                        }
                    }
                }
            }
        }

        // Layer 2: Connected horizontal all-day span bars shared across columns (0dp when none in week)
        if (row.allDayLaneCount > 0 && row.allDaySpanBars.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 1.dp)
            ) {
                Row(
                    modifier = Modifier.matchParentSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    row.cells.forEach { cell ->
                        if (cell == null) {
                            Spacer(modifier = Modifier.weight(1f).fillMaxHeight())
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { onSelectDate(cell.dayMillis) }
                            )
                        }
                    }
                }
                HorizontalSpanLanesLayout(
                    bars = row.allDaySpanBars,
                    palette = palette,
                    totalColumns = 7,
                    laneCount = row.allDayLaneCount,
                    laneHeight = 14.dp,
                    laneGap = 2.dp,
                    colGap = 2.dp,
                    barInset = 0.dp,
                    textSizeSp = 8f,
                    onBarClick = onEditEvent,
                    testTagPrefix = "month_all_day"
                )
            }
        }

        // Layer 3: Per-day timed events & overflow indicators
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            row.cells.forEach { cell ->
                if (cell == null) {
                    Spacer(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = if (row.allDayLaneCount == 0) 34.dp else 18.dp)
                            .clickable { onSelectDate(cell.dayMillis) }
                            .padding(horizontal = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        cell.visibleChips.forEach { chip ->
                            key(chip.stableKey) {
                                val accent = palette.accentFor(chip.event.colorKey, chip.calendarColorHex)
                                val container = palette.containerFor(chip.event.colorKey, chip.calendarColorHex)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(12.dp)
                                        .background(container, RectangleShape)
                                        .clickable { onEditEvent(chip.event) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .background(accent)
                                    )
                                    Text(
                                        text = chip.title,
                                        fontSize = 8.sp,
                                        lineHeight = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                        }
                        if (cell.overflowCount > 0) {
                            Text(
                                text = "+${cell.overflowCount}",
                                fontSize = 8.sp,
                                lineHeight = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.calendarAccent,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
