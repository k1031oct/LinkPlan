package com.example.data

import android.content.Context
import com.example.model.AppThemeId
import com.example.model.CalendarViewMode
import com.example.model.DriveFolderRef
import com.example.model.GwsCalendarInfo
import com.example.model.HolidayCountry
import com.example.model.HolidayDayEntry
import com.example.model.ThemeMode
import com.example.model.WeekStartDay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface AppThemePreferencesStore {
    fun getTheme(userId: String = ""): AppThemeId
    fun setTheme(theme: AppThemeId, userId: String = "")
    fun getThemeMode(userId: String = ""): ThemeMode
    fun setThemeMode(mode: ThemeMode, userId: String = "")
}

object NoOpAppThemePreferencesStore : AppThemePreferencesStore {
    override fun getTheme(userId: String): AppThemeId = AppThemeId.PAPER
    override fun setTheme(theme: AppThemeId, userId: String) = Unit
    override fun getThemeMode(userId: String): ThemeMode = ThemeMode.SYSTEM
    override fun setThemeMode(mode: ThemeMode, userId: String) = Unit
}

class SharedPrefsAppThemePreferencesStore(context: Context) : AppThemePreferencesStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getTheme(userId: String): AppThemeId {
        val raw = if (userId.isNotBlank()) {
            prefs.getString(keyFor(userId), null) ?: prefs.getString(GLOBAL_KEY, null)
        } else {
            prefs.getString(GLOBAL_KEY, null)
        }
        return AppThemeId.fromWire(raw)
    }

    override fun setTheme(theme: AppThemeId, userId: String) {
        prefs.edit().apply {
            putString(GLOBAL_KEY, theme.wireValue)
            if (userId.isNotBlank()) {
                putString(keyFor(userId), theme.wireValue)
            }
            apply()
        }
    }

    override fun getThemeMode(userId: String): ThemeMode {
        val raw = if (userId.isNotBlank()) {
            prefs.getString(modeKeyFor(userId), null) ?: prefs.getString(GLOBAL_MODE_KEY, null)
        } else {
            prefs.getString(GLOBAL_MODE_KEY, null)
        }
        return ThemeMode.fromWire(raw)
    }

    override fun setThemeMode(mode: ThemeMode, userId: String) {
        prefs.edit().apply {
            putString(GLOBAL_MODE_KEY, mode.wireValue)
            if (userId.isNotBlank()) {
                putString(modeKeyFor(userId), mode.wireValue)
            }
            apply()
        }
    }

    private fun keyFor(userId: String): String = "app_theme_$userId"
    private fun modeKeyFor(userId: String): String = "app_theme_mode_$userId"

    companion object {
        private const val PREFS_NAME = "linkplan_ui_prefs"
        private const val GLOBAL_KEY = "app_theme_global"
        private const val GLOBAL_MODE_KEY = "app_theme_mode_global"
    }
}

interface CalendarViewModeStore {
    fun getMode(userId: String): CalendarViewMode
    fun setMode(userId: String, mode: CalendarViewMode)
}

object NoOpCalendarViewModeStore : CalendarViewModeStore {
    override fun getMode(userId: String): CalendarViewMode = CalendarViewMode.MONTH
    override fun setMode(userId: String, mode: CalendarViewMode) = Unit
}

class SharedPrefsCalendarViewModeStore(context: Context) : CalendarViewModeStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getMode(userId: String): CalendarViewMode {
        val key = keyFor(userId)
        val raw = prefs.getString(key, null) ?: prefs.getString(DEFAULT_KEY, null)
        return CalendarViewMode.fromWire(raw)
    }

    override fun setMode(userId: String, mode: CalendarViewMode) {
        prefs.edit()
            .putString(keyFor(userId), mode.wireValue)
            .putString(DEFAULT_KEY, mode.wireValue)
            .apply()
    }

    private fun keyFor(userId: String): String =
        if (userId.isBlank()) DEFAULT_KEY else "calendar_view_mode_$userId"

    companion object {
        private const val PREFS_NAME = "linkplan_ui_prefs"
        private const val DEFAULT_KEY = "calendar_view_mode_default"
    }
}

interface CalendarPreferencesStore {
    fun getVisibleCalendarIds(userId: String): Set<String>?
    fun setVisibleCalendarIds(userId: String, ids: Set<String>)
    fun getWriteCalendarId(userId: String): String
    fun setWriteCalendarId(userId: String, calendarId: String)
    fun getCachedCalendars(userId: String): List<GwsCalendarInfo>
    fun setCachedCalendars(userId: String, calendars: List<GwsCalendarInfo>)
    fun getHolidayCountry(userId: String): HolidayCountry
    fun setHolidayCountry(userId: String, country: HolidayCountry)
    fun getCachedHolidays(country: HolidayCountry): List<HolidayDayEntry>
    fun setCachedHolidays(country: HolidayCountry, entries: List<HolidayDayEntry>)
    fun getWeekStartDay(userId: String): WeekStartDay
    fun setWeekStartDay(userId: String, day: WeekStartDay)
}

