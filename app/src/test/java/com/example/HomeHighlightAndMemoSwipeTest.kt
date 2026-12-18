package com.example

import androidx.compose.ui.graphics.luminance
import com.example.model.AppThemeId
import com.example.model.CalendarDisplayCache
import com.example.model.HomeEventHighlightLogic
import com.example.model.HomeTimedEventHighlight
import com.example.model.HomeTimelineRowModel
import com.example.model.NoteCategorySwipeOutcome
import com.example.model.NoteDomainLogic
import com.example.model.NoteFilterCategory
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.example.ui.theme.resolveHomeEventRowPalette
import com.example.ui.theme.themeColorSchemeFor
import com.example.ui.theme.themeSemanticColorsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class HomeHighlightAndMemoSwipeTest {

    private val jst: TimeZone = TimeZone.getTimeZone("Asia/Tokyo")

    private fun jstMillis(year: Int, monthOneBased: Int, day: Int, hour: Int, minute: Int = 0): Long {
        return Calendar.getInstance(jst).apply {
            set(year, monthOneBased - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun timedEvent(
        id: String,
        title: String,
        startHour: Int,
        endHour: Int,
        day: Int = 18,
        startMinute: Int = 0,
        endMinute: Int = 0
    ): ScheduleEvent = ScheduleEvent(
        id = id,
        title = title,
        startEpochMillis = jstMillis(2026, 12, day, startHour, startMinute),
        endEpochMillis = jstMillis(2026, 12, day, endHour, endMinute),
        allDay = false
    )

    private fun buildHubEventHighlightMap(
        events: List<ScheduleEvent>,
        nowMillis: Long
    ): Map<String, List<HomeTimedEventHighlight>> {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 8, timeZoneProvider = { jst })
        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = events,
            tasks = listOf(
                TaskItem(
                    id = "t_timed_same_window",
                    title = "Fictional Timed Task",
                    dueEpochMillis = jstMillis(2026, 12, 18, 10, 30)
                )
            ),
            notes = emptyList(),
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )
        val hub = cache.buildHomeHubModel(dataset, emptyMap(), emptyMap(), nowMillis = nowMillis)
        return hub.timelineDays
            .flatMap { day -> day.allDayEvents + day.timedEntries.filterIsInstance<HomeTimelineRowModel.EventRow>() }
            .groupBy({ it.event.id }, { it.timedHighlight })
    }

    @Test
    fun homeHighlight_withOngoingAndNextUpcomingToday_highlightsBothSimultaneously() {
        val now = jstMillis(2026, 12, 18, 10, 30)
        val events = listOf(
            // Past today
            timedEvent("evt_past", "Past Briefing", 8, 9),
            // Ongoing right now (10:00..11:00)
            timedEvent("evt_ongoing", "Active Sprint Review", 10, 11),
            // Nearest upcoming today (11:30..12:30)
            timedEvent("evt_next_today", "Client Sync", 11, 12, startMinute = 30, endMinute = 30),
            // Later upcoming today (15:00..16:00)
            timedEvent("evt_later_today", "Later Planning", 15, 16),
            // Tomorrow timed (09:00..10:00) -> NOT next because Today has 11:30
            timedEvent("evt_tmr", "Tomorrow Standup", 9, 10, day = 19)
        )

        val highlights = buildHubEventHighlightMap(events, now)
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlights["evt_past"])
        assertEquals(listOf(HomeTimedEventHighlight.ONGOING), highlights["evt_ongoing"])
        assertEquals(listOf(HomeTimedEventHighlight.NEXT_UPCOMING), highlights["evt_next_today"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlights["evt_later_today"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlights["evt_tmr"])
    }

    @Test
    fun homeHighlight_withOngoingTodayAndNextUpcomingTomorrow_highlightsBothAcrossDayBoundary() {
        val now = jstMillis(2026, 12, 18, 17, 15)
        val events = listOf(
            // Ongoing right now (17:00..18:00), nothing left today afterwards
            timedEvent("evt_ongoing_late", "Evening Retrospective", 17, 18),
            // Tomorrow earliest timed (09:00..10:00) -> nearest upcoming across today..tomorrow
            timedEvent("evt_tmr_first", "Tomorrow Kickoff", 9, 10, day = 19),
            // Tomorrow later timed (13:00..14:00) -> NONE
            timedEvent("evt_tmr_second", "Tomorrow Workshop", 13, 14, day = 19)
        )

        val highlights = buildHubEventHighlightMap(events, now)
        assertEquals(listOf(HomeTimedEventHighlight.ONGOING), highlights["evt_ongoing_late"])
        assertEquals(listOf(HomeTimedEventHighlight.NEXT_UPCOMING), highlights["evt_tmr_first"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlights["evt_tmr_second"])
    }

    @Test
    fun homeHighlight_withNoOngoing_selectsSingleNextTodayOrTomorrowAndIgnoresAllDayAndWorkingLocation() {
        val now = jstMillis(2026, 12, 18, 10, 0)
        val todayMidnight = jstMillis(2026, 12, 18, 0, 0)
        val tmrMidnight = jstMillis(2026, 12, 19, 0, 0)

        // Case A: no ongoing, nearest upcoming is Today (with tie on startEpochMillis -> only 1 highlighted)
        val todayUpcomingEvents = listOf(
            ScheduleEvent(
                id = "wl_today",
                title = "Home",
                startEpochMillis = todayMidnight,
                endEpochMillis = tmrMidnight,
                allDay = true,
                eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
                workingLocationType = ScheduleEvent.WL_TYPE_HOME_OFFICE
            ),
            ScheduleEvent(
                id = "allday_today",
                title = "All-Day Event",
                startEpochMillis = todayMidnight,
                endEpochMillis = tmrMidnight,
                allDay = true
            ),
            timedEvent("evt_past", "Finished Early", 8, 9),
            timedEvent("evt_next_a", "Alpha Call", 12, 13),
            timedEvent("evt_next_b", "Beta Call", 12, 13),
            timedEvent("evt_tmr", "Tomorrow Briefing", 9, 10, day = 19)
        )
        val highlightsToday = buildHubEventHighlightMap(todayUpcomingEvents, now)
        assertNull(highlightsToday["wl_today"]) // workingLocation stays out of timeline rows
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlightsToday["allday_today"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlightsToday["evt_past"])
        assertEquals(listOf(HomeTimedEventHighlight.NEXT_UPCOMING), highlightsToday["evt_next_a"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlightsToday["evt_next_b"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlightsToday["evt_tmr"])

        // Case B: no ongoing, no remaining Today events, nearest upcoming is Tomorrow
        val tomorrowOnlyEvents = listOf(
            timedEvent("evt_past_1", "Morning Checkin", 9, 10),
            ScheduleEvent(
                id = "evt_tmr_overnight",
                title = "Night Shift Prep",
                startEpochMillis = jstMillis(2026, 12, 19, 22, 0),
                endEpochMillis = jstMillis(2026, 12, 20, 2, 0),
                allDay = false
            ),
            timedEvent("evt_tmr_morning", "Tomorrow First", 9, 10, day = 19)
        )
        val highlightsTomorrow = buildHubEventHighlightMap(tomorrowOnlyEvents, jstMillis(2026, 12, 18, 19, 0))
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlightsTomorrow["evt_past_1"])
        assertEquals(listOf(HomeTimedEventHighlight.NEXT_UPCOMING), highlightsTomorrow["evt_tmr_morning"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), highlightsTomorrow["evt_tmr_overnight"])
    }

    @Test
    fun homeHighlight_withNoEligibleTargetsAndBoundaryTimestamps_behavesStrictly() {
        val now = jstMillis(2026, 12, 18, 14, 0)
        val todayMidnight = jstMillis(2026, 12, 18, 0, 0)
        val tmrMidnight = jstMillis(2026, 12, 19, 0, 0)

        // Only ended event (end == now -> NOT ongoing), all-day, and workingLocation -> zero highlights
        val noTargets = listOf(
            ScheduleEvent(
                id = "wl_only",
                title = "Office",
                startEpochMillis = todayMidnight,
                endEpochMillis = tmrMidnight,
                allDay = true,
                eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
                workingLocationType = ScheduleEvent.WL_TYPE_OFFICE_LOCATION
            ),
            ScheduleEvent(
                id = "allday_only",
                title = "Company Holiday Prep",
                startEpochMillis = todayMidnight,
                endEpochMillis = tmrMidnight,
                allDay = true
            ),
            timedEvent("evt_ended_exactly_now", "Ended At 14:00", 13, 14)
        )
        val emptyHighlight = HomeEventHighlightLogic.resolve(emptyList(), now)
        assertTrue(emptyHighlight.ongoingEventIds.isEmpty())
        assertNull(emptyHighlight.nextUpcomingEventId)

        val resolvedNoTarget = HomeEventHighlightLogic.resolve(noTargets, now)
        assertTrue(resolvedNoTarget.ongoingEventIds.isEmpty())
        assertNull(resolvedNoTarget.nextUpcomingEventId)

        val timelineMap = buildHubEventHighlightMap(noTargets, now)
        assertEquals(listOf(HomeTimedEventHighlight.NONE), timelineMap["allday_only"])
        assertEquals(listOf(HomeTimedEventHighlight.NONE), timelineMap["evt_ended_exactly_now"])

        // Exact start boundary: start == nowMillis -> ONGOING, NOT NEXT_UPCOMING
        val startsExactlyNow = timedEvent("evt_start_now", "Starts At 14:00", 14, 15)
        val futureNext = timedEvent("evt_after", "Starts At 16:00", 16, 17)
        val resolvedBoundary = HomeEventHighlightLogic.resolve(listOf(startsExactlyNow, futureNext), now)
        assertEquals(setOf("evt_start_now"), resolvedBoundary.ongoingEventIds)
        assertEquals("evt_after", resolvedBoundary.nextUpcomingEventId)

        // Multi-day overnight upcoming event highlights strictly its start-day row only
        val overnightTomorrow = ScheduleEvent(
            id = "evt_overnight_start",
            title = "Late Night Launch",
            startEpochMillis = jstMillis(2026, 12, 18, 22, 0),
            endEpochMillis = jstMillis(2026, 12, 19, 2, 0),
            allDay = false
        )
        val overnightMap = buildHubEventHighlightMap(listOf(overnightTomorrow), jstMillis(2026, 12, 18, 18, 0))
        assertEquals(
            listOf(HomeTimedEventHighlight.NEXT_UPCOMING, HomeTimedEventHighlight.NONE),
            overnightMap["evt_overnight_start"]
        )
    }

    @Test
    fun homeHighlightPalette_acrossAll5ThemesLightAndDark_keepsDistinctStatesAndAccessibleContrast() {
        fun contrastRatio(c1: androidx.compose.ui.graphics.Color, c2: androidx.compose.ui.graphics.Color): Double {
            val l1 = maxOf(c1.luminance().toDouble(), c2.luminance().toDouble())
            val l2 = minOf(c1.luminance().toDouble(), c2.luminance().toDouble())
            return (l1 + 0.05) / (l2 + 0.05)
        }

        for (themeId in AppThemeId.entries) {
            for (isDark in listOf(false, true)) {
                val scheme = themeColorSchemeFor(themeId, isDark)
                val semantic = themeSemanticColorsFor(themeId, isDark)

                val normal = resolveHomeEventRowPalette(
                    highlight = HomeTimedEventHighlight.NONE,
                    isAllDay = false,
                    calendarColorHex = null,
                    isDark = isDark,
                    colorScheme = scheme,
                    semanticColors = semantic
                )
                val ongoing = resolveHomeEventRowPalette(
                    highlight = HomeTimedEventHighlight.ONGOING,
                    isAllDay = false,
                    calendarColorHex = null,
                    isDark = isDark,
                    colorScheme = scheme,
                    semanticColors = semantic
                )
                val next = resolveHomeEventRowPalette(
                    highlight = HomeTimedEventHighlight.NEXT_UPCOMING,
                    isAllDay = false,
                    calendarColorHex = null,
                    isDark = isDark,
                    colorScheme = scheme,
                    semanticColors = semantic
                )

                // All three backgrounds must be distinct per theme & mode
                val label = "$themeId dark=$isDark"
                assertTrue("normal != ongoing for $label", normal.containerColor != ongoing.containerColor)
                assertTrue("normal != next for $label", normal.containerColor != next.containerColor)
                assertTrue("ongoing != next for $label", ongoing.containerColor != next.containerColor)

                // Legibility across all 5 themes × Light/Dark
                assertEquals("実行中", ongoing.statusBadgeLabel)
                assertEquals("次", next.statusBadgeLabel)
                assertNull(normal.statusBadgeLabel)

                assertTrue("ongoing title CR >= 4.5 for $label", contrastRatio(ongoing.titleTextColor, ongoing.containerColor) >= 4.5)
                assertTrue("ongoing time CR >= 4.5 for $label", contrastRatio(ongoing.timeTextColor, ongoing.containerColor) >= 4.5)
                assertTrue("ongoing badge CR >= 4.5 for $label", contrastRatio(ongoing.statusBadgeContentColor, ongoing.statusBadgeContainerColor) >= 4.5)

                assertTrue("next title CR >= 4.5 for $label", contrastRatio(next.titleTextColor, next.containerColor) >= 4.5)
                assertTrue("next time CR >= 4.5 for $label", contrastRatio(next.timeTextColor, next.containerColor) >= 4.5)
                assertTrue("next badge CR >= 4.5 for $label", contrastRatio(next.statusBadgeContentColor, next.statusBadgeContainerColor) >= 4.5)
            }
        }
    }

    @Test
    fun memoCategorySwipeLogic_stepsAcrossAll6Categories_andGuardsVerticalScrollAndEdgeZones() {
        // Left swipe steps forward ALL -> DOCUMENT -> MARKDOWN -> PDF -> IMAGE -> FILE -> boundary clamp
        var cat = NoteFilterCategory.ALL
        val expectedForward = listOf(
            NoteFilterCategory.DOCUMENT,
            NoteFilterCategory.MARKDOWN,
            NoteFilterCategory.PDF,
            NoteFilterCategory.IMAGE,
            NoteFilterCategory.FILE
        )
        for (expected in expectedForward) {
            val res = NoteDomainLogic.evaluateCategorySwipe(
                current = cat,
                startX = 600f,
                containerWidthPx = 1080f,
                totalDx = -180f,
                totalDy = 15f,
                thresholdPx = 120f,
                edgeGuardPx = 48f
            )
            assertEquals(NoteCategorySwipeOutcome.CHANGED, res.outcome)
            assertEquals(expected, res.targetCategory)
            cat = res.targetCategory
        }
        val atEndClamp = NoteDomainLogic.evaluateCategorySwipe(
            current = NoteFilterCategory.FILE,
            startX = 600f,
            containerWidthPx = 1080f,
            totalDx = -180f,
            totalDy = 10f,
            thresholdPx = 120f,
            edgeGuardPx = 48f
        )
        assertEquals(NoteCategorySwipeOutcome.CONSUMED_AT_BOUNDARY, atEndClamp.outcome)
        assertEquals(NoteFilterCategory.FILE, atEndClamp.targetCategory)

        // Right swipe steps backward FILE -> IMAGE -> PDF -> MARKDOWN -> DOCUMENT -> ALL -> boundary clamp
        val expectedBackward = listOf(
            NoteFilterCategory.IMAGE,
            NoteFilterCategory.PDF,
            NoteFilterCategory.MARKDOWN,
            NoteFilterCategory.DOCUMENT,
            NoteFilterCategory.ALL
        )
        for (expected in expectedBackward) {
            val res = NoteDomainLogic.evaluateCategorySwipe(
                current = cat,
                startX = 300f,
                containerWidthPx = 1080f,
                totalDx = 180f,
                totalDy = -12f,
                thresholdPx = 120f,
                edgeGuardPx = 48f
            )
            assertEquals(NoteCategorySwipeOutcome.CHANGED, res.outcome)
            assertEquals(expected, res.targetCategory)
            cat = res.targetCategory
        }
        val atStartClamp = NoteDomainLogic.evaluateCategorySwipe(
            current = NoteFilterCategory.ALL,
            startX = 300f,
            containerWidthPx = 1080f,
            totalDx = 180f,
            totalDy = 5f,
            thresholdPx = 120f,
            edgeGuardPx = 48f
        )
        assertEquals(NoteCategorySwipeOutcome.CONSUMED_AT_BOUNDARY, atStartClamp.outcome)
        assertEquals(NoteFilterCategory.ALL, atStartClamp.targetCategory)

        // Sub-threshold, vertical-dominant scroll, and left/right edge-back zones MUST be ignored
        assertEquals(
            NoteCategorySwipeOutcome.IGNORE,
            NoteDomainLogic.evaluateCategorySwipe(NoteFilterCategory.PDF, 500f, 1080f, -90f, 5f, 120f, 48f).outcome
        )
        assertEquals(
            NoteCategorySwipeOutcome.IGNORE,
            NoteDomainLogic.evaluateCategorySwipe(NoteFilterCategory.PDF, 500f, 1080f, -150f, 130f, 120f, 48f).outcome
        )
        assertEquals(
            NoteCategorySwipeOutcome.IGNORE,
            NoteDomainLogic.evaluateCategorySwipe(NoteFilterCategory.PDF, 20f, 1080f, 200f, 0f, 120f, 48f).outcome
        )
        assertEquals(
            NoteCategorySwipeOutcome.IGNORE,
            NoteDomainLogic.evaluateCategorySwipe(NoteFilterCategory.PDF, 1055f, 1080f, -200f, 0f, 120f, 48f).outcome
        )
    }
}
