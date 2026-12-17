package com.example.data.gws

import android.content.Context
import org.json.JSONObject

/**
 * Persists per-account, per-target GWS incremental sync tokens and item change fingerprints.
 * Tokens are treated as sensitive state: stored strictly in MODE_PRIVATE storage and NEVER logged.
 */
interface GwsSyncStateStore {
    fun getCalendarSyncToken(userId: String, calendarId: String): String?
    fun setCalendarSyncToken(userId: String, calendarId: String, syncToken: String)
    fun clearCalendarSyncToken(userId: String, calendarId: String)

    fun getCalendarBackfillVersion(userId: String, calendarId: String): Int
    fun setCalendarBackfillVersion(userId: String, calendarId: String, version: Int)

    fun getDrivePageToken(userId: String): String?
    fun setDrivePageToken(userId: String, pageToken: String)
    fun clearDrivePageToken(userId: String)

    fun getTasksUpdatedMin(userId: String, taskListId: String): String?
    fun setTasksUpdatedMin(userId: String, taskListId: String, updatedMinIso: String)
    fun clearTasksUpdatedMin(userId: String, taskListId: String)

    fun getFingerprints(userId: String, namespace: String): Map<String, String>
    fun setFingerprints(userId: String, namespace: String, fingerprints: Map<String, String>)
    fun clearFingerprints(userId: String, namespace: String)

    fun isCacheIntact(userId: String): Boolean
    fun markCacheValid(userId: String)
}

class InMemoryGwsSyncStateStore : GwsSyncStateStore {
    private val calTokens = mutableMapOf<String, String>()
    private val calBackfillVersions = mutableMapOf<String, Int>()
    private val driveTokens = mutableMapOf<String, String>()
    private val taskWatermarks = mutableMapOf<String, String>()
    private val fingerprints = mutableMapOf<String, Map<String, String>>()
    private val corruptedUsers = mutableSetOf<String>()

    fun simulateCorruption(userId: String) {
        corruptedUsers.add(userId)
    }

    @Synchronized
    override fun getCalendarSyncToken(userId: String, calendarId: String): String? {
        if (userId in corruptedUsers) return null
        return calTokens["$userId|$calendarId"]
    }

    @Synchronized
    override fun setCalendarSyncToken(userId: String, calendarId: String, syncToken: String) {
        if (syncToken.isBlank()) return
        calTokens["$userId|$calendarId"] = syncToken
    }

    @Synchronized
    override fun clearCalendarSyncToken(userId: String, calendarId: String) {
        calTokens.remove("$userId|$calendarId")
    }

    @Synchronized
    override fun getCalendarBackfillVersion(userId: String, calendarId: String): Int {
        if (userId in corruptedUsers) return 0
        return calBackfillVersions["$userId|$calendarId"] ?: 0
    }

    @Synchronized
    override fun setCalendarBackfillVersion(userId: String, calendarId: String, version: Int) {
        calBackfillVersions["$userId|$calendarId"] = version
    }

    @Synchronized
    override fun getDrivePageToken(userId: String): String? {
        if (userId in corruptedUsers) return null
        return driveTokens[userId]
    }

    @Synchronized
    override fun setDrivePageToken(userId: String, pageToken: String) {
        if (pageToken.isBlank()) return
        driveTokens[userId] = pageToken
    }

    @Synchronized
    override fun clearDrivePageToken(userId: String) {
        driveTokens.remove(userId)
    }

    @Synchronized
    override fun getTasksUpdatedMin(userId: String, taskListId: String): String? {
        if (userId in corruptedUsers) return null
        return taskWatermarks["$userId|$taskListId"]
    }

    @Synchronized
    override fun setTasksUpdatedMin(userId: String, taskListId: String, updatedMinIso: String) {
        if (updatedMinIso.isBlank()) return
        taskWatermarks["$userId|$taskListId"] = updatedMinIso
    }

    @Synchronized
    override fun clearTasksUpdatedMin(userId: String, taskListId: String) {
        taskWatermarks.remove("$userId|$taskListId")
    }

    @Synchronized
    override fun getFingerprints(userId: String, namespace: String): Map<String, String> {
        if (userId in corruptedUsers) return emptyMap()
        return fingerprints["$userId|$namespace"].orEmpty()
    }

    @Synchronized
    override fun setFingerprints(userId: String, namespace: String, fingerprints: Map<String, String>) {
        this.fingerprints["$userId|$namespace"] = fingerprints.toMap()
    }

    @Synchronized
    override fun clearFingerprints(userId: String, namespace: String) {
        fingerprints.remove("$userId|$namespace")
    }

    @Synchronized
    override fun isCacheIntact(userId: String): Boolean = userId !in corruptedUsers

    @Synchronized
    override fun markCacheValid(userId: String) {
        corruptedUsers.remove(userId)
    }
}