object NoOpCalendarPreferencesStore : CalendarPreferencesStore {
    override fun getVisibleCalendarIds(userId: String): Set<String>? = null
    override fun setVisibleCalendarIds(userId: String, ids: Set<String>) = Unit
    override fun getWriteCalendarId(userId: String): String = "primary"
    override fun setWriteCalendarId(userId: String, calendarId: String) = Unit
    override fun getCachedCalendars(userId: String): List<GwsCalendarInfo> = emptyList()
    override fun setCachedCalendars(userId: String, calendars: List<GwsCalendarInfo>) = Unit
    override fun getHolidayCountry(userId: String): HolidayCountry = HolidayCountry.JAPAN
    override fun setHolidayCountry(userId: String, country: HolidayCountry) = Unit
    override fun getCachedHolidays(country: HolidayCountry): List<HolidayDayEntry> = emptyList()
    override fun setCachedHolidays(country: HolidayCountry, entries: List<HolidayDayEntry>) = Unit
    override fun getWeekStartDay(userId: String): WeekStartDay = WeekStartDay.SUNDAY
    override fun setWeekStartDay(userId: String, day: WeekStartDay) = Unit
}

class SharedPrefsCalendarPreferencesStore(context: Context) : CalendarPreferencesStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getVisibleCalendarIds(userId: String): Set<String>? {
        val raw = prefs.getString("visible_cals_$userId", null) ?: return null
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val set = LinkedHashSet<String>()
        for (i in 0 until arr.length()) {
            val id = arr.optString(i).trim()
            if (id.isNotEmpty()) set.add(id)
        }
        return set
    }

    override fun setVisibleCalendarIds(userId: String, ids: Set<String>) {
        val arr = JSONArray()
        ids.sorted().forEach { arr.put(it) }
        prefs.edit().putString("visible_cals_$userId", arr.toString()).apply()
    }

    override fun getWriteCalendarId(userId: String): String =
        prefs.getString("write_cal_$userId", null)?.takeIf { it.isNotBlank() } ?: "primary"

    override fun setWriteCalendarId(userId: String, calendarId: String) {
        prefs.edit().putString("write_cal_$userId", calendarId.ifBlank { "primary" }).apply()
    }

    override fun getCachedCalendars(userId: String): List<GwsCalendarInfo> {
        val raw = prefs.getString("cached_cals_$userId", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = mutableListOf<GwsCalendarInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
            list += GwsCalendarInfo(
                id = id,
                summary = obj.optString("summary", id),
                backgroundColorHex = obj.optString("bg").takeIf { it.isNotBlank() },
                primary = obj.optBoolean("primary", false),
                accessRole = obj.optString("role", "reader")
            )
        }
        return list
    }

    override fun setCachedCalendars(userId: String, calendars: List<GwsCalendarInfo>) {
        val arr = JSONArray()
        calendars.forEach { cal ->
            arr.put(
                JSONObject().apply {
                    put("id", cal.id)
                    put("summary", cal.summary)
                    put("bg", cal.backgroundColorHex.orEmpty())
                    put("primary", cal.primary)
                    put("role", cal.accessRole)
                }
            )
        }
        prefs.edit().putString("cached_cals_$userId", arr.toString()).apply()
    }

    override fun getHolidayCountry(userId: String): HolidayCountry =
        HolidayCountry.fromWire(prefs.getString("holiday_country_$userId", null))

    override fun setHolidayCountry(userId: String, country: HolidayCountry) {
        prefs.edit().putString("holiday_country_$userId", country.wireValue).apply()
    }

    override fun getCachedHolidays(country: HolidayCountry): List<HolidayDayEntry> {
        if (country == HolidayCountry.NONE) return emptyList()
        val raw = prefs.getString("cached_holidays_${country.wireValue}", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val list = mutableListOf<HolidayDayEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val d = obj.optString("d").takeIf { it.isNotBlank() } ?: continue
            val t = obj.optString("t").takeIf { it.isNotBlank() } ?: continue
            list += HolidayDayEntry(dateKey = d, title = t)
        }
        return list
    }

    override fun setCachedHolidays(country: HolidayCountry, entries: List<HolidayDayEntry>) {
        if (country == HolidayCountry.NONE) return
        val arr = JSONArray()
        entries.forEach { entry ->
            arr.put(
                JSONObject().apply {
                    put("d", entry.dateKey)
                    put("t", entry.title)
                }
            )
        }
        prefs.edit().putString("cached_holidays_${country.wireValue}", arr.toString()).apply()
    }

    override fun getWeekStartDay(userId: String): WeekStartDay =
        WeekStartDay.fromWire(prefs.getString("week_start_$userId", null))

    override fun setWeekStartDay(userId: String, day: WeekStartDay) {
        prefs.edit().putString("week_start_$userId", day.wireValue).apply()
    }

    companion object {
        private const val PREFS_NAME = "linkplan_calendar_prefs"
    }
}

