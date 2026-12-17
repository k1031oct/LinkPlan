package com.example.model

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class EventCardDisplayModel(
    val stableKey: String,
    val event: ScheduleEvent,
    val timeLabel: String,
    val homeDateTimeLabel: String,
    val isMultiDay: Boolean,
    val calendarColorHex: String?,
    val linkedItems: List<LinkedItemSummary>
)

@Immutable
data class CalendarListDayDisplayModel(
    val dayStartMillis: Long,
    val dayHeaderLabel: String,
    val holidayLabel: String?,
    val isToday: Boolean,
    val isSelected: Boolean,
    val workingLocationLabel: String? = null,
    val events: List<EventCardDisplayModel>
)

@Immutable
data class CalendarListDisplayModel(
    val selectedDayHolidayLabel: String?,
    val sections: List<CalendarListDayDisplayModel>
)

@Immutable
data class AllDayChipDisplayModel(
    val stableKey: String,
    val event: ScheduleEvent,
    val title: String,
    val calendarColorHex: String?
)

@Immutable
data class AllDaySpanBarDisplayModel(
    val stableKey: String,
    val event: ScheduleEvent,
    val title: String,
    val calendarColorHex: String?,
    val startCol: Int,
    val endCol: Int,
    val laneIndex: Int,
    val continuesBefore: Boolean,
    val continuesAfter: Boolean
) {
    val spanCols: Int get() = (endCol - startCol + 1).coerceAtLeast(1)
}

@Immutable
data class PositionedEventBlockDisplayModel(
    val stableKey: String,
    val event: ScheduleEvent,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val columnIndex: Int,
    val columnCount: Int,
    val timeRangeLabel: String,
    val calendarColorHex: String?
)

@Immutable
data class CalendarDayDisplayModel(
    val dayStartMillis: Long,
    val weekdayLabel: String = "",
    val holidayLabel: String?,
    val isToday: Boolean,
    val workingLocationLabel: String? = null,
    val allDayChips: List<AllDayChipDisplayModel>,
    val allDayOverflowCount: Int,
    val allDayMetrics: AllDayBandMetrics,
    val positionedBlocks: List<PositionedEventBlockDisplayModel>,
    val initialScrollHour: Int
)

@Immutable
data class WeekDayHeaderDisplayModel(
    val dayMillis: Long,
    val dayOfMonthLabel: String,
    val weekdayLabel: String,
    val dayOfWeek: Int,
    val isToday: Boolean,
    val isSelected: Boolean,
    val holidayTitle: String?
)

@Immutable
data class CalendarWeekDisplayModel(
    val weekStartMillis: Long,
    val weekDays: List<Long>,
    val headers: List<WeekDayHeaderDisplayModel>,
    val workingLocationByDay: List<String?> = List(7) { null },
    val hasAnyWorkingLocationInWeek: Boolean = false,
    val allDaySpanBars: List<AllDaySpanBarDisplayModel> = emptyList(),
    val allDayChipsByDay: List<List<AllDayChipDisplayModel>>,
    val allDayOverflowByDay: List<Int>,
    val allDayMetrics: AllDayBandMetrics,
    val timedBlocksByDay: List<List<PositionedEventBlockDisplayModel>>,
    val initialScrollHour: Int
)

@Immutable
data class MonthCellDisplayModel(
    val cellKey: String,
    val dayOfMonth: Int,
    val dayMillis: Long,
    val dayOfWeek: Int,
    val isToday: Boolean,
    val isSelected: Boolean,
    val holidayTitle: String?,
    val workingLocationLabel: String? = null,
    val visibleChips: List<AllDayChipDisplayModel>,
    val overflowCount: Int
)

@Immutable
data class MonthRowDisplayModel(
    val rowKey: String,
    val cells: List<MonthCellDisplayModel?>,
    val allDaySpanBars: List<AllDaySpanBarDisplayModel> = emptyList(),
    val allDayLaneCount: Int = 0
)

@Immutable
data class CalendarMonthDisplayModel(
    val year: Int,
    val monthZeroBased: Int,
    val weekdayLabels: List<String>,
    val weekdayDows: List<Int>,
    val rows: List<MonthRowDisplayModel>,
    val selectedDateTitle: String,
    val selectedDayHolidayLabel: String?,
    val selectedDayEvents: List<EventCardDisplayModel>
)

@Immutable
data class CalendarViewRenderState(
    val viewMode: CalendarViewMode = CalendarViewMode.MONTH,
    val selectedDateMillis: Long = 0L,
    val periodTitle: String = "",
    val listModel: CalendarListDisplayModel? = null,
    val dayModel: CalendarDayDisplayModel? = null,
    val weekModel: CalendarWeekDisplayModel? = null,
    val monthModel: CalendarMonthDisplayModel? = null
)

@Immutable
data class HomeScheduleDisplayModel(
    val isShowingToday: Boolean = false,
    val sectionTitle: String = "直近のスケジュール",
    val visibleEventCount: Int = 0,
    val items: List<EventCardDisplayModel> = emptyList()
)

@Immutable
data class HomeTaskDisplayModel(
    val stableKey: String,
    val task: TaskItem,
    val dueLabel: String?,
    val isOverdue: Boolean,
    val priorityLabel: String?,
    val subtaskProgressLabel: String?,
    val isRecurring: Boolean
)

@Immutable
data class HomeNoteDisplayModel(
    val stableKey: String,
    val note: NoteItem,
    val previewText: String,
    val formatLabel: String,
    val dateLabel: String
)

@Immutable
data class BottomNavSummaryDisplayModel(
    val calendarSummaryText: String = "今日予定なし",
    val tasksSummaryText: String = "超過0・今日0",
    val notesSummaryText: String = "7日更新 0件",
    val mapSummaryText: String = "今日の場所 0件",
    val calendarCount: Int = 0,
    val incompleteTaskCount: Int = 0,
    val notesCount: Int = 0,
    val placesCount: Int = 0
)

