package com.example.model

import java.util.Locale

data class ManagedFolderNode(
    val driveFolderId: String,
    val noteDocId: String,
    val name: String,
    val parentFolderId: String?,
    val modifiedEpochMillis: Long = 0L,
    val accessState: DriveAccessState = DriveAccessState.OK
)

data class DriveBreadcrumbSegment(
    val folderId: String,
    val name: String
)

sealed interface RootFolderStatus {
    data object NotConnected : RootFolderStatus
    data object Checking : RootFolderStatus
    data class Ready(
        val rootFolderId: String,
        val rootName: String = DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
    ) : RootFolderStatus

    data class MissingNeedsRecovery(
        val previousRootFolderId: String?,
        val reason: String
    ) : RootFolderStatus

    data class AuthExpired(val message: String) : RootFolderStatus
    data class OfflineOrError(val message: String) : RootFolderStatus
}

sealed interface FolderValidationResult {
    data class Valid(val normalizedName: String) : FolderValidationResult
    data class Invalid(val message: String) : FolderValidationResult
}

sealed interface FolderMoveCheck {
    data object Allowed : FolderMoveCheck
    data class Rejected(val reason: String) : FolderMoveCheck
}

data class FolderDirectoryListing(
    val subfolders: List<NoteItem>,
    val files: List<NoteItem>
)

data class SubtreeContents(
    val folderIds: Set<String>,
    val folderNotes: List<NoteItem>,
    val fileNotes: List<NoteItem>,
    val attachedReferenceCount: Int
)

/**
 * Pure domain logic for LinkPlan's `drive.file` folder hierarchy:
 * - Breadcrumb computation with cycle protection
 * - Folder naming validation & duplicate check
 * - Move validation with cycle prevention (root/self/descendant rejection)
 * - Directory & Imported Materials filtering (strictly ignoring legacy non-v2 notes)
 * - Subtree attachment impact counting before deletion
 */
object DriveFolderTreeLogic {
    const val LINKPLAN_ROOT_FOLDER_NAME = "LinkPlan"
    const val APP_PROP_ROLE = "linkplanRole"
    const val APP_PROP_SCHEMA = "linkplanSchema"
    const val ROLE_ROOT = "root"
    const val ROLE_FOLDER = "folder"
    const val ROLE_FILE = "file"

    fun buildFoldersById(allNotes: List<NoteItem>): Map<String, ManagedFolderNode> {
        val map = LinkedHashMap<String, ManagedFolderNode>()
        for (note in allNotes) {
            val meta = note.v2Meta ?: continue
            val folderId = note.gwsFileId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (meta.kind != DriveEntryKind.FOLDER || !meta.isActiveInListing) continue
            map[folderId] = ManagedFolderNode(
                driveFolderId = folderId,
                noteDocId = note.id,
                name = note.title.ifBlank { "名称未設定フォルダ" },
                parentFolderId = meta.parentFolderId,
                modifiedEpochMillis = meta.modifiedEpochMillis ?: 0L,
                accessState = meta.accessState
            )
        }
        return map
    }

    fun buildBreadcrumb(
        rootFolderId: String,
        rootName: String = LINKPLAN_ROOT_FOLDER_NAME,
        currentFolderId: String,
        foldersById: Map<String, ManagedFolderNode>
    ): List<DriveBreadcrumbSegment> {
        if (rootFolderId.isBlank()) {
            return listOf(DriveBreadcrumbSegment("", rootName))
        }
        if (currentFolderId.isBlank() || currentFolderId == rootFolderId) {
            return listOf(DriveBreadcrumbSegment(rootFolderId, rootName))
        }
        val chain = mutableListOf<DriveBreadcrumbSegment>()
        val visited = HashSet<String>()
        var cursor: String? = currentFolderId
        var steps = 0
        while (!cursor.isNullOrBlank() && cursor != rootFolderId && visited.add(cursor) && steps < 64) {
            val node = foldersById[cursor] ?: break
            chain += DriveBreadcrumbSegment(node.driveFolderId, node.name)
            cursor = node.parentFolderId
            steps++
        }
        val rootSeg = DriveBreadcrumbSegment(rootFolderId, rootName)
        return listOf(rootSeg) + chain.asReversed()
    }

