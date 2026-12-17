package com.example.model

import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

data class NextOccurrencePlan(
    val nextParentTask: TaskItem,
    val nextSubtasks: List<TaskItem>,
    val noteIdsByTaskId: Map<String, List<String>>
)

data class TaskTreeEntry(
    val parent: TaskItem,
    val subtasks: List<TaskItem>,
    val completedSubtasks: Int,
    val totalSubtasks: Int
)

object TaskDomainLogic {

    /**
     * Checks whether assigning [candidateParentId] as the parent of [taskId] would create
     * a self-reference or cycle.
     */
    fun wouldCreateCycle(
        taskId: String,
        candidateParentId: String?,
        allTasks: List<TaskItem>
    ): Boolean {
        if (candidateParentId.isNullOrBlank()) return false
        if (taskId.isNotBlank() && taskId == candidateParentId) return true
        if (taskId.isBlank()) return false

        val byId = allTasks.associateBy { it.id }
        val visited = HashSet<String>()
        var cursor: String? = candidateParentId
        while (!cursor.isNullOrBlank()) {
            if (cursor == taskId) return true
            if (!visited.add(cursor)) return true
            cursor = byId[cursor]?.parentTaskId
        }
        return false
    }

    fun subtasksOf(parentId: String, allTasks: List<TaskItem>): List<TaskItem> {
        if (parentId.isBlank()) return emptyList()
        return allTasks.filter { it.parentTaskId == parentId }
    }

    fun subtaskProgress(parentId: String, allTasks: List<TaskItem>): Pair<Int, Int> {
        val children = subtasksOf(parentId, allTasks)
        return children.count { it.completed } to children.size
    }

    fun parentHasIncompleteSubtasks(parentId: String, allTasks: List<TaskItem>): Boolean {
        return subtasksOf(parentId, allTasks).any { !it.completed }
    }

    /**
     * Evaluates parent auto-completion / auto-reopen rules:
     * - If subtasks.isEmpty() -> NEVER auto-completes (returns null).
     * - If subtasks.isNotEmpty() && all completed && !parent.completed -> returns true.
     * - If subtasks.any { !it.completed } && parent.completed -> returns false.
     * - Otherwise -> returns null (no change needed).
     */
    fun evaluateParentCompletionOnSubtaskChange(
        parent: TaskItem,
        subtasksAfterChange: List<TaskItem>
    ): Boolean? {
        if (subtasksAfterChange.isEmpty()) return null
        val allCompleted = subtasksAfterChange.all { it.completed }
        return when {
            allCompleted && !parent.completed -> true
            !allCompleted && parent.completed -> false
            else -> null
        }
    }

    /**
     * Builds deterministic, Firestore-rule-safe IDs (`^[a-zA-Z0-9_-]+$`, <= 128 chars) for
     * recurring task occurrences so retries, concurrent syncs, or startup sync never duplicate them.
     */
    fun buildRecurrenceInstanceKey(seriesId: String, occurrenceIndex: Int): String =
        "${seriesId}#${occurrenceIndex}"

    fun buildDeterministicRecurrenceDocId(seriesId: String, occurrenceIndex: Int): String {
        val hash = sha256Hex(seriesId).take(20)
        return "rec_${hash}_${occurrenceIndex}"
    }

    fun buildDeterministicSubtaskDocId(parentDocId: String, subtaskIndex: Int, subtaskTitle: String): String {
        val hash = sha256Hex("$parentDocId:$subtaskIndex:$subtaskTitle").take(12)
        return "${parentDocId}_sub_${subtaskIndex}_${hash}".take(120)
    }