@Immutable
data class HomeHubDisplayModel(
    val topStrip: HomeTopStripModel = HomeTopStripModel(),
    val timelineDays: List<HomeTimelineDayGroup> = emptyList(),
    val overflow: HomeOverflowSection = HomeOverflowSection(),
    val schedule: HomeScheduleDisplayModel = HomeScheduleDisplayModel(),
    val tasks: List<HomeTaskDisplayModel> = emptyList(),
    val notes: List<HomeNoteDisplayModel> = emptyList(),
    val bottomSummary: BottomNavSummaryDisplayModel = BottomNavSummaryDisplayModel()
)

/**
 * Single canonical, already-filtered and deduplicated event dataset plus O(1) lookup index
 * for event/task linked items. Built ONCE per upstream data change on a background dispatcher.
 */
data class CanonicalCalendarDataset(
    val sourceHash: Int,
    val visibleDedupedEvents: List<ScheduleEvent>,
    val workingLocationEvents: List<ScheduleEvent> = emptyList(),
    val linkedItemsByEventId: Map<String, List<LinkedItemSummary>>,
    val linkedItemsByTaskId: Map<String, List<LinkedItemSummary>> = emptyMap(),
    val attachedNoteIds: Set<String> = emptySet(),
    val placesById: Map<String, SavedPlace> = emptyMap(),
    val tasks: List<TaskItem> = emptyList(),
    val notes: List<NoteItem> = emptyList(),
    val placesCount: Int = 0
)

data class CalendarDisplayCacheStats(
    val canonicalBuildCount: Int,
    val rangeComputeCount: Int,
    val rangeCacheHitCount: Int
)

/**
 * Bounded per-range cache that turns raw workspace events + links into @Immutable display models
 * for LIST / DAY / WEEK / MONTH and HOME without redundant deduplication, repeated Calendar
 * allocations, or main-thread DateFormat formatting during vertical scrolling.
 */
