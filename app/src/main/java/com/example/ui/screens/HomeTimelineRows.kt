package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.HomeNoteDisplayModel
import com.example.model.HomeTaskDisplayModel
import com.example.model.HomeTimedEventHighlight
import com.example.model.HomeTimelineDayGroup
import com.example.model.HomeTimelineRowModel
import com.example.model.LinkedItemSummary
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.ScheduleEvent
import com.example.model.TaskItem
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLinkPlanColors
import com.example.ui.theme.resolveHomeEventRowPalette

@Composable
internal fun HomeTimelineDayHeader(
    day: HomeTimelineDayGroup,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                if (day.isToday) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f),
                RectangleShape
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(14.dp)
                .background(if (day.isToday) colors.calendarAccent else MaterialTheme.colorScheme.outline)
        )
        Text(
            text = day.dayHeaderLabel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (day.isToday) colors.calendarAccent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (!day.holidayLabel.isNullOrBlank()) {
            Text(
                text = day.holidayLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.mapAccent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!day.isAnchorDay && !day.workingLocationLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = day.workingLocationLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun HomeTimelineEventRow(
    row: HomeTimelineRowModel.EventRow,
    onEventClick: (ScheduleEvent) -> Unit,
    onAttachmentClick: (LinkedItemSummary) -> Unit
) {
    val colors = LocalLinkPlanColors.current
    val isDark = LocalIsDarkTheme.current
    val palette = resolveHomeEventRowPalette(
        highlight = row.timedHighlight,
        isAllDay = row.isAllDay,
        calendarColorHex = row.calendarColorHex,
        isDark = isDark,
        colorScheme = MaterialTheme.colorScheme,
        semanticColors = colors
    )
    val isHighlighted = row.timedHighlight != HomeTimedEventHighlight.NONE

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(palette.containerColor, RectangleShape)
            .clickable { onEventClick(row.event) }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("hub_event_card_${row.event.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(palette.indicatorBarWidthDp.dp)
                .height(if (isHighlighted) 24.dp else 22.dp)
                .background(palette.indicatorBarColor)
        )
        Text(
            text = row.timeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.SemiBold,
            color = palette.timeTextColor,
            maxLines = 1,
            modifier = Modifier.width(68.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                palette.statusBadgeLabel?.let { badgeLabel ->
                    Box(
                        modifier = Modifier
                            .background(palette.statusBadgeContainerColor, RectangleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.statusBadgeContentColor,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.SemiBold,
                    color = palette.titleTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            InlineAttachmentCaption(
                text = row.inlineAttachmentText,
                target = row.primaryLinkedTarget,
                contentColor = palette.attachmentTextColor,
                onAttachmentClick = onAttachmentClick
            )
        }
    }
}

@Composable
internal fun HomeTimelineTaskRow(
    row: HomeTimelineRowModel.TaskRow,
    onToggleTask: (TaskItem) -> Unit,
    onTaskClick: (TaskItem) -> Unit,
    onAttachmentClick: (LinkedItemSummary) -> Unit
) {
    val colors = LocalLinkPlanColors.current
    val task = row.task
    val accent = colors.taskAccent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .clickable { onTaskClick(task) }
            .padding(end = 10.dp)
            .testTag("hub_task_card_${task.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { onToggleTask(task) }) {
            Icon(
                imageVector = if (task.completed) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = "完了切替",
                tint = if (task.completed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = row.timeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            modifier = Modifier.width(44.dp)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = row.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                row.priorityLabel?.let { prio ->
                    Text(
                        text = prio,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1
                    )
                }
                row.subtaskProgressLabel?.let { prog ->
                    Text(
                        text = prog,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (row.isRecurring) {
                    Icon(
                        imageVector = Icons.Filled.Repeat,
                        contentDescription = "繰り返し",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            InlineAttachmentCaption(
                text = row.inlineAttachmentText,
                target = row.primaryLinkedTarget,
                onAttachmentClick = onAttachmentClick
            )
        }
    }
}

@Composable
private fun InlineAttachmentCaption(
    text: String?,
    target: LinkedItemSummary?,
    onAttachmentClick: (LinkedItemSummary) -> Unit,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    if (text.isNullOrBlank()) return
    val baseModifier = if (target != null) {
        Modifier
            .clickable { onAttachmentClick(target) }
    } else {
        Modifier
    }
    Row(
        modifier = baseModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.AttachFile,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun HomeOverflowTaskRow(
    item: HomeTaskDisplayModel,
    accent: Color,
    onToggle: () -> Unit,
    onClick: () -> Unit
) {
    val task = item.task
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .clickable(onClick = onClick)
            .padding(end = 10.dp)
            .testTag("hub_overflow_task_${task.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggle) {
            Icon(
                imageVector = if (task.completed) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                contentDescription = "完了切替",
                tint = if (task.completed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = task.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        item.dueLabel?.let { due ->
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = due,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (item.isOverdue) MaterialTheme.colorScheme.error else accent,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun HomeOverflowNoteRow(
    item: HomeNoteDisplayModel,
    onClick: (NoteItem) -> Unit
) {
    val colors = LocalLinkPlanColors.current
    val note = item.note
    val formatIcon = when {
        note.pinned -> Icons.Filled.PushPin
        note.noteFormat == NoteFormat.PDF -> Icons.Filled.PictureAsPdf
        note.noteFormat == NoteFormat.IMAGE -> Icons.Filled.Image
        else -> Icons.Filled.Description
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .clickable { onClick(note) }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("hub_note_card_${note.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = formatIcon,
            contentDescription = item.formatLabel,
            tint = colors.noteAccent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = note.title.ifBlank { "無題のメモ" },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.9f, fill = false)
        )
        if (item.previewText.isNotBlank()) {
            Text(
                text = item.previewText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        if (item.dateLabel.isNotEmpty()) {
            Text(
                text = item.dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun HomeOverflowBucketHeader(
    title: String,
    count: Int,
    accent: Color,
    navLabel: String?,
    onNavClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(12.dp)
                    .background(accent)
            )
            Text(
                text = "$title ($count)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        if (navLabel != null && onNavClick != null) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onNavClick)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Text(
                    text = navLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
        }
    }
}
