package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EntityType
import com.example.viewmodel.WorkspaceSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class LinkCandidate(
    val type: EntityType,
    val id: String,
    val title: String,
    val subtitle: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkPickerSheet(
    sourceType: EntityType,
    sourceId: String,
    snapshot: WorkspaceSnapshot,
    onSelectTarget: (EntityType, String) -> Unit,
    onDismiss: () -> Unit,
    initialTab: EntityType? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val availableTabs = EntityType.entries
    var selectedType by remember {
        mutableStateOf(
            initialTab ?: availableTabs.first { it != sourceType }
        )
    }
    var searchQuery by remember { mutableStateOf("") }

    val existingLinkedKeys = remember(snapshot.links, sourceType, sourceId) {
        snapshot.links.mapNotNull { it.otherEnd(sourceType, sourceId) }
            .map { "${it.first.wireValue}:${it.second}" }
            .toSet()
    }

    val dateFmt = remember { SimpleDateFormat("M/d HH:mm", Locale.JAPAN) }

    val candidates = remember(snapshot, selectedType, searchQuery, sourceType, sourceId) {
        val raw = when (selectedType) {
            EntityType.EVENT -> snapshot.events.map {
                LinkCandidate(
                    type = EntityType.EVENT,
                    id = it.id,
                    title = it.title,
                    subtitle = buildString {
                        append(dateFmt.format(Date(it.startEpochMillis)))
                        if (!it.locationName.isNullOrBlank()) append("・${it.locationName}")
                    }
                )
            }
            EntityType.TASK -> snapshot.tasks.map {
                LinkCandidate(
                    type = EntityType.TASK,
                    id = it.id,
                    title = it.title,
                    subtitle = if (it.completed) "完了済み" else "優先度: ${it.priorityEnum.displayLabel}"
                )
            }
            EntityType.NOTE -> snapshot.notes.map {
                LinkCandidate(
                    type = EntityType.NOTE,
                    id = it.id,
                    title = it.title,
                    subtitle = it.content.lineSequence().firstOrNull()?.take(48)?.ifBlank { "メモ" } ?: "メモ"
                )
            }
            EntityType.PLACE -> snapshot.places.map {
                LinkCandidate(
                    type = EntityType.PLACE,
                    id = it.id,
                    title = it.name,
                    subtitle = it.address.ifBlank { it.categoryEnum.displayLabel }
                )
            }
        }
        val q = searchQuery.trim().lowercase()
        raw.filter { cand ->
            !(cand.type == sourceType && cand.id == sourceId) &&
                (q.isEmpty() || cand.title.lowercase().contains(q) || cand.subtitle.lowercase().contains(q))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "リンク先を選択",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "予定・タスク・メモ・マップ上の場所を相互に紐づけます",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableTabs.forEach { tab ->
                    FilterChip(
                        selected = selectedType == tab,
                        onClick = { selectedType = tab },
                        label = { Text(tab.displayLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = entityIcon(tab),
                                contentDescription = tab.displayLabel,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("link_picker_tab_${tab.wireValue}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("${selectedType.displayLabel}を検索…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "検索") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("link_picker_search_input")
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (candidates.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "リンク可能な${selectedType.displayLabel}がありません。先に作成するかGWS同期で読み込んでください。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(candidates, key = { "${it.type.wireValue}:${it.id}" }) { candidate ->
                        val alreadyLinked = "${candidate.type.wireValue}:${candidate.id}" in existingLinkedKeys
                        val accent = entityAccentColor(candidate.type)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (alreadyLinked) {
                                entityContainerColor(candidate.type).copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (alreadyLinked) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !alreadyLinked) {
                                    onSelectTarget(candidate.type, candidate.id)
                                    onDismiss()
                                }
                                .testTag("link_candidate_${candidate.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = entityIcon(candidate.type),
                                    contentDescription = candidate.type.displayLabel,
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = candidate.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = candidate.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = if (alreadyLinked) Icons.Filled.Check else Icons.Filled.Add,
                                    contentDescription = if (alreadyLinked) "リンク済み" else "リンクする",
                                    tint = if (alreadyLinked) accent else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
