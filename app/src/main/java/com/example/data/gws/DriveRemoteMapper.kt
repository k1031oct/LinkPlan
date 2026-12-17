package com.example.data.gws

import com.example.model.DriveAccessState
import com.example.model.DriveDomainLogic
import com.example.model.DriveEntryKind
import com.example.model.DriveEntryMetaV2
import com.example.model.DriveMetaCodec
import com.example.model.NoteFormat
import com.example.model.NoteItem
import com.example.model.SyncSource
import retrofit2.HttpException
import java.io.IOException

internal object DriveRemoteMapper {

    fun toDriveNoteItem(
        userId: String,
        dto: GwsDriveFileDto,
        kind: DriveEntryKind,
        parentFolderId: String?,
        existing: NoteItem? = null
    ): NoteItem? {
        val fileId = dto.id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rawName = dto.name?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (kind == DriveEntryKind.FOLDER) "無題のフォルダ" else "無題のファイル"
        val rawMime = dto.mimeType?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (kind == DriveEntryKind.FOLDER) NoteFormat.GOOGLE_FOLDER_MIME else NoteFormat.GENERIC_FILE_MIME
        val format = NoteFormat.fromMimeType(rawMime, rawName)
        val normalizedTitle = if (kind == DriveEntryKind.FOLDER || format.isBinaryMedia) {
            rawName.take(200)
        } else {
            rawName.removeSuffix(".txt").removeSuffix(".md").ifBlank { rawName }.take(200)
        }
        val accessState = if (dto.trashed == true) DriveAccessState.TRASHED else DriveAccessState.OK
        val v2Meta = DriveEntryMetaV2(
            kind = kind,
            parentFolderId = if (kind == DriveEntryKind.IMPORTED_FILE) null else parentFolderId?.trim()?.takeIf { it.isNotEmpty() },
            fileSizeBytes = dto.size?.toLongOrNull() ?: existing?.v2Meta?.fileSizeBytes,
            modifiedEpochMillis = dto.modifiedTime?.let { GwsDateParsing.parseIsoDateTime(it) }
                ?: existing?.v2Meta?.modifiedEpochMillis
                ?: System.currentTimeMillis(),
            thumbnailLink = dto.thumbnailLink ?: existing?.v2Meta?.thumbnailLink,
            accessState = accessState
        )
        return NoteItem(
            id = existing?.id?.takeIf { it.isNotBlank() } ?: DriveDomainLogic.buildDeterministicDriveNoteDocId(fileId),
            userId = userId,
            title = normalizedTitle,
            content = DriveMetaCodec.encode(v2Meta),
            pinned = existing?.pinned ?: false,
            colorKey = existing?.colorKey ?: "IVORY",
            tags = existing?.tags?.takeIf { it.isNotEmpty() } ?: listOf("Drive"),
            syncSource = SyncSource.GWS_DRIVE.wireValue,
            gwsFileId = fileId,
            gwsMimeType = rawMime,
            gwsWebViewLink = dto.webViewLink ?: existing?.gwsWebViewLink
        )
    }

    fun markNoteAccessState(note: NoteItem, accessState: DriveAccessState): NoteItem {
        val current = note.v2Meta ?: DriveEntryMetaV2(
            kind = if (note.gwsMimeType == NoteFormat.GOOGLE_FOLDER_MIME) DriveEntryKind.FOLDER else DriveEntryKind.MANAGED_FILE
        )
        return note.copy(content = DriveMetaCodec.encode(current.copy(accessState = accessState)))
    }

    fun classifyHttpAccessState(error: Throwable): DriveAccessState? = when {
        error is HttpException && error.code() == 404 -> DriveAccessState.MISSING
        error is HttpException && error.code() == 403 -> DriveAccessState.FORBIDDEN
        else -> null
    }

    fun isNotFoundOrGone(error: Throwable): Boolean =
        error is HttpException && error.code() == 404

    fun isOfflineError(error: Throwable): Boolean {
        if (error is IOException) return true
        return generateSequence(error) { it.cause }.any { it is IOException }
    }

    fun friendlyDriveError(error: Throwable, fallback: String): String = when {
        isHttpUnauthorized401(error) -> "Googleアカウントの認証期限が切れました。設定から再連携してください。"
        error is HttpException && error.code() == 403 -> "このファイルまたはフォルダへのアクセス権限がありません。"
        error is HttpException && error.code() == 404 -> "対象のファイルまたはフォルダがDriveで見つかりませんでした。"
        isOfflineError(error) -> "オフラインまたは通信エラーのためGoogleドライブに接続できませんでした。"
        else -> error.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
    }
}
