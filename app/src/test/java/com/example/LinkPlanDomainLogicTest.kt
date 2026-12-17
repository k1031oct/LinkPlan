package com.example

import com.example.model.CalendarDomainLogic
import com.example.model.CalendarViewMode
import com.example.model.DocBlockType
import com.example.model.DocSpanType
import com.example.model.DocumentHtmlCodec
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.FormatAction
import com.example.model.NoteFormat
import com.example.model.NoteFormattingLogic
import com.example.model.NoteItem
import com.example.model.RecurrenceFrequency
import com.example.model.RichDocState
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.TaskMetaCodec
import com.example.model.TaskRecurrenceRule
import com.example.viewmodel.WorkspaceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LinkPlanDomainLogicTest {

    private val jst = TimeZone.getTimeZone("Asia/Tokyo")

    private fun jstMillis(year: Int, month1Based: Int, day: Int, hour: Int = 0, minute: Int = 0): Long {
        return Calendar.getInstance(jst).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month1Based - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // --- 1. CALENDAR DOMAIN LOGIC ---

    @Test
    fun calendar_viewModeWireRoundTripAndFallback() {
        CalendarViewMode.entries.forEach { mode ->
            assertEquals(mode, CalendarViewMode.fromWire(mode.wireValue))
        }
        assertEquals(CalendarViewMode.MONTH, CalendarViewMode.fromWire("unknown_mode"))
        assertEquals(CalendarViewMode.MONTH, CalendarViewMode.fromWire(null))
    }

    @Test
    fun calendar_deduplicatesGwsAndLocalDuplicates() {
        val gws1 = ScheduleEvent(
            id = "g1",
            title = "定例会議",
            startEpochMillis = jstMillis(2026, 6, 10, 10, 0),
            endEpochMillis = jstMillis(2026, 6, 10, 11, 0),
            syncSource = SyncSource.GWS_CALENDAR.wireValue,
            gwsCalendarId = "primary",
            gwsEventId = "gws_ev_123"
        )
        val gwsDup = gws1.copy(id = "g2", description = "より新しい説明")
        val sameIdDup = gws1.copy(description = "同一ID重複")
        val distinct = ScheduleEvent(
            id = "l2",
            title = "ランチ",
            startEpochMillis = jstMillis(2026, 6, 10, 12, 0),
            endEpochMillis = jstMillis(2026, 6, 10, 13, 0),
            syncSource = SyncSource.LOCAL.wireValue
        )

        val deduped = CalendarDomainLogic.deduplicateEvents(listOf(gws1, gwsDup, sameIdDup, distinct))
        assertEquals(2, deduped.size)
        assertTrue(deduped.any { it.gwsEventId == "gws_ev_123" })
        assertTrue(deduped.any { it.id == "l2" })
    }

    @Test
    fun calendar_allDaySingleAndMultiDayBoundsHandledWithoutLeakingNextDay() {
        val day1Start = jstMillis(2026, 6, 10, 0, 0)
        val day2Start = jstMillis(2026, 6, 11, 0, 0)
        val day3Start = jstMillis(2026, 6, 12, 0, 0)

        // Legacy exclusive-midnight 1-day all-day event (June 10 00:00 .. June 11 00:00)
        val singleAllDay = ScheduleEvent(
            id = "ad1",
            title = "終日休暇",
            startEpochMillis = day1Start,
            endEpochMillis = day2Start,
            allDay = true
        )
        assertTrue(CalendarDomainLogic.eventOccursOnDay(singleAllDay, day1Start, jst))
        assertFalse(CalendarDomainLogic.eventOccursOnDay(singleAllDay, day2Start, jst))

        // Multi-day all-day event (June 10 .. June 11 inclusive via exclusive June 12 00:00)
        val multiAllDay = ScheduleEvent(
            id = "ad2",
            title = "出張",
            startEpochMillis = day1Start,
            endEpochMillis = day3Start,
            allDay = true
        )
        assertTrue(CalendarDomainLogic.eventOccursOnDay(multiAllDay, day1Start, jst))
        assertTrue(CalendarDomainLogic.eventOccursOnDay(multiAllDay, day2Start, jst))
        assertFalse(CalendarDomainLogic.eventOccursOnDay(multiAllDay, day3Start, jst))
    }

    @Test
    fun calendar_overnightEventClipsAcrossTwoDaysAndOverlapsComputeColumns() {
        val day1 = jstMillis(2026, 6, 10, 0, 0)
        val day2 = jstMillis(2026, 6, 11, 0, 0)

        val overnight = ScheduleEvent(
            id = "ov1",
            title = "夜間メンテ",
            startEpochMillis = jstMillis(2026, 6, 10, 22, 0),
            endEpochMillis = jstMillis(2026, 6, 11, 2, 0),
            allDay = false
        )
        val overlapping = ScheduleEvent(
            id = "ov2",
            title = "緊急対応",
            startEpochMillis = jstMillis(2026, 6, 10, 22, 30),
            endEpochMillis = jstMillis(2026, 6, 10, 23, 30),
            allDay = false
        )

        val day1Segments = CalendarDomainLogic.layoutOverlappingSegments(
            CalendarDomainLogic.timedEventSegmentsForDay(listOf(overnight, overlapping), day1, jst)
        )
        assertEquals(2, day1Segments.size)
        assertEquals(2, day1Segments.first().columnCount)
        assertEquals(setOf(0, 1), day1Segments.map { it.columnIndex }.toSet())
        val day1Overnight = day1Segments.first { it.segment.event.id == "ov1" }.segment
        assertEquals(22 * 60, day1Overnight.startMinuteOfDay)
        assertEquals(24 * 60, day1Overnight.endMinuteOfDay)
        assertTrue(day1Overnight.continuesToNextDay)

        val day2Segments = CalendarDomainLogic.layoutOverlappingSegments(
            CalendarDomainLogic.timedEventSegmentsForDay(listOf(overnight, overlapping), day2, jst)
        )
        assertEquals(1, day2Segments.size)
        val day2Seg = day2Segments.first().segment
        assertEquals(0, day2Seg.startMinuteOfDay)
        assertEquals(2 * 60, day2Seg.endMinuteOfDay)
        assertTrue(day2Seg.continuesFromPreviousDay)
    }

    // --- 2. NOTE FORMATS & FORMATTING ---

    @Test
    fun notes_legacyNotesStayCompatibleWithoutForcedConversion() {
        val legacyNote = NoteItem(id = "n_old", title = "古いメモ", content = "テキストのみ")
        assertEquals(NoteFormat.LEGACY_TEXT, legacyNote.noteFormat)
        assertEquals("テキストのみ", legacyNote.plainPreviewText())

        val docNote = NoteItem(
            id = "n_doc",
            title = "議事録",
            content = "<h1>見出し</h1><p><strong>重要</strong>な内容</p>",
            gwsMimeType = NoteFormat.DOCUMENT.mimeType
        )
        assertEquals(NoteFormat.DOCUMENT, docNote.noteFormat)
        assertTrue(docNote.plainPreviewText().contains("見出し"))
        assertTrue(docNote.plainPreviewText().contains("重要"))

        val mdNote = NoteItem(
            id = "n_md",
            title = "仕様メモ",
            content = "## 概要\n- [ ] チェック項目",
            gwsMimeType = NoteFormat.MARKDOWN.mimeType
        )
        assertEquals(NoteFormat.MARKDOWN, mdNote.noteFormat)
        assertTrue(mdNote.plainPreviewText().contains("概要"))
    }

    @Test
    fun notes_markdownFormattingSupportsAllNineActionsSelectedAndCollapsed() {
        val selectedBold = NoteFormattingLogic.applyMarkdownFormat(
            text = "Hello World",
            selectionStart = 6,
            selectionEnd = 11,
            action = FormatAction.BOLD
        )
        assertEquals("Hello **World**", selectedBold.text)

        val collapsedBold = NoteFormattingLogic.applyMarkdownFormat(
            text = "Hello ",
            selectionStart = 6,
            selectionEnd = 6,
            action = FormatAction.BOLD
        )
        assertTrue(collapsedBold.text.contains("**"))

        val link = NoteFormattingLogic.applyMarkdownFormat(
            text = "LinkPlan",
            selectionStart = 0,
            selectionEnd = 8,
            action = FormatAction.LINK,
            linkUrl = "https://example.com"
        )
        assertEquals("[LinkPlan](https://example.com)", link.text)

        val checklist = NoteFormattingLogic.applyMarkdownFormat(
            text = "牛乳を買う",
            selectionStart = 0,
            selectionEnd = 5,
            action = FormatAction.CHECKLIST
        )
        assertEquals("- [ ] 牛乳を買う", checklist.text)
        assertEquals("- [x] 牛乳を買う", NoteFormattingLogic.toggleMarkdownChecklistLine(checklist.text, 0))

        // Verify all 9 actions execute cleanly on both selected and collapsed ranges
        FormatAction.entries.forEach { action ->
            val r1 = NoteFormattingLogic.applyMarkdownFormat("sample text", 0, 6, action, "https://example.com")
            val r2 = NoteFormattingLogic.applyMarkdownFormat("sample", 6, 6, action, "https://example.com")
            assertTrue(r1.text.isNotEmpty())
            assertTrue(r2.text.isNotEmpty())
        }
    }

    @Test
    fun notes_richDocumentFormattingAndHtmlRoundTrip() {
        var doc = RichDocState(text = "見出し\n本文テキスト\nチェック")
        doc = NoteFormattingLogic.applyDocumentFormat(doc, 0, 3, FormatAction.HEADING).first
        doc = NoteFormattingLogic.applyDocumentFormat(doc, 4, 6, FormatAction.BOLD).first
        doc = NoteFormattingLogic.applyDocumentFormat(doc, 6, 10, FormatAction.ITALIC).first
        doc = NoteFormattingLogic.applyDocumentFormat(doc, 11, 15, FormatAction.CHECKLIST).first

        val html = DocumentHtmlCodec.toHtml(doc)
        assertTrue(html.contains("<h2>見出し</h2>"))
        assertTrue(html.contains("<strong>本文</strong>"))
        assertTrue(html.contains("<em>テキスト</em>"))
        assertTrue(html.contains("data-lp-checklist=\"true\""))

        val decoded = DocumentHtmlCodec.fromHtml(html)
        assertEquals("見出し\n本文テキスト\nチェック", decoded.text)
        assertEquals(DocBlockType.HEADING, decoded.lineBlocks[0])
        assertEquals(DocBlockType.CHECKLIST_UNCHECKED, decoded.lineBlocks[2])
        assertTrue(decoded.spans.any { it.type == DocSpanType.BOLD })
        assertTrue(decoded.spans.any { it.type == DocSpanType.ITALIC })
    }

    // --- 3. BROKEN NOTE ATTACHMENT SAFETY ---

    @Test
    fun attachments_deletedNoteSurfacesAsBrokenSummaryWithoutCrash() {
        val snapshot = WorkspaceSnapshot(
            tasks = listOf(TaskItem(id = "t1", title = "確認タスク")),
            notes = emptyList(),
            links = listOf(
                EntityLink(
                    id = "link_1",
                    sourceType = EntityType.TASK.wireValue,
                    sourceId = "t1",
                    targetType = EntityType.NOTE.wireValue,
                    targetId = "deleted_note_99"
                )
            )
        )
        val linked = snapshot.linkedItemsFor(EntityType.TASK, "t1")
        assertEquals(1, linked.size)
        assertTrue(linked.first().isBroken)
        assertEquals("link_1", linked.first().linkId)
        assertEquals("deleted_note_99", linked.first().entityId)
    }

    // --- 4. PARENT / SUBTASK & TASK META CODEC ---

    @Test
    fun tasks_metaCodecRoundTripPreservesNotesAndStripsCleanlyForGws() {
        val rule = TaskRecurrenceRule(
            frequency = RecurrenceFrequency.WEEKLY,
            interval = 2,
            daysOfWeek = listOf(Calendar.MONDAY, Calendar.THURSDAY),
            maxOccurrences = 10
        )
        val task = TaskItem(
            id = "t_parent",
            title = "週次レポート",
            notes = "チームへ共有する",
            parentTaskId = null,
            recurrenceRule = rule,
            recurrenceSeriesId = "ser_weekly_1",
            recurrenceOccurrenceIndex = 3,
            recurrenceInstanceKey = "ser_weekly_1#3"
        )

        val encoded = TaskMetaCodec.encodeNotesForFirestore(task)
        assertNotNull(encoded)
        assertTrue(encoded!!.length <= 5000)

        // Strip for Google Tasks API
        assertEquals("チームへ共有する", TaskMetaCodec.stripMetadataFromText(encoded))

        // Decode back for Firestore read
        val restored = TaskMetaCodec.decodeTask(TaskItem(id = "t_parent", title = "週次レポート", notes = encoded))
        assertEquals("チームへ共有する", restored.notes)
        assertEquals(RecurrenceFrequency.WEEKLY, restored.recurrenceRule?.frequency)
        assertEquals(2, restored.recurrenceRule?.interval)
        assertEquals(listOf(Calendar.MONDAY, Calendar.THURSDAY), restored.recurrenceRule?.daysOfWeek)
        assertEquals(10, restored.recurrenceRule?.maxOccurrences)
        assertEquals("ser_weekly_1#3", restored.recurrenceInstanceKey)
    }

    @Test
    fun tasks_cyclePreventionAndParentAutoCompletionRules() {
        val parent = TaskItem(id = "p1", title = "親タスク", completed = false)
        val child1 = TaskItem(id = "c1", title = "子1", parentTaskId = "p1", completed = true)
        val child2 = TaskItem(id = "c2", title = "子2", parentTaskId = "p1", completed = false)
        val all = listOf(parent, child1, child2)

        // Cycle prevention: self and descendant forbidden
        assertTrue(TaskDomainLogic.wouldCreateCycle("p1", "p1", all))
        assertTrue(TaskDomainLogic.wouldCreateCycle("p1", "c1", all))
        assertFalse(TaskDomainLogic.wouldCreateCycle("c2", "p1", all))

        // 0 subtasks -> NEVER auto-completes
        assertNull(TaskDomainLogic.evaluateParentCompletionOnSubtaskChange(parent, emptyList()))

        // Incomplete subtask remains -> no auto-complete
        assertNull(TaskDomainLogic.evaluateParentCompletionOnSubtaskChange(parent, listOf(child1, child2)))

        // All subtasks completed -> auto-completes parent
        assertEquals(
            true,
            TaskDomainLogic.evaluateParentCompletionOnSubtaskChange(
                parent,
                listOf(child1, child2.copy(completed = true))
            )
        )

        // Completed parent with an incomplete subtask added/reopened -> reopens parent
        assertEquals(
            false,
            TaskDomainLogic.evaluateParentCompletionOnSubtaskChange(
                parent.copy(completed = true),
                listOf(child1, child2)
            )
        )
    }

    // --- 5. TASK RECURRENCE & IDEMPOTENCY ---

    @Test
    fun recurrence_dailyWeeklyMonthlyYearlyAndLimits() {
        val now = jstMillis(2026, 1, 31, 9, 0)

        // Daily interval 3
        val dailyNext = TaskDomainLogic.computeNextDueMillis(
            currentDueMillis = now,
            rule = TaskRecurrenceRule(RecurrenceFrequency.DAILY, interval = 3),
            nextOccurrenceIndex = 2,
            referenceNowMillis = now,
            timeZone = jst
        )
        assertEquals(jstMillis(2026, 2, 3, 9, 0), dailyNext)

        // Monthly Jan 31 -> clamps cleanly to Feb 28 (non-leap year 2026)
        val monthlyNext = TaskDomainLogic.computeNextDueMillis(
            currentDueMillis = now,
            rule = TaskRecurrenceRule(RecurrenceFrequency.MONTHLY, interval = 1),
            nextOccurrenceIndex = 2,
            referenceNowMillis = now,
            timeZone = jst
        )
        assertEquals(jstMillis(2026, 2, 28, 9, 0), monthlyNext)

        // Weekly Mon & Thu starting Monday June 1, 2026 -> Thursday June 4, 2026
        val mon = jstMillis(2026, 6, 1, 10, 0)
        val weeklyNext = TaskDomainLogic.computeNextDueMillis(
            currentDueMillis = mon,
            rule = TaskRecurrenceRule(
                frequency = RecurrenceFrequency.WEEKLY,
                interval = 1,
                daysOfWeek = listOf(Calendar.MONDAY, Calendar.THURSDAY)
            ),
            nextOccurrenceIndex = 2,
            referenceNowMillis = mon,
            timeZone = jst
        )
        assertEquals(jstMillis(2026, 6, 4, 10, 0), weeklyNext)

        // Yearly
        val yearlyNext = TaskDomainLogic.computeNextDueMillis(
            currentDueMillis = now,
            rule = TaskRecurrenceRule(RecurrenceFrequency.YEARLY, interval = 1),
            nextOccurrenceIndex = 2,
            referenceNowMillis = now,
            timeZone = jst
        )
        assertEquals(jstMillis(2027, 1, 31, 9, 0), yearlyNext)

        // Max occurrences exceeded -> null
        assertNull(
            TaskDomainLogic.computeNextDueMillis(
                currentDueMillis = now,
                rule = TaskRecurrenceRule(RecurrenceFrequency.DAILY, maxOccurrences = 2),
                nextOccurrenceIndex = 3,
                referenceNowMillis = now,
                timeZone = jst
            )
        )

        // End date exceeded -> null
        assertNull(
            TaskDomainLogic.computeNextDueMillis(
                currentDueMillis = now,
                rule = TaskRecurrenceRule(RecurrenceFrequency.DAILY, endDateEpochMillis = now),
                nextOccurrenceIndex = 2,
                referenceNowMillis = now,
                timeZone = jst
            )
        )
    }

    @Test
    fun recurrence_overdueGeneratesOnlyOneFutureOccurrenceAndCarriesOverSubtasksAndNotesWithoutDuplicates() {
        val oldDue = jstMillis(2026, 1, 1, 9, 0)
        val now = jstMillis(2026, 6, 15, 10, 0)

        val rule = TaskRecurrenceRule(frequency = RecurrenceFrequency.DAILY, interval = 1)
        val parent = TaskItem(
            id = "t_rec_1",
            userId = "u1",
            title = "朝の点検",
            completed = true,
            dueEpochMillis = oldDue,
            recurrenceRule = rule,
            recurrenceSeriesId = "ser_morning",
            recurrenceOccurrenceIndex = 1,
            recurrenceInstanceKey = "ser_morning#1"
        )
        val sub = TaskItem(
            id = "t_sub_1",
            userId = "u1",
            title = "温度チェック",
            completed = true,
            parentTaskId = "t_rec_1"
        )
        val links = listOf(
            EntityLink(
                id = "l1",
                userId = "u1",
                sourceType = EntityType.TASK.wireValue,
                sourceId = "t_rec_1",
                targetType = EntityType.NOTE.wireValue,
                targetId = "note_manual"
            ),
            EntityLink(
                id = "l2",
                userId = "u1",
                sourceType = EntityType.TASK.wireValue,
                sourceId = "t_sub_1",
                targetType = EntityType.NOTE.wireValue,
                targetId = "note_checklist"
            )
        )

        val plan = TaskDomainLogic.planNextRecurringOccurrence(
            completedTask = parent,
            allTasks = listOf(parent, sub),
            allLinks = links,
            nowMillis = now,
            timeZone = jst
        )
        assertNotNull(plan)
        val nextParent = plan!!.nextParentTask
        assertFalse(nextParent.completed)
        assertTrue(nextParent.dueEpochMillis!! >= CalendarDomainLogic.startOfDayMillis(now, jst))
        assertEquals("ser_morning#2", nextParent.recurrenceInstanceKey)
        assertTrue(Regex("^[a-zA-Z0-9_\\-]+$").matches(nextParent.id))

        // Cloned subtask is incomplete and linked to new parent
        assertEquals(1, plan.nextSubtasks.size)
        val nextSub = plan.nextSubtasks.first()
        assertFalse(nextSub.completed)
        assertEquals(nextParent.id, nextSub.parentTaskId)

        // Note attachments carried over by ID reference
        assertEquals(listOf("note_manual"), plan.noteIdsByTaskId[nextParent.id])
        assertEquals(listOf("note_checklist"), plan.noteIdsByTaskId[nextSub.id])

        // Re-running plan when next occurrence already exists produces null (no duplicate)
        val duplicatePlan = TaskDomainLogic.planNextRecurringOccurrence(
            completedTask = parent,
            allTasks = listOf(parent, sub, nextParent, nextSub),
            allLinks = links,
            nowMillis = now,
            timeZone = jst
        )
        assertNull(duplicatePlan)
    }
}
