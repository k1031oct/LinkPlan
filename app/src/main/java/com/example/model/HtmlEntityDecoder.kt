package com.example.model

/**
 * Single canonical HTML character-reference decoder and safe legacy Drive Document repair utility.
 *
 * Design guarantees:
 * 1. Strictly single-pass: each `&...;` entity in the input is decoded at most once, so
 *    strings like `&amp;lt;` become `&lt;` (NEVER `<`) and `&amp;amp;` becomes `&amp;`.
 * 2. Supports decimal numeric (`&#12473;`), hexadecimal numeric (`&#x30B9;` / `&#X30B9;`),
 *    including supplementary Unicode planes, and standard named HTML entities.
 * 3. Legacy stored/cached repair is strictly scoped to `SyncSource.GWS_DRIVE` Google Docs
 *    (`NoteFormat.DOCUMENT`) to avoid altering intentional user-authored plain text or Markdown.
 */
object HtmlEntityDecoder {

    private val ENTITY_REGEX = Regex("&(?:#([0-9]{1,7})|#[xX]([0-9a-fA-F]{1,6})|([a-zA-Z][a-zA-Z0-9]{1,31}));")

    // Matches LinkPlan v5-v9's double-escaped numeric artifact `<p>&amp;#12473;</p>` or raw `&#12473;`
    // ONLY used during scoped Drive DOCUMENT repair.
    private val LEGACY_DOUBLE_ESCAPED_NUMERIC_REGEX =
        Regex("&amp;(#([0-9]{1,7})|#[xX]([0-9a-fA-F]{1,6}));")

    private val RAW_NUMERIC_ENTITY_REGEX =
        Regex("&(?:#([0-9]{1,7})|#[xX]([0-9a-fA-F]{1,6}));")

