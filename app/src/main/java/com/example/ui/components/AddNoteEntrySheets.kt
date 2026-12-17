package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.DriveDomainLogic
import com.example.model.NoteFormat
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.DriveUploadUiState
import com.example.viewmodel.PendingUploadItem
import com.example.viewmodel.UploadItemStatus

/**
 * 3-choice Add entry sheet for Notes: equal-sized, same-style adjacent choices
 * (`写真`, `ファイル`, `テキスト`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddNoteThreeChoiceSheet(
    onSelectPhoto: () -> Unit,
    onSelectFile: () -> Unit,
    onSelectText: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "メモ・ファイルを追加",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AddChoiceTile(
                    icon = Icons.Filled.CameraAlt,
                    label = "写真",
                    accent = colors.noteAccent,
                    container = colors.noteContainer,
                    testTag = "add_note_choice_photo",
                    onClick = {
                        onDismiss()
                        onSelectPhoto()
                    },
                    modifier = Modifier.weight(1f)
                )
                AddChoiceTile(
                    icon = Icons.Filled.AttachFile,
                    label = "ファイル",
                    accent = colors.noteAccent,
                    container = colors.noteContainer,
                    testTag = "add_note_choice_file",
                    onClick = {
                        onDismiss()
                        onSelectFile()
                    },
                    modifier = Modifier.weight(1f)
                )
                AddChoiceTile(
                    icon = Icons.Filled.EditNote,
                    label = "テキスト",
                    accent = colors.noteAccent,
                    container = colors.noteContainer,
                    testTag = "add_note_choice_text",
                    onClick = {
                        onDismiss()
                        onSelectText()
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onDismiss,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("キャンセル")
            }
        }
    }
}

/**
 * Secondary sheet shown ONLY after the user taps `写真`: offers `撮影` and `ローカル画像を選択`
 * as equal-sized adjacent choices with zero runtime permissions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoSourceChoiceSheet(
    onTakePhoto: () -> Unit,
    onPickLocalImage: () -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = {
                        onDismiss()
                        onBack()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "戻る"
                    )
                }
                Text(
                    text = "写真を追加",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AddChoiceTile(
                    icon = Icons.Filled.PhotoCamera,
                    label = "撮影",
                    accent = colors.noteAccent,
                    container = colors.noteContainer,
                    testTag = "photo_choice_camera",
                    onClick = {
                        onDismiss()
                        onTakePhoto()
                    },
                    modifier = Modifier.weight(1f)
                )
                AddChoiceTile(
                    icon = Icons.Filled.PhotoLibrary,
                    label = "画像を選択",
                    accent = colors.noteAccent,
                    container = colors.noteContainer,
                    testTag = "photo_choice_gallery",
                    onClick = {
                        onDismiss()
                        onPickLocalImage()
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onDismiss,
                shape = RectangleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("キャンセル")
            }
        }
    }
}

@Composable
private fun AddChoiceTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    container: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RectangleShape,
        color = container,
        modifier = modifier
            .height(104.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(30.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Pre-upload review, destination folder confirmation, duplicate conflict resolution,
 * progress display, and safe retry sheet for photos and local files.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveUploadReviewSheet(
    state: DriveUploadUiState,
    gwsConnected: Boolean,
    onChangeFolderClick: () -> Unit,
    onFileNameChange: (uploadId: String, newName: String) -> Unit,
    onApplyDuplicateRename: (uploadId: String, suggestedName: String) -> Unit,
    onConfirmAllowSameName: (uploadId: String) -> Unit,
    onRemoveItem: (uploadId: String) -> Unit,
    onConnectGws: () -> Unit,
    onUploadOrRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current

    ModalBottomSheet(
        onDismissRequest = { if (!state.isUploading) onDismiss() },
        sheetState = sheetState,
        shape = RectangleShape,
        dragHandle = null,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Googleドライブへ保存",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            // 1. Destination Folder Section (clearly separated)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "保存先フォルダ",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (state.needsFolderReselect) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .clickable(enabled = !state.isUploading) { onChangeFolderClick() }
                        .testTag("upload_destination_folder_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Folder,
                            contentDescription = "保存先フォルダ",
                            tint = if (state.needsFolderReselect) MaterialTheme.colorScheme.error else colors.noteAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.destinationFolder.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.destinationFolder.pathDisplay,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onChangeFolderClick,
                            enabled = !state.isUploading,
                            shape = RectangleShape,
                            modifier = Modifier.testTag("upload_change_folder_button")
                        ) {
                            Text("変更", fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (!state.folderErrorMessage.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = "フォルダエラー",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = state.folderErrorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // GWS disconnected warning (never silently fake local save)
            if (!gwsConnected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Google Workspaceが未連携です",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = "写真やファイルをGoogleドライブに保存するには連携が必要です。連携後も選択中のファイルはそのまま送信できます。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            // 2. Selected Files Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "選択ファイル（${state.items.size}件）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                state.items.forEach { item ->
                    UploadItemCard(
                        item = item,
                        isGlobalUploading = state.isUploading,
                        canRemove = state.items.size > 1 && !state.isUploading && item.status != UploadItemStatus.SUCCEEDED,
                        onNameChange = { onFileNameChange(item.picked.uploadId, it) },
                        onApplyRename = { suggested -> onApplyDuplicateRename(item.picked.uploadId, suggested) },
                        onConfirmSameName = { onConfirmAllowSameName(item.picked.uploadId) },
                        onRemove = { onRemoveItem(item.picked.uploadId) }
                    )
                }
            }

            // Summary / Status banner
            if (!state.summaryMessage.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (state.allFinishedSuccessfully) {
                                colors.gwsSyncedContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .padding(12.dp)
                ) {
                    Text(
                        text = state.summaryMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.allFinishedSuccessfully) colors.gwsSynced else MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 3. Action Buttons
            if (state.allFinishedSuccessfully) {
                Button(
                    onClick = onDismiss,
                    shape = RectangleShape,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("upload_done_button")
                ) {
                    Text("完了")
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDismiss,
                        enabled = !state.isUploading,
                        shape = RectangleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("キャンセル")
                    }
                    if (!gwsConnected) {
                        Button(
                            onClick = onConnectGws,
                            shape = RectangleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("upload_connect_gws_button")
                        ) {
                            Text("GWS連携する")
                        }
                    } else {
                        val canSubmit = !state.isUploading &&
                            state.items.isNotEmpty() &&
                            !state.needsFolderReselect &&
                            !state.hasDuplicateConflict &&
                            state.hasPendingOrFailed
                        Button(
                            onClick = onUploadOrRetry,
                            enabled = canSubmit,
                            shape = RectangleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(48.dp)
                                .testTag("upload_submit_button")
                        ) {
                            if (state.isUploading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("保存中…")
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.CloudUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (state.failedCount > 0) "再試行" else "Driveに保存")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadItemCard(
    item: PendingUploadItem,
    isGlobalUploading: Boolean,
    canRemove: Boolean,
    onNameChange: (String) -> Unit,
    onApplyRename: (String) -> Unit,
    onConfirmSameName: () -> Unit,
    onRemove: () -> Unit
) {
    val colors = LocalLinkPlanColors.current
    val format = NoteFormat.fromMimeType(item.picked.mimeType, item.editableName)
    val isImage = DriveDomainLogic.isSupportedImageMime(item.picked.mimeType, item.editableName)
    val sizeLabel = DriveDomainLogic.formatFileSize(item.picked.sizeBytes) ?: "サイズ不明"

    val statusStripColor = when (item.status) {
        UploadItemStatus.SUCCEEDED -> colors.gwsSynced
        UploadItemStatus.DUPLICATE_CONFLICT -> colors.noteAccent
        UploadItemStatus.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(92.dp)
                .background(statusStripColor)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    if (isImage) {
                        AsyncImage(
                            model = item.picked.uri,
                            contentDescription = item.editableName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = when (format) {
                                NoteFormat.PDF -> Icons.Filled.PictureAsPdf
                                NoteFormat.IMAGE -> Icons.Filled.Image
                                else -> Icons.Filled.Description
                            },
                            contentDescription = format.displayLabel,
                            tint = colors.noteAccent,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NoteFormatBadge(format = format)
                        Text(
                            text = sizeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        when (item.status) {
                            UploadItemStatus.UPLOADING -> CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            UploadItemStatus.SUCCEEDED -> Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "保存完了",
                                tint = colors.gwsSynced,
                                modifier = Modifier.size(18.dp)
                            )
                            UploadItemStatus.DUPLICATE_CONFLICT -> Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = "重複",
                                tint = colors.noteAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            UploadItemStatus.FAILED -> Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "失敗",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            UploadItemStatus.PENDING -> Unit
                        }
                    }

                    TextField(
                        value = item.editableName,
                        onValueChange = onNameChange,
                        enabled = !isGlobalUploading && item.status != UploadItemStatus.SUCCEEDED,
                        label = { Text("ファイル名") },
                        singleLine = true,
                        shape = RectangleShape,
                        colors = flatTextFieldColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (canRemove) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "リストから除外",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (item.status == UploadItemStatus.DUPLICATE_CONFLICT) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.noteContainer)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = item.errorMessage ?: "同じファイル名が保存先に存在します（上書きしません）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item.duplicateSuggestion?.let { suggestion ->
                            Button(
                                onClick = { onApplyRename(suggestion) },
                                shape = RectangleShape,
                                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                            ) {
                                Text(
                                    text = "別名にする",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Button(
                            onClick = onConfirmSameName,
                            shape = RectangleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                        ) {
                            Text(
                                text = "同名のまま保存",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    item.duplicateSuggestion?.let { suggestion ->
                        Text(
                            text = "別名候補: $suggestion",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (item.status == UploadItemStatus.FAILED && !item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