    fun formatFolderPath(
        rootFolderId: String,
        rootName: String = LINKPLAN_ROOT_FOLDER_NAME,
        folderId: String?,
        foldersById: Map<String, ManagedFolderNode>
    ): String {
        if (rootFolderId.isBlank() || folderId.isNullOrBlank() || folderId == rootFolderId) {
            return rootName
        }
        val segs = buildBreadcrumb(rootFolderId, rootName, folderId, foldersById)
        return segs.joinToString(" / ") { it.name }
    }

    fun validateFolderName(
        rawName: String,
        siblingFolderNames: Collection<String>,
        selfCurrentName: String? = null
    ): FolderValidationResult {
        val cleaned = rawName.trim()
        if (cleaned.isEmpty()) {
            return FolderValidationResult.Invalid("フォルダ名を入力してください。")
        }
        if (cleaned.length > 120) {
            return FolderValidationResult.Invalid("フォルダ名は120文字以内で入力してください。")
        }
        if (cleaned.any { it == '/' || it == '\\' || it.code < 32 }) {
            return FolderValidationResult.Invalid("フォルダ名に「/」「\\」や改行は使えません。")
        }
        val dup = siblingFolderNames.any { existing ->
            val trimmedExisting = existing.trim()
            trimmedExisting.equals(cleaned, ignoreCase = true) &&
                !trimmedExisting.equals(selfCurrentName?.trim(), ignoreCase = true)
        }
        if (dup) {
            return FolderValidationResult.Invalid("同じ名前のフォルダがすでに存在します。")
        }
        return FolderValidationResult.Valid(cleaned)
    }

    fun canMoveFolder(
        folderId: String,
        targetParentId: String,
        rootFolderId: String,
        foldersById: Map<String, ManagedFolderNode>
    ): FolderMoveCheck {
        if (folderId.isBlank() || rootFolderId.isBlank()) {
            return FolderMoveCheck.Rejected("移動対象またはルートフォルダが不正です。")
        }
        if (folderId == rootFolderId) {
            return FolderMoveCheck.Rejected("LinkPlanルートフォルダ自体は移動できません。")
        }
        if (targetParentId.isBlank()) {
            return FolderMoveCheck.Rejected("移動先フォルダを指定してください。")
        }
        if (folderId == targetParentId) {
            return FolderMoveCheck.Rejected("同じフォルダの中には移動できません。")
        }
        val currentNode = foldersById[folderId]
        if (currentNode != null && currentNode.parentFolderId == targetParentId) {
            return FolderMoveCheck.Rejected("すでにこのフォルダ内にあります。")
        }
        if (targetParentId != rootFolderId && targetParentId !in foldersById) {
            return FolderMoveCheck.Rejected("移動先フォルダが見つかりません。")
        }
        // Walk ancestors of targetParentId; if folderId appears, moving would create a cycle
        val visited = HashSet<String>()
        var cursor: String? = targetParentId
        while (!cursor.isNullOrBlank() && cursor != rootFolderId && visited.add(cursor)) {
            if (cursor == folderId) {
                return FolderMoveCheck.Rejected("自身の配下フォルダには移動できません。")
            }
            cursor = foldersById[cursor]?.parentFolderId
        }
        return FolderMoveCheck.Allowed
    }

    fun canMoveFile(
        fileNote: NoteItem,
        targetParentId: String,
        rootFolderId: String,
        foldersById: Map<String, ManagedFolderNode>
    ): FolderMoveCheck {
        val meta = fileNote.v2Meta
            ?: return FolderMoveCheck.Rejected("旧データは移動対象外です。")
        if (meta.kind != DriveEntryKind.MANAGED_FILE) {
            return FolderMoveCheck.Rejected("取り込んだ資料は元のDrive保存場所から移動しません。")
        }
        if (targetParentId != rootFolderId && targetParentId !in foldersById) {
            return FolderMoveCheck.Rejected("移動先フォルダが見つかりません。")
        }
        if (meta.parentFolderId == targetParentId) {
            return FolderMoveCheck.Rejected("すでにこのフォルダ内にあります。")
        }
        return FolderMoveCheck.Allowed
    }

