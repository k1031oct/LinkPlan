package com.example

import com.example.model.DriveDomainLogic
import com.example.model.DriveFileMeta
import com.example.model.DriveRemoteFile
import com.example.model.EntityLink
import com.example.model.EntityType
import com.example.model.NoteFileMetaCodec
import com.example.model.NoteFilterCategory
import com.example.model.NoteFormat
import com.example.model.NoteItem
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
    fun supportedFileClassification_includesDocsMdPdfImagesAndExcludesFoldersTrashAndUnsupported() {
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.GOOGLE_DOC_MIME, "議事録"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.MARKDOWN_MIME, "spec.md"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.PLAIN_TEXT_MIME, "memo.txt"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.PDF_MIME, "contract.pdf"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/jpeg", "IMG_001.jpg"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/png", "diagram.png"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/webp", "scan.webp"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/gif", "anim.gif"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/heic", "photo.heic"))
        assertTrue(DriveDomainLogic.isSupportedNoteOrMediaFile("image/heif", "photo.heif"))

        // Folders, trashed items, and unsupported formats MUST be excluded
        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.GOOGLE_FOLDER_MIME, "Work"))
        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile(NoteFormat.PDF_MIME, "old.pdf", trashed = true))
        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile("application/zip", "archive.zip"))
        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile("video/mp4", "clip.mp4"))
        assertFalse(DriveDomainLogic.isSupportedNoteOrMediaFile("application/vnd.google-apps.spreadsheet", "budget"))
    }

    @Test
    fun driveQueryBuilder_escapesQuotesAndBackslashesAndUsesFullTextSearch() {
        val escaped = DriveDomainLogic.escapeDriveQueryValue("O'Reilly \\ Q&A")
        assertEquals("O\\'Reilly \\\\ Q&A", escaped)

        val query = DriveDomainLogic.buildSupportedFilesQuery(
            searchQuery = "John's PDF",
            filterCategory = NoteFilterCategory.PDF
        )
        assertTrue(query.contains("trashed=false"))
        assertTrue(query.contains("mimeType!='${NoteFormat.GOOGLE_FOLDER_MIME}'"))
        assertTrue(query.contains("mimeType='application/pdf'"))
        assertTrue(query.contains("(name contains 'John\\'s PDF' or fullText contains 'John\\'s PDF')"))

        val dupQuery = DriveDomainLogic.buildDuplicateNameCheckQuery("folder_1", "doc'1.pdf")
        assertEquals("'folder_1' in parents and name='doc\\'1.pdf' and trashed=false", dupQuery)

        val idempQuery = DriveDomainLogic.buildUploadIdempotencyQuery("uuid-123")
        assertTrue(idempQuery.contains("appProperties has { key='linkplanUploadId' and value='uuid-123' }"))
    }

    @Test
    fun mergeAndFilter_deduplicatesByGwsFileIdAndSupportsCategoryAndFullTextHits() {
        val syncedPdfNote = NoteItem(
            id = "drv_pdf1",
            title = "仕様書.pdf",
            content = NoteFileMetaCodec.encode(DriveFileMeta(fileSizeBytes = 1024L)),
            pinned = true,
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "file_pdf_1",
            gwsMimeType = NoteFormat.PDF_MIME
        )
        val localDocNote = NoteItem(
            id = "note_doc_1",
            title = "会議メモ",
            content = "<p>議事録本文</p>",
            gwsMimeType = NoteFormat.GOOGLE_DOC_MIME
        )
        val localMdNote = NoteItem(
            id = "note_md_1",
            title = "設計.md",
            content = "# 見出し",
            gwsMimeType = NoteFormat.MARKDOWN_MIME
        )
        val remoteFiles = listOf(
            // Duplicate of syncedPdfNote (same gwsFileId) with richer metadata from Drive
            DriveRemoteFile(
                id = "file_pdf_1",
                name = "仕様書.pdf",
                mimeType = NoteFormat.PDF_MIME,
                thumbnailLink = "https://example.test/thumb.png",
                sizeBytes = 204800L,
                modifiedEpochMillis = 1_700_000_000_000L
            ),
            // Drive-only image
            DriveRemoteFile(
                id = "file_img_1",
                name = "whiteboard.jpg",
                mimeType = "image/jpeg",
                thumbnailLink = "https://example.test/wb.jpg",
                sizeBytes = 512_000L,
                modifiedEpochMillis = 1_700_000_500_000L
            ),
            // Folder and trashed PDF that MUST be excluded
            DriveRemoteFile(
                id = "folder_99",
                name = "Project Folder",
                mimeType = NoteFormat.GOOGLE_FOLDER_MIME
            ),
            DriveRemoteFile(
                id = "trashed_pdf",
                name = "deleted.pdf",
                mimeType = NoteFormat.PDF_MIME,
                trashed = true
            )
        )

        val allItems = DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            notes = listOf(syncedPdfNote, localDocNote, localMdNote),
            remoteDriveFiles = remoteFiles,
            filterCategory = NoteFilterCategory.ALL,
            searchQuery = ""
        )
        // 3 notes + 1 unique Drive image = 4 items (no duplicate PDF, no folder, no trashed)
        assertEquals(4, allItems.size)
        val pdfItem = allItems.first { it.gwsFileId == "file_pdf_1" }
        assertTrue(pdfItem.pinned)
        assertEquals(204800L, pdfItem.fileSizeBytes)
        assertEquals("https://example.test/thumb.png", pdfItem.thumbnailLink)

        // Category filtering
        assertEquals(1, DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            listOf(syncedPdfNote, localDocNote, localMdNote), remoteFiles, NoteFilterCategory.PDF, ""
        ).size)
        assertEquals(1, DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            listOf(syncedPdfNote, localDocNote, localMdNote), remoteFiles, NoteFilterCategory.IMAGE, ""
        ).size)
        assertEquals(1, DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            listOf(syncedPdfNote, localDocNote, localMdNote), remoteFiles, NoteFilterCategory.MARKDOWN, ""
        ).size)
        assertEquals(1, DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            listOf(syncedPdfNote, localDocNote, localMdNote), remoteFiles, NoteFilterCategory.DOCUMENT, ""
        ).size)

        // Full-text hit on PDF body (keyword not in filename)
        val fullTextResult = DriveDomainLogic.mergeAndFilterNotesAndDriveFiles(
            notes = listOf(syncedPdfNote, localDocNote),
            remoteDriveFiles = remoteFiles,
            filterCategory = NoteFilterCategory.ALL,
            searchQuery = "契約条項",
            driveFullTextHitIds = setOf("file_pdf_1")
        )
        assertEquals(1, fullTextResult.size)
        assertEquals("file_pdf_1", fullTextResult.first().gwsFileId)
    }

    @Test
    fun suggestUniqueFileName_neverOverwritesAndIncrementsSafely() {
        assertEquals(
            "photo.jpg",
            DriveDomainLogic.suggestUniqueFileName("photo.jpg", listOf("other.jpg"))
        )
        assertEquals(
            "photo (2).jpg",
            DriveDomainLogic.suggestUniqueFileName("photo.jpg", listOf("photo.jpg"))
        )
        assertEquals(
            "photo (3).jpg",
            DriveDomainLogic.suggestUniqueFileName("photo.jpg", listOf("PHOTO.JPG", "photo (2).jpg"))
        )
        assertEquals(
            "memo (2)",
            DriveDomainLogic.suggestUniqueFileName("memo", listOf("memo"))
        )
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

        // Legacy plain text and HTML notes safely return null
        assertNull(NoteFileMetaCodec.decode("普通のテキストメモ"))
        assertNull(NoteFileMetaCodec.decode("<p><strong>HTML</strong>ドキュメント</p>"))
    }

    @Test
    fun attachments_supportSharedPdfAcrossEntitiesAndSafeBrokenMissingState() {
        val sharedPdfId = DriveDomainLogic.buildDeterministicDriveNoteDocId("drive_pdf_shared")
        val pdfNote = NoteItem(
            id = sharedPdfId,
            title = "会場案内.pdf",
            content = NoteFileMetaCodec.encode(DriveFileMeta(fileSizeBytes = 524_288L)),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = "drive_pdf_shared",
            gwsMimeType = NoteFormat.PDF_MIME
        )
        val missingDriveImg = NoteItem(
            id = "drv_missing",
            title = "消えた写真.jpg",
            content = NoteFileMetaCodec.encode(DriveFileMeta(isTrashedOrMissing = true)),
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

        // Same PDF attached to Event, Task, and Place without duplicating the Note record
        val eventLinks = snapshot.linkedItemsFor(EntityType.EVENT, "evt_1")
        val pdfLinkOnEvent = eventLinks.first { it.entityId == sharedPdfId }
        assertFalse(pdfLinkOnEvent.isBroken)
        assertTrue(pdfLinkOnEvent.subtitle.orEmpty().contains("PDF"))
        assertTrue(pdfLinkOnEvent.subtitle.orEmpty().contains("512.0 KB"))

        assertEquals(1, snapshot.linkedItemsFor(EntityType.PLACE, "plc_1").count { it.entityId == sharedPdfId && !it.isBroken })

        // Missing/trashed Drive file and completely deleted note both render safely as broken attachments
        val missingDriveLink = eventLinks.first { it.entityId == "drv_missing" }
        assertTrue(missingDriveLink.isBroken)

        val deletedLinkOnTask = snapshot.linkedItemsFor(EntityType.TASK, "tsk_1").first { it.entityId == "completely_deleted_id" }
        assertTrue(deletedLinkOnTask.isBroken)
    }

    @Test
    fun formatFileSize_formatsBytesKbMbGbCleanly() {
        assertNull(DriveDomainLogic.formatFileSize(null))
        assertEquals("500 B", DriveDomainLogic.formatFileSize(500L))
        assertEquals("1.5 KB", DriveDomainLogic.formatFileSize(1536L))
        assertEquals("2.0 MB", DriveDomainLogic.formatFileSize(2L * 1024L * 1024L))
    }
}
