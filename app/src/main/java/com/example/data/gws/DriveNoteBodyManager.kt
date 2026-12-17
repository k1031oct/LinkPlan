package com.example.data.gws

import com.example.data.NoteMetadataPersistence
import com.example.model.DocumentHtmlCodec
import com.example.model.DriveAccessState
import com.example.model.DriveEntryKind
import com.example.model.DriveEntryMetaV2
import com.example.model.DriveFolderTreeLogic
import com.example.model.DriveMetaCodec
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.SyncSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

sealed interface NoteBodyLoadState {
    data object Idle : NoteBodyLoadState
    data class Loading(val noteId: String) : NoteBodyLoadState
    data class Loaded(
        val noteId: String,
        val gwsFileId: String?,
        val body: String,
        val modifiedEpochMillis: Long?
    ) : NoteBodyLoadState

    data class FailedLocked(
        val noteId: String,
        val gwsFileId: String?,
        val reason: String,
        val accessState: DriveAccessState? = null,
        val isOffline: Boolean = false,
        val isAuthExpired: Boolean = false
    ) : NoteBodyLoadState
}

/**
 * Manages live Google Drive body loading and saving for text/document notes (`DOCUMENT`,
 * `MARKDOWN`, `LEGACY_TEXT`) under `drive.file`.
 *
 * Guarantees:
 * - Zero body text is written to Firestore (`[[lp:drv2:...]]` metadata only).
 * - If loading from Drive fails, saving is strictly locked (`FailedLocked`) so empty text never
 *   overwrites existing content on Drive.
 */
