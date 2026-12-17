package com.example.model

import java.util.Calendar
import java.util.TimeZone

/**
 * A timed event clipped to a specific local day [0..1440] minute range for Day and Week timelines.
 */
data class DayTimedEventSegment(
    val event: ScheduleEvent,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val continuesFromPreviousDay: Boolean,
    val continuesToNextDay: Boolean
)

/**
 * Overlap layout result for rendering concurrent events side-by-side in Day/Week timelines.
 */
data class PositionedEventSegment(
    val segment: DayTimedEventSegment,
    val columnIndex: Int,
    val columnCount: Int
)

/**
 * Date-grouped section for the Calendar List view.
 */
data class CalendarDaySection(
    val dayStartMillis: Long,
    val events: List<ScheduleEvent>
)

/**
 * Horizontal span placement for an all-day event within a 7-column week or month row.
 * [startCol] and [endCol] are inclusive [0..6] indices within the visible row;
 * [continuesBefore] / [continuesAfter] indicate whether the full event extends beyond those bounds.
 */
data class AllDaySpanPlacement(
    val event: ScheduleEvent,
    val startCol: Int,
    val endCol: Int,
    val laneIndex: Int,
    val continuesBefore: Boolean,
    val continuesAfter: Boolean
) {
    val spanCols: Int get() = (endCol - startCol + 1).coerceAtLeast(1)
}

data class HorizontalAllDayLayout(
    val visiblePlacements: List<AllDaySpanPlacement>,
    val allPlacements: List<AllDaySpanPlacement>,
    val totalLaneCount: Int,
    val visibleLaneCount: Int,
    val overflowByDay: List<Int>
)

object CalendarDomainLogic {
    const val MINUTES_PER_DAY = 24 * 60

    /**
     * Prevents duplicate display of GWS-synced events and local records sharing the same
     * document ID or the same Google Calendar event ID.
     */
    fun deduplicateEvents(events: List<ScheduleEvent>): List<ScheduleEvent> {
        val seenIds = HashSet<String>()
        val seenGwsKeys = HashMap<String, ScheduleEvent>()
        val result = ArrayList<ScheduleEvent>(events.size)

        // Prefer GWS-synced events with richer metadata when deduplicating on gwsEventId
        val ordered = events.sortedWith(
            compareByDescending<ScheduleEvent> { it.isSyncedWithGws }
                .thenByDescending { it.updatedAt?.seconds ?: 0L }
                .thenBy { it.startEpochMillis }
        )

        for (evt in ordered) {
            if (evt.id.isNotBlank() && !seenIds.add(evt.id)) continue
            val gwsKey = evt.gwsEventId?.takeIf { it.isNotBlank() }?.let {
                "${evt.gwsCalendarId.orEmpty()}:$it"
            }
            if (gwsKey != null) {
                if (seenGwsKeys.containsKey(gwsKey)) continue
                seenGwsKeys[gwsKey] = evt
            }
            result += evt
        }
        return result.sortedWith(
            compareBy<ScheduleEvent> { it.startEpochMillis }
                .thenByDescending { it.allDay }
                .thenBy { it.title }
        )
    }

