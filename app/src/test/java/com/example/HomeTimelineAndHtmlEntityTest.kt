package com.example

import com.example.data.gws.GwsDiffEngine
import com.example.data.gws.GwsDriveChangesResponse
import com.example.data.gws.GwsDriveFileDto
import com.example.data.gws.InMemoryGwsSyncStateStore
import com.example.model.CalendarDisplayCache
import com.example.model.DocBlockType
import com.example.model.DocumentHtmlCodec
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.HolidayDayEntry
import com.example.model.HomeHubLayoutSpec
import com.example.model.HomeSwipeDirection
import com.example.model.HomeSwipeNavigationLogic
import com.example.model.HomeTimelineBuilder
import com.example.model.HomeTimelineRowModel
import com.example.model.HtmlEntityDecoder
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskItem
import com.google.firebase.Timestamp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

class HomeTimelineAndHtmlEntityTest {

    private val jst: TimeZone = TimeZone.getTimeZone("Asia/Tokyo")

    private fun jstMillis(year: Int, monthOneBased: Int, day: Int, hour: Int = 0, minute: Int = 0): Long {
        return Calendar.getInstance(jst).apply {
            set(year, monthOneBased - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun utcMidnightMillis(year: Int, monthOneBased: Int, day: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(year, monthOneBased - 1, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // --- 1. HOME UNIFIED TIMELINE & 4-BOX SUMMARIES ---

    @Test
    fun homeTimeline_ordersAllDayThenDateOnlyDueThenChronologicalTimed_excludesCompletedAndDuplicates() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { jst })
        val now = jstMillis(2026, 12, 16, 10, 0)
        val todayMidnight = jstMillis(2026, 12, 16, 0, 0)
        val tomorrowMidnight = jstMillis(2026, 12, 17, 0, 0)

        val events = listOf(
            // Today workingLocation -> goes to topStrip, NEVER normal timeline or event count
            ScheduleEvent(
                id = "wl_today",
                title = "Home",
                startEpochMillis = todayMidnight,
                endEpochMillis = tomorrowMidnight,
                allDay = true,
                eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
                workingLocationType = ScheduleEvent.WL_TYPE_HOME_OFFICE
            ),
            // Today all-day regular event with location + 2 attached notes -> collapses to "Note A (+2件)"
            ScheduleEvent(
                id = "evt_allday",
                title = "Company Event",
                startEpochMillis = todayMidnight,
                endEpochMillis = tomorrowMidnight,
                allDay = true,
                locationName = "Hall Alpha"
            ),
            // Today morning timed event (11:00)
            ScheduleEvent(
                id = "evt_11",
                title = "Morning Sync",
                startEpochMillis = jstMillis(2026, 12, 16, 11, 0),
                endEpochMillis = jstMillis(2026, 12, 16, 12, 0),
                locationName = "Room 101"
            ),
            // Today afternoon timed event (15:00)
            ScheduleEvent(
                id = "evt_15",
                title = "Review Call",
                startEpochMillis = jstMillis(2026, 12, 16, 15, 0),
                endEpochMillis = jstMillis(2026, 12, 16, 16, 0)
            ),
            // Tomorrow timed event (09:30)
            ScheduleEvent(
                id = "evt_tmr_0930",
                title = "Tomorrow Briefing",
                startEpochMillis = jstMillis(2026, 12, 17, 9, 30),
                endEpochMillis = jstMillis(2026, 12, 17, 10, 30),
                locationName = "Tokyo Station"
            )
        )

        val tasks = listOf(
            // Completed today task -> MUST NOT appear anywhere
            TaskItem(
                id = "t_done",
                title = "Completed Today",
                completed = true,
                dueEpochMillis = todayMidnight
            ),
            // Today Google Tasks date-only task (UTC midnight!) -> under 期限 in JST Dec 16
            TaskItem(
                id = "t_today_gws",
                title = "GWS Date Only Today",
                completed = false,
                syncSource = SyncSource.GWS_TASKS.wireValue,
                dueEpochMillis = utcMidnightMillis(2026, 12, 16)
            ),
            // Today timed task (13:00) -> interleaved between 11:00 evt and 15:00 evt!
            TaskItem(
                id = "t_today_1300",
                title = "Submit Report",
                completed = false,
                dueEpochMillis = jstMillis(2026, 12, 16, 13, 0),
                locationName = "Desk"
            ),
            // Tomorrow date-only local task -> Tomorrow 期限
            TaskItem(
                id = "t_tmr_date",
                title = "Tomorrow Date Task",
                completed = false,
                dueEpochMillis = tomorrowMidnight
            ),
            // Overdue task (Dec 14) -> ONLY in overflow.overdueTasks
            TaskItem(
                id = "t_overdue",
                title = "Overdue Task",
                completed = false,
                dueEpochMillis = jstMillis(2026, 12, 14, 0, 0)
            ),
            // Undated task -> ONLY in overflow.undatedTasks
            TaskItem(
                id = "t_undated",
                title = "Undated Task",
                completed = false,
                dueEpochMillis = null
            )
        )

        val notes = listOf(
            NoteItem(
                id = "n_attached_1",
                title = "Note A",
                content = "<p>Attached 1</p>",
                updatedAt = Timestamp(Date(now - 3_600_000L))
            ),
            NoteItem(
                id = "n_attached_2",
                title = "Note B",
                content = "<p>Attached 2</p>",
                updatedAt = Timestamp(Date(now - 2L * 86_400_000L))
            ),
            NoteItem(
                id = "n_unattached_recent",
                title = "Standalone Recent Note",
                content = "<p>Free note</p>",
                updatedAt = Timestamp(Date(now - 86_400_000L))
            ),
            NoteItem(
                id = "n_unattached_old",
                title = "Older Free Note",
                content = "<p>10 days ago</p>",
                updatedAt = Timestamp(Date(now - 10L * 86_400_000L))
            )
        )

        val places = listOf(
            SavedPlace(id = "p_office", name = "Room 101"), // Same name as evt_11.locationName -> deduped
            SavedPlace(id = "p_unused", name = "Unused Distant Place") // Not today -> excluded from today map count
        )

        val links = listOf(
            EntityLink(
                id = "l1",
                sourceType = EntityType.EVENT.wireValue,
                sourceId = "evt_allday",
                targetType = EntityType.NOTE.wireValue,
                targetId = "n_attached_1"
            ),
            EntityLink(
                id = "l2",
                sourceType = EntityType.EVENT.wireValue,
                sourceId = "evt_allday",
                targetType = EntityType.NOTE.wireValue,
                targetId = "n_attached_2"
            ),
            EntityLink(
                id = "l3",
                sourceType = EntityType.EVENT.wireValue,
                sourceId = "evt_11",
                targetType = EntityType.PLACE.wireValue,
                targetId = "p_office"
            )
        )

        val holidays = mapOf("2026-12-16" to listOf(HolidayDayEntry("2026-12-16", "Sample Holiday")))

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = events,
            tasks = tasks,
            notes = notes,
            places = places,
            links = links,
            visibleCalendarIds = null
        )
        val hub = cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now)

        // 1. Top strip check
        assertEquals("自宅", hub.topStrip.workingLocationLabel)
        assertEquals("Sample Holiday", hub.topStrip.holidayLabel)
        assertEquals("次 11:00 Morning Sync", hub.topStrip.nextEventLabel)

        // 2. Today timeline ordering: All-day -> Date-only 期限 -> Timed merged [11:00 evt, 13:00 task, 15:00 evt]
        val todayGroup = hub.timelineDays[0]
        assertTrue(todayGroup.isToday)
        assertEquals(listOf("evt_allday"), todayGroup.allDayEvents.map { it.event.id })
        assertEquals(listOf("t_today_gws"), todayGroup.dateOnlyDueTasks.map { it.task.id })
        assertEquals(
            listOf("today_evt_tm_evt_11", "today_task_t_today_1300", "today_evt_tm_evt_15"),
            todayGroup.timedEntries.map { it.stableKey }
        )

        // Collapsed inline attachment: Note A + Note B + Hall Alpha -> "Note A (+2件)"
        assertEquals("Note A (+2件)", todayGroup.allDayEvents.first().inlineAttachmentText)
        assertEquals("Room 101", (todayGroup.timedEntries[0] as HomeTimelineRowModel.EventRow).inlineAttachmentText)
        assertEquals("Desk", (todayGroup.timedEntries[1] as HomeTimelineRowModel.TaskRow).inlineAttachmentText)

        // 3. Tomorrow timeline check
        val tomorrowGroup = hub.timelineDays[1]
        assertFalse(tomorrowGroup.isToday)
        assertEquals(listOf("t_tmr_date"), tomorrowGroup.dateOnlyDueTasks.map { it.task.id })
        assertEquals(listOf("tomorrow_evt_tm_evt_tmr_0930"), tomorrowGroup.timedEntries.map { it.stableKey })

        // 4. Zero duplicate tasks between timeline and bottom overflow
        val timelineTaskIds = hub.timelineDays
            .flatMap { day -> day.dateOnlyDueTasks + day.timedEntries.filterIsInstance<HomeTimelineRowModel.TaskRow>() }
            .map { it.task.id }
            .toSet()
        val overflowTaskIds = (hub.overflow.overdueTasks + hub.overflow.undatedTasks).map { it.task.id }.toSet()
        assertTrue(timelineTaskIds.intersect(overflowTaskIds).isEmpty())
        assertFalse("t_done" in timelineTaskIds)
        assertFalse("t_done" in overflowTaskIds)
        assertEquals(listOf("t_overdue"), hub.overflow.overdueTasks.map { it.task.id })
        assertEquals(listOf("t_undated"), hub.overflow.undatedTasks.map { it.task.id })

        // Unattached notes only (excludes n_attached_1, n_attached_2)
        assertEquals(listOf("n_unattached_recent", "n_unattached_old"), hub.overflow.unattachedRecentNotes.map { it.note.id })

        // 5. Bottom 4-box meaningful summaries:
        // Today unique places: Hall Alpha (evt_allday) + Room 101 (evt_11 & p_office deduped) + Desk (t_today_1300) + 自宅 (wl_today) = 4
        assertEquals("次 11:00", hub.bottomSummary.calendarSummaryText)
        assertEquals("超過1・今日2", hub.bottomSummary.tasksSummaryText)
        assertEquals("7日更新 3件", hub.bottomSummary.notesSummaryText) // n_attached_1, n_attached_2, n_unattached_recent
        assertEquals("今日の場所 4件", hub.bottomSummary.mapSummaryText)
    }

    @Test
    fun homeOverflow_collapsesCompletelyWhenEmpty_andBottomCalendarHandlesNoEventsToday() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { jst })
        val now = jstMillis(2026, 12, 16, 18, 0)
        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = emptyList(),
            tasks = listOf(
                TaskItem(id = "t1", title = "Due Today", dueEpochMillis = jstMillis(2026, 12, 16, 0, 0)),
                TaskItem(id = "t_done", title = "Done Overdue", completed = true, dueEpochMillis = jstMillis(2026, 12, 10, 0, 0))
            ),
            notes = emptyList(),
            places = listOf(SavedPlace(id = "p1", name = "Saved But Not Today")),
            links = emptyList(),
            visibleCalendarIds = null
        )
        val hub = cache.buildHomeHubModel(dataset, emptyMap(), emptyMap(), nowMillis = now)

        assertTrue(hub.overflow.isEmpty)
        assertNull(hub.topStrip.nextEventLabel)
        assertEquals("今日予定なし", hub.bottomSummary.calendarSummaryText)
        assertEquals("超過0・今日1", hub.bottomSummary.tasksSummaryText)
        assertEquals("7日更新 0件", hub.bottomSummary.notesSummaryText)
        assertEquals("今日の場所 0件", hub.bottomSummary.mapSummaryText)
        assertFalse(hub.topStrip.showTodayResetAction)
    }

    @Test
    fun homeTimelineSwipe_shiftsAnchorDayLeftForwardRightBack_updatesAnchorStripAndCalMap_keepsTasksNotesOverflowCurrentZeroDup() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { jst })
        val now = jstMillis(2026, 12, 16, 10, 0)
        val today = jstMillis(2026, 12, 16, 0, 0)
        val dec14 = HomeSwipeNavigationLogic.shiftAnchorDayMillis(today, -2, jst)
        val dec15 = HomeSwipeNavigationLogic.shiftAnchorDayMillis(today, -1, jst)
        val dec17 = HomeSwipeNavigationLogic.shiftAnchorDayMillis(today, 1, jst)
        val dec18 = HomeSwipeNavigationLogic.shiftAnchorDayMillis(today, 2, jst)

        val events = listOf(
            // Today workingLocation -> should appear on Day 2 header when viewing Dec 15..16
            ScheduleEvent(
                id = "wl_dec16",
                title = "Home",
                startEpochMillis = today,
                endEpochMillis = dec17,
                allDay = true,
                eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
                workingLocationType = ScheduleEvent.WL_TYPE_HOME_OFFICE
            ),
            // Tomorrow (Dec 17) workingLocation + timed event
            ScheduleEvent(
                id = "wl_dec17",
                title = "Office",
                startEpochMillis = dec17,
                endEpochMillis = dec18,
                allDay = true,
                eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
                workingLocationType = ScheduleEvent.WL_TYPE_OFFICE_LOCATION
            ),
            ScheduleEvent(
                id = "evt_dec17_0930",
                title = "Tomorrow Briefing",
                startEpochMillis = jstMillis(2026, 12, 17, 9, 30),
                endEpochMillis = jstMillis(2026, 12, 17, 10, 30),
                locationName = "Tokyo Station"
            ),
            // Dec 15 all-day only (no timed event -> non-today top strip nextEventLabel MUST stay null)
            ScheduleEvent(
                id = "evt_dec15_allday",
                title = "Yesterday Summit",
                startEpochMillis = dec15,
                endEpochMillis = today,
                allDay = true
            )
        )
        val tasks = listOf(
            TaskItem(
                id = "t_overdue_dec14",
                title = "Overdue From Dec 14",
                completed = false,
                dueEpochMillis = dec14
            ),
            TaskItem(
                id = "t_today",
                title = "Due Today",
                completed = false,
                dueEpochMillis = today
            ),
            TaskItem(
                id = "t_undated",
                title = "Someday",
                completed = false,
                dueEpochMillis = null
            )
        )
        val notes = listOf(
            NoteItem(
                id = "n_recent",
                title = "Free Note",
                content = "<p>Note body</p>",
                updatedAt = Timestamp(Date(now - 3_600_000L))
            )
        )
        val holidays = mapOf("2026-12-17" to listOf(HolidayDayEntry("2026-12-17", "Mock Holiday")))

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = events,
            tasks = tasks,
            notes = notes,
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )

        // 1. Default today (Dec 16..17): 今日 link hidden
        val hubToday = cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now, anchorDateMillis = today)
        assertTrue(hubToday.topStrip.isToday)
        assertFalse(hubToday.topStrip.showTodayResetAction)
        assertEquals("今日 12/16 (水)", hubToday.timelineDays[0].dayHeaderLabel)
        assertEquals("明日 12/17 (木)", hubToday.timelineDays[1].dayHeaderLabel)

        // 2. Left swipe (+1 day -> Dec 17..18): anchor strip/cal/map follow Dec 17; tasks/notes/overflow stay current
        val hubTomorrow = cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now, anchorDateMillis = dec17)
        assertFalse(hubTomorrow.topStrip.isToday)
        assertTrue(hubTomorrow.topStrip.showTodayResetAction)
        assertTrue(hubTomorrow.topStrip.dateWeekdayLabel.startsWith("2026.12.17"))
        assertEquals("オフィス", hubTomorrow.topStrip.workingLocationLabel)
        assertEquals("Mock Holiday", hubTomorrow.topStrip.holidayLabel)
        assertEquals("09:30 Tomorrow Briefing", hubTomorrow.topStrip.nextEventLabel)

        assertEquals(2, hubTomorrow.timelineDays.size)
        assertEquals("明日 12/17 (木)", hubTomorrow.timelineDays[0].dayHeaderLabel)
        assertEquals("12/18 (金)", hubTomorrow.timelineDays[1].dayHeaderLabel)
        assertTrue(hubTomorrow.timelineDays[1].isEmpty)

        // Calendar & Map follow anchor (Dec 17); Tasks & Notes remain current today status
        assertEquals("12/17 09:30", hubTomorrow.bottomSummary.calendarSummaryText)
        assertEquals("12/17 場所2件", hubTomorrow.bottomSummary.mapSummaryText) // Tokyo Station + オフィス
        assertEquals("超過1・今日1", hubTomorrow.bottomSummary.tasksSummaryText)
        assertEquals("7日更新 1件", hubTomorrow.bottomSummary.notesSummaryText)
        assertEquals(listOf("t_overdue_dec14"), hubTomorrow.overflow.overdueTasks.map { it.task.id })

        // 3. Another left swipe (+2 days -> Dec 18..19, empty days): no timed event -> nextEventLabel is null
        val hubPlus2 = cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now, anchorDateMillis = dec18)
        assertNull(hubPlus2.topStrip.nextEventLabel)
        assertEquals("12/18 なし", hubPlus2.bottomSummary.calendarSummaryText)
        assertEquals("12/18 場所0件", hubPlus2.bottomSummary.mapSummaryText)
        assertTrue(hubPlus2.timelineDays[0].isEmpty)
        assertTrue(hubPlus2.timelineDays[1].isEmpty)

        // 4. Right swipe from today (-1 day -> Dec 15..16): all-day only -> nextEventLabel stays null; Day 2 is Today
        val hubYesterday = cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now, anchorDateMillis = dec15)
        assertTrue(hubYesterday.topStrip.dateWeekdayLabel.startsWith("2026.12.15"))
        assertNull(hubYesterday.topStrip.nextEventLabel)
        assertEquals("12/15 終日", hubYesterday.bottomSummary.calendarSummaryText)
        assertEquals("昨日 12/15 (火)", hubYesterday.timelineDays[0].dayHeaderLabel)
        assertTrue(hubYesterday.timelineDays[0].isAnchorDay)
        assertEquals("今日 12/16 (水)", hubYesterday.timelineDays[1].dayHeaderLabel)
        assertTrue(hubYesterday.timelineDays[1].isToday)
        assertFalse(hubYesterday.timelineDays[1].isAnchorDay)
        assertEquals("自宅", hubYesterday.timelineDays[1].workingLocationLabel)
        // t_today is now in Day 2 timeline; t_overdue_dec14 still only in overflow
        assertEquals(listOf("t_overdue_dec14"), hubYesterday.overflow.overdueTasks.map { it.task.id })

        // 5. Right swipe further to Dec 14..15: t_overdue_dec14 enters Day 1 timeline -> MUST NOT duplicate in overflow!
        val hubDec14 = cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now, anchorDateMillis = dec14)
        assertEquals(listOf("t_overdue_dec14"), hubDec14.timelineDays[0].dateOnlyDueTasks.map { it.task.id })
        assertTrue(hubDec14.overflow.overdueTasks.isEmpty())
        assertEquals(listOf("t_undated"), hubDec14.overflow.undatedTasks.map { it.task.id })
        // Tasks bottom summary still reflects real current state ("超過1・今日1")
        assertEquals("超過1・今日1", hubDec14.bottomSummary.tasksSummaryText)

        // 6. Revisiting Dec 17 hits homeHubCache without rebuilding CanonicalCalendarDataset
        val statsBeforeHit = cache.stats()
        cache.buildHomeHubModel(dataset, emptyMap(), holidays, nowMillis = now, anchorDateMillis = dec17)
        val statsAfterHit = cache.stats()
        assertEquals(statsBeforeHit.canonicalBuildCount, statsAfterHit.canonicalBuildCount)
        assertEquals(statsBeforeHit.rangeCacheHitCount + 1, statsAfterHit.rangeCacheHitCount)
    }

    @Test
    fun homeSwipeNavigationLogic_distinguishesHorizontalSwipeFromVerticalScrollSubThresholdAndEdgeBack() {
        val threshold = 120f
        val edgeGuard = 48f
        val width = 1080f

        // Left swipe -> next day (+1d)
        assertEquals(
            HomeSwipeDirection.LEFT_NEXT_DAY,
            HomeSwipeNavigationLogic.evaluateSwipeGesture(
                startX = 600f,
                containerWidthPx = width,
                totalDx = -160f,
                totalDy = 20f,
                thresholdPx = threshold,
                edgeGuardPx = edgeGuard
            )
        )
        // Right swipe -> previous day (-1d)
        assertEquals(
            HomeSwipeDirection.RIGHT_PREVIOUS_DAY,
            HomeSwipeNavigationLogic.evaluateSwipeGesture(
                startX = 300f,
                containerWidthPx = width,
                totalDx = 160f,
                totalDy = -25f,
                thresholdPx = threshold,
                edgeGuardPx = edgeGuard
            )
        )
        // Sub-threshold ignored
        assertEquals(
            HomeSwipeDirection.NONE,
            HomeSwipeNavigationLogic.evaluateSwipeGesture(
                startX = 500f,
                containerWidthPx = width,
                totalDx = -90f,
                totalDy = 5f,
                thresholdPx = threshold,
                edgeGuardPx = edgeGuard
            )
        )
        // Vertically biased scroll ignored
        assertEquals(
            HomeSwipeDirection.NONE,
            HomeSwipeNavigationLogic.evaluateSwipeGesture(
                startX = 500f,
                containerWidthPx = width,
                totalDx = -150f,
                totalDy = 130f,
                thresholdPx = threshold,
                edgeGuardPx = edgeGuard
            )
        )
        // Left & right Android system edge-back zones ignored
        assertEquals(
            HomeSwipeDirection.NONE,
            HomeSwipeNavigationLogic.evaluateSwipeGesture(
                startX = 20f,
                containerWidthPx = width,
                totalDx = 200f,
                totalDy = 0f,
                thresholdPx = threshold,
                edgeGuardPx = edgeGuard
            )
        )
        assertEquals(
            HomeSwipeDirection.NONE,
            HomeSwipeNavigationLogic.evaluateSwipeGesture(
                startX = 1055f,
                containerWidthPx = width,
                totalDx = -200f,
                totalDy = 0f,
                thresholdPx = threshold,
                edgeGuardPx = edgeGuard
            )
        )
    }

    @Test
    fun homeHubLayoutSpec_keepsTopStripHeightAndTimelineStartYIdenticalAcrossTodayAndNonToday() {
        // Accessible tap target >= 48dp fits inside the fixed top strip height
        assertTrue(HomeHubLayoutSpec.RESET_BUTTON_MIN_TOUCH_DP >= 48)
        assertEquals(HomeHubLayoutSpec.TOP_STRIP_HEIGHT_DP, HomeHubLayoutSpec.RESET_BUTTON_MIN_TOUCH_DP)

        for (isCompact in listOf(false, true)) {
            for (needsReauth in listOf(false, true)) {
                val todayStripHeight = HomeHubLayoutSpec.topStripHeightDp(
                    showTodayResetAction = false,
                    needsReauth = needsReauth
                )
                val nonTodayStripHeight = HomeHubLayoutSpec.topStripHeightDp(
                    showTodayResetAction = true,
                    needsReauth = needsReauth
                )
                assertEquals(todayStripHeight, nonTodayStripHeight)
                assertEquals(48, todayStripHeight)

                val todayTimelineY = HomeHubLayoutSpec.timelineTopYDp(
                    isCompactHeight = isCompact,
                    showTodayResetAction = false,
                    needsReauth = needsReauth
                )
                val nonTodayTimelineY = HomeHubLayoutSpec.timelineTopYDp(
                    isCompactHeight = isCompact,
                    showTodayResetAction = true,
                    needsReauth = needsReauth
                )
                assertEquals(todayTimelineY, nonTodayTimelineY)
            }
        }

        // Verify with synthetic fake data for today vs non-today with long location/holiday/event strings
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 8, timeZoneProvider = { jst })
        val now = jstMillis(2026, 12, 16, 9, 0)
        val today = jstMillis(2026, 12, 16, 0, 0)
        val tomorrow = HomeSwipeNavigationLogic.shiftAnchorDayMillis(today, 1, jst)
        val dayAfter = HomeSwipeNavigationLogic.shiftAnchorDayMillis(today, 2, jst)

        val fakeEvents = listOf(
            ScheduleEvent(
                id = "fake_wl",
                title = "Satellite Workspace Very Long Location Name",
                startEpochMillis = tomorrow,
                endEpochMillis = dayAfter,
                allDay = true,
                eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
                workingLocationType = ScheduleEvent.WL_TYPE_CUSTOM_LOCATION
            ),
            ScheduleEvent(
                id = "fake_evt",
                title = "Long Synthetic Planning Review Meeting Title That Would Truncate",
                startEpochMillis = jstMillis(2026, 12, 17, 10, 0),
                endEpochMillis = jstMillis(2026, 12, 17, 11, 0)
            )
        )
        val fakeHolidays = mapOf(
            "2026-12-17" to listOf(HolidayDayEntry("2026-12-17", "Synthetic Observed National Holiday Name"))
        )
        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = fakeEvents,
            tasks = emptyList(),
            notes = emptyList(),
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )

        val todayModel = cache.buildHomeHubModel(dataset, emptyMap(), fakeHolidays, nowMillis = now, anchorDateMillis = today)
        val nonTodayModel = cache.buildHomeHubModel(dataset, emptyMap(), fakeHolidays, nowMillis = now, anchorDateMillis = tomorrow)

        assertFalse(todayModel.topStrip.showTodayResetAction)
        assertTrue(nonTodayModel.topStrip.showTodayResetAction)
        assertEquals(
            HomeHubLayoutSpec.timelineTopYDp(false, todayModel.topStrip.showTodayResetAction, false),
            HomeHubLayoutSpec.timelineTopYDp(false, nonTodayModel.topStrip.showTodayResetAction, false)
        )
    }

    // --- 2. HTML CHARACTER REFERENCE DECODING & SCOPED DRIVE REPAIR ---

    @Test
    fun htmlEntityDecoder_decodesDecimalHexAndNamed_strictlyOnce_withoutDoubleDecoding() {
        // Decimal numeric Japanese ("スケジュール")
        assertEquals(
            "スケジュール",
            HtmlEntityDecoder.decodeHtmlEntitiesOnce("&#12473;&#12465;&#12472;&#12517;&#12540;&#12523;")
        )
        // Hex numeric lowercase & uppercase + supplementary emoji
        assertEquals(
            "スケジュール 📅",
            HtmlEntityDecoder.decodeHtmlEntitiesOnce("&#x30B9;&#X30B1;&#x30B8;&#x30E5;&#x30FC;&#x30EB; &#x1F4C5;")
        )
        // Named entities
        assertEquals(
            "A & B <C> \"D\" 'E' — F … ¥100",
            HtmlEntityDecoder.decodeHtmlEntitiesOnce("A &amp; B &lt;C&gt; &quot;D&quot; &apos;E&apos; &mdash; F &hellip; &yen;100")
        )
        // CRITICAL: strict single-pass -> NEVER double-decodes "&amp;lt;" into "<" or "&amp;#12473;" into "ス"
        assertEquals("&lt;tag&gt;", HtmlEntityDecoder.decodeHtmlEntitiesOnce("&amp;lt;tag&amp;gt;"))
        assertEquals("&#12473;", HtmlEntityDecoder.decodeHtmlEntitiesOnce("&amp;#12473;"))
        assertEquals("&amp;", HtmlEntityDecoder.decodeHtmlEntitiesOnce("&amp;amp;"))
    }

    @Test
    fun documentHtmlCodec_preservesGoogleDocsFormattingAndListsWithNumericEntities() {
        val exportedGoogleDocHtml = """
            <html><body>
            <h2>&#12511;&#12540;&#12486;&#12451;&#12531;&#12464;</h2>
            <p>&#12473;&#12465;&#12472;&#12517;&#12540;&#12523;&nbsp;&mdash;&nbsp;&#x78BA;&#x8A8D; &amp; &lt;memo&gt;</p>
            <ul>
              <li>&#x9805;&#x76EE;1</li>
              <li><strong>&#38917;&#30446;2</strong></li>
            </ul>
            </body></html>
        """.trimIndent()

        val parsed = DocumentHtmlCodec.fromDriveHtml(exportedGoogleDocHtml)
        val lines = parsed.text.split("\n")
        assertEquals("ミーティング", lines[0])
        assertEquals("スケジュール — 確認 & <memo>", lines[1])
        assertEquals("項目1", lines[2])
        assertEquals("項目2", lines[3])
        assertEquals(DocBlockType.HEADING, parsed.lineBlocks[0])
        assertEquals(DocBlockType.BULLET, parsed.lineBlocks[2])
        assertEquals(DocBlockType.BULLET, parsed.lineBlocks[3])

        // Round-trip toHtml -> fromHtml preserves clean text and never double-decodes "<memo>"
        val savedHtml = DocumentHtmlCodec.toHtml(parsed)
        assertFalse(savedHtml.contains("&#12473;"))
        val reopened = DocumentHtmlCodec.fromHtml(savedHtml)
        assertEquals(parsed.text, reopened.text)
    }

    @Test
    fun legacyDriveNoteRepair_fixesPersistedEntitiesOnlyForDriveDocuments_andPreservesUserPlainAndMarkdown() {
        // Legacy v8/v9 synced Google Doc stored in Firestore/cache with double-escaped numeric entities
        val legacyDriveDoc = NoteItem(
            id = "drv_doc_1",
            title = "会議メモ",
            content = "<p>&amp;#12473;&amp;#12465;&amp;#12472;&amp;#12517;&amp;#12540;&amp;#12523;</p><ul><li>&amp;#x9805;&amp;#x76EE;A</li></ul>",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "gfile_1",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        assertEquals("スケジュール 項目A", legacyDriveDoc.plainPreviewText(100))

        val normalized = HtmlEntityDecoder.normalizeDriveNoteOnRead(legacyDriveDoc)
        val reopened = DocumentHtmlCodec.fromHtml(normalized.content)
        assertEquals("スケジュール\n項目A", reopened.text)
        assertEquals(DocBlockType.BULLET, reopened.lineBlocks[1])

        // Local user plain-text & Drive Markdown notes containing literal "&amp;lt;" or "&#12473;" MUST NOT be mutated
        val localPlain = NoteItem(
            id = "loc_txt",
            title = "Tech Note",
            content = "HTML example: &#12473; and &amp;lt;div&amp;gt;",
            syncSource = SyncSource.LOCAL.wireValue,
            gwsMimeType = NoteFormat.PLAIN_TEXT_MIME
        )
        assertEquals(localPlain, HtmlEntityDecoder.normalizeDriveNoteOnRead(localPlain))
        assertTrue(localPlain.plainPreviewText(200).contains("&#12473;"))

        val driveMarkdown = NoteItem(
            id = "drv_md",
            title = "README.md",
            content = "# Code\nLiteral `&#12473;` example",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "gfile_md",
            gwsMimeType = NoteFormat.MARKDOWN_MIME
        )
        assertEquals(driveMarkdown, HtmlEntityDecoder.normalizeDriveNoteOnRead(driveMarkdown))
        assertTrue(driveMarkdown.plainPreviewText(200).contains("&#12473;"))
    }

    @Test
    fun driveIncrementalSync_reFetchesUnchangedFingerprintDocWhenLegacyNumericEntityArtifactsPresent() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        store.setDrivePageToken(userId, "tok_1")
        val existingDoc = NoteItem(
            id = "doc_1",
            userId = userId,
            title = "Doc",
            content = "<p>&amp;#12473;&amp;#12465;</p>",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "f_doc",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        val sameFp = "2026-12-16T01:00:00Z|0|Doc|${NoteFormat.GOOGLE_DOC_MIME}|"
        store.setFingerprints(userId, "drive", mapOf("f_doc" to sameFp))

        var downloadCalls = 0
        val saved = mutableListOf<NoteItem>()
        val metrics = GwsDiffEngine.syncDriveIncremental(
            userId = userId,
            existingNotes = listOf(existingDoc),
            syncStateStore = store,
            fetchStartPageToken = { "tok_2" },
            fetchChangesPage = {
                GwsDriveChangesResponse(
                    changes = listOf(
                        com.example.data.gws.GwsDriveChangeDto(
                            fileId = "f_doc",
                            removed = false,
                            file = GwsDriveFileDto(
                                id = "f_doc",
                                name = "Doc",
                                mimeType = NoteFormat.GOOGLE_DOC_MIME,
                                modifiedTime = "2026-12-16T01:00:00Z",
                                size = "0"
                            )
                        )
                    ),
                    newStartPageToken = "tok_2"
                )
            },
            fetchInitialFiles = { emptyList() },
            resolveTextContent = { _, _, _ ->
                downloadCalls++
                val parsed = DocumentHtmlCodec.fromDriveHtml("<p>&#12473;&#12465;</p>")
                DocumentHtmlCodec.toHtml(parsed)
            },
            commitNotesBatch = { upserts, _ ->
                saved += upserts.map { it.first }
                Result.success(upserts.size)
            }
        )

        assertEquals(1, downloadCalls)
        assertEquals(1, metrics.upsertedCount)
        assertEquals("<p>スケ</p>", saved.single().content)
    }
}
