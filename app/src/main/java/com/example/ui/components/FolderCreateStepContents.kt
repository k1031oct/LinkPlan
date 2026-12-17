package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DriveCreationBoardReducer
import com.example.model.DriveCreationBoardState
import com.example.model.DriveDomainLogic
import com.example.model.FolderCreateAttribute
import com.example.model.NoteItem
import com.example.model.PdfCreateMethod
import com.example.model.PdfCreationLogic
import com.example.ui.theme.LocalLinkPlanColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Step0AttributeAndFolderContent(
    state: DriveCreationBoardState,
    onChangeTargetFolder: () -> Unit,
    onSelectAttribute: (FolderCreateAttribute) -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp), tint = lpColors.noteAccent)
            Column(modifier = Modifier.weight(1f)) {
                Text("保存先フォルダ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(state.targetFolderPath, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onChangeTargetFolder, shape = RectangleShape, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                Text("フォルダ変更", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }

        Text("作成・追加する種類を選択", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FolderCreateAttribute.entries.forEach { attr ->
                val selected = state.selectedAttribute == attr
                Row(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .background(
                            if (selected) lpColors.noteAccent else lpColors.noteContainer,
                            RectangleShape
                        )
                        .clickable { onSelectAttribute(attr) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("board_attr_${attr.name}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = attr.displayLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selected) lpColors.onNoteAccent else lpColors.noteAccent
                    )
                }
            }
        }
    }
}

@Composable
internal fun Step1PrepareSourceContent(
    state: DriveCreationBoardState,
    exportableMemos: List<NoteItem>,
    onLaunchDocumentScanner: () -> Unit,
    onLaunchMultiPhotoPicker: () -> Unit,
    onSelectMemoForPdf: (NoteItem) -> Unit,
    onLaunchLocalPdfPicker: () -> Unit,
    onLaunchDrivePickerForPdf: () -> Unit,
    onLaunchCamera: () -> Unit,
    onLaunchPhotoPicker: () -> Unit,
    onLaunchLocalFilePicker: () -> Unit,
    onLaunchDrivePickerForAnyFile: () -> Unit
) {
    var showInlineMemoList by remember(state.selectedAttribute, state.pdfMethod) { mutableStateOf(false) }

    when (state.selectedAttribute) {
        FolderCreateAttribute.PDF -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StepSourceActionRow(
                icon = Icons.Filled.DocumentScanner,
                title = PdfCreateMethod.SCAN_TO_PDF.displayLabel,
                subtitle = PdfCreateMethod.SCAN_TO_PDF.subtitle,
                onClick = onLaunchDocumentScanner,
                testTag = "pdf_method_scan"
            )
            StepSourceActionRow(
                icon = Icons.Filled.PhotoLibrary,
                title = PdfCreateMethod.PHOTOS_TO_PDF.displayLabel,
                subtitle = PdfCreateMethod.PHOTOS_TO_PDF.subtitle,
                onClick = onLaunchMultiPhotoPicker,
                testTag = "pdf_method_photos"
            )
            StepSourceActionRow(
                icon = Icons.Filled.Description,
                title = PdfCreateMethod.MEMO_TO_PDF.displayLabel,
                subtitle = PdfCreateMethod.MEMO_TO_PDF.subtitle,
                onClick = { showInlineMemoList = !showInlineMemoList },
                testTag = "pdf_method_memo"
            )
            if (showInlineMemoList) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("PDF化するメモを選択", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    if (exportableMemos.isEmpty()) {
                        Text("出力できるドキュメントまたはMarkdownがありません。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        exportableMemos.take(12).forEach { memo ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 40.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RectangleShape)
                                    .clickable { onSelectMemoForPdf(memo) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(memo.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(memo.noteFormat.displayLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(PdfCreateMethod.EXISTING_PDF.displayLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onLaunchLocalPdfPicker,
                        shape = RectangleShape,
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("端末からPDF", style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                    Button(
                        onClick = onLaunchDrivePickerForPdf,
                        shape = RectangleShape,
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("Driveから取り込み", style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                }
            }
        }
        FolderCreateAttribute.PHOTO -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StepSourceActionRow(
                icon = Icons.Filled.PhotoCamera,
                title = "カメラで撮影",
                subtitle = "今すぐ撮影して現在のフォルダへ保存",
                onClick = onLaunchCamera,
                testTag = "photo_source_camera"
            )
            StepSourceActionRow(
                icon = Icons.Filled.PhotoLibrary,
                title = "端末の写真から選択",
                subtitle = "写真ライブラリから選んでアップロード",
                onClick = onLaunchPhotoPicker,
                testTag = "photo_source_gallery"
            )
        }
        FolderCreateAttribute.FILE -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StepSourceActionRow(
                icon = Icons.Filled.FolderOpen,
                title = "端末のファイルを追加",
                subtitle = "選んだファイルを現在のフォルダへ保存します",
                onClick = onLaunchLocalFilePicker,
                testTag = "file_source_local"
            )
            StepSourceActionRow(
                icon = Icons.Filled.Description,
                title = "Driveから取り込む（Picker参照）",
                subtitle = "元の場所を動かさず「取り込んだ資料」に追加します",
                onClick = onLaunchDrivePickerForAnyFile,
                testTag = "file_source_picker"
            )
        }
        else -> Unit
    }
}

@Composable
internal fun Step2PdfReviewContent(
    state: DriveCreationBoardState,
    onUpdateState: ((DriveCreationBoardState) -> DriveCreationBoardState) -> Unit,
    onAddMorePhotos: () -> Unit,
    onRetakeScan: () -> Unit,
    onPickDifferentFile: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (state.pdfMethod) {
            PdfCreateMethod.PHOTOS_TO_PDF -> {
                Text("ページ順を確認（上から1ページ目になります）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                state.photoPdfPages.forEachIndexed { idx, page ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("${idx + 1}.", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(page.displayName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            DriveDomainLogic.formatFileSize(page.sizeBytes)?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(
                            onClick = {
                                onUpdateState { cur ->
                                    cur.copy(photoPdfPages = PdfCreationLogic.movePageUp(cur.photoPdfPages, idx))
                                }
                            },
                            enabled = idx > 0,
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Filled.ArrowUpward, contentDescription = "上へ", modifier = Modifier.size(16.dp)) }
                        IconButton(
                            onClick = {
                                onUpdateState { cur ->
                                    cur.copy(photoPdfPages = PdfCreationLogic.movePageDown(cur.photoPdfPages, idx))
                                }
                            },
                            enabled = idx < state.photoPdfPages.lastIndex,
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Filled.ArrowDownward, contentDescription = "下へ", modifier = Modifier.size(16.dp)) }
                        IconButton(
                            onClick = { onUpdateState { cur -> DriveCreationBoardReducer.removePhotoPage(cur, page.pageId) } },
                            modifier = Modifier.size(36.dp)
                        ) { Icon(Icons.Filled.Close, contentDescription = "除外", modifier = Modifier.size(16.dp)) }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onAddMorePhotos, shape = RectangleShape, modifier = Modifier.heightIn(min = 40.dp)) {
                        Text("写真を追加")
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = { onUpdateState { DriveCreationBoardReducer.proceedToFinalSaveStep(it) } },
                        enabled = state.photoPdfPages.isNotEmpty(),
                        shape = RectangleShape,
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) { Text("ファイル名設定へ") }
                }
            }
            PdfCreateMethod.SCAN_TO_PDF -> {
                Text("スキャン結果: ${state.scannedPageCount ?: 1}ページのPDF", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onRetakeScan, shape = RectangleShape) { Text("スキャンし直す") }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(onClick = { onUpdateState { DriveCreationBoardReducer.proceedToFinalSaveStep(it) } }, shape = RectangleShape) {
                        Text("ファイル名設定へ")
                    }
                }
            }
            PdfCreateMethod.MEMO_TO_PDF -> {
                Text("対象メモ: ${state.selectedMemoTitle.orEmpty()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("本文を確定版A4レイアウトでPDF出力します（編集エディタは開きません）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = { onUpdateState { DriveCreationBoardReducer.proceedToFinalSaveStep(it) } }, shape = RectangleShape) {
                        Text("ファイル名設定へ")
                    }
                }
            }
            else -> {
                val first = state.pendingFiles.firstOrNull()
                Text(first?.editableName ?: "PDF選択済み", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onPickDifferentFile, shape = RectangleShape) { Text("選び直す") }
                    Spacer(modifier = Modifier.weight(1f))
                    Button(onClick = { onUpdateState { DriveCreationBoardReducer.proceedToFinalSaveStep(it) } }, shape = RectangleShape) {
                        Text("ファイル名設定へ")
                    }
                }
            }
        }
    }
}

