package com.example.model

enum class FormatAction(val shortLabel: String, val contentDescription: String) {
    HEADING("H", "見出し"),
    BOLD("B", "太字"),
    ITALIC("I", "斜体"),
    BULLET_LIST("•", "箇条書き"),
    NUMBERED_LIST("1.", "番号付きリスト"),
    CHECKLIST("☑", "チェックリスト"),
    QUOTE("❝", "引用"),
    LINK("URL", "リンク"),
    CODE("</>", "コード")
}

data class FormattedTextResult(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

enum class DocSpanType {
    BOLD,
    ITALIC,
    CODE,
    LINK
}

data class DocSpan(
    val start: Int,
    val end: Int,
    val type: DocSpanType,
    val url: String? = null
)

enum class DocBlockType {
    PARAGRAPH,
    HEADING,
    BULLET,
    NUMBERED,
    CHECKLIST_UNCHECKED,
    CHECKLIST_CHECKED,
    QUOTE,
    CODE_BLOCK
}

/**
 * Rich document editing model for Document notes.
 * Plain readable text lives in [text] while inline formatting lives in [spans] and
 * per-line block styles live in [lineBlocks] (keyed by 0-based line index).
 */
data class RichDocState(
    val text: String = "",
    val spans: List<DocSpan> = emptyList(),
    val lineBlocks: Map<Int, DocBlockType> = emptyMap(),
    val activeInlineStyles: Set<DocSpanType> = emptySet()
)

sealed interface PreviewInline {
    data class Plain(val text: String) : PreviewInline
    data class Bold(val text: String) : PreviewInline
    data class Italic(val text: String) : PreviewInline
    data class Code(val text: String) : PreviewInline
    data class Link(val label: String, val url: String) : PreviewInline
}

sealed interface PreviewBlock {
    data class Heading(val level: Int, val inlines: List<PreviewInline>) : PreviewBlock
    data class Paragraph(val inlines: List<PreviewInline>) : PreviewBlock
    data class Bullet(val inlines: List<PreviewInline>) : PreviewBlock
    data class Numbered(val number: Int, val inlines: List<PreviewInline>) : PreviewBlock
    data class Checklist(val lineIndex: Int, val checked: Boolean, val inlines: List<PreviewInline>) : PreviewBlock
    data class Quote(val inlines: List<PreviewInline>) : PreviewBlock
    data class CodeBlock(val code: String) : PreviewBlock
}

object NoteFormattingLogic {

    /**
     * Applies Markdown formatting to [text] on selection [selectionStart..selectionEnd]
     * or inserts a natural template when selection is collapsed.
     */
    fun applyMarkdownFormat(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        action: FormatAction,
        linkUrl: String? = null,
        linkLabel: String? = null
    ): FormattedTextResult {
        val s = selectionStart.coerceIn(0, text.length)
        val e = selectionEnd.coerceIn(s, text.length)
        val selected = text.substring(s, e)

        fun wrapInline(prefix: String, suffix: String, placeholder: String): FormattedTextResult {
            return if (selected.isNotEmpty()) {
                if (selected.startsWith(prefix) && selected.endsWith(suffix) && selected.length >= prefix.length + suffix.length) {
                    val unwrapped = selected.substring(prefix.length, selected.length - suffix.length)
                    val next = text.substring(0, s) + unwrapped + text.substring(e)
                    FormattedTextResult(next, s, s + unwrapped.length)
                } else {
                    val wrapped = "$prefix$selected$suffix"
                    val next = text.substring(0, s) + wrapped + text.substring(e)
                    FormattedTextResult(next, s + prefix.length, s + prefix.length + selected.length)
                }
            } else {
                val inserted = "$prefix$placeholder$suffix"
                val next = text.substring(0, s) + inserted + text.substring(e)
                FormattedTextResult(next, s + prefix.length, s + prefix.length + placeholder.length)
            }
        }

        fun prefixLines(prefixProvider: (Int) -> String, togglePrefixRegex: Regex, placeholder: String): FormattedTextResult {
            val lineStart = text.lastIndexOf('\n', (s - 1).coerceAtLeast(0)).let { if (s == 0 || it < 0) 0 else it + 1 }
            val lineEnd = text.indexOf('\n', e).let { if (it < 0) text.length else it }
            val block = text.substring(lineStart, lineEnd)
            val lines = block.split("\n")
            val allPrefixed = lines.all { togglePrefixRegex.containsMatchIn(it) }
            val transformed = if (allPrefixed) {
                lines.joinToString("\n") { it.replaceFirst(togglePrefixRegex, "") }
            } else if (lines.size == 1 && lines[0].isEmpty()) {
                "${prefixProvider(0)}$placeholder"
            } else {
                lines.mapIndexed { idx, line ->
                    val cleaned = line.replaceFirst(togglePrefixRegex, "")
                    "${prefixProvider(idx)}$cleaned"
                }.joinToString("\n")
            }
            val next = text.substring(0, lineStart) + transformed + text.substring(lineEnd)
            return if (lines.size == 1 && lines[0].isEmpty() && !allPrefixed) {
                val pLen = prefixProvider(0).length
                FormattedTextResult(next, lineStart + pLen, lineStart + pLen + placeholder.length)
            } else {
                val cursor = (lineStart + transformed.length).coerceAtMost(next.length)
                FormattedTextResult(next, cursor, cursor)
            }
        }

        return when (action) {
            FormatAction.HEADING -> prefixLines({ "# " }, Regex("^#{1,6}\\s+"), "見出し")
            FormatAction.BOLD -> wrapInline("**", "**", "太字")
            FormatAction.ITALIC -> wrapInline("*", "*", "斜体")
            FormatAction.BULLET_LIST -> prefixLines({ "- " }, Regex("^[-*]\\s+"), "項目")
            FormatAction.NUMBERED_LIST -> prefixLines({ idx -> "${idx + 1}. " }, Regex("^\\d+\\.\\s+"), "項目")
            FormatAction.CHECKLIST -> prefixLines({ "- [ ] " }, Regex("^-\\s+\\[[ xX]]\\s+"), "チェック項目")
            FormatAction.QUOTE -> prefixLines({ "> " }, Regex("^>\\s+"), "引用テキスト")
            FormatAction.CODE -> {
                if (selected.contains("\n")) {
                    wrapInline("```\n", "\n```", "code")
                } else {
                    wrapInline("`", "`", "code")
                }
            }
            FormatAction.LINK -> {
                val url = linkUrl?.trim()?.takeIf { it.isNotEmpty() } ?: "https://example.com"
                val label = linkLabel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: selected.takeIf { it.isNotEmpty() }
                    ?: "リンク"
                val mdLink = "[$label]($url)"
                val next = text.substring(0, s) + mdLink + text.substring(e)
                FormattedTextResult(next, s + mdLink.length, s + mdLink.length)
            }
        }
    }

    /**
     * Toggles a Markdown checklist line `- [ ]` <-> `- [x]` by 0-based line index.
     */
    fun toggleMarkdownChecklistLine(markdown: String, lineIndex: Int): String {
        val lines = markdown.split("\n").toMutableList()
        if (lineIndex !in lines.indices) return markdown
        val line = lines[lineIndex]
        lines[lineIndex] = when {
            Regex("^\\s*-\\s+\\[ ]\\s*").containsMatchIn(line) ->
                line.replaceFirst("[ ]", "[x]")
            Regex("^\\s*-\\s+\\[[xX]]\\s*").containsMatchIn(line) ->
                line.replaceFirst(Regex("\\[[xX]]"), "[ ]")
            else -> line
        }
        return lines.joinToString("\n")
    }

    /**
     * Updates [RichDocState] when the user types or deletes characters in the Document editor,
     * preserving existing inline spans and line block styles without cursor jumping.
     */
    fun applyDocumentTextEdit(oldState: RichDocState, newText: String): RichDocState {
        val oldText = oldState.text
        if (oldText == newText) return oldState

        var prefix = 0
        val minLen = minOf(oldText.length, newText.length)
        while (prefix < minLen && oldText[prefix] == newText[prefix]) {
            prefix++
        }
        var suffix = 0
        while (
            suffix < (minLen - prefix) &&
            oldText[oldText.length - 1 - suffix] == newText[newText.length - 1 - suffix]
        ) {
            suffix++
        }

        val removedLen = oldText.length - prefix - suffix
        val insertedLen = newText.length - prefix - suffix
        val delta = insertedLen - removedLen
        val removeEnd = prefix + removedLen

        val adjustedSpans = mutableListOf<DocSpan>()
        for (span in oldState.spans) {
            val newStart = when {
                span.start <= prefix -> span.start
                span.start >= removeEnd -> span.start + delta
                else -> prefix
            }
            val newEnd = when {
                span.end < prefix -> span.end
                span.end >= removeEnd -> span.end + delta
                else -> prefix
            }
            val clampedStart = newStart.coerceIn(0, newText.length)
            val clampedEnd = newEnd.coerceIn(clampedStart, newText.length)
            if (clampedEnd > clampedStart) {
                adjustedSpans += span.copy(start = clampedStart, end = clampedEnd)
            }
        }

        // Apply active inline typing styles to newly inserted characters
        if (insertedLen > 0 && oldState.activeInlineStyles.isNotEmpty()) {
            val insStart = prefix
            val insEnd = prefix + insertedLen
            for (style in oldState.activeInlineStyles) {
                adjustedSpans += DocSpan(insStart, insEnd, style)
            }
        }

        // Adjust line block map if newlines were inserted or removed
        val oldLinesBefore = oldText.substring(0, prefix).count { it == '\n' }
        val removedNewlines = oldText.substring(prefix, removeEnd).count { it == '\n' }
        val insertedNewlines = newText.substring(prefix, prefix + insertedLen).count { it == '\n' }
        val lineDelta = insertedNewlines - removedNewlines
        val newLineCount = newText.count { it == '\n' } + 1

        val adjustedBlocks = mutableMapOf<Int, DocBlockType>()
        if (lineDelta == 0 && removedNewlines == 0) {
            oldState.lineBlocks.forEach { (idx, block) ->
                if (idx in 0 until newLineCount) adjustedBlocks[idx] = block
            }
        } else {
            val inheritedListType = oldState.lineBlocks[oldLinesBefore]?.takeIf {
                it == DocBlockType.BULLET ||
                    it == DocBlockType.NUMBERED ||
                    it == DocBlockType.CHECKLIST_UNCHECKED ||
                    it == DocBlockType.CHECKLIST_CHECKED
            }
            for ((idx, block) in oldState.lineBlocks) {
                when {
                    idx < oldLinesBefore -> adjustedBlocks[idx] = block
                    idx == oldLinesBefore -> adjustedBlocks[idx] = block
                    idx > oldLinesBefore + removedNewlines -> {
                        val shifted = idx + lineDelta
                        if (shifted in 0 until newLineCount) adjustedBlocks[shifted] = block
                    }
                }
            }
            if (insertedNewlines > 0 && inheritedListType != null) {
                val nextLineType = if (inheritedListType == DocBlockType.CHECKLIST_CHECKED) {
                    DocBlockType.CHECKLIST_UNCHECKED
                } else {
                    inheritedListType
                }
                for (i in 1..insertedNewlines) {
                    val targetIdx = oldLinesBefore + i
                    if (targetIdx in 0 until newLineCount) {
                        adjustedBlocks[targetIdx] = nextLineType
                    }
                }
            }
        }

        return oldState.copy(
            text = newText,
            spans = mergeAdjacentSpans(adjustedSpans),
            lineBlocks = adjustedBlocks.filterValues { it != DocBlockType.PARAGRAPH }
        )
    }

    /**
     * Applies formatting in the WYSIWYG Document editor.
     */
    fun applyDocumentFormat(
        state: RichDocState,
        selectionStart: Int,
        selectionEnd: Int,
        action: FormatAction,
        linkUrl: String? = null,
        linkLabel: String? = null
    ): Pair<RichDocState, Pair<Int, Int>> {
        val text = state.text
        val s = selectionStart.coerceIn(0, text.length)
        val e = selectionEnd.coerceIn(s, text.length)

        fun toggleBlockOnSelectedLines(targetType: DocBlockType, emptyPlaceholder: String): Pair<RichDocState, Pair<Int, Int>> {
            val startLine = text.substring(0, s).count { it == '\n' }
            val endLine = text.substring(0, e).count { it == '\n' }
            val lineIndices = (startLine..endLine).toList()
            val allAlready = lineIndices.all { state.lineBlocks[it] == targetType }
            val updatedBlocks = state.lineBlocks.toMutableMap()
            for (idx in lineIndices) {
                if (allAlready) {
                    updatedBlocks.remove(idx)
                } else {
                    updatedBlocks[idx] = targetType
                }
            }
            // If current line is empty and user turned on a block format, insert friendly placeholder
            val lineStart = text.lastIndexOf('\n', (s - 1).coerceAtLeast(0)).let { if (s == 0 || it < 0) 0 else it + 1 }
            val lineEnd = text.indexOf('\n', e).let { if (it < 0) text.length else it }
            return if (!allAlready && lineStart == lineEnd && s == e) {
                val nextText = text.substring(0, s) + emptyPlaceholder + text.substring(e)
                val nextState = applyDocumentTextEdit(
                    state.copy(lineBlocks = updatedBlocks),
                    nextText
                ).copy(lineBlocks = updatedBlocks)
                nextState to (s to (s + emptyPlaceholder.length))
            } else {
                state.copy(lineBlocks = updatedBlocks) to (s to e)
            }
        }

        fun toggleInlineSpan(spanType: DocSpanType, placeholder: String): Pair<RichDocState, Pair<Int, Int>> {
            if (s == e) {
                // Toggle active typing style AND if user wants immediate insertion, toggle style cleanly
                val nextStyles = if (spanType in state.activeInlineStyles) {
                    state.activeInlineStyles - spanType
                } else {
                    state.activeInlineStyles + spanType
                }
                return state.copy(activeInlineStyles = nextStyles) to (s to e)
            }
            val alreadyCovered = isRangeCoveredBy(state.spans, s, e, spanType)
            val nextSpans = if (alreadyCovered) {
                removeSpanRange(state.spans, s, e, spanType)
            } else {
                mergeAdjacentSpans(state.spans + DocSpan(s, e, spanType))
            }
            return state.copy(spans = nextSpans) to (s to e)
        }

        return when (action) {
            FormatAction.HEADING -> toggleBlockOnSelectedLines(DocBlockType.HEADING, "見出し")
            FormatAction.BULLET_LIST -> toggleBlockOnSelectedLines(DocBlockType.BULLET, "項目")
            FormatAction.NUMBERED_LIST -> toggleBlockOnSelectedLines(DocBlockType.NUMBERED, "項目")
            FormatAction.CHECKLIST -> toggleBlockOnSelectedLines(DocBlockType.CHECKLIST_UNCHECKED, "チェック項目")
            FormatAction.QUOTE -> toggleBlockOnSelectedLines(DocBlockType.QUOTE, "引用テキスト")
            FormatAction.BOLD -> toggleInlineSpan(DocSpanType.BOLD, "太字")
            FormatAction.ITALIC -> toggleInlineSpan(DocSpanType.ITALIC, "斜体")
            FormatAction.CODE -> {
                if (s != e && text.substring(s, e).contains('\n')) {
                    toggleBlockOnSelectedLines(DocBlockType.CODE_BLOCK, "code")
                } else {
                    toggleInlineSpan(DocSpanType.CODE, "code")
                }
            }
            FormatAction.LINK -> {
                val url = linkUrl?.trim()?.takeIf { it.isNotEmpty() } ?: "https://example.com"
                val label = linkLabel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (s < e) text.substring(s, e) else "リンク"
                val nextText = text.substring(0, s) + label + text.substring(e)
                val edited = applyDocumentTextEdit(state, nextText)
                val nextSpans = mergeAdjacentSpans(
                    removeSpanRange(edited.spans, s, s + label.length, DocSpanType.LINK) +
                        DocSpan(s, s + label.length, DocSpanType.LINK, url)
                )
                edited.copy(spans = nextSpans) to ((s + label.length) to (s + label.length))
            }
        }
    }

    fun toggleDocumentChecklistLine(state: RichDocState, lineIndex: Int): RichDocState {
        val current = state.lineBlocks[lineIndex] ?: return state
        val toggled = when (current) {
            DocBlockType.CHECKLIST_UNCHECKED -> DocBlockType.CHECKLIST_CHECKED
            DocBlockType.CHECKLIST_CHECKED -> DocBlockType.CHECKLIST_UNCHECKED
            else -> return state
        }
        return state.copy(lineBlocks = state.lineBlocks + (lineIndex to toggled))
    }

    private fun isRangeCoveredBy(spans: List<DocSpan>, start: Int, end: Int, type: DocSpanType): Boolean {
        val matching = spans.filter { it.type == type && it.end > start && it.start < end }
            .sortedBy { it.start }
        var covered = start
        for (sp in matching) {
            if (sp.start > covered) return false
            if (sp.end > covered) covered = sp.end
            if (covered >= end) return true
        }
        return covered >= end
    }

    private fun removeSpanRange(spans: List<DocSpan>, start: Int, end: Int, type: DocSpanType): List<DocSpan> {
        val result = mutableListOf<DocSpan>()
        for (sp in spans) {
            if (sp.type != type || sp.end <= start || sp.start >= end) {
                result += sp
            } else {
                if (sp.start < start) result += sp.copy(end = start)
                if (sp.end > end) result += sp.copy(start = end)
            }
        }
        return result
    }

    private fun mergeAdjacentSpans(spans: List<DocSpan>): List<DocSpan> {
        val grouped = spans.filter { it.end > it.start }.groupBy { it.type to it.url }
        val merged = mutableListOf<DocSpan>()
        for ((key, list) in grouped) {
            val sorted = list.sortedBy { it.start }
            var cur = sorted.first()
            for (i in 1 until sorted.size) {
                val next = sorted[i]
                if (next.start <= cur.end) {
                    cur = cur.copy(end = maxOf(cur.end, next.end))
                } else {
                    merged += cur
                    cur = next
                }
            }
            merged += cur
        }
        return merged.sortedWith(compareBy<DocSpan> { it.start }.thenBy { it.end })
    }

    /**
     * Parses Markdown text into structured preview blocks and inline spans.
     */
    fun parseMarkdownToPreview(markdown: String): List<PreviewBlock> {
        if (markdown.isEmpty()) return emptyList()
        val lines = markdown.split("\n")
        val blocks = mutableListOf<PreviewBlock>()
        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                val codeLines = mutableListOf<String>()
                idx++
                while (idx < lines.size && !lines[idx].trimStart().startsWith("```")) {
                    codeLines += lines[idx]
                    idx++
                }
                if (idx < lines.size) idx++ // skip closing ```
                blocks += PreviewBlock.CodeBlock(codeLines.joinToString("\n"))
                continue
            }

            val headingMatch = Regex("^(#{1,6})\\s+(.*)$").find(trimmed)
            val checkMatch = Regex("^-\\s+\\[([ xX])]\\s*(.*)$").find(trimmed)
            val bulletMatch = Regex("^[-*]\\s+(.*)$").find(trimmed)
            val numMatch = Regex("^(\\d+)\\.\\s+(.*)$").find(trimmed)
            val quoteMatch = Regex("^>\\s?(.*)$").find(trimmed)

            when {
                headingMatch != null -> {
                    val level = headingMatch.groupValues[1].length
                    blocks += PreviewBlock.Heading(level, parseMarkdownInlines(headingMatch.groupValues[2]))
                }
                checkMatch != null -> {
                    val checked = checkMatch.groupValues[1].equals("x", ignoreCase = true)
                    blocks += PreviewBlock.Checklist(idx, checked, parseMarkdownInlines(checkMatch.groupValues[2]))
                }
                bulletMatch != null -> {
                    blocks += PreviewBlock.Bullet(parseMarkdownInlines(bulletMatch.groupValues[1]))
                }
                numMatch != null -> {
                    val num = numMatch.groupValues[1].toIntOrNull() ?: 1
                    blocks += PreviewBlock.Numbered(num, parseMarkdownInlines(numMatch.groupValues[2]))
                }
                quoteMatch != null -> {
                    blocks += PreviewBlock.Quote(parseMarkdownInlines(quoteMatch.groupValues[1]))
                }
                trimmed.isEmpty() -> {
                    // skip pure blank spacing line
                }
                else -> {
                    blocks += PreviewBlock.Paragraph(parseMarkdownInlines(line))
                }
            }
            idx++
        }
        return blocks
    }

    fun parseMarkdownInlines(line: String): List<PreviewInline> {
        if (line.isEmpty()) return emptyList()
        val pattern = Regex(
            """(\[([^\]]+)]\(([^)]+)\))|(`([^`]+)`)|(\*\*([^*]+)\*\*)|(\*([^*]+)\*)"""
        )
        val result = mutableListOf<PreviewInline>()
        var cursor = 0
        for (match in pattern.findAll(line)) {
            if (match.range.first > cursor) {
                result += PreviewInline.Plain(line.substring(cursor, match.range.first))
            }
            when {
                match.groups[1] != null -> {
                    result += PreviewInline.Link(
                        label = match.groupValues[2],
                        url = match.groupValues[3]
                    )
                }
                match.groups[4] != null -> {
                    result += PreviewInline.Code(match.groupValues[5])
                }
                match.groups[6] != null -> {
                    result += PreviewInline.Bold(match.groupValues[7])
                }
                match.groups[8] != null -> {
                    result += PreviewInline.Italic(match.groupValues[9])
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < line.length) {
            result += PreviewInline.Plain(line.substring(cursor))
        }
        return result
    }
}

/**
 * Serializes [RichDocState] to clean HTML (compatible with Google Docs HTML upload & export
 * via Drive API v3) and parses HTML back into [RichDocState].
 */
object DocumentHtmlCodec {

    fun toHtml(state: RichDocState): String {
        val lines = state.text.split("\n")
        val sb = StringBuilder()
        var offset = 0
        var inUl = false
        var inOl = false
        var inChecklist = false

        fun closeOpenLists() {
            if (inUl) { sb.append("</ul>"); inUl = false }
            if (inOl) { sb.append("</ol>"); inOl = false }
            if (inChecklist) { sb.append("</ul>"); inChecklist = false }
        }

        lines.forEachIndexed { lineIdx, line ->
            val lineStart = offset
            val lineEnd = offset + line.length
            offset = lineEnd + 1

            val block = state.lineBlocks[lineIdx] ?: DocBlockType.PARAGRAPH
            val renderedInner = renderLineSpansToHtml(line, lineStart, state.spans)

            when (block) {
                DocBlockType.BULLET -> {
                    if (inOl) { sb.append("</ol>"); inOl = false }
                    if (inChecklist) { sb.append("</ul>"); inChecklist = false }
                    if (!inUl) { sb.append("<ul>"); inUl = true }
                    sb.append("<li>").append(renderedInner).append("</li>")
                }
                DocBlockType.NUMBERED -> {
                    if (inUl) { sb.append("</ul>"); inUl = false }
                    if (inChecklist) { sb.append("</ul>"); inChecklist = false }
                    if (!inOl) { sb.append("<ol>"); inOl = true }
                    sb.append("<li>").append(renderedInner).append("</li>")
                }
                DocBlockType.CHECKLIST_UNCHECKED, DocBlockType.CHECKLIST_CHECKED -> {
                    if (inUl) { sb.append("</ul>"); inUl = false }
                    if (inOl) { sb.append("</ol>"); inOl = false }
                    if (!inChecklist) { sb.append("<ul data-lp-checklist=\"true\">"); inChecklist = true }
                    val checkedAttr = if (block == DocBlockType.CHECKLIST_CHECKED) "true" else "false"
                    val glyph = if (block == DocBlockType.CHECKLIST_CHECKED) "☑ " else "☐ "
                    sb.append("<li data-checked=\"$checkedAttr\">$glyph").append(renderedInner).append("</li>")
                }
                DocBlockType.HEADING -> {
                    closeOpenLists()
                    sb.append("<h2>").append(renderedInner).append("</h2>")
                }
                DocBlockType.QUOTE -> {
                    closeOpenLists()
                    sb.append("<blockquote>").append(renderedInner).append("</blockquote>")
                }
                DocBlockType.CODE_BLOCK -> {
                    closeOpenLists()
                    sb.append("<pre><code>").append(escapeHtml(line)).append("</code></pre>")
                }
                DocBlockType.PARAGRAPH -> {
                    closeOpenLists()
                    sb.append("<p>").append(renderedInner.ifEmpty { "<br/>" }).append("</p>")
                }
            }
        }
        closeOpenLists()
        return sb.toString()
    }

    private fun renderLineSpansToHtml(line: String, lineStart: Int, allSpans: List<DocSpan>): String {
        if (line.isEmpty()) return ""
        val lineEnd = lineStart + line.length
        val localSpans = allSpans.mapNotNull { sp ->
            val s = maxOf(sp.start, lineStart) - lineStart
            val e = minOf(sp.end, lineEnd) - lineStart
            if (e > s) sp.copy(start = s, end = e) else null
        }
        if (localSpans.isEmpty()) return escapeHtml(line)

        val boundaries = sortedSetOf(0, line.length)
        localSpans.forEach { boundaries.add(it.start); boundaries.add(it.end) }
        val pts = boundaries.toList()
        val sb = StringBuilder()
        for (i in 0 until pts.size - 1) {
            val segStart = pts[i]
            val segEnd = pts[i + 1]
            if (segEnd <= segStart) continue
            val active = localSpans.filter { it.start <= segStart && it.end >= segEnd }
            val link = active.firstOrNull { it.type == DocSpanType.LINK }
            val bold = active.any { it.type == DocSpanType.BOLD }
            val italic = active.any { it.type == DocSpanType.ITALIC }
            val code = active.any { it.type == DocSpanType.CODE }

            if (link != null && !link.url.isNullOrBlank()) {
                sb.append("<a href=\"").append(escapeHtmlAttr(link.url)).append("\">")
            }
            if (bold) sb.append("<strong>")
            if (italic) sb.append("<em>")
            if (code) sb.append("<code>")
            sb.append(escapeHtml(line.substring(segStart, segEnd)))
            if (code) sb.append("</code>")
            if (italic) sb.append("</em>")
            if (bold) sb.append("</strong>")
            if (link != null && !link.url.isNullOrBlank()) sb.append("</a>")
        }
        return sb.toString()
    }

    /**
     * Parses HTML (either LinkPlan-generated or exported from Google Docs) into [RichDocState].
     * If [raw] contains no HTML tags, treats it cleanly as plain text.
     */
    fun fromDriveHtml(raw: String): RichDocState {
        if (raw.isEmpty()) return RichDocState()
        return if (HtmlEntityDecoder.looksLikeHtmlFragment(raw)) {
            fromHtml(raw)
        } else {
            RichDocState(text = HtmlEntityDecoder.decodeHtmlEntitiesOnce(raw))
        }
    }

    fun fromHtml(raw: String): RichDocState {
        if (raw.isEmpty()) return RichDocState()
        val looksLikeHtml = HtmlEntityDecoder.looksLikeHtmlFragment(raw)
        if (!looksLikeHtml) {
            return RichDocState(text = raw)
        }

        // Extract body if full Google Docs HTML document
        val bodyContent = Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.get(1) ?: raw
        val cleaned = bodyContent
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), "")
            .replace("\r\n", "\n")

        val textBuilder = StringBuilder()
        val spans = mutableListOf<DocSpan>()
        val lineBlocks = mutableMapOf<Int, DocBlockType>()

        var currentLineIndex = 0
        var boldDepth = 0
        var italicDepth = 0
        var codeDepth = 0
        var linkUrlStack = ArrayDeque<String>()
        var listKindStack = ArrayDeque<String>() // "UL", "OL", "CHECK"
        var hasWrittenCurrentLine = false
        var currentBlockAssigned = false

        fun startNewLineIfNeeded() {
            if (hasWrittenCurrentLine) {
                textBuilder.append('\n')
                currentLineIndex++
                hasWrittenCurrentLine = false
                currentBlockAssigned = false
            }
        }

        val tokenRegex = Regex("(<[^>]+>)|([^<]+)")
        for (match in tokenRegex.findAll(cleaned)) {
            val tag = match.groups[1]?.value
            val textChunk = match.groups[2]?.value
            if (tag != null) {
                val lower = tag.lowercase().trim()
                when {
                    lower.startsWith("<br") -> {
                        textBuilder.append('\n')
                        currentLineIndex++
                        hasWrittenCurrentLine = false
                        currentBlockAssigned = false
                    }
                    lower.startsWith("<ul") -> {
                        val kind = if (lower.contains("data-lp-checklist")) "CHECK" else "UL"
                        listKindStack.addLast(kind)
                    }
                    lower.startsWith("</ul") -> {
                        if (listKindStack.isNotEmpty()) listKindStack.removeLast()
                        startNewLineIfNeeded()
                    }
                    lower.startsWith("<ol") -> listKindStack.addLast("OL")
                    lower.startsWith("</ol") -> {
                        if (listKindStack.isNotEmpty()) listKindStack.removeLast()
                        startNewLineIfNeeded()
                    }
                    lower.startsWith("<li") -> {
                        startNewLineIfNeeded()
                        val listKind = listKindStack.lastOrNull()
                        val block = when {
                            lower.contains("data-checked=\"true\"") -> DocBlockType.CHECKLIST_CHECKED
                            lower.contains("data-checked=\"false\"") -> DocBlockType.CHECKLIST_UNCHECKED
                            listKind == "CHECK" -> DocBlockType.CHECKLIST_UNCHECKED
                            listKind == "OL" -> DocBlockType.NUMBERED
                            else -> DocBlockType.BULLET
                        }
                        lineBlocks[currentLineIndex] = block
                        currentBlockAssigned = true
                        hasWrittenCurrentLine = true
                    }
                    lower.startsWith("</li") -> startNewLineIfNeeded()
                    Regex("^<h[1-6]\\b").containsMatchIn(lower) -> {
                        startNewLineIfNeeded()
                        lineBlocks[currentLineIndex] = DocBlockType.HEADING
                        currentBlockAssigned = true
                        hasWrittenCurrentLine = true
                    }
                    Regex("^</h[1-6]>").containsMatchIn(lower) -> startNewLineIfNeeded()
                    lower.startsWith("<blockquote") -> {
                        startNewLineIfNeeded()
                        lineBlocks[currentLineIndex] = DocBlockType.QUOTE
                        currentBlockAssigned = true
                        hasWrittenCurrentLine = true
                    }
                    lower.startsWith("</blockquote") -> startNewLineIfNeeded()
                    lower.startsWith("<pre") -> {
                        startNewLineIfNeeded()
                        lineBlocks[currentLineIndex] = DocBlockType.CODE_BLOCK
                        currentBlockAssigned = true
                        hasWrittenCurrentLine = true
                    }
                    lower.startsWith("</pre") -> startNewLineIfNeeded()
                    lower.startsWith("<p") || lower.startsWith("<div") -> {
                        startNewLineIfNeeded()
                    }
                    lower.startsWith("</p") || lower.startsWith("</div") -> {
                        startNewLineIfNeeded()
                    }
                    lower.startsWith("<strong") || lower == "<b>" || lower.startsWith("<b ") -> boldDepth++
                    lower.startsWith("</strong") || lower.startsWith("</b") -> boldDepth = (boldDepth - 1).coerceAtLeast(0)
                    lower.startsWith("<em") || lower == "<i>" || lower.startsWith("<i ") -> italicDepth++
                    lower.startsWith("</em") || lower.startsWith("</i") -> italicDepth = (italicDepth - 1).coerceAtLeast(0)
                    lower.startsWith("<code") -> codeDepth++
                    lower.startsWith("</code") -> codeDepth = (codeDepth - 1).coerceAtLeast(0)
                    lower.startsWith("<span") -> {
                        // Google Docs exports bold/italic via inline CSS style on spans
                        if (lower.contains("font-weight:700") || lower.contains("font-weight:bold")) boldDepth++
                        if (lower.contains("font-style:italic")) italicDepth++
                    }
                    lower.startsWith("</span") -> {
                        // Reset conservatively if no nested strong/em
                        if (boldDepth > 0 && !cleaned.contains("<strong") && !cleaned.contains("<b")) boldDepth = 0
                        if (italicDepth > 0 && !cleaned.contains("<em") && !cleaned.contains("<i")) italicDepth = 0
                    }
                    lower.startsWith("<a ") -> {
                        val href = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                            .find(tag)?.groupValues?.get(1)?.let { unescapeHtml(it) }.orEmpty()
                        linkUrlStack.addLast(href)
                    }
                    lower.startsWith("</a") -> {
                        if (linkUrlStack.isNotEmpty()) linkUrlStack.removeLast()
                    }
                }
            } else if (textChunk != null) {
                var decoded = unescapeHtml(textChunk)
                // Ignore pure indentation whitespace between block tags
                if (!hasWrittenCurrentLine && decoded.isBlank()) continue
                // Strip checklist glyph prefix we emit for Google Docs compatibility
                val curBlock = lineBlocks[currentLineIndex]
                if ((curBlock == DocBlockType.CHECKLIST_UNCHECKED || curBlock == DocBlockType.CHECKLIST_CHECKED) &&
                    (decoded.startsWith("☐ ") || decoded.startsWith("☑ "))
                ) {
                    if (decoded.startsWith("☑ ")) {
                        lineBlocks[currentLineIndex] = DocBlockType.CHECKLIST_CHECKED
                    }
                    decoded = decoded.substring(2)
                } else if (!currentBlockAssigned && (decoded.startsWith("☐ ") || decoded.startsWith("☑ "))) {
                    lineBlocks[currentLineIndex] = if (decoded.startsWith("☑ ")) {
                        DocBlockType.CHECKLIST_CHECKED
                    } else {
                        DocBlockType.CHECKLIST_UNCHECKED
                    }
                    currentBlockAssigned = true
                    decoded = decoded.substring(2)
                }

                if (decoded.isEmpty()) continue
                val startOffset = textBuilder.length
                textBuilder.append(decoded)
                val endOffset = textBuilder.length
                hasWrittenCurrentLine = true

                if (boldDepth > 0) spans += DocSpan(startOffset, endOffset, DocSpanType.BOLD)
                if (italicDepth > 0) spans += DocSpan(startOffset, endOffset, DocSpanType.ITALIC)
                if (codeDepth > 0 && lineBlocks[currentLineIndex] != DocBlockType.CODE_BLOCK) {
                    spans += DocSpan(startOffset, endOffset, DocSpanType.CODE)
                }
                linkUrlStack.lastOrNull()?.takeIf { it.isNotBlank() }?.let { url ->
                    spans += DocSpan(startOffset, endOffset, DocSpanType.LINK, url)
                }
            }
        }

        val finalText = textBuilder.toString().trimEnd('\n')
        val maxLines = finalText.count { it == '\n' } + 1
        return RichDocState(
            text = finalText,
            spans = spans.mapNotNull { sp ->
                val s = sp.start.coerceIn(0, finalText.length)
                val e = sp.end.coerceIn(s, finalText.length)
                if (e > s) sp.copy(start = s, end = e) else null
            },
            lineBlocks = lineBlocks.filterKeys { it in 0 until maxLines }
        )
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun escapeHtmlAttr(text: String): String = escapeHtml(text)
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun unescapeHtml(text: String): String =
        HtmlEntityDecoder.decodeHtmlEntitiesOnce(text)
}

fun extractPlainTextPreview(format: NoteFormat, content: String, maxChars: Int = 200): String {
    if (content.isBlank()) return ""
    val plain = when (format) {
        NoteFormat.DOCUMENT -> DocumentHtmlCodec.fromHtml(content).text
        NoteFormat.MARKDOWN -> content
            .replace(Regex("```[\\s\\S]*?```"), " [コード] ")
            .replace(Regex("!\\[([^\\]]*)]\\([^)]+\\)"), "$1")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("(?m)^>\\s?"), "")
            .replace(Regex("(?m)^-\\s+\\[[ xX]]\\s*"), "☑ ")
            .replace("**", "")
            .replace("`", "")
        NoteFormat.PDF -> "PDFファイル"
        NoteFormat.IMAGE -> "写真ファイル"
        NoteFormat.FILE -> "ファイル"
        NoteFormat.LEGACY_TEXT -> content
    }
    return plain.replace(Regex("\\s+"), " ").trim().take(maxChars)
}
