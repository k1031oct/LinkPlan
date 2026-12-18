package com.example.model

import kotlin.math.abs

enum class NoteCategorySwipeOutcome {
    IGNORE,
    CONSUMED_AT_BOUNDARY,
    CHANGED
}

data class NoteCategorySwipeResult(
    val outcome: NoteCategorySwipeOutcome,
    val targetCategory: NoteFilterCategory
)

object NoteDomainLogic {

    private const val HORIZONTAL_DOMINANCE_RATIO = 1.45f

    /**
     * Moves across the 6 note extension/attribute categories in canonical order:
     * ALL (0) <-> DOCUMENT (1) <-> MARKDOWN (2) <-> PDF (3) <-> IMAGE (4) <-> FILE (5).
     * Clamps cleanly at both ends without wrapping around.
     */
    fun adjacentNoteCategory(current: NoteFilterCategory, step: Int): NoteFilterCategory {
        val items = NoteFilterCategory.entries
        val currentIdx = items.indexOf(current).coerceAtLeast(0)
        val targetIdx = (currentIdx + step).coerceIn(0, items.lastIndex)
        return items[targetIdx]
    }

    /**
     * Evaluates a drag on the memo extension-grouped detection list using the same
     * horizontal-dominance idiom as Home date swipes so vertical LazyColumn scrolling stays crisp.
     */
    fun evaluateCategorySwipe(
        current: NoteFilterCategory,
        startX: Float,
        containerWidthPx: Float,
        totalDx: Float,
        totalDy: Float,
        thresholdPx: Float,
        edgeGuardPx: Float = 0f
    ): NoteCategorySwipeResult {
        if (HomeSwipeNavigationLogic.isWithinEdgeBackZone(startX, containerWidthPx, edgeGuardPx)) {
            return NoteCategorySwipeResult(NoteCategorySwipeOutcome.IGNORE, current)
        }
        val absDx = abs(totalDx)
        val absDy = abs(totalDy)
        if (absDx < thresholdPx || absDx <= absDy * HORIZONTAL_DOMINANCE_RATIO) {
            return NoteCategorySwipeResult(NoteCategorySwipeOutcome.IGNORE, current)
        }
        val step = if (totalDx < 0f) +1 else -1
        val next = adjacentNoteCategory(current, step)
        return NoteCategorySwipeResult(
            outcome = if (next != current) {
                NoteCategorySwipeOutcome.CHANGED
            } else {
                NoteCategorySwipeOutcome.CONSUMED_AT_BOUNDARY
            },
            targetCategory = next
        )
    }
}