class DriveNoteBodyManager(
    private val workspaceRepository: NoteMetadataPersistence,
    private val driveApi: GoogleDriveApi = GwsApiFactory.driveApi
) {
    private fun bearer(token: String) = GwsApiFactory.bearer(token)

    suspend fun loadNoteBodyFromDrive(
        userId: String,
        accessToken: String?,
        note: NoteItem
    ): NoteBodyLoadState = withContext(Dispatchers.IO) {
        val fileId = note.gwsFileId?.trim()?.takeIf { it.isNotEmpty() }
        if (note.id.isBlank() && fileId == null) {
            return@withContext NoteBodyLoadState.Loaded(
                noteId = "",
                gwsFileId = null,
                body = "",
                modifiedEpochMillis = null
            )
        }
        if (fileId == null) {
            return@withContext NoteBodyLoadState.FailedLocked(
                noteId = note.id,
                gwsFileId = null,
                reason = "DriveファイルIDが見つからないため本文を読み込めません。"
            )
        }
        if (accessToken.isNullOrBlank()) {
            return@withContext NoteBodyLoadState.FailedLocked(
                noteId = note.id,
                gwsFileId = fileId,
                reason = "Googleアカウントと未連携またはオフラインのため、Driveから本文を取得できません。誤って空の内容で上書きしないよう保存をロックしています。",
                isOffline = true
            )
        }

        val auth = bearer(accessToken)
        try {
            val meta = driveApi.getFileMetadata(authHeader = auth, fileId = fileId)
            if (meta.trashed == true) {
                DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.TRASHED)?.let { updated ->
                    workspaceRepository.saveNote(userId, updated)
                }
                return@withContext NoteBodyLoadState.FailedLocked(
                    noteId = note.id,
                    gwsFileId = fileId,
                    reason = "このファイルはGoogleドライブのゴミ箱に移動されています。",
                    accessState = DriveAccessState.TRASHED
                )
            }
            val effectiveFormat = NoteFormat.fromMimeType(meta.mimeType ?: note.gwsMimeType, meta.name ?: note.title)
            val bodyText = when (effectiveFormat) {
                NoteFormat.DOCUMENT -> {
                    val exportedHtml = try {
                        driveApi.exportGoogleDoc(
                            authHeader = auth,
                            fileId = fileId,
                            mimeType = "text/html"
                        ).string()
                    } catch (e: HttpException) {
                        // Only fall back to text/plain when export mimeType is rejected (HTTP 400);
                        // fail closed on auth, permission, missing, or server errors.
                        if (e.code() == 400) {
                            return@withContext NoteBodyLoadState.Loaded(
                                noteId = note.id,
                                gwsFileId = fileId,
                                body = driveApi.exportGoogleDoc(auth, fileId, "text/plain").string(),
                                modifiedEpochMillis = meta.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) }
                            )
                        }
                        throw e
                    }
                    val parsed = DocumentHtmlCodec.fromDriveHtml(exportedHtml)
                    DocumentHtmlCodec.toHtml(parsed)
                }
                else -> {
                    driveApi.downloadFileMedia(authHeader = auth, fileId = fileId).string()
                }
            }
            // Refresh OK state if previously flagged broken
            if (note.v2Meta?.accessState != null && note.v2Meta?.accessState != DriveAccessState.OK) {
                DriveRemoteMapper.markNoteAccessState(note, DriveAccessState.OK)?.let { updated ->
                    workspaceRepository.saveNote(userId, updated)
                }
            }
            NoteBodyLoadState.Loaded(
                noteId = note.id,
                gwsFileId = fileId,
                body = bodyText,
                modifiedEpochMillis = meta.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val accessState = DriveRemoteMapper.classifyHttpAccessState(e)
            if (accessState != null) {
                DriveRemoteMapper.markNoteAccessState(note, accessState)?.let { updated ->
                    workspaceRepository.saveNote(userId, updated)
                }
            }
            NoteBodyLoadState.FailedLocked(
                noteId = note.id,
                gwsFileId = fileId,
                reason = DriveRemoteMapper.friendlyDriveError(
                    e,
                    "本文をGoogleドライブから取得できませんでした。上書き防止のため保存をロックしています。"
                ),
                accessState = accessState,
                isOffline = DriveRemoteMapper.isOfflineError(e),
                isAuthExpired = isHttpUnauthorized401(e)
            )
        }
    }

    suspend fun saveTextNoteToDriveAndFirestore(
        userId: String,
        accessToken: String,
        noteDraft: NoteItem,
        bodyText: String,
        targetFolderId: String,
        format: NoteFormat,
        currentLoadState: NoteBodyLoadState
    ): Result<NoteItem> = withContext(Dispatchers.IO) {
        try {
            val existingFileId = noteDraft.gwsFileId?.trim()?.takeIf { it.isNotEmpty() }
            if (!canSaveBody(currentLoadState, isNewUnsavedNote = existingFileId == null)) {
                throw IllegalStateException("本文を取得できていないため上書き保存できません。再読み込みしてください。")
            }
            val auth = bearer(accessToken)
            val cleanTitle = noteDraft.title.trim().take(200)
            require(cleanTitle.isNotEmpty()) { "タイトルを入力してください。" }

            val targetMime: String
            val mediaContentType: String
            val uploadContent: String
            val fileName: String
            when (format) {
                NoteFormat.DOCUMENT -> {
                    targetMime = NoteFormat.GOOGLE_DOC_MIME
                    mediaContentType = "text/html; charset=UTF-8"
                    val parsed = DocumentHtmlCodec.fromHtml(bodyText)
                    uploadContent = "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"></head><body>${DocumentHtmlCodec.toHtml(parsed)}</body></html>"
                    fileName = cleanTitle.removeSuffix(".txt").removeSuffix(".md").ifBlank { cleanTitle }
                }
                NoteFormat.MARKDOWN -> {
                    targetMime = NoteFormat.MARKDOWN_MIME
                    mediaContentType = "text/markdown; charset=UTF-8"
                    uploadContent = bodyText
                    fileName = if (cleanTitle.lowercase().endsWith(".md")) cleanTitle else "$cleanTitle.md"
                }
                else -> {
                    targetMime = noteDraft.gwsMimeType?.takeIf { it.isNotBlank() } ?: NoteFormat.PLAIN_TEXT_MIME
                    mediaContentType = "text/plain; charset=UTF-8"
                    uploadContent = bodyText
                    fileName = if (cleanTitle.endsWith(".txt") || cleanTitle.endsWith(".md")) cleanTitle else "$cleanTitle.txt"
                }
            }

            val isCreating = existingFileId == null
            val existingKind = noteDraft.v2Meta?.kind ?: DriveEntryKind.MANAGED_FILE
            val existingParent = noteDraft.v2Meta?.parentFolderId ?: targetFolderId
            val metadataJson = GwsApiFactory.encodeDriveMetadataJson(
                if (isCreating) {
                    GwsDriveFileDto(
                        name = fileName,
                        mimeType = targetMime,
                        parents = listOf(targetFolderId),
                        appProperties = mapOf(
                            DriveFolderTreeLogic.APP_PROP_ROLE to DriveFolderTreeLogic.ROLE_FILE,
                            DriveFolderTreeLogic.APP_PROP_SCHEMA to "2"
                        )
                    )
                } else {
                    GwsDriveFileDto(name = fileName)
                }
            )

            val bodyBytes = uploadContent.toByteArray(Charsets.UTF_8)
            val multipart = GwsApiFactory.buildDriveMultipartRelatedBody(metadataJson, mediaContentType, bodyBytes)
            val savedDto = if (isCreating) {
                driveApi.createMultipartFile(authHeader = auth, body = multipart)
            } else {
                driveApi.updateMultipartFile(authHeader = auth, fileId = existingFileId!!, body = multipart)
            }

            val savedFileId = savedDto.id?.trim()?.takeIf { it.isNotEmpty() } ?: existingFileId
                ?: throw IllegalStateException("DriveファイルIDを取得できませんでした。")
            val meta = DriveEntryMetaV2(
                kind = existingKind,
                parentFolderId = if (existingKind == DriveEntryKind.IMPORTED_FILE) null else existingParent,
                fileSizeBytes = savedDto.size?.toLongOrNull() ?: bodyBytes.size.toLong(),
                modifiedEpochMillis = savedDto.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) }
                    ?: System.currentTimeMillis(),
                thumbnailLink = savedDto.thumbnailLink ?: noteDraft.v2Meta?.thumbnailLink,
                accessState = DriveAccessState.OK
            )
            val toFirestore = noteDraft.copy(
                id = noteDraft.id.takeIf { it.isNotBlank() }
                    ?: com.example.model.DriveDomainLogic.buildDeterministicDriveNoteDocId(savedFileId),
                title = cleanTitle,
                content = DriveMetaCodec.encode(meta),
                syncSource = SyncSource.GWS_DRIVE.wireValue,
                gwsFileId = savedFileId,
                gwsMimeType = savedDto.mimeType ?: targetMime,
                gwsWebViewLink = savedDto.webViewLink ?: noteDraft.gwsWebViewLink
            )
            workspaceRepository.saveNote(userId, toFirestore, createWithExplicitId = isCreating).getOrThrow()
            Result.success(toFirestore)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        fun canSaveBody(loadState: NoteBodyLoadState, isNewUnsavedNote: Boolean): Boolean =
            isNewUnsavedNote || loadState is NoteBodyLoadState.Loaded
    }
}
