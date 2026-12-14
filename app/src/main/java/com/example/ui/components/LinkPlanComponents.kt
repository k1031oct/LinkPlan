package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.model.GwsSyncState
import com.example.model.LinkedItemSummary
import com.example.ui.theme.LocalLinkPlanColors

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

    Surface(
        shape = RoundedCornerShape(50),
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (syncedWithGws) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1
            )
        }
    }
}

@Composable
fun GwsStatusChip(
    syncState: GwsSyncState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val bg = if (syncState.connected) colors.gwsSyncedContainer else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (syncState.connected) colors.gwsSynced else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.25f)),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("gws_sync_status_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (syncState.syncing) Icons.Filled.Sync else if (syncState.connected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                contentDescription = "Google Workspace同期ステータス",
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = when {
                    syncState.syncing -> "GWS同期中…"
                    syncState.connected -> "GWS連携済"
                    else -> "GWS連携"
                },
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1
            )
        }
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
            Surface(
                onClick = { onItemClick(item) },
                shape = RoundedCornerShape(10.dp),
                color = container,
                border = BorderStroke(0.5.dp, accent.copy(alpha = 0.3f)),
                modifier = Modifier.testTag("linked_chip_${item.entityType.wireValue}_${item.entityId}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = entityIcon(item.entityType),
                        contentDescription = item.entityType.displayLabel,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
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
        }
        if (linkedItems.size > maxVisible) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = "+${linkedItems.size - maxVisible}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "リンクされたアイテム (${linkedItems.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold
            )
            AssistChip(
                onClick = onAddLinkClick,
                label = { Text("リンクを追加") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.AddLink,
                        contentDescription = "リンクを追加",
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    labelColor = MaterialTheme.colorScheme.primary,
                    leadingIconContentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.testTag("add_link_button")
            )
        }

        if (linkedItems.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "予定・タスク・メモ・マップ上の場所をシームレスに紐づけて表示できます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                linkedItems.forEach { item ->
                    val accent = entityAccentColor(item.entityType)
                    val container = entityContainerColor(item.entityType)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = container.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onItemClick(item) }
                            .testTag("linked_row_${item.entityId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = entityIcon(item.entityType),
                                    contentDescription = item.entityType.displayLabel,
                                    tint = accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!item.subtitle.isNullOrBlank()) {
                                    Text(
                                        text = "${item.entityType.displayLabel}・${item.subtitle}",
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
                                    contentDescription = "リンク解除",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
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
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