    fun startOfDayMillis(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun endOfDayInclusiveMillis(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = startOfDayMillis(epochMillis, timeZone)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis - 1L
    }

    fun isExactLocalMidnight(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Boolean {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
        return cal.get(Calendar.HOUR_OF_DAY) == 0 &&
            cal.get(Calendar.MINUTE) == 0 &&
            cal.get(Calendar.SECOND) == 0 &&
            cal.get(Calendar.MILLISECOND) == 0
    }

    /**
     * Computes inclusive [start, end] bounds for an event while cleanly handling:
     * - Google Calendar all-day events stored with exclusive next-day midnight end timestamps
     * - Timed events ending exactly at 00:00 of the next day (so they don't bleed onto next day)
     * - Multi-day events & overnight timed events
     */
    fun effectiveInclusiveBounds(
        event: ScheduleEvent,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Pair<Long, Long> {
        val start = event.startEpochMillis
        val rawEnd = event.endEpochMillis.coerceAtLeast(start)
        if (event.allDay) {
            val startDay = startOfDayMillis(start, timeZone)
            val inclusiveEnd = if (rawEnd > start && isExactLocalMidnight(rawEnd, timeZone)) {
                (rawEnd - 1L).coerceAtLeast(startDay)
            } else {
                endOfDayInclusiveMillis(rawEnd, timeZone)
            }
            return startDay to inclusiveEnd
        }
        val inclusiveEnd = if (rawEnd > start && isExactLocalMidnight(rawEnd, timeZone)) {
            rawEnd - 1L
        } else {
            rawEnd
        }
        return start to inclusiveEnd
    }

    fun spansMultipleDays(
        event: ScheduleEvent,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val (s, e) = effectiveInclusiveBounds(event, timeZone)
        return startOfDayMillis(s, timeZone) != startOfDayMillis(e, timeZone)
    }

    fun eventOccursOnDay(
        event: ScheduleEvent,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val dayStart = startOfDayMillis(dayEpochMillis, timeZone)
        val dayEnd = endOfDayInclusiveMillis(dayEpochMillis, timeZone)
        val (evStart, evEnd) = effectiveInclusiveBounds(event, timeZone)
        return evStart <= dayEnd && evEnd >= dayStart
    }

    /**
     * Number of local calendar days covered by an all-day (or multi-day) event using inclusive bounds.
     * DST-safe (+12h rounding).
     */
    fun allDaySpanDays(
        event: ScheduleEvent,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int {
        val (evStart, evEnd) = effectiveInclusiveBounds(event, timeZone)
        val startDay = startOfDayMillis(evStart, timeZone)
        val endDay = startOfDayMillis(evEnd, timeZone)
        if (endDay <= startDay) return 1
        val diffDays = ((endDay - startDay + 43_200_000L) / 86_400_000L).toInt()
        return (diffDays + 1).coerceAtLeast(1)
    }

    /**
     * Deterministic ordering for all-day events:
     * longest duration (days) first -> earlier start day -> earlier startEpochMillis -> title -> id.
     */
    fun allDayDurationComparator(
        timeZone: TimeZone = TimeZone.getDefault()
    ): Comparator<ScheduleEvent> = Comparator { a, b ->
        val spanCmp = allDaySpanDays(b, timeZone).compareTo(allDaySpanDays(a, timeZone))
        if (spanCmp != 0) return@Comparator spanCmp
        val (aStart, _) = effectiveInclusiveBounds(a, timeZone)
        val (bStart, _) = effectiveInclusiveBounds(b, timeZone)
        val startDayCmp = startOfDayMillis(aStart, timeZone).compareTo(startOfDayMillis(bStart, timeZone))
        if (startDayCmp != 0) return@Comparator startDayCmp
        val startCmp = a.startEpochMillis.compareTo(b.startEpochMillis)
        if (startCmp != 0) return@Comparator startCmp
        val titleCmp = a.title.compareTo(b.title)
        if (titleCmp != 0) return@Comparator titleCmp
        a.id.compareTo(b.id)
    }

    fun dayEventsDisplayComparator(
        timeZone: TimeZone = TimeZone.getDefault()
    ): Comparator<ScheduleEvent> {
        val allDayCmp = allDayDurationComparator(timeZone)
        return Comparator { a, b ->
            val kindCmp = b.allDay.compareTo(a.allDay)
            if (kindCmp != 0) return@Comparator kindCmp
            if (a.allDay && b.allDay) return@Comparator allDayCmp.compare(a, b)
            val startCmp = a.startEpochMillis.compareTo(b.startEpochMillis)
            if (startCmp != 0) return@Comparator startCmp
            val titleCmp = a.title.compareTo(b.title)
            if (titleCmp != 0) return@Comparator titleCmp
            a.id.compareTo(b.id)
        }
    }

    /**
     * Official Google Calendar workingLocation overlap resolution order:
     * 1. Timed (`!allDay`) beats all-day (`allDay`).
     * 2. Standalone / single event beats recurring or recurring exception (`recurringEventId` / `originalStartTime`).
     * 3. Later start time (`startEpochMillis` descending).
     * 4. Shorter duration (`end - start` ascending).
     * 5. Newer creation time (`gwsCreatedEpochMillis` descending).
     * 6. Deterministic tie-breaker (`gwsEventId` or `id` ascending).
     */
    fun workingLocationPriorityComparator(
        timeZone: TimeZone = TimeZone.getDefault()
    ): Comparator<ScheduleEvent> = Comparator { a, b ->
        // 1. Timed before all-day
        val allDayCmp = a.allDay.compareTo(b.allDay)
        if (allDayCmp != 0) return@Comparator allDayCmp

        // 2. Standalone before recurring / exception
        val recurringCmp = a.isRecurringOrException.compareTo(b.isRecurringOrException)
        if (recurringCmp != 0) return@Comparator recurringCmp

        // 3. Later start time wins
        val startCmp = b.startEpochMillis.compareTo(a.startEpochMillis)
        if (startCmp != 0) return@Comparator startCmp

        // 4. Shorter duration wins
        val (aStart, aEnd) = effectiveInclusiveBounds(a, timeZone)
        val (bStart, bEnd) = effectiveInclusiveBounds(b, timeZone)
        val aDur = if (a.allDay) {
            (aEnd - aStart).coerceAtLeast(0L)
        } else {
            (a.endEpochMillis - a.startEpochMillis).coerceAtLeast(0L)
        }
        val bDur = if (b.allDay) {
            (bEnd - bStart).coerceAtLeast(0L)
        } else {
            (b.endEpochMillis - b.startEpochMillis).coerceAtLeast(0L)
        }
        val durCmp = aDur.compareTo(bDur)
        if (durCmp != 0) return@Comparator durCmp

        // 5. Newer creation time wins
        val aCreated = a.gwsCreatedEpochMillis ?: Long.MIN_VALUE
        val bCreated = b.gwsCreatedEpochMillis ?: Long.MIN_VALUE
        val createdCmp = bCreated.compareTo(aCreated)
        if (createdCmp != 0) return@Comparator createdCmp

        // 6. Deterministic tie-breaker
        val aKey = a.gwsEventId?.takeIf { it.isNotBlank() } ?: a.id
        val bKey = b.gwsEventId?.takeIf { it.isNotBlank() } ?: b.id
        aKey.compareTo(bKey)
    }

    /**
     * Resolves the single winning `workingLocation` event for [dayEpochMillis] across both
     * 1-day all-day and multi-day timed working location events.
     */
    fun resolveWorkingLocationForDay(
        workingLocationEvents: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): ScheduleEvent? {
        if (workingLocationEvents.isEmpty()) return null
        val candidates = workingLocationEvents.filter { evt ->
            evt.isWorkingLocation &&
                evt.resolvedWorkingLocationDisplayLabel != null &&
                eventOccursOnDay(evt, dayEpochMillis, timeZone)
        }
        if (candidates.isEmpty()) return null
        return candidates.minWithOrNull(workingLocationPriorityComparator(timeZone))
    }

    /**
     * Returns the display label of the winning `workingLocation` event for [dayEpochMillis], or null
     * if no displayable working location applies on that day.
     */
    fun resolveWorkingLocationLabelForDay(
        workingLocationEvents: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String? = resolveWorkingLocationForDay(workingLocationEvents, dayEpochMillis, timeZone)
        ?.resolvedWorkingLocationDisplayLabel

    fun eventsForDay(
        events: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<ScheduleEvent> = eventsForDayPreDeduped(
        dedupedEvents = deduplicateEvents(events),
        dayEpochMillis = dayEpochMillis,
        timeZone = timeZone
    )

    fun eventsForDayPreDeduped(
        dedupedEvents: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<ScheduleEvent> {
        val dayStart = startOfDayMillis(dayEpochMillis, timeZone)
        val dayEnd = endOfDayInclusiveMillis(dayEpochMillis, timeZone)
        return dedupedEvents
            .filter { evt ->
                val (evStart, evEnd) = effectiveInclusiveBounds(evt, timeZone)
                evStart <= dayEnd && evEnd >= dayStart
            }
            .sortedWith(dayEventsDisplayComparator(timeZone))
    }

    fun allDayEventsForDay(
        events: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<ScheduleEvent> = allDayEventsForDayPreDeduped(
        dedupedEvents = deduplicateEvents(events),
        dayEpochMillis = dayEpochMillis,
        timeZone = timeZone
    )

    fun allDayEventsForDayPreDeduped(
        dedupedEvents: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<ScheduleEvent> {
        return eventsForDayPreDeduped(dedupedEvents, dayEpochMillis, timeZone).filter { it.allDay }
    }

    fun timedEventSegmentsForDay(
        events: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<DayTimedEventSegment> = timedEventSegmentsForDayPreDeduped(
        dedupedEvents = deduplicateEvents(events),
        dayEpochMillis = dayEpochMillis,
        timeZone = timeZone
    )

    fun timedEventSegmentsForDayPreDeduped(
        dedupedEvents: List<ScheduleEvent>,
        dayEpochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<DayTimedEventSegment> {
        val dayStart = startOfDayMillis(dayEpochMillis, timeZone)
        val nextDayStart = Calendar.getInstance(timeZone).apply {
            timeInMillis = dayStart
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        val dayEndInclusive = nextDayStart - 1L

        return eventsForDayPreDeduped(dedupedEvents, dayEpochMillis, timeZone)
            .filter { !it.allDay }
            .mapNotNull { evt ->
                val (evStart, evEndInclusive) = effectiveInclusiveBounds(evt, timeZone)
                if (evStart > dayEndInclusive || evEndInclusive < dayStart) return@mapNotNull null

                val clippedStart = evStart.coerceAtLeast(dayStart)
                val rawEndExclusive = if (evt.endEpochMillis > evt.startEpochMillis) evt.endEpochMillis else evStart + 1_800_000L
                val clippedEndExclusive = rawEndExclusive.coerceAtMost(nextDayStart)

                val startMin = ((clippedStart - dayStart) / 60_000L).toInt().coerceIn(0, MINUTES_PER_DAY - 1)
                val rawEndMin = ((clippedEndExclusive - dayStart + 59_999L) / 60_000L).toInt()
                    .coerceIn(startMin + 1, MINUTES_PER_DAY)
                val endMin = rawEndMin.coerceAtLeast((startMin + 15).coerceAtMost(MINUTES_PER_DAY))

                DayTimedEventSegment(
                    event = evt,
                    startMinuteOfDay = startMin,
                    endMinuteOfDay = endMin,
                    continuesFromPreviousDay = evStart < dayStart,
                    continuesToNextDay = rawEndExclusive > nextDayStart
                )
            }
            .sortedWith(
                compareBy<DayTimedEventSegment> { it.startMinuteOfDay }
                    .thenByDescending { it.endMinuteOfDay - it.startMinuteOfDay }
            )
    }

    /**
     * Groups overlapping timed segments into connected clusters and assigns column indices
     * so overlapping events render side-by-side without occluding each other.
     */
    fun layoutOverlappingSegments(segments: List<DayTimedEventSegment>): List<PositionedEventSegment> {
        if (segments.isEmpty()) return emptyList()
        val sorted = segments.sortedWith(
            compareBy<DayTimedEventSegment> { it.startMinuteOfDay }
                .thenByDescending { it.endMinuteOfDay }
        )

        val clusters = mutableListOf<MutableList<DayTimedEventSegment>>()
        var currentCluster = mutableListOf<DayTimedEventSegment>()
        var clusterMaxEnd = -1

        for (seg in sorted) {
            if (currentCluster.isEmpty()) {
                currentCluster.add(seg)
                clusterMaxEnd = seg.endMinuteOfDay
            } else if (seg.startMinuteOfDay < clusterMaxEnd) {
                currentCluster.add(seg)
                if (seg.endMinuteOfDay > clusterMaxEnd) clusterMaxEnd = seg.endMinuteOfDay
            } else {
                clusters.add(currentCluster)
                currentCluster = mutableListOf(seg)
                clusterMaxEnd = seg.endMinuteOfDay
            }
        }
        if (currentCluster.isNotEmpty()) clusters.add(currentCluster)

        val positioned = mutableListOf<PositionedEventSegment>()
        for (cluster in clusters) {
            val columnEndTimes = mutableListOf<Int>()
            val assignments = mutableListOf<Pair<DayTimedEventSegment, Int>>()
            for (seg in cluster) {
                var assignedCol = -1
                for (colIdx in columnEndTimes.indices) {
                    if (columnEndTimes[colIdx] <= seg.startMinuteOfDay) {
                        assignedCol = colIdx
                        columnEndTimes[colIdx] = seg.endMinuteOfDay
                        break
                    }
                }
                if (assignedCol == -1) {
                    assignedCol = columnEndTimes.size
                    columnEndTimes.add(seg.endMinuteOfDay)
                }
                assignments.add(seg to assignedCol)
            }
            val totalCols = columnEndTimes.size.coerceAtLeast(1)
            for ((seg, col) in assignments) {
                positioned.add(PositionedEventSegment(seg, col, totalCols))
            }
        }
        return positioned
    }

    /**
     * Filters events by visible Google Calendar IDs while preserving legacy or local events
     * whose `gwsCalendarId` is null or blank until a re-sync associates them.
     */
    fun filterVisibleCalendarEvents(
        events: List<ScheduleEvent>,
        visibleCalendarIds: Set<String>?
    ): List<ScheduleEvent> {
        if (visibleCalendarIds == null) return events
        return events.filter { evt ->
            val calId = evt.gwsCalendarId?.trim()
            calId.isNullOrEmpty() || calId in visibleCalendarIds
        }
    }

    /**
     * Returns the 7 day-start timestamps for the week containing [selectedDateMillis],
     * respecting the chosen [weekStartDay] (Sunday or Monday).
     */
    fun weekDaysFor(
        selectedDateMillis: Long,
        weekStartDay: WeekStartDay = WeekStartDay.SUNDAY,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<Long> {
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = startOfDayMillis(selectedDateMillis, timeZone)
            val diff = (get(Calendar.DAY_OF_WEEK) - weekStartDay.calendarDayOfWeek + 7) % 7
            add(Calendar.DAY_OF_YEAR, -diff)
        }
        return (0 until 7).map { offset ->
            (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }.timeInMillis
        }
    }

    fun weekdayLabels(weekStartDay: WeekStartDay): List<String> = when (weekStartDay) {
        WeekStartDay.SUNDAY -> listOf("日", "月", "火", "水", "木", "金", "土")
        WeekStartDay.MONDAY -> listOf("月", "火", "水", "木", "金", "土", "日")
    }

    fun monthLeadingEmptyColumns(
        year: Int,
        monthZeroBased: Int,
        weekStartDay: WeekStartDay = WeekStartDay.SUNDAY,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int {
        val firstDayCal = Calendar.getInstance(timeZone).apply {
            set(year, monthZeroBased, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return (firstDayCal.get(Calendar.DAY_OF_WEEK) - weekStartDay.calendarDayOfWeek + 7) % 7
    }

    /**
     * Maps each day-of-month (1..daysInMonth) to all events occurring on that day (including
     * multi-day and overnight events).
     */
    fun monthEventsByDayOfMonth(
        events: List<ScheduleEvent>,
        year: Int,
        monthZeroBased: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Map<Int, List<ScheduleEvent>> = monthEventsByDayOfMonthPreDeduped(
        dedupedEvents = deduplicateEvents(events),
        year = year,
        monthZeroBased = monthZeroBased,
        timeZone = timeZone
    )

    /**
     * Single-pass O(E + D) month bucketing from already-deduplicated events without O(31 * E) scans.
     */
    fun monthEventsByDayOfMonthPreDeduped(
        dedupedEvents: List<ScheduleEvent>,
        year: Int,
        monthZeroBased: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Map<Int, List<ScheduleEvent>> {
        val monthStartCal = Calendar.getInstance(timeZone).apply {
            set(year, monthZeroBased, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val daysInMonth = monthStartCal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val monthStartMs = monthStartCal.timeInMillis
        val monthEndCal = (monthStartCal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, daysInMonth)
        }
        val monthEndMs = endOfDayInclusiveMillis(monthEndCal.timeInMillis, timeZone)

        val buckets = LinkedHashMap<Int, MutableList<ScheduleEvent>>()
        val cursor = Calendar.getInstance(timeZone)
        for (evt in dedupedEvents) {
            val (evStart, evEnd) = effectiveInclusiveBounds(evt, timeZone)
            if (evStart > monthEndMs || evEnd < monthStartMs) continue
            val firstDayMs = startOfDayMillis(evStart.coerceAtLeast(monthStartMs), timeZone)
            val lastDayMs = startOfDayMillis(evEnd.coerceAtMost(monthEndMs), timeZone)
            cursor.timeInMillis = firstDayMs
            var guard = 0
            while (cursor.timeInMillis <= lastDayMs && guard < 32) {
                if (cursor.get(Calendar.YEAR) == year && cursor.get(Calendar.MONTH) == monthZeroBased) {
                    val dayOfMonth = cursor.get(Calendar.DAY_OF_MONTH)
                    buckets.getOrPut(dayOfMonth) { mutableListOf() }.add(evt)
                }
                cursor.add(Calendar.DAY_OF_YEAR, 1)
                guard++
            }
        }
        return buckets
    }

    /**
     * Groups events into chronological day sections covering [rangeDaysBefore..rangeDaysAfter]
     * around [anchorDateMillis], expanding multi-day events across each day they span.
     */
    fun groupedEventsForList(
        events: List<ScheduleEvent>,
        anchorDateMillis: Long,
        rangeDaysBefore: Int = 7,
        rangeDaysAfter: Int = 60,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<CalendarDaySection> = groupedEventsForListPreDeduped(
        dedupedEvents = deduplicateEvents(events),
        anchorDateMillis = anchorDateMillis,
        rangeDaysBefore = rangeDaysBefore,
        rangeDaysAfter = rangeDaysAfter,
        timeZone = timeZone
    )

    fun groupedEventsForListPreDeduped(
        dedupedEvents: List<ScheduleEvent>,
        anchorDateMillis: Long,
        rangeDaysBefore: Int = 7,
        rangeDaysAfter: Int = 60,
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<CalendarDaySection> {
        if (dedupedEvents.isEmpty()) return emptyList()

        val anchorStart = startOfDayMillis(anchorDateMillis, timeZone)
        val windowStart = Calendar.getInstance(timeZone).apply {
            timeInMillis = anchorStart
            add(Calendar.DAY_OF_YEAR, -rangeDaysBefore)
        }.timeInMillis
        val windowEnd = Calendar.getInstance(timeZone).apply {
            timeInMillis = anchorStart
            add(Calendar.DAY_OF_YEAR, rangeDaysAfter)
        }.timeInMillis

        val bucketMap = LinkedHashMap<Long, MutableList<ScheduleEvent>>()
        val cursor = Calendar.getInstance(timeZone)
        for (evt in dedupedEvents) {
            val (evStart, evEnd) = effectiveInclusiveBounds(evt, timeZone)
            val firstDay = startOfDayMillis(evStart, timeZone).coerceAtLeast(windowStart)
            val lastDay = startOfDayMillis(evEnd, timeZone).coerceAtMost(windowEnd)
            if (firstDay > lastDay) continue

            cursor.timeInMillis = firstDay
            var safety = 0
            while (cursor.timeInMillis <= lastDay && safety < 120) {
                val dayKey = cursor.timeInMillis
                bucketMap.getOrPut(dayKey) { mutableListOf() }.add(evt)
                cursor.add(Calendar.DAY_OF_YEAR, 1)
                safety++
            }
        }

        val sectionComparator = dayEventsDisplayComparator(timeZone)
        return bucketMap.entries
            .sortedBy { it.key }
            .map { (dayMs, list) ->
                CalendarDaySection(
                    dayStartMillis = dayMs,
                    events = list.sortedWith(sectionComparator)
                )
            }
    }

    /**
     * Shifts the selected date forward/backward according to the active view mode while keeping
     * the day-of-month clamped cleanly for MONTH shifts.
     */
    fun shiftSelectedDate(
        selectedDateMillis: Long,
        mode: CalendarViewMode,
        delta: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = selectedDateMillis }
        when (mode) {
            CalendarViewMode.DAY -> cal.add(Calendar.DAY_OF_YEAR, delta)
            CalendarViewMode.WEEK -> cal.add(Calendar.DAY_OF_YEAR, delta * 7)
            CalendarViewMode.MONTH -> cal.add(Calendar.MONTH, delta)
            CalendarViewMode.LIST -> cal.add(Calendar.DAY_OF_YEAR, delta * 7)
        }
        return cal.timeInMillis
    }

    fun isSameLocalDay(
        aMillis: Long,
        bMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean = startOfDayMillis(aMillis, timeZone) == startOfDayMillis(bMillis, timeZone)

    // --- UI LAYOUT & INTERACTION DOMAIN LOGIC ---

    const val ALL_DAY_CHIP_HEIGHT_DP = 20
    const val ALL_DAY_LANE_GAP_DP = 2
    const val ALL_DAY_OVERFLOW_HEIGHT_DP = 14
    const val ALL_DAY_VERTICAL_PADDING_DP = 4

    /**
     * Moves across the 4 calendar view modes in canonical order:
     * LIST (0) <-> DAY (1) <-> WEEK (2) <-> MONTH (3).
     * Clamps cleanly at both ends so swiping past LIST stays LIST and past MONTH stays MONTH.
     */
    fun adjacentViewMode(current: CalendarViewMode, step: Int): CalendarViewMode {
        val modes = CalendarViewMode.entries
        val currentIdx = modes.indexOf(current).coerceAtLeast(0)
        val targetIdx = (currentIdx + step).coerceIn(0, modes.lastIndex)
        return modes[targetIdx]
    }

    /**
     * Computes overlap-free horizontal lanes for all-day events across a 7-column Week or Month row.
     * - [slotDayStarts] has length 7; `null` entries mark out-of-month blank cells in Month rows
     *   so spans clip cleanly to valid month dates without bleeding onto blank cells.
     * - Events are ordered by [allDayDurationComparator] (longest total span first, then earlier start).
     * - Multi-day events become a single contiguous horizontal bar `[startCol..endCol]` per row.
     */
    fun computeHorizontalAllDayLanes(
        allDayEvents: List<ScheduleEvent>,
        slotDayStarts: List<Long?>,
        maxVisibleLanes: Int = 3,
        timeZone: TimeZone = TimeZone.getDefault()
    ): HorizontalAllDayLayout {
        val colCount = slotDayStarts.size
        if (colCount == 0 || slotDayStarts.all { it == null }) {
            return HorizontalAllDayLayout(
                visiblePlacements = emptyList(),
                allPlacements = emptyList(),
                totalLaneCount = 0,
                visibleLaneCount = 0,
                overflowByDay = List(colCount) { 0 }
            )
        }
        val normalizedDays = slotDayStarts.map { ms -> ms?.let { startOfDayMillis(it, timeZone) } }
        val sortedAllDay = allDayEvents
            .filter { it.allDay }
            .sortedWith(allDayDurationComparator(timeZone))

        val laneMasks = ArrayList<Int>()
        val placements = ArrayList<AllDaySpanPlacement>()

        for (evt in sortedAllDay) {
            val (evStart, evEnd) = effectiveInclusiveBounds(evt, timeZone)
            val evStartDay = startOfDayMillis(evStart, timeZone)
            val evEndDay = startOfDayMillis(evEnd, timeZone)

            var firstCol = -1
            var lastCol = -1
            for (c in 0 until colCount) {
                val d = normalizedDays[c] ?: continue
                if (d in evStartDay..evEndDay) {
                    if (firstCol == -1) firstCol = c
                    lastCol = c
                }
            }
            if (firstCol == -1) continue

            var spanMask = 0
            for (c in firstCol..lastCol) {
                spanMask = spanMask or (1 shl c)
            }

            var assignedLane = -1
            for (lane in laneMasks.indices) {
                if ((laneMasks[lane] and spanMask) == 0) {
                    assignedLane = lane
                    laneMasks[lane] = laneMasks[lane] or spanMask
                    break
                }
            }
            if (assignedLane == -1) {
                assignedLane = laneMasks.size
                laneMasks.add(spanMask)
            }

            val firstValidDay = normalizedDays[firstCol]!!
            val lastValidDay = normalizedDays[lastCol]!!
            placements += AllDaySpanPlacement(
                event = evt,
                startCol = firstCol,
                endCol = lastCol,
                laneIndex = assignedLane,
                continuesBefore = evStartDay < firstValidDay,
                continuesAfter = evEndDay > lastValidDay
            )
        }

        val totalLanes = laneMasks.size
        val visibleLanes = totalLanes.coerceAtMost(maxVisibleLanes.coerceAtLeast(0))
        val visiblePlacements = placements.filter { it.laneIndex < visibleLanes }
        val overflow = IntArray(colCount)
        for (p in placements) {
            if (p.laneIndex >= visibleLanes) {
                for (c in p.startCol..p.endCol) {
                    if (normalizedDays[c] != null) overflow[c]++
                }
            }
        }
        return HorizontalAllDayLayout(
            visiblePlacements = visiblePlacements,
            allPlacements = placements,
            totalLaneCount = totalLanes,
            visibleLaneCount = visibleLanes,
            overflowByDay = overflow.toList()
        )
    }

    fun computeWeekAllDayMetricsFromLayout(layout: HorizontalAllDayLayout): AllDayBandMetrics {
        if (layout.visibleLaneCount <= 0) {
            return AllDayBandMetrics(laneCount = 0, hasOverflow = false, contentHeightDp = 0)
        }
        val visibleLanes = layout.visibleLaneCount
        val hasOverflow = layout.overflowByDay.any { it > 0 }
        val lanesHeight = visibleLanes * ALL_DAY_CHIP_HEIGHT_DP +
            (visibleLanes - 1).coerceAtLeast(0) * ALL_DAY_LANE_GAP_DP
        val overflowHeight = if (hasOverflow) ALL_DAY_LANE_GAP_DP + ALL_DAY_OVERFLOW_HEIGHT_DP else 0
        val totalHeight = ALL_DAY_VERTICAL_PADDING_DP * 2 + lanesHeight + overflowHeight
        return AllDayBandMetrics(
            laneCount = visibleLanes,
            hasOverflow = hasOverflow,
            contentHeightDp = totalHeight
        )
    }

    /**
     * Computes the exact compact height for the week view all-day band.
     * - 0 all-day events across all 7 days -> collapsed completely (laneCount = 0, contentHeightDp = 0).
     * - 1..maxVisibleLanes -> exact compact lane height with no 48dp touch-box gaps.
     * - >maxVisibleLanes on any day -> adds compact overflow indicator line.
     */
    fun computeWeekAllDayMetrics(
        allDayByDay: List<List<ScheduleEvent>>,
        maxVisibleLanes: Int = 3
    ): AllDayBandMetrics {
        val maxEventsInAnyDay = allDayByDay.maxOfOrNull { it.size } ?: 0
        if (maxEventsInAnyDay <= 0) {
            return AllDayBandMetrics(laneCount = 0, hasOverflow = false, contentHeightDp = 0)
        }
        val visibleLanes = maxEventsInAnyDay.coerceAtMost(maxVisibleLanes)
        val hasOverflow = maxEventsInAnyDay > maxVisibleLanes
        val lanesHeight = visibleLanes * ALL_DAY_CHIP_HEIGHT_DP +
            (visibleLanes - 1).coerceAtLeast(0) * ALL_DAY_LANE_GAP_DP
        val overflowHeight = if (hasOverflow) ALL_DAY_LANE_GAP_DP + ALL_DAY_OVERFLOW_HEIGHT_DP else 0
        val totalHeight = ALL_DAY_VERTICAL_PADDING_DP * 2 + lanesHeight + overflowHeight
        return AllDayBandMetrics(
            laneCount = visibleLanes,
            hasOverflow = hasOverflow,
            contentHeightDp = totalHeight
        )
    }

    /**
     * Computes compact height for the single-day all-day band.
     * Collapses completely (0dp) when there are no all-day events on that day.
     */
    fun computeDayAllDayMetrics(
        allDayEvents: List<ScheduleEvent>,
        maxVisibleLanes: Int = 4
    ): AllDayBandMetrics = computeWeekAllDayMetrics(listOf(allDayEvents), maxVisibleLanes)

    /**
     * Summarizes a day cell in the borderless Month view so event boxes render ONLY when
     * events exist on that date.
     */
    fun monthDayCellSummary(
        eventsByDay: Map<Int, List<ScheduleEvent>>,
        dayOfMonth: Int,
        maxVisibleChips: Int = 3
    ): MonthDayCellSummary {
        val all = eventsByDay[dayOfMonth].orEmpty()
        if (all.isEmpty()) {
            return MonthDayCellSummary(
                dayOfMonth = dayOfMonth,
                visibleEvents = emptyList(),
                overflowCount = 0
            )
        }
        val visible = all.take(maxVisibleChips)
        val overflow = (all.size - visible.size).coerceAtLeast(0)
        return MonthDayCellSummary(
            dayOfMonth = dayOfMonth,
            visibleEvents = visible,
            overflowCount = overflow
        )
    }

    fun dateKeyForMillis(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
        return dateKeyForYmd(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun dateKeyForYmd(year: Int, monthZeroBased: Int, dayOfMonth: Int): String =
        "%04d-%02d-%02d".format(java.util.Locale.US, year, monthZeroBased + 1, dayOfMonth)

    /**
     * Expands a Google public holiday event (`start.date` inclusive, `end.date` exclusive `yyyy-MM-dd`)
     * into individual [HolidayDayEntry] date keys without fabricating or guessing holiday names.
     */
    fun expandHolidayDateRange(
        startDateStr: String,
        endDateExclusiveStr: String?,
        title: String
    ): List<HolidayDayEntry> {
        val startParts = startDateStr.trim().split("-")
        if (startParts.size != 3) return emptyList()
        val sy = startParts[0].toIntOrNull() ?: return emptyList()
        val sm = (startParts[1].toIntOrNull() ?: return emptyList()) - 1
        val sd = startParts[2].toIntOrNull() ?: return emptyList()

        val utc = TimeZone.getTimeZone("UTC")
        val cursor = Calendar.getInstance(utc).apply {
            clear()
            set(sy, sm, sd)
        }
        val endCal = Calendar.getInstance(utc).apply { clear() }
        val endParts = endDateExclusiveStr?.trim()?.split("-")
        val hasValidEnd = if (endParts != null && endParts.size == 3) {
            val ey = endParts[0].toIntOrNull()
            val em = endParts[1].toIntOrNull()?.minus(1)
            val ed = endParts[2].toIntOrNull()
            if (ey != null && em != null && ed != null) {
                endCal.set(ey, em, ed)
                endCal.timeInMillis > cursor.timeInMillis
            } else false
        } else false

        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return emptyList()
        if (!hasValidEnd) {
            return listOf(
                HolidayDayEntry(
                    dateKey = dateKeyForYmd(
                        cursor.get(Calendar.YEAR),
                        cursor.get(Calendar.MONTH),
                        cursor.get(Calendar.DAY_OF_MONTH)
                    ),
                    title = cleanTitle
                )
            )
        }

        val entries = mutableListOf<HolidayDayEntry>()
        var guard = 0
        while (cursor.timeInMillis < endCal.timeInMillis && guard < 31) {
            entries += HolidayDayEntry(
                dateKey = dateKeyForYmd(
                    cursor.get(Calendar.YEAR),
                    cursor.get(Calendar.MONTH),
                    cursor.get(Calendar.DAY_OF_MONTH)
                ),
                title = cleanTitle
            )
            cursor.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return entries
    }
}

data class AllDayBandMetrics(
    val laneCount: Int,
    val hasOverflow: Boolean,
    val contentHeightDp: Int
) {
    val isVisible: Boolean
        get() = laneCount > 0 && contentHeightDp > 0
}

data class MonthDayCellSummary(
    val dayOfMonth: Int,
    val visibleEvents: List<ScheduleEvent>,
    val overflowCount: Int
) {
    val hasEvents: Boolean
        get() = visibleEvents.isNotEmpty()
}

