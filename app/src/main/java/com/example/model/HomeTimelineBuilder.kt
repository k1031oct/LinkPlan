package com.example.model

import androidx.compose.runtime.Immutable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Immutable
data class HomeTopStripModel(
    val anchorDayStartMillis: Long = 0L,
    val isToday: Boolean = true,
    val dateWeekdayLabel: String = "",
    val workingLocationLabel: String? = null,
    val holidayLabel: String? = null,
    val nextEventLabel: String? = null
) {
    val showTodayResetAction: Boolean
        get() = !isToday
}

sealed interface HomeTimelineRowModel {
    val stableKey: String
    val timeLabel: String
    val title: String
    val sortOrderMillis: Long
    val inlineAttachmentText: String?
    val primaryLinkedTarget: LinkedItemSummary?

    @Immutable
    data class EventRow(
        override val stableKey: String,
        val event: ScheduleEvent,
        override val timeLabel: String,
        override val title: String,
        override val sortOrderMillis: Long,
        val calendarColorHex: String?,
        val isAllDay: Boolean,
        val isMultiDay: Boolean,
        override val inlineAttachmentText: String? = null,
        override val primaryLinkedTarget: LinkedItemSummary? = null,
        val timedHighlight: HomeTimedEventHighlight = HomeTimedEventHighlight.NONE
    ) : HomeTimelineRowModel

    @Immutable
    data class TaskRow(
        override val stableKey: String,
        val task: TaskItem,
        override val timeLabel: String,
        override val title: String,
        override val sortOrderMillis: Long,
        val isTimed: Boolean,
        val priorityLabel: String?,
        val subtaskProgressLabel: String?,
        val isRecurring: Boolean,
        override val inlineAttachmentText: String? = null,
        override val primaryLinkedTarget: LinkedItemSummary? = null
    ) : HomeTimelineRowModel
}

@Immutable
data class HomeTimelineDayGroup(
    val dayKey: String,
    val dayStartMillis: Long,
    val dayHeaderLabel: String,
    val isToday: Boolean,
    val isAnchorDay: Boolean = isToday,
    val workingLocationLabel: String? = null,
    val holidayLabel: String? = null,
    val allDayEvents: List<HomeTimelineRowModel.EventRow> = emptyList(),
    val dateOnlyDueTasks: List<HomeTimelineRowModel.TaskRow> = emptyList(),
    val timedEntries: List<HomeTimelineRowModel> = emptyList()
) {
    val isEmpty: Boolean
        get() = allDayEvents.isEmpty() && dateOnlyDueTasks.isEmpty() && timedEntries.isEmpty()
}

@Immutable
data class HomeOverflowSection(
    val overdueTasks: List<HomeTaskDisplayModel> = emptyList(),
    val undatedTasks: List<HomeTaskDisplayModel> = emptyList(),
    val unattachedRecentNotes: List<HomeNoteDisplayModel> = emptyList()
) {
    val isEmpty: Boolean
        get() = overdueTasks.isEmpty() && undatedTasks.isEmpty() && unattachedRecentNotes.isEmpty()
}

/**
 * Pure domain builder for Home's unified Today-Tomorrow timeline, fixed 1-line header,
 * zero-overlap bottom overflow buckets, and 4-box bottom navigation summaries.
 *
 * Consumes ONLY the single `CanonicalCalendarDataset` built once upstream and reuses existing
 * `CalendarDomainLogic` functions (`resolveWorkingLocationLabelForDay`, `eventsForDayPreDeduped`,
 * `allDayDurationComparator`, `effectiveInclusiveBounds`) with zero duplicate sync/filtering.
 */
object HomeTimelineBuilder {

    private const val ONE_DAY_MS = 86_400_000L
    private const val SEVEN_DAYS_MS = 7L * ONE_DAY_MS
    private const val RECENT_NOTE_LIMIT = 8

