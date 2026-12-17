package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SubdirectoryArrowRight
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskTreeEntry
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.SyncSourcePill
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TaskFilter(val label: String) {
    ALL("すべて"),
    ACTIVE("未完了"),
    COMPLETED("完了済"),
    HIGH("優先度:高")
}

@Composable
fun TasksScreen(
    snapshot: WorkspaceSnapshot,
    onToggleTask: (TaskItem) -> Unit,
    onEditTask: (TaskItem) -> Unit,
    onAddSubtask: (TaskItem, String) -> Unit,
    onQuickAttachNotesToTask: (TaskItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    var filter by remember { mutableStateOf(TaskFilter.ACTIVE) }
    var quickAddParentId by remember { mutableStateOf<String?>(null) }
    var quickSubtaskTitle by remember { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("M/d (E)", Locale.JAPAN) }

    val filteredTasks = remember(snapshot.tasks, filter) {
        when (filter) {
            TaskFilter.ALL -> snapshot.tasks
            TaskFilter.ACTIVE -> snapshot.tasks.filter { !it.completed }
            TaskFilter.COMPLETED -> snapshot.tasks.filter { it.completed }
            TaskFilter.HIGH -> snapshot.tasks.filter { !it.completed && it.priorityEnum == TaskPriority.HIGH }
        }
    }

    val taskTree = remember(filteredTasks, snapshot.tasks) {
        TaskDomainLogic.buildTaskTree(filteredTasks, snapshot.tasks)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Equal-width adjacent sharp filter tabs (zero borders)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TaskFilter.entries.forEach { tab ->
                    val selected = filter == tab
                    Surface(
                        onClick = { filter = tab },
                        shape = RectangleShape,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("task_filter_${tab.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (taskTree.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.CheckCircle,
                    accentColor = colors.taskAccent,
                    title = "該当するタスクがありません",
                    subtitle = "右下の＋ボタンで作成するか、設定からGoogleタスクと同期できます。"
                )
            }
        } else {
            items(taskTree, key = { it.parent.id }) { entry ->
                TaskTreeCard(
                    entry = entry,
                    snapshot = snapshot,
                    dateFmt = dateFmt,
                    isQuickAddingSubtask = quickAddParentId == entry.parent.id,
                    quickSubtaskTitle = if (quickAddParentId == entry.parent.id) quickSubtaskTitle else "",
                    onQuickSubtaskTitleChange = { quickSubtaskTitle = it },
                    onToggleQuickAddSubtask = {
                        if (quickAddParentId == entry.parent.id) {
                            quickAddParentId = null
                            quickSubtaskTitle = ""
                        } else {
                            quickAddParentId = entry.parent.id
                            quickSubtaskTitle = ""
                        }
                    },
                    onConfirmQuickAddSubtask = {
                        val trimmed = quickSubtaskTitle.trim()
                        if (trimmed.isNotEmpty()) {
                            onAddSubtask(entry.parent, trimmed)
                            quickSubtaskTitle = ""
                            quickAddParentId = null
                        }
                    },
                    onToggleTask = onToggleTask,
                    onEditTask = onEditTask,
                    onQuickAttachNotesToTask = onQuickAttachNotesToTask,
                    onLinkedItemClick = onLinkedItemClick
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskTreeCard(
    entry: TaskTreeEntry,
    snapshot: WorkspaceSnapshot,
    dateFmt: SimpleDateFormat,
    isQuickAddingSubtask: Boolean,
    quickSubtaskTitle: String,
    onQuickSubtaskTitleChange: (String) -> Unit,
    onToggleQuickAddSubtask: () -> Unit,
    onConfirmQuickAddSubtask: () -> Unit,
    onToggleTask: (TaskItem) -> Unit,
    onEditTask: (TaskItem) -> Unit,
    onQuickAttachNotesToTask: (TaskItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit
) {
    val colors = LocalLinkPlanColors.current
    val task = entry.parent
    val linked = remember(snapshot, task.id) {
        snapshot.linkedItemsFor(EntityType.TASK, task.id)
    }
    val priorityColor = when (task.priorityEnum) {
        TaskPriority.HIGH -> colors.mapAccent
        TaskPriority.MEDIUM -> colors.noteAccent
        TaskPriority.LOW -> colors.taskAccent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .clickable { onEditTask(task) }
            .testTag("task_card_${task.id}")
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            IconButton(
                onClick = { onToggleTask(task) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("task_toggle_${task.id}")
            ) {
                Icon(
                    imageVector = if (task.completed) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                    contentDescription = if (task.completed) "未完了に戻す" else "完了にする",
                    tint = if (task.completed) colors.taskAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (task.completed) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .background(priorityColor.copy(alpha = 0.16f), RectangleShape)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = task.priorityEnum.displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = priorityColor
                        )
                    }
                }

                if (!task.notes.isNullOrBlank()) {
                    Text(
                        text = task.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SyncSourcePill(
                        syncedWithGws = task.isSyncedWithGws,
                        label = task.gwsTaskListTitle?.takeIf { task.isSyncedWithGws }
                            ?: if (task.isSyncedWithGws) "Googleタスク" else "ローカル"
                    )
                    if (entry.totalSubtasks > 0) {
                        Box(
                            modifier = Modifier
                                .background(colors.taskContainer, RectangleShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("task_subtask_progress_${task.id}")
                        ) {
                            Text(
                                text = "子タスク ${entry.completedSubtasks}/${entry.totalSubtasks}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.taskAccent
                            )
                        }
                    }
                    if (task.isRecurringActive) {
                        Row(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.secondaryContainer, RectangleShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("task_recurrence_badge_${task.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Repeat,
                                contentDescription = "繰り返しタスク",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = task.recurrenceRule?.summaryLabel().orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    task.dueEpochMillis?.let { due ->
                        Text(
                            text = "期限 ${dateFmt.format(Date(due))}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.taskAccent
                        )
                    }
                    if (!task.locationName.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LocationOn,
                                contentDescription = "場所",
                                tint = colors.mapAccent,
                                modifier = Modifier.size(12.dp)
                            )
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

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = { onQuickAttachNotesToTask(task) },
                        shape = RectangleShape,
                        color = colors.noteContainer.copy(alpha = 0.7f),
                        modifier = Modifier.testTag("task_link_note_${task.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = "メモを添付",
                                tint = colors.noteAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text("メモ添付", style = MaterialTheme.typography.labelSmall, color = colors.noteAccent)
                        }
                    }
                    Surface(
                        onClick = onToggleQuickAddSubtask,
                        shape = RectangleShape,
                        color = colors.taskContainer.copy(alpha = 0.7f),
                        modifier = Modifier.testTag("task_quick_subtask_btn_${task.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "子タスクを追加",
                                tint = colors.taskAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text("子タスク追加", style = MaterialTheme.typography.labelSmall, color = colors.taskAccent)
                        }
                    }
                }
            }
        }

        if (isQuickAddingSubtask) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextField(
                    value = quickSubtaskTitle,
                    onValueChange = onQuickSubtaskTitleChange,
                    placeholder = { Text("子タスク名を入力…") },
                    singleLine = true,
                    shape = RectangleShape,
                    colors = flatTextFieldColors(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("quick_subtask_input_${task.id}")
                )
                Button(
                    onClick = onConfirmQuickAddSubtask,
                    enabled = quickSubtaskTitle.isNotBlank(),
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("quick_subtask_save_${task.id}")
                ) {
                    Text("追加")
                }
            }
        }

        if (entry.subtasks.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), RectangleShape)
                    .padding(start = 18.dp, end = 12.dp, top = 4.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                entry.subtasks.forEach { subtask ->
                    val subNotesCount = snapshot.attachedNotesFor(EntityType.TASK, subtask.id).size
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditTask(subtask) }
                            .padding(vertical = 2.dp)
                            .testTag("subtask_row_${subtask.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SubdirectoryArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(15.dp)
                        )
                        IconButton(
                            onClick = { onToggleTask(subtask) },
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("subtask_toggle_${subtask.id}")
                        ) {
                            Icon(
                                imageVector = if (subtask.completed) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                                contentDescription = if (subtask.completed) "子タスクを未完了に戻す" else "子タスクを完了にする",
                                tint = if (subtask.completed) colors.taskAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = subtask.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (subtask.completed) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                textDecoration = if (subtask.completed) TextDecoration.LineThrough else TextDecoration.None,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                subtask.dueEpochMillis?.let { due ->
                                    Text(
                                        text = "期限 ${dateFmt.format(Date(due))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.taskAccent
                                    )
                                }
                                if (subNotesCount > 0) {
                                    Text(
                                        text = "メモ${subNotesCount}件",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.noteAccent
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
