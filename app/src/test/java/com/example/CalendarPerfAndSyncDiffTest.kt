package com.example

import com.example.data.gws.GwsCalendarEventDateTime
import com.example.data.gws.GwsCalendarEventDto
import com.example.data.gws.GwsCalendarEventsResponse
import com.example.data.gws.GwsDiffEngine
import com.example.data.gws.GwsDriveChangeDto
import com.example.data.gws.GwsDriveChangesResponse
import com.example.data.gws.GwsDriveFileDto
import com.example.data.gws.GwsTaskDto
import com.example.data.gws.GwsTaskListDto
import com.example.data.gws.GwsTasksResponse
import com.example.data.gws.GwsWorkingLocationCustomDto
import com.example.data.gws.GwsWorkingLocationOfficeDto
import com.example.data.gws.GwsWorkingLocationPropertiesDto
import com.example.data.gws.InMemoryGwsSyncStateStore
import com.example.data.gws.SyncTokenExpiredException
import com.example.model.CalendarDisplayCache
import com.example.model.CalendarDomainLogic
import com.example.model.CalendarViewMode
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.EventMetaCodec
import com.example.model.HolidayDayEntry
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskItem
import com.example.model.WeekStartDay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure JVM tests verifying:
 * 1. Calendar/Home single-source canonical dataset, zero duplication, and per-range cache hits.
 * 2. Incremental Calendar sync (syncToken add/update/cancelled-delete, 0 writes on unchanged, 410 fallback, partial failure isolation).
 * 3. Incremental Drive changes sync (startPageToken + changes.list add/update/removed/trashed, 410 fallback, modifiedTime skip).
 * 4. Incremental Tasks sync (updatedMin + deleted flag + fingerprint skip + partial failure preservation).
 * 5. Corrupted sync-token cache recovery without wiping existing user data.
 */
class CalendarPerfAndSyncDiffTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun utcMillis(year: Int, monthOneBased: Int, day: Int, hour: Int = 9, minute: Int = 0): Long {
        return Calendar.getInstance(utc).apply {
            set(year, monthOneBased - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // --- 1. DISPLAY MODEL DEDUPLICATION & RANGE CACHE ---

    @Test
    fun displayCache_deduplicatesOnceAcrossAllFourViewsAndHome_andHitsRangeCache() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { utc })
        val day10 = utcMillis(2026, 12, 10, 10, 0)
        val day10End = utcMillis(2026, 12, 10, 11, 0)

        // Duplicate entries with same gwsEventId + hidden calendar entry
        val rawEvents = listOf(
            ScheduleEvent(
                id = "doc_a",
                title = "Sample Event A",
                startEpochMillis = day10,
                endEpochMillis = day10End,
                syncSource = SyncSource.GWS_CALENDAR.wireValue,
                gwsEventId = "gws_1",
                gwsCalendarId = "primary"
            ),
            ScheduleEvent(
                id = "doc_a_dup",
                title = "Sample Event A",
                startEpochMillis = day10,
                endEpochMillis = day10End,
                syncSource = SyncSource.GWS_CALENDAR.wireValue,
                gwsEventId = "gws_1",
                gwsCalendarId = "primary"
            ),
            ScheduleEvent(
                id = "doc_hidden",
                title = "Hidden Calendar Event",
                startEpochMillis = day10,
                endEpochMillis = day10End,
                syncSource = SyncSource.GWS_CALENDAR.wireValue,
                gwsEventId = "gws_hidden",
                gwsCalendarId = "secondary"
            )
        )
        val linkedNote = NoteItem(id = "n1", title = "Attached Note", content = "Notes body")
        val link = EntityLink(
            id = "l1",
            sourceType = EntityType.EVENT.wireValue,
            sourceId = "doc_a",
            targetType = EntityType.NOTE.wireValue,
            targetId = "n1"
        )

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = rawEvents,
            tasks = emptyList(),
            notes = listOf(linkedNote),
            places = emptyList(),
            links = listOf(link),
            visibleCalendarIds = setOf("primary")
        )
        // Re-requesting with unchanged inputs must reuse canonical dataset (canonicalBuildCount stays 1)
        val datasetAgain = cache.getOrBuildCanonicalDataset(
            rawEvents = rawEvents,
            tasks = emptyList(),
            notes = listOf(linkedNote),
            places = emptyList(),
            links = listOf(link),
            visibleCalendarIds = setOf("primary")
        )
        assertEquals(dataset, datasetAgain)
        assertEquals(1, dataset.visibleDedupedEvents.size)
        assertEquals(1, cache.stats().canonicalBuildCount)

        val calColors = mapOf("primary" to "#1F4E8C")
        val holidays = mapOf("2026-12-10" to listOf(HolidayDayEntry("2026-12-10", "Sample Holiday")))