    private val NAMED_ENTITIES: Map<String, String> = mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "ensp" to " ",
        "emsp" to " ",
        "thinsp" to " ",
        "shy" to "",
        "ndash" to "–",
        "mdash" to "—",
        "minus" to "−",
        "lsquo" to "‘",
        "rsquo" to "’",
        "sbquo" to "‚",
        "ldquo" to "“",
        "rdquo" to "”",
        "bdquo" to "„",
        "hellip" to "…",
        "bull" to "•",
        "middot" to "·",
        "copy" to "©",
        "reg" to "®",
        "trade" to "™",
        "deg" to "°",
        "plusmn" to "±",
        "times" to "×",
        "divide" to "÷",
        "yen" to "¥",
        "euro" to "€",
        "pound" to "£",
        "cent" to "¢",
        "sect" to "§",
        "para" to "¶",
        "laquo" to "«",
        "raquo" to "»",
        "lsaquo" to "‹",
        "rsaquo" to "›",
        "larr" to "←",
        "rarr" to "→",
        "uarr" to "↑",
        "darr" to "↓",
        "harr" to "↔",
        "lArr" to "⇐",
        "rArr" to "⇒",
        "hArr" to "⇔",
        "hearts" to "♥",
        "spades" to "♠",
        "clubs" to "♣",
        "diams" to "♦",
        "check" to "✓",
        "cross" to "✗",
        "permil" to "‰",
        "prime" to "′",
        "Prime" to "″",
        "sup1" to "¹",
        "sup2" to "²",
        "sup3" to "³",
        "frac12" to "½",
        "frac14" to "¼",
        "frac34" to "¾",
        "iexcl" to "¡",
        "iquest" to "¿",
        "ne" to "≠",
        "le" to "≤",
        "ge" to "≥",
        "asymp" to "≈",
        "infin" to "∞"
    )

    /**
     * Decodes HTML character references in [input] in a strict single pass.
     * Unknown or out-of-range references are preserved verbatim.
     */
    fun decodeHtmlEntitiesOnce(input: String): String {
        if (input.isEmpty() || !input.contains('&')) return input
        return ENTITY_REGEX.replace(input) { match ->
            val decGroup = match.groups[1]?.value
            val hexGroup = match.groups[2]?.value
            val namedGroup = match.groups[3]?.value
            when {
                decGroup != null -> decodeCodePoint(decGroup, radix = 10) ?: match.value
                hexGroup != null -> decodeCodePoint(hexGroup, radix = 16) ?: match.value
                namedGroup != null -> NAMED_ENTITIES[namedGroup] ?: match.value
                else -> match.value
            }
        }
    }

    /**
     * Returns true if [raw] contains un-decoded numeric character references or
     * LinkPlan's legacy double-escaped `&amp;#NNN;` numeric artifacts.
     */
    fun containsEncodedNumericEntity(raw: String?): Boolean {
        if (raw.isNullOrEmpty() || !raw.contains('&')) return false
        return LEGACY_DOUBLE_ESCAPED_NUMERIC_REGEX.containsMatchIn(raw) ||
            RAW_NUMERIC_ENTITY_REGEX.containsMatchIn(raw)
    }

    /**
     * Checks quickly if [raw] contains standard HTML structural or inline tags.
     */
    fun looksLikeHtmlFragment(raw: String): Boolean {
        if (!raw.contains('<')) return false
        return raw.contains("<p", ignoreCase = true) ||
            raw.contains("<h", ignoreCase = true) ||
            raw.contains("<ul", ignoreCase = true) ||
            raw.contains("<ol", ignoreCase = true) ||
            raw.contains("<li", ignoreCase = true) ||
            raw.contains("<blockquote", ignoreCase = true) ||
            raw.contains("<pre", ignoreCase = true) ||
            raw.contains("<strong", ignoreCase = true) ||
            raw.contains("<b", ignoreCase = true) ||
            raw.contains("<em", ignoreCase = true) ||
            raw.contains("<i", ignoreCase = true) ||
            raw.contains("<a ", ignoreCase = true) ||
            raw.contains("<html", ignoreCase = true) ||
            raw.contains("<body", ignoreCase = true) ||
            raw.contains("<div", ignoreCase = true) ||
            raw.contains("<span", ignoreCase = true) ||
            raw.contains("<br", ignoreCase = true) ||
            raw.contains("<table", ignoreCase = true)
    }

    /**
     * Repairs persisted/cached Drive Google Doc HTML content that suffered from v5-v9's
     * `fromHtml -> toHtml` pipeline leaving `&#12473;` as `&amp;#12473;`.
     *
     * Strictly limited to Google Docs synced via Google Drive (`syncSource == GWS_DRIVE` and
     * `noteFormat == NoteFormat.DOCUMENT`). Local notes, Markdown, and plain-text notes are returned unchanged.
     */
    fun normalizeDriveNoteOnRead(note: NoteItem): NoteItem {
        if (DriveMetaCodec.isEncoded(note.content)) return note
        if (!note.isSyncedWithGws || note.noteFormat != NoteFormat.DOCUMENT) return note
        val repaired = repairLegacyDriveDocumentHtml(note.content)
        return if (repaired == note.content) note else note.copy(content = repaired)
    }

    /**
     * Normalizes legacy Drive Google Doc content (`DOCUMENT` format only).
     * - Unwraps one level of `&amp;#NNN;` / `&amp;#xHHH;` produced when old sync escaped numeric
     *   entities during `toHtml`, then re-runs `DocumentHtmlCodec.fromHtml -> toHtml` so paragraph/
     *   list/span structure stays intact and `&lt;` / `&amp;` user text is NOT double-decoded.
     * - If raw content had no HTML tags (e.g., plain text fallback containing numeric entities),
     *   decodes HTML entities once.
     */
    fun repairLegacyDriveDocumentHtml(content: String): String {
        if (content.isEmpty() || !content.contains('&')) return content
        val hasDoubleEscapedNumeric = LEGACY_DOUBLE_ESCAPED_NUMERIC_REGEX.containsMatchIn(content)
        val hasRawNumeric = RAW_NUMERIC_ENTITY_REGEX.containsMatchIn(content)
        if (!hasDoubleEscapedNumeric && !hasRawNumeric) return content

        return if (looksLikeHtmlFragment(content)) {
            val unwrappedNumeric = if (hasDoubleEscapedNumeric) {
                LEGACY_DOUBLE_ESCAPED_NUMERIC_REGEX.replace(content) { m -> "&${m.groupValues[1]};" }
            } else {
                content
            }
            val parsed = DocumentHtmlCodec.fromHtml(unwrappedNumeric)
            DocumentHtmlCodec.toHtml(parsed)
        } else {
            decodeHtmlEntitiesOnce(content)
        }
    }

    private fun decodeCodePoint(digits: String, radix: Int): String? {
        val cp = digits.toIntOrNull(radix) ?: return null
        if (cp <= 0 || cp > Character.MAX_CODE_POINT) return null
        if (cp in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code) return null
        // Windows-1252 C1 compatibility (standard HTML5 numeric reference mapping for 0x80..0x9F)
        val resolved = when (cp) {
            0x80 -> 0x20AC
            0x82 -> 0x201A
            0x83 -> 0x0192
            0x84 -> 0x201E
            0x85 -> 0x2026
            0x86 -> 0x2020
            0x87 -> 0x2021
            0x88 -> 0x02C6
            0x89 -> 0x2030
            0x8A -> 0x0160
            0x8B -> 0x2039
            0x8C -> 0x0152
            0x8E -> 0x017D
            0x91 -> 0x2018
            0x92 -> 0x2019
            0x93 -> 0x201C
            0x94 -> 0x201D
            0x95 -> 0x2022
            0x96 -> 0x2013
            0x97 -> 0x2014
            0x98 -> 0x02DC
            0x99 -> 0x2122
            0x9A -> 0x0161
            0x9B -> 0x203A
            0x9C -> 0x0153
            0x9E -> 0x017E
            0x9F -> 0x0178
            else -> cp
        }
        return String(Character.toChars(resolved))
    }
}
