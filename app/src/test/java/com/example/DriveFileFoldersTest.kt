package com.example

import com.example.data.NoteMetadataPersistence
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.DrivePickerParser
import com.example.data.gws.DrivePickerUriParseResult
import com.example.data.gws.GoogleDriveApi
import com.example.data.gws.GwsDriveFileDto
import com.example.data.gws.GwsDriveFilesResponse
import com.example.data.gws.InMemoryLinkPlanRootFolderStore
import com.example.data.gws.LinkPlanDriveRepository
import com.example.data.gws.NoteBodyLoadState
import com.example.model.BoardStepStatus
import com.example.model.CalendarDisplayCache
import com.example.model.DriveAccessState
import com.example.model.DriveCreationBoardReducer
import com.example.model.DriveCreationPendingFile
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveEntryMetaV2
import com.example.model.DriveFileMeta
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveMetaCodec
import com.example.model.DriveScopedSearchLogic
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.FolderCreateAttribute
import com.example.model.FolderMoveCheck
import com.example.model.FolderValidationResult
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.PhotoPdfPageDraft
import com.example.model.RootFolderStatus
import com.example.model.SyncSource
import com.example.viewmodel.WorkspaceSnapshot
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

private class FakeNoteMetadataPersistence : NoteMetadataPersistence {
    val savedNotes = linkedMapOf<String, NoteItem>()
    val deletedNoteIds = mutableListOf<String>()

    override suspend fun saveNote(userId: String, note: NoteItem, createWithExplicitId: Boolean): Result<String> {
        val clean = when (val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(note)) {
            is com.example.model.FirestoreNoteWriteDecision.Allow -> decision.note
            is com.example.model.FirestoreNoteWriteDecision.RejectLegacyDriveNote -> {
                return Result.failure(IllegalStateException(decision.reason))
            }
        }
        val id = clean.id.ifBlank { "auto_${savedNotes.size + 1}" }
        savedNotes[id] = clean.copy(id = id)
        return Result.success(id)
    }

    override suspend fun deleteNote(userId: String, noteId: String): Result<Unit> {
        savedNotes.remove(noteId)
        deletedNoteIds += noteId
        return Result.success(Unit)
    }

    override suspend fun applyNotesDiffBatch(
        userId: String,
        upserts: List<Pair<NoteItem, Boolean>>,
        deleteIds: List<String>
    ): Result<Int> {
        var count = 0
        for ((n, _) in upserts) {
            val clean = when (val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(n)) {
                is com.example.model.FirestoreNoteWriteDecision.Allow -> decision.note
                is com.example.model.FirestoreNoteWriteDecision.RejectLegacyDriveNote -> continue
            }
            val id = clean.id.ifBlank { "auto_${savedNotes.size + 1}" }
            savedNotes[id] = clean.copy(id = id)
            count++
        }
        deleteIds.forEach {
            deleteNote(userId, it)
            count++
        }
        return Result.success(count)
    }
}

private class FakeGoogleDriveApi : GoogleDriveApi {
    val filesById = linkedMapOf<String, GwsDriveFileDto>()
    val exportedHtmlById = linkedMapOf<String, String>()
    val mediaById = linkedMapOf<String, String>()
    val httpErrorOnGetById = mutableMapOf<String, Int>()
    var ioErrorOnExport = false
    var updateMetadataCalls = 0
    var trashedIds = mutableListOf<String>()
    var moveCalls = mutableListOf<Triple<String, String?, String?>>()
    private var nextId = 1

    private fun httpErr(code: Int): HttpException =
        HttpException(Response.error<String>(code, "{\"error\":{\"code\":$code}}".toResponseBody("application/json".toMediaType())))

    override suspend fun listFiles(authHeader: String, query: String, fields: String, orderBy: String, pageSize: Int, pageToken: String?): GwsDriveFilesResponse {
        val list = if (query.contains("linkplanRole") && query.contains("root")) {
            filesById.values.filter {
                it.trashed != true &&
                    it.mimeType == NoteFormat.GOOGLE_FOLDER_MIME &&
                    it.appProperties?.get("linkplanRole") == "root"
            }
        } else {
            emptyList()
        }
        return GwsDriveFilesResponse(files = list)
    }

    override suspend fun getFileMetadata(authHeader: String, fileId: String, fields: String): GwsDriveFileDto {
        httpErrorOnGetById[fileId]?.let { throw httpErr(it) }
        return filesById[fileId] ?: throw httpErr(404)
    }

