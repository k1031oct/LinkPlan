package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.GwsSyncState
import com.example.model.LinkedItemSummary
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.SyncSourcePill
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun TodayHubScreen(
    snapshot: WorkspaceSnapshot,
    syncState: GwsSyncState,
    onOpenGwsSync: () -> Unit,
    onNavigateTab: (Int) -> Unit,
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
    val todayDateLabel = remember {
        SimpleDateFormat("yyyy年M月d日 (E)", Locale.JAPAN).format(Date())
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.JAPAN) }
    val dateShortFmt = remember { SimpleDateFormat("M/d", Locale.JAPAN) }

    val todayEvents = remember(snapshot.events) {
        val cal = Calendar.getInstance()
        val y = cal.get(Calendar.YEAR)
        val d = cal.get(Calendar.DAY_OF_YEAR)
        snapshot.events.filter { evt ->
            val ec = Calendar.getInstance().apply { timeInMillis = evt.startEpochMillis }
            ec.get(Calendar.YEAR) == y && ec.get(Calendar.DAY_OF_YEAR) == d
        }
    }

    val upcomingEvents = remember(snapshot.events, todayEvents) {
        if (todayEvents.isNotEmpty()) todayEvents
        else snapshot.events.filter { it.endEpochMillis >= System.currentTimeMillis() }.take(4)
    }

    val activeTasks = remember(snapshot.tasks) {
        snapshot.tasks.filter { !it.completed }.take(5)
    }

    val featuredNotes = remember(snapshot.notes) {
        snapshot.notes.take(6)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Editorial Date Header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = todayDateLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "今日のワークスペース",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        // GWS Quick Connect Banner if not yet connected
        if (!syncState.connected) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudSync,
                                contentDescription = "GWS連携",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Google Workspaceの既存データを読み込む",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "カレンダー・タスク・ドライブのメモを双方向同期できます",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Button(
                            onClick = onOpenGwsSync,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("hub_gws_connect_button")
                        ) {
                            Text("連携", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // 4-Pillar Summary Grid
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PillarMetricCard(
                    icon = Icons.Filled.CalendarMonth,
                    label = "予定",
                    count = snapshot.events.size,
                    accent = colors.calendarAccent,
                    container = colors.calendarContainer,
                    onClick = { onNavigateTab(1) },
                    modifier = Modifier.weight(1f).testTag("hub_pillar_calendar")
                )
                PillarMetricCard(
                    icon = Icons.Filled.CheckCircle,
                    label = "未完了",
                    count = snapshot.tasks.count { !it.completed },
                    accent = colors.taskAccent,
                    container = colors.taskContainer,
                    onClick = { onNavigateTab(2) },
                    modifier = Modifier.weight(1f).testTag("hub_pillar_tasks")
                )
                PillarMetricCard(
                    icon = Icons.Filled.Description,
                    label = "メモ",
                    count = snapshot.notes.size,
                    accent = colors.noteAccent,
                    container = colors.noteContainer,
                    onClick = { onNavigateTab(3) },
                    modifier = Modifier.weight(1f).testTag("hub_pillar_notes")
                )
                PillarMetricCard(
                    icon = Icons.Filled.LocationOn,
                    label = "場所",
                    count = snapshot.places.size,
                    accent = colors.mapAccent,
                    container = colors.mapContainer,
                    onClick = { onNavigateTab(4) },
                    modifier = Modifier.weight(1f).testTag("hub_pillar_map")
                )
            }
        }

        // Quick-Create Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickActionPill("予定を追加", colors.calendarAccent, onQuickAddEvent, Modifier.weight(1f).testTag("quick_add_event"))
                QuickActionPill("タスク追加", colors.taskAccent, onQuickAddTask, Modifier.weight(1f).testTag("quick_add_task"))
                QuickActionPill("メモ作成", colors.noteAccent, onQuickAddNote, Modifier.weight(1f).testTag("quick_add_note"))
            }
        }

        // Upcoming / Today Events Section
        item {
            SectionHeader(
                title = if (todayEvents.isNotEmpty()) "今日のスケジュール" else "直近のスケジュール",
                actionLabel = "カレンダーを見る",
                onAction = { onNavigateTab(1) }
            )
        }

        if (upcomingEvents.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.CalendarMonth,
                    accentColor = colors.calendarAccent,
                    title = "予定がありません",
                    subtitle = "新しい予定を追加するか、Googleカレンダーと同期して既存スケジュールを読み込めます。"
                )
            }
        } else {
            items(upcomingEvents, key = { "hub_evt_${it.id}" }) { evt ->
                val linked = remember(snapshot, evt.id) {
                    snapshot.linkedItemsFor(EntityType.EVENT, evt.id)
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onEventClick(evt) }
                        .testTag("hub_event_card_${evt.id}")
                ) {
                    Row(modifier = Modifier.padding(14.dp)) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(54.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.calendarAccent)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (evt.allDay) {
                                        "${dateShortFmt.format(Date(evt.startEpochMillis))} 終日"
                                    } else {
                                        "${dateShortFmt.format(Date(evt.startEpochMillis))} ${timeFmt.format(Date(evt.startEpochMillis))} - ${timeFmt.format(Date(evt.endEpochMillis))}"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.calendarAccent
                                )
                                SyncSourcePill(
                                    syncedWithGws = evt.isSyncedWithGws,
                                    label = if (evt.isSyncedWithGws) "GCal" else "保存済"
                                )
                            }
                            Text(
                                text = evt.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!evt.locationName.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LocationOn,
                                        contentDescription = "場所",
                                        tint = colors.mapAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = evt.locationName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.mapAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            LinkedItemsChipStrip(
                                linkedItems = linked,
                                onItemClick = onLinkedItemClick
                            )
                        }
                    }
                }
            }
        }

        // Active Tasks Section
        item {
            SectionHeader(
                title = "進行中のタスク",
                actionLabel = "すべて表示",
                onAction = { onNavigateTab(2) }
            )
        }

        if (activeTasks.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.CheckCircle,
                    accentColor = colors.taskAccent,
                    title = "未完了のタスクはありません",
                    subtitle = "タスクを作成し、関連するメモや場所をリンクして作業を整理しましょう。"
                )
            }
        } else {
            items(activeTasks, key = { "hub_task_${it.id}" }) { task ->
                val linked = remember(snapshot, task.id) {
                    snapshot.linkedItemsFor(EntityType.TASK, task.id)
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onTaskClick(task) }
                        .testTag("hub_task_card_${task.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        IconButton(
                            onClick = { onToggleTask(task) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (task.completed) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                                contentDescription = "完了切替",
                                tint = if (task.completed) colors.taskAccent else MaterialTheme.colorScheme.outline
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None
                            )
                            if (task.dueEpochMillis != null || !task.locationName.isNullOrBlank()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    task.dueEpochMillis?.let { due ->
                                        Text(
                                            text = "期限 ${dateShortFmt.format(Date(due))}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.taskAccent
                                        )
                                    }
                                    if (!task.locationName.isNullOrBlank()) {
                                        Text(
                                            text = task.locationName,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.mapAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            LinkedItemsChipStrip(
                                linkedItems = linked,
                                onItemClick = onLinkedItemClick
                            )
                        }
                    }
                }
            }
        }

        // Featured Notes Horizontal Shelf
        item {
            SectionHeader(
                title = "メモ・ドキュメント",
                actionLabel = "メモ一覧",
                onAction = { onNavigateTab(3) }
            )
        }

        if (featuredNotes.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.Description,
                    accentColor = colors.noteAccent,
                    title = "メモがまだありません",
                    subtitle = "議事録やチェックリストを作成してタスクや予定に紐づけましょう。"
                )
            }
        } else {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(featuredNotes, key = { "hub_note_${it.id}" }) { note ->
                        val linkCount = snapshot.linkCountFor(EntityType.NOTE, note.id)
                        val tint = when (note.colorKey) {
                            "AMBER" -> colors.noteAmber
                            "TEAL" -> colors.noteTeal
                            "INDIGO" -> colors.noteIndigo
                            "CORAL" -> colors.noteCoral
                            else -> colors.noteIvory
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = tint,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .width(205.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onNoteClick(note) }
                                .testTag("hub_note_card_${note.id}")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (note.pinned) {
                                        Icon(
                                            imageVector = Icons.Filled.PushPin,
                                            contentDescription = "ピン留め",
                                            tint = colors.noteAccent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = note.content.ifBlank { "内容なし" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.height(52.dp)
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SyncSourcePill(
                                        syncedWithGws = note.isSyncedWithGws,
                                        label = if (note.isSyncedWithGws) "Drive" else "メモ"
                                    )
                                    if (linkCount > 0) {
                                        Text(
                                            text = "リンク ${linkCount}件",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillarMetricCard(
    icon: ImageVector,
    label: String,
    count: Int,
    accent: Color,
    container: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickActionPill(
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = accent.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = modifier.height(44.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = actionLabel,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onAction)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
