package com.example.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.model.HomeSwipeNavigationLogic
import com.example.model.NoteCategorySwipeOutcome
import com.example.model.NoteDomainLogic
import com.example.model.NoteFilterCategory
import kotlin.math.abs

private val NOTES_CHROME_ITEM_KEYS = setOf(
    "section_switch_and_actions",
    "drive_status_banner",
    "breadcrumbs",
    "search_and_category"
)

/**
 * Horizontal swipe switcher scoped strictly to the extension-filtered detection list region in [NotesScreen]:
 * - Excludes top section tabs, error banners, horizontal breadcrumb scroll, and search field chrome.
 * - Preserves vertical LazyColumn scrolling and Android system edge-back zones.
 */
@Composable
internal fun Modifier.notesDetectionListHorizontalSwipe(
    listState: LazyListState,
    selectedCategory: NoteFilterCategory,
    thresholdPx: Float = with(LocalDensity.current) { 48.dp.toPx() },
    edgeGuardPx: Float = with(LocalDensity.current) { 24.dp.toPx() },
    onSelectCategory: (NoteFilterCategory) -> Unit
): Modifier {
    val currentListState by rememberUpdatedState(listState)
    val currentCategory by rememberUpdatedState(selectedCategory)
    val currentOnSelect by rememberUpdatedState(onSelectCategory)

    return this.pointerInput(thresholdPx, edgeGuardPx) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (HomeSwipeNavigationLogic.isWithinEdgeBackZone(down.position.x, size.width.toFloat(), edgeGuardPx)) {
                return@awaitEachGesture
            }
            val layoutInfo = currentListState.layoutInfo
            val chromeBottomPx = layoutInfo.visibleItemsInfo
                .filter { it.key in NOTES_CHROME_ITEM_KEYS }
                .maxOfOrNull { (it.offset - layoutInfo.viewportStartOffset) + it.size } ?: 0
            if (down.position.y < chromeBottomPx.toFloat()) {
                return@awaitEachGesture
            }

            var totalDx = 0f
            var totalDy = 0f
            var lastX = down.position.x
            var lastY = down.position.y

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || change.isConsumed) break

                val dx = change.position.x - lastX
                val dy = change.position.y - lastY
                totalDx += dx
                totalDy += dy
                lastX = change.position.x
                lastY = change.position.y

                if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                    break
                }

                val res = NoteDomainLogic.evaluateCategorySwipe(
                    current = currentCategory,
                    startX = down.position.x,
                    containerWidthPx = size.width.toFloat(),
                    totalDx = totalDx,
                    totalDy = totalDy,
                    thresholdPx = thresholdPx,
                    edgeGuardPx = edgeGuardPx
                )
                when (res.outcome) {
                    NoteCategorySwipeOutcome.CHANGED -> {
                        change.consume()
                        currentOnSelect(res.targetCategory)
                        break
                    }
                    NoteCategorySwipeOutcome.CONSUMED_AT_BOUNDARY -> {
                        change.consume()
                        break
                    }
                    NoteCategorySwipeOutcome.IGNORE -> Unit
                }
            }
        }
    }
}
