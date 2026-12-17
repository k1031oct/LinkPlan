package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BoardStepDescriptor
import com.example.model.BoardStepStatus
import com.example.ui.theme.LocalLinkPlanColors

/**
 * Fixed-Board Stepper ("すごろく固定台紙"):
 * Renders every step cell in its fixed slot on a single board. Completed cells collapse
 * into 1-line summaries with a "変更" back-jump action, upcoming cells stay visible and
 * muted below, and strictly ONLY the active cell (`step.isExpanded`) opens inline.
 */
@Composable
fun FixedStepBoard(
    steps: List<BoardStepDescriptor>,
    onJumpToCompletedStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
    jumpEnabled: Boolean = true,
    activeStepContent: @Composable (stepIndex: Int) -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    val activeIdx = steps.indexOfFirst { it.status == BoardStepStatus.ACTIVE }.coerceAtLeast(0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("fixed_step_board"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (steps.size > 1) {
            Text(
                text = "現在地: マス ${activeIdx + 1} / ${steps.size}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = lpColors.noteAccent
            )
        }

        steps.forEach { step ->
            val containerColor = when (step.status) {
                BoardStepStatus.ACTIVE -> MaterialTheme.colorScheme.surfaceContainerHigh
                BoardStepStatus.COMPLETED -> lpColors.noteContainer.copy(alpha = 0.45f)
                BoardStepStatus.UPCOMING -> MaterialTheme.colorScheme.surfaceContainerLow
            }
            val badgeBg = when (step.status) {
                BoardStepStatus.ACTIVE, BoardStepStatus.COMPLETED -> lpColors.noteAccent
                BoardStepStatus.UPCOMING -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val badgeFg = when (step.status) {
                BoardStepStatus.ACTIVE, BoardStepStatus.COMPLETED -> lpColors.onNoteAccent
                BoardStepStatus.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(containerColor, RectangleShape)
                    .testTag("fixed_step_cell_${step.stepIndex}_${step.status.name}")
            ) {
                // Sharp accent strip highlights strictly the currently focused square
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .heightIn(min = if (step.isExpanded) 52.dp else 44.dp)
                        .background(
                            if (step.isExpanded) lpColors.noteAccent else containerColor,
                            RectangleShape
                        )
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = if (step.isExpanded) 12.dp else 9.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .background(badgeBg, RectangleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (step.status == BoardStepStatus.COMPLETED) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "完了",
                                    tint = badgeFg,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Text(
                                    text = "${step.stepIndex + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = badgeFg
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (step.isExpanded) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (step.status == BoardStepStatus.UPCOMING) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val summaryText = step.summary
                            if (step.status == BoardStepStatus.COMPLETED && !summaryText.isNullOrBlank()) {
                                Text(
                                    text = summaryText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (step.status == BoardStepStatus.COMPLETED && jumpEnabled) {
                            TextButton(
                                onClick = { onJumpToCompletedStep(step.stepIndex) },
                                shape = RectangleShape,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .heightIn(min = 32.dp)
                                    .testTag("fixed_step_jump_${step.stepIndex}")
                            ) {
                                Text(
                                    text = "変更",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (step.isExpanded) {
                        activeStepContent(step.stepIndex)
                    }
                }
            }
        }
    }
}
