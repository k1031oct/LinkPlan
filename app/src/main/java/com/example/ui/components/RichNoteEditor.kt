package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.DocBlockType
import com.example.model.DocSpanType
import com.example.model.FormatAction
import com.example.model.NoteFormat
import com.example.model.NoteFormattingLogic
import com.example.model.PreviewBlock
import com.example.model.PreviewInline
import com.example.model.RichDocState
import com.example.ui.theme.LocalLinkPlanColors

@Composable
fun NoteFormatBadge(
    format: NoteFormat,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val (bg, fg) = when (format) {
        NoteFormat.DOCUMENT -> colors.calendarContainer to colors.calendarAccent
        NoteFormat.MARKDOWN -> colors.noteContainer to colors.noteAccent
        NoteFormat.PDF -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        NoteFormat.IMAGE -> colors.taskContainer to colors.taskAccent
        NoteFormat.FILE, NoteFormat.LEGACY_TEXT -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (format) {
        NoteFormat.MARKDOWN -> Icons.Filled.Code
        NoteFormat.PDF -> Icons.Filled.PictureAsPdf
        NoteFormat.IMAGE -> Icons.Filled.Image
        NoteFormat.DOCUMENT, NoteFormat.FILE, NoteFormat.LEGACY_TEXT -> Icons.Filled.Description
    }
    Surface(
        shape = RectangleShape,
        color = bg,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = format.displayLabel,
                tint = fg,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = format.displayLabel,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/**
 * Equal-sized adjacent format selector shown when creating a new note (`ドキュメント` vs `Markdown`).
 */
@Composable
fun NoteFormatSelectorBar(
    selectedFormat: NoteFormat,
    onSelectFormat: (NoteFormat) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    val choices = listOf(NoteFormat.DOCUMENT, NoteFormat.MARKDOWN)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        choices.forEach { fmt ->
            val selected = selectedFormat == fmt
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .background(if (selected) colors.noteAccent else Color.Transparent)
                    .clickable { onSelectFormat(fmt) }
                    .testTag("note_format_choice_${fmt.name}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (fmt == NoteFormat.DOCUMENT) "ドキュメント" else "Markdown (.md)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) colors.onNoteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Shared formatting toolbar for both Document and Markdown editors:
 * Heading, Bold, Italic, Bullet, Numbered, Checklist, Quote, Link, Code.
 */
@Composable
fun NoteFormattingToolbar(
    activeInlineStyles: Set<DocSpanType> = emptySet(),
    activeBlockType: DocBlockType? = null,
    onAction: (FormatAction) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalLinkPlanColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FormatAction.entries.forEach { action ->
            val isActive = when (action) {
                FormatAction.BOLD -> DocSpanType.BOLD in activeInlineStyles
                FormatAction.ITALIC -> DocSpanType.ITALIC in activeInlineStyles
                FormatAction.CODE -> DocSpanType.CODE in activeInlineStyles || activeBlockType == DocBlockType.CODE_BLOCK
                FormatAction.HEADING -> activeBlockType == DocBlockType.HEADING
                FormatAction.BULLET_LIST -> activeBlockType == DocBlockType.BULLET
                FormatAction.NUMBERED_LIST -> activeBlockType == DocBlockType.NUMBERED
                FormatAction.CHECKLIST -> activeBlockType == DocBlockType.CHECKLIST_UNCHECKED || activeBlockType == DocBlockType.CHECKLIST_CHECKED
                FormatAction.QUOTE -> activeBlockType == DocBlockType.QUOTE
                FormatAction.LINK -> false
            }
            Box(
                modifier = Modifier
                    .height(40.dp)
                    .background(if (isActive) colors.noteAccent else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onAction(action) }
                    .padding(horizontal = 12.dp)
                    .testTag("format_btn_${action.name}"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = action.shortLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = when (action) {
                        FormatAction.BOLD, FormatAction.HEADING -> FontWeight.ExtraBold
                        else -> FontWeight.SemiBold
                    },
                    fontStyle = if (action == FormatAction.ITALIC) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = if (action == FormatAction.CODE) FontFamily.Monospace else FontFamily.Default,
                    color = if (isActive) colors.onNoteAccent else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun InsertLinkDialog(
    initialLabel: String,
    onConfirm: (label: String, url: String) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var url by remember { mutableStateOf("https://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("リンクを挿入", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("表示テキスト") },
                    singleLine = true,
                    shape = RectangleShape,
                    colors = flatTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    singleLine = true,
                    shape = RectangleShape,
                    colors = flatTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeUrl = url.trim().ifEmpty { "https://example.com" }
                    onConfirm(label.trim().ifEmpty { safeUrl }, safeUrl)
                },
                shape = RectangleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp)
            ) {
                Text("挿入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RectangleShape) { Text("キャンセル") }
        }
    )
}

/**
 * WYSIWYG rich document input backed by [RichDocState] + [VisualTransformation] so cursor
 * movement, selection, and Japanese IME work smoothly while displaying real formatting.
 */
@Composable
fun RichDocumentEditorBox(
    value: TextFieldValue,
    docState: RichDocState,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val quoteColor = MaterialTheme.colorScheme.onSurfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface

    val visualTransformation = remember(docState, primaryColor, codeBg, quoteColor) {
        VisualTransformation { text ->
            val raw = text.text
            val annotated = buildAnnotatedString {
                append(raw)
                // Apply line-level block styles
                var lineOffset = 0
                raw.split("\n").forEachIndexed { lineIdx, line ->
                    val lineStart = lineOffset
                    val lineEnd = lineOffset + line.length
                    lineOffset = lineEnd + 1
                    if (lineEnd > lineStart) {
                        when (docState.lineBlocks[lineIdx]) {
                            DocBlockType.HEADING -> addStyle(
                                SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                                lineStart,
                                lineEnd
                            )
                            DocBlockType.QUOTE -> addStyle(
                                SpanStyle(fontStyle = FontStyle.Italic, color = quoteColor),
                                lineStart,
                                lineEnd
                            )
                            DocBlockType.CODE_BLOCK -> addStyle(
                                SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg),
                                lineStart,
                                lineEnd
                            )
                            DocBlockType.CHECKLIST_CHECKED -> addStyle(
                                SpanStyle(textDecoration = TextDecoration.LineThrough, color = quoteColor),
                                lineStart,
                                lineEnd
                            )
                            else -> Unit
                        }
                    }
                }
                // Apply inline spans
                docState.spans.forEach { sp ->
                    val s = sp.start.coerceIn(0, raw.length)
                    val e = sp.end.coerceIn(s, raw.length)
                    if (e > s) {
                        val style = when (sp.type) {
                            DocSpanType.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                            DocSpanType.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                            DocSpanType.CODE -> SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg
                            )
                            DocSpanType.LINK -> SpanStyle(
                                color = primaryColor,
                                textDecoration = TextDecoration.Underline
                            )
                        }
                        addStyle(style, s, e)
                    }
                }
            }
            TransformedText(annotated, OffsetMapping.Identity)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 180.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp)
    ) {
        if (value.text.isEmpty()) {
            Text(
                text = "書式付きドキュメントを入力…（上のツールバーから見出し・太字・リスト等を適用できます）",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(
                color = onSurface,
                fontSize = 15.sp,
                lineHeight = 23.sp
            ),
            cursorBrush = SolidColor(primaryColor),
            visualTransformation = visualTransformation,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 152.dp)
                .testTag("note_document_rich_input")
        )
    }
}

/**
 * Formatted display view for Document notes (also allows toggling checklist lines directly).
 */
@Composable
fun RichDocumentDisplayView(
    docState: RichDocState,
    onToggleChecklistLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val lines = remember(docState.text) { docState.text.split("\n") }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (docState.text.isBlank()) {
            Text(
                text = "まだ内容がありません",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                var offset = 0
                var numberedCounter = 0
                lines.forEachIndexed { lineIdx, line ->
                    val lineStart = offset
                    val lineEnd = offset + line.length
                    offset = lineEnd + 1
                    val block = docState.lineBlocks[lineIdx] ?: DocBlockType.PARAGRAPH
                    if (block == DocBlockType.NUMBERED) numberedCounter++ else numberedCounter = 0

                    val styledLine = buildAnnotatedString {
                        append(line)
                        docState.spans.forEach { sp ->
                            val s = maxOf(sp.start, lineStart) - lineStart
                            val e = minOf(sp.end, lineEnd) - lineStart
                            if (e > s) {
                                addStyle(
                                    when (sp.type) {
                                        DocSpanType.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                                        DocSpanType.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                                        DocSpanType.CODE -> SpanStyle(
                                            fontFamily = FontFamily.Monospace,
                                            background = codeBg
                                        )
                                        DocSpanType.LINK -> SpanStyle(
                                            color = primaryColor,
                                            textDecoration = TextDecoration.Underline
                                        )
                                    },
                                    s,
                                    e
                                )
                            }
                        }
                    }

                    when (block) {
                        DocBlockType.HEADING -> Text(
                            text = styledLine,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        DocBlockType.BULLET -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(styledLine, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                        DocBlockType.NUMBERED -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${numberedCounter}.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(styledLine, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                        DocBlockType.CHECKLIST_UNCHECKED, DocBlockType.CHECKLIST_CHECKED -> {
                            val checked = block == DocBlockType.CHECKLIST_CHECKED
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleChecklistLine(lineIdx) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                    contentDescription = if (checked) "チェック済み" else "未チェック",
                                    tint = if (checked) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = styledLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                    color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        DocBlockType.QUOTE -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .background(primaryColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = styledLine,
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DocBlockType.CODE_BLOCK -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(codeBg)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        DocBlockType.PARAGRAPH -> {
                            if (line.isNotEmpty()) {
                                Text(text = styledLine, style = MaterialTheme.typography.bodyMedium)
                            } else {
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Formatted preview view for Markdown notes with interactive checklists.
 */
@Composable
fun MarkdownPreviewView(
    markdown: String,
    onToggleChecklistLine: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val blocks = remember(markdown) { NoteFormattingLogic.parseMarkdownToPreview(markdown) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .testTag("markdown_preview_container")
    ) {
        if (blocks.isEmpty()) {
            Text(
                text = "プレビューするMarkdown内容がありません",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                blocks.forEach { block ->
                    when (block) {
                        is PreviewBlock.Heading -> Text(
                            text = buildPreviewAnnotated(block.inlines, primaryColor, codeBg),
                            style = when (block.level) {
                                1 -> MaterialTheme.typography.titleLarge
                                2 -> MaterialTheme.typography.titleMedium
                                else -> MaterialTheme.typography.titleSmall
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        is PreviewBlock.Paragraph -> Text(
                            text = buildPreviewAnnotated(block.inlines, primaryColor, codeBg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        is PreviewBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("•", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(
                                text = buildPreviewAnnotated(block.inlines, primaryColor, codeBg),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        is PreviewBlock.Numbered -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${block.number}.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = buildPreviewAnnotated(block.inlines, primaryColor, codeBg),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        is PreviewBlock.Checklist -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleChecklistLine(block.lineIndex) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (block.checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                contentDescription = if (block.checked) "チェック済み" else "未チェック",
                                tint = if (block.checked) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = buildPreviewAnnotated(block.inlines, primaryColor, codeBg),
                                style = MaterialTheme.typography.bodyMedium,
                                textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None,
                                color = if (block.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        is PreviewBlock.Quote -> Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .background(primaryColor)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = buildPreviewAnnotated(block.inlines, primaryColor, codeBg),
                                style = MaterialTheme.typography.bodyMedium,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        is PreviewBlock.CodeBlock -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(codeBg)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = block.code,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildPreviewAnnotated(
    inlines: List<PreviewInline>,
    linkColor: Color,
    codeBg: Color
): AnnotatedString = buildAnnotatedString {
    inlines.forEach { item ->
        when (item) {
            is PreviewInline.Plain -> append(item.text)
            is PreviewInline.Bold -> {
                val start = length
                append(item.text)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
            }
            is PreviewInline.Italic -> {
                val start = length
                append(item.text)
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
            }
            is PreviewInline.Code -> {
                val start = length
                append(" ${item.text} ")
                addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg), start, length)
            }
            is PreviewInline.Link -> {
                val start = length
                append(item.label)
                addStyle(
                    SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    start,
                    length
                )
            }
        }
    }
}