        // Build all 4 calendar views + Home from the single canonical dataset
        val listState = cache.buildCalendarRenderState(dataset, CalendarViewMode.LIST, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        val dayState = cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        val weekState = cache.buildCalendarRenderState(dataset, CalendarViewMode.WEEK, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        val monthState = cache.buildCalendarRenderState(dataset, CalendarViewMode.MONTH, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        val homeState = cache.buildHomeScheduleModel(dataset, calColors, nowMillis = day10)

        // Zero duplicates in every view and in Home
        assertEquals(1, listState.listModel!!.sections.flatMap { it.events }.size)
        assertEquals(1, dayState.dayModel!!.positionedBlocks.size)
        assertEquals(1, weekState.weekModel!!.timedBlocksByDay.flatten().size)
        assertEquals(1, monthState.monthModel!!.selectedDayEvents.size)
        assertEquals(1, homeState.items.size)
        assertEquals(1, homeState.visibleEventCount)
        assertTrue(homeState.isShowingToday)
        assertEquals("n1", homeState.items.first().linkedItems.first().entityId)

        val statsAfterFirstPass = cache.stats()
        assertEquals(1, statsAfterFirstPass.canonicalBuildCount)
        assertEquals(5, statsAfterFirstPass.rangeComputeCount)
        assertEquals(0, statsAfterFirstPass.rangeCacheHitCount)

        // Revisiting all 4 views + Home must hit range cache with 0 extra computations
        cache.buildCalendarRenderState(dataset, CalendarViewMode.LIST, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        cache.buildCalendarRenderState(dataset, CalendarViewMode.WEEK, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        cache.buildCalendarRenderState(dataset, CalendarViewMode.MONTH, day10, WeekStartDay.SUNDAY, calColors, holidays, nowMillis = day10)
        cache.buildHomeScheduleModel(dataset, calColors, nowMillis = day10)

        val statsAfterRevisit = cache.stats()
        assertEquals(1, statsAfterRevisit.canonicalBuildCount)
        assertEquals(5, statsAfterRevisit.rangeComputeCount)
        assertEquals(5, statsAfterRevisit.rangeCacheHitCount)
    }

    // --- 2. GOOGLE CALENDAR INCREMENTAL SYNC ---

    @Test
    fun calendarIncrementalSync_usesSyncToken_appliesAddUpdateDelete_andSkipsUnchanged() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        val dbEvents = linkedMapOf<String, ScheduleEvent>()
        var nextId = 1

        // 1st sync (baseline): syncToken is null -> timeMin/timeMax supplied, returns nextSyncToken
        val capturedCalls = mutableListOf<Triple<String?, String?, String?>>()
        val m1 = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = dbEvents.values.toList(),
            syncStateStore = store,
            nowMillis = utcMillis(2026, 12, 16, 12, 0),
            fetchEventsPage = { _, syncToken, timeMin, timeMax, _ ->
                capturedCalls += Triple(syncToken, timeMin, timeMax)
                GwsCalendarEventsResponse(
                    items = listOf(
                        GwsCalendarEventDto(
                            id = "evt_1",
                            summary = "Initial Event",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-16T10:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-16T11:00:00Z")
                        ),
                        GwsCalendarEventDto(
                            id = "evt_2",
                            summary = "To Be Deleted",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-16T13:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-16T14:00:00Z")
                        )
                    ),
                    nextSyncToken = "tok_1"
                )
            },
            commitCalendarBatch = { upserts, deletes ->
                upserts.forEach { e ->
                    val id = e.id.ifBlank { "local_${nextId++}" }
                    dbEvents[id] = e.copy(id = id)
                }
                deletes.forEach { dbEvents.remove(it) }
                Result.success(upserts.size + deletes.size)
            }
        )
        assertFalse(m1.usedIncremental)
        assertEquals(2, m1.upsertedCount)
        assertEquals("tok_1", store.getCalendarSyncToken(userId, "primary"))
        assertNull(capturedCalls[0].first)
        assertTrue(capturedCalls[0].second != null && capturedCalls[0].third != null)

        // 2nd sync (incremental): passes syncToken, MUST omit timeMin/timeMax;
        // evt_1 unchanged (0 writes), evt_2 cancelled (deleted), evt_3 added
        var commitCount = 0
        val m2 = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = dbEvents.values.toList(),
            syncStateStore = store,
            fetchEventsPage = { _, syncToken, timeMin, timeMax, _ ->
                capturedCalls += Triple(syncToken, timeMin, timeMax)
                GwsCalendarEventsResponse(
                    items = listOf(
                        GwsCalendarEventDto(
                            id = "evt_1",
                            summary = "Initial Event",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-16T10:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-16T11:00:00Z")
                        ),
                        GwsCalendarEventDto(id = "evt_2", status = "cancelled"),
                        GwsCalendarEventDto(
                            id = "evt_3",
                            summary = "New Delta Event",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-17T09:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-17T10:00:00Z")
                        )
                    ),
                    nextSyncToken = "tok_2"
                )
            },
            commitCalendarBatch = { upserts, deletes ->
                commitCount++
                upserts.forEach { e ->
                    val id = e.id.ifBlank { "local_${nextId++}" }
                    dbEvents[id] = e.copy(id = id)
                }
                deletes.forEach { dbEvents.remove(it) }
                Result.success(upserts.size + deletes.size)
            }
        )
        assertTrue(m2.usedIncremental)
        assertEquals("tok_1", capturedCalls[1].first)
        assertNull(capturedCalls[1].second)
        assertNull(capturedCalls[1].third)
        assertEquals(1, m2.upsertedCount)
        assertEquals(1, m2.deletedCount)
        assertEquals(1, m2.skippedUnchangedCount)
        assertEquals(1, commitCount)
        assertEquals("tok_2", store.getCalendarSyncToken(userId, "primary"))
        assertEquals(setOf("Initial Event", "New Delta Event"), dbEvents.values.map { it.title }.toSet())

        // 3rd sync with zero changes must perform 0 commits
        var thirdCommits = 0
        val m3 = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = dbEvents.values.toList(),
            syncStateStore = store,
            fetchEventsPage = { _, _, _, _, _ ->
                GwsCalendarEventsResponse(items = emptyList(), nextSyncToken = "tok_3")
            },
            commitCalendarBatch = { _, _ ->
                thirdCommits++
                Result.success(0)
            }
        )
        assertEquals(0, thirdCommits)
        assertEquals(0, m3.changedCount)
        assertEquals("tok_3", store.getCalendarSyncToken(userId, "primary"))
    }

    @Test
    fun calendarIncrementalSync_handles410ExpiredToken_byClearingAndFallingBackToFullSync() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        store.setCalendarBackfillVersion(userId, "primary", GwsDiffEngine.CALENDAR_BACKFILL_VERSION)
        store.setCalendarSyncToken(userId, "primary", "expired_tok")

