package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.GwsSyncState
import com.example.model.LinkedItemSummary
import com.example.ui.theme.LocalLinkPlanColors
import kotlin.math.abs

@Composable
fun flatTextFieldColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
): TextFieldColors = TextFieldDefaults.colors(
    focusedContainerColor = containerColor,
    unfocusedContainerColor = containerColor,
    disabledContainerColor = containerColor.copy(alpha = 0.4f),
    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
    unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
    errorIndicatorColor = MaterialTheme.colorScheme.error,
    cursorColor = MaterialTheme.colorScheme.primary
)

@Composable
fun entityAccentColor(type: EntityType): Color {
    val c = LocalLinkPlanColors.current
    return when (type) {
        EntityType.EVENT -> c.calendarAccent
        EntityType.TASK -> c.taskAccent
        EntityType.NOTE -> c.noteAccent
        EntityType.PLACE -> c.mapAccent
    }
}

@Composable
fun entityOnAccentColor(type: EntityType): Color {
    val c = LocalLinkPlanColors.current
    return when (type) {
        EntityType.EVENT -> c.onCalendarAccent
        EntityType.TASK -> c.onTaskAccent
        EntityType.NOTE -> c.onNoteAccent
        EntityType.PLACE -> c.onMapAccent
    }
}

@Composable
fun entityContainerColor(type: EntityType): Color {
    val c = LocalLinkPlanColors.current
    return when (type) {
        EntityType.EVENT -> c.calendarContainer
        EntityType.TASK -> c.taskContainer
        EntityType.NOTE -> c.noteContainer
        EntityType.PLACE -> c.mapContainer
    }
}

fun entityIcon(type: EntityType): ImageVector = when (type) {
    EntityType.EVENT -> Icons.Filled.CalendarMonth
    EntityType.TASK -> Icons.Filled.CheckCircle
    EntityType.NOTE -> Icons.Filled.Description
    EntityType.PLACE -> Icons.Filled.LocationOn
}

@Composable
fun SyncSourcePill(
    syncedWithGws: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val bg = if (syncedWithGws) colors.gwsSyncedContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (syncedWithGws) colors.gwsSynced else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .background(bg, RectangleShape)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1
        )
    }
}

/**
 * Minimal top-bar status indicator shown ONLY during active sync, re-auth needed, or sync errors.
 * Normal connected/idle states stay hidden in the main bar and live cleanly inside Settings.
 */
@Composable
fun MinimalGwsStatusAction(
    syncState: GwsSyncState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showIndicator = syncState.syncing || syncState.needsReauth || !syncState.errorMessage.isNullOrBlank()
    if (!showIndicator) return

    val colors = LocalLinkPlanColors.current
    val fg = when {
        syncState.needsReauth || !syncState.errorMessage.isNullOrBlank() -> MaterialTheme.colorScheme.error
        else -> colors.gwsSynced
    }
    val bg = when {
        syncState.needsReauth || !syncState.errorMessage.isNullOrBlank() -> MaterialTheme.colorScheme.errorContainer
        else -> colors.gwsSyncedContainer
    }
    val label = when {
        syncState.syncing -> "同期中…"
        syncState.needsReauth -> "再連携"
        else -> "同期エラー"
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .background(bg, RectangleShape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("gws_sync_status_chip"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkedItemsChipStrip(
    linkedItems: List<LinkedItemSummary>,
    onItemClick: (LinkedItemSummary) -> Unit,
    modifier: Modifier = Modifier,
    maxVisible: Int = 4
) {
    if (linkedItems.isEmpty()) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        linkedItems.take(maxVisible).forEach { item ->
            val accent = entityAccentColor(item.entityType)
            val container = entityContainerColor(item.entityType)
            Row(
                modifier = Modifier
                    .background(container, RectangleShape)
                    .clickable { onItemClick(item) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("linked_chip_${item.entityType.wireValue}_${item.entityId}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 3.dp, height = 10.dp)
                        .background(accent)
                )
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (linkedItems.size > maxVisible) {
            Box(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceVariant, RectangleShape)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "+${linkedItems.size - maxVisible}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun LinkedItemsSection(
    linkedItems: List<LinkedItemSummary>,
    onAddLinkClick: () -> Unit,
    onItemClick: (LinkedItemSummary) -> Unit,
    onUnlinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    onAttachNotesClick: (() -> Unit)? = null
) {
    val colors = LocalLinkPlanColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "添付メモ・リンク (${linkedItems.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onAttachNotesClick != null) {
                    Surface(
                        onClick = onAttachNotesClick,
                        shape = RectangleShape,
                        color = colors.noteContainer,
                        modifier = Modifier.testTag("attach_notes_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = "メモ添付",
                                tint = colors.noteAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "メモ添付",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.noteAccent
                            )
                        }
                    }
                }
                Surface(
                    onClick = onAddLinkClick,
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.testTag("add_link_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddLink,
                            contentDescription = "リンクを追加",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "リンク",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (linkedItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RectangleShape)
                    .padding(12.dp)
            ) {
                Text(
                    text = "作成済みメモを複数添付したり、予定・タスク・場所と紐づけて表示できます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                linkedItems.forEach { item ->
                    val accent = if (item.isBroken) MaterialTheme.colorScheme.error else entityAccentColor(item.entityType)
                    val container = if (item.isBroken) MaterialTheme.colorScheme.errorContainer else entityContainerColor(item.entityType)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(container.copy(alpha = 0.65f), RectangleShape)
                            .clickable(enabled = !item.isBroken) { onItemClick(item) }
                            .padding(start = 0.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)
                            .testTag(if (item.isBroken) "broken_linked_row_${item.entityId}" else "linked_row_${item.entityId}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(36.dp)
                                .background(accent)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        if (item.isBroken) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "壊れた添付",
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (item.isBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!item.subtitle.isNullOrBlank()) {
                                Text(
                                    text = if (item.isBroken) item.subtitle else "${item.entityType.displayLabel}・${item.subtitle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(
                            onClick = { onUnlinkClick(item.linkId) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("unlink_button_${item.entityId}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "添付・リンク解除",
                                tint = if (item.isBroken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    accentColor: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
            .padding(horizontal = 20.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(3.dp)
                .background(accentColor)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

fun Modifier.horizontalSwipeAction(
    key1: Any?,
    key2: Any? = Unit,
    thresholdPx: Float,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit
): Modifier = this.pointerInput(key1, key2, thresholdPx) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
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

            if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f) {
                break
            }

            if (abs(totalDx) >= thresholdPx && abs(totalDx) > abs(totalDy) * 1.45f) {
                change.consume()
                if (totalDx < 0f) {
                    onSwipeLeft()
                } else {
                    onSwipeRight()
                }
                break
            }
        }
    }
}