class CalendarDisplayCache(
    private val maxRangeEntriesPerView: Int = 16,
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() }
) {
    private val canonicalBuilds = AtomicInteger(0)
    private val rangeComputes = AtomicInteger(0)
    private val rangeHits = AtomicInteger(0)

    private var cachedDatasetKey: Any? = null
    private var cachedDataset: CanonicalCalendarDataset? = null

    private val listCache = LinkedHashMap<String, CalendarListDisplayModel>(20, 0.75f, true)
    private val dayCache = LinkedHashMap<String, CalendarDayDisplayModel>(20, 0.75f, true)
    private val weekCache = LinkedHashMap<String, CalendarWeekDisplayModel>(20, 0.75f, true)
    private val monthCache = LinkedHashMap<String, CalendarMonthDisplayModel>(20, 0.75f, true)
    private val homeCache = LinkedHashMap<String, HomeScheduleDisplayModel>(8, 0.75f, true)
    private val homeHubCache = LinkedHashMap<String, HomeHubDisplayModel>(8, 0.75f, true)

    fun stats(): CalendarDisplayCacheStats = CalendarDisplayCacheStats(
        canonicalBuildCount = canonicalBuilds.get(),
        rangeComputeCount = rangeComputes.get(),
        rangeCacheHitCount = rangeHits.get()
    )

    @Synchronized
    fun clearAll() {
        cachedDatasetKey = null
        cachedDataset = null
        listCache.clear()
        dayCache.clear()
        weekCache.clear()
        monthCache.clear()
        homeCache.clear()
        homeHubCache.clear()
    }

    @Synchronized
    fun getOrBuildCanonicalDataset(
        rawEvents: List<ScheduleEvent>,
        tasks: List<TaskItem>,
        notes: List<NoteItem>,
        places: List<SavedPlace>,
        links: List<EntityLink>,
        visibleCalendarIds: Set<String>?
    ): CanonicalCalendarDataset {
        val datasetKey = DatasetKey(
            rawEvents = rawEvents,
            tasks = tasks,
            notes = notes,
            places = places,
            links = links,
            visibleCalendarIds = visibleCalendarIds
        )
        if (cachedDatasetKey == datasetKey && cachedDataset != null) {
            return cachedDataset!!
        }

        // Dataset changed -> invalidate per-range display caches and rebuild canonical dataset ONCE
        listCache.clear()
        dayCache.clear()
        weekCache.clear()
        monthCache.clear()
        homeCache.clear()
        homeHubCache.clear()

        canonicalBuilds.incrementAndGet()
        val visible = CalendarDomainLogic.filterVisibleCalendarEvents(rawEvents, visibleCalendarIds)
        val deduped = CalendarDomainLogic.deduplicateEvents(visible)
        val (workingLocations, regularEvents) = deduped.partition { it.isWorkingLocation }
        val linkIndexBundle = buildLinkedItemsIndexBundle(regularEvents, tasks, notes, places, links)
        val homeVisibleNotes = notes.filter {
            !DriveMetaCodec.isLegacyAutoSyncedDriveNote(it) && !DriveMetaCodec.isV2Folder(it)
        }

        val built = CanonicalCalendarDataset(
            sourceHash = datasetKey.hashCode(),
            visibleDedupedEvents = regularEvents,
            workingLocationEvents = workingLocations,
            linkedItemsByEventId = linkIndexBundle.byEventId,
            linkedItemsByTaskId = linkIndexBundle.byTaskId,
            attachedNoteIds = linkIndexBundle.attachedNoteIds,
            placesById = places.associateBy { it.id },
            tasks = tasks,
            notes = homeVisibleNotes,
            placesCount = places.size
        )
        cachedDatasetKey = datasetKey
        cachedDataset = built
        return built
    }

    @Synchronized
    fun buildCalendarRenderState(
        dataset: CanonicalCalendarDataset,
        viewMode: CalendarViewMode,
        selectedDateMillis: Long,
        weekStartDay: WeekStartDay,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>>,
        nowMillis: Long = System.currentTimeMillis()
    ): CalendarViewRenderState {
        val tz = timeZoneProvider()
        val todayStart = CalendarDomainLogic.startOfDayMillis(nowMillis, tz)
        val selectedDayStart = CalendarDomainLogic.startOfDayMillis(selectedDateMillis, tz)
        val periodTitle = formatPeriodTitle(selectedDateMillis, viewMode, weekStartDay, tz)
        val visualHash = 31 * (31 * dataset.sourceHash + calendarColorsById.hashCode()) + holidaysByDate.hashCode()

        return when (viewMode) {
            CalendarViewMode.LIST -> {
                val key = "L:$visualHash:$selectedDayStart:$todayStart"
                val model = listCache[key]?.also { rangeHits.incrementAndGet() }
                    ?: run {
                        rangeComputes.incrementAndGet()
                        computeListModel(dataset, selectedDayStart, todayStart, calendarColorsById, holidaysByDate, tz)
                            .also { putBounded(listCache, key, it) }
                    }
                CalendarViewRenderState(
                    viewMode = viewMode,
                    selectedDateMillis = selectedDateMillis,
                    periodTitle = periodTitle,
                    listModel = model
                )
            }
            CalendarViewMode.DAY -> {
                val key = "D:$visualHash:$selectedDayStart:$todayStart"
                val model = dayCache[key]?.also { rangeHits.incrementAndGet() }
                    ?: run {
                        rangeComputes.incrementAndGet()
                        computeDayModel(dataset, selectedDayStart, todayStart, nowMillis, calendarColorsById, holidaysByDate, tz)
                            .also { putBounded(dayCache, key, it) }
                    }
                CalendarViewRenderState(
                    viewMode = viewMode,
                    selectedDateMillis = selectedDateMillis,
                    periodTitle = periodTitle,
                    dayModel = model
                )
            }
            CalendarViewMode.WEEK -> {
                val weekDays = CalendarDomainLogic.weekDaysFor(selectedDateMillis, weekStartDay, tz)
                val key = "W:$visualHash:${weekDays.first()}:$selectedDayStart:$todayStart:${weekStartDay.wireValue}"
                val model = weekCache[key]?.also { rangeHits.incrementAndGet() }
                    ?: run {
                        rangeComputes.incrementAndGet()
                        computeWeekModel(dataset, weekDays, selectedDayStart, todayStart, weekStartDay, calendarColorsById, holidaysByDate, tz)
                            .also { putBounded(weekCache, key, it) }
                    }
                CalendarViewRenderState(
                    viewMode = viewMode,
                    selectedDateMillis = selectedDateMillis,
                    periodTitle = periodTitle,
                    weekModel = model
                )
            }
            CalendarViewMode.MONTH -> {
                val cal = Calendar.getInstance(tz).apply { timeInMillis = selectedDateMillis }
                val year = cal.get(Calendar.YEAR)
                val month = cal.get(Calendar.MONTH)
                val dayOfMonth = cal.get(Calendar.DAY_OF_MONTH)
                val key = "M:$visualHash:$year:$month:$dayOfMonth:$todayStart:${weekStartDay.wireValue}"
                val model = monthCache[key]?.also { rangeHits.incrementAndGet() }
                    ?: run {
                        rangeComputes.incrementAndGet()
                        computeMonthModel(
                            dataset = dataset,
                            year = year,
                            monthZeroBased = month,
                            selectedDayOfMonth = dayOfMonth,
                            selectedDayStart = selectedDayStart,
                            todayStart = todayStart,
                            weekStartDay = weekStartDay,
                            calendarColorsById = calendarColorsById,
                            holidaysByDate = holidaysByDate,
                            tz = tz
                        ).also { putBounded(monthCache, key, it) }
                    }
                CalendarViewRenderState(
                    viewMode = viewMode,
                    selectedDateMillis = selectedDateMillis,
                    periodTitle = periodTitle,
                    monthModel = model
                )
            }
        }
    }

    @Synchronized
    fun buildHomeHubModel(
        dataset: CanonicalCalendarDataset,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>> = emptyMap(),
        nowMillis: Long = System.currentTimeMillis(),
        anchorDateMillis: Long = nowMillis
    ): HomeHubDisplayModel {
        val tz = timeZoneProvider()
        val todayStart = CalendarDomainLogic.startOfDayMillis(nowMillis, tz)
        val anchorDayStart = CalendarDomainLogic.startOfDayMillis(anchorDateMillis, tz)
        val minuteBucket = nowMillis / 60_000L
        val key = "HH:${dataset.sourceHash}:${calendarColorsById.hashCode()}:${holidaysByDate.hashCode()}:$todayStart:$anchorDayStart:$minuteBucket"
        homeHubCache[key]?.let {
            rangeHits.incrementAndGet()
            return it
        }
        rangeComputes.incrementAndGet()

        val schedule = computeHomeScheduleModelInternal(dataset, calendarColorsById, nowMillis, todayStart, tz)
        val hub = HomeTimelineBuilder.buildHubModel(
            dataset = dataset,
            calendarColorsById = calendarColorsById,
            holidaysByDate = holidaysByDate,
            nowMillis = nowMillis,
            todayStart = todayStart,
            anchorDateMillis = anchorDayStart,
            schedule = schedule,
            tz = tz
        )
        putBounded(homeHubCache, key, hub)
        return hub
    }

    @Synchronized
    fun buildHomeScheduleModel(
        dataset: CanonicalCalendarDataset,
        calendarColorsById: Map<String, String>,
        nowMillis: Long = System.currentTimeMillis()
    ): HomeScheduleDisplayModel {
        val tz = timeZoneProvider()
        val todayStart = CalendarDomainLogic.startOfDayMillis(nowMillis, tz)
        // Quantize nowMillis to 1-minute bucket for upcoming filter caching without thrashing
        val minuteBucket = nowMillis / 60_000L
        val key = "H:${dataset.sourceHash}:${calendarColorsById.hashCode()}:$todayStart:$minuteBucket"
        homeCache[key]?.let {
            rangeHits.incrementAndGet()
            return it
        }
        rangeComputes.incrementAndGet()
        val model = computeHomeScheduleModelInternal(dataset, calendarColorsById, nowMillis, todayStart, tz)
        putBounded(homeCache, key, model)
        return model
    }

    private fun computeHomeScheduleModelInternal(
        dataset: CanonicalCalendarDataset,
        calendarColorsById: Map<String, String>,
        nowMillis: Long,
        todayStart: Long,
        tz: TimeZone
    ): HomeScheduleDisplayModel {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.JAPAN).apply { timeZone = tz }
        val dateFmt = SimpleDateFormat("M/d", Locale.JAPAN).apply { timeZone = tz }

        val todayEvents = CalendarDomainLogic.eventsForDayPreDeduped(dataset.visibleDedupedEvents, todayStart, tz)
        val isShowingToday = todayEvents.isNotEmpty()
        val chosen = if (isShowingToday) {
            todayEvents
        } else {
            dataset.visibleDedupedEvents.filter { it.endEpochMillis >= nowMillis }.take(12)
        }
        val items = chosen.map { evt ->
            buildEventCardModel(
                stableKey = "home_evt_${evt.id}",
                event = evt,
                calendarColorsById = calendarColorsById,
                linkedItems = dataset.linkedItemsByEventId[evt.id].orEmpty(),
                timeFmt = timeFmt,
                dateFmt = dateFmt,
                tz = tz
            )
        }
        return HomeScheduleDisplayModel(
            isShowingToday = isShowingToday,
            sectionTitle = if (isShowingToday) "今日のスケジュール" else "直近のスケジュール",
            visibleEventCount = dataset.visibleDedupedEvents.size,
            items = items
        )
    }

    private fun computeListModel(
        dataset: CanonicalCalendarDataset,
        selectedDayStart: Long,
        todayStart: Long,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>>,
        tz: TimeZone
    ): CalendarListDisplayModel {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.JAPAN).apply { timeZone = tz }
        val dateFmt = SimpleDateFormat("M/d", Locale.JAPAN).apply { timeZone = tz }
        val dayHeaderFmt = SimpleDateFormat("M/d (E)", Locale.JAPAN).apply { timeZone = tz }

        val sections = CalendarDomainLogic.groupedEventsForListPreDeduped(
            dedupedEvents = dataset.visibleDedupedEvents,
            anchorDateMillis = selectedDayStart,
            rangeDaysBefore = 14,
            rangeDaysAfter = 90,
            timeZone = tz
        ).map { section ->
            val dayHolidays = holidaysByDate[CalendarDomainLogic.dateKeyForMillis(section.dayStartMillis, tz)].orEmpty()
            val workingLoc = CalendarDomainLogic.resolveWorkingLocationLabelForDay(
                workingLocationEvents = dataset.workingLocationEvents,
                dayEpochMillis = section.dayStartMillis,
                timeZone = tz
            )
            CalendarListDayDisplayModel(
                dayStartMillis = section.dayStartMillis,
                dayHeaderLabel = dayHeaderFmt.format(Date(section.dayStartMillis)),
                holidayLabel = dayHolidays.takeIf { it.isNotEmpty() }?.joinToString("・") { it.title },
                isToday = section.dayStartMillis == todayStart,
                isSelected = section.dayStartMillis == selectedDayStart,
                workingLocationLabel = workingLoc,
                events = section.events.map { evt ->
                    buildEventCardModel(
                        stableKey = "list_${section.dayStartMillis}_${evt.id}",
                        event = evt,
                        calendarColorsById = calendarColorsById,
                        linkedItems = dataset.linkedItemsByEventId[evt.id].orEmpty(),
                        timeFmt = timeFmt,
                        dateFmt = dateFmt,
                        tz = tz
                    )
                }
            )
        }
        val selectedHoliday = holidaysByDate[CalendarDomainLogic.dateKeyForMillis(selectedDayStart, tz)]
            .orEmpty()
            .takeIf { it.isNotEmpty() }
            ?.joinToString("・") { it.title }
        return CalendarListDisplayModel(
            selectedDayHolidayLabel = selectedHoliday,
            sections = sections
        )
    }

    private fun computeDayModel(
        dataset: CanonicalCalendarDataset,
        selectedDayStart: Long,
        todayStart: Long,
        nowMillis: Long,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>>,
        tz: TimeZone
    ): CalendarDayDisplayModel {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.JAPAN).apply { timeZone = tz }
        val weekdayFmt = SimpleDateFormat("EEEE", Locale.JAPAN).apply { timeZone = tz }
        val dayEvents = CalendarDomainLogic.eventsForDayPreDeduped(dataset.visibleDedupedEvents, selectedDayStart, tz)
        val allDayEvents = dayEvents.filter { it.allDay }
        val workingLocationLabel = CalendarDomainLogic.resolveWorkingLocationLabelForDay(
            workingLocationEvents = dataset.workingLocationEvents,
            dayEpochMillis = selectedDayStart,
            timeZone = tz
        )
        val allDayMetrics = CalendarDomainLogic.computeDayAllDayMetrics(allDayEvents, maxVisibleLanes = 4)
        val segs = CalendarDomainLogic.timedEventSegmentsForDayPreDeduped(dayEvents, selectedDayStart, tz)
        val positioned = CalendarDomainLogic.layoutOverlappingSegments(segs)

        val blocks = positioned.map { pos ->
            val seg = pos.segment
            val startLbl = if (seg.continuesFromPreviousDay) "00:00〜" else timeFmt.format(Date(seg.event.startEpochMillis))
            val endLbl = if (seg.continuesToNextDay) "24:00" else timeFmt.format(Date(seg.event.endEpochMillis))
            PositionedEventBlockDisplayModel(
                stableKey = "day_${selectedDayStart}_${seg.event.id}_${seg.startMinuteOfDay}",
                event = seg.event,
                startMinuteOfDay = seg.startMinuteOfDay,
                endMinuteOfDay = seg.endMinuteOfDay,
                columnIndex = pos.columnIndex,
                columnCount = pos.columnCount,
                timeRangeLabel = "$startLbl – $endLbl",
                calendarColorHex = seg.event.gwsCalendarId?.let { calendarColorsById[it] }
            )
        }

        val isToday = selectedDayStart == todayStart
        val firstEventMin = blocks.minOfOrNull { it.startMinuteOfDay }
        val initialHour = when {
            firstEventMin != null -> (firstEventMin / 60 - 1).coerceAtLeast(0)
            isToday -> {
                val c = Calendar.getInstance(tz).apply { timeInMillis = nowMillis }
                (c.get(Calendar.HOUR_OF_DAY) - 2).coerceAtLeast(6)
            }
            else -> 7
        }
        val dayHoliday = holidaysByDate[CalendarDomainLogic.dateKeyForMillis(selectedDayStart, tz)]
            .orEmpty()
            .takeIf { it.isNotEmpty() }
            ?.joinToString("・") { it.title }

        return CalendarDayDisplayModel(
            dayStartMillis = selectedDayStart,
            weekdayLabel = weekdayFmt.format(Date(selectedDayStart)),
            holidayLabel = dayHoliday,
            isToday = isToday,
            workingLocationLabel = workingLocationLabel,
            allDayChips = allDayEvents.take(4).map { evt ->
                AllDayChipDisplayModel(
                    stableKey = "day_ad_${selectedDayStart}_${evt.id}",
                    event = evt,
                    title = evt.title,
                    calendarColorHex = evt.gwsCalendarId?.let { calendarColorsById[it] }
                )
            },
            allDayOverflowCount = (allDayEvents.size - 4).coerceAtLeast(0),
            allDayMetrics = allDayMetrics,
            positionedBlocks = blocks,
            initialScrollHour = initialHour
        )
    }

    private fun computeWeekModel(
        dataset: CanonicalCalendarDataset,
        weekDays: List<Long>,
        selectedDayStart: Long,
        todayStart: Long,
        weekStartDay: WeekStartDay,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>>,
        tz: TimeZone
    ): CalendarWeekDisplayModel {
        val weekdayLabels = CalendarDomainLogic.weekdayLabels(weekStartDay)
        val weekStart = weekDays.first()
        val weekEnd = CalendarDomainLogic.endOfDayInclusiveMillis(weekDays.last(), tz)

        // Pre-filter ONCE to events overlapping the 7-day window so each day only inspects week events
        val weekEvents = dataset.visibleDedupedEvents.filter { evt ->
            val (s, e) = CalendarDomainLogic.effectiveInclusiveBounds(evt, tz)
            s <= weekEnd && e >= weekStart
        }
        val weekAllDayEvents = weekEvents.filter { it.allDay }
        val spanLayout = CalendarDomainLogic.computeHorizontalAllDayLanes(
            allDayEvents = weekAllDayEvents,
            slotDayStarts = weekDays,
            maxVisibleLanes = 3,
            timeZone = tz
        )
        val allDaySpanBars = spanLayout.visiblePlacements.map { p ->
            AllDaySpanBarDisplayModel(
                stableKey = "wk_span_${weekStart}_${p.event.id}_${p.startCol}_${p.endCol}",
                event = p.event,
                title = p.event.title,
                calendarColorHex = p.event.gwsCalendarId?.let { calendarColorsById[it] },
                startCol = p.startCol,
                endCol = p.endCol,
                laneIndex = p.laneIndex,
                continuesBefore = p.continuesBefore,
                continuesAfter = p.continuesAfter
            )
        }
        val allDayMetrics = CalendarDomainLogic.computeWeekAllDayMetricsFromLayout(spanLayout)

        val weekWorkingLocations = dataset.workingLocationEvents.filter { evt ->
            val (s, e) = CalendarDomainLogic.effectiveInclusiveBounds(evt, tz)
            s <= weekEnd && e >= weekStart
        }

        val cal = Calendar.getInstance(tz)
        val headers = ArrayList<WeekDayHeaderDisplayModel>(7)
        val workingLocationByDay = ArrayList<String?>(7)
        val allDayChipsByDay = ArrayList<List<AllDayChipDisplayModel>>(7)
        val timedBlocksByDay = ArrayList<List<PositionedEventBlockDisplayModel>>(7)
        var earliestMin: Int? = null

        weekDays.forEachIndexed { idx, dayMs ->
            cal.timeInMillis = dayMs
            val dayHolidays = holidaysByDate[CalendarDomainLogic.dateKeyForMillis(dayMs, tz)].orEmpty()
            headers += WeekDayHeaderDisplayModel(
                dayMillis = dayMs,
                dayOfMonthLabel = cal.get(Calendar.DAY_OF_MONTH).toString(),
                weekdayLabel = weekdayLabels[idx],
                dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
                isToday = dayMs == todayStart,
                isSelected = dayMs == selectedDayStart,
                holidayTitle = dayHolidays.firstOrNull()?.title
            )

            val dayEvents = CalendarDomainLogic.eventsForDayPreDeduped(weekEvents, dayMs, tz)
            val allDay = dayEvents.filter { it.allDay }
            workingLocationByDay += CalendarDomainLogic.resolveWorkingLocationLabelForDay(
                workingLocationEvents = weekWorkingLocations,
                dayEpochMillis = dayMs,
                timeZone = tz
            )
            allDayChipsByDay += allDay.take(3).map { evt ->
                AllDayChipDisplayModel(
                    stableKey = "wk_ad_${dayMs}_${evt.id}",
                    event = evt,
                    title = evt.title,
                    calendarColorHex = evt.gwsCalendarId?.let { calendarColorsById[it] }
                )
            }

            val segs = CalendarDomainLogic.timedEventSegmentsForDayPreDeduped(dayEvents, dayMs, tz)
            val positioned = CalendarDomainLogic.layoutOverlappingSegments(segs)
            val blocks = positioned.map { pos ->
                val seg = pos.segment
                if (earliestMin == null || seg.startMinuteOfDay < earliestMin!!) {
                    earliestMin = seg.startMinuteOfDay
                }
                PositionedEventBlockDisplayModel(
                    stableKey = "wk_${dayMs}_${seg.event.id}_${seg.startMinuteOfDay}",
                    event = seg.event,
                    startMinuteOfDay = seg.startMinuteOfDay,
                    endMinuteOfDay = seg.endMinuteOfDay,
                    columnIndex = pos.columnIndex,
                    columnCount = pos.columnCount,
                    timeRangeLabel = "",
                    calendarColorHex = seg.event.gwsCalendarId?.let { calendarColorsById[it] }
                )
            }
            timedBlocksByDay += blocks
        }

        val initialHour = earliestMin?.let { (it / 60 - 1).coerceAtLeast(0) } ?: 7

        return CalendarWeekDisplayModel(
            weekStartMillis = weekStart,
            weekDays = weekDays,
            headers = headers,
            workingLocationByDay = workingLocationByDay,
            hasAnyWorkingLocationInWeek = workingLocationByDay.any { !it.isNullOrBlank() },
            allDaySpanBars = allDaySpanBars,
            allDayChipsByDay = allDayChipsByDay,
            allDayOverflowByDay = spanLayout.overflowByDay,
            allDayMetrics = allDayMetrics,
            timedBlocksByDay = timedBlocksByDay,
            initialScrollHour = initialHour
        )
    }

    private fun computeMonthModel(
        dataset: CanonicalCalendarDataset,
        year: Int,
        monthZeroBased: Int,
        selectedDayOfMonth: Int,
        selectedDayStart: Long,
        todayStart: Long,
        weekStartDay: WeekStartDay,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>>,
        tz: TimeZone
    ): CalendarMonthDisplayModel {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.JAPAN).apply { timeZone = tz }
        val dateFmt = SimpleDateFormat("M/d", Locale.JAPAN).apply { timeZone = tz }
        val selectedTitleFmt = SimpleDateFormat("M月d日 (E)", Locale.JAPAN).apply { timeZone = tz }

        val firstDayCal = Calendar.getInstance(tz).apply {
            set(year, monthZeroBased, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val daysInMonth = firstDayCal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val monthStartMs = firstDayCal.timeInMillis
        val monthEndCal = (firstDayCal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, daysInMonth)
        }
        val monthEndMs = CalendarDomainLogic.endOfDayInclusiveMillis(monthEndCal.timeInMillis, tz)

        val leadingBlanks = CalendarDomainLogic.monthLeadingEmptyColumns(year, monthZeroBased, weekStartDay, tz)
        val totalCells = ((leadingBlanks + daysInMonth + 6) / 7) * 7
        val weekdayLabels = CalendarDomainLogic.weekdayLabels(weekStartDay)
        val weekdayDows = (0 until 7).map { idx ->
            ((weekStartDay.calendarDayOfWeek - Calendar.SUNDAY + idx) % 7) + Calendar.SUNDAY
        }

        val todayCal = Calendar.getInstance(tz).apply { timeInMillis = todayStart }
        val isCurrentMonthToday = todayCal.get(Calendar.YEAR) == year && todayCal.get(Calendar.MONTH) == monthZeroBased
        val todayDayOfMonth = todayCal.get(Calendar.DAY_OF_MONTH)

        val monthEvents = dataset.visibleDedupedEvents.filter { evt ->
            val (s, e) = CalendarDomainLogic.effectiveInclusiveBounds(evt, tz)
            s <= monthEndMs && e >= monthStartMs
        }
        val monthWorkingLocations = dataset.workingLocationEvents.filter { evt ->
            val (s, e) = CalendarDomainLogic.effectiveInclusiveBounds(evt, tz)
            s <= monthEndMs && e >= monthStartMs
        }
        val monthAllDayEvents = monthEvents.filter { it.allDay }
        val monthEventsByDay = CalendarDomainLogic.monthEventsByDayOfMonthPreDeduped(
            dedupedEvents = monthEvents,
            year = year,
            monthZeroBased = monthZeroBased,
            timeZone = tz
        )
        val timedCmp = compareBy<ScheduleEvent> { it.startEpochMillis }.thenBy { it.title }.thenBy { it.id }

        val dayCal = Calendar.getInstance(tz)
        val rows = ArrayList<MonthRowDisplayModel>(totalCells / 7)
        for (rowStart in 0 until totalCells step 7) {
            val rowIdx = rowStart / 7
            val slotDayStarts = ArrayList<Long?>(7)
            val cellDayMillis = ArrayList<Long?>(7)
            val cellDays = IntArray(7)
            for (col in 0 until 7) {
                val day = rowStart + col - leadingBlanks + 1
                cellDays[col] = day
                if (day < 1 || day > daysInMonth) {
                    slotDayStarts += null
                    cellDayMillis += null
                } else {
                    dayCal.set(year, monthZeroBased, day, 0, 0, 0)
                    dayCal.set(Calendar.MILLISECOND, 0)
                    slotDayStarts += dayCal.timeInMillis
                    dayCal.set(year, monthZeroBased, day, 9, 0, 0)
                    cellDayMillis += dayCal.timeInMillis
                }
            }

            val rowSpanLayout = CalendarDomainLogic.computeHorizontalAllDayLanes(
                allDayEvents = monthAllDayEvents,
                slotDayStarts = slotDayStarts,
                maxVisibleLanes = 3,
                timeZone = tz
            )
            val rowAllDaySpanBars = rowSpanLayout.visiblePlacements.map { p ->
                AllDaySpanBarDisplayModel(
                    stableKey = "m_span_${year}_${monthZeroBased}_${rowIdx}_${p.event.id}_${p.startCol}",
                    event = p.event,
                    title = p.event.title,
                    calendarColorHex = p.event.gwsCalendarId?.let { calendarColorsById[it] },
                    startCol = p.startCol,
                    endCol = p.endCol,
                    laneIndex = p.laneIndex,
                    continuesBefore = p.continuesBefore,
                    continuesAfter = p.continuesAfter
                )
            }

            val rowCells = ArrayList<MonthCellDisplayModel?>(7)
            for (col in 0 until 7) {
                val day = cellDays[col]
                val clickMs = cellDayMillis[col]
                if (day < 1 || day > daysInMonth || clickMs == null) {
                    rowCells += null
                } else {
                    val dayAllEvents = monthEventsByDay[day].orEmpty()
                    val dayTimedSorted = dayAllEvents.filter { !it.allDay }.sortedWith(timedCmp)
                    val visibleTimed = dayTimedSorted.take(2)
                    val timedOverflow = (dayTimedSorted.size - visibleTimed.size).coerceAtLeast(0)
                    val totalOverflow = rowSpanLayout.overflowByDay[col] + timedOverflow
                    val dayHolidays = holidaysByDate[CalendarDomainLogic.dateKeyForYmd(year, monthZeroBased, day)].orEmpty()
                    val dayStartMs = slotDayStarts[col] ?: clickMs
                    val workingLoc = CalendarDomainLogic.resolveWorkingLocationLabelForDay(
                        workingLocationEvents = monthWorkingLocations,
                        dayEpochMillis = dayStartMs,
                        timeZone = tz
                    )
                    rowCells += MonthCellDisplayModel(
                        cellKey = "m_${year}_${monthZeroBased + 1}_$day",
                        dayOfMonth = day,
                        dayMillis = clickMs,
                        dayOfWeek = weekdayDows[col],
                        isToday = isCurrentMonthToday && day == todayDayOfMonth,
                        isSelected = day == selectedDayOfMonth,
                        holidayTitle = dayHolidays.firstOrNull()?.title,
                        workingLocationLabel = workingLoc,
                        visibleChips = visibleTimed.map { evt ->
                            AllDayChipDisplayModel(
                                stableKey = "mc_${year}_${monthZeroBased}_${day}_${evt.id}",
                                event = evt,
                                title = evt.title,
                                calendarColorHex = evt.gwsCalendarId?.let { calendarColorsById[it] }
                            )
                        },
                        overflowCount = totalOverflow
                    )
                }
            }
            rows += MonthRowDisplayModel(
                rowKey = "month_row_${year}_${monthZeroBased}_$rowIdx",
                cells = rowCells,
                allDaySpanBars = rowAllDaySpanBars,
                allDayLaneCount = rowSpanLayout.visibleLaneCount
            )
        }

        val dayDisplayCmp = CalendarDomainLogic.dayEventsDisplayComparator(tz)
        val selectedRaw = monthEventsByDay[selectedDayOfMonth].orEmpty().sortedWith(dayDisplayCmp)
        val selectedCards = selectedRaw.map { evt ->
            buildEventCardModel(
                stableKey = "month_sel_${selectedDayStart}_${evt.id}",
                event = evt,
                calendarColorsById = calendarColorsById,
                linkedItems = dataset.linkedItemsByEventId[evt.id].orEmpty(),
                timeFmt = timeFmt,
                dateFmt = dateFmt,
                tz = tz
            )
        }
        val selectedHoliday = holidaysByDate[CalendarDomainLogic.dateKeyForYmd(year, monthZeroBased, selectedDayOfMonth)]
            .orEmpty()
            .takeIf { it.isNotEmpty() }
            ?.joinToString("・") { it.title }

        return CalendarMonthDisplayModel(
            year = year,
            monthZeroBased = monthZeroBased,
            weekdayLabels = weekdayLabels,
            weekdayDows = weekdayDows,
            rows = rows,
            selectedDateTitle = selectedTitleFmt.format(Date(selectedDayStart)),
            selectedDayHolidayLabel = selectedHoliday,
            selectedDayEvents = selectedCards
        )
    }

    private fun buildEventCardModel(
        stableKey: String,
        event: ScheduleEvent,
        calendarColorsById: Map<String, String>,
        linkedItems: List<LinkedItemSummary>,
        timeFmt: SimpleDateFormat,
        dateFmt: SimpleDateFormat,
        tz: TimeZone
    ): EventCardDisplayModel {
        val isMultiDay = CalendarDomainLogic.spansMultipleDays(event, tz)
        val timeLabel = when {
            event.allDay && isMultiDay -> {
                val (s, e) = CalendarDomainLogic.effectiveInclusiveBounds(event, tz)
                "終日 ${dateFmt.format(Date(s))} 〜 ${dateFmt.format(Date(e))}"
            }
            event.allDay -> "終日"
            isMultiDay -> "${dateFmt.format(Date(event.startEpochMillis))} ${timeFmt.format(Date(event.startEpochMillis))} 〜 ${dateFmt.format(Date(event.endEpochMillis))} ${timeFmt.format(Date(event.endEpochMillis))}"
            else -> "${timeFmt.format(Date(event.startEpochMillis))} – ${timeFmt.format(Date(event.endEpochMillis))}"
        }
        val homeDateTimeLabel = if (event.allDay) {
            "${dateFmt.format(Date(event.startEpochMillis))} 終日"
        } else {
            "${dateFmt.format(Date(event.startEpochMillis))} ${timeFmt.format(Date(event.startEpochMillis))} – ${timeFmt.format(Date(event.endEpochMillis))}"
        }
        return EventCardDisplayModel(
            stableKey = stableKey,
            event = event,
            timeLabel = timeLabel,
            homeDateTimeLabel = homeDateTimeLabel,
            isMultiDay = isMultiDay,
            calendarColorHex = event.gwsCalendarId?.let { calendarColorsById[it] },
            linkedItems = linkedItems
        )
    }

    private fun formatPeriodTitle(
        selectedDateMillis: Long,
        viewMode: CalendarViewMode,
        weekStartDay: WeekStartDay,
        tz: TimeZone
    ): String = when (viewMode) {
        CalendarViewMode.MONTH -> SimpleDateFormat("yyyy年 M月", Locale.JAPAN).apply { timeZone = tz }.format(Date(selectedDateMillis))
        CalendarViewMode.DAY -> SimpleDateFormat("yyyy年M月d日 (E)", Locale.JAPAN).apply { timeZone = tz }.format(Date(selectedDateMillis))
        CalendarViewMode.WEEK -> {
            val days = CalendarDomainLogic.weekDaysFor(selectedDateMillis, weekStartDay, tz)
            val fmt = SimpleDateFormat("M/d", Locale.JAPAN).apply { timeZone = tz }
            val yearFmt = SimpleDateFormat("yyyy年 ", Locale.JAPAN).apply { timeZone = tz }
            "${yearFmt.format(Date(days.first()))}${fmt.format(Date(days.first()))} 〜 ${fmt.format(Date(days.last()))}"
        }
        CalendarViewMode.LIST -> SimpleDateFormat("yyyy年 M月d日〜", Locale.JAPAN).apply { timeZone = tz }.format(Date(selectedDateMillis))
    }

    private data class LinkedItemsIndexBundle(
        val byEventId: Map<String, List<LinkedItemSummary>> = emptyMap(),
        val byTaskId: Map<String, List<LinkedItemSummary>> = emptyMap(),
        val attachedNoteIds: Set<String> = emptySet()
    )

    private fun buildLinkedItemsIndexBundle(
        events: List<ScheduleEvent>,
        tasks: List<TaskItem>,
        notes: List<NoteItem>,
        places: List<SavedPlace>,
        links: List<EntityLink>
    ): LinkedItemsIndexBundle {
        if (links.isEmpty()) return LinkedItemsIndexBundle()
        val eventById = events.associateBy { it.id }
        val taskById = tasks.associateBy { it.id }
        val noteById = notes.associateBy { it.id }
        val placeById = places.associateBy { it.id }

        val byEvent = HashMap<String, MutableList<LinkedItemSummary>>()
        val byTask = HashMap<String, MutableList<LinkedItemSummary>>()
        val attachedNotes = HashSet<String>()

        fun summarizeOther(link: EntityLink, otherType: EntityType, otherId: String): LinkedItemSummary? {
            return when (otherType) {
                EntityType.EVENT -> eventById[otherId]?.let { evt ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.EVENT,
                        entityId = evt.id,
                        title = evt.title,
                        subtitle = evt.locationName
                    )
                }
                EntityType.TASK -> taskById[otherId]?.let { t ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.TASK,
                        entityId = t.id,
                        title = t.title,
                        subtitle = if (t.completed) "完了" else "優先度: ${t.priorityEnum.displayLabel}"
                    )
                }
                EntityType.NOTE -> {
                    val n = noteById[otherId]
                    if (n != null) {
                        val v2 = n.v2Meta
                        val isLegacyAuto = DriveMetaCodec.isLegacyAutoSyncedDriveNote(n)
                        val isBroken = when {
                            v2 != null -> v2.isBrokenOrInaccessible
                            isLegacyAuto -> true
                            else -> n.fileMeta?.isTrashedOrMissing == true
                        }
                        val sub = when {
                            v2?.isBrokenOrInaccessible == true ->
                                "${DriveMetaCodec.accessStateLabel(v2.accessState) ?: "取得できません"}（添付解除できます）"
                            isLegacyAuto ->
                                "旧自動同期データ（対象外・添付解除できます）"
                            isBroken ->
                                "削除済み・取得不可（添付解除できます）"
                            else -> n.plainPreviewText(60).ifBlank { n.noteFormat.displayLabel }
                        }
                        LinkedItemSummary(
                            linkId = link.id,
                            entityType = EntityType.NOTE,
                            entityId = n.id,
                            title = n.title.ifBlank { "名称未設定ファイル" },
                            subtitle = sub,
                            isBroken = isBroken
                        )
                    } else {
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
                EntityType.PLACE -> placeById[otherId]?.let { p ->
                    LinkedItemSummary(
                        linkId = link.id,
                        entityType = EntityType.PLACE,
                        entityId = p.id,
                        title = p.name,
                        subtitle = p.address.ifBlank { p.categoryEnum.displayLabel }
                    )
                }
            }
        }

        for (link in links) {
            val sType = EntityType.fromWire(link.sourceType)
            val tType = EntityType.fromWire(link.targetType)
            if (link.sourceId.isBlank() || link.targetId.isBlank()) continue

            if (sType == EntityType.EVENT) {
                summarizeOther(link, tType, link.targetId)?.let { byEvent.getOrPut(link.sourceId) { mutableListOf() }.add(it) }
            } else if (tType == EntityType.EVENT) {
                summarizeOther(link, sType, link.sourceId)?.let { byEvent.getOrPut(link.targetId) { mutableListOf() }.add(it) }
            }

            if (sType == EntityType.TASK) {
                summarizeOther(link, tType, link.targetId)?.let { byTask.getOrPut(link.sourceId) { mutableListOf() }.add(it) }
            } else if (tType == EntityType.TASK) {
                summarizeOther(link, sType, link.sourceId)?.let { byTask.getOrPut(link.targetId) { mutableListOf() }.add(it) }
            }

            // Track notes attached to an existing active event, task, or place
            if (sType == EntityType.NOTE && isExistingTarget(tType, link.targetId, eventById, taskById, placeById)) {
                attachedNotes += link.sourceId
            }
            if (tType == EntityType.NOTE && isExistingTarget(sType, link.sourceId, eventById, taskById, placeById)) {
                attachedNotes += link.targetId
            }
        }
        return LinkedItemsIndexBundle(byEventId = byEvent, byTaskId = byTask, attachedNoteIds = attachedNotes)
    }

    private fun isExistingTarget(
        type: EntityType,
        id: String,
        eventById: Map<String, ScheduleEvent>,
        taskById: Map<String, TaskItem>,
        placeById: Map<String, SavedPlace>
    ): Boolean = when (type) {
        EntityType.EVENT -> eventById.containsKey(id)
        EntityType.TASK -> taskById.containsKey(id)
        EntityType.PLACE -> placeById.containsKey(id)
        EntityType.NOTE -> false
    }

    private fun <V> putBounded(map: LinkedHashMap<String, V>, key: String, value: V) {
        map[key] = value
        if (map.size > maxRangeEntriesPerView) {
            val oldestKey = map.entries.firstOrNull()?.key
            if (oldestKey != null) map.remove(oldestKey)
        }
    }

    private data class DatasetKey(
        val rawEvents: List<ScheduleEvent>,
        val tasks: List<TaskItem>,
        val notes: List<NoteItem>,
        val places: List<SavedPlace>,
        val links: List<EntityLink>,
        val visibleCalendarIds: Set<String>?
    )
}
