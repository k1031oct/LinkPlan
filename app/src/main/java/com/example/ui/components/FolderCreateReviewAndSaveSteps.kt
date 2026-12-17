package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DriveCreationBoardReducer
import com.example.model.DriveCreationBoardState
import com.example.model.DriveDomainLogic
import com.example.model.PdfCreateMethod
import com.example.model.PdfCreationLogic
import com.example.ui.theme.LocalLinkPlanColors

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
