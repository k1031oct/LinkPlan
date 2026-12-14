package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.SavedPlace
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LinkedItemsChipStrip
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.SyncSourcePill
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TaskFilter(val label: String) {
    ALL("すべて"),
    ACTIVE("未完了"),
    COMPLETED("完了済"),
    HIGH("優先度: 高")
}

@Composable
fun TasksScreen(
    snapshot: WorkspaceSnapshot,
    onToggleTask: (TaskItem) -> Unit,
    onEditTask: (TaskItem) -> Unit,
    onQuickLinkNoteToTask: (TaskItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    var filter by remember { mutableStateOf(TaskFilter.ACTIVE) }
    val dateFmt = remember { SimpleDateFormat("M/d (E)", Locale.JAPAN) }

    val filteredTasks = remember(snapshot.tasks, filter) {
        when (filter) {
            TaskFilter.ALL -> snapshot.tasks
            TaskFilter.ACTIVE -> snapshot.tasks.filter { !it.completed }
            TaskFilter.COMPLETED -> snapshot.tasks.filter { it.completed }
            TaskFilter.HIGH -> snapshot.tasks.filter { !it.completed && it.priorityEnum == TaskPriority.HIGH }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskFilter.entries.forEach { tab ->
                    FilterChip(
                        selected = filter == tab,
                        onClick = { filter = tab },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("task_filter_${tab.name}")
                    )
                }
            }
        }

        if (filteredTasks.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Filled.CheckCircle,
                    accentColor = colors.taskAccent,
                    title = "該当するタスクがありません",
                    subtitle = "右下の＋ボタンで新しいタスクを作成するか、Googleタスクと同期して既存タスクを読み込めます。"
                )
            }
        } else {
            items(filteredTasks, key = { it.id }) { task ->
                val linked = remember(snapshot, task.id) {
                    snapshot.linkedItemsFor(EntityType.TASK, task.id)
                }
                val priorityColor = when (task.priorityEnum) {
                    TaskPriority.HIGH -> colors.mapAccent
                    TaskPriority.MEDIUM -> colors.noteAccent
                    TaskPriority.LOW -> colors.taskAccent
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onEditTask(task) }
                        .testTag("task_card_${task.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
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
                                tint = if (task.completed) colors.taskAccent else MaterialTheme.colorScheme.outline
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(top = 4.dp),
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
                                    color = if (task.completed) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = priorityColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = task.priorityEnum.displayLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = priorityColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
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

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SyncSourcePill(
                                    syncedWithGws = task.isSyncedWithGws,
                                    label = task.gwsTaskListTitle?.takeIf { task.isSyncedWithGws }
                                        ?: if (task.isSyncedWithGws) "Googleタスク" else "ローカル"
                                )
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
                                            modifier = Modifier.size(13.dp)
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

                            AssistChip(
                                onClick = { onQuickLinkNoteToTask(task) },
                                label = { Text("メモを紐づける") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Description,
                                        contentDescription = "メモを紐づける",
                                        tint = colors.noteAccent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                modifier = Modifier.testTag("task_link_note_${task.id}")
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorSheet(
    initialTask: TaskItem,
    snapshot: WorkspaceSnapshot,
    gwsConnected: Boolean,
    onSave: (TaskItem, Boolean) -> Unit,
    onDelete: ((TaskItem) -> Unit)?,
    onAddLinkClick: (TaskItem, EntityType?) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isEditing = initialTask.id.isNotBlank()

    var title by remember(initialTask) { mutableStateOf(initialTask.title) }
    var notes by remember(initialTask) { mutableStateOf(initialTask.notes.orEmpty()) }
    var priority by remember(initialTask) { mutableStateOf(initialTask.priorityEnum) }
    var dueMillis by remember(initialTask) { mutableStateOf(initialTask.dueEpochMillis) }
    var locationName by remember(initialTask) { mutableStateOf(initialTask.locationName.orEmpty()) }
    var latitude by remember(initialTask) { mutableStateOf(initialTask.latitude) }
    var longitude by remember(initialTask) { mutableStateOf(initialTask.longitude) }
    var placeId by remember(initialTask) { mutableStateOf(initialTask.placeId) }
    var syncToGws by remember(initialTask, gwsConnected) {
        mutableStateOf(gwsConnected || initialTask.isSyncedWithGws)
    }

    val dateFmt = remember { SimpleDateFormat("yyyy/M/d (E)", Locale.JAPAN) }
    val linkedItems = remember(snapshot, initialTask.id) {
        if (isEditing) snapshot.linkedItemsFor(EntityType.TASK, initialTask.id) else emptyList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEditing) "タスクを編集" else "新しいタスク",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (isEditing && onDelete != null) {
                    IconButton(
                        onClick = {
                            onDelete(initialTask)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("delete_task_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "タスクを削除",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タスク名") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("task_title_input")
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("詳細メモ（Googleタスクにも保存）") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("task_notes_input")
            )

            // Priority Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("優先度:", style = MaterialTheme.typography.labelLarge)
                TaskPriority.entries.forEach { p ->
                    FilterChip(
                        selected = priority == p,
                        onClick = { priority = p },
                        label = { Text(p.displayLabel) }
                    )
                }
            }

            // Due Date Quick Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "期限: ${dueMillis?.let { dateFmt.format(Date(it)) } ?: "未設定"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val now = System.currentTimeMillis()
                    FilterChip(selected = false, onClick = { dueMillis = now }, label = { Text("今日") })
                    FilterChip(selected = false, onClick = { dueMillis = now + 86_400_000L }, label = { Text("明日") })
                    FilterChip(selected = false, onClick = { dueMillis = now + 3 * 86_400_000L }, label = { Text("3日後") })
                    FilterChip(selected = dueMillis == null, onClick = { dueMillis = null }, label = { Text("解除") })
                }
            }

            // Saved Places quick attach
            if (snapshot.places.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "場所を紐づけ:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        snapshot.places.take(3).forEach { saved: SavedPlace ->
                            FilterChip(
                                selected = placeId == saved.id,
                                onClick = {
                                    if (placeId == saved.id) {
                                        placeId = null
                                        locationName = ""
                                        latitude = null
                                        longitude = null
                                    } else {
                                        placeId = saved.id
                                        locationName = saved.name
                                        latitude = saved.latitude
                                        longitude = saved.longitude
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        tint = colors.mapAccent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text(saved.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }

            // GWS Tasks Sync toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Googleタスクに保存・同期", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (gwsConnected) "保存時にGoogleタスクへ即時反映されます" else "GWS未連携時はクラウドのみに保存されます",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = syncToGws, onCheckedChange = { syncToGws = it })
            }

            if (isEditing) {
                LinkedItemsSection(
                    linkedItems = linkedItems,
                    onAddLinkClick = { onAddLinkClick(initialTask, EntityType.NOTE) },
                    onItemClick = { item ->
                        onDismiss()
                        onLinkedItemClick(item)
                    },
                    onUnlinkClick = onUnlinkClick
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.noteContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddLink,
                            contentDescription = null,
                            tint = colors.noteAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "タスクを保存後、任意のメモ・予定・マップ上の場所とリンクできます。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.noteAccent
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("キャンセル")
                }
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            onSave(
                                initialTask.copy(
                                    title = title.trim(),
                                    notes = notes.trim().takeIf { it.isNotEmpty() },
                                    priority = priority.wireValue,
                                    dueEpochMillis = dueMillis,
                                    locationName = locationName.trim().takeIf { it.isNotEmpty() },
                                    latitude = latitude,
                                    longitude = longitude,
                                    placeId = placeId
                                ),
                                syncToGws
                            )
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_task_button")
                ) {
                    Text("保存")
                }
            }
        }
    }
}
