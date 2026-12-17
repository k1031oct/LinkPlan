package com.example.model

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

enum class HomeSwipeDirection {
    NONE,
    LEFT_NEXT_DAY,
    RIGHT_PREVIOUS_DAY
}

/**
 * Pure domain logic for Home summary timeline horizontal date swipes:
 * - Left swipe (totalDx < 0) advances to the next day (+1 day).
 * - Right swipe (totalDx > 0) moves to the previous day (-1 day).
 * - Rejects sub-threshold drags, vertically-dominant gestures (scroll protection),
 *   and drags originating inside Android system edge-back zones.
 */
object HomeSwipeNavigationLogic {

    private const val HORIZONTAL_DOMINANCE_RATIO = 1.45f

    fun evaluateSwipeGesture(
        startX: Float,
        containerWidthPx: Float,
        totalDx: Float,
        totalDy: Float,
        thresholdPx: Float,
        edgeGuardPx: Float
    ): HomeSwipeDirection {
        if (edgeGuardPx > 0f && startX < edgeGuardPx) {
            return HomeSwipeDirection.NONE
        }
        if (edgeGuardPx > 0f && containerWidthPx > 0f && startX > (containerWidthPx - edgeGuardPx)) {
            return HomeSwipeDirection.NONE
        }
        val absDx = abs(totalDx)
        val absDy = abs(totalDy)
        if (absDx < thresholdPx) {
            return HomeSwipeDirection.NONE
        }
        if (absDx <= absDy * HORIZONTAL_DOMINANCE_RATIO) {
            return HomeSwipeDirection.NONE
        }
        return if (totalDx < 0f) {
            HomeSwipeDirection.LEFT_NEXT_DAY
        } else {
            HomeSwipeDirection.RIGHT_PREVIOUS_DAY
        }
    }

    fun isWithinEdgeBackZone(
        startX: Float,
        containerWidthPx: Float,
        edgeGuardPx: Float
    ): Boolean {
        if (edgeGuardPx <= 0f) return false
        if (startX < edgeGuardPx) return true
        return containerWidthPx > 0f && startX > (containerWidthPx - edgeGuardPx)
    }

    fun shiftAnchorDayMillis(
        currentAnchorMillis: Long,
        deltaDays: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val normalized = CalendarDomainLogic.startOfDayMillis(currentAnchorMillis, timeZone)
        if (deltaDays == 0) return normalized
        return Calendar.getInstance(timeZone).apply {
            timeInMillis = normalized
            add(Calendar.DAY_OF_YEAR, deltaDays)
        }.timeInMillis
    }
}

/**
 * Shared fixed-height layout constants for Home single-screen structure so showing/hiding
 * the non-today "今日" link or varying header text lengths never shifts the timeline.
 */
object HomeHubLayoutSpec {
    const val TOP_STRIP_HEIGHT_DP: Int = 48
    const val RESET_BUTTON_MIN_TOUCH_DP: Int = 48
    const val COMPACT_VERTICAL_PADDING_DP: Int = 2
    const val REGULAR_VERTICAL_PADDING_DP: Int = 4
    const val COMPACT_VERTICAL_GAP_DP: Int = 6
    const val REGULAR_VERTICAL_GAP_DP: Int = 8
    const val HORIZONTAL_PADDING_DP: Int = 14
    const val OPTIONAL_CHIP_MAX_WIDTH_DP: Int = 96

    fun verticalPaddingDp(isCompactHeight: Boolean): Int =
        if (isCompactHeight) COMPACT_VERTICAL_PADDING_DP else REGULAR_VERTICAL_PADDING_DP

    fun verticalGapDp(isCompactHeight: Boolean): Int =
        if (isCompactHeight) COMPACT_VERTICAL_GAP_DP else REGULAR_VERTICAL_GAP_DP

    fun topStripHeightDp(
        @Suppress("UNUSED_PARAMETER") showTodayResetAction: Boolean,
        @Suppress("UNUSED_PARAMETER") needsReauth: Boolean
    ): Int = TOP_STRIP_HEIGHT_DP

    fun timelineTopYDp(
        isCompactHeight: Boolean,
        showTodayResetAction: Boolean,
        needsReauth: Boolean
    ): Int = verticalPaddingDp(isCompactHeight) +
        topStripHeightDp(showTodayResetAction, needsReauth) +
        verticalGapDp(isCompactHeight)
}