    fun isTaskTimed(task: TaskItem, tz: TimeZone = TimeZone.getDefault()): Boolean {
        val dueMs = task.dueEpochMillis ?: return false
        if (CalendarDomainLogic.isExactLocalMidnight(dueMs, tz)) return false
        // Google Tasks API stores dates at UTC 00:00:00Z with no time component
        if (task.syncSource == SyncSource.GWS_TASKS.wireValue && (dueMs % ONE_DAY_MS) == 0L) {
            return false
        }
        return true
    }

    /**
     * Resolves a task's local due day start (`00:00:00` in [tz]).
     * For Google Tasks (`GWS_TASKS`) at UTC midnight, extracts the UTC calendar date and maps
     * that Y/M/D into [tz] midnight so dates match Google Tasks across timezones.
     */
    fun taskDueDayStartMillis(task: TaskItem, tz: TimeZone): Long? {
        val dueMs = task.dueEpochMillis ?: return null
        if (task.syncSource == SyncSource.GWS_TASKS.wireValue && (dueMs % ONE_DAY_MS) == 0L) {
            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = dueMs
            }
            val localCal = Calendar.getInstance(tz).apply {
                set(
                    utcCal.get(Calendar.YEAR),
                    utcCal.get(Calendar.MONTH),
                    utcCal.get(Calendar.DAY_OF_MONTH),
                    0,
                    0,
                    0
                )
                set(Calendar.MILLISECOND, 0)
            }
            return localCal.timeInMillis
        }
        return CalendarDomainLogic.startOfDayMillis(dueMs, tz)
    }

    fun formatCollapsedAttachments(labels: List<String>): String? {
        val deduped = LinkedHashSet<String>()
        labels.forEach { raw ->
            val clean = raw.trim()
            if (clean.isNotEmpty() && deduped.none { it.equals(clean, ignoreCase = true) }) {
                deduped.add(clean)
            }
        }
        if (deduped.isEmpty()) return null
        val list = deduped.toList()
        return if (list.size == 1) {
            list[0]
        } else {
            "${list[0]} (+${list.size - 1}件)"
        }
    }

    fun buildHubModel(
        dataset: CanonicalCalendarDataset,
        calendarColorsById: Map<String, String>,
        holidaysByDate: Map<String, List<HolidayDayEntry>>,
        nowMillis: Long,
        todayStart: Long,
        anchorDateMillis: Long = todayStart,
        schedule: HomeScheduleDisplayModel,
        tz: TimeZone
    ): HomeHubDisplayModel {
        val anchorDayStart = CalendarDomainLogic.startOfDayMillis(anchorDateMillis, tz)
        val secondDayStart = HomeSwipeNavigationLogic.shiftAnchorDayMillis(anchorDayStart, 1, tz)
        val yesterdayStart = HomeSwipeNavigationLogic.shiftAnchorDayMillis(todayStart, -1, tz)
        val tomorrowStart = HomeSwipeNavigationLogic.shiftAnchorDayMillis(todayStart, 1, tz)
        val isAnchorToday = anchorDayStart == todayStart

        val timeFmt = SimpleDateFormat("HH:mm", Locale.JAPAN).apply { timeZone = tz }
        val dayFmt = SimpleDateFormat("M/d (E)", Locale.JAPAN).apply { timeZone = tz }
        val topDateFmt = SimpleDateFormat("yyyy.MM.dd (E)", Locale.JAPAN).apply { timeZone = tz }
        val noteDateFmt = SimpleDateFormat("M/d", Locale.JAPAN).apply { timeZone = tz }

        fun stableDayKey(dayStart: Long): String = when (dayStart) {
            todayStart -> "today"
            tomorrowStart -> "tomorrow"
            else -> "day_$dayStart"
        }

        fun formatDayHeader(dayStart: Long): String {
            val formatted = dayFmt.format(Date(dayStart))
            return when (dayStart) {
                todayStart -> "今日 $formatted"
                tomorrowStart -> "明日 $formatted"
                yesterdayStart -> "昨日 $formatted"
                else -> formatted
            }
        }

        val subtasksCountByParent = HashMap<String, Pair<Int, Int>>()
        for (t in dataset.tasks) {
            val pid = t.parentTaskId
            if (!pid.isNullOrBlank()) {
                val cur = subtasksCountByParent[pid] ?: (0 to 0)
                subtasksCountByParent[pid] = (cur.first + if (t.completed) 1 else 0) to (cur.second + 1)
            }
        }

        val anchorEvents = CalendarDomainLogic.eventsForDayPreDeduped(
            dataset.visibleDedupedEvents, anchorDayStart, tz
        )
        val secondDayEvents = CalendarDomainLogic.eventsForDayPreDeduped(
            dataset.visibleDedupedEvents, secondDayStart, tz
        )

        val anchorWorkingLoc = CalendarDomainLogic.resolveWorkingLocationLabelForDay(
            workingLocationEvents = dataset.workingLocationEvents,
            dayEpochMillis = anchorDayStart,
            timeZone = tz
        )
        val secondWorkingLoc = CalendarDomainLogic.resolveWorkingLocationLabelForDay(
            workingLocationEvents = dataset.workingLocationEvents,
            dayEpochMillis = secondDayStart,
            timeZone = tz
        )

        val anchorHoliday = holidaysByDate[CalendarDomainLogic.dateKeyForMillis(anchorDayStart, tz)]
            ?.joinToString("・") { it.title }
            ?.takeIf { it.isNotBlank() }
        val secondHoliday = holidaysByDate[CalendarDomainLogic.dateKeyForMillis(secondDayStart, tz)]
            ?.joinToString("・") { it.title }
            ?.takeIf { it.isNotBlank() }

        val incompleteTasks = dataset.tasks.filter { !it.completed }

        val anchorShortDate = noteDateFmt.format(Date(anchorDayStart))
        val topNextEventLabel: String?
        val calendarSummaryText: String
        if (isAnchorToday) {
            val todayEnd = CalendarDomainLogic.endOfDayInclusiveMillis(todayStart, tz)
            val nextTimedToday = anchorEvents
                .filter { !it.allDay && it.startEpochMillis >= nowMillis && it.startEpochMillis <= todayEnd }
                .minWithOrNull(compareBy<ScheduleEvent> { it.startEpochMillis }.thenBy { it.title })
            val ongoingTimedToday = if (nextTimedToday == null) {
                anchorEvents
                    .filter { evt ->
                        if (evt.allDay) return@filter false
                        val (s, e) = CalendarDomainLogic.effectiveInclusiveBounds(evt, tz)
                        s <= nowMillis && e >= nowMillis
                    }
                    .minWithOrNull(compareBy<ScheduleEvent> { it.startEpochMillis }.thenBy { it.title })
            } else {
                null
            }
            val firstAllDayToday = if (nextTimedToday == null && ongoingTimedToday == null) {
                anchorEvents.firstOrNull { it.allDay }
            } else {
                null
            }

            topNextEventLabel = when {
                nextTimedToday != null -> "次 ${timeFmt.format(Date(nextTimedToday.startEpochMillis))} ${nextTimedToday.title}"
                ongoingTimedToday != null -> "進行中 ${ongoingTimedToday.title}"
                firstAllDayToday != null -> "終日 ${firstAllDayToday.title}"
                else -> null
            }

            calendarSummaryText = when {
                nextTimedToday != null -> "次 ${timeFmt.format(Date(nextTimedToday.startEpochMillis))}"
                ongoingTimedToday != null -> "進行中"
                firstAllDayToday != null -> "今日 終日"
                else -> "今日予定なし"
            }
        } else {
            val firstTimedAnchor = anchorEvents
                .filter { !it.allDay }
                .minWithOrNull(compareBy<ScheduleEvent> { it.startEpochMillis }.thenBy { it.title })
            val firstAllDayAnchor = if (firstTimedAnchor == null) {
                anchorEvents.firstOrNull { it.allDay }
            } else {
                null
            }

            // When not viewing today, surface the day's first timed event concisely; omit if none.
            topNextEventLabel = firstTimedAnchor?.let { evt ->
                val clippedStart = evt.startEpochMillis.coerceAtLeast(anchorDayStart)
                val timePart = if (clippedStart > anchorDayStart || evt.startEpochMillis >= anchorDayStart) {
                    timeFmt.format(Date(clippedStart))
                } else {
                    timeFmt.format(Date(evt.startEpochMillis))
                }
                "$timePart ${evt.title}"
            }

            calendarSummaryText = when {
                firstTimedAnchor != null -> {
                    val clippedStart = firstTimedAnchor.startEpochMillis.coerceAtLeast(anchorDayStart)
                    "$anchorShortDate ${timeFmt.format(Date(clippedStart))}"
                }
                firstAllDayAnchor != null -> "$anchorShortDate 終日"
                else -> "$anchorShortDate なし"
            }
        }

        val topStrip = HomeTopStripModel(
            anchorDayStartMillis = anchorDayStart,
            isToday = isAnchorToday,
            dateWeekdayLabel = topDateFmt.format(Date(anchorDayStart)),
            workingLocationLabel = anchorWorkingLoc,
            holidayLabel = anchorHoliday,
            nextEventLabel = topNextEventLabel
        )

        val eventHighlights = HomeEventHighlightLogic.resolve(dataset.visibleDedupedEvents, nowMillis)
        val timelineTaskIds = HashSet<String>()
        val anchorGroup = buildDayGroup(
            dayKey = stableDayKey(anchorDayStart),
            dayStartMillis = anchorDayStart,
            dayHeaderLabel = formatDayHeader(anchorDayStart),
            isToday = anchorDayStart == todayStart,
            isAnchorDay = true,
            workingLocationLabel = anchorWorkingLoc,
            holidayLabel = anchorHoliday,
            dayEvents = anchorEvents,
            incompleteTasks = incompleteTasks,
            subtasksCountByParent = subtasksCountByParent,
            dataset = dataset,
            calendarColorsById = calendarColorsById,
            eventHighlights = eventHighlights,
            timeFmt = timeFmt,
            tz = tz,
            recordedTaskIds = timelineTaskIds
        )
        val secondGroup = buildDayGroup(
            dayKey = stableDayKey(secondDayStart),
            dayStartMillis = secondDayStart,
            dayHeaderLabel = formatDayHeader(secondDayStart),
            isToday = secondDayStart == todayStart,
            isAnchorDay = false,
            workingLocationLabel = secondWorkingLoc,
            holidayLabel = secondHoliday,
            dayEvents = secondDayEvents,
            incompleteTasks = incompleteTasks,
            subtasksCountByParent = subtasksCountByParent,
            dataset = dataset,
            calendarColorsById = calendarColorsById,
            eventHighlights = eventHighlights,
            timeFmt = timeFmt,
            tz = tz,
            recordedTaskIds = timelineTaskIds
        )

        val taskComparator = compareBy<TaskItem> { it.dueEpochMillis == null }
            .thenBy { it.dueEpochMillis ?: Long.MAX_VALUE }
            .thenBy { priorityRank(it.priorityEnum) }
            .thenBy { it.title }
            .thenBy { it.id }

        // Counts for Tasks bottom box + zero-duplicate bottom overflow buckets (always current state)
        var overdueCount = 0
        var todayDueCount = 0
        val overdueModels = mutableListOf<HomeTaskDisplayModel>()
        val undatedModels = mutableListOf<HomeTaskDisplayModel>()
        val anchorDueTasks = mutableListOf<TaskItem>()

        for (t in incompleteTasks.sortedWith(taskComparator)) {
            val dueDay = taskDueDayStartMillis(t, tz)
            if (dueDay != null && dueDay < todayStart) {
                overdueCount++
            } else if (dueDay == todayStart) {
                todayDueCount++
            }
            if (dueDay == anchorDayStart) {
                anchorDueTasks += t
            }
            // Zero duplicate rule: any task shown in the active 2-day timeline NEVER appears below
            if (t.id in timelineTaskIds) continue

            when {
                dueDay != null && dueDay < todayStart -> {
                    overdueModels += toHomeTaskDisplayModel(t, subtasksCountByParent, todayStart, noteDateFmt, tz)
                }
                dueDay == null -> {
                    undatedModels += toHomeTaskDisplayModel(t, subtasksCountByParent, todayStart, noteDateFmt, tz)
                }
            }
        }

        // Unattached recent notes & 7-day note update count (always current state)
        val recentCutoffMs = nowMillis - SEVEN_DAYS_MS
        var recent7dNoteCount = 0
        val unattachedNotes = ArrayList<Pair<Long, HomeNoteDisplayModel>>()

        for (n in dataset.notes) {
            val ts = noteTimestampMillis(n)
            if (ts >= recentCutoffMs && ts <= nowMillis + ONE_DAY_MS) {
                recent7dNoteCount++
            }
            if (n.id !in dataset.attachedNoteIds) {
                unattachedNotes += ts to HomeNoteDisplayModel(
                    stableKey = "home_note_${n.id}",
                    note = n,
                    previewText = n.plainPreviewText(80),
                    formatLabel = n.noteFormat.displayLabel,
                    dateLabel = if (ts > 0L) noteDateFmt.format(Date(ts)) else ""
                )
            }
        }

        val sortedUnattachedNotes = unattachedNotes
            .sortedWith(
                compareByDescending<Pair<Long, HomeNoteDisplayModel>> { it.second.note.pinned }
                    .thenByDescending { it.first }
                    .thenBy { it.second.note.title }
                    .thenBy { it.second.note.id }
            )
            .take(RECENT_NOTE_LIMIT)
            .map { it.second }

        val sortedAllNoteModels = dataset.notes
            .map { n ->
                val ts = noteTimestampMillis(n)
                ts to HomeNoteDisplayModel(
                    stableKey = "home_note_${n.id}",
                    note = n,
                    previewText = n.plainPreviewText(80),
                    formatLabel = n.noteFormat.displayLabel,
                    dateLabel = if (ts > 0L) noteDateFmt.format(Date(ts)) else ""
                )
            }
            .sortedWith(
                compareByDescending<Pair<Long, HomeNoteDisplayModel>> { it.second.note.pinned }
                    .thenByDescending { it.first }
                    .thenBy { it.second.note.title }
                    .thenBy { it.second.note.id }
            )
            .map { it.second }

        val allIncompleteModels = incompleteTasks
            .sortedWith(taskComparator)
            .map { t -> toHomeTaskDisplayModel(t, subtasksCountByParent, todayStart, noteDateFmt, tz) }

        val anchorPlacesCount = countUniquePlacesForDay(
            dayEvents = anchorEvents,
            dayDueTasks = anchorDueTasks,
            dayWorkingLocationLabel = anchorWorkingLoc,
            dataset = dataset
        )

        val mapSummaryText = if (isAnchorToday) {
            "今日の場所 ${anchorPlacesCount}件"
        } else {
            "$anchorShortDate 場所${anchorPlacesCount}件"
        }

        val bottomSummary = BottomNavSummaryDisplayModel(
            calendarSummaryText = calendarSummaryText,
            tasksSummaryText = "超過${overdueCount}・今日${todayDueCount}",
            notesSummaryText = "7日更新 ${recent7dNoteCount}件",
            mapSummaryText = mapSummaryText,
            calendarCount = anchorEvents.size,
            incompleteTaskCount = incompleteTasks.size,
            notesCount = recent7dNoteCount,
            placesCount = anchorPlacesCount
        )

        return HomeHubDisplayModel(
            topStrip = topStrip,
            timelineDays = listOf(anchorGroup, secondGroup),
            overflow = HomeOverflowSection(
                overdueTasks = overdueModels,
                undatedTasks = undatedModels,
                unattachedRecentNotes = sortedUnattachedNotes
            ),
            schedule = schedule,
            tasks = allIncompleteModels,
            notes = sortedAllNoteModels,
            bottomSummary = bottomSummary
        )
    }

    private fun buildDayGroup(
        dayKey: String,
        dayStartMillis: Long,
        dayHeaderLabel: String,
        isToday: Boolean,
        isAnchorDay: Boolean,
        workingLocationLabel: String?,
        holidayLabel: String?,
        dayEvents: List<ScheduleEvent>,
        incompleteTasks: List<TaskItem>,
        subtasksCountByParent: Map<String, Pair<Int, Int>>,
        dataset: CanonicalCalendarDataset,
        calendarColorsById: Map<String, String>,
        eventHighlights: TimedEventHighlightSet,
        timeFmt: SimpleDateFormat,
        tz: TimeZone,
        recordedTaskIds: MutableSet<String>
    ): HomeTimelineDayGroup {
        val allDayRows = dayEvents
            .filter { it.allDay }
            .map { evt ->
                val isMulti = CalendarDomainLogic.spansMultipleDays(evt, tz)
                val (attText, primaryLink) = buildEventInlineAttachment(evt, dataset)
                HomeTimelineRowModel.EventRow(
                    stableKey = "${dayKey}_evt_ad_${evt.id}",
                    event = evt,
                    timeLabel = "終日",
                    title = evt.title,
                    sortOrderMillis = dayStartMillis,
                    calendarColorHex = evt.gwsCalendarId?.let { calendarColorsById[it] },
                    isAllDay = true,
                    isMultiDay = isMulti,
                    inlineAttachmentText = attText,
                    primaryLinkedTarget = primaryLink
                )
            }

        val dayTasks = incompleteTasks.filter { taskDueDayStartMillis(it, tz) == dayStartMillis }
        val (timedTaskList, dateOnlyTaskList) = dayTasks.partition { isTaskTimed(it, tz) }

        val dateOnlyTaskRows = dateOnlyTaskList
            .sortedWith(compareBy<TaskItem> { priorityRank(it.priorityEnum) }.thenBy { it.title }.thenBy { it.id })
            .map { task ->
                recordedTaskIds += task.id
                buildTaskRow(
                    dayKey = dayKey,
                    task = task,
                    isTimed = false,
                    timeLabel = "期限",
                    sortOrderMillis = dayStartMillis,
                    subtasksCountByParent = subtasksCountByParent,
                    dataset = dataset
                )
            }

        val timedRows = ArrayList<HomeTimelineRowModel>(dayEvents.size + timedTaskList.size)
        for (evt in dayEvents) {
            if (evt.allDay) continue
            val isMulti = CalendarDomainLogic.spansMultipleDays(evt, tz)
            val (effStart, effEnd) = CalendarDomainLogic.effectiveInclusiveBounds(evt, tz)
            val clippedStart = effStart.coerceAtLeast(dayStartMillis)
            val label = when {
                effStart < dayStartMillis -> "〜${timeFmt.format(Date(effEnd))}"
                else -> "${timeFmt.format(Date(evt.startEpochMillis))}–${timeFmt.format(Date(evt.endEpochMillis))}"
            }
            val highlight = when {
                evt.id in eventHighlights.ongoingEventIds -> HomeTimedEventHighlight.ONGOING
                evt.id == eventHighlights.nextUpcomingEventId && effStart >= dayStartMillis -> HomeTimedEventHighlight.NEXT_UPCOMING
                else -> HomeTimedEventHighlight.NONE
            }
            val (attText, primaryLink) = buildEventInlineAttachment(evt, dataset)
            timedRows += HomeTimelineRowModel.EventRow(
                stableKey = "${dayKey}_evt_tm_${evt.id}",
                event = evt,
                timeLabel = label,
                title = evt.title,
                sortOrderMillis = clippedStart,
                calendarColorHex = evt.gwsCalendarId?.let { calendarColorsById[it] },
                isAllDay = false,
                isMultiDay = isMulti,
                inlineAttachmentText = attText,
                primaryLinkedTarget = primaryLink,
                timedHighlight = highlight
            )
        }
        for (task in timedTaskList) {
            recordedTaskIds += task.id
            val dueMs = task.dueEpochMillis ?: dayStartMillis
            timedRows += buildTaskRow(
                dayKey = dayKey,
                task = task,
                isTimed = true,
                timeLabel = timeFmt.format(Date(dueMs)),
                sortOrderMillis = dueMs,
                subtasksCountByParent = subtasksCountByParent,
                dataset = dataset
            )
        }

        val mergedTimed = timedRows.sortedWith(
            compareBy<HomeTimelineRowModel> { it.sortOrderMillis }
                .thenBy { if (it is HomeTimelineRowModel.EventRow) 0 else 1 }
                .thenBy { it.title }
                .thenBy { it.stableKey }
        )

        return HomeTimelineDayGroup(
            dayKey = dayKey,
            dayStartMillis = dayStartMillis,
            dayHeaderLabel = dayHeaderLabel,
            isToday = isToday,
            isAnchorDay = isAnchorDay,
            workingLocationLabel = workingLocationLabel,
            holidayLabel = holidayLabel,
            allDayEvents = allDayRows,
            dateOnlyDueTasks = dateOnlyTaskRows,
            timedEntries = mergedTimed
        )
    }

    private fun buildTaskRow(
        dayKey: String,
        task: TaskItem,
        isTimed: Boolean,
        timeLabel: String,
        sortOrderMillis: Long,
        subtasksCountByParent: Map<String, Pair<Int, Int>>,
        dataset: CanonicalCalendarDataset
    ): HomeTimelineRowModel.TaskRow {
        val subProg = subtasksCountByParent[task.id]
        val (attText, primaryLink) = buildTaskInlineAttachment(task, dataset)
        return HomeTimelineRowModel.TaskRow(
            stableKey = "${dayKey}_task_${task.id}",
            task = task,
            timeLabel = timeLabel,
            title = task.title,
            sortOrderMillis = sortOrderMillis,
            isTimed = isTimed,
            priorityLabel = if (task.priorityEnum == TaskPriority.HIGH) "高" else null,
            subtaskProgressLabel = subProg?.let { "${it.first}/${it.second}" },
            isRecurring = task.isRecurringActive,
            inlineAttachmentText = attText,
            primaryLinkedTarget = primaryLink
        )
    }

    private fun buildEventInlineAttachment(
        event: ScheduleEvent,
        dataset: CanonicalCalendarDataset
    ): Pair<String?, LinkedItemSummary?> {
        val linked = dataset.linkedItemsByEventId[event.id].orEmpty()
        return buildInlineAttachment(
            locationName = event.locationName,
            linkedItems = linked
        )
    }

    private fun buildTaskInlineAttachment(
        task: TaskItem,
        dataset: CanonicalCalendarDataset
    ): Pair<String?, LinkedItemSummary?> {
        val linked = dataset.linkedItemsByTaskId[task.id].orEmpty()
        return buildInlineAttachment(
            locationName = task.locationName,
            linkedItems = linked
        )
    }

    private fun buildInlineAttachment(
        locationName: String?,
        linkedItems: List<LinkedItemSummary>
    ): Pair<String?, LinkedItemSummary?> {
        val labels = mutableListOf<String>()
        val noteLinks = linkedItems.filter { it.entityType == EntityType.NOTE }
        val placeLinks = linkedItems.filter { it.entityType == EntityType.PLACE }

        noteLinks.forEach { labels += it.title }
        locationName?.trim()?.takeIf { it.isNotEmpty() }?.let { labels += it }
        placeLinks.forEach { labels += it.title }

        val summary = formatCollapsedAttachments(labels)
        val primaryTarget = noteLinks.firstOrNull() ?: placeLinks.firstOrNull() ?: linkedItems.firstOrNull()
        return summary to primaryTarget
    }

    private fun countUniquePlacesForDay(
        dayEvents: List<ScheduleEvent>,
        dayDueTasks: List<TaskItem>,
        dayWorkingLocationLabel: String?,
        dataset: CanonicalCalendarDataset
    ): Int {
        val uniqueKeys = HashSet<String>()

        fun addPlaceRef(placeId: String?, locationName: String?) {
            val trimmedName = locationName?.trim()?.takeIf { it.isNotEmpty() }
            if (trimmedName != null) {
                uniqueKeys += "name:${trimmedName.lowercase(Locale.ROOT)}"
                return
            }
            val pid = placeId?.trim()?.takeIf { it.isNotEmpty() } ?: return
            val knownName = dataset.placesById[pid]?.name?.trim()?.takeIf { it.isNotEmpty() }
            uniqueKeys += if (knownName != null) {
                "name:${knownName.lowercase(Locale.ROOT)}"
            } else {
                "id:$pid"
            }
        }

        for (evt in dayEvents) {
            addPlaceRef(evt.placeId, evt.locationName)
            dataset.linkedItemsByEventId[evt.id].orEmpty()
                .filter { it.entityType == EntityType.PLACE }
                .forEach { addPlaceRef(it.entityId, it.title) }
        }
        for (task in dayDueTasks) {
            addPlaceRef(task.placeId, task.locationName)
            dataset.linkedItemsByTaskId[task.id].orEmpty()
                .filter { it.entityType == EntityType.PLACE }
                .forEach { addPlaceRef(it.entityId, it.title) }
        }
        dayWorkingLocationLabel?.trim()?.takeIf { it.isNotEmpty() }?.let { wl ->
            uniqueKeys += "name:${wl.lowercase(Locale.ROOT)}"
        }
        return uniqueKeys.size
    }

    private fun toHomeTaskDisplayModel(
        task: TaskItem,
        subtasksCountByParent: Map<String, Pair<Int, Int>>,
        todayStart: Long,
        dateFmt: SimpleDateFormat,
        tz: TimeZone
    ): HomeTaskDisplayModel {
        val dueDay = taskDueDayStartMillis(task, tz)
        val subProg = subtasksCountByParent[task.id]
        return HomeTaskDisplayModel(
            stableKey = "home_task_${task.id}",
            task = task,
            dueLabel = dueDay?.let { dateFmt.format(Date(it)) },
            isOverdue = dueDay != null && dueDay < todayStart,
            priorityLabel = if (task.priorityEnum == TaskPriority.HIGH) "高" else null,
            subtaskProgressLabel = subProg?.let { "${it.first}/${it.second}" },
            isRecurring = task.isRecurringActive
        )
    }

    private fun noteTimestampMillis(note: NoteItem): Long =
        note.v2Meta?.modifiedEpochMillis
            ?: note.fileMeta?.modifiedEpochMillis
            ?: (note.updatedAt ?: note.createdAt)?.toDate()?.time
            ?: 0L

    private fun priorityRank(priority: TaskPriority): Int = when (priority) {
        TaskPriority.HIGH -> 0
        TaskPriority.MEDIUM -> 1
        TaskPriority.LOW -> 2
    }
}