    fun ensureSeriesId(existingSeriesId: String?, taskId: String): String {
        if (!existingSeriesId.isNullOrBlank()) return existingSeriesId
        if (taskId.isNotBlank()) return "ser_${taskId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")}".take(64)
        return "ser_${UUID.randomUUID().toString().replace("-", "").take(16)}"
    }

    /**
     * Computes the next due date for a recurring task.
     *
     * Overdue catch-up protection: if [currentDueMillis] is far in the past compared to
     * [referenceNowMillis], advances by valid rule steps until strictly after today's start
     * (or at least one step past [currentDueMillis]), generating ONLY 1 next occurrence rather
     * than creating an infinite backlog of missed occurrences.
     */
    fun computeNextDueMillis(
        currentDueMillis: Long?,
        rule: TaskRecurrenceRule,
        nextOccurrenceIndex: Int,
        referenceNowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        if (!rule.isActive) return null
        val maxOcc = rule.maxOccurrences
        if (maxOcc != null && nextOccurrenceIndex > maxOcc) return null

        val interval = rule.interval.coerceAtLeast(1)
        val baseMillis = currentDueMillis ?: referenceNowMillis
        val todayStart = CalendarDomainLogic.startOfDayMillis(referenceNowMillis, timeZone)

        var candidate = advanceOnce(baseMillis, rule, interval, timeZone)
        var guard = 0
        // If overdue, fast-forward cleanly to the next non-past occurrence (never spawn past backlog)
        while (candidate < todayStart && guard < 1000) {
            candidate = advanceOnce(candidate, rule, interval, timeZone)
            guard++
        }

        val endLimit = rule.endDateEpochMillis
        if (endLimit != null) {
            val endInclusive = CalendarDomainLogic.endOfDayInclusiveMillis(endLimit, timeZone)
            if (candidate > endInclusive) return null
        }
        return candidate
    }

    private fun advanceOnce(
        fromMillis: Long,
        rule: TaskRecurrenceRule,
        interval: Int,
        timeZone: TimeZone
    ): Long {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = fromMillis }
        when (rule.frequency) {
            RecurrenceFrequency.NONE -> return fromMillis
            RecurrenceFrequency.DAILY -> {
                cal.add(Calendar.DAY_OF_YEAR, interval)
            }
            RecurrenceFrequency.WEEKLY -> {
                val selectedDays = rule.daysOfWeek.filter { it in 1..7 }.distinct().sorted()
                if (selectedDays.isEmpty()) {
                    cal.add(Calendar.WEEK_OF_YEAR, interval)
                } else {
                    val currentDow = cal.get(Calendar.DAY_OF_WEEK)
                    val nextLaterInSameWeek = selectedDays.firstOrNull { it > currentDow }
                    if (nextLaterInSameWeek != null) {
                        cal.add(Calendar.DAY_OF_YEAR, nextLaterInSameWeek - currentDow)
                    } else {
                        val firstDayNextCycle = selectedDays.first()
                        val daysToEndOfWeek = Calendar.SATURDAY - currentDow
                        val daysIntoNextCycleWeek = firstDayNextCycle // Sunday=1 -> +1 day from Saturday
                        val extraWeeks = (interval - 1) * 7
                        cal.add(Calendar.DAY_OF_YEAR, daysToEndOfWeek + daysIntoNextCycleWeek + extraWeeks)
                    }
                }
            }
            RecurrenceFrequency.MONTHLY -> {
                val origDay = cal.get(Calendar.DAY_OF_MONTH)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.add(Calendar.MONTH, interval)
                val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                cal.set(Calendar.DAY_OF_MONTH, origDay.coerceAtMost(maxDay))
            }
            RecurrenceFrequency.YEARLY -> {
                val origMonth = cal.get(Calendar.MONTH)
                val origDay = cal.get(Calendar.DAY_OF_MONTH)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.add(Calendar.YEAR, interval)
                cal.set(Calendar.MONTH, origMonth)
                val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                cal.set(Calendar.DAY_OF_MONTH, origDay.coerceAtMost(maxDay))
            }
        }
        return cal.timeInMillis
    }

    /**
     * Plans the next recurring occurrence for [completedTask] if eligible and not already generated.
     *
     * - Uses deterministic IDs & [recurrenceInstanceKey] so duplicate generation is impossible.
     * - Clones child subtasks as incomplete under the new parent task.
     * - Carries over attached note IDs for parent & subtasks WITHOUT duplicating any NoteItem.
     */
    fun planNextRecurringOccurrence(
        completedTask: TaskItem,
        allTasks: List<TaskItem>,
        allLinks: List<EntityLink>,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): NextOccurrencePlan? {
        val rule = completedTask.recurrenceRule ?: return null
        if (!rule.isActive) return null
        // Subtasks inherit recurrence from their parent when the parent recurs
        if (completedTask.isSubtask) return null

        val seriesId = ensureSeriesId(completedTask.recurrenceSeriesId, completedTask.id)
        val currentIndex = (completedTask.recurrenceOccurrenceIndex ?: 1).coerceAtLeast(1)
        val nextIndex = currentIndex + 1
        val nextInstanceKey = buildRecurrenceInstanceKey(seriesId, nextIndex)
        val nextDocId = buildDeterministicRecurrenceDocId(seriesId, nextIndex)

        // Idempotency guard: if this occurrence already exists, never generate a duplicate
        val alreadyExists = allTasks.any {
            it.id == nextDocId || it.recurrenceInstanceKey == nextInstanceKey
        }
        if (alreadyExists) return null

        val nextDueMillis = computeNextDueMillis(
            currentDueMillis = completedTask.dueEpochMillis,
            rule = rule,
            nextOccurrenceIndex = nextIndex,
            referenceNowMillis = nowMillis,
            timeZone = timeZone
        ) ?: return null

        val nextParent = TaskItem(
            id = nextDocId,
            userId = completedTask.userId,
            title = completedTask.title,
            notes = completedTask.notes,
            completed = false,
            priority = completedTask.priority,
            dueEpochMillis = nextDueMillis,
            locationName = completedTask.locationName,
            latitude = completedTask.latitude,
            longitude = completedTask.longitude,
            placeId = completedTask.placeId,
            syncSource = SyncSource.LOCAL.wireValue,
            gwsTaskId = null,
            gwsTaskListId = completedTask.gwsTaskListId,
            gwsTaskListTitle = completedTask.gwsTaskListTitle,
            parentTaskId = null,
            gwsParentTaskId = null,
            recurrenceRule = rule,
            recurrenceSeriesId = seriesId,
            recurrenceOccurrenceIndex = nextIndex,
            recurrenceInstanceKey = nextInstanceKey
        )

        val noteLinksByTask = mutableMapOf<String, List<String>>()
        val parentNoteIds = attachedNoteIdsForTask(completedTask.id, allLinks)
        if (parentNoteIds.isNotEmpty()) {
            noteLinksByTask[nextDocId] = parentNoteIds
        }

        val originalSubtasks = subtasksOf(completedTask.id, allTasks)
        val clonedSubtasks = originalSubtasks.mapIndexed { idx, sub ->
            val subDocId = buildDeterministicSubtaskDocId(nextDocId, idx + 1, sub.title)
            val subNoteIds = attachedNoteIdsForTask(sub.id, allLinks)
            if (subNoteIds.isNotEmpty()) {
                noteLinksByTask[subDocId] = subNoteIds
            }
            TaskItem(
                id = subDocId,
                userId = completedTask.userId,
                title = sub.title,
                notes = sub.notes,
                completed = false,
                priority = sub.priority,
                dueEpochMillis = sub.dueEpochMillis?.let { subDue ->
                    val origParentDue = completedTask.dueEpochMillis
                    if (origParentDue != null) {
                        nextDueMillis + (subDue - origParentDue)
                    } else {
                        nextDueMillis
                    }
                },
                locationName = sub.locationName,
                latitude = sub.latitude,
                longitude = sub.longitude,
                placeId = sub.placeId,
                syncSource = SyncSource.LOCAL.wireValue,
                gwsTaskId = null,
                gwsTaskListId = completedTask.gwsTaskListId,
                gwsTaskListTitle = completedTask.gwsTaskListTitle,
                parentTaskId = nextDocId,
                gwsParentTaskId = null,
                recurrenceRule = null,
                recurrenceSeriesId = null,
                recurrenceOccurrenceIndex = null,
                recurrenceInstanceKey = null
            )
        }

        return NextOccurrencePlan(
            nextParentTask = nextParent,
            nextSubtasks = clonedSubtasks,
            noteIdsByTaskId = noteLinksByTask
        )
    }

    private fun attachedNoteIdsForTask(taskId: String, allLinks: List<EntityLink>): List<String> {
        if (taskId.isBlank()) return emptyList()
        return allLinks.mapNotNull { link ->
            val other = link.otherEnd(EntityType.TASK, taskId)
            if (other?.first == EntityType.NOTE) other.second else null
        }.distinct()
    }

    /**
     * Organizes tasks into top-level parent entries with their child subtasks grouped beneath.
     * Orphaned subtasks (whose parent was deleted) appear safely as top-level items.
     */
    fun buildTaskTree(
        visibleTasks: List<TaskItem>,
        allTasks: List<TaskItem>
    ): List<TaskTreeEntry> {
        val allById = allTasks.associateBy { it.id }
        val visibleIds = visibleTasks.map { it.id }.toSet()
        val childrenByParent = allTasks
            .filter { !it.parentTaskId.isNullOrBlank() && it.parentTaskId in allById }
            .groupBy { it.parentTaskId!! }

        val topLevelParents = mutableListOf<TaskItem>()
        val includedParentIds = HashSet<String>()

        for (task in visibleTasks) {
            val parentId = task.parentTaskId
            if (parentId.isNullOrBlank() || parentId !in allById) {
                if (includedParentIds.add(task.id)) {
                    topLevelParents += task
                }
            } else if (parentId !in visibleIds) {
                // Child matches filter (e.g. HIGH priority or ACTIVE) while parent doesn't;
                // include parent so hierarchy stays clear.
                val parent = allById[parentId]
                if (parent != null && includedParentIds.add(parent.id)) {
                    topLevelParents += parent
                }
            }
        }

        return topLevelParents.map { parent ->
            val allChildren = childrenByParent[parent.id].orEmpty()
            val visibleChildren = allChildren.filter { it.id in visibleIds || parent.id in visibleIds }
            TaskTreeEntry(
                parent = parent,
                subtasks = visibleChildren,
                completedSubtasks = allChildren.count { it.completed },
                totalSubtasks = allChildren.size
            )
        }
    }

    private fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
