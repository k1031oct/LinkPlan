package com.example.data

import android.content.Context
import com.example.R
import com.example.model.DriveMetaCodec
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.EventMetaCodec
import com.example.model.NoteItem
import com.example.model.PlaceCategory
import com.example.model.PlaceMetaCodec
import com.example.model.PlaceSource
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskItem
import com.example.model.TaskMetaCodec
import com.example.model.TaskPriority
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

interface NoteMetadataPersistence {
    suspend fun saveNote(
        userId: String,
        note: NoteItem,
        createWithExplicitId: Boolean = false
    ): Result<String>

    suspend fun deleteNote(userId: String, noteId: String): Result<Unit>

    suspend fun applyNotesDiffBatch(
        userId: String,
        upserts: List<Pair<NoteItem, Boolean>>,
        deleteIds: List<String>
    ): Result<Int>
}

class WorkspaceRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : NoteMetadataPersistence {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Googleアカウントでのサインインが必要です。")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "アカウントが切り替わったため操作を中断しました。" }
        }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    // --- REALTIME OBSERVATION STREAMS ---

    fun observeEvents(userId: String): Flow<List<ScheduleEvent>> =
        observeUserCollection(
            userId = userId,
            collectionName = "events",
            clazz = ScheduleEvent::class.java
        )
            .map { list ->
                list.map { EventMetaCodec.decodeEvent(it) }
                    .sortedBy { it.startEpochMillis }
            }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    fun observeTasks(userId: String): Flow<List<TaskItem>> =
        observeUserCollection(
            userId = userId,
            collectionName = "tasks",
            clazz = TaskItem::class.java
        )
            .map { list ->
                list.map { TaskMetaCodec.decodeTask(it) }
                    .sortedWith(
                        compareBy<TaskItem> { it.completed }
                            .thenBy { it.dueEpochMillis ?: Long.MAX_VALUE }
                            .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    )
            }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    fun observeNotes(userId: String): Flow<List<NoteItem>> =
        observeUserCollection(
            userId = userId,
            collectionName = "notes",
            clazz = NoteItem::class.java
        )
            .map { list ->
                list.map { com.example.model.HtmlEntityDecoder.normalizeDriveNoteOnRead(it) }
                    .sortedWith(
                        compareByDescending<NoteItem> { it.pinned }
                            .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    )
            }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    fun observePlaces(userId: String): Flow<List<SavedPlace>> =
        observeUserCollection(
            userId = userId,
            collectionName = "places",
            clazz = SavedPlace::class.java
        )
            .map { list ->
                list.map { PlaceMetaCodec.decodePlace(it) }
                    .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    fun observeLinks(userId: String): Flow<List<EntityLink>> =
        observeUserCollection(
            userId = userId,
            collectionName = "links",
            clazz = EntityLink::class.java
        )
            .flowOn(Dispatchers.Default)
            .distinctUntilChanged()

    private fun <T> observeUserCollection(
        userId: String,
        collectionName: String,
        clazz: Class<T>
    ): Flow<List<T>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/$collectionName"
        emitAll(
            userDoc(uid).collection(collectionName)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(clazz, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- SCHEDULE EVENTS CRUD ---

    suspend fun saveEvent(userId: String, event: ScheduleEvent): Result<String> {
        val uid = auth.currentUser?.uid
        var docPath = "users/${uid ?: "unauthenticated"}/events"
        return try {
            val activeUid = requireUserId(userId)
            val safeTitle = event.title.trim().take(200)
            require(safeTitle.isNotEmpty()) { "予定タイトルを入力してください。" }
            val safeStart = event.startEpochMillis.coerceAtLeast(1L)
            val safeEnd = event.endEpochMillis.coerceAtLeast(safeStart)
            val safeColor = event.colorKey.takeIf { it in ALLOWED_EVENT_COLORS } ?: "INDIGO"
            val safeSource = event.syncSource.takeIf { it in setOf(SyncSource.LOCAL.wireValue, SyncSource.GWS_CALENDAR.wireValue) }
                ?: SyncSource.LOCAL.wireValue

            val col = userDoc(activeUid).collection("events")
            val isNew = event.id.isBlank()
            val docRef = if (isNew) col.document() else col.document(event.id)
            docPath = docRef.path

            val optionalFields = buildMap<String, Any?> {
                put("description", EventMetaCodec.encodeDescriptionForFirestore(event))
                put("locationName", event.locationName?.trim()?.take(300)?.takeIf { it.isNotEmpty() })
                put("locationAddress", event.locationAddress?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
                put("latitude", event.latitude?.coerceIn(-90.0, 90.0))
                put("longitude", event.longitude?.coerceIn(-180.0, 180.0))
                put("placeId", event.placeId?.trim()?.take(128)?.takeIf { it.isNotEmpty() })
                put("gwsEventId", event.gwsEventId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                put("gwsCalendarId", event.gwsCalendarId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
            }

            if (isNew) {
                val payload = buildMap<String, Any> {
                    put("userId", activeUid)
                    put("title", safeTitle)
                    put("startEpochMillis", safeStart)
                    put("endEpochMillis", safeEnd)
                    put("allDay", event.allDay)
                    put("colorKey", safeColor)
                    put("syncSource", safeSource)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                    optionalFields.filterValues { it != null }.forEach { (k, v) -> put(k, v!!) }
                }
                docRef.set(payload).await()
            } else {
                val updatePayload = buildMap<String, Any?> {
                    put("title", safeTitle)
                    put("startEpochMillis", safeStart)
                    put("endEpochMillis", safeEnd)
                    put("allDay", event.allDay)
                    put("colorKey", safeColor)
                    put("syncSource", safeSource)
                    put("updatedAt", FieldValue.serverTimestamp())
                    optionalFields.forEach { (k, v) -> put(k, v) }
                }
                docRef.update(updatePayload).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (event.id.isBlank()) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun attachPlaceToEvent(userId: String, eventId: String, place: SavedPlace): Result<Unit> {
        var docPath = "users/$userId/events/$eventId"
        return try {
            val activeUid = requireUserId(userId)
            require(eventId.isNotBlank())
            val docRef = userDoc(activeUid).collection("events").document(eventId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "locationName" to place.name.take(300),
                    "locationAddress" to place.address.take(500),
                    "latitude" to place.latitude.coerceIn(-90.0, 90.0),
                    "longitude" to place.longitude.coerceIn(-180.0, 180.0),
                    "placeId" to place.id.takeIf { it.isNotBlank() },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteEvent(userId: String, eventId: String): Result<Unit> =
        deleteDocument(userId, "events", eventId)

    /**
     * Commits incremental event additions, updates, and explicit deletions in chunked Firestore
     * write batches so GWS diff sync emits a single snapshot update instead of N per-item writes.
     */
    suspend fun applyEventsDiffBatch(
        userId: String,
        upserts: List<ScheduleEvent>,
        deleteIds: List<String>
    ): Result<Int> {
        if (upserts.isEmpty() && deleteIds.isEmpty()) return Result.success(0)
        var docPath = "users/$userId/events"
        return try {
            val activeUid = requireUserId(userId)
            val col = userDoc(activeUid).collection("events")
            val ops = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()

            for (event in upserts) {
                val safeTitle = event.title.trim().take(200)
                if (safeTitle.isEmpty()) continue
                val safeStart = event.startEpochMillis.coerceAtLeast(1L)
                val safeEnd = event.endEpochMillis.coerceAtLeast(safeStart)
                val safeColor = event.colorKey.takeIf { it in ALLOWED_EVENT_COLORS } ?: "INDIGO"
                val safeSource = event.syncSource.takeIf {
                    it in setOf(SyncSource.LOCAL.wireValue, SyncSource.GWS_CALENDAR.wireValue)
                } ?: SyncSource.LOCAL.wireValue
                val isNew = event.id.isBlank()
                val docRef = if (isNew) col.document() else col.document(event.id)
                val optionalFields = buildMap<String, Any?> {
                    put("description", EventMetaCodec.encodeDescriptionForFirestore(event))
                    put("locationName", event.locationName?.trim()?.take(300)?.takeIf { it.isNotEmpty() })
                    put("locationAddress", event.locationAddress?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
                    put("latitude", event.latitude?.coerceIn(-90.0, 90.0))
                    put("longitude", event.longitude?.coerceIn(-180.0, 180.0))
                    put("placeId", event.placeId?.trim()?.take(128)?.takeIf { it.isNotEmpty() })
                    put("gwsEventId", event.gwsEventId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                    put("gwsCalendarId", event.gwsCalendarId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                }
                if (isNew) {
                    val payload = buildMap<String, Any> {
                        put("userId", activeUid)
                        put("title", safeTitle)
                        put("startEpochMillis", safeStart)
                        put("endEpochMillis", safeEnd)
                        put("allDay", event.allDay)
                        put("colorKey", safeColor)
                        put("syncSource", safeSource)
                        put("createdAt", FieldValue.serverTimestamp())
                        put("updatedAt", FieldValue.serverTimestamp())
                        optionalFields.filterValues { it != null }.forEach { (k, v) -> put(k, v!!) }
                    }
                    ops += { batch -> batch.set(docRef, payload) }
                } else {
                    val updatePayload = buildMap<String, Any?> {
                        put("title", safeTitle)
                        put("startEpochMillis", safeStart)
                        put("endEpochMillis", safeEnd)
                        put("allDay", event.allDay)
                        put("colorKey", safeColor)
                        put("syncSource", safeSource)
                        put("updatedAt", FieldValue.serverTimestamp())
                        optionalFields.forEach { (k, v) -> put(k, v) }
                    }
                    ops += { batch -> batch.update(docRef, updatePayload) }
                }
            }

            for (delId in deleteIds.distinct()) {
                if (delId.isBlank()) continue
                val docRef = col.document(delId)
                ops += { batch -> batch.delete(docRef) }
            }

            ops.chunked(FIRESTORE_BATCH_LIMIT).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { it(batch) }
                batch.commit().await()
            }
            Result.success(ops.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- TASKS CRUD ---

    suspend fun saveTask(
        userId: String,
        task: TaskItem,
        createWithExplicitId: Boolean = false
    ): Result<String> {
        val uid = auth.currentUser?.uid
        var docPath = "users/${uid ?: "unauthenticated"}/tasks"
        return try {
            val activeUid = requireUserId(userId)
            val safeTitle = task.title.trim().take(200)
            require(safeTitle.isNotEmpty()) { "タスク名を入力してください。" }
            val safePriority = TaskPriority.fromWire(task.priority).wireValue
            val safeSource = task.syncSource.takeIf { it in setOf(SyncSource.LOCAL.wireValue, SyncSource.GWS_TASKS.wireValue) }
                ?: SyncSource.LOCAL.wireValue

            val col = userDoc(activeUid).collection("tasks")
            val docRef = if (task.id.isBlank()) col.document() else col.document(task.id)
            docPath = docRef.path

            val shouldCreate = when {
                task.id.isBlank() -> true
                createWithExplicitId -> !docRef.get().await().exists()
                else -> false
            }

            val encodedNotes = TaskMetaCodec.encodeNotesForFirestore(task)
            val optionalFields = buildMap<String, Any?> {
                put("notes", encodedNotes?.take(5000)?.takeIf { it.isNotEmpty() })
                put("dueEpochMillis", task.dueEpochMillis?.takeIf { it > 0L })
                put("locationName", task.locationName?.trim()?.take(300)?.takeIf { it.isNotEmpty() })
                put("latitude", task.latitude?.coerceIn(-90.0, 90.0))
                put("longitude", task.longitude?.coerceIn(-180.0, 180.0))
                put("placeId", task.placeId?.trim()?.take(128)?.takeIf { it.isNotEmpty() })
                put("gwsTaskId", task.gwsTaskId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                put("gwsTaskListId", task.gwsTaskListId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                put("gwsTaskListTitle", task.gwsTaskListTitle?.trim()?.take(200)?.takeIf { it.isNotEmpty() })
            }

            if (shouldCreate) {
                val payload = buildMap<String, Any> {
                    put("userId", activeUid)
                    put("title", safeTitle)
                    put("completed", task.completed)
                    put("priority", safePriority)
                    put("syncSource", safeSource)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                    optionalFields.filterValues { it != null }.forEach { (k, v) -> put(k, v!!) }
                }
                docRef.set(payload).await()
            } else {
                val updatePayload = buildMap<String, Any?> {
                    put("title", safeTitle)
                    put("completed", task.completed)
                    put("priority", safePriority)
                    put("syncSource", safeSource)
                    put("updatedAt", FieldValue.serverTimestamp())
                    optionalFields.forEach { (k, v) -> put(k, v) }
                }
                docRef.update(updatePayload).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (task.id.isBlank()) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleTaskCompleted(userId: String, taskId: String, completed: Boolean): Result<Unit> {
        var docPath = "users/$userId/tasks/$taskId"
        return try {
            val activeUid = requireUserId(userId)
            val docRef = userDoc(activeUid).collection("tasks").document(taskId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "completed" to completed,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(userId: String, taskId: String): Result<Unit> =
        deleteDocument(userId, "tasks", taskId)

    /**
     * Commits incremental task upserts and explicit deletions in chunked Firestore batches.
     * Returns a map of assigned local document IDs keyed by `gwsTaskId` (when present) or local ID.
     */
    suspend fun applyTasksDiffBatch(
        userId: String,
        upserts: List<TaskItem>,
        deleteIds: List<String>
    ): Result<Map<String, String>> {
        if (upserts.isEmpty() && deleteIds.isEmpty()) return Result.success(emptyMap())
        val docPath = "users/$userId/tasks"
        return try {
            val activeUid = requireUserId(userId)
            val col = userDoc(activeUid).collection("tasks")
            val ops = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()
            val assignedIds = mutableMapOf<String, String>()

            for (task in upserts) {
                val safeTitle = task.title.trim().take(200)
                if (safeTitle.isEmpty()) continue
                val safePriority = TaskPriority.fromWire(task.priority).wireValue
                val safeSource = task.syncSource.takeIf {
                    it in setOf(SyncSource.LOCAL.wireValue, SyncSource.GWS_TASKS.wireValue)
                } ?: SyncSource.LOCAL.wireValue
                val isNew = task.id.isBlank()
                val docRef = if (isNew) col.document() else col.document(task.id)
                val encodedNotes = TaskMetaCodec.encodeNotesForFirestore(task)
                val optionalFields = buildMap<String, Any?> {
                    put("notes", encodedNotes?.take(5000)?.takeIf { it.isNotEmpty() })
                    put("dueEpochMillis", task.dueEpochMillis?.takeIf { it > 0L })
                    put("locationName", task.locationName?.trim()?.take(300)?.takeIf { it.isNotEmpty() })
                    put("latitude", task.latitude?.coerceIn(-90.0, 90.0))
                    put("longitude", task.longitude?.coerceIn(-180.0, 180.0))
                    put("placeId", task.placeId?.trim()?.take(128)?.takeIf { it.isNotEmpty() })
                    put("gwsTaskId", task.gwsTaskId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                    put("gwsTaskListId", task.gwsTaskListId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                    put("gwsTaskListTitle", task.gwsTaskListTitle?.trim()?.take(200)?.takeIf { it.isNotEmpty() })
                }

                if (isNew) {
                    val payload = buildMap<String, Any> {
                        put("userId", activeUid)
                        put("title", safeTitle)
                        put("completed", task.completed)
                        put("priority", safePriority)
                        put("syncSource", safeSource)
                        put("createdAt", FieldValue.serverTimestamp())
                        put("updatedAt", FieldValue.serverTimestamp())
                        optionalFields.filterValues { it != null }.forEach { (k, v) -> put(k, v!!) }
                    }
                    ops += { batch -> batch.set(docRef, payload) }
                } else {
                    val updatePayload = buildMap<String, Any?> {
                        put("title", safeTitle)
                        put("completed", task.completed)
                        put("priority", safePriority)
                        put("syncSource", safeSource)
                        put("updatedAt", FieldValue.serverTimestamp())
                        optionalFields.forEach { (k, v) -> put(k, v) }
                    }
                    ops += { batch -> batch.update(docRef, updatePayload) }
                }
                val key = task.gwsTaskId?.takeIf { it.isNotBlank() } ?: docRef.id
                assignedIds[key] = docRef.id
            }

            for (delId in deleteIds.distinct()) {
                if (delId.isBlank()) continue
                val docRef = col.document(delId)
                ops += { batch -> batch.delete(docRef) }
            }

            ops.chunked(FIRESTORE_BATCH_LIMIT).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { it(batch) }
                batch.commit().await()
            }
            Result.success(assignedIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- NOTES CRUD ---

    override suspend fun saveNote(
        userId: String,
        note: NoteItem,
        createWithExplicitId: Boolean
    ): Result<String> {
        val cleanNote = when (val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(note)) {
            is com.example.model.FirestoreNoteWriteDecision.Allow -> decision.note
            is com.example.model.FirestoreNoteWriteDecision.RejectLegacyDriveNote -> {
                return Result.failure(IllegalStateException(decision.reason))
            }
        }
        val uid = auth.currentUser?.uid
        var docPath = "users/${uid ?: "unauthenticated"}/notes"
        return try {
            val activeUid = requireUserId(userId)
            val safeTitle = cleanNote.title.trim().take(200)
            require(safeTitle.isNotEmpty()) { "メモのタイトルを入力してください。" }
            val safeContent = cleanNote.content.take(50_000)
            val safeColor = cleanNote.colorKey.takeIf { it in ALLOWED_NOTE_COLORS } ?: "IVORY"
            val safeSource = cleanNote.syncSource.takeIf { it in setOf(SyncSource.LOCAL.wireValue, SyncSource.GWS_DRIVE.wireValue) }
                ?: SyncSource.LOCAL.wireValue
            val safeTags = cleanNote.tags.mapNotNull { it.trim().take(32).takeIf { t -> t.isNotEmpty() } }.distinct().take(10)

            val col = userDoc(activeUid).collection("notes")
            val isCreate = cleanNote.id.isBlank() || createWithExplicitId
            val docRef = if (cleanNote.id.isBlank()) col.document() else col.document(cleanNote.id)
            docPath = docRef.path

            val optionalFields = buildMap<String, Any?> {
                put("tags", safeTags)
                put("gwsFileId", cleanNote.gwsFileId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                put("gwsMimeType", cleanNote.gwsMimeType?.trim()?.take(200)?.takeIf { it.isNotEmpty() })
                put("gwsWebViewLink", cleanNote.gwsWebViewLink?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
            }

            if (isCreate) {
                val payload = buildMap<String, Any> {
                    put("userId", activeUid)
                    put("title", safeTitle)
                    put("content", safeContent)
                    put("pinned", cleanNote.pinned)
                    put("colorKey", safeColor)
                    put("syncSource", safeSource)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                    optionalFields.filterValues { it != null }.forEach { (k, v) -> put(k, v!!) }
                }
                docRef.set(payload).await()
            } else {
                val updatePayload = buildMap<String, Any?> {
                    put("title", safeTitle)
                    put("content", safeContent)
                    put("pinned", cleanNote.pinned)
                    put("colorKey", safeColor)
                    put("syncSource", safeSource)
                    put("updatedAt", FieldValue.serverTimestamp())
                    optionalFields.forEach { (k, v) -> put(k, v) }
                }
                docRef.update(updatePayload).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (note.id.isBlank()) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleNotePinned(userId: String, noteId: String, pinned: Boolean): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val activeUid = requireUserId(userId)
            val docRef = userDoc(activeUid).collection("notes").document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteNote(userId: String, noteId: String): Result<Unit> =
        deleteDocument(userId, "notes", noteId)

    /**
     * Commits incremental Drive metadata upserts and explicit deletions in chunked Firestore batches.
     * Each upsert pair is `(note, createWithExplicitId)`.
     * Legacy non-v2 Drive records are safely excluded without overwriting Firestore data.
     */
    override suspend fun applyNotesDiffBatch(
        userId: String,
        upserts: List<Pair<NoteItem, Boolean>>,
        deleteIds: List<String>
    ): Result<Int> {
        if (upserts.isEmpty() && deleteIds.isEmpty()) return Result.success(0)
        val docPath = "users/$userId/notes"
        return try {
            val activeUid = requireUserId(userId)
            val col = userDoc(activeUid).collection("notes")
            val ops = mutableListOf<(com.google.firebase.firestore.WriteBatch) -> Unit>()

            for ((note, createWithExplicitId) in upserts) {
                val cleanNote = when (val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(note)) {
                    is com.example.model.FirestoreNoteWriteDecision.Allow -> decision.note
                    is com.example.model.FirestoreNoteWriteDecision.RejectLegacyDriveNote -> continue
                }
                val safeTitle = cleanNote.title.trim().take(200)
                if (safeTitle.isEmpty()) continue
                val safeContent = cleanNote.content.take(50_000)
                val safeColor = cleanNote.colorKey.takeIf { it in ALLOWED_NOTE_COLORS } ?: "IVORY"
                val safeSource = cleanNote.syncSource.takeIf {
                    it in setOf(SyncSource.LOCAL.wireValue, SyncSource.GWS_DRIVE.wireValue)
                } ?: SyncSource.LOCAL.wireValue
                val safeTags = cleanNote.tags
                    .mapNotNull { it.trim().take(32).takeIf { t -> t.isNotEmpty() } }
                    .distinct()
                    .take(10)

                val isCreate = cleanNote.id.isBlank() || createWithExplicitId
                val docRef = if (cleanNote.id.isBlank()) col.document() else col.document(cleanNote.id)
                val optionalFields = buildMap<String, Any?> {
                    put("tags", safeTags)
                    put("gwsFileId", cleanNote.gwsFileId?.trim()?.take(256)?.takeIf { it.isNotEmpty() })
                    put("gwsMimeType", cleanNote.gwsMimeType?.trim()?.take(200)?.takeIf { it.isNotEmpty() })
                    put("gwsWebViewLink", cleanNote.gwsWebViewLink?.trim()?.take(500)?.takeIf { it.isNotEmpty() })
                }

                if (isCreate) {
                    val payload = buildMap<String, Any> {
                        put("userId", activeUid)
                        put("title", safeTitle)
                        put("content", safeContent)
                        put("pinned", cleanNote.pinned)
                        put("colorKey", safeColor)
                        put("syncSource", safeSource)
                        put("createdAt", FieldValue.serverTimestamp())
                        put("updatedAt", FieldValue.serverTimestamp())
                        optionalFields.filterValues { it != null }.forEach { (k, v) -> put(k, v!!) }
                    }
                    ops += { batch -> batch.set(docRef, payload) }
                } else {
                    val updatePayload = buildMap<String, Any?> {
                        put("title", safeTitle)
                        put("content", safeContent)
                        put("pinned", cleanNote.pinned)
                        put("colorKey", safeColor)
                        put("syncSource", safeSource)
                        put("updatedAt", FieldValue.serverTimestamp())
                        optionalFields.forEach { (k, v) -> put(k, v) }
                    }
                    ops += { batch -> batch.update(docRef, updatePayload) }
                }
            }

            for (delId in deleteIds.distinct()) {
                if (delId.isBlank()) continue
                val docRef = col.document(delId)
                ops += { batch -> batch.delete(docRef) }
            }

            if (ops.isEmpty()) return Result.success(0)

            ops.chunked(FIRESTORE_BATCH_LIMIT).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { it(batch) }
                batch.commit().await()
            }
            Result.success(ops.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- SAVED PLACES CRUD ---

    suspend fun savePlace(userId: String, place: SavedPlace): Result<String> {
        val uid = auth.currentUser?.uid
        var docPath = "users/${uid ?: "unauthenticated"}/places"
        return try {
            val activeUid = requireUserId(userId)
            val safeName = place.name.trim().take(200)
            require(safeName.isNotEmpty()) { "場所の名前を入力してください。" }
            // Never persist Google Places-supplied address text into Firestore
            val safeAddress = if (place.placeSource == PlaceSource.PLACES) {
                ""
            } else {
                place.address.trim().take(500)
            }
            val safeLat = place.latitude.coerceIn(-90.0, 90.0)
            val safeLng = place.longitude.coerceIn(-180.0, 180.0)
            val safeCategory = PlaceCategory.fromWire(place.category).wireValue
            val safeMemo = PlaceMetaCodec.encodeMemoForFirestore(place)

            val col = userDoc(activeUid).collection("places")
            val isNew = place.id.isBlank()
            val docRef = if (isNew) col.document() else col.document(place.id)
            docPath = docRef.path

            if (isNew) {
                val payload = buildMap<String, Any> {
                    put("userId", activeUid)
                    put("name", safeName)
                    put("address", safeAddress)
                    put("latitude", safeLat)
                    put("longitude", safeLng)
                    put("category", safeCategory)
                    if (safeMemo != null) put("memo", safeMemo)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to safeName,
                        "address" to safeAddress,
                        "latitude" to safeLat,
                        "longitude" to safeLng,
                        "category" to safeCategory,
                        "memo" to safeMemo,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (place.id.isBlank()) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePlace(userId: String, placeId: String): Result<Unit> =
        deleteDocument(userId, "places", placeId)

    // --- SEAMLESS CROSS-LINKING GRAPH CRUD ---

    suspend fun createLink(
        userId: String,
        sourceType: EntityType,
        sourceId: String,
        targetType: EntityType,
        targetId: String
    ): Result<String> {
        var docPath = "users/$userId/links"
        return try {
            val activeUid = requireUserId(userId)
            require(sourceId.isNotBlank() && targetId.isNotBlank()) { "リンク先IDが不正です。" }
            require(!(sourceType == targetType && sourceId == targetId)) { "同じアイテム同士はリンクできません。" }
            val (first, second) = EntityLink.canonicalEndpoints(sourceType, sourceId, targetType, targetId)
            val linkId = EntityLink.buildDocId(sourceType, sourceId, targetType, targetId)
            val docRef = userDoc(activeUid).collection("links").document(linkId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to activeUid,
                "sourceType" to first.first.wireValue,
                "sourceId" to first.second,
                "targetType" to second.first.wireValue,
                "targetId" to second.second,
                "createdAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(linkId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteLink(userId: String, linkId: String): Result<Unit> =
        deleteDocument(userId, "links", linkId)

    private suspend fun deleteDocument(
        userId: String,
        collectionName: String,
        docId: String
    ): Result<Unit> {
        var docPath = "users/$userId/$collectionName/$docId"
        return try {
            val activeUid = requireUserId(userId)
            require(docId.isNotBlank())
            val docRef = userDoc(activeUid).collection(collectionName).document(docId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private const val FIRESTORE_BATCH_LIMIT = 400
        private val ALLOWED_EVENT_COLORS = setOf("INDIGO", "TEAL", "AMBER", "CORAL", "SLATE")
        private val ALLOWED_NOTE_COLORS = setOf("IVORY", "AMBER", "TEAL", "INDIGO", "CORAL")
    }
}
