package com.example.data

import android.content.Context
import com.example.model.EntityLink
import com.example.model.EventMetaCodec
import com.example.model.HtmlEntityDecoder
import com.example.model.NoteItem
import com.example.model.PlaceMetaCodec
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.example.model.TaskMetaCodec
import com.example.viewmodel.WorkspaceSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local disk cache for the last known WorkspaceSnapshot per userId so cold startup renders
 * immediately without flashing an empty or loading state while Firestore and background GWS
 * incremental sync warm up.
 */
interface WorkspaceLocalCacheStore {
    fun loadSnapshot(userId: String): WorkspaceSnapshot?
    fun saveSnapshot(userId: String, snapshot: WorkspaceSnapshot)
    fun clear(userId: String)
}

object NoOpWorkspaceLocalCacheStore : WorkspaceLocalCacheStore {
    override fun loadSnapshot(userId: String): WorkspaceSnapshot? = null
    override fun saveSnapshot(userId: String, snapshot: WorkspaceSnapshot) = Unit
    override fun clear(userId: String) = Unit
}

class FileWorkspaceLocalCacheStore(context: Context) : WorkspaceLocalCacheStore {
    private val cacheDir = File(context.applicationContext.filesDir, "linkplan_workspace_cache").apply {
        if (!exists()) mkdirs()
    }

