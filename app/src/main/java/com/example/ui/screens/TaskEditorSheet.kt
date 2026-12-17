package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.model.CalendarDomainLogic
import com.example.model.EntityType
import com.example.model.LinkedItemSummary
import com.example.model.RecurrenceFrequency
import com.example.model.SavedPlace
import com.example.model.TaskDomainLogic
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.TaskRecurrenceRule
import com.example.ui.components.LinkedItemsSection
import com.example.ui.components.TaskRecurrenceSection
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskEditorSheet(
    initialTask: TaskItem,
    snapshot: WorkspaceSnapshot,
    gwsConnected: Boolean,
    onSave: (TaskItem, Boolean) -> Unit,
    onDelete: ((TaskItem, Boolean) -> Unit)?,
    onToggleTask: (TaskItem) -> Unit,
    onAddSubtask: (TaskItem, String) -> Unit,
    onDetachSubtask: (TaskItem) -> Unit,
    onOpenSubtask: (TaskItem) -> Unit,
    onStopRecurrence: (TaskItem) -> Unit,
    onAddLinkClick: (TaskItem, EntityType?) -> Unit,
    onAttachNotesClick: (TaskItem) -> Unit,
    onLinkedItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isEditing = initialTask.id.isNotBlank()
    val liveTask = remember(snapshot.tasks, initialTask) {
        if (isEditing) snapshot.tasks.firstOrNull { it.id == initialTask.id } ?: initialTask else initialTask
    }

    var title by remember(initialTask.id) { mutableStateOf(initialTask.title) }
    var notes by remember(initialTask.id) { mutableStateOf(initialTask.notes.orEmpty()) }
    var priority by remember(initialTask.id) { mutableStateOf(initialTask.priorityEnum) }
    var dueMillis by remember(initialTask.id) { mutableStateOf(initialTask.dueEpochMillis) }
    var locationName by remember(initialTask.id) { mutableStateOf(initialTask.locationName.orEmpty()) }
    var latitude by remember(initialTask.id) { mutableStateOf(initialTask.latitude) }
    var longitude by remember(initialTask.id) { mutableStateOf(initialTask.longitude) }
    var placeId by remember(initialTask.id) { mutableStateOf(initialTask.placeId) }
    var parentTaskId by remember(initialTask.id) { mutableStateOf(initialTask.parentTaskId) }
    var recurrenceRule by remember(initialTask.id) {
        mutableStateOf(initialTask.recurrenceRule ?: TaskRecurrenceRule())
    }
    var newSubtaskTitle by remember(initialTask.id) { mutableStateOf("") }
    var showRecurringDeleteDialog by remember { mutableStateOf(false) }
    var syncToGws by remember(initialTask.id, gwsConnected) {
        mutableStateOf(gwsConnected || initialTask.isSyncedWithGws)
    }

    val dateFmt = remember { SimpleDateFormat("yyyy/M/d (E)", Locale.JAPAN) }
    val linkedItems = remember(snapshot, liveTask.id) {
        if (isEditing) snapshot.linkedItemsFor(EntityType.TASK, liveTask.id) else emptyList()
    }
    val subtasks = remember(snapshot.tasks, liveTask.id) {
        if (isEditing) snapshot.subtasksOf(liveTask.id) else emptyList()
    }
    val validParentCandidates = remember(snapshot.tasks, liveTask.id, subtasks.size) {
        if (subtasks.isNotEmpty()) {
            emptyList()
        } else {
            snapshot.tasks.filter { candidate ->
                candidate.id != liveTask.id &&
                    !candidate.isSubtask &&
                    !TaskDomainLogic.wouldCreateCycle(liveTask.id, candidate.id, snapshot.tasks)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            isEditing && !parentTaskId.isNullOrBlank() -> "子タスクを編集"
                            isEditing -> "タスクを編集"
                            else -> "新しいタスク"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!parentTaskId.isNullOrBlank()) {
                        val parentTitle = snapshot.tasks.firstOrNull { it.id == parentTaskId }?.title
                        if (!parentTitle.isNullOrBlank()) {
                            Text(
                                text = "親タスク: $parentTitle",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.taskAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (isEditing && onDelete != null) {
                    IconButton(
                        onClick = {
                            if (liveTask.isRecurringActive) {
                                showRecurringDeleteDialog = true
                            } else {
                                onDelete(liveTask, false)
                                onDismiss()
                            }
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

            TextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("タスク名") },
                singleLine = true,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("task_title_input")
            )

            TextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("詳細メモ（Googleタスクにも保存）") },
                minLines = 3,
                maxLines = 5,
                shape = RectangleShape,
                colors = flatTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("task_notes_input")
            )

            // Priority Selector — equal-width sharp buttons
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("優先度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TaskPriority.entries.forEach { p ->
                        val selected = priority == p
                        Surface(
                            onClick = { priority = p },
                            shape = RectangleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = p.displayLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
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
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val todayStart = CalendarDomainLogic.startOfDayMillis(System.currentTimeMillis())
                    listOf(
                        "今日" to { dueMillis = todayStart },
                        "明日" to { dueMillis = todayStart + 86_400_000L },
                        "3日後" to { dueMillis = todayStart + 3 * 86_400_000L },
                        "1週後" to { dueMillis = todayStart + 7 * 86_400_000L },
                        "解除" to { dueMillis = null }
                    ).forEach { (label, action) ->
                        Surface(
                            onClick = action,
                            shape = RectangleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.weight(1f).height(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Parent task selector (when this task has no children of its own)
            if (validParentCandidates.isNotEmpty() || !parentTaskId.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "親タスク（階層設定）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (isEditing && !parentTaskId.isNullOrBlank()) {
                            TextButton(
                                onClick = {
                                    parentTaskId = null
                                    onDetachSubtask(liveTask)
                                },
                                modifier = Modifier.testTag("detach_from_parent_button")
                            ) {
                                Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("親から切り離す")
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FlatChoiceTile(
                            label = "親なし",
                            selected = parentTaskId == null,
                            onClick = { parentTaskId = null },
                            modifier = Modifier.testTag("parent_select_none")
                        )
                        validParentCandidates.take(6).forEach { candidate ->
                            FlatChoiceTile(
                                label = candidate.title,
                                selected = parentTaskId == candidate.id,
                                onClick = { parentTaskId = candidate.id },
                                modifier = Modifier.testTag("parent_select_${candidate.id}")
                            )
                        }
                    }
                }
            }

            // Subtasks management section (for saved top-level tasks)
            if (isEditing && parentTaskId == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val doneCount = subtasks.count { it.completed }
                    Text(
                        text = "子タスク ($doneCount/${subtasks.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    subtasks.forEach { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface, RectangleShape)
                                .clickable { onOpenSubtask(sub) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onToggleTask(sub) },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    imageVector = if (sub.completed) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                                    contentDescription = if (sub.completed) "未完了に戻す" else "完了にする",
                                    tint = if (sub.completed) colors.taskAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Text(
                                text = sub.title,
                                style = MaterialTheme.typography.bodyMedium,
                                textDecoration = if (sub.completed) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (sub.completed) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onDetachSubtask(sub) },
                                modifier = Modifier
                                    .size(44.dp)
                                    .testTag("editor_detach_subtask_${sub.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LinkOff,
                                    contentDescription = "親から切り離す",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextField(
                            value = newSubtaskTitle,
                            onValueChange = { newSubtaskTitle = it },
                            placeholder = { Text("新しい子タスクを追加…") },
                            singleLine = true,
                            shape = RectangleShape,
                            colors = flatTextFieldColors(MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("editor_new_subtask_input")
                        )
                        Button(
                            onClick = {
                                val trimmed = newSubtaskTitle.trim()
                                if (trimmed.isNotEmpty()) {
                                    onAddSubtask(liveTask, trimmed)
                                    newSubtaskTitle = ""
                                }
                            },
                            enabled = newSubtaskTitle.isNotBlank(),
                            shape = RectangleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("editor_add_subtask_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("追加")
                        }
                    }
                }
            }

            // Recurrence section (top-level tasks only; subtasks recur with parent)
            if (parentTaskId == null) {
                TaskRecurrenceSection(
                    rule = recurrenceRule,
                    isExistingRecurringTask = isEditing && liveTask.isRecurringActive,
                    onRuleChange = { recurrenceRule = it },
                    onStopRecurrence = if (isEditing && liveTask.isRecurringActive) {
                        {
                            recurrenceRule = recurrenceRule.copy(stopped = true)
                            onStopRecurrence(liveTask)
                        }
                    } else {
                        null
                    }
                )
            } else {
                Text(
                    text = "※子タスクは親タスクの繰り返しに連動して次回へ未完了状態で引き継がれます。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Saved Places quick attach
            if (snapshot.places.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "場所を紐づけ",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        snapshot.places.take(4).forEach { saved: SavedPlace ->
                            val selected = placeId == saved.id
                            Surface(
                                onClick = {
                                    if (selected) {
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
                                shape = RectangleShape,
                                color = if (selected) colors.mapAccent else MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        tint = if (selected) colors.onMapAccent else colors.mapAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = saved.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) colors.onMapAccent else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // GWS Tasks Sync toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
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
                    onAddLinkClick = { onAddLinkClick(liveTask, EntityType.NOTE) },
                    onAttachNotesClick = { onAttachNotesClick(liveTask) },
                    onItemClick = { item ->
                        if (!item.isBroken) onDismiss()
                        onLinkedItemClick(item)
                    },
                    onUnlinkClick = onUnlinkClick
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.noteContainer.copy(alpha = 0.55f), RectangleShape)
                        .padding(12.dp),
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
                        text = "タスクを保存後、作成済みメモの複数添付・子タスク追加・予定や場所とのリンクができます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.noteAccent
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "キャンセル",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val effectiveRule = recurrenceRule.takeIf {
                                parentTaskId == null && it.frequency != RecurrenceFrequency.NONE
                            }
                            onSave(
                                liveTask.copy(
                                    title = title.trim(),
                                    notes = notes.trim().takeIf { it.isNotEmpty() },
                                    priority = priority.wireValue,
                                    dueEpochMillis = dueMillis,
                                    locationName = locationName.trim().takeIf { it.isNotEmpty() },
                                    latitude = latitude,
                                    longitude = longitude,
                                    placeId = placeId,
                                    parentTaskId = parentTaskId,
                                    recurrenceRule = effectiveRule
                                ),
                                syncToGws
                            )
                            onDismiss()
                        }
                    },
                    enabled = title.isNotBlank(),
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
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

    if (showRecurringDeleteDialog && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showRecurringDeleteDialog = false },
            shape = RectangleShape,
            title = { Text("繰り返しタスクの削除") },
            text = {
                Text("今回分のタスクだけを削除するか、今後の繰り返しシリーズも停止して削除するか選択してください。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRecurringDeleteDialog = false
                        onDelete(liveTask, true)
                        onDismiss()
                    },
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.testTag("delete_recurring_stop_series_btn")
                ) {
                    Text("繰り返し停止して削除")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            showRecurringDeleteDialog = false
                            onDelete(liveTask, false)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("delete_recurring_this_only_btn")
                    ) {
                        Text("今回だけ削除")
                    }
                    TextButton(onClick = { showRecurringDeleteDialog = false }) {
                        Text("キャンセル")
                    }
                }
            }
        )
    }
}

@Composable
private fun FlatChoiceTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RectangleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}
