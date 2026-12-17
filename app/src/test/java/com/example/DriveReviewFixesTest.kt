package com.example

import com.example.data.NoteMetadataPersistence
import com.example.data.gws.DriveNoteBodyManager
import com.example.data.gws.DriveRemoteMapper
import com.example.data.gws.GoogleDriveApi
import com.example.data.gws.GwsDriveFileDto
import com.example.data.gws.GwsDriveFilesResponse
import com.example.data.gws.InMemoryLinkPlanRootFolderStore
import com.example.data.gws.LinkPlanDriveRepository
import com.example.model.DriveAccessState
import com.example.model.DriveEntryKind
import com.example.model.DriveEntryMetaV2
import com.example.model.DriveFileMeta
import com.example.model.DriveMetaCodec
import com.example.model.EntityLink
import com.example.model.FirestoreNoteWriteDecision
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.SyncSource
import com.example.viewmodel.DriveWorkspaceController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.io.IOException

private class ReviewTestPersistence : NoteMetadataPersistence {
    val notes = linkedMapOf<String, NoteItem>()
    val deletedIds = mutableListOf<String>()
    var batchCalls = 0

    override suspend fun saveNote(userId: String, note: NoteItem, createWithExplicitId: Boolean): Result<String> {
        val clean = when (val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(note)) {
            is FirestoreNoteWriteDecision.Allow -> decision.note
            is FirestoreNoteWriteDecision.RejectLegacyDriveNote -> {
                return Result.failure(IllegalStateException(decision.reason))
            }
        }
        val id = clean.id.ifBlank { "auto_${notes.size + 1}" }
        notes[id] = clean.copy(id = id)
        return Result.success(id)
    }

    override suspend fun deleteNote(userId: String, noteId: String): Result<Unit> {
        notes.remove(noteId)
        deletedIds += noteId
        return Result.success(Unit)
    }

    override suspend fun applyNotesDiffBatch(
        userId: String,
        upserts: List<Pair<NoteItem, Boolean>>,
        deleteIds: List<String>
    ): Result<Int> {
        batchCalls++
        var count = 0
        for ((n, _) in upserts) {
            val clean = when (val decision = DriveMetaCodec.prepareNoteForFirestoreWrite(n)) {
                is FirestoreNoteWriteDecision.Allow -> decision.note
                is FirestoreNoteWriteDecision.RejectLegacyDriveNote -> continue
            }
            val id = clean.id.ifBlank { "auto_${notes.size + 1}" }
            notes[id] = clean.copy(id = id)
            count++
        }
        deleteIds.forEach { id ->
            notes.remove(id)
            deletedIds += id
            count++
        }
        return Result.success(count)
    }
}

private class PagedFakeDriveApi(
    private val listHandler: (query: String, pageSize: Int, pageToken: String?) -> GwsDriveFilesResponse
) : GoogleDriveApi {
    val requestedTokens = mutableListOf<String?>()

    override suspend fun listFiles(
        authHeader: String,
        query: String,
        fields: String,
        orderBy: String,
        pageSize: Int,
        pageToken: String?
    ): GwsDriveFilesResponse {
        requestedTokens += pageToken
        return listHandler(query, pageSize, pageToken)
    }

    override suspend fun getFileMetadata(authHeader: String, fileId: String, fields: String): GwsDriveFileDto =
        error("unused in paged test")

    override suspend fun createMetadataFile(authHeader: String, fields: String, metadata: GwsDriveFileDto): GwsDriveFileDto =
        error("unused in paged test")

    override suspend fun downloadFileMedia(authHeader: String, fileId: String, alt: String): ResponseBody =
        "".toResponseBody("text/plain".toMediaType())

    override suspend fun exportGoogleDoc(authHeader: String, fileId: String, mimeType: String): ResponseBody =
        "".toResponseBody("text/html".toMediaType())

    override suspend fun createMultipartFile(authHeader: String, uploadType: String, fields: String, body: RequestBody): GwsDriveFileDto =
        error("unused in paged test")

    override suspend fun updateMultipartFile(authHeader: String, fileId: String, uploadType: String, fields: String, body: RequestBody): GwsDriveFileDto =
        error("unused in paged test")

    override suspend fun updateFileMetadata(
        authHeader: String,
        fileId: String,
        addParents: String?,
        removeParents: String?,
        fields: String,
        metadata: GwsDriveFileDto
    ): GwsDriveFileDto = error("unused in paged test")
}