        val tokensSeen = mutableListOf<String?>()
        val metrics = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = emptyList(),
            syncStateStore = store,
            fetchEventsPage = { _, syncToken, _, _, _ ->
                tokensSeen += syncToken
                if (syncToken == "expired_tok") {
                    throw SyncTokenExpiredException(410)
                }
                GwsCalendarEventsResponse(
                    items = listOf(
                        GwsCalendarEventDto(
                            id = "evt_recovered",
                            summary = "Recovered Event",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-18T09:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-18T10:00:00Z")
                        )
                    ),
                    nextSyncToken = "fresh_tok"
                )
            },
            commitCalendarBatch = { upserts, deletes -> Result.success(upserts.size + deletes.size) }
        )

        assertTrue(metrics.fellBackToFullSync)
        assertEquals(listOf("expired_tok", null), tokensSeen)
        assertEquals(1, metrics.upsertedCount)
        assertEquals("fresh_tok", store.getCalendarSyncToken(userId, "primary"))
    }

    @Test
    fun calendarIncrementalSync_partialFailurePreservesExistingData_andOnlyAdvancesSucceededToken() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        store.setCalendarBackfillVersion(userId, "cal_ok", GwsDiffEngine.CALENDAR_BACKFILL_VERSION)
        store.setCalendarBackfillVersion(userId, "cal_fail", GwsDiffEngine.CALENDAR_BACKFILL_VERSION)
        store.setCalendarSyncToken(userId, "cal_ok", "tok_ok_1")
        store.setCalendarSyncToken(userId, "cal_fail", "tok_fail_1")

        val existing = mutableListOf(
            ScheduleEvent(
                id = "e_fail_existing",
                title = "Must Not Be Deleted",
                startEpochMillis = utcMillis(2026, 12, 16, 15, 0),
                endEpochMillis = utcMillis(2026, 12, 16, 16, 0),
                syncSource = SyncSource.GWS_CALENDAR.wireValue,
                gwsEventId = "gws_keep",
                gwsCalendarId = "cal_fail"
            )
        )
        val deletedIds = mutableListOf<String>()

        val metrics = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("cal_ok", "cal_fail"),
            existingEvents = existing,
            syncStateStore = store,
            fetchEventsPage = { calId, _, _, _, _ ->
                if (calId == "cal_fail") {
                    throw IOException("Simulated network drop")
                }
                GwsCalendarEventsResponse(
                    items = listOf(
                        GwsCalendarEventDto(
                            id = "gws_ok_new",
                            summary = "Added On OK Cal",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-16T08:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-16T09:00:00Z")
                        )
                    ),
                    nextSyncToken = "tok_ok_2"
                )
            },
            commitCalendarBatch = { upserts, deletes ->
                deletedIds += deletes
                Result.success(upserts.size + deletes.size)
            }
        )

        assertEquals(1, metrics.upsertedCount)
        assertTrue(deletedIds.isEmpty())
        assertEquals("tok_ok_2", store.getCalendarSyncToken(userId, "cal_ok"))
        // Failed calendar's token MUST NOT advance
        assertEquals("tok_fail_1", store.getCalendarSyncToken(userId, "cal_fail"))
    }

    @Test
    fun syncStateStore_corruptionResetsTokensCleanly_triggeringFullResync() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        store.setCalendarSyncToken(userId, "primary", "old_tok")
        store.setDrivePageToken(userId, "old_drive_tok")
        store.simulateCorruption(userId)

        assertNull(store.getCalendarSyncToken(userId, "primary"))
        assertNull(store.getDrivePageToken(userId))

        val metrics = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = emptyList(),
            syncStateStore = store,
            fetchEventsPage = { _, syncToken, _, _, _ ->
                assertNull(syncToken)
                GwsCalendarEventsResponse(items = emptyList(), nextSyncToken = "rebuilt_tok")
            },
            commitCalendarBatch = { _, _ -> Result.success(0) }
        )
        assertFalse(metrics.usedIncremental)
        assertEquals("rebuilt_tok", store.getCalendarSyncToken(userId, "primary"))
    }

    // --- 3. GOOGLE DRIVE INCREMENTAL CHANGES SYNC ---

    @Test
    fun driveIncrementalSync_handlesChangesAddUpdateRemove_and410Fallback() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        val dbNotes = linkedMapOf<String, NoteItem>()
        var idSeq = 1
        var downloadCalls = 0

        // Baseline initial sync
        val m1 = GwsDiffEngine.syncDriveIncremental(
            userId = userId,
            existingNotes = dbNotes.values.toList(),
            syncStateStore = store,
            fetchStartPageToken = { "drive_tok_1" },
            fetchChangesPage = { error("Should not call changes on initial sync") },
            fetchInitialFiles = {
                listOf(
                    GwsDriveFileDto(
                        id = "file_1",
                        name = "NoteOne.md",
                        mimeType = NoteFormat.MARKDOWN_MIME,
                        modifiedTime = "2026-12-16T01:00:00Z"
                    ),
                    GwsDriveFileDto(
                        id = "file_2",
                        name = "NoteTwo.md",
                        mimeType = NoteFormat.MARKDOWN_MIME,
                        modifiedTime = "2026-12-16T01:00:00Z"
                    )
                )
            },
            resolveTextContent = { dto, _, _ ->
                downloadCalls++
                "Content of ${dto.id}"
            },
            commitNotesBatch = { upserts, deletes ->
                upserts.forEach { (n, _) ->
                    val id = n.id.ifBlank { "note_${idSeq++}" }
                    dbNotes[id] = n.copy(id = id)
                }
                deletes.forEach { dbNotes.remove(it) }
                Result.success(upserts.size + deletes.size)
            }
        )
        assertEquals(2, m1.upsertedCount)
        assertEquals(2, downloadCalls)
        assertEquals("drive_tok_1", store.getDrivePageToken(userId))

        // Incremental sync: file_1 unchanged (must NOT re-download), file_2 trashed (deleted), file_3 added
        val m2 = GwsDiffEngine.syncDriveIncremental(
            userId = userId,
            existingNotes = dbNotes.values.toList(),
            syncStateStore = store,
            fetchStartPageToken = { error("Should not fetch startPageToken during incremental") },
            fetchChangesPage = { pageToken ->
                assertEquals("drive_tok_1", pageToken)
                GwsDriveChangesResponse(
                    changes = listOf(
                        GwsDriveChangeDto(
                            fileId = "file_1",
                            removed = false,
                            file = GwsDriveFileDto(
                                id = "file_1",
                                name = "NoteOne.md",
                                mimeType = NoteFormat.MARKDOWN_MIME,
                                modifiedTime = "2026-12-16T01:00:00Z"
                            )
                        ),
                        GwsDriveChangeDto(
                            fileId = "file_2",
                            removed = false,
                            file = GwsDriveFileDto(id = "file_2", trashed = true)
                        ),
                        GwsDriveChangeDto(
                            fileId = "file_3",
                            removed = false,
                            file = GwsDriveFileDto(
                                id = "file_3",
                                name = "NoteThree.md",
                                mimeType = NoteFormat.MARKDOWN_MIME,
                                modifiedTime = "2026-12-16T02:00:00Z"
                            )
                        )
                    ),
                    newStartPageToken = "drive_tok_2"
                )
            },
            fetchInitialFiles = { error("Should not list initial files during incremental") },
            resolveTextContent = { dto, _, _ ->
                downloadCalls++
                "Content of ${dto.id}"
            },
            commitNotesBatch = { upserts, deletes ->
                upserts.forEach { (n, _) ->
                    val id = n.id.ifBlank { "note_${idSeq++}" }
                    dbNotes[id] = n.copy(id = id)
                }
                deletes.forEach { dbNotes.remove(it) }
                Result.success(upserts.size + deletes.size)
            }
        )
        assertTrue(m2.usedIncremental)
        assertEquals(1, m2.upsertedCount)
        assertEquals(1, m2.deletedCount)
        assertEquals(1, m2.skippedUnchangedCount)
        // Download called only once more (for file_3), NOT for unchanged file_1
        assertEquals(3, downloadCalls)
        assertEquals("drive_tok_2", store.getDrivePageToken(userId))
        assertEquals(setOf("NoteOne", "NoteThree"), dbNotes.values.map { it.title }.toSet())

        // 410 token expiry fallback
        val m3 = GwsDiffEngine.syncDriveIncremental(
            userId = userId,
            existingNotes = dbNotes.values.toList(),
            syncStateStore = store,
            fetchStartPageToken = { "drive_tok_recovered" },
            fetchChangesPage = { throw SyncTokenExpiredException(410) },
            fetchInitialFiles = {
                listOf(
                    GwsDriveFileDto(
                        id = "file_1",
                        name = "NoteOne.md",
                        mimeType = NoteFormat.MARKDOWN_MIME,
                        modifiedTime = "2026-12-16T01:00:00Z"
                    )
                )
            },
            resolveTextContent = { _, _, _ -> "Content of file_1" },
            commitNotesBatch = { upserts, deletes -> Result.success(upserts.size + deletes.size) }
        )
        assertTrue(m3.fellBackToFullSync)
        assertEquals("drive_tok_recovered", store.getDrivePageToken(userId))
    }

    // --- 4. GOOGLE TASKS INCREMENTAL SYNC ---

    @Test
    fun tasksIncrementalSync_usesUpdatedMin_handlesDeletedFlag_andSkipsUnchangedFingerprint() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        val dbTasks = linkedMapOf<String, TaskItem>()
        var seq = 1
        val lists = listOf(GwsTaskListDto(id = "list_1", title = "Tasks"))

        val m1 = GwsDiffEngine.syncTasksIncremental(
            userId = userId,
            taskLists = lists,
            existingTasks = dbTasks.values.toList(),
            syncStateStore = store,
            nowMillis = utcMillis(2026, 12, 16, 10, 0),
            fetchTasksPage = { _, updatedMin, _ ->
                assertNull(updatedMin)
                GwsTasksResponse(
                    items = listOf(
                        GwsTaskDto(
                            id = "gt_1",
                            title = "Task One",
                            status = "needsAction",
                            updated = "2026-12-16T10:00:00Z",
                            etag = "etag_1"
                        ),
                        GwsTaskDto(
                            id = "gt_2",
                            title = "Task Two",
                            status = "needsAction",
                            updated = "2026-12-16T10:05:00Z",
                            etag = "etag_2"
                        )
                    )
                )
            },
            commitTasksBatch = { upserts, deletes ->
                val assigned = mutableMapOf<String, String>()
                upserts.forEach { t ->
                    val id = t.id.ifBlank { "t_${seq++}" }
                    dbTasks[id] = t.copy(id = id)
                    t.gwsTaskId?.let { assigned[it] = id }
                }
                deletes.forEach { dbTasks.remove(it) }
                Result.success(assigned)
            }
        )
        assertEquals(2, m1.upsertedCount)
        assertEquals("2026-12-16T10:05:00Z", store.getTasksUpdatedMin(userId, "list_1"))

        // Second sync uses updatedMin, skips unchanged gt_1 via fingerprint, deletes gt_2 on deleted=true
        var seenUpdatedMin: String? = null
        val m2 = GwsDiffEngine.syncTasksIncremental(
            userId = userId,
            taskLists = lists,
            existingTasks = dbTasks.values.toList(),
            syncStateStore = store,
            fetchTasksPage = { _, updatedMin, _ ->
                seenUpdatedMin = updatedMin
                GwsTasksResponse(
                    items = listOf(
                        GwsTaskDto(
                            id = "gt_1",
                            title = "Task One",
                            status = "needsAction",
                            updated = "2026-12-16T10:00:00Z",
                            etag = "etag_1"
                        ),
                        GwsTaskDto(
                            id = "gt_2",
                            deleted = true,
                            updated = "2026-12-16T10:20:00Z"
                        )
                    )
                )
            },
            commitTasksBatch = { upserts, deletes ->
                val assigned = mutableMapOf<String, String>()
                upserts.forEach { t ->
                    val id = t.id.ifBlank { "t_${seq++}" }
                    dbTasks[id] = t.copy(id = id)
                    t.gwsTaskId?.let { assigned[it] = id }
                }
                deletes.forEach { dbTasks.remove(it) }
                Result.success(assigned)
            }
        )
        assertTrue(m2.usedIncremental)
        assertEquals("2026-12-16T10:05:00Z", seenUpdatedMin)
        assertEquals(0, m2.upsertedCount)
        assertEquals(1, m2.deletedCount)
        assertEquals(1, m2.skippedUnchangedCount)
        assertEquals("2026-12-16T10:20:00Z", store.getTasksUpdatedMin(userId, "list_1"))
        assertEquals(listOf("Task One"), dbTasks.values.map { it.title })
    }

    // --- 5. ALL-DAY DURATION SORTING, CONNECTED HORIZONTAL SPANS & LOCATION STRIPS ---

    @Test
    fun allDayEvents_sortLongestDurationFirst_thenEarlierStart() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { utc })
        val d10 = utcMillis(2026, 12, 10, 0, 0)
        val d11 = utcMillis(2026, 12, 11, 0, 0)
        val d12 = utcMillis(2026, 12, 12, 0, 0)
        val d13 = utcMillis(2026, 12, 13, 0, 0)
        val d14 = utcMillis(2026, 12, 14, 0, 0)
        val d15 = utcMillis(2026, 12, 15, 0, 0)

        val oneDay = ScheduleEvent(id = "e_1d", title = "One Day", startEpochMillis = d12, endEpochMillis = d13, allDay = true)
        val threeDayLater = ScheduleEvent(id = "e_3d_b", title = "Three Day Later", startEpochMillis = d11, endEpochMillis = d14, allDay = true)
        val threeDayEarlier = ScheduleEvent(id = "e_3d_a", title = "Three Day Earlier", startEpochMillis = d10, endEpochMillis = d13, allDay = true)
        val fiveDay = ScheduleEvent(id = "e_5d", title = "Five Day", startEpochMillis = d10, endEpochMillis = d15, allDay = true)

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = listOf(oneDay, threeDayLater, threeDayEarlier, fiveDay),
            tasks = emptyList(),
            notes = emptyList(),
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )

        val dayState = cache.buildCalendarRenderState(
            dataset = dataset,
            viewMode = CalendarViewMode.DAY,
            selectedDateMillis = d12,
            weekStartDay = WeekStartDay.SUNDAY,
            calendarColorsById = emptyMap(),
            holidaysByDate = emptyMap(),
            nowMillis = d12
        )
        assertEquals(
            listOf("Five Day", "Three Day Earlier", "Three Day Later", "One Day"),
            dayState.dayModel!!.allDayChips.map { it.title }
        )

        val listState = cache.buildCalendarRenderState(
            dataset = dataset,
            viewMode = CalendarViewMode.LIST,
            selectedDateMillis = d12,
            weekStartDay = WeekStartDay.SUNDAY,
            calendarColorsById = emptyMap(),
            holidaysByDate = emptyMap(),
            nowMillis = d12
        )
        val section12 = listState.listModel!!.sections.first { it.dayStartMillis == d12 }
        assertEquals(
            listOf("Five Day", "Three Day Earlier", "Three Day Later", "One Day"),
            section12.events.map { it.event.title }
        )
    }

    @Test
    fun horizontalAllDayLanes_spanContiguouslyWithoutOverlap_andClipAtWeekAndMonthBoundaries() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { utc })
        // Dec 2026 starts on Tuesday (cols 0=Sun Nov29, 1=Mon Nov30 are blank in Sunday-start Month grid; col 2=Tue Dec 1)
        // Event 1: Nov 30 .. Dec 3 (crosses previous month boundary into row 0 cols 2..4)
        val crossMonthStart = utcMillis(2026, 11, 30, 0, 0)
        val crossMonthEndExcl = utcMillis(2026, 12, 4, 0, 0)
        // Event 2: Dec 4 .. Dec 8 (crosses Sun-Sat week boundary: Fri-Sat in row 0 cols 5..6, Sun-Tue in row 1 cols 0..2)
        val crossWeekStart = utcMillis(2026, 12, 4, 0, 0)
        val crossWeekEndExcl = utcMillis(2026, 12, 9, 0, 0)
        // Event 3: Dec 2 single day (overlaps Event 1 on col 3 -> must take lane 1)
        val singleDayStart = utcMillis(2026, 12, 2, 0, 0)
        val singleDayEndExcl = utcMillis(2026, 12, 3, 0, 0)

        val eCrossMonth = ScheduleEvent(id = "cm", title = "Cross Month", startEpochMillis = crossMonthStart, endEpochMillis = crossMonthEndExcl, allDay = true)
        val eCrossWeek = ScheduleEvent(id = "cw", title = "Cross Week", startEpochMillis = crossWeekStart, endEpochMillis = crossWeekEndExcl, allDay = true)
        val eSingle = ScheduleEvent(id = "sd", title = "Single Day", startEpochMillis = singleDayStart, endEpochMillis = singleDayEndExcl, allDay = true)

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = listOf(eCrossMonth, eCrossWeek, eSingle),
            tasks = emptyList(),
            notes = emptyList(),
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )

        val monthState = cache.buildCalendarRenderState(
            dataset = dataset,
            viewMode = CalendarViewMode.MONTH,
            selectedDateMillis = utcMillis(2026, 12, 5, 9, 0),
            weekStartDay = WeekStartDay.SUNDAY,
            calendarColorsById = emptyMap(),
            holidaysByDate = emptyMap(),
            nowMillis = utcMillis(2026, 12, 5, 9, 0)
        ).monthModel!!

        val row0 = monthState.rows[0]
        // Dec 1..5 in row 0 are cols 2..6; cols 0..1 are null blanks
        val cmBarRow0 = row0.allDaySpanBars.first { it.event.id == "cm" }
        assertEquals(2, cmBarRow0.startCol)
        assertEquals(4, cmBarRow0.endCol)
        assertTrue(cmBarRow0.continuesBefore)
        assertFalse(cmBarRow0.continuesAfter)

        val cwBarRow0 = row0.allDaySpanBars.first { it.event.id == "cw" }
        assertEquals(5, cwBarRow0.startCol)
        assertEquals(6, cwBarRow0.endCol)
        assertFalse(cwBarRow0.continuesBefore)
        assertTrue(cwBarRow0.continuesAfter)

        val sdBarRow0 = row0.allDaySpanBars.first { it.event.id == "sd" }
        assertEquals(3, sdBarRow0.startCol)
        assertEquals(3, sdBarRow0.endCol)
        // Must not overlap cmBarRow0 on lane 0
        assertEquals(1, sdBarRow0.laneIndex)

        val row1 = monthState.rows[1]
        val cwBarRow1 = row1.allDaySpanBars.first { it.event.id == "cw" }
        assertEquals(0, cwBarRow1.startCol)
        assertEquals(2, cwBarRow1.endCol)
        assertTrue(cwBarRow1.continuesBefore)
        assertFalse(cwBarRow1.continuesAfter)

        // Week view on Dec 6..12 (Sun..Sat) must show cwBarRow1 as a single 3-column span (cols 0..2)
        val weekState = cache.buildCalendarRenderState(
            dataset = dataset,
            viewMode = CalendarViewMode.WEEK,
            selectedDateMillis = utcMillis(2026, 12, 8, 9, 0),
            weekStartDay = WeekStartDay.SUNDAY,
            calendarColorsById = emptyMap(),
            holidaysByDate = emptyMap(),
            nowMillis = utcMillis(2026, 12, 8, 9, 0)
        ).weekModel!!
        assertEquals(1, weekState.allDaySpanBars.size)
        val weekBar = weekState.allDaySpanBars.first()
        assertEquals(0, weekBar.startCol)
        assertEquals(2, weekBar.endCol)
        assertTrue(weekBar.continuesBefore)
        assertFalse(weekBar.continuesAfter)
    }

    // --- 6. GOOGLE CALENDAR WORKING LOCATION EXTRACTION, PRIORITY, EXCLUSION & BACKFILL ---

    @Test
    fun workingLocation_labelResolution_coversAllOfficialTypes_andNeverGuessesFromTitle() {
        val d10 = utcMillis(2026, 12, 10, 0, 0)
        val d11 = utcMillis(2026, 12, 11, 0, 0)

        val home = ScheduleEvent(
            id = "wl_home",
            title = "Home",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_HOME_OFFICE
        )
        assertEquals("自宅", home.resolvedWorkingLocationDisplayLabel)

        val officeNamed = ScheduleEvent(
            id = "wl_office_named",
            title = "Office",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_OFFICE_LOCATION,
            workingLocationLabel = "  Building North 5F  "
        )
        assertEquals("Building North 5F", officeNamed.resolvedWorkingLocationDisplayLabel)

        val officeUnnamed = ScheduleEvent(
            id = "wl_office_blank",
            title = "Office",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_OFFICE_LOCATION,
            workingLocationLabel = "   "
        )
        assertEquals("オフィス", officeUnnamed.resolvedWorkingLocationDisplayLabel)

        val customNamed = ScheduleEvent(
            id = "wl_custom_named",
            title = "Custom",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_CUSTOM_LOCATION,
            workingLocationLabel = "  Client Site Alpha  "
        )
        assertEquals("Client Site Alpha", customNamed.resolvedWorkingLocationDisplayLabel)

        val customBlank = ScheduleEvent(
            id = "wl_custom_blank",
            title = "Custom",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_CUSTOM_LOCATION,
            workingLocationLabel = "   "
        )
        assertTrue(customBlank.isWorkingLocation)
        assertNull(customBlank.resolvedWorkingLocationDisplayLabel)

        // Regular all-day event titled "自宅" or "オフィス" with no workingLocation eventType MUST NOT be treated as workingLocation
        val regularHomeTitle = ScheduleEvent(
            id = "reg_1",
            title = "自宅",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = null,
            locationName = "Sample Location"
        )
        assertFalse(regularHomeTitle.isWorkingLocation)
        assertNull(regularHomeTitle.resolvedWorkingLocationDisplayLabel)
    }

    @Test
    fun workingLocation_excludedFromNormalEventsAndCounts_andNormalAllDayLocationsNeverAppearInPlaceStrips() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { utc })
        val d10 = utcMillis(2026, 12, 10, 0, 0)
        val d11 = utcMillis(2026, 12, 11, 0, 0)
        val d12 = utcMillis(2026, 12, 12, 0, 0)

        // Normal all-day event with a locationName (v8 erroneously put this in place strips)
        val normalAllDay = ScheduleEvent(
            id = "ad_norm",
            title = "Normal AllDay Event",
            startEpochMillis = d10,
            endEpochMillis = d12,
            allDay = true,
            locationName = "Normal AllDay Venue"
        )
        // Normal timed event with a locationName
        val normalTimed = ScheduleEvent(
            id = "tm_norm",
            title = "Normal Timed Meeting",
            startEpochMillis = utcMillis(2026, 12, 10, 14, 0),
            endEpochMillis = utcMillis(2026, 12, 10, 15, 0),
            allDay = false,
            locationName = "Room 301"
        )
        // Working location on Dec 10 (homeOffice -> "自宅")
        val wlDec10 = ScheduleEvent(
            id = "wl_10",
            title = "自宅",
            startEpochMillis = d10,
            endEpochMillis = d11,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_HOME_OFFICE
        )
        // Working location with blank custom label on Dec 11 (must be excluded from normal events AND omitted from place strip)
        val wlBlankDec11 = ScheduleEvent(
            id = "wl_11_blank",
            title = "(勤務場所)",
            startEpochMillis = d11,
            endEpochMillis = d12,
            allDay = true,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_CUSTOM_LOCATION,
            workingLocationLabel = ""
        )

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = listOf(normalAllDay, normalTimed, wlDec10, wlBlankDec11),
            tasks = emptyList(),
            notes = emptyList(),
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )

        // Canonical dataset separates regular events (2) and working locations (2)
        assertEquals(2, dataset.visibleDedupedEvents.size)
        assertEquals(setOf("ad_norm", "tm_norm"), dataset.visibleDedupedEvents.map { it.id }.toSet())
        assertEquals(2, dataset.workingLocationEvents.size)

        // DAY view on Dec 10: shows "自宅", NOT "Normal AllDay Venue"; all-day chips contain ONLY ad_norm
        val day10State = cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d10, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).dayModel!!
        assertEquals("自宅", day10State.workingLocationLabel)
        assertEquals(listOf("ad_norm"), day10State.allDayChips.map { it.event.id })
        assertEquals(listOf("tm_norm"), day10State.positionedBlocks.map { it.event.id })

        // DAY view on Dec 11: blank custom working location omitted from place strip, normal all-day location NOT shown, wl_11_blank NOT in all-day chips
        val day11State = cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d11, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d11).dayModel!!
        assertNull(day11State.workingLocationLabel)
        assertEquals(listOf("ad_norm"), day11State.allDayChips.map { it.event.id })

        // LIST view: Dec 10 shows "自宅", Dec 11 shows null (NOT "Normal AllDay Venue"), workingLocation never in event cards
        val listState = cache.buildCalendarRenderState(dataset, CalendarViewMode.LIST, d10, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).listModel!!
        val sec10 = listState.sections.first { it.dayStartMillis == d10 }
        val sec11 = listState.sections.first { it.dayStartMillis == d11 }
        assertEquals("自宅", sec10.workingLocationLabel)
        assertNull(sec11.workingLocationLabel)
        assertTrue(listState.sections.flatMap { it.events }.none { it.event.isWorkingLocation })

        // WEEK view: Dec 10 (Thu=col 4) has "自宅", Dec 11 (Fri=col 5) is null; all-day span bars have ONLY ad_norm
        val weekState = cache.buildCalendarRenderState(dataset, CalendarViewMode.WEEK, d10, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).weekModel!!
        assertTrue(weekState.hasAnyWorkingLocationInWeek)
        assertEquals("自宅", weekState.workingLocationByDay[4])
        assertNull(weekState.workingLocationByDay[5])
        assertEquals(listOf("ad_norm"), weekState.allDaySpanBars.map { it.event.id })
        assertTrue(weekState.timedBlocksByDay.flatten().none { it.event.isWorkingLocation })

        // MONTH view: Dec 10 cell shows "自宅", Dec 11 cell shows null; no workingLocation in span bars, timed chips, or selectedDayEvents
        val monthState = cache.buildCalendarRenderState(dataset, CalendarViewMode.MONTH, d10, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).monthModel!!
        val dec10Cell = monthState.rows.flatMap { it.cells }.filterNotNull().first { it.dayOfMonth == 10 }
        val dec11Cell = monthState.rows.flatMap { it.cells }.filterNotNull().first { it.dayOfMonth == 11 }
        assertEquals("自宅", dec10Cell.workingLocationLabel)
        assertNull(dec11Cell.workingLocationLabel)
        assertTrue(monthState.rows.flatMap { it.allDaySpanBars }.none { it.event.isWorkingLocation })
        assertTrue(monthState.selectedDayEvents.none { it.event.isWorkingLocation })

        // HOME & bottom summary: excludes workingLocation from items and visibleEventCount (2, not 4)
        val hub = cache.buildHomeHubModel(dataset, emptyMap(), nowMillis = d10)
        assertEquals(2, hub.schedule.visibleEventCount)
        assertEquals("自宅", hub.topStrip.workingLocationLabel)
        assertEquals("次 14:00", hub.bottomSummary.calendarSummaryText)
        assertTrue(hub.schedule.items.none { it.event.isWorkingLocation })
        assertTrue(hub.timelineDays.flatMap { it.allDayEvents + it.timedEntries }.filterIsInstance<com.example.model.HomeTimelineRowModel.EventRow>().none { it.event.isWorkingLocation })
    }

    @Test
    fun workingLocation_overlapPriority_followsOfficialGoogleCalendarRules() {
        val d10 = utcMillis(2026, 12, 10, 0, 0)
        val d11 = utcMillis(2026, 12, 11, 0, 0)

        fun wl(
            id: String,
            label: String,
            start: Long,
            end: Long,
            allDay: Boolean,
            recurringId: String? = null,
            origStart: String? = null,
            created: Long? = null
        ) = ScheduleEvent(
            id = id,
            title = label,
            startEpochMillis = start,
            endEpochMillis = end,
            allDay = allDay,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_CUSTOM_LOCATION,
            workingLocationLabel = label,
            gwsRecurringEventId = recurringId,
            gwsOriginalStartTime = origStart,
            gwsCreatedEpochMillis = created
        )

        // 1. Timed beats all-day
        val allDayWl = wl("a", "AllDay Base", d10, d11, allDay = true)
        val timedWl = wl("b", "Timed Override", utcMillis(2026, 12, 10, 9, 0), utcMillis(2026, 12, 10, 17, 0), allDay = false)
        assertEquals("Timed Override", CalendarDomainLogic.resolveWorkingLocationLabelForDay(listOf(allDayWl, timedWl), d10, utc))

        // 2. Standalone beats recurring & recurring exception
        val recurring = wl("r", "Recurring Office", utcMillis(2026, 12, 10, 9, 0), utcMillis(2026, 12, 10, 17, 0), allDay = false, recurringId = "series_1")
        val exception = wl("ex", "Exception Office", utcMillis(2026, 12, 10, 9, 0), utcMillis(2026, 12, 10, 17, 0), allDay = false, origStart = "2026-12-10T09:00:00Z")
        val standalone = wl("st", "Standalone Site", utcMillis(2026, 12, 10, 9, 0), utcMillis(2026, 12, 10, 17, 0), allDay = false)
        assertEquals("Standalone Site", CalendarDomainLogic.resolveWorkingLocationLabelForDay(listOf(recurring, exception, standalone), d10, utc))

        // 3. Later start time beats earlier start time
        val earlierStart = wl("s1", "Morning Hub", utcMillis(2026, 12, 10, 8, 0), utcMillis(2026, 12, 10, 12, 0), allDay = false)
        val laterStart = wl("s2", "Afternoon Hub", utcMillis(2026, 12, 10, 13, 0), utcMillis(2026, 12, 10, 18, 0), allDay = false)
        assertEquals("Afternoon Hub", CalendarDomainLogic.resolveWorkingLocationLabelForDay(listOf(earlierStart, laterStart), d10, utc))

        // 4. Shorter duration beats longer duration (same start time)
        val longerDur = wl("d1", "Full Shift", utcMillis(2026, 12, 10, 9, 0), utcMillis(2026, 12, 10, 18, 0), allDay = false)
        val shorterDur = wl("d2", "Short Visit", utcMillis(2026, 12, 10, 9, 0), utcMillis(2026, 12, 10, 11, 0), allDay = false)
        assertEquals("Short Visit", CalendarDomainLogic.resolveWorkingLocationLabelForDay(listOf(longerDur, shorterDur), d10, utc))

        // 5. Newer created timestamp beats older created timestamp (same start & duration)
        val olderCreated = wl("c1", "Older Entry", d10, d11, allDay = true, created = 1_000_000L)
        val newerCreated = wl("c2", "Newer Entry", d10, d11, allDay = true, created = 2_000_000L)
        assertEquals("Newer Entry", CalendarDomainLogic.resolveWorkingLocationLabelForDay(listOf(olderCreated, newerCreated), d10, utc))
    }

    @Test
    fun workingLocation_multiDayTimedSpan_appearsOnEveryOverlappedDay() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { utc })
        val d9 = utcMillis(2026, 12, 9, 0, 0)
        val d10 = utcMillis(2026, 12, 10, 0, 0)
        val d11 = utcMillis(2026, 12, 11, 0, 0)
        val d12 = utcMillis(2026, 12, 12, 0, 0)
        val d13 = utcMillis(2026, 12, 13, 0, 0)

        val multiDayTimedWl = ScheduleEvent(
            id = "wl_multi",
            title = "Branch Office",
            startEpochMillis = utcMillis(2026, 12, 10, 22, 0),
            endEpochMillis = utcMillis(2026, 12, 12, 8, 0),
            allDay = false,
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_OFFICE_LOCATION,
            workingLocationLabel = "Branch Office"
        )
        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = listOf(multiDayTimedWl),
            tasks = emptyList(),
            notes = emptyList(),
            places = emptyList(),
            links = emptyList(),
            visibleCalendarIds = null
        )

        // Dec 10, 11, 12 must all resolve "Branch Office"; Dec 9 and Dec 13 must be null
        assertNull(cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d9, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).dayModel!!.workingLocationLabel)
        assertEquals("Branch Office", cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d10, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).dayModel!!.workingLocationLabel)
        assertEquals("Branch Office", cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d11, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).dayModel!!.workingLocationLabel)
        assertEquals("Branch Office", cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d12, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).dayModel!!.workingLocationLabel)
        assertNull(cache.buildCalendarRenderState(dataset, CalendarViewMode.DAY, d13, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).dayModel!!.workingLocationLabel)

        // Week view (Sun Dec 6 .. Sat Dec 12): cols 4 (Thu 10), 5 (Fri 11), 6 (Sat 12) all show "Branch Office", col 3 (Wed 9) is null
        val weekModel = cache.buildCalendarRenderState(dataset, CalendarViewMode.WEEK, d10, WeekStartDay.SUNDAY, emptyMap(), emptyMap(), nowMillis = d10).weekModel!!
        assertNull(weekModel.workingLocationByDay[3])
        assertEquals("Branch Office", weekModel.workingLocationByDay[4])
        assertEquals("Branch Office", weekModel.workingLocationByDay[5])
        assertEquals("Branch Office", weekModel.workingLocationByDay[6])
        assertTrue(weekModel.timedBlocksByDay.flatten().isEmpty())
        assertTrue(weekModel.allDaySpanBars.isEmpty())
    }

    @Test
    fun workingLocation_oneTimeBackfill_updatesExistingInPlaceWithoutDuplicates_retriesOnFailure_thenUsesIncrementalSync() = runBlocking {
        val store = InMemoryGwsSyncStateStore()
        val userId = "test_user"
        // Simulate pre-upgrade v8 state: syncToken exists, backfillVersion == 0,
        // existing workingLocation was saved as a normal all-day event with eventType == null
        store.setCalendarSyncToken(userId, "primary", "v8_token")
        assertEquals(0, store.getCalendarBackfillVersion(userId, "primary"))

        val existingNormal = ScheduleEvent(
            id = "doc_norm_v8",
            userId = userId,
            title = "Regular Meeting",
            startEpochMillis = utcMillis(2026, 12, 16, 10, 0),
            endEpochMillis = utcMillis(2026, 12, 16, 11, 0),
            allDay = false,
            syncSource = SyncSource.GWS_CALENDAR.wireValue,
            gwsEventId = "gws_norm_1",
            gwsCalendarId = "primary"
        )
        val existingLegacyWl = ScheduleEvent(
            id = "doc_wl_v8",
            userId = userId,
            title = "自宅",
            startEpochMillis = utcMillis(2026, 12, 16, 0, 0),
            endEpochMillis = utcMillis(2026, 12, 17, 0, 0) - 1L,
            allDay = true,
            syncSource = SyncSource.GWS_CALENDAR.wireValue,
            gwsEventId = "gws_wl_1",
            gwsCalendarId = "primary",
            eventType = null
        )
        val db = linkedMapOf(
            existingNormal.id to existingNormal,
            existingLegacyWl.id to existingLegacyWl
        )

        // Attempt 1: backfill fails with network error -> existing records preserved, backfillVersion remains 0, v8_token preserved
        var threw = false
        try {
            GwsDiffEngine.syncCalendarsIncremental(
                userId = userId,
                targetCalendars = listOf("primary"),
                existingEvents = db.values.toList(),
                syncStateStore = store,
                nowMillis = utcMillis(2026, 12, 16, 9, 0),
                fetchEventsPage = { _, syncToken, timeMin, timeMax, _ ->
                    assertNull(syncToken) // Must ignore v8_token during backfill
                    assertTrue(timeMin != null && timeMax != null)
                    throw IOException("Transient network error during backfill")
                },
                commitCalendarBatch = { _, _ -> Result.success(0) }
            )
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(0, store.getCalendarBackfillVersion(userId, "primary"))
        assertEquals("v8_token", store.getCalendarSyncToken(userId, "primary"))
        assertEquals(2, db.size)

        // Attempt 2: backfill succeeds -> updates doc_wl_v8 IN PLACE (same id, zero duplicates), skips unchanged doc_norm_v8
        val backfillTokensSeen = mutableListOf<String?>()
        val mBackfill = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = db.values.toList(),
            syncStateStore = store,
            nowMillis = utcMillis(2026, 12, 16, 9, 0),
            fetchEventsPage = { _, syncToken, timeMin, timeMax, _ ->
                backfillTokensSeen += syncToken
                assertTrue(timeMin != null && timeMax != null)
                GwsCalendarEventsResponse(
                    items = listOf(
                        GwsCalendarEventDto(
                            id = "gws_norm_1",
                            summary = "Regular Meeting",
                            eventType = "default",
                            start = GwsCalendarEventDateTime(dateTime = "2026-12-16T10:00:00Z"),
                            end = GwsCalendarEventDateTime(dateTime = "2026-12-16T11:00:00Z")
                        ),
                        GwsCalendarEventDto(
                            id = "gws_wl_1",
                            summary = "自宅",
                            eventType = "workingLocation",
                            created = "2026-12-01T08:00:00Z",
                            workingLocationProperties = GwsWorkingLocationPropertiesDto(type = "homeOffice"),
                            start = GwsCalendarEventDateTime(date = "2026-12-16"),
                            end = GwsCalendarEventDateTime(date = "2026-12-17")
                        )
                    ),
                    nextSyncToken = "v9_token_1"
                )
            },
            commitCalendarBatch = { upserts, deletes ->
                upserts.forEach { evt ->
                    assertTrue("Backfill must update existing doc in place", evt.id.isNotBlank())
                    db[evt.id] = evt
                }
                deletes.forEach { db.remove(it) }
                Result.success(upserts.size + deletes.size)
            }
        )
        assertEquals(listOf<String?>(null), backfillTokensSeen)
        assertFalse(mBackfill.usedIncremental)
        assertEquals(1, mBackfill.upsertedCount) // ONLY doc_wl_v8 updated; doc_norm_v8 skipped!
        assertEquals(1, mBackfill.skippedUnchangedCount)
        assertEquals(2, db.size) // Zero duplicates
        val updatedWl = db["doc_wl_v8"]!!
        assertTrue(updatedWl.isWorkingLocation)
        assertEquals("自宅", updatedWl.resolvedWorkingLocationDisplayLabel)
        assertEquals(GwsDiffEngine.CALENDAR_BACKFILL_VERSION, store.getCalendarBackfillVersion(userId, "primary"))
        assertEquals("v9_token_1", store.getCalendarSyncToken(userId, "primary"))

        // Attempt 3: next sync resumes normal incremental sync using v9_token_1
        var seenToken3: String? = null
        val mNext = GwsDiffEngine.syncCalendarsIncremental(
            userId = userId,
            targetCalendars = listOf("primary"),
            existingEvents = db.values.toList(),
            syncStateStore = store,
            fetchEventsPage = { _, syncToken, timeMin, timeMax, _ ->
                seenToken3 = syncToken
                assertNull(timeMin)
                assertNull(timeMax)
                GwsCalendarEventsResponse(items = emptyList(), nextSyncToken = "v9_token_2")
            },
            commitCalendarBatch = { _, _ -> Result.success(0) }
        )
        assertTrue(mNext.usedIncremental)
        assertEquals("v9_token_1", seenToken3)
        assertEquals("v9_token_2", store.getCalendarSyncToken(userId, "primary"))
    }

    @Test
    fun workingLocation_eventTypesSelection_400Fallback_andEventMetaCodecRoundTrip() = runBlocking {
        // Primary calendar includes all 6 eventTypes (including birthday); secondary/shared omits eventTypes
        val expectedAllSix = listOf(
            "default",
            "focusTime",
            "fromGmail",
            "outOfOffice",
            "birthday",
            "workingLocation"
        )
        assertEquals(expectedAllSix, GwsDiffEngine.PRIMARY_CALENDAR_EVENT_TYPES)
        assertEquals(expectedAllSix, GwsDiffEngine.resolveEventTypesForCalendar("primary", null))
        assertEquals(expectedAllSix, GwsDiffEngine.resolveEventTypesForCalendar("primary-cal-id", "primary-cal-id"))
        assertNull(GwsDiffEngine.resolveEventTypesForCalendar("shared-cal-id", "primary-cal-id"))

        // 400 fallback on full fetch falls back cleanly to eventTypes = null without dropping normal events
        val attemptedTypes = mutableListOf<List<String>?>()
        var fallbackNotified = false
        val resp = GwsDiffEngine.fetchEventsPageWithEventTypesFallback(
            eventTypes = GwsDiffEngine.PRIMARY_CALENDAR_EVENT_TYPES,
            syncToken = null,
            isEventTypesRejectedError = { it is IllegalArgumentException },
            onFallbackTriggered = { fallbackNotified = true }
        ) { effectiveTypes ->
            attemptedTypes += effectiveTypes
            if (effectiveTypes != null) throw IllegalArgumentException("Simulated HTTP 400 on eventTypes")
            GwsCalendarEventsResponse(
                items = listOf(GwsCalendarEventDto(id = "norm_1", summary = "Survived Event"))
            )
        }
        assertTrue(fallbackNotified)
        assertEquals(2, attemptedTypes.size)
        assertEquals(GwsDiffEngine.PRIMARY_CALENDAR_EVENT_TYPES, attemptedTypes[0])
        assertNull(attemptedTypes[1])
        assertEquals(1, resp.items?.size)

        // EventMetaCodec round-trip preserves workingLocation + priority fields and strips cleanly
        val wl = ScheduleEvent(
            id = "e_wl",
            title = "Office",
            description = "Original note",
            eventType = ScheduleEvent.EVENT_TYPE_WORKING_LOCATION,
            workingLocationType = ScheduleEvent.WL_TYPE_OFFICE_LOCATION,
            workingLocationLabel = "Building East",
            gwsRecurringEventId = "rec_99",
            gwsOriginalStartTime = "2026-12-16",
            gwsCreatedEpochMillis = 1_765_000_000_000L
        )
        val encoded = EventMetaCodec.encodeDescriptionForFirestore(wl)
        assertTrue(encoded != null && encoded.contains("[[lp:eventmeta:"))
        val decoded = EventMetaCodec.decodeEvent(wl.copy(description = encoded, eventType = null, workingLocationType = null, workingLocationLabel = null, gwsRecurringEventId = null, gwsOriginalStartTime = null, gwsCreatedEpochMillis = null))
        assertEquals("Original note", decoded.description)
        assertEquals(ScheduleEvent.EVENT_TYPE_WORKING_LOCATION, decoded.eventType)
        assertEquals(ScheduleEvent.WL_TYPE_OFFICE_LOCATION, decoded.workingLocationType)
        assertEquals("Building East", decoded.workingLocationLabel)
        assertEquals("rec_99", decoded.gwsRecurringEventId)
        assertEquals("2026-12-16", decoded.gwsOriginalStartTime)
        assertEquals(1_765_000_000_000L, decoded.gwsCreatedEpochMillis)
        assertEquals("Original note", EventMetaCodec.stripMetadataFromText(encoded))

        // Normal event with no metadata keeps clean description (no wrapper)
        val regular = ScheduleEvent(id = "e_reg", title = "Normal", description = "Plain text")
        assertEquals("Plain text", EventMetaCodec.encodeDescriptionForFirestore(regular))
    }

    @Test
    fun homeHubAndBottomSummary_shareCanonicalDataset_andSortTasksAndNotes() {
        val cache = CalendarDisplayCache(maxRangeEntriesPerView = 16, timeZoneProvider = { utc })
        val now = utcMillis(2026, 12, 16, 10, 0)
        val rawEvents = listOf(
            ScheduleEvent(id = "e1", title = "Visible Event", startEpochMillis = now, endEpochMillis = now + 3_600_000L, syncSource = SyncSource.GWS_CALENDAR.wireValue, gwsEventId = "g1", gwsCalendarId = "primary"),
            ScheduleEvent(id = "e1_dup", title = "Visible Event", startEpochMillis = now, endEpochMillis = now + 3_600_000L, syncSource = SyncSource.GWS_CALENDAR.wireValue, gwsEventId = "g1", gwsCalendarId = "primary"),
            ScheduleEvent(id = "e_hid", title = "Hidden Event", startEpochMillis = now, endEpochMillis = now + 3_600_000L, syncSource = SyncSource.GWS_CALENDAR.wireValue, gwsEventId = "g2", gwsCalendarId = "other")
        )
        val tasks = listOf(
            TaskItem(id = "t_done", title = "Completed Task", completed = true, dueEpochMillis = now),
            TaskItem(id = "t_nodue_low", title = "No Due Low", completed = false, priority = "LOW"),
            TaskItem(id = "t_later", title = "Later Due", completed = false, dueEpochMillis = now + 172_800_000L),
            TaskItem(id = "t_soon", title = "Soon Due", completed = false, dueEpochMillis = now + 86_400_000L)
        )
        val notes = listOf(
            NoteItem(id = "n_unpinned", title = "Regular Note", content = "Body A"),
            NoteItem(id = "n_pinned", title = "Pinned Note", content = "Body B", pinned = true)
        )
        val places = listOf(
            com.example.model.SavedPlace(id = "p1", name = "Place A"),
            com.example.model.SavedPlace(id = "p2", name = "Place B")
        )

        val dataset = cache.getOrBuildCanonicalDataset(
            rawEvents = rawEvents,
            tasks = tasks,
            notes = notes,
            places = places,
            links = emptyList(),
            visibleCalendarIds = setOf("primary")
        )
        val hub1 = cache.buildHomeHubModel(dataset, emptyMap(), nowMillis = now)
        val hub2 = cache.buildHomeHubModel(dataset, emptyMap(), nowMillis = now)

        assertEquals(hub1, hub2)
        assertEquals(1, cache.stats().canonicalBuildCount)
        assertEquals(1, cache.stats().rangeCacheHitCount)

        // Bottom summary uses real canonical today/7d counts without fabrication
        assertEquals("次 10:00", hub1.bottomSummary.calendarSummaryText)
        assertEquals("超過0・今日0", hub1.bottomSummary.tasksSummaryText)
        assertEquals("7日更新 0件", hub1.bottomSummary.notesSummaryText)
        assertEquals("今日の場所 0件", hub1.bottomSummary.mapSummaryText)

        // Incomplete tasks ordered: due date ascending -> no due
        assertEquals(listOf("t_soon", "t_later", "t_nodue_low"), hub1.tasks.map { it.task.id })
        // Pinned notes first
        assertEquals(listOf("n_pinned", "n_unpinned"), hub1.notes.map { it.note.id })
    }
}
