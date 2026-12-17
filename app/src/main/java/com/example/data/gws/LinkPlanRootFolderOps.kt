package com.example.data.gws

import com.example.model.DriveDomainLogic
import com.example.model.DriveFolderTreeLogic
import com.example.model.NoteFormat
import com.example.model.RootFolderStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/**
 * Handles `LinkPlan` root folder verification, initial appProperties discovery,
 * and non-destructive recovery for [LinkPlanDriveRepository].
 */
internal object LinkPlanRootFolderOps {

    suspend fun ensureOrVerifyRootFolder(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String
    ): RootFolderStatus = withContext(Dispatchers.IO) {
        val auth = repo.bearer(accessToken)
        val storedId = repo.rootFolderStore.getRootFolderId(userId)
        if (!storedId.isNullOrBlank()) {
            return@withContext try {
                val meta = repo.driveApi.getFileMetadata(authHeader = auth, fileId = storedId)
                if (meta.trashed == true || meta.mimeType != NoteFormat.GOOGLE_FOLDER_MIME) {
                    RootFolderStatus.MissingNeedsRecovery(
                        previousRootFolderId = storedId,
                        reason = if (meta.trashed == true) {
                            "LinkPlanフォルダがGoogleドライブのゴミ箱にあります。"
                        } else {
                            "保存済みのLinkPlanフォルダが見つかりません。"
                        }
                    )
                } else {
                    RootFolderStatus.Ready(
                        rootFolderId = storedId,
                        rootName = meta.name?.trim()?.takeIf { it.isNotEmpty() }
                            ?: DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                when (e.code()) {
                    401 -> RootFolderStatus.AuthExpired("Googleアカウントの認証期限が切れました。再連携してください。")
                    403, 404 -> RootFolderStatus.MissingNeedsRecovery(
                        previousRootFolderId = storedId,
                        reason = "LinkPlanフォルダが削除またはアクセス不可になりました。"
                    )
                    else -> RootFolderStatus.OfflineOrError("Driveフォルダを確認できませんでした（HTTP ${e.code()}）。")
                }
            } catch (e: Exception) {
                RootFolderStatus.OfflineOrError(
                    DriveRemoteMapper.friendlyDriveError(e, "Driveフォルダを確認できませんでした。")
                )
            }
        }

        // First setup on this device: search existing app-owned root via appProperties before creating
        try {
            val foundResp = repo.driveApi.listFiles(
                authHeader = auth,
                query = DriveDomainLogic.buildRootFolderDiscoveryQuery(),
                pageSize = 5
            )
            val existing = foundResp.files.orEmpty().firstOrNull {
                it.trashed != true && it.mimeType == NoteFormat.GOOGLE_FOLDER_MIME && !it.id.isNullOrBlank()
            }
            if (existing != null) {
                val resolvedId = existing.id!!
                repo.rootFolderStore.setRootFolderId(userId, resolvedId)
                return@withContext RootFolderStatus.Ready(
                    rootFolderId = resolvedId,
                    rootName = existing.name ?: DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
                )
            }
            val created = createRootFolderOnDrive(repo, auth)
            repo.rootFolderStore.setRootFolderId(userId, created.rootFolderId)
            created
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            when (e.code()) {
                401, 403 -> RootFolderStatus.AuthExpired("Googleドライブへのアクセス権限を確認・再連携してください。")
                else -> RootFolderStatus.OfflineOrError("LinkPlanフォルダの準備に失敗しました（HTTP ${e.code()}）。")
            }
        } catch (e: Exception) {
            RootFolderStatus.OfflineOrError(
                DriveRemoteMapper.friendlyDriveError(e, "LinkPlanフォルダの準備に失敗しました。")
            )
        }
    }

    suspend fun recreateRootFolderForRecovery(
        repo: LinkPlanDriveRepository,
        userId: String,
        accessToken: String
    ): Result<RootFolderStatus.Ready> = withContext(Dispatchers.IO) {
        try {
            val created = createRootFolderOnDrive(repo, repo.bearer(accessToken))
            repo.rootFolderStore.setRootFolderId(userId, created.rootFolderId)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun createRootFolderOnDrive(
        repo: LinkPlanDriveRepository,
        auth: String
    ): RootFolderStatus.Ready {
        val created = repo.driveApi.createMetadataFile(
            authHeader = auth,
            metadata = GwsDriveFileDto(
                name = DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME,
                mimeType = NoteFormat.GOOGLE_FOLDER_MIME,
                appProperties = mapOf(
                    DriveFolderTreeLogic.APP_PROP_ROLE to DriveFolderTreeLogic.ROLE_ROOT,
                    DriveFolderTreeLogic.APP_PROP_SCHEMA to "2"
                )
            )
        )
        val newId = created.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw DriveFolderAccessException("LinkPlanルートフォルダの作成結果が不正です。")
        return RootFolderStatus.Ready(
            rootFolderId = newId,
            rootName = created.name ?: DriveFolderTreeLogic.LINKPLAN_ROOT_FOLDER_NAME
        )
    }
}
