package com.example

import com.example.data.InMemoryPlacesQuotaStore
import com.example.data.PlacesEndpointQuota
import com.example.data.map.GooglePlacesNewApi
import com.example.model.AppThemeId
import com.example.model.CalendarDomainLogic
import com.example.model.DriveDomainLogic
import com.example.model.GwsCalendarInfo
import com.example.model.HolidayCountry
import com.example.model.NoteDomainLogic
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.PlaceCategory
import com.example.model.PlaceDomainLogic
import com.example.model.PlaceMetaCodec
import com.example.model.PlaceSource
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.ThemeMode
import com.example.model.WeekStartDay
import com.example.ui.theme.adjustCalendarColorForSurface
import com.example.ui.theme.resolveDarkTheme
import com.example.ui.theme.themeColorSchemeFor
import com.example.ui.theme.themeSemanticColorsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LinkPlanAdditionsTest {

    private val jst = TimeZone.getTimeZone("Asia/Tokyo")

    private fun jstMillis(year: Int, month1Based: Int, day: Int, hour: Int = 9): Long {
        return Calendar.getInstance(jst).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month1Based - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // --- 追加1: カレンダー表示切替・書込可否・週開始曜日・祝日 ---

    @Test
    fun calendarVisibility_hidingAndRestoringPreservesLocalAndLegacyEvents() {
        val evPrimary = ScheduleEvent(
            id = "e_primary",
            title = "テスト定例",
            startEpochMillis = jstMillis(2026, 7, 1),
            endEpochMillis = jstMillis(2026, 7, 1, 10),
            syncSource = SyncSource.GWS_CALENDAR.wireValue,
            gwsCalendarId = "primary"
        )
        val evSecondary = ScheduleEvent(
            id = "e_sub",
            title = "サブ予定",
            startEpochMillis = jstMillis(2026, 7, 1, 11),
            endEpochMillis = jstMillis(2026, 7, 1, 12),
            syncSource = SyncSource.GWS_CALENDAR.wireValue,
            gwsCalendarId = "shared_cal_id"
        )
        val evLegacyNull = ScheduleEvent(
            id = "e_legacy",
            title = "旧データ予定",
            startEpochMillis = jstMillis(2026, 7, 1, 13),
            endEpochMillis = jstMillis(2026, 7, 1, 14),
            syncSource = SyncSource.GWS_CALENDAR.wireValue,
            gwsCalendarId = null
        )
        val evLocalBlank = ScheduleEvent(
            id = "e_local",
            title = "ローカル予定",
            startEpochMillis = jstMillis(2026, 7, 1, 15),
            endEpochMillis = jstMillis(2026, 7, 1, 16),
            syncSource = SyncSource.LOCAL.wireValue,
            gwsCalendarId = ""
        )
        val all = listOf(evPrimary, evSecondary, evLegacyNull, evLocalBlank)

        // Null filter shows all
        assertEquals(4, CalendarDomainLogic.filterVisibleCalendarEvents(all, null).size)

        // Hide shared_cal_id -> secondary hidden, primary + legacy null + local blank stay visible
        val onlyPrimaryVisible = CalendarDomainLogic.filterVisibleCalendarEvents(all, setOf("primary"))
        assertEquals(listOf("e_primary", "e_legacy", "e_local"), onlyPrimaryVisible.map { it.id })

        // Re-enable shared_cal_id -> immediately restored from existing snapshot without re-sync
        val restored = CalendarDomainLogic.filterVisibleCalendarEvents(all, setOf("primary", "shared_cal_id"))
        assertEquals(4, restored.size)
        assertTrue(restored.any { it.id == "e_sub" })
    }

    @Test
    fun calendarInfo_writableCheckExcludesReaderAndFreeBusy() {
        assertTrue(GwsCalendarInfo(id = "c1", summary = "メイン", accessRole = "owner").isWritable)
        assertTrue(GwsCalendarInfo(id = "c2", summary = "共有編集", accessRole = "writer").isWritable)
        assertFalse(GwsCalendarInfo(id = "c3", summary = "閲覧のみ", accessRole = "reader").isWritable)
        assertFalse(GwsCalendarInfo(id = "c4", summary = "予定時間のみ", accessRole = "freeBusyReader").isWritable)
    }

    @Test
    fun weekStartDay_shiftsWeekDaysAndMonthLeadingEmptyColumns() {
        // 2026-06-01 is Monday
        val mondayJune1 = jstMillis(2026, 6, 1)

        val sundayWeek = CalendarDomainLogic.weekDaysFor(mondayJune1, WeekStartDay.SUNDAY, jst)
        val mondayWeek = CalendarDomainLogic.weekDaysFor(mondayJune1, WeekStartDay.MONDAY, jst)

        val sunFirstCal = Calendar.getInstance(jst).apply { timeInMillis = sundayWeek.first() }
        val monFirstCal = Calendar.getInstance(jst).apply { timeInMillis = mondayWeek.first() }

        assertEquals(Calendar.SUNDAY, sunFirstCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(Calendar.MAY, sunFirstCal.get(Calendar.MONTH))
        assertEquals(31, sunFirstCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.MONDAY, monFirstCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(1, monFirstCal.get(Calendar.DAY_OF_MONTH))

        assertEquals(listOf("日", "月", "火", "水", "木", "金", "土"), CalendarDomainLogic.weekdayLabels(WeekStartDay.SUNDAY))
        assertEquals(listOf("月", "火", "水", "木", "金", "土", "日"), CalendarDomainLogic.weekdayLabels(WeekStartDay.MONDAY))

        // June 1, 2026 is Monday -> Sunday-start month has 1 leading empty cell; Monday-start has 0
        assertEquals(1, CalendarDomainLogic.monthLeadingEmptyColumns(2026, Calendar.JUNE, WeekStartDay.SUNDAY, jst))
        assertEquals(0, CalendarDomainLogic.monthLeadingEmptyColumns(2026, Calendar.JUNE, WeekStartDay.MONDAY, jst))
    }

    @Test
    fun holidayExpansion_handlesSingleExclusiveEndAndMultiDayAndSubstituteHolidays() {
        // Single-day exclusive end.date (2026-05-04 -> 2026-05-05)
        val single = CalendarDomainLogic.expandHolidayDateRange("2026-05-04", "2026-05-05", "みどりの日")
        assertEquals(1, single.size)
        assertEquals("2026-05-04", single.first().dateKey)
        assertEquals("みどりの日", single.first().title)

        // Multi-day exclusive end.date (2026-01-01 -> 2026-01-03) -> 2 days
        val multi = CalendarDomainLogic.expandHolidayDateRange("2026-01-01", "2026-01-03", "正月")
        assertEquals(listOf("2026-01-01", "2026-01-02"), multi.map { it.dateKey })

        // Substitute / citizens' holiday returned verbatim without fabrication
        val sub = CalendarDomainLogic.expandHolidayDateRange("2026-09-22", "2026-09-23", "国民の休日")
        assertEquals(1, sub.size)
        assertEquals("国民の休日", sub.first().title)

        // Country list includes 8 countries + NONE, default JAPAN
        assertEquals(HolidayCountry.JAPAN, HolidayCountry.fromWire(null))
        assertEquals(9, HolidayCountry.entries.size)
        assertNull(HolidayCountry.NONE.calendarId)
    }

    // --- 追加2: メモ種別スワイプ・検索条件保持 ---

    @Test
    fun noteCategorySwipe_clampsAtEndsWithoutWrappingAndPreservesSearchQuery() {
        assertEquals(NoteFilterCategory.DOCUMENT, NoteDomainLogic.adjacentNoteCategory(NoteFilterCategory.ALL, 1))
        assertEquals(NoteFilterCategory.ALL, NoteDomainLogic.adjacentNoteCategory(NoteFilterCategory.ALL, -1))
        assertEquals(NoteFilterCategory.FILE, NoteDomainLogic.adjacentNoteCategory(NoteFilterCategory.IMAGE, 1))
        assertEquals(NoteFilterCategory.FILE, NoteDomainLogic.adjacentNoteCategory(NoteFilterCategory.FILE, 1))
        assertEquals(NoteFilterCategory.IMAGE, NoteDomainLogic.adjacentNoteCategory(NoteFilterCategory.FILE, -1))

        val docMeta = com.example.model.DriveMetaCodec.encode(
            com.example.model.DriveEntryMetaV2(kind = com.example.model.DriveEntryKind.MANAGED_FILE, parentFolderId = "root_1")
        )
        val doc = NoteItem(id = "n1", title = "設計メモ", content = docMeta, gwsFileId = "f1", gwsMimeType = NoteFormat.GOOGLE_DOC_MIME, syncSource = SyncSource.GWS_DRIVE.wireValue)
        val pdf = NoteItem(id = "n2", title = "設計仕様書.pdf", content = docMeta, gwsFileId = "f2", gwsMimeType = NoteFormat.PDF_MIME, syncSource = SyncSource.GWS_DRIVE.wireValue)
        val img = NoteItem(id = "n3", title = "設計図.png", content = docMeta, gwsFileId = "f3", gwsMimeType = "image/png", syncSource = SyncSource.GWS_DRIVE.wireValue)
        val zip = NoteItem(id = "n4", title = "設計アーカイブ.zip", content = docMeta, gwsFileId = "f4", gwsMimeType = "application/zip", syncSource = SyncSource.GWS_DRIVE.wireValue)

        val allMatch = com.example.model.DriveScopedSearchLogic.searchKnownItems(
            allNotes = listOf(doc, pdf, img, zip),
            query = "設計",
            filterCategory = NoteFilterCategory.ALL,
            mode = com.example.model.NoteSearchScopeMode.FILENAME_ONLY
        )
        assertEquals(4, allMatch.size)

        val pdfMatchWithSameQuery = com.example.model.DriveScopedSearchLogic.searchKnownItems(
            allNotes = listOf(doc, pdf, img, zip),
            query = "設計",
            filterCategory = NoteFilterCategory.PDF,
            mode = com.example.model.NoteSearchScopeMode.FILENAME_ONLY
        )
        assertEquals(listOf("n2"), pdfMatchWithSameQuery.map { it.note.id })
    }

    // --- 追加3: テーマモード分離＆5配色ライト/ダーク対応 ---

    @Test
    fun themeModeAndFiveDualModePalettes_workInLightAndDarkAndMigrateLegacyObsidian() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromWire(null))
        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, systemDark = true))
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, systemDark = false))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemDark = true))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemDark = false))

        assertEquals(5, AppThemeId.entries.size)
        assertEquals(AppThemeId.SLATE, AppThemeId.fromWire("OBSIDIAN"))

        AppThemeId.entries.forEach { themeId ->
            val light = themeColorSchemeFor(themeId, isDark = false)
            val dark = themeColorSchemeFor(themeId, isDark = true)
            assertNotEquals(light.background, dark.background)
            val lightSemantic = themeSemanticColorsFor(themeId, isDark = false)
            val darkSemantic = themeSemanticColorsFor(themeId, isDark = true)
            assertNotEquals(lightSemantic.calendarAccent, darkSemantic.calendarAccent)
        }

        // Google calendar color contrast adjustment returns distinct legible colors on light/dark
        val onLight = adjustCalendarColorForSurface("#039BE5", isDark = false, fallback = androidx.compose.ui.graphics.Color.Blue)
        val onDark = adjustCalendarColorForSurface("#039BE5", isDark = true, fallback = androidx.compose.ui.graphics.Color.Cyan)
        assertNotEquals(onLight, onDark)
    }

    // --- 追加4: 場所カテゴリ4区分＆ボトムパネルグループ化 ---

    @Test
    fun placeCategory_onlyFourVisibleCategoriesWithBackwardCompatAndGroupOrder() {
        assertEquals(listOf(PlaceCategory.HOME, PlaceCategory.WORK, PlaceCategory.FAVORITE, PlaceCategory.OTHER), PlaceCategory.DISPLAY_ORDER)
        assertEquals(PlaceCategory.WORK, PlaceCategory.fromWire("OFFICE"))
        assertEquals(PlaceCategory.WORK, PlaceCategory.fromWire("WORK"))
        assertEquals(PlaceCategory.FAVORITE, PlaceCategory.fromWire("MEETING"))
        assertEquals(PlaceCategory.OTHER, PlaceCategory.fromWire("CAFE"))
        assertEquals(PlaceCategory.OTHER, PlaceCategory.fromWire("CUSTOM"))

        val places = listOf(
            SavedPlace(id = "p_other", name = "スポットA", category = PlaceCategory.OTHER.wireValue),
            SavedPlace(id = "p_home1", name = "自宅1", category = PlaceCategory.HOME.wireValue),
            SavedPlace(id = "p_home2", name = "実家", category = PlaceCategory.HOME.wireValue),
            SavedPlace(id = "p_fav", name = "駅", category = PlaceCategory.FAVORITE.wireValue)
        )
        // Multiple HOME allowed; empty WORK omitted; ordered HOME -> FAVORITE -> OTHER
        val groups = PlaceDomainLogic.groupPlacesByCategory(places)
        assertEquals(listOf(PlaceCategory.HOME, PlaceCategory.FAVORITE, PlaceCategory.OTHER), groups.map { it.category })
        assertEquals(2, groups.first().places.size)
    }

    // --- 追加5: Google Places API (New) 非Enterprise・上限320/320/160・30日TTL・非保存 ---

    @Test
    fun googlePlacesFieldMasks_excludeAllEnterpriseFields() {
        val masks = listOf(
            GooglePlacesNewApi.FIELD_MASK_AUTOCOMPLETE,
            GooglePlacesNewApi.FIELD_MASK_DETAILS_SELECTION,
            GooglePlacesNewApi.FIELD_MASK_COORDINATES_ONLY,
            GooglePlacesNewApi.FIELD_MASK_SEARCH_TEXT
        )
        val forbiddenEnterpriseTokens = listOf(
            "rating", "userRatingCount", "regularOpeningHours", "currentOpeningHours",
            "nationalPhoneNumber", "internationalPhoneNumber", "websiteUri",
            "reviews", "priceLevel", "editorialSummary", "allowsDogs", "reservable"
        )
        masks.forEach { mask ->
            forbiddenEnterpriseTokens.forEach { forbidden ->
                assertFalse("Enterprise field '$forbidden' found in $mask", mask.contains(forbidden, ignoreCase = true))
            }
        }
        assertEquals("id,location", GooglePlacesNewApi.FIELD_MASK_COORDINATES_ONLY)
    }

    @Test
    fun placesQuotaStore_enforces320And320And160AndResetsDaily() {
        val store = InMemoryPlacesQuotaStore()
        val day1 = jstMillis(2026, 7, 10, 12)
        val day2 = jstMillis(2026, 7, 11, 12)

        repeat(320) {
            assertTrue(store.tryConsume(PlacesEndpointQuota.AUTOCOMPLETE, day1))
        }
        assertFalse(store.tryConsume(PlacesEndpointQuota.AUTOCOMPLETE, day1))
        assertEquals(0, store.remainingToday(PlacesEndpointQuota.AUTOCOMPLETE, day1))
        assertTrue(store.canConsume(PlacesEndpointQuota.AUTOCOMPLETE, day2))

        repeat(320) {
            assertTrue(store.tryConsume(PlacesEndpointQuota.DETAILS, day1))
        }
        assertFalse(store.tryConsume(PlacesEndpointQuota.DETAILS, day1))

        repeat(160) {
            assertTrue(store.tryConsume(PlacesEndpointQuota.SEARCH_TEXT, day1))
        }
        assertFalse(store.tryConsume(PlacesEndpointQuota.SEARCH_TEXT, day1))
    }

    @Test
    fun placeMetaAnd30DayTtl_roundTripsAndExcludesExpiredPins() {
        val day0 = 1_700_000_000_000L
        val ttl = PlaceMetaCodec.PLACE_COORDINATE_TTL_MILLIS
        assertEquals(30L * 86_400_000L, ttl)

        val savedGooglePlace = SavedPlace(
            id = "pl1",
            name = "マイ目的地",
            address = "", // Non-persistence of Google-supplied address
            latitude = 35.68,
            longitude = 139.76,
            memo = "ユーザーメモ",
            placeSource = PlaceSource.PLACES,
            googlePlaceId = "ChIJ_test_123",
            coordCachedAtEpochMillis = day0
        )
        val encodedMemo = PlaceMetaCodec.encodeMemoForFirestore(savedGooglePlace)
        val decoded = PlaceMetaCodec.decodePlace(
            savedGooglePlace.copy(memo = encodedMemo, placeSource = PlaceSource.MANUAL, googlePlaceId = null, coordCachedAtEpochMillis = null)
        )
        assertEquals("ユーザーメモ", decoded.memo)
        assertEquals(PlaceSource.PLACES, decoded.placeSource)
        assertEquals("ChIJ_test_123", decoded.googlePlaceId)
        assertEquals(day0, decoded.coordCachedAtEpochMillis)

        // Within 30 days -> valid pin
        assertFalse(PlaceDomainLogic.isGooglePlaceCoordinateExpired(decoded, day0 + ttl - 1000L))
        // After 30 days -> expired and excluded from valid map pins
        val expiredTime = day0 + ttl + 1000L
        assertTrue(PlaceDomainLogic.isGooglePlaceCoordinateExpired(decoded, expiredTime))

        val manualPlace = SavedPlace(
            id = "m1",
            name = "手動ピン",
            address = "任意住所",
            placeSource = PlaceSource.MANUAL
        )
        assertFalse(PlaceDomainLogic.isGooglePlaceCoordinateExpired(manualPlace, expiredTime))

        val validation = PlaceDomainLogic.evaluatePinAvailability(
            places = listOf(decoded, manualPlace),
            nowMillis = expiredTime
        )
        assertEquals(listOf("m1"), validation.validPinPlaces.map { it.id })
        assertTrue(validation.expiredOrUnavailableReasons.containsKey("pl1"))
    }
}