@OptIn(ExperimentalCoroutinesApi::class)
class DriveReviewFixesTest {

    private fun v2ManagedNote(
        index: Int,
        folderId: String = "fld_big",
        accessState: DriveAccessState = DriveAccessState.OK
    ): NoteItem = NoteItem(
        id = "drv_file_$index",
        userId = "u1",
        title = "sample_$index.pdf",
        content = DriveMetaCodec.encode(
            DriveEntryMetaV2(
                kind = DriveEntryKind.MANAGED_FILE,
                parentFolderId = folderId,
                modifiedEpochMillis = 1_760_000_000_000L,
                accessState = accessState
            )
        ),
        syncSource = SyncSource.GWS_DRIVE.wireValue,
        gwsFileId = "file_$index",
        gwsMimeType = NoteFormat.PDF_MIME
    )

    private fun dto(index: Int, folderId: String = "fld_big"): GwsDriveFileDto =
        GwsDriveFileDto(
            id = "file_$index",
            name = "sample_$index.pdf",
            mimeType = NoteFormat.PDF_MIME,
            parents = listOf(folderId),
            modifiedTime = "2026-10-01T00:00:00Z"
        )

    @Test
    fun folderRefresh_fetchesOver500ItemsAcross6PagesWithoutDeletingOrMarkingMissing() = runTest {
        val total = 550
        val allDtos = (1..total).map { dto(it) }
        val existingNotes = (1..total).map { v2ManagedNote(it) }
        val persistence = ReviewTestPersistence().apply {
            existingNotes.forEach { notes[it.id] = it }
        }
        val api = PagedFakeDriveApi { _, pageSize, token ->
            val offset = token?.toIntOrNull() ?: 0
            val slice = allDtos.drop(offset).take(pageSize)
            val next = if (offset + slice.size < allDtos.size) (offset + slice.size).toString() else null
            GwsDriveFilesResponse(files = slice, nextPageToken = next)
        }
        val repo = LinkPlanDriveRepository(persistence, InMemoryLinkPlanRootFolderStore(), api)

        val result = repo.refreshFolderChildren("u1", "tok", "fld_big", existingNotes, emptyList()).getOrThrow()

        assertEquals(550, result.fetchedCount)
        assertEquals(6, result.pagesFetched)
        assertTrue(result.isListingComplete)
        assertNull(result.warningMessage)
        assertTrue(persistence.deletedIds.isEmpty())
        assertTrue(persistence.notes.values.all { it.v2Meta?.accessState == DriveAccessState.OK })
        assertEquals(550, persistence.notes.size)
    }

    @Test
    fun folderRefresh_reconcilesDisappearancesOnlyWhenMultiPageListingIsComplete() = runTest {
        val remotePage1 = listOf(dto(1))
        val remotePage2 = listOf(dto(2))
        val kept1 = v2ManagedNote(1)
        val kept2 = v2ManagedNote(2)
        val vanishedUnlinked = v2ManagedNote(3)
        val vanishedLinked = v2ManagedNote(4)
        val linkTo4 = EntityLink(id = "l4", sourceType = "EVENT", sourceId = "ev1", targetType = "NOTE", targetId = vanishedLinked.id)
        val existing = listOf(kept1, kept2, vanishedUnlinked, vanishedLinked)
        val persistence = ReviewTestPersistence().apply { existing.forEach { notes[it.id] = it } }
        val api = PagedFakeDriveApi { _, _, token ->
            when (token) {
                null -> GwsDriveFilesResponse(files = remotePage1, nextPageToken = "p2")
                "p2" -> GwsDriveFilesResponse(files = remotePage2, nextPageToken = null)
                else -> error("unexpected token $token")
            }
        }
        val repo = LinkPlanDriveRepository(persistence, InMemoryLinkPlanRootFolderStore(), api)

        val result = repo.refreshFolderChildren("u1", "tok", "fld_big", existing, listOf(linkTo4)).getOrThrow()

        assertTrue(result.isListingComplete)
        assertEquals(2, result.pagesFetched)
        assertEquals(listOf(vanishedUnlinked.id), persistence.deletedIds)
        assertEquals(DriveAccessState.MISSING, persistence.notes[vanishedLinked.id]?.v2Meta?.accessState)
    }

