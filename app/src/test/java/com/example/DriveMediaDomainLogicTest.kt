package com.example

import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveEntryMetaV2
import com.example.model.DriveFileMeta
import com.example.model.DriveMetaCodec
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.NoteSearchScopeMode
import com.example.model.DriveScopedSearchLogic
import com.example.model.SavedPlace
import com.example.model.ScheduleEvent
import com.example.model.SyncSource
import com.example.model.TaskItem
import com.example.viewmodel.WorkspaceSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveMediaDomainLogicTest {

    @Test
    fun supportedFileClassification_includesDocsMdPdfImagesAndGenericFiles_andExcludesFoldersAndTrash() {
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.GOOGLE_DOC_MIME, "議事録"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.MARKDOWN_MIME, "spec.md"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.PLAIN_TEXT_MIME, "memo.txt"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.PDF_MIME, "contract.pdf"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/jpeg", "IMG_001.jpg"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/png", "diagram.png"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("application/zip", "archive.zip"))
        assertEquals(NoteFormat.FILE, NoteFormat.fromMimeType("application/zip", "archive.zip"))

        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.GOOGLE_FOLDER_MIME, "Work"))
        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.PDF_MIME, "old.pdf", trashed = true))
    }

    @Test
    fun driveQueryBuilder_escapesQuotesAndBackslashes_andBuildsScopedQueries() {
        val escaped = DriveDomainLogic.escapeDriveQueryValue("O'Reilly \\ Q&A")
        assertEquals("O\\'Reilly \\\\ Q&A", escaped)

        val rootQuery = DriveDomainLogic.buildRootFolderDiscoveryQuery()
        assertTrue(rootQuery.contains("linkplanRole"))
        assertTrue(rootQuery.contains("trashed=false"))

        val childrenQuery = DriveDomainLogic.buildFolderChildrenQuery("fld'1")
        assertEquals("'fld\\'1' in parents and trashed=false", childrenQuery)

        val fullTextQuery = DriveDomainLogic.buildScopedFullTextSearchQuery("John's PDF")
        assertTrue(fullTextQuery.contains("trashed=false"))
        assertTrue(fullTextQuery.contains("mimeType!='${NoteFormat.GOOGLE_FOLDER_MIME}'"))
        assertTrue(fullTextQuery.contains("fullText contains 'John\\'s PDF'"))

        val dupQuery = DriveDomainLogic.buildDuplicateNameCheckQuery("folder_1", "doc'1.pdf")
        assertEquals("'folder_1' in parents and name='doc\\'1.pdf' and trashed=false", dupQuery)

        val idempQuery = DriveDomainLogic.buildUploadIdempotencyQuery("uuid-123")
        assertTrue(idempQuery.contains("appProperties has { key='linkplanUploadId' and value='uuid-123' }"))
    }

    @Test
    fun scopedSearchAndConversion_handlesCategoriesAndFullTextHitsSafely() {
        val managedMeta = DriveMetaCodec.encode(
            DriveEntryMetaV2(
                kind = DriveEntryKind.MANAGED_FILE,
                parentFolderId = "fld_root",
                fileSizeBytes = 204800L,
                thumbnailLink = "https://example.test/thumb.png"
            )
        )
        val importedMeta = DriveMetaCodec.encode(
            DriveEntryMetaV2(kind = DriveEntryKind.IMPORTED_FILE, fileSizeBytes = 512_000L)
        )
        val syncedPdfNote = NoteItem(
            id = "drv_pdf1",
            title = "仕様書.pdf",
            content = managedMeta,
            pinned = true,
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "file_pdf_1",
            gwsMimeType = NoteFormat.PDF_MIME
        )
        val docNote = NoteItem(
            id = "drv_doc1",
            title = "会議メモ",
            content = managedMeta,
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "file_doc_1",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        val mdNote = NoteItem(
            id = "drv_md1",
            title = "設計.md",
            content = managedMeta,
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "file_md_1",
            gwsMimeType = NoteFormat.MARKDOWN_MIME
        )
        val importedImg = NoteItem(
            id = "drv_img1",
            title = "whiteboard.jpg",
            content = importedMeta,
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "file_img_1",
            gwsMimeType = "image/jpeg"
        )
        val notes = listOf(syncedPdfNote, docNote, mdNote, importedImg)

        val allItems = DriveScopedSearchLogic.searchKnownItems(
            allNotes = notes,
            query = "",
            filterCategory = NoteFilterCategory.ALL,
            mode = NoteSearchScopeMode.FILENAME_ONLY
        )
        assertEquals(4, allItems.size)
        val unifiedPdf = DriveDomainLogic.noteToUnified(allItems.first { it.note.gwsFileId == "file_pdf_1" }.note)
        assertTrue(unifiedPdf.pinned)
        assertEquals(204800L, unifiedPdf.fileSizeBytes)

        assertEquals(1, DriveScopedSearchLogic.searchKnownItems(notes, "", NoteFilterCategory.PDF, NoteSearchScopeMode.FILENAME_ONLY).size)
        assertEquals(1, DriveScopedSearchLogic.searchKnownItems(notes, "", NoteFilterCategory.IMAGE, NoteSearchScopeMode.FILENAME_ONLY).size)
        assertEquals(1, DriveScopedSearchLogic.searchKnownItems(notes, "", NoteFilterCategory.MARKDOWN, NoteSearchScopeMode.FILENAME_ONLY).size)
        assertEquals(1, DriveScopedSearchLogic.searchKnownItems(notes, "", NoteFilterCategory.DOCUMENT, NoteSearchScopeMode.FILENAME_ONLY).size)

        // Full-text hit intersects strictly with LinkPlan-known IDs
        val fullTextResult = DriveScopedSearchLogic.searchKnownItems(
            allNotes = notes,
            query = "契約条項",
            filterCategory = NoteFilterCategory.ALL,
            mode = NoteSearchScopeMode.FILENAME_AND_BODY,
            driveFullTextMatchedFileIds = setOf("file_pdf_1", "unknown_external_id")
        )
        assertEquals(listOf("file_pdf_1"), fullTextResult.map { it.note.gwsFileId })
    }

    @Test
    fun suggestUniqueFileName_neverOverwritesAndIncrementsSafely() {
        assertEquals("photo.jpg", DriveDomainLogic.suggestUniqueFileName("photo.jpg", listOf("other.jpg")))
        assertEquals("photo (2).jpg", DriveDomainLogic.suggestUniqueFileName("photo.jpg", listOf("photo.jpg")))
        assertEquals("photo (3).jpg", DriveDomainLogic.suggestUniqueFileName("photo.jpg", listOf("PHOTO.JPG", "photo (2).jpg")))
        assertEquals("memo (2)", DriveDomainLogic.suggestUniqueFileName("memo", listOf("memo")))
    }

    @Test
    fun deterministicDriveNoteId_isStableAndRuleSafe() {
        val id1 = DriveDomainLogic.buildDeterministicDriveNoteDocId("1AbC_xyz-987654321")
        val id2 = DriveDomainLogic.buildDeterministicDriveNoteDocId("1AbC_xyz-987654321")
        val idOther = DriveDomainLogic.buildDeterministicDriveNoteDocId("different_file_id")

        assertEquals(id1, id2)
        assertNotEquals(id1, idOther)
        assertTrue(id1.matches(Regex("^[a-zA-Z0-9_-]{1,128}$")))
    }

    @Test
    fun fileMetaCodec_roundTripsAndPreservesLegacyBackwardsCompatibility() {
        val original = DriveFileMeta(
            fileSizeBytes = 1_572_864L,
            modifiedEpochMillis = 1_710_000_000_000L,
            parentFolderId = "fld_123",
            parentFolderName = "領収書",
            thumbnailLink = "https://lh3.googleusercontent.com/sample",
            isTrashedOrMissing = false
        )
        val encoded = NoteFileMetaCodec.encode(original)
        val decoded = NoteFileMetaCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
        assertNull(NoteFileMetaCodec.decode("普通のテキストメモ"))
    }

    @Test
    fun attachments_supportSharedPdfAcrossEntitiesAndSafeBrokenMissingState() {
        val sharedPdfId = DriveDomainLogic.buildDeterministicDriveNoteDocId("drive_pdf_shared")
        val pdfNote = NoteItem(
            id = sharedPdfId,
            title = "会場案内.pdf",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, parentFolderId = "root_1", fileSizeBytes = 524_288L)),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "drive_pdf_shared",
            gwsMimeType = NoteFormat.PDF_MIME
        )
        val missingDriveImg = NoteItem(
            id = "drv_missing",
            title = "消えた写真.jpg",
            content = DriveMetaCodec.encode(DriveEntryMetaV2(kind = DriveEntryKind.MANAGED_FILE, accessState = DriveAccessState.TRASHED)),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "drive_img_gone",
            gwsMimeType = "image/jpeg"
        )
        val event = ScheduleEvent(id = "evt_1", title = "展示会")
        val task = TaskItem(id = "tsk_1", title = "資料確認")
        val place = SavedPlace(id = "plc_1", name = "東京ビッグサイト")

        val snapshot = WorkspaceSnapshot(
            events = listOf(event),
            tasks = listOf(task),
            notes = listOf(pdfNote, missingDriveImg),
            places = listOf(place),
            links = listOf(
                EntityLink(id = "l1", sourceType = "EVENT", sourceId = "evt_1", targetType = "NOTE", targetId = sharedPdfId),
                EntityLink(id = "l2", sourceType = "TASK", sourceId = "tsk_1", targetType = "NOTE", targetId = sharedPdfId),
                EntityLink(id = "l3", sourceType = "PLACE", sourceId = "plc_1", targetType = "NOTE", targetId = sharedPdfId),
                EntityLink(id = "l4", sourceType = "EVENT", sourceId = "evt_1", targetType = "NOTE", targetId = "drv_missing"),
                EntityLink(id = "l5", sourceType = "TASK", sourceId = "tsk_1", targetType = "NOTE", targetId = "completely_deleted_id")
            )
        )

        val eventLinks = snapshot.linkedItemsFor(EntityType.EVENT, "evt_1")
        val pdfLinkOnEvent = eventLinks.first { it.entityId == sharedPdfId }
        assertFalse(pdfLinkOnEvent.isBroken)
        assertTrue(pdfLinkOnEvent.subtitle.orEmpty().contains("PDF"))
        assertTrue(pdfLinkOnEvent.subtitle.orEmpty().contains("512.0 KB"))

        assertEquals(1, snapshot.linkedItemsFor(EntityType.PLACE, "plc_1").count { it.entityId == sharedPdfId && !it.isBroken })
        assertTrue(eventLinks.first { it.entityId == "drv_missing" }.isBroken)
        assertTrue(snapshot.linkedItemsFor(EntityType.TASK, "tsk_1").first { it.entityId == "completely_deleted_id" }.isBroken)
    }

    @Test
    fun formatFileSize_formatsBytesKbMbGbCleanly() {
        assertNull(DriveDomainLogic.formatFileSize(null))
        assertEquals("500 B", DriveDomainLogic.formatFileSize(500L))
        assertEquals("1.5 KB", DriveDomainLogic.formatFileSize(1536L))
        assertEquals("2.0 MB", DriveDomainLogic.formatFileSize(2L * 1024L * 1024L))
    }
}
