package com.example.model

object NoteDomainLogic {
    /**
     * Moves across the 5 note categories in canonical order:
     * ALL (0) <-> DOCUMENT (1) <-> MARKDOWN (2) <-> PDF (3) <-> IMAGE (4).
     * Clamps cleanly at both ends without wrapping around.
     */
    fun adjacentNoteCategory(current: NoteFilterCategory, step: Int): NoteFilterCategory {
        val items = NoteFilterCategory.entries
        val currentIdx = items.indexOf(current).coerceAtLeast(0)
        val targetIdx = (currentIdx + step).coerceIn(0, items.lastIndex)
        return items[targetIdx]
    }
}