    override suspend fun createMetadataFile(authHeader: String, fields: String, metadata: GwsDriveFileDto): GwsDriveFileDto {
        val id = "created_${nextId++}"
        val dto = metadata.copy(id = id, webViewLink = "https://example.test/drive/$id")
        filesById[id] = dto
        return dto
    }

    override suspend fun downloadFileMedia(authHeader: String, fileId: String, alt: String): ResponseBody {
        if (ioErrorOnExport) throw IOException("offline timeout")
        val content = mediaById[fileId] ?: ""
        return content.toResponseBody("text/markdown".toMediaType())
    }

    override suspend fun exportGoogleDoc(authHeader: String, fileId: String, mimeType: String): ResponseBody {
        if (ioErrorOnExport) throw IOException("offline timeout")
        val content = exportedHtmlById[fileId] ?: "<p>Default</p>"
        return content.toResponseBody("text/html".toMediaType())
    }

    override suspend fun createMultipartFile(authHeader: String, uploadType: String, fields: String, body: RequestBody): GwsDriveFileDto {
        val id = "created_body_${nextId++}"
        val dto = GwsDriveFileDto(id = id, name = "SampleNote", mimeType = NoteFormat.GOOGLE_DOC_MIME, webViewLink = "https://example.test/$id")
        filesById[id] = dto
        return dto
    }

    override suspend fun updateMultipartFile(authHeader: String, fileId: String, uploadType: String, fields: String, body: RequestBody): GwsDriveFileDto {
        return filesById[fileId] ?: throw httpErr(404)
    }

    override suspend fun updateFileMetadata(authHeader: String, fileId: String, addParents: String?, removeParents: String?, fields: String, metadata: GwsDriveFileDto): GwsDriveFileDto {
        updateMetadataCalls++
        if (metadata.trashed == true) trashedIds += fileId
        if (addParents != null || removeParents != null) moveCalls += Triple(fileId, addParents, removeParents)
        val cur = filesById[fileId] ?: throw httpErr(404)
        val updated = cur.copy(
            name = metadata.name ?: cur.name,
            trashed = metadata.trashed ?: cur.trashed,
            parents = if (addParents != null) listOf(addParents) else cur.parents
        )
        filesById[fileId] = updated
        return updated
    }
}

class DriveFileFoldersTest {

