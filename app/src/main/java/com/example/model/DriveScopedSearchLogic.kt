package com.example.model

import java.util.Locale

/**
 * Architectural search-scope mode separating filename metadata search (Free tier boundary)
 * from filename + Drive body fullText search (Pro tier boundary).
 * Note: Entitlement gating itself is NOT enforced in Phase 2.
 */
enum class NoteSearchScopeMode {
    FILENAME_ONLY,
    FILENAME_AND_BODY
}

data class ScopedDriveSearchHit(
    val note: NoteItem,
    val v2Meta: DriveEntryMetaV2,
    val locationLabel: String,
    val matchedByBodyFullText: Boolean
)

/**
 * Scoped search operating STRICTLY over files LinkPlan knows about under `drive.file`:
 * - Managed files inside LinkPlan's own Drive folder tree (`DriveEntryKind.MANAGED_FILE`)
 * - Files imported via Google Picker (`DriveEntryKind.IMPORTED_FILE`)
 *
 * Strictly excludes:
 * - Unknown Drive file IDs (even if returned by Drive `files.list` / `fullText`)
 * - Folder records
 * - Legacy pre-Phase-2 auto-synced Drive notes
 */
object DriveScopedSearchLogic {

    fun buildSearchableFileIds(allNotes: List<NoteItem>): Set<String> =
        allNotes.asSequence()
            .filter { DriveMetaCodec.isV2File(it) }
            .mapNotNull { it.gwsFileId?.trim()?.takeIf { id -> id.isNotEmpty() } }
            .toSet()

    fun searchKnownItems(
        allNotes: List<NoteItem>,
        query: String,
        filterCategory: NoteFilterCategory,
        mode: NoteSearchScopeMode,
        driveFullTextMatchedFileIds: Set<String> = emptySet(),
        foldersById: Map<String, ManagedFolderNode> = emptyMap(),
        rootFolderId: String? = null
    ): List<ScopedDriveSearchHit> {
        val q = query.trim().lowercase(Locale.ROOT)
        val candidates = allNotes.mapNotNull { note ->
            if (!DriveMetaCodec.isV2File(note)) return@mapNotNull null
            val meta = note.v2Meta ?: return@mapNotNull null
            if (!filterCategory.matches(note.noteFormat)) return@mapNotNull null
            note to meta
        }

        val knownIds = candidates.mapNotNull { it.first.gwsFileId }.toSet()
        val allowedBodyHitIds = if (mode == NoteSearchScopeMode.FILENAME_AND_BODY && q.isNotEmpty()) {
            driveFullTextMatchedFileIds.intersect(knownIds)
        } else {
            emptySet()
        }

        return candidates.mapNotNull { (note, meta) ->
            val locationLabel = when (meta.kind) {
                DriveEntryKind.IMPORTED_FILE -> "取り込んだ資料"
                DriveEntryKind.MANAGED_FILE -> DriveFolderTreeLogic.formatFolderPath(
                    rootFolderId = rootFolderId.orEmpty(),
                    folderId = meta.parentFolderId,
                    foldersById = foldersById
                )
                DriveEntryKind.FOLDER -> DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
            }

            if (q.isEmpty()) {
                return@mapNotNull ScopedDriveSearchHit(
                    note = note,
                    v2Meta = meta,
                    locationLabel = locationLabel,
                    matchedByBodyFullText = false
                )
            }

            val matchesFilenameOrLocation = note.title.lowercase(Locale.ROOT).contains(q) ||
                note.tags.any { it.lowercase(Locale.ROOT).contains(q) } ||
                locationLabel.lowercase(Locale.ROOT).contains(q)

            val fileId = note.gwsFileId
            val matchesBody = mode == NoteSearchScopeMode.FILENAME_AND_BODY &&
                fileId != null &&
                fileId in allowedBodyHitIds

            if (!matchesFilenameOrLocation && !matchesBody) return@mapNotNull null

            ScopedDriveSearchHit(
                note = note,
                v2Meta = meta,
                locationLabel = locationLabel,
                matchedByBodyFullText = !matchesFilenameOrLocation && matchesBody
            )
        }.sortedWith(
            compareByDescending<ScopedDriveSearchHit> { it.note.pinned }
                .thenByDescending { it.v2Meta.modifiedEpochMillis ?: 0L }
                .thenBy { it.note.title.lowercase(Locale.ROOT) }
        )
    }
}
