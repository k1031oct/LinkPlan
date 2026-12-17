package com.example.model

data class PhotoPdfPageDraft(
    val pageId: String,
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long? = null
)

sealed interface PrintablePdfBlock {
    data class Title(val text: String) : PrintablePdfBlock
    data class Heading(val level: Int, val text: String) : PrintablePdfBlock
    data class Paragraph(val text: String) : PrintablePdfBlock
    data class Bullet(val text: String) : PrintablePdfBlock
    data class Numbered(val number: Int, val text: String) : PrintablePdfBlock
    data class Checklist(val checked: Boolean, val text: String) : PrintablePdfBlock
    data class Quote(val text: String) : PrintablePdfBlock
    data class CodeBlock(val code: String) : PrintablePdfBlock
}

/**
 * Pure domain logic for PDF creation workflows:
 * - Page ordering / removal for Photos-to-PDF
 * - Filename normalization (.pdf)
 * - Extracting finalized printable blocks from Google Document HTML or Markdown notes
 */
object PdfCreationLogic {

    fun movePage(
        pages: List<PhotoPdfPageDraft>,
        fromIndex: Int,
        toIndex: Int
    ): List<PhotoPdfPageDraft> {
        if (pages.size <= 1) return pages
        if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) {
            return pages
        }
        val mutable = pages.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun movePageUp(pages: List<PhotoPdfPageDraft>, index: Int): List<PhotoPdfPageDraft> =
        if (index <= 0) pages else movePage(pages, index, index - 1)

    fun movePageDown(pages: List<PhotoPdfPageDraft>, index: Int): List<PhotoPdfPageDraft> =
        if (index >= pages.lastIndex) pages else movePage(pages, index, index + 1)

    fun removePage(pages: List<PhotoPdfPageDraft>, pageId: String): List<PhotoPdfPageDraft> =
        pages.filterNot { it.pageId == pageId }

    fun normalizePdfFileName(rawTitle: String, fallbackBase: String = "document"): String {
        val baseSanitized = DriveDomainLogic.sanitizeDisplayFileName(
            rawName = rawTitle.trim().ifEmpty { fallbackBase },
            fallbackPrefix = fallbackBase,
            fallbackExt = ".pdf"
        )
        return if (baseSanitized.lowercase().endsWith(".pdf")) {
            baseSanitized
        } else {
            val stem = baseSanitized.take(176).trimEnd('.')
            "${stem.ifEmpty { fallbackBase }}.pdf"
        }
    }

    fun extractPrintableBlocksFromNote(
        title: String,
        format: NoteFormat,
        loadedBody: String
    ): List<PrintablePdfBlock> {
        val result = mutableListOf<PrintablePdfBlock>()
        val cleanTitle = title.trim()
        if (cleanTitle.isNotEmpty()) {
            result += PrintablePdfBlock.Title(cleanTitle)
        }

        when (format) {
            NoteFormat.DOCUMENT -> {
                val doc = DocumentHtmlCodec.fromHtml(loadedBody)
                val lines = doc.text.split("\n")
                var numberedSeq = 0
                lines.forEachIndexed { idx, rawLine ->
                    val blockType = doc.lineBlocks[idx] ?: DocBlockType.PARAGRAPH
                    if (blockType == DocBlockType.NUMBERED) {
                        numberedSeq++
                    } else {
                        numberedSeq = 0
                    }
                    when (blockType) {
                        DocBlockType.HEADING -> result += PrintablePdfBlock.Heading(1, rawLine)
                        DocBlockType.BULLET -> result += PrintablePdfBlock.Bullet(rawLine)
                        DocBlockType.NUMBERED -> result += PrintablePdfBlock.Numbered(numberedSeq, rawLine)
                        DocBlockType.CHECKLIST_UNCHECKED -> result += PrintablePdfBlock.Checklist(false, rawLine)
                        DocBlockType.CHECKLIST_CHECKED -> result += PrintablePdfBlock.Checklist(true, rawLine)
                        DocBlockType.QUOTE -> result += PrintablePdfBlock.Quote(rawLine)
                        DocBlockType.CODE_BLOCK -> result += PrintablePdfBlock.CodeBlock(rawLine)
                        DocBlockType.PARAGRAPH -> {
                            if (rawLine.isNotBlank()) {
                                result += PrintablePdfBlock.Paragraph(rawLine)
                            }
                        }
                    }
                }
            }
            else -> {
                val blocks = NoteFormattingLogic.parseMarkdownToPreview(loadedBody)
                blocks.forEach { block ->
                    when (block) {
                        is PreviewBlock.Heading -> result += PrintablePdfBlock.Heading(
                            level = block.level,
                            text = flattenInlines(block.inlines)
                        )
                        is PreviewBlock.Paragraph -> {
                            val txt = flattenInlines(block.inlines)
                            if (txt.isNotBlank()) {
                                result += PrintablePdfBlock.Paragraph(txt)
                            }
                        }
                        is PreviewBlock.Bullet -> result += PrintablePdfBlock.Bullet(flattenInlines(block.inlines))
                        is PreviewBlock.Numbered -> result += PrintablePdfBlock.Numbered(block.number, flattenInlines(block.inlines))
                        is PreviewBlock.Checklist -> result += PrintablePdfBlock.Checklist(block.checked, flattenInlines(block.inlines))
                        is PreviewBlock.Quote -> result += PrintablePdfBlock.Quote(flattenInlines(block.inlines))
                        is PreviewBlock.CodeBlock -> result += PrintablePdfBlock.CodeBlock(block.code)
                    }
                }
            }
        }
        return result
    }

    private fun flattenInlines(inlines: List<PreviewInline>): String = buildString {
        inlines.forEach { inline ->
            when (inline) {
                is PreviewInline.Plain -> append(inline.text)
                is PreviewInline.Bold -> append(inline.text)
                is PreviewInline.Italic -> append(inline.text)
                is PreviewInline.Code -> append(inline.text)
                is PreviewInline.Link -> {
                    append(inline.label)
                    if (inline.url.isNotBlank() && inline.url != inline.label) {
                        append(" (").append(inline.url).append(")")
                    }
                }
            }
        }
    }
}