    fun listDirectChildren(
        parentFolderId: String,
        allNotes: List<NoteItem>,
        filterCategory: NoteFilterCategory = NoteFilterCategory.ALL
    ): FolderDirectoryListing {
        if (parentFolderId.isBlank()) {
            return FolderDirectoryListing(emptyList(), emptyList())
        }
        val subfolders = mutableListOf<NoteItem>()
        val files = mutableListOf<NoteItem>()

        for (note in allNotes) {
            val meta = note.v2Meta ?: continue
            if (!meta.isActiveInListing) continue
            if (note.gwsFileId.isNullOrBlank()) continue
            if (meta.parentFolderId != parentFolderId) continue

            when (meta.kind) {
                DriveEntryKind.FOLDER -> {
                    subfolders += note
                }
                DriveEntryKind.MANAGED_FILE -> {
                    if (filterCategory.matches(note.noteFormat)) {
                        files += note
                    }
                }
                DriveEntryKind.IMPORTED_FILE -> Unit
            }
        }

        return FolderDirectoryListing(
            subfolders = subfolders.sortedBy { it.title.lowercase(Locale.ROOT) },
            files = files.sortedWith(
                compareByDescending<NoteItem> { it.pinned }
                    .thenByDescending { it.v2Meta?.modifiedEpochMillis ?: 0L }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
            )
        )
    }

    fun listImportedMaterials(
        allNotes: List<NoteItem>,
        filterCategory: NoteFilterCategory = NoteFilterCategory.ALL
    ): List<NoteItem> {
        return allNotes.filter { note ->
            val meta = note.v2Meta ?: return@filter false
            meta.kind == DriveEntryKind.IMPORTED_FILE &&
                meta.isActiveInListing &&
                !note.gwsFileId.isNullOrBlank() &&
                filterCategory.matches(note.noteFormat)
        }.sortedWith(
            compareByDescending<NoteItem> { it.pinned }
                .thenByDescending { it.v2Meta?.modifiedEpochMillis ?: 0L }
                .thenBy { it.title.lowercase(Locale.ROOT) }
        )
    }

    fun collectSubtree(
        folderId: String,
        allNotes: List<NoteItem>,
        links: List<EntityLink>
    ): SubtreeContents {
        val foldersById = buildFoldersById(allNotes)
        val queue = ArrayDeque<String>()
        val collectedFolderIds = LinkedHashSet<String>()
        queue.add(folderId)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!collectedFolderIds.add(current)) continue
            foldersById.values
                .filter { it.parentFolderId == current }
                .forEach { child -> queue.add(child.driveFolderId) }
        }

        val folderNotes = allNotes.filter { note ->
            val meta = note.v2Meta ?: return@filter false
            meta.kind == DriveEntryKind.FOLDER && note.gwsFileId in collectedFolderIds
        }
        val fileNotes = allNotes.filter { note ->
            val meta = note.v2Meta ?: return@filter false
            meta.kind == DriveEntryKind.MANAGED_FILE &&
                meta.isActiveInListing &&
                meta.parentFolderId in collectedFolderIds
        }
        val fileNoteIds = fileNotes.map { it.id }.toSet()
        val refCount = links.count { link ->
            (link.sourceType == EntityType.NOTE.wireValue && link.sourceId in fileNoteIds) ||
                (link.targetType == EntityType.NOTE.wireValue && link.targetId in fileNoteIds)
        }
        return SubtreeContents(
            folderIds = collectedFolderIds,
            folderNotes = folderNotes,
            fileNotes = fileNotes,
            attachedReferenceCount = refCount
        )
    }
}