    private fun folderNote(docId: String, folderId: String, name: String, parentId: String): NoteItem =
        NoteItem(
            id = docId,
            userId = "u1",
            title = name,
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.FOLDER, parentFolderId = parentId)),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = folderId,
            gwsMimeType = NoteFormat.GOOGLE_FOLDER_MIME
        )

    private fun fileNote(
        docId: String,
        fileId: String,
        title: String,
        mime: String,
        kind: DriveEntryKind = DriveEntryKind.MANAGED_FILE,
        parentId: String? = "root_1",
        modifiedMs: Long = 1_760_000_000_000L
    ): NoteItem = NoteItem(
        id = docId,
        userId = "u1",
        title = title,
        content = DriveMetaCodec.encode(
            DriveEntryMetaV2(kind = kind, parentFolderId = parentId, modifiedEpochMillis = modifiedMs)
        ),
        syncSource = SyncSource.GWS_DRIVE.wireValue,
        gwsFileId = fileId,
        gwsMimeType = mime
    )

    @Test
    fun folderHierarchy_breadcrumbsValidationAndCyclePreventionWorkCleanly() {
        val notes = listOf(
            folderNote("d_work", "fld_work", "仕事", "root_1"),
            folderNote("d_proj", "fld_proj", "企画", "fld_work"),
            folderNote("d_personal", "fld_personal", "私用", "root_1")
        )
        val foldersById = DriveFolderTreeLogic.buildFoldersById(notes)
        val crumbs = DriveFolderTreeLogic.buildBreadcrumb("root_1", currentFolderId = "fld_proj", foldersById = foldersById)
        assertEquals(listOf("LinkPlan", "仕事", "企画"), crumbs.map { it.name })

        assertTrue(DriveFolderTreeLogic.validateFolderName("A/B", emptyList()) is FolderValidationResult.Invalid)
        assertTrue(DriveFolderTreeLogic.validateFolderName("仕事", listOf("仕事")) is FolderValidationResult.Invalid)
        assertTrue(DriveFolderTreeLogic.validateFolderName("企画2", listOf("仕事")) is FolderValidationResult.Valid)

        // Move folder: reject root, self, current parent, and own descendant (cycle); allow uncle/root
        assertTrue(DriveFolderTreeLogic.canMoveFolder("root_1", "fld_personal", "root_1", foldersById) is FolderMoveCheck.Rejected)
        assertTrue(DriveFolderTreeLogic.canMoveFolder("fld_work", "fld_work", "root_1", foldersById) is FolderMoveCheck.Rejected)
        assertTrue(DriveFolderTreeLogic.canMoveFolder("fld_work", "root_1", "root_1", foldersById) is FolderMoveCheck.Rejected)
        assertTrue(DriveFolderTreeLogic.canMoveFolder("fld_work", "fld_proj", "root_1", foldersById) is FolderMoveCheck.Rejected)
        assertTrue(DriveFolderTreeLogic.canMoveFolder("fld_work", "fld_personal", "root_1", foldersById) is FolderMoveCheck.Allowed)
        assertTrue(DriveFolderTreeLogic.canMoveFolder("fld_proj", "root_1", "root_1", foldersById) is FolderMoveCheck.Allowed)

        val imported = fileNote("d_imp", "f_imp", "取り込み.pdf", NoteFormat.PDF_MIME, kind = DriveEntryKind.IMPORTED_FILE, parentId = null)
        assertTrue(DriveFolderTreeLogic.canMoveFile(imported, "fld_work", "root_1", foldersById) is FolderMoveCheck.Rejected)
    }

    @Test
    fun attributeClassificationAndSwipeFilterSupportFileAndPreserveLocationSeparation() {
        assertEquals(NoteFormat.DOCUMENT, NoteFormat.fromMimeType(NoteFormat.GOOGLE_DOC_MIME, "企画書"))
        assertEquals(NoteFormat.MARKDOWN, NoteFormat.fromMimeType(null, "readme.md"))
        assertEquals(NoteFormat.PDF, NoteFormat.fromMimeType(null, "sample.pdf"))
        assertEquals(NoteFormat.IMAGE, NoteFormat.fromMimeType("image/png", "diagram.png"))
        assertEquals(NoteFormat.FILE, NoteFormat.fromMimeType("application/zip", "archive.zip"))

        val f1 = fileNote("d1", "f1", "memo.md", NoteFormat.MARKDOWN_MIME, parentId = "fld_work", modifiedMs = 1_760_000_002_000L)
        val f2 = fileNote("d2", "f2", "archive.zip", "application/zip", parentId = "fld_work", modifiedMs = 1_760_000_001_000L)
        assertEquals(listOf("d1", "d2"), DriveFolderTreeLogic.listDirectChildren("fld_work", listOf(f1, f2), NoteFilterCategory.ALL).files.map { it.id })
        assertEquals(listOf("d2"), DriveFolderTreeLogic.listDirectChildren("fld_work", listOf(f1, f2), NoteFilterCategory.FILE).files.map { it.id })
    }

    @Test
    fun rootFolderLifecycle_recoversOnlyExplicitlyWhenStoredRootMissingOrTrashed() = runTest {
        val store = InMemoryLinkPlanRootFolderStore()
        val api = FakeGoogleDriveApi()
        val persistence = FakeNoteMetadataPersistence()
        val repo = LinkPlanDriveRepository(persistence, store, api)

        // First setup creates root
        val initial = repo.ensureOrVerifyRootFolder("u1", "tok")
        assertTrue(initial is RootFolderStatus.Ready)
        val firstRootId = (initial as RootFolderStatus.Ready).rootFolderId

        // Mark trashed on Drive -> MUST enter MissingNeedsRecovery instead of silently recreating
        api.filesById[firstRootId] = api.filesById[firstRootId]!!.copy(trashed = true)
        val missingStatus = repo.ensureOrVerifyRootFolder("u1", "tok")
        assertTrue(missingStatus is RootFolderStatus.MissingNeedsRecovery)
        assertEquals(firstRootId, store.getRootFolderId("u1"))

        // Explicit recovery creates a brand-new root
        val recovered = repo.recreateRootFolderForRecovery("u1", "tok").getOrThrow()
        assertTrue(recovered.rootFolderId != firstRootId)
        assertEquals(recovered.rootFolderId, store.getRootFolderId("u1"))
    }

    @Test
    fun pickerParserAndNonMovingImport_keepOriginalDriveParentsAndHandleDeletesSafely() = runTest {
        assertEquals(listOf("a", "b"), DrivePickerParser.parsePickedFileIds(" a, b , a "))
        val parsed = DrivePickerParser.parsePickedFileIdsFromRedirectUri("https://example.test/cb?picked_file_ids=f1,f2")
        assertEquals(DrivePickerUriParseResult.Picked(listOf("f1", "f2")), parsed)
        assertEquals(
            DrivePickerUriParseResult.Error("access_denied"),
            DrivePickerParser.parsePickedFileIdsFromRedirectUri("https://example.test/cb#error=access_denied")
        )

        val api = FakeGoogleDriveApi().apply {
            filesById["ext_pdf"] = GwsDriveFileDto(id = "ext_pdf", name = "規約.pdf", mimeType = NoteFormat.PDF_MIME, parents = listOf("user_private_folder"))
            filesById["ext_dir"] = GwsDriveFileDto(id = "ext_dir", name = "除外フォルダ", mimeType = NoteFormat.GOOGLE_FOLDER_MIME)
        }
        val persistence = FakeNoteMetadataPersistence()
        val repo = LinkPlanDriveRepository(persistence, InMemoryLinkPlanRootFolderStore(), api)

        val summary = repo.importPickedFiles("u1", "tok", listOf("ext_pdf", "ext_dir", "forbidden_id"), emptyList()).getOrThrow()
        assertEquals(1, summary.importedNotes.size)
        assertEquals(1, summary.skippedFolders)
        assertEquals(1, summary.failedCount)
        assertEquals(0, api.updateMetadataCalls) // Original file never moved!
        val imported = summary.importedNotes.single()
        assertEquals(DriveEntryKind.IMPORTED_FILE, imported.v2Meta?.kind)
        assertNull(imported.v2Meta?.parentFolderId)

        // Detaching/removing attached imported file NEVER trashes Drive file and keeps tombstone for broken ref
        val attachedLink = EntityLink(id = "lnk_1", sourceType = "EVENT", sourceId = "ev_1", targetType = "NOTE", targetId = imported.id)
        repo.trashEntry("u1", "tok", imported, listOf(imported), listOf(attachedLink)).getOrThrow()
        assertTrue(api.trashedIds.isEmpty())
        assertEquals(DriveAccessState.TRASHED, persistence.savedNotes[imported.id]?.v2Meta?.accessState)

        // Managed file delete while attached trashes on Drive & preserves broken tombstone on attachment
        val managedDoc = fileNote("d_mgr", "mgr_1", "予定資料.pdf", NoteFormat.PDF_MIME, parentId = "root_1")
        api.filesById["mgr_1"] = GwsDriveFileDto(id = "mgr_1", name = "予定資料.pdf", mimeType = NoteFormat.PDF_MIME)
        val mgrLink = EntityLink(id = "lnk_2", sourceType = "TASK", sourceId = "t_1", targetType = "NOTE", targetId = managedDoc.id)
        repo.trashEntry("u1", "tok", managedDoc, listOf(managedDoc), listOf(mgrLink)).getOrThrow()
        assertEquals(listOf("mgr_1"), api.trashedIds)
        assertEquals(DriveAccessState.TRASHED, persistence.savedNotes[managedDoc.id]?.v2Meta?.accessState)
        val snap = WorkspaceSnapshot(tasks = emptyList(), notes = listOf(persistence.savedNotes[managedDoc.id]!!), links = listOf(mgrLink))
        assertTrue(snap.linkedItemsFor(EntityType.TASK, "t_1").single().isBroken)
    }

    @Test
    fun zeroDriveBodyInFirestore_andFailedLockedPreventsEmptyOverwrite() = runTest {
        val legacyRawNote = NoteItem(
            id = "d_leak_legacy",
            title = "会議メモ",
            content = "<p>Secret Body Text</p>",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "doc_legacy_99",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        assertTrue(
            DriveMetaCodec.prepareNoteForFirestoreWrite(legacyRawNote)
                is com.example.model.FirestoreNoteWriteDecision.RejectLegacyDriveNote
        )

        val v2Envelope = DriveMetaCodec.encode(
            DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_1")
        )
        val rawV2WithLeak = NoteItem(
            id = "d_leak",
            title = "会議メモ",
            content = "$v2Envelope<p>Secret Body Text</p>",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "doc_99",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(rawV2WithLeak)
        assertTrue(decision is com.example.model.FirestoreNoteWriteDecision.Allow)
        val sanitized = (decision as com.example.model.FirestoreNoteWriteDecision.Allow).note
        assertTrue(DriveMetaCodec.isEncoded(sanitized.content))
        assertFalse(sanitized.content.contains("Secret Body Text"))

        val api = FakeGoogleDriveApi().apply {
            filesById["doc_99"] = GwsDriveFileDto(id = "doc_99", name = "会議メモ", mimeType = NoteFormat.GOOGLE_DOC_MIME)
            ioErrorOnExport = true
        }
        val persistence = FakeNoteMetadataPersistence()
        val mgr = DriveNoteBodyManager(persistence, api)

        val loadState = mgr.loadNoteBodyFromDrive("u1", "tok", sanitized)
        assertTrue(loadState is NoteBodyLoadState.FailedLocked)
        assertFalse(DriveNoteBodyManager.canSaveBody(loadState, isNewUnsavedNote = false))

        // Saving while FailedLocked MUST fail cleanly instead of overwriting Drive with ""
        val blockedSave = mgr.saveTextNoteToDriveAndFirestore(
            "u1", "tok", sanitized, "", "root_1", NoteFormat.DOCUMENT, loadState
        )
        assertTrue(blockedSave.isFailure)

        // When online load succeeds, saving pushes body to Drive and stores ONLY v2 metadata in persistence
        api.ioErrorOnExport = false
        api.exportedHtmlById["doc_99"] = "<p>既存の重要本文</p>"
        val loadedOk = mgr.loadNoteBodyFromDrive("u1", "tok", sanitized)
        assertTrue(loadedOk is NoteBodyLoadState.Loaded)
        val savedOk = mgr.saveTextNoteToDriveAndFirestore(
            "u1", "tok", sanitized, "<p>更新された本文</p>", "root_1", NoteFormat.DOCUMENT, loadedOk
        ).getOrThrow()
        assertFalse(persistence.savedNotes[savedOk.id]!!.content.contains("更新された本文"))
        assertTrue(DriveMetaCodec.isEncoded(persistence.savedNotes[savedOk.id]!!.content))
    }

    @Test
    fun scopedSearchAndLegacyIsolation_ignoreUnknownIdsAndLegacyAutoSyncedNotesNonDestructively() {
        val nowMs = 1_760_000_000_000L
        val folder = folderNote("d_fld", "fld_sub", "設計資料", "root_1")
        val v2Managed = fileNote("d_v2", "f_v2", "工程表.pdf", NoteFormat.PDF_MIME, parentId = "fld_sub", modifiedMs = nowMs - 86_400_000L)
        val v2Imported = fileNote("d_imp", "f_imp", "仕様.md", NoteFormat.MARKDOWN_MIME, kind = DriveEntryKind.IMPORTED_FILE, parentId = null, modifiedMs = nowMs - 86_400_000L)
        val legacySyncNote = NoteItem(
            id = "legacy_sync_1",
            title = "工程表_旧同期",
            content = "<p>旧全文テキスト</p>",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "legacy_gws_id",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        val legacyV1Meta = NoteItem(
            id = "drv_legacy_media",
            title = "old_v1.pdf",
            content = NoteFileMetaCodec.encode(DriveFileMeta(fileSizeBytes = 100L)),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "legacy_pdf_id",
            gwsMimeType = NoteFormat.PDF_MIME
        )
        val all = listOf(folder, v2Managed, v2Imported, legacySyncNote, legacyV1Meta)

        // Direct directory & imported lists exclude legacy notes cleanly without deleting them
        assertEquals(listOf("d_v2"), DriveFolderTreeLogic.listDirectChildren("fld_sub", all).files.map { it.id })
        assertEquals(listOf("d_imp"), DriveFolderTreeLogic.listImportedMaterials(all).map { it.id })

        // Scoped search intersects fullText IDs strictly with known v2 files & ignores unknown/legacy IDs
        val fnameHits = DriveScopedSearchLogic.searchKnownItems(
            all, "本体内語句", NoteFilterCategory.ALL, NoteSearchScopeMode.FILENAME_ONLY,
            driveFullTextMatchedFileIds = setOf("f_imp", "unknown_drive_file_999")
        )
        assertTrue(fnameHits.isEmpty())

        val bodyHits = DriveScopedSearchLogic.searchKnownItems(
            all, "本体内語句", NoteFilterCategory.ALL, NoteSearchScopeMode.FILENAME_AND_BODY,
            driveFullTextMatchedFileIds = setOf("f_imp", "unknown_drive_file_999", "legacy_gws_id"),
            foldersById = DriveFolderTreeLogic.buildFoldersById(all),
            rootFolderId = "root_1"
        )
        assertEquals(listOf("d_imp"), bodyHits.map { it.note.id })
        assertTrue(bodyHits.single().matchedByBodyFullText)

        // Home timeline excludes folders & legacy notes from 7-day note count & keeps v2 files
        val cache = CalendarDisplayCache()
        val dataset = cache.getOrBuildCanonicalDataset(emptyList(), emptyList(), all, emptyList(), emptyList(), null)
        assertEquals(setOf("d_v2", "d_imp"), dataset.notes.map { it.id }.toSet())
        val hub = cache.buildHomeHubModel(dataset, emptyMap(), emptyMap(), nowMillis = nowMs)
        assertEquals("7日更新 2件", hub.bottomSummary.notesSummaryText)
    }

    @Test
    fun fixedBoardStepper_maintainsFixedStepSequenceWithExactlyOneActiveCellExpanded() {
        var board = DriveCreationBoardReducer.openForFolder("root_1", "LinkPlan")
        assertEquals(1, board.buildStepCells().count { it.isExpanded })

        // Pick PDF attribute -> moves to step 1 on same 4-cell fixed board
        board = DriveCreationBoardReducer.selectAttribute(board, FolderCreateAttribute.PDF)
        val cells1 = board.buildStepCells()
        assertEquals(4, cells1.size)
        assertEquals(BoardStepStatus.COMPLETED, cells1[0].status)
        assertEquals(BoardStepStatus.ACTIVE, cells1[1].status)
        assertEquals(BoardStepStatus.UPCOMING, cells1[2].status)
        assertEquals(BoardStepStatus.UPCOMING, cells1[3].status)
        assertEquals(1, cells1.count { it.isExpanded })

        // Pick multiple photos & reorder -> advances to step 2 (order confirmation)
        board = DriveCreationBoardReducer.onPhotoPdfPagesAdded(
            board,
            listOf(
                PhotoPdfPageDraft("p1", "content://1", "a.jpg"),
                PhotoPdfPageDraft("p2", "content://2", "b.jpg")
            )
        )
        board = DriveCreationBoardReducer.reorderPhotoPage(board, 0, 1)
        assertEquals(listOf("p2", "p1"), board.photoPdfPages.map { it.pageId })
        assertEquals(2, board.activeStepIndex)
        assertEquals(1, board.buildStepCells().count { it.isExpanded })

        // Proceed to step 3 (save step), then jump back to completed step 1 without losing board layout
        board = DriveCreationBoardReducer.proceedToFinalSaveStep(board)
        assertEquals(3, board.activeStepIndex)
        assertEquals(1, board.buildStepCells().count { it.isExpanded })

        board = DriveCreationBoardReducer.jumpToCompletedStep(board, 1)
        assertEquals(1, board.activeStepIndex)
        assertEquals(4, board.buildStepCells().size)
        assertEquals(1, board.buildStepCells().count { it.isExpanded })

        // Memo-to-PDF starts cleanly at step 2 with memo preselected and editable .pdf output name
        val memoBoard = DriveCreationBoardReducer.openForMemoToPdf("fld_w", "LinkPlan / 仕事", "n1", "会議メモ")
        assertEquals(2, memoBoard.activeStepIndex)
        assertEquals("会議メモ.pdf", memoBoard.editableOutputName)
        assertEquals(1, memoBoard.buildStepCells().count { it.isExpanded })

        // Scan-to-PDF lands at step 2 on same 4-cell board
        val scanBoard = DriveCreationBoardReducer.onScannedPdfReady(
            DriveCreationBoardReducer.selectAttribute(board, FolderCreateAttribute.PDF),
            DriveCreationPendingFile("s1", "content://scan", "scan.pdf", NoteFormat.PDF_MIME),
            pageCount = 4
        )
        assertEquals(2, scanBoard.activeStepIndex)
        assertEquals(1, scanBoard.buildStepCells().count { it.isExpanded })
    }
}