enum class PlacesEndpointQuota(val keyPrefix: String, val dailyLimit: Int) {
    AUTOCOMPLETE("ac", 320),
    DETAILS("det", 320),
    SEARCH_TEXT("st", 160)
}

interface PlacesQuotaStore {
    fun canConsume(endpoint: PlacesEndpointQuota, nowMillis: Long = System.currentTimeMillis()): Boolean
    fun tryConsume(endpoint: PlacesEndpointQuota, nowMillis: Long = System.currentTimeMillis()): Boolean
    fun remainingToday(endpoint: PlacesEndpointQuota, nowMillis: Long = System.currentTimeMillis()): Int
}

class InMemoryPlacesQuotaStore : PlacesQuotaStore {
    private val counts = mutableMapOf<String, Int>()

    private fun key(endpoint: PlacesEndpointQuota, nowMillis: Long): String {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        return "${endpoint.keyPrefix}_$day"
    }

    @Synchronized
    override fun canConsume(endpoint: PlacesEndpointQuota, nowMillis: Long): Boolean {
        val used = counts[key(endpoint, nowMillis)] ?: 0
        return used < endpoint.dailyLimit
    }

    @Synchronized
    override fun tryConsume(endpoint: PlacesEndpointQuota, nowMillis: Long): Boolean {
        val k = key(endpoint, nowMillis)
        val used = counts[k] ?: 0
        if (used >= endpoint.dailyLimit) return false
        counts[k] = used + 1
        return true
    }

    @Synchronized
    override fun remainingToday(endpoint: PlacesEndpointQuota, nowMillis: Long): Int {
        val used = counts[key(endpoint, nowMillis)] ?: 0
        return (endpoint.dailyLimit - used).coerceAtLeast(0)
    }
}

class SharedPrefsPlacesQuotaStore(context: Context) : PlacesQuotaStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun dayKey(nowMillis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))

    private fun countKey(endpoint: PlacesEndpointQuota, day: String): String =
        "places_quota_${endpoint.keyPrefix}_$day"

    @Synchronized
    override fun canConsume(endpoint: PlacesEndpointQuota, nowMillis: Long): Boolean {
        val day = dayKey(nowMillis)
        val used = prefs.getInt(countKey(endpoint, day), 0)
        return used < endpoint.dailyLimit
    }

    @Synchronized
    override fun tryConsume(endpoint: PlacesEndpointQuota, nowMillis: Long): Boolean {
        val day = dayKey(nowMillis)
        val k = countKey(endpoint, day)
        val used = prefs.getInt(k, 0)
        if (used >= endpoint.dailyLimit) return false
        prefs.edit().putInt(k, used + 1).apply()
        return true
    }

    @Synchronized
    override fun remainingToday(endpoint: PlacesEndpointQuota, nowMillis: Long): Int {
        val day = dayKey(nowMillis)
        val used = prefs.getInt(countKey(endpoint, day), 0)
        return (endpoint.dailyLimit - used).coerceAtLeast(0)
    }

    companion object {
        private const val PREFS_NAME = "linkplan_places_quota"
    }
}

interface DriveFolderPreferencesStore {
    fun getDefaultFolder(userId: String): DriveFolderRef
    fun setDefaultFolder(userId: String, folder: DriveFolderRef)
}

object NoOpDriveFolderPreferencesStore : DriveFolderPreferencesStore {
    override fun getDefaultFolder(userId: String): DriveFolderRef = DriveFolderRef.MY_DRIVE_ROOT
    override fun setDefaultFolder(userId: String, folder: DriveFolderRef) = Unit
}

class SharedPrefsDriveFolderPreferencesStore(context: Context) : DriveFolderPreferencesStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getDefaultFolder(userId: String): DriveFolderRef {
        val prefix = prefixFor(userId)
        val id = prefs.getString("${prefix}_id", null)?.takeIf { it.isNotBlank() }
            ?: return DriveFolderRef.MY_DRIVE_ROOT
        val name = prefs.getString("${prefix}_name", null)?.takeIf { it.isNotBlank() }
            ?: "マイドライブ"
        val path = prefs.getString("${prefix}_path", null)?.takeIf { it.isNotBlank() }
            ?: name
        val isShared = prefs.getBoolean("${prefix}_shared", false)
        return DriveFolderRef(id = id, name = name, pathDisplay = path, isShared = isShared)
    }

    override fun setDefaultFolder(userId: String, folder: DriveFolderRef) {
        val prefix = prefixFor(userId)
        prefs.edit()
            .putString("${prefix}_id", folder.id)
            .putString("${prefix}_name", folder.name)
            .putString("${prefix}_path", folder.pathDisplay)
            .putBoolean("${prefix}_shared", folder.isShared)
            .apply()
    }

    private fun prefixFor(userId: String): String =
        if (userId.isBlank()) "drive_folder_default" else "drive_folder_$userId"

    companion object {
        private const val PREFS_NAME = "linkplan_ui_prefs"
    }
}