    private fun fileFor(userId: String): File {
        val safe = userId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)
        return File(cacheDir, "ws_v${CACHE_VERSION}_$safe.json")
    }

    @Synchronized
    override fun loadSnapshot(userId: String): WorkspaceSnapshot? {
        if (userId.isBlank()) return null
        val file = fileFor(userId)
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            if (root.optInt("v", 0) != CACHE_VERSION) {
                file.delete()
                return null
            }
            val events = parseEvents(root.optJSONArray("events"))
            val tasks = parseTasks(root.optJSONArray("tasks"))
            val notes = parseNotes(root.optJSONArray("notes"))
            val places = parsePlaces(root.optJSONArray("places"))
            val links = parseLinks(root.optJSONArray("links"))
            WorkspaceSnapshot(
                events = events,
                tasks = tasks,
                notes = notes,
                places = places,
                links = links
            )
        } catch (_: Exception) {
            // Corrupted cache -> delete cleanly and let Firestore/full sync repopulate
            runCatching { file.delete() }
            null
        }
    }

    @Synchronized
    override fun saveSnapshot(userId: String, snapshot: WorkspaceSnapshot) {
        if (userId.isBlank()) return
        runCatching {
            val root = JSONObject().apply {
                put("v", CACHE_VERSION)
                put("events", serializeEvents(snapshot.events))
                put("tasks", serializeTasks(snapshot.tasks))
                put("notes", serializeNotes(snapshot.notes))
                put("places", serializePlaces(snapshot.places))
                put("links", serializeLinks(snapshot.links))
            }
            val target = fileFor(userId)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    @Synchronized
    override fun clear(userId: String) {
        if (userId.isBlank()) return
        runCatching { fileFor(userId).delete() }
    }

    private fun serializeEvents(list: List<ScheduleEvent>): JSONArray = JSONArray().apply {
        list.forEach { e ->
            put(
                JSONObject().apply {
                    put("id", e.id)
                    put("userId", e.userId)
                    put("title", e.title)
                    EventMetaCodec.encodeDescriptionForFirestore(e)?.let { put("description", it) }
                    put("start", e.startEpochMillis)
                    put("end", e.endEpochMillis)
                    put("allDay", e.allDay)
                    put("colorKey", e.colorKey)
                    e.locationName?.let { put("locName", it) }
                    e.locationAddress?.let { put("locAddr", it) }
                    e.latitude?.let { put("lat", it) }
                    e.longitude?.let { put("lng", it) }
                    e.placeId?.let { put("placeId", it) }
                    put("syncSource", e.syncSource)
                    e.gwsEventId?.let { put("gwsEventId", it) }
                    e.gwsCalendarId?.let { put("gwsCalendarId", it) }
                }
            )
        }
    }

    private fun parseEvents(arr: JSONArray?): List<ScheduleEvent> {
        if (arr == null) return emptyList()
        val out = ArrayList<ScheduleEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val raw = ScheduleEvent(
                id = id,
                userId = o.optString("userId"),
                title = o.optString("title"),
                description = o.optString("description").takeIf { it.isNotEmpty() },
                startEpochMillis = o.optLong("start", 0L),
                endEpochMillis = o.optLong("end", 0L),
                allDay = o.optBoolean("allDay", false),
                colorKey = o.optString("colorKey", "INDIGO"),
                locationName = o.optString("locName").takeIf { it.isNotEmpty() },
                locationAddress = o.optString("locAddr").takeIf { it.isNotEmpty() },
                latitude = if (o.has("lat")) o.optDouble("lat") else null,
                longitude = if (o.has("lng")) o.optDouble("lng") else null,
                placeId = o.optString("placeId").takeIf { it.isNotEmpty() },
                syncSource = o.optString("syncSource", "LOCAL"),
                gwsEventId = o.optString("gwsEventId").takeIf { it.isNotEmpty() },
                gwsCalendarId = o.optString("gwsCalendarId").takeIf { it.isNotEmpty() }
            )
            out += EventMetaCodec.decodeEvent(raw)
        }
        return out
    }

    private fun serializeTasks(list: List<TaskItem>): JSONArray = JSONArray().apply {
        list.forEach { t ->
            put(
                JSONObject().apply {
                    put("id", t.id)
                    put("userId", t.userId)
                    put("title", t.title)
                    TaskMetaCodec.encodeNotesForFirestore(t)?.let { put("notes", it) }
                    put("completed", t.completed)
                    put("priority", t.priority)
                    t.dueEpochMillis?.let { put("due", it) }
                    t.locationName?.let { put("locName", it) }
                    t.latitude?.let { put("lat", it) }
                    t.longitude?.let { put("lng", it) }
                    t.placeId?.let { put("placeId", it) }
                    put("syncSource", t.syncSource)
                    t.gwsTaskId?.let { put("gwsTaskId", it) }
                    t.gwsTaskListId?.let { put("gwsTaskListId", it) }
                    t.gwsTaskListTitle?.let { put("gwsTaskListTitle", it) }
                }
            )
        }
    }

    private fun parseTasks(arr: JSONArray?): List<TaskItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<TaskItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val raw = TaskItem(
                id = id,
                userId = o.optString("userId"),
                title = o.optString("title"),
                notes = o.optString("notes").takeIf { it.isNotEmpty() },
                completed = o.optBoolean("completed", false),
                priority = o.optString("priority", "MEDIUM"),
                dueEpochMillis = if (o.has("due")) o.optLong("due") else null,
                locationName = o.optString("locName").takeIf { it.isNotEmpty() },
                latitude = if (o.has("lat")) o.optDouble("lat") else null,
                longitude = if (o.has("lng")) o.optDouble("lng") else null,
                placeId = o.optString("placeId").takeIf { it.isNotEmpty() },
                syncSource = o.optString("syncSource", "LOCAL"),
                gwsTaskId = o.optString("gwsTaskId").takeIf { it.isNotEmpty() },
                gwsTaskListId = o.optString("gwsTaskListId").takeIf { it.isNotEmpty() },
                gwsTaskListTitle = o.optString("gwsTaskListTitle").takeIf { it.isNotEmpty() }
            )
            out += TaskMetaCodec.decodeTask(raw)
        }
        return out
    }

    private fun serializeNotes(list: List<NoteItem>): JSONArray = JSONArray().apply {
        list.forEach { n ->
            put(
                JSONObject().apply {
                    put("id", n.id)
                    put("userId", n.userId)
                    put("title", n.title)
                    put("content", n.content)
                    put("pinned", n.pinned)
                    put("colorKey", n.colorKey)
                    put("tags", JSONArray(n.tags))
                    put("syncSource", n.syncSource)
                    n.gwsFileId?.let { put("gwsFileId", it) }
                    n.gwsMimeType?.let { put("gwsMimeType", it) }
                    n.gwsWebViewLink?.let { put("gwsWebViewLink", it) }
                }
            )
        }
    }

    private fun parseNotes(arr: JSONArray?): List<NoteItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<NoteItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val tagsArr = o.optJSONArray("tags")
            val tags = mutableListOf<String>()
            if (tagsArr != null) {
                for (ti in 0 until tagsArr.length()) {
                    tagsArr.optString(ti).takeIf { it.isNotBlank() }?.let { tags += it }
                }
            }
            val rawNote = NoteItem(
                id = id,
                userId = o.optString("userId"),
                title = o.optString("title"),
                content = o.optString("content"),
                pinned = o.optBoolean("pinned", false),
                colorKey = o.optString("colorKey", "IVORY"),
                tags = tags,
                syncSource = o.optString("syncSource", "LOCAL"),
                gwsFileId = o.optString("gwsFileId").takeIf { it.isNotEmpty() },
                gwsMimeType = o.optString("gwsMimeType").takeIf { it.isNotEmpty() },
                gwsWebViewLink = o.optString("gwsWebViewLink").takeIf { it.isNotEmpty() }
            )
            out += HtmlEntityDecoder.normalizeDriveNoteOnRead(rawNote)
        }
        return out
    }

    private fun serializePlaces(list: List<SavedPlace>): JSONArray = JSONArray().apply {
        list.forEach { p ->
            put(
                JSONObject().apply {
                    put("id", p.id)
                    put("userId", p.userId)
                    put("name", p.name)
                    put("address", p.address)
                    put("lat", p.latitude)
                    put("lng", p.longitude)
                    put("category", p.category)
                    PlaceMetaCodec.encodeMemoForFirestore(p)?.let { put("memo", it) }
                }
            )
        }
    }

    private fun parsePlaces(arr: JSONArray?): List<SavedPlace> {
        if (arr == null) return emptyList()
        val out = ArrayList<SavedPlace>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            val raw = SavedPlace(
                id = id,
                userId = o.optString("userId"),
                name = o.optString("name"),
                address = o.optString("address"),
                latitude = o.optDouble("lat", 35.6812),
                longitude = o.optDouble("lng", 139.7671),
                category = o.optString("category", "CUSTOM"),
                memo = o.optString("memo").takeIf { it.isNotEmpty() }
            )
            out += PlaceMetaCodec.decodePlace(raw)
        }
        return out
    }

    private fun serializeLinks(list: List<EntityLink>): JSONArray = JSONArray().apply {
        list.forEach { l ->
            put(
                JSONObject().apply {
                    put("id", l.id)
                    put("userId", l.userId)
                    put("sType", l.sourceType)
                    put("sId", l.sourceId)
                    put("tType", l.targetType)
                    put("tId", l.targetId)
                }
            )
        }
    }

    private fun parseLinks(arr: JSONArray?): List<EntityLink> {
        if (arr == null) return emptyList()
        val out = ArrayList<EntityLink>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
            out += EntityLink(
                id = id,
                userId = o.optString("userId"),
                sourceType = o.optString("sType"),
                sourceId = o.optString("sId"),
                targetType = o.optString("tType"),
                targetId = o.optString("tId")
            )
        }
        return out
    }

    companion object {
        private const val CACHE_VERSION = 1
    }
}