@Composable
internal fun FinalSaveStepContent(
    state: DriveCreationBoardState,
    gwsConnected: Boolean,
    onUpdateState: ((DriveCreationBoardState) -> DriveCreationBoardState) -> Unit,
    onConnectGws: () -> Unit,
    onExecuteSave: () -> Unit,
    onDoneClose: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!gwsConnected) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.errorContainer, RectangleShape)
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Driveへ保存するにはGoogle連携が必要です", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                TextButton(onClick = onConnectGws, shape = RectangleShape) { Text("連携") }
            }
        }

        if (state.pendingFiles.size > 1) {
            Text("${state.pendingFiles.size}件のファイルを保存します", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            state.pendingFiles.forEach { file ->
                Text("・ ${file.editableName}${file.errorMessage?.let { " ($it)" }.orEmpty()}", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            TextField(
                value = state.editableOutputName,
                onValueChange = { next ->
                    onUpdateState {
                        it.copy(editableOutputName = next, outputDuplicateSuggestion = null, allowOutputSameNameConfirmed = false, errorMessage = null)
                    }
                },
                label = { Text("保存するファイル名") },
                singleLine = true,
                enabled = !state.isBusy && !state.completedSuccessfully,
                shape = RectangleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        val dupSuggestion = state.outputDuplicateSuggestion
        if (!dupSuggestion.isNullOrBlank() && !state.completedSuccessfully) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondaryContainer, RectangleShape)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("同名ファイルが存在するため上書きしません。名前を変更するか確認してください。", style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onUpdateState { cur ->
                                val nextFiles = if (cur.pendingFiles.size == 1) {
                                    listOf(cur.pendingFiles.first().copy(editableName = dupSuggestion, duplicateSuggestion = null, errorMessage = null))
                                } else cur.pendingFiles
                                cur.copy(editableOutputName = dupSuggestion, pendingFiles = nextFiles, outputDuplicateSuggestion = null, errorMessage = null)
                            }
                        },
                        shape = RectangleShape,
                        modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                    ) { Text("「$dupSuggestion」へ変更", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    TextButton(
                        onClick = {
                            onUpdateState { it.copy(allowOutputSameNameConfirmed = true, outputDuplicateSuggestion = null, errorMessage = null) }
                        },
                        shape = RectangleShape,
                        modifier = Modifier.heightIn(min = 40.dp)
                    ) { Text("同名で作成") }
                }
            }
        }

        state.errorMessage?.let { err ->
            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        if (state.completedSuccessfully) {
            Text(state.statusMessage ?: "保存が完了しました", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = LocalLinkPlanColors.current.gwsSynced)
            Button(onClick = onDoneClose, shape = RectangleShape, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("閉じる")
            }
        } else {
            Button(
                onClick = onExecuteSave,
                enabled = gwsConnected && !state.isBusy,
                shape = RectangleShape,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("board_execute_save_btn")
            ) {
                if (state.isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("保存中…")
                } else {
                    Text("${state.targetFolderPath} へ保存")
                }
            }
        }
    }
}

@Composable
private fun StepSourceActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = LocalLinkPlanColors.current.noteAccent)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