    @Test
    fun folderRefresh_midWayFailureNeverDeletesOrMarksMissingExistingRecords() = runTest {
        val existing = (1..150).map { v2ManagedNote(it) }
        val link = EntityLink(id = "l120", sourceType = "TASK", sourceId = "t1", targetType = "NOTE", targetId = existing[119].id)
        val persistence = ReviewTestPersistence().apply { existing.forEach { notes[it.id] = it } }
        val api = PagedFakeDriveApi { _, _, token ->
            if (token == null) {
                GwsDriveFilesResponse(files = (1..100).map { dto(it) }, nextPageToken = "p2")
            } else {
                throw IOException("network dropped on page 2")
            }
        }
        val repo = LinkPlanDriveRepository(persistence, InMemoryLinkPlanRootFolderStore(), api)

        val result = repo.refreshFolderChildren("u1", "tok", "fld_big", existing, listOf(link))

        assertTrue(result.isFailure)
        assertEquals(0, persistence.batchCalls)
        assertTrue(persistence.deletedIds.isEmpty())
        assertEquals(150, persistence.notes.size)
        assertEquals(DriveAccessState.OK, persistence.notes[existing[119].id]?.v2Meta?.accessState)
    }

    @Test
    fun folderRefresh_incompleteOrLoopingPaginationUpsertsFetchedItemsOnlyAndProtectsUnfetchedRecords() = runTest {
        val existing = (1..300).map { v2ManagedNote(it) }
        val linkTo250 = EntityLink(id = "l250", sourceType = "EVENT", sourceId = "ev2", targetType = "NOTE", targetId = existing[249].id)
        val persistence = ReviewTestPersistence().apply { existing.forEach { notes[it.id] = it } }
        // Remote has 350 items (301..350 are new; 1..100 + 301..302 on pages 1-2; 201..300 unfetched when maxPages=2)
        val api = PagedFakeDriveApi { _, _, token ->
            when (token) {
                null -> GwsDriveFilesResponse(files = (1..100).map { dto(it) }, nextPageToken = "p2")
                "p2" -> GwsDriveFilesResponse(files = (101..198).map { dto(it) } + listOf(dto(301), dto(302)), nextPageToken = "p3")
                else -> error("should have stopped at maxPages=2")
            }
        }
        val repo = LinkPlanDriveRepository(persistence, InMemoryLinkPlanRootFolderStore(), api)

        val capped = repo.refreshFolderChildren(
            userId = "u1",
            accessToken = "tok",
            folderId = "fld_big",
            existingNotes = existing,
            existingLinks = listOf(linkTo250),
            pageSize = 100,
            maxPages = 2
        ).getOrThrow()

        assertFalse(capped.isListingComplete)
        assertEquals(2, capped.pagesFetched)
        assertNotNull(capped.warningMessage)
        assertTrue(persistence.deletedIds.isEmpty())
        assertEquals(DriveAccessState.OK, persistence.notes[existing[249].id]?.v2Meta?.accessState)
        assertTrue(persistence.notes.containsKey("drv_file_300"))
        assertTrue(persistence.notes.values.any { it.gwsFileId == "file_301" })

        // Repeated nextPageToken loop guard must also halt safely with zero deletes/MISSING marks
        val loopPersistence = ReviewTestPersistence().apply { existing.forEach { notes[it.id] = it } }
        val loopingApi = PagedFakeDriveApi { _, _, _ ->
            GwsDriveFilesResponse(files = listOf(dto(1)), nextPageToken = "same_token_loop")
        }
        val loopRepo = LinkPlanDriveRepository(loopPersistence, InMemoryLinkPlanRootFolderStore(), loopingApi)
        val loopRes = loopRepo.refreshFolderChildren("u1", "tok", "fld_big", existing, listOf(linkTo250)).getOrThrow()

        assertFalse(loopRes.isListingComplete)
        assertEquals(2, loopRes.pagesFetched)
        assertTrue(loopPersistence.deletedIds.isEmpty())
        assertEquals(300, loopPersistence.notes.size)
        assertTrue(loopPersistence.notes.values.all { it.v2Meta?.accessState == DriveAccessState.OK })
    }

