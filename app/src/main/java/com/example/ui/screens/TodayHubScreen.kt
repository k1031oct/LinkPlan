package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.example.model.GwsSyncState
import com.example.model.HomeHubDisplayModel
import com.example.model.HomeHubLayoutSpec
import com.example.model.HomeOverflowSection
import com.example.model.HomeSwipeDirection
import com.example.model.HomeSwipeNavigationLogic
import com.example.model.HomeTimelineRowModel
import com.example.model.HomeTopStripModel
import com.example.model.LinkedItemSummary
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.example.ui.theme.LocalLinkPlanColors
import kotlin.math.abs

/**
 * Single-screen unified Home layout:
 * - Outer layout fits inside 1 viewport with ZERO outer vertical scroll.
 * - Top fixed 1-line strip: anchor date/weekday, workingLocation, holiday, schedule summary, and optional 今日 link.
 * - Center: ONLY main scrollable region — unified 2-day timeline (anchor day + next day)
 *   supporting horizontal swipe left (+1d) / right (-1d) without breaking vertical scroll or edge-back.
 * - Bottom overflow: current non-timeline items ONLY (overdue, undated, unattached recent notes);
 *   collapses completely to 0dp height when empty.
 */
@Composable
fun TodayHubScreen(
    homeHubState: HomeHubDisplayModel,
    calendarColorsById: Map<String, String> = emptyMap(),
    syncState: GwsSyncState,
    onOpenGwsSync: () -> Unit,
    onNavigateTab: (Int) -> Unit,
    onSwipeNextDay: () -> Unit = {},
    onSwipePrevDay: () -> Unit = {},
    onResetToToday: () -> Unit = {},
    onQuickAddEvent: () -> Unit,
    onQuickAddTask: () -> Unit,
    onQuickAddNote: () -> Unit,
    onEventClick: (ScheduleEvent) -> Unit,
    onTaskClick: (TaskItem) -> Unit,
    onToggleTask: (TaskItem) -> Unit,
    onNoteClick: (NoteItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val swipeThresholdPx = with(density) { 48.dp.toPx() }
    val edgeGuardPx = with(density) { 24.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("today_hub_single_screen")
    ) {
        val isCompactHeight = maxHeight < 580.dp || fontScale > 1.2f
        val verticalGap = HomeHubLayoutSpec.verticalGapDp(isCompactHeight).dp
        val verticalPadding = HomeHubLayoutSpec.verticalPaddingDp(isCompactHeight).dp
        val maxOverflowHeight = min(maxHeight * 0.34f, 224.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = HomeHubLayoutSpec.HORIZONTAL_PADDING_DP.dp, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(verticalGap)
        ) {
            HomeTopHeaderStrip(
                topStrip = homeHubState.topStrip,
                needsReauth = syncState.needsReauth,
                onResetToToday = onResetToToday,
                onOpenGwsSync = onOpenGwsSync
            )

            // Center: ONLY scrollable main timeline covering Anchor day & Next day
            AnimatedContent(
                targetState = homeHubState,
                contentKey = { it.topStrip.anchorDayStartMillis },
                transitionSpec = {
                    val targetMs = targetState.topStrip.anchorDayStartMillis
                    val initialMs = initialState.topStrip.anchorDayStartMillis
                    if (targetMs == initialMs) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val movingForward = targetMs > initialMs
                        val slideIn = slideInHorizontally(animationSpec = tween(160)) { fullWidth ->
                            if (movingForward) fullWidth / 5 else -fullWidth / 5
                        } + fadeIn(animationSpec = tween(140))
                        val slideOut = slideOutHorizontally(animationSpec = tween(140)) { fullWidth ->
                            if (movingForward) -fullWidth / 5 else fullWidth / 5
                        } + fadeOut(animationSpec = tween(120))
                        slideIn togetherWith slideOut
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .homeTimelineHorizontalSwipe(
                        thresholdPx = swipeThresholdPx,
                        edgeGuardPx = edgeGuardPx,
                        onSwipeLeft = onSwipeNextDay,
                        onSwipeRight = onSwipePrevDay
                    ),
                label = "home_timeline_day_transition"
            ) { animatedHubState ->
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("home_unified_timeline"),
                    contentPadding = PaddingValues(
                        top = 2.dp,
                        bottom = if (animatedHubState.overflow.isEmpty) 72.dp else 8.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    animatedHubState.timelineDays.forEach { day ->
                        item(key = "header_${day.dayKey}", contentType = "day_header") {
                            HomeTimelineDayHeader(day = day)
                        }

                        if (day.isEmpty) {
                            item(key = "empty_${day.dayKey}", contentType = "day_empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surface, RectangleShape)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "予定・期限タスクはありません",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else {
                            // 1. All-day events
                            items(
                                items = day.allDayEvents,
                                key = { it.stableKey },
                                contentType = { "timeline_allday" }
                            ) { row ->
                                HomeTimelineEventRow(
                                    row = row,
                                    onEventClick = onEventClick,
                                    onAttachmentClick = onLinkedItemClick
                                )
                            }

                            // 2. Date-only tasks under 期限
                            items(
                                items = day.dateOnlyDueTasks,
                                key = { it.stableKey },
                                contentType = { "timeline_date_task" }
                            ) { row ->
                                HomeTimelineTaskRow(
                                    row = row,
                                    onToggleTask = onToggleTask,
                                    onTaskClick = onTaskClick,
                                    onAttachmentClick = onLinkedItemClick
                                )
                            }

                            // 3. Timed events + timed tasks interleaved on the same chronological axis
                            items(
                                items = day.timedEntries,
                                key = { it.stableKey },
                                contentType = {
                                    when (it) {
                                        is HomeTimelineRowModel.EventRow -> "timeline_timed_event"
                                        is HomeTimelineRowModel.TaskRow -> "timeline_timed_task"
                                    }
                                }
                            ) { row ->
                                when (row) {
                                    is HomeTimelineRowModel.EventRow -> HomeTimelineEventRow(
                                        row = row,
                                        onEventClick = onEventClick,
                                        onAttachmentClick = onLinkedItemClick
                                    )
                                    is HomeTimelineRowModel.TaskRow -> HomeTimelineTaskRow(
                                        row = row,
                                        onToggleTask = onToggleTask,
                                        onTaskClick = onTaskClick,
                                        onAttachmentClick = onLinkedItemClick
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Overflow: strictly non-timeline current items; 0dp height when completely empty
            if (!homeHubState.overflow.isEmpty) {
                HomeBottomOverflowArea(
                    overflow = homeHubState.overflow,
                    maxOverflowHeight = maxOverflowHeight,
                    taskAccent = colors.taskAccent,
                    noteAccent = colors.noteAccent,
                    onToggleTask = onToggleTask,
                    onTaskClick = onTaskClick,
                    onNoteClick = onNoteClick,
                    onNavigateTab = onNavigateTab
                )
            }
        }
    }
}

@Composable
private fun Modifier.homeTimelineHorizontalSwipe(
    thresholdPx: Float,
    edgeGuardPx: Float,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
): Modifier {
    val currentOnLeft by rememberUpdatedState(onSwipeLeft)
    val currentOnRight by rememberUpdatedState(onSwipeRight)
    return this.pointerInput(thresholdPx, edgeGuardPx) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (HomeSwipeNavigationLogic.isWithinEdgeBackZone(down.position.x, size.width.toFloat(), edgeGuardPx)) {
                return@awaitEachGesture
            }
            var totalDx = 0f
            var totalDy = 0f
            var lastX = down.position.x
            var lastY = down.position.y

            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break

                val dx = change.position.x - lastX
                val dy = change.position.y - lastY
                totalDx += dx
                totalDy += dy
                lastX = change.position.x
                lastY = change.position.y

                // Bail out early for predominantly vertical drags so LazyColumn scroll stays 60fps
                if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                    break
                }

                when (
                    HomeSwipeNavigationLogic.evaluateSwipeGesture(
                        startX = down.position.x,
                        containerWidthPx = size.width.toFloat(),
                        totalDx = totalDx,
                        totalDy = totalDy,
                        thresholdPx = thresholdPx,
                        edgeGuardPx = edgeGuardPx
                    )
                ) {
                    HomeSwipeDirection.LEFT_NEXT_DAY -> {
                        change.consume()
                        currentOnLeft()
                        break
                    }
                    HomeSwipeDirection.RIGHT_PREVIOUS_DAY -> {
                        change.consume()
                        currentOnRight()
                        break
                    }
                    HomeSwipeDirection.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun HomeTopHeaderStrip(
    topStrip: HomeTopStripModel,
    needsReauth: Boolean,
    onResetToToday: () -> Unit,
    onOpenGwsSync: () -> Unit
) {
    val colors = LocalLinkPlanColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HomeHubLayoutSpec.TOP_STRIP_HEIGHT_DP.dp)
            .testTag("home_top_strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = topStrip.dateWeekdayLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (!topStrip.workingLocationLabel.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .widthIn(max = HomeHubLayoutSpec.OPTIONAL_CHIP_MAX_WIDTH_DP.dp)
                    .background(colors.calendarContainer, RectangleShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = topStrip.workingLocationLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.calendarAccent,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!topStrip.holidayLabel.isNullOrBlank()) {
            Text(
                text = topStrip.holidayLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.mapAccent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = HomeHubLayoutSpec.OPTIONAL_CHIP_MAX_WIDTH_DP.dp)
            )
        }
        Text(
            text = topStrip.nextEventLabel.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (topStrip.showTodayResetAction) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onResetToToday)
                    .testTag("home_reset_today_button"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .background(colors.calendarContainer, RectangleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "今日",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.calendarAccent,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        if (needsReauth) {
            Surface(
                onClick = onOpenGwsSync,
                shape = RectangleShape,
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .height(HomeHubLayoutSpec.TOP_STRIP_HEIGHT_DP.dp)
                    .testTag("hub_gws_connect_button")
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "GWS再連携",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeBottomOverflowArea(
    overflow: HomeOverflowSection,
    maxOverflowHeight: androidx.compose.ui.unit.Dp,
    taskAccent: androidx.compose.ui.graphics.Color,
    noteAccent: androidx.compose.ui.graphics.Color,
    onToggleTask: (TaskItem) -> Unit,
    onTaskClick: (TaskItem) -> Unit,
    onNoteClick: (NoteItem) -> Unit,
    onNavigateTab: (Int) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxOverflowHeight)
            .testTag("home_overflow_section"),
        contentPadding = PaddingValues(bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (overflow.overdueTasks.isNotEmpty()) {
            item(key = "hdr_overdue", contentType = "overflow_hdr") {
                HomeOverflowBucketHeader(
                    title = "期限切れ",
                    count = overflow.overdueTasks.size,
                    accent = MaterialTheme.colorScheme.error,
                    navLabel = "タスクへ →",
                    onNavClick = { onNavigateTab(2) }
                )
            }
            items(
                items = overflow.overdueTasks,
                key = { "ov_${it.stableKey}" },
                contentType = { "overflow_task" }
            ) { item ->
                HomeOverflowTaskRow(
                    item = item,
                    accent = taskAccent,
                    onToggle = { onToggleTask(item.task) },
                    onClick = { onTaskClick(item.task) }
                )
            }
        }

        if (overflow.undatedTasks.isNotEmpty()) {
            item(key = "hdr_undated", contentType = "overflow_hdr") {
                HomeOverflowBucketHeader(
                    title = "日付なし",
                    count = overflow.undatedTasks.size,
                    accent = taskAccent,
                    navLabel = if (overflow.overdueTasks.isEmpty()) "タスクへ →" else null,
                    onNavClick = if (overflow.overdueTasks.isEmpty()) {
                        { onNavigateTab(2) }
                    } else null
                )
            }
            items(
                items = overflow.undatedTasks,
                key = { "nd_${it.stableKey}" },
                contentType = { "overflow_task" }
            ) { item ->
                HomeOverflowTaskRow(
                    item = item,
                    accent = taskAccent,
                    onToggle = { onToggleTask(item.task) },
                    onClick = { onTaskClick(item.task) }
                )
            }
        }

        if (overflow.unattachedRecentNotes.isNotEmpty()) {
            item(key = "hdr_unattached_notes", contentType = "overflow_hdr") {
                HomeOverflowBucketHeader(
                    title = "未添付メモ",
                    count = overflow.unattachedRecentNotes.size,
                    accent = noteAccent,
                    navLabel = "メモへ →",
                    onNavClick = { onNavigateTab(3) }
                )
            }
            items(
                items = overflow.unattachedRecentNotes,
                key = { "un_${it.stableKey}" },
                contentType = { "overflow_note" }
            ) { item ->
                HomeOverflowNoteRow(
                    item = item,
                    onClick = onNoteClick
                )
            }
        }
    }
}
