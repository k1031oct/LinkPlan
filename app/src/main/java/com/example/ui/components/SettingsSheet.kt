package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AppThemeId
import com.example.model.CalendarViewMode
import com.example.model.GwsCalendarInfo
import com.example.model.GwsSyncState
import com.example.model.HolidayCountry
import com.example.model.RootFolderStatus
import com.example.model.ThemeMode
import com.example.model.WeekStartDay
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.LocalLinkPlanColors
import com.example.ui.theme.adjustCalendarColorForSurface
import com.example.ui.theme.themeSwatchPreviewFor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    currentTheme: AppThemeId,
    onSelectTheme: (AppThemeId) -> Unit,
    currentThemeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
    calendarViewMode: CalendarViewMode,
    onSelectDefaultCalendarViewMode: (CalendarViewMode) -> Unit,
    weekStartDay: WeekStartDay,
    onSelectWeekStartDay: (WeekStartDay) -> Unit,
    holidayCountry: HolidayCountry,
    holidayStatusMessage: String?,
    onSelectHolidayCountry: (HolidayCountry) -> Unit,
    calendars: List<GwsCalendarInfo>,
    calendarsLoading: Boolean,
    calendarsError: String?,
    visibleCalendarIds: Set<String>?,
    writeCalendarId: String,
    onToggleCalendarVisibility: (String) -> Unit,
    onSelectWriteCalendar: (String) -> Unit,
    onRefreshCalendars: () -> Unit,
    syncState: GwsSyncState,
    onConnectGws: () -> Unit,
    onSyncNow: () -> Unit,
    rootFolderStatus: RootFolderStatus,
    onVerifyRootFolder: () -> Unit,
    userEmail: String?,
    appVersionName: String,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLinkPlanColors.current
    val isDark = LocalIsDarkTheme.current
    val timeFmt = remember { SimpleDateFormat("M/d HH:mm:ss", Locale.JAPAN) }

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 22.dp)
                .testTag("settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "設定",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("settings_close_button")
                ) {
                    Text(
                        text = "閉じる",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // 1. Appearance Mode (System / Light / Dark)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(title = "外観モード")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = mode == currentThemeMode
                        Surface(
                            onClick = { onSelectThemeMode(mode) },
                            shape = RectangleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .testTag("settings_theme_mode_${mode.wireValue}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = mode.displayLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 2. Color Theme Palette (5 dual-mode themes, compact name + swatch preview)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(title = "配色テーマ")
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppThemeId.entries.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { themeId ->
                                ThemeOptionTile(
                                    themeId = themeId,
                                    isDarkPreview = isDark,
                                    selected = currentTheme == themeId,
                                    onClick = { onSelectTheme(themeId) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 3. Calendar Settings: Week Start Day, Holidays, Default View
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsSectionHeader(title = "カレンダー設定")

                // Week start day
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    WeekStartDay.entries.forEach { day ->
                        val selected = day == weekStartDay
                        Surface(
                            onClick = { onSelectWeekStartDay(day) },
                            shape = RectangleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("settings_week_start_${day.wireValue}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "${day.displayLabel}始まり",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Holiday country dropdown
                var holidayMenuOpen by remember { mutableStateOf(false) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RectangleShape)
                                .clickable { holidayMenuOpen = true }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("settings_holiday_country_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "祝日表示",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = holidayCountry.displayLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "祝日対象地域を選択",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        DropdownMenu(
                            expanded = holidayMenuOpen,
                            onDismissRequest = { holidayMenuOpen = false }
                        ) {
                            HolidayCountry.entries.forEach { country ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = country.displayLabel,
                                            fontWeight = if (country == holidayCountry) FontWeight.Bold else FontWeight.Normal,
                                            color = if (country == holidayCountry) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        holidayMenuOpen = false
                                        onSelectHolidayCountry(country)
                                    },
                                    modifier = Modifier.testTag("settings_holiday_option_${country.wireValue}")
                                )
                            }
                        }
                    }
                    if (!holidayStatusMessage.isNullOrBlank()) {
                        Text(
                            text = holidayStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Default view mode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CalendarViewMode.entries.forEach { mode ->
                        val selected = mode == calendarViewMode
                        Surface(
                            onClick = { onSelectDefaultCalendarViewMode(mode) },
                            shape = RectangleShape,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("settings_calendar_mode_${mode.wireValue}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = mode.displayLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 4. Google Workspace sync + Calendar Visibility + Default Write Calendar
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(title = "Google Workspace 連携・カレンダー管理")

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RectangleShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                syncState.syncing -> "同期中…"
                                syncState.connected -> "連携済み"
                                syncState.needsReauth -> "再連携が必要"
                                else -> "未連携"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                syncState.needsReauth -> MaterialTheme.colorScheme.error
                                syncState.connected -> colors.gwsSynced
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                        syncState.lastSyncMillis?.let { ts ->
                            Text(
                                text = "最終 ${timeFmt.format(Date(ts))}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (!syncState.statusMessage.isNullOrBlank()) {
                        Text(
                            text = syncState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (syncState.calendarCount > 0 || syncState.tasksCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SyncCountTile("予定", syncState.calendarCount, colors.calendarAccent, Modifier.weight(1f))
                            SyncCountTile("タスク", syncState.tasksCount, colors.taskAccent, Modifier.weight(1f))
                        }
                    }

                    if (!syncState.errorMessage.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.errorContainer, RectangleShape)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "エラー",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = syncState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }

                    if (syncState.connected) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !syncState.syncing,
                            shape = RectangleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_gws_sync_now_button")
                        ) {
                            if (syncState.syncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("同期中…")
                            } else {
                                Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("今すぐ同期")
                            }
                        }
                    } else {
                        Button(
                            onClick = onConnectGws,
                            enabled = !syncState.syncing,
                            shape = RectangleShape,
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_gws_connect_button")
                        ) {
                            Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (syncState.needsReauth) "Google Workspaceを再連携" else "Google Workspaceを連携")
                        }
                    }
                }

                // Calendar visibility & write target section
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RectangleShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "表示するGoogleカレンダー",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (syncState.connected) {
                            IconButton(
                                onClick = onRefreshCalendars,
                                enabled = !calendarsLoading,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("settings_refresh_calendars_button")
                            ) {
                                if (calendarsLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = "カレンダー一覧を更新",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!calendarsError.isNullOrBlank()) {
                        Text(
                            text = calendarsError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (!syncState.connected && calendars.isEmpty()) {
                        Text(
                            text = "Google Workspace連携後にカレンダー一覧を取得し、表示切替と新規予定の保存先を設定できます。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (calendars.isEmpty()) {
                        Text(
                            text = if (calendarsLoading) "カレンダー一覧を読み込み中…" else "表示可能なカレンダーが見つかりません。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            calendars.forEach { cal ->
                                val isVisible = visibleCalendarIds == null || visibleCalendarIds.contains(cal.id)
                                val swatchColor = adjustCalendarColorForSurface(
                                    hex = cal.backgroundColorHex,
                                    isDark = isDark,
                                    fallback = colors.calendarAccent
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surface, RectangleShape)
                                        .clickable { onToggleCalendarVisibility(cal.id) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("settings_calendar_toggle_${cal.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(28.dp)
                                            .background(swatchColor)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cal.summary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (cal.primary) {
                                                Text(
                                                    text = "メイン",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            if (!cal.isWritable) {
                                                Text(
                                                    text = "閲覧のみ",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    Switch(
                                        checked = isVisible,
                                        onCheckedChange = {
                                            onToggleCalendarVisibility(cal.id)
                                        }
                                    )
                                }
                            }
                        }

                        // Default write calendar selector (writable calendars ONLY)
                        val writableCalendars = calendars.filter { it.isWritable }
                        if (writableCalendars.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "新規予定の保存先カレンダー",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                writableCalendars.forEach { cal ->
                                    val selected = (writeCalendarId == cal.id) ||
                                        (writeCalendarId == "primary" && cal.primary)
                                    val calColor = adjustCalendarColorForSurface(
                                        hex = cal.backgroundColorHex,
                                        isDark = isDark,
                                        fallback = colors.calendarAccent
                                    )
                                    Surface(
                                        onClick = { onSelectWriteCalendar(if (cal.primary) "primary" else cal.id) },
                                        shape = RectangleShape,
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.testTag("settings_write_calendar_${cal.id}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .background(calColor)
                                            )
                                            Text(
                                                text = if (cal.primary) "${cal.summary}（メイン）" else cal.summary,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = "選択中",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Google Drive LinkPlan folder state (drive.file scoped)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(title = "Google ドライブ (LinkPlanフォルダ)")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RectangleShape)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = "LinkPlanフォルダ",
                        tint = colors.noteAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = when (rootFolderStatus) {
                                is RootFolderStatus.Ready -> "${rootFolderStatus.rootName} 準備完了"
                                is RootFolderStatus.Checking -> "フォルダを確認中…"
                                is RootFolderStatus.MissingNeedsRecovery -> "ルートフォルダが見つかりません（メモ画面から復旧可）"
                                is RootFolderStatus.AuthExpired -> rootFolderStatus.message
                                is RootFolderStatus.OfflineOrError -> rootFolderStatus.message
                                RootFolderStatus.NotConnected -> "Google Workspace連携後に自動作成されます"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "LinkPlan作成フォルダとPickerで選んだ資料のみにアクセスします",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        onClick = onVerifyRootFolder,
                        enabled = syncState.connected && rootFolderStatus !is RootFolderStatus.Checking,
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("settings_verify_drive_root_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "確認",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (syncState.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 6. Account & Sign out
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsSectionHeader(title = "アカウント")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RectangleShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!userEmail.isNullOrBlank()) {
                        Text(
                            text = userEmail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        onClick = {
                            onDismiss()
                            onSignOut()
                        },
                        shape = RectangleShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_sign_out_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "サインアウト",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "サインアウト",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 7. App info
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LinkPlan",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "バージョン $appVersionName",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun ThemeOptionTile(
    themeId: AppThemeId,
    isDarkPreview: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val swatch = themeSwatchPreviewFor(themeId, isDarkPreview)
    val bgColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }

    Column(
        modifier = modifier
            .background(bgColor, RectangleShape)
            .clickable(onClick = onClick)
            .testTag("settings_theme_${themeId.wireValue}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(if (selected) MaterialTheme.colorScheme.primary else swatch.primary.copy(alpha = 0.3f))
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(modifier = Modifier.weight(1.4f).height(12.dp).background(swatch.background))
                Box(modifier = Modifier.weight(1f).height(12.dp).background(swatch.primary))
                Box(modifier = Modifier.weight(0.8f).height(12.dp).background(swatch.secondary))
                Box(modifier = Modifier.weight(0.6f).height(12.dp).background(swatch.ink))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = themeId.displayLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "選択中",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncCountTile(
    label: String,
    count: Int,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface, RectangleShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "$count",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = accent
        )
    }
}