    @Test
    fun scopedFullTextSearch_followsNextPageTokenPast50ItemsAndExcludesUnknownIds() = runTest {
        val remoteIds = (1..130).map { "remote_$it" }
        val knownIds = setOf("remote_75", "remote_125") // Page 2 (imported) and Page 3 (managed)
        val api = PagedFakeDriveApi { _, pageSize, token ->
            val offset = token?.toIntOrNull() ?: 0
            val slice = remoteIds.drop(offset).take(pageSize).map { GwsDriveFileDto(id = it, name = "$it.pdf") }
            val next = if (offset + slice.size < remoteIds.size) (offset + slice.size).toString() else null
            GwsDriveFilesResponse(files = slice, nextPageToken = next)
        }
        val repo = LinkPlanDriveRepository(ReviewTestPersistence(), InMemoryLinkPlanRootFolderStore(), api)

        val result = repo.queryScopedFullTextIds("tok", "見積条件", knownIds, pageSize = 50, maxPages = 10).getOrThrow()

        assertEquals(setOf("remote_75", "remote_125"), result.matchedIds)
        assertFalse(result.isTruncated)
        assertEquals(3, result.pagesFetched)
        assertEquals(listOf(null, "50", "100"), api.requestedTokens)
    }

    @Test
    fun scopedFullTextSearch_guardsInfiniteTokenLoopAndMarksTruncatedStateInController() = runTest {
        val knownIds = setOf("known_1", "known_99")
        val loopApi = PagedFakeDriveApi { _, _, token ->
            val id = if (token == null) "known_1" else "unknown_x"
            GwsDriveFilesResponse(files = listOf(GwsDriveFileDto(id = id)), nextPageToken = "stuck_tok")
        }
        val loopRepo = LinkPlanDriveRepository(ReviewTestPersistence(), InMemoryLinkPlanRootFolderStore(), loopApi)
        val loopResult = loopRepo.queryScopedFullTextIds("tok", "仕様", knownIds).getOrThrow()

        assertEquals(setOf("known_1"), loopResult.matchedIds)
        assertTrue(loopResult.isTruncated)
        assertEquals(2, loopResult.pagesFetched)

        // Safety cap truncation also marks isTruncated = true and propagates into DriveWorkspaceController state
        val cappedApi = PagedFakeDriveApi { _, _, token ->
            val pageNum = (token?.toIntOrNull() ?: 0) + 1
            GwsDriveFilesResponse(
                files = listOf(GwsDriveFileDto(id = if (pageNum == 1) "known_1" else "unknown_$pageNum")),
                nextPageToken = pageNum.toString()
            )
        }
        val persistence = ReviewTestPersistence()
        val cappedRepo = LinkPlanDriveRepository(persistence, InMemoryLinkPlanRootFolderStore(), cappedApi)
        val cappedResult = cappedRepo.queryScopedFullTextIds("tok", "仕様", knownIds, pageSize = 50, maxPages = 2).getOrThrow()
        assertTrue(cappedResult.isTruncated)
        assertEquals(2, cappedResult.pagesFetched)

        val controller = DriveWorkspaceController(
            currentUserId = "u1",
            driveRepository = cappedRepo,
            noteBodyManager = DriveNoteBodyManager(persistence, cappedApi),
            scope = this,
            getAccessToken = { "tok" },
            onAuthExpired = {},
            onMessage = {}
        )
        val knownNote = v2ManagedNote(1).copy(gwsFileId = "known_1")
        controller.setSearchMode(NoteSearchScopeMode.FILENAME_AND_BODY, listOf(knownNote))
        controller.setSearchQuery("仕様", listOf(knownNote))
        advanceTimeBy(350L)
        runCurrent()
        val settled = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                controller.workspaceState.first { !it.isSearchingFullText && it.isFullTextTruncated }
            }
        }

        assertTrue(settled.isFullTextTruncated)
        assertEquals(setOf("known_1"), settled.fullTextHitIds)

        // Switching back to filename-only resets truncation notice
        controller.setSearchMode(NoteSearchScopeMode.FILENAME_ONLY, listOf(knownNote))
        assertFalse(controller.workspaceState.value.isFullTextTruncated)
    }

    @Test
    fun legacyDriveNotes_areNeverOverwrittenOrConvertedWhileV2StillStripsMixedBody() = runTest {
        val legacyBodyNote = NoteItem(
            id = "legacy_doc_1",
            userId = "u1",
            title = "旧自動同期メモ",
            content = "<p>消してはいけない旧本文コピー</p>",
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "legacy_gws_1",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        val legacyFileMetaContent = NoteFileMetaCodec.encode(
            DriveFileMeta(parentFolderId = "old_dir", fileSizeBytes = 2048L, modifiedEpochMillis = 1_750_000_000_000L)
        )
        val legacyFileMetaNote = NoteItem(
            id = "drv_legacy_pdf_1",
            userId = "u1",
            title = "旧ファイルメタ.pdf",
            content = legacyFileMetaContent,
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "legacy_pdf_1",
            gwsMimeType = NoteFormat.PDF_MIME
        )
        val validV2Meta = DriveEntryMetaV2(
            kind = DriveEntryKind.MANAGED_FILE,
            parentFolderId = "fld_work",
            fileSizeBytes = 1024L
        )
        val validV2Note = NoteItem(
            id = "drv_v2_ok",
            userId = "u1",
            title = "正常v2.md",
            content = DriveMetaCodec.encode(validV2Meta),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "v2_ok_1",
            gwsMimeType = NoteFormat.MARKDOWN_MIME
        )
        val mixedBodyV2Note = validV2Note.copy(
            id = "drv_v2_mixed",
            gwsFileId = "v2_mixed_1",
            content = "前方に混入した秘密本文\n${DriveMetaCodec.encode(validV2Meta)}\n後方に混入した秘密本文"
        )

        // 1. Direct decision checks
        assertTrue(DriveMetaCodec.prepareNoteForFirestoreWrite(legacyBodyNote) is FirestoreNoteWriteDecision.RejectLegacyDriveNote)
        assertTrue(DriveMetaCodec.prepareNoteForFirestoreWrite(legacyFileMetaNote) is FirestoreNoteWriteDecision.RejectLegacyDriveNote)

        val validDecision = DriveMetaCodec.prepareNoteForFirestoreWrite(validV2Note)
        assertTrue(validDecision is FirestoreNoteWriteDecision.Allow)
        assertEquals(DriveMetaCodec.encode(validV2Meta), (validDecision as FirestoreNoteWriteDecision.Allow).note.content)

        val mixedDecision = DriveMetaCodec.prepareNoteForFirestoreWrite(mixedBodyV2Note)
        assertTrue(mixedDecision is FirestoreNoteWriteDecision.Allow)
        val strippedContent = (mixedDecision as FirestoreNoteWriteDecision.Allow).note.content
        assertEquals(DriveMetaCodec.encode(validV2Meta), strippedContent)
        assertFalse(strippedContent.contains("秘密本文"))

        // 2. DriveRemoteMapper.markNoteAccessState must never convert legacy notes into v2
        assertNull(DriveRemoteMapper.markNoteAccessState(legacyBodyNote, DriveAccessState.MISSING))
        assertNull(DriveRemoteMapper.markNoteAccessState(legacyFileMetaNote, DriveAccessState.TRASHED))
        assertEquals(
            DriveAccessState.MISSING,
            DriveRemoteMapper.markNoteAccessState(validV2Note, DriveAccessState.MISSING)?.v2Meta?.accessState
        )

        // 3. Persistence boundary: saveNote rejects legacy notes; batch skips legacy notes while preserving Firestore copy
        val persistence = ReviewTestPersistence().apply {
            notes[legacyBodyNote.id] = legacyBodyNote
            notes[legacyFileMetaNote.id] = legacyFileMetaNote
        }

        assertTrue(persistence.saveNote("u1", legacyBodyNote.copy(title = "改変試行")).isFailure)
        assertTrue(persistence.saveNote("u1", legacyFileMetaNote.copy(title = "改変試行")).isFailure)
        assertEquals("<p>消してはいけない旧本文コピー</p>", persistence.notes[legacyBodyNote.id]?.content)
        assertEquals(legacyFileMetaContent, persistence.notes[legacyFileMetaNote.id]?.content)
        assertNull(persistence.notes[legacyBodyNote.id]?.v2Meta)
        assertNull(persistence.notes[legacyFileMetaNote.id]?.v2Meta)

        val writtenCount = persistence.applyNotesDiffBatch(
            userId = "u1",
            upserts = listOf(
                legacyBodyNote.copy(title = "バッチ上書き試行") to false,
                legacyFileMetaNote.copy(title = "バッチ変換試行") to false,
                validV2Note to true,
                mixedBodyV2Note to true
            ),
            deleteIds = emptyList()
        ).getOrThrow()

        assertEquals(2, writtenCount)
        assertEquals("<p>消してはいけない旧本文コピー</p>", persistence.notes[legacyBodyNote.id]?.content)
        assertEquals(legacyFileMetaContent, persistence.notes[legacyFileMetaNote.id]?.content)
        assertEquals(DriveMetaCodec.encode(validV2Meta), persistence.notes[validV2Note.id]?.content)
        assertEquals(DriveMetaCodec.encode(validV2Meta), persistence.notes[mixedBodyV2Note.id]?.content)
        assertFalse(persistence.notes[mixedBodyV2Note.id]!!.content.contains("秘密本文"))
    }
}
