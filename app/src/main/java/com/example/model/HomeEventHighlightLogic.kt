package com.example.model

enum class HomeTimedEventHighlight {
    NONE,
    ONGOING,
    NEXT_UPCOMING
}

data class TimedEventHighlightSet(
    val ongoingEventIds: Set<String> = emptySet(),
    val nextUpcomingEventId: String? = null
)

/**
 * Pure canonical derivation for highlighting timed events on Home's unified timeline:
 * - Only non-all-day, non-workingLocation events participate.
 * - Ongoing events (`startEpochMillis <= nowMillis < endEpochMillis`) receive [HomeTimedEventHighlight.ONGOING].
 * - Strictly the single nearest upcoming event (`startEpochMillis > nowMillis`) receives [HomeTimedEventHighlight.NEXT_UPCOMING].
 * - Both states are resolved independently so an ongoing event and the next upcoming event can coexist.
 */
object HomeEventHighlightLogic {

    fun resolve(
        events: Iterable<ScheduleEvent>,
        nowMillis: Long
    ): TimedEventHighlightSet {
        val eligible = LinkedHashMap<String, ScheduleEvent>()
        for (evt in events) {
            if (evt.allDay || evt.isWorkingLocation || evt.id.isBlank()) continue
            eligible.putIfAbsent(evt.id, evt)
        }
        if (eligible.isEmpty()) {
            return TimedEventHighlightSet()
        }

        val ongoingIds = LinkedHashSet<String>()
        var nearestUpcoming: ScheduleEvent? = null
        val upcomingComparator = compareBy<ScheduleEvent> { it.startEpochMillis }
            .thenBy { it.title }
            .thenBy { it.id }

        for (evt in eligible.values) {
            val endMs = evt.endEpochMillis.coerceAtLeast(evt.startEpochMillis)
            if (evt.startEpochMillis <= nowMillis && nowMillis < endMs) {
                ongoingIds += evt.id
            } else if (evt.startEpochMillis > nowMillis) {
                if (nearestUpcoming == null || upcomingComparator.compare(evt, nearestUpcoming) < 0) {
                    nearestUpcoming = evt
                }
            }
        }

        return TimedEventHighlightSet(
            ongoingEventIds = ongoingIds,
            nextUpcomingEventId = nearestUpcoming?.id
        )
    }
}