class SharedPrefsGwsSyncStateStore(context: Context) : GwsSyncStateStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun calKey(userId: String, calendarId: String) = "cal_sync_${userId}_${calendarId.hashCode()}_${calendarId.length}"
    private fun calBackfillKey(userId: String, calendarId: String) = "cal_bfv_${userId}_${calendarId.hashCode()}_${calendarId.length}"
    private fun driveKey(userId: String) = "drive_page_$userId"
    private fun tasksKey(userId: String, taskListId: String) = "tasks_min_${userId}_${taskListId.hashCode()}_${taskListId.length}"
    private fun fpKey(userId: String, namespace: String) = "fp_${userId}_$namespace"
    private fun schemaKey(userId: String) = "schema_v_$userId"

    @Synchronized
    override fun getCalendarSyncToken(userId: String, calendarId: String): String? {
        if (!isCacheIntact(userId) || userId.isBlank() || calendarId.isBlank()) return null
        return prefs.getString(calKey(userId, calendarId), null)?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    override fun setCalendarSyncToken(userId: String, calendarId: String, syncToken: String) {
        if (userId.isBlank() || calendarId.isBlank() || syncToken.isBlank()) return
        prefs.edit()
            .putInt(schemaKey(userId), SCHEMA_VERSION)
            .putString(calKey(userId, calendarId), syncToken)
            .apply()
    }

    @Synchronized
    override fun clearCalendarSyncToken(userId: String, calendarId: String) {
        if (userId.isBlank() || calendarId.isBlank()) return
        prefs.edit().remove(calKey(userId, calendarId)).apply()
    }

    @Synchronized
    override fun getCalendarBackfillVersion(userId: String, calendarId: String): Int {
        if (!isCacheIntact(userId) || userId.isBlank() || calendarId.isBlank()) return 0
        return prefs.getInt(calBackfillKey(userId, calendarId), 0)
    }

    @Synchronized
    override fun setCalendarBackfillVersion(userId: String, calendarId: String, version: Int) {
        if (userId.isBlank() || calendarId.isBlank()) return
        prefs.edit()
            .putInt(schemaKey(userId), SCHEMA_VERSION)
            .putInt(calBackfillKey(userId, calendarId), version)
            .apply()
    }

    @Synchronized
    override fun getDrivePageToken(userId: String): String? {
        if (!isCacheIntact(userId) || userId.isBlank()) return null
        return prefs.getString(driveKey(userId), null)?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    override fun setDrivePageToken(userId: String, pageToken: String) {
        if (userId.isBlank() || pageToken.isBlank()) return
        prefs.edit()
            .putInt(schemaKey(userId), SCHEMA_VERSION)
            .putString(driveKey(userId), pageToken)
            .apply()
    }

    @Synchronized
    override fun clearDrivePageToken(userId: String) {
        if (userId.isBlank()) return
        prefs.edit().remove(driveKey(userId)).apply()
    }

    @Synchronized
    override fun getTasksUpdatedMin(userId: String, taskListId: String): String? {
        if (!isCacheIntact(userId) || userId.isBlank() || taskListId.isBlank()) return null
        return prefs.getString(tasksKey(userId, taskListId), null)?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    override fun setTasksUpdatedMin(userId: String, taskListId: String, updatedMinIso: String) {
        if (userId.isBlank() || taskListId.isBlank() || updatedMinIso.isBlank()) return
        prefs.edit()
            .putInt(schemaKey(userId), SCHEMA_VERSION)
            .putString(tasksKey(userId, taskListId), updatedMinIso)
            .apply()
    }

    @Synchronized
    override fun clearTasksUpdatedMin(userId: String, taskListId: String) {
        if (userId.isBlank() || taskListId.isBlank()) return
        prefs.edit().remove(tasksKey(userId, taskListId)).apply()
    }

    @Synchronized
    override fun getFingerprints(userId: String, namespace: String): Map<String, String> {
        if (!isCacheIntact(userId) || userId.isBlank()) return emptyMap()
        val raw = prefs.getString(fpKey(userId, namespace), null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, String>(obj.length())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) map[k] = v
            }
            map
        } catch (_: Exception) {
            // Corrupted fingerprint map -> safely reset this namespace so caller falls back to full sync
            prefs.edit().remove(fpKey(userId, namespace)).apply()
            emptyMap()
        }
    }

    @Synchronized
    override fun setFingerprints(userId: String, namespace: String, fingerprints: Map<String, String>) {
        if (userId.isBlank()) return
        val obj = JSONObject()
        fingerprints.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) obj.put(k, v)
        }
        prefs.edit()
            .putInt(schemaKey(userId), SCHEMA_VERSION)
            .putString(fpKey(userId, namespace), obj.toString())
            .apply()
    }

    @Synchronized
    override fun clearFingerprints(userId: String, namespace: String) {
        if (userId.isBlank()) return
        prefs.edit().remove(fpKey(userId, namespace)).apply()
    }

    @Synchronized
    override fun isCacheIntact(userId: String): Boolean {
        if (userId.isBlank()) return false
        val version = prefs.getInt(schemaKey(userId), 0)
        return version == SCHEMA_VERSION
    }

    @Synchronized
    override fun markCacheValid(userId: String) {
        if (userId.isBlank()) return
        prefs.edit().putInt(schemaKey(userId), SCHEMA_VERSION).apply()
    }

    companion object {
        private const val PREFS_NAME = "linkplan_gws_sync_state"
        private const val SCHEMA_VERSION = 1
    }
}
