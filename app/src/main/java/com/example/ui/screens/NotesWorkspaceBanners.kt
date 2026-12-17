package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.BoardStepDescriptor
import com.example.model.BoardStepStatus
import com.example.model.NoteFilterCategory
import com.example.model.NoteSearchScopeMode
import com.example.model.RootFolderStatus
import com.example.ui.components.FixedStepBoard
import com.example.ui.components.MinimalNoteCategoryIndicator
import com.example.ui.components.flatTextFieldColors
import com.example.ui.theme.LocalLinkPlanColors
import com.example.viewmodel.DriveWorkspaceUiState
import com.example.viewmodel.NotesSectionTab
import com.example.viewmodel.RootRecoveryBoardState

@Composable
internal fun NotesSectionHeaderBar(
    workspaceState: DriveWorkspaceUiState,
    gwsConnected: Boolean,
    activeFolderId: String,
    onSelectSectionTab: (NotesSectionTab) -> Unit,
    onNewSubfolder: () -> Unit,
    onOpenCreateBoard: (String) -> Unit,
    onRefreshCurrentFolder: () -> Unit,
    onLaunchPickerImport: () -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            NotesSectionTab.entries.forEach { tab ->
                val selected = workspaceState.sectionTab == tab
                Surface(
                    onClick = { onSelectSectionTab(tab) },
                    shape = RectangleShape,
                    color = if (selected) lpColors.noteAccent else Color.Transparent,
                    modifier = Modifier.weight(1f).height(42.dp).testTag("notes_tab_${tab.name}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) lpColors.onNoteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (workspaceState.sectionTab == NotesSectionTab.FOLDERS && workspaceState.rootStatus is RootFolderStatus.Ready) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onNewSubfolder,
                    shape = RectangleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(40.dp).testTag("new_subfolder_btn")
                ) {
                    Icon(Icons.Filled.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" 新規フォルダ", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = { onOpenCreateBoard(activeFolderId) },
                    shape = RectangleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(40.dp).testTag("open_create_board_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" 資料を追加・作成", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                IconButton(onClick = onRefreshCurrentFolder, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = "最新のDriveフォルダを反映", modifier = Modifier.size(18.dp))
                }
            }
        } else if (workspaceState.sectionTab == NotesSectionTab.IMPORTED && gwsConnected) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onLaunchPickerImport,
                    shape = RectangleShape,
                    modifier = Modifier.weight(1f).height(40.dp).testTag("picker_import_btn")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        text = if (workspaceState.isImportingFromPicker) " 取り込み中…" else " Driveからファイルを取り込む",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun NotesSearchAndFilterBar(
    workspaceState: DriveWorkspaceUiState,
    searchActive: Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSearchModeChange: (NoteSearchScopeMode) -> Unit,
    onFilterCategoryChange: (NoteFilterCategory) -> Unit
) {
    val lpColors = LocalLinkPlanColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextField(
            value = workspaceState.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("LinkPlanフォルダ・取り込んだ資料から検索…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "検索") },
            singleLine = true,
            shape = RectangleShape,
            colors = flatTextFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("notes_search_input")
        )
        if (searchActive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("検索対象: LinkPlan内のみ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        NoteSearchScopeMode.FILENAME_ONLY to "ファイル名",
                        NoteSearchScopeMode.FILENAME_AND_BODY to "本文を含む"
                    ).forEach { (mode, label) ->
                        val active = workspaceState.searchMode == mode
                        Surface(
                            onClick = { onSearchModeChange(mode) },
                            shape = RectangleShape,
                            color = if (active) lpColors.noteAccent else MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) lpColors.onNoteAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
            if (workspaceState.searchMode == NoteSearchScopeMode.FILENAME_AND_BODY && workspaceState.isFullTextTruncated) {
                Text(
                    text = "本文検索は上限件数までの部分結果です。より具体的な語句で絞り込んでください。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.secondaryContainer, RectangleShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("fulltext_truncated_notice")
                )
            }
        }
        MinimalNoteCategoryIndicator(selectedCategory = workspaceState.filterCategory, onSelectCategory = onFilterCategoryChange)
    }
}

@Composable
internal fun DriveRootAndErrorBanner(
    gwsConnected: Boolean,
    rootStatus: RootFolderStatus,
    recoveryBoardState: RootRecoveryBoardState,
    bannerMessage: String?,
    onConnectGws: () -> Unit,
    onRefreshRoot: () -> Unit,
    onRecoveryStep: (Int) -> Unit,
    onRecoverMissingRoot: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!gwsConnected) {
            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer, RectangleShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Driveフォルダを使うにはGoogle Workspace連携が必要です", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onConnectGws, shape = RectangleShape) { Text("連携する") }
            }
        }
        when (rootStatus) {
            is RootFolderStatus.AuthExpired -> Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RectangleShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(rootStatus.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                TextButton(onClick = onConnectGws, shape = RectangleShape) { Text("再連携") }
            }
            is RootFolderStatus.OfflineOrError -> Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, RectangleShape).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(rootStatus.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onRefreshRoot, shape = RectangleShape) { Text("再試行") }
            }
            is RootFolderStatus.MissingNeedsRecovery -> {
                val active = recoveryBoardState.activeStepIndex.coerceIn(0, 1)
                val cells = listOf(
                    BoardStepDescriptor(0, "状況の確認", rootStatus.reason, if (active > 0) BoardStepStatus.COMPLETED else BoardStepStatus.ACTIVE),
                    BoardStepDescriptor(1, "LinkPlanルートフォルダ復旧", null, if (active == 1) BoardStepStatus.ACTIVE else BoardStepStatus.UPCOMING)
                )
                FixedStepBoard(steps = cells, jumpEnabled = !recoveryBoardState.isWorking, onJumpToCompletedStep = onRecoveryStep) { idx ->
                    if (idx == 0) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(rootStatus.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Button(onClick = { onRecoveryStep(1) }, shape = RectangleShape, modifier = Modifier.height(40.dp)) { Text("復旧手順へ進む") }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("既存の他ファイルやゴミ箱データは削除せず、新しい「LinkPlan」ルートフォルダを作成します。", style = MaterialTheme.typography.bodySmall)
                            recoveryBoardState.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            Button(onClick = onRecoverMissingRoot, enabled = !recoveryBoardState.isWorking, shape = RectangleShape, modifier = Modifier.fillMaxWidth().height(44.dp)) {
                                Text(if (recoveryBoardState.isWorking) "作成中…" else "LinkPlanルートフォルダを再作成")
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
        bannerMessage?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RectangleShape).padding(10.dp))
        }
    }
}
