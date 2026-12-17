package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.RecurrenceFrequency
import com.example.model.TaskRecurrenceRule
import com.example.ui.theme.LocalLinkPlanColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class RecurrenceEndMode(val label: String) {
    NEVER("終了なし"),
    UNTIL_DATE("終了日"),
    COUNT("回数")
}

@Composable
fun TaskRecurrenceSection(
    rule: TaskRecurrenceRule,
    isExistingRecurringTask: Boolean,
    onRuleChange: (TaskRecurrenceRule) -> Unit,
    onStopRecurrence: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val dateFmt = remember { SimpleDateFormat("yyyy/M/d", Locale.JAPAN) }
    val endMode = when {
        rule.endDateEpochMillis != null -> RecurrenceEndMode.UNTIL_DATE
        rule.maxOccurrences != null -> RecurrenceEndMode.COUNT
        else -> RecurrenceEndMode.NEVER
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Repeat,
                contentDescription = "繰り返し",
                tint = colors.taskAccent,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = "繰り返し設定: ${rule.summaryLabel()}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // Equal-width adjacent frequency buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RecurrenceFrequency.entries.forEach { freq ->
                val selected = rule.frequency == freq
                Surface(
                    onClick = {
                        onRuleChange(
                            rule.copy(
                                frequency = freq,
                                stopped = false
                            )
                        )
                    },
                    shape = RectangleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("recurrence_freq_${freq.wireValue}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = freq.displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        if (rule.frequency != RecurrenceFrequency.NONE) {
            // Interval row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val unit = when (rule.frequency) {
                    RecurrenceFrequency.DAILY -> "日"
                    RecurrenceFrequency.WEEKLY -> "週"
                    RecurrenceFrequency.MONTHLY -> "か月"
                    RecurrenceFrequency.YEARLY -> "年"
                    RecurrenceFrequency.NONE -> ""
                }
                Text(
                    text = "間隔: ${rule.interval.coerceAtLeast(1)}${unit}ごと",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            val next = (rule.interval - 1).coerceAtLeast(1)
                            onRuleChange(rule.copy(interval = next))
                        },
                        modifier = Modifier.testTag("recurrence_interval_minus")
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = "間隔を減らす")
                    }
                    Text(
                        text = rule.interval.coerceAtLeast(1).toString(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = {
                            val next = (rule.interval + 1).coerceAtMost(99)
                            onRuleChange(rule.copy(interval = next))
                        },
                        modifier = Modifier.testTag("recurrence_interval_plus")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "間隔を増やす")
                    }
                }
            }

            // Weekly day-of-week selector (borderless sharp tiles)
            if (rule.frequency == RecurrenceFrequency.WEEKLY) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "曜日（未指定時は期日の曜日）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        (1..7).forEach { dow ->
                            val selected = dow in rule.daysOfWeek
                            val label = TaskRecurrenceRule.dayOfWeekShortLabel(dow).orEmpty()
                            Surface(
                                onClick = {
                                    val nextDays = if (selected) {
                                        rule.daysOfWeek - dow
                                    } else {
                                        (rule.daysOfWeek + dow).distinct().sorted()
                                    }
                                    onRuleChange(rule.copy(daysOfWeek = nextDays))
                                },
                                shape = RectangleShape,
                                color = if (selected) colors.taskAccent else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(38.dp)
                                    .testTag("recurrence_dow_$dow")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) colors.onTaskAccent else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // End condition
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "終了条件",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RecurrenceEndMode.entries.forEach { mode ->
                        val selected = endMode == mode
                        Surface(
                            onClick = {
                                when (mode) {
                                    RecurrenceEndMode.NEVER -> onRuleChange(
                                        rule.copy(endDateEpochMillis = null, maxOccurrences = null)
                                    )
                                    RecurrenceEndMode.UNTIL_DATE -> onRuleChange(
                                        rule.copy(
                                            endDateEpochMillis = rule.endDateEpochMillis
                                                ?: (System.currentTimeMillis() + 30L * 86_400_000L),
                                            maxOccurrences = null
                                        )
                                    )
                                    RecurrenceEndMode.COUNT -> onRuleChange(
                                        rule.copy(
                                            endDateEpochMillis = null,
                                            maxOccurrences = rule.maxOccurrences ?: 5
                                        )
                                    )
                                }
                            },
                            shape = RectangleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.weight(1f).height(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                when (endMode) {
                    RecurrenceEndMode.UNTIL_DATE -> {
                        val currentEnd = rule.endDateEpochMillis ?: System.currentTimeMillis()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "終了日: ${dateFmt.format(Date(currentEnd))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(
                                    onClick = {
                                        onRuleChange(rule.copy(endDateEpochMillis = currentEnd + 7L * 86_400_000L))
                                    },
                                    shape = RectangleShape,
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Text(
                                        text = "+1週",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                                Surface(
                                    onClick = {
                                        onRuleChange(rule.copy(endDateEpochMillis = currentEnd + 30L * 86_400_000L))
                                    },
                                    shape = RectangleShape,
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Text(
                                        text = "+1か月",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                    RecurrenceEndMode.COUNT -> {
                        val maxCount = (rule.maxOccurrences ?: 5).coerceAtLeast(1)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("合計回数: ${maxCount}回まで", style = MaterialTheme.typography.bodySmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        onRuleChange(rule.copy(maxOccurrences = (maxCount - 1).coerceAtLeast(1)))
                                    }
                                ) {
                                    Icon(Icons.Filled.Remove, contentDescription = "回数を減らす")
                                }
                                Text("$maxCount", fontWeight = FontWeight.Bold)
                                IconButton(
                                    onClick = {
                                        onRuleChange(rule.copy(maxOccurrences = (maxCount + 1).coerceAtMost(999)))
                                    }
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "回数を増やす")
                                }
                            }
                        }
                    }
                    RecurrenceEndMode.NEVER -> Unit
                }
            }

            Text(
                text = "※GoogleタスクAPIは繰り返し規則を持たないため、規則はLinkPlanに保持し、完了時に次回を通常タスクとして生成・同期します。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isExistingRecurringTask && !rule.stopped && onStopRecurrence != null) {
                Surface(
                    onClick = onStopRecurrence,
                    shape = RectangleShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .testTag("stop_task_recurrence_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Filled.StopCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "今後の繰り返しを停止（このタスクは残す）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
