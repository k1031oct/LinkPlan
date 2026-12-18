# LinkPlan 実機確認（release 13）後続修正レポート（ホーム予定強調・メモ拡張子リスト横スワイプ復元）

- **実施日**: 2026-12-18
- **作業ブランチ**: `production/home-next-swipe`（`main` へ直接 push なし）
- **起点ベース**: `main` (`bd821973551819f6c8d5f54bc179da37e27b1bc9` / `bd82197`, Phase 2 統合済み)
- **検証済みコードコミット**: `db64e3224c30840e2d6969d98367352c95261e1f` (`db64e32`)
- **範囲外（未変更）**: 課金 SDK・機能ゲート、パッケージ名 (`applicationId`) 変更、署名鍵・Firebase／GCP／OAuth／Play Console 設定変更、OAuth スコープ変更、家族共有、他画面（ホームの日付スワイプ・カレンダー画面・添付シート）のスワイプ仕様。

---

## 1. 変更点

### 1.1 修正1: ホーム画面の予定の強調（実行中＋次に始まる最も近い 1 件）

1. **正本データ側の派生判定（画面ごとの重複実装なし）**:
   - 新設 [`HomeEventHighlightLogic`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/model/HomeEventHighlightLogic.kt)（58 行）に単一の純粋判定 `resolve(events, nowMillis)` を配置。
   - **対象限定**: `!allDay && !isWorkingLocation && id.isNotBlank()` の時間指定あり予定のみを対象とし、終日予定 (`allDay == true`) と勤務場所 (`workingLocation`) は従来どおり除外・変更なし。
   - **同時成立する 2 状態の独立解決**:
     - `ONGOING`（実行中）: `startEpochMillis <= nowMillis < endEpochMillis` を満たす全対象予定。
     - `NEXT_UPCOMING`（次の 1 件）: `startEpochMillis > nowMillis` を満たす対象予定のうち `startEpochMillis` 最小の 1 件のみ（同開始時刻タイブレークは `title` → `id`）。実行中予定の有無に関わらず独立に解決するため、実行中と次の予定の両方が同時に強調される。
   - [`HomeTimelineBuilder`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/model/HomeTimelineBuilder.kt) の `HomeTimelineRowModel.EventRow` へ `timedHighlight` を持たせ、`buildHubModel` 内で `dataset.visibleDedupedEvents` から 1 回だけ解決して今日・明日の各行へ反映（日跨ぎの未開始予定は開始日側のみを `NEXT_UPCOMING` として 2 重強調を防止）。
2. **全 5 テーマ × ライト／ダーク／システムの既存テーマトークン配色とデザイン言語準拠**:
   - [`resolveHomeEventRowPalette`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/theme/Theme.kt)（`HomeEventRowVisualPalette`）を正本として定義。枠線（`BorderStroke` / `.border()`）や角丸は一切使わず、`RectangleShape`・背景面・左端縦インジケータバーのみで領域を表現。
   - **次に始まる最も近い 1 件 (`NEXT_UPCOMING`)**: 最も視認性の高い強調として背景 `colorScheme.primary`・文字/時刻/左バー `colorScheme.onPrimary`・鋭角バッジ「`次`」（`primaryContainer` / `onPrimaryContainer`）。
   - **実行中 (`ONGOING`)**: 一目で「実行中」と判別できる配色として背景 `colorScheme.secondaryContainer`・文字/時刻 `colorScheme.onSecondaryContainer`・左バー `colorScheme.secondary`・鋭角バッジ「`実行中`」（`secondary` / `onSecondary`）。
   - **通常／終日／勤務場所 (`NONE`)**: 従来の `surface` および終日ティント（`accent` 10% / 16%）・勤務場所トップチップ/ヘッダを無変更で維持。
   - 上記トークンは `PAPER / FOREST / TERRACOTTA / COBALT / SLATE` の全 5 テーマ × ライト／ダーク双方で背景色差と WCAG AA (4.5:1 以上) の文字・バッジコントラストを満たすことを単体テストで自動検証済み。
3. **時間経過・フォアグラウンド復帰での再評価**:
   - [`LinkPlanViewModel`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/viewmodel/LinkPlanViewModel.kt) に `_homeClockMinuteBucket` と `refreshHomeClock()` を追加し、`homeHubState` の `combine` に組み込み。
   - [`MainActivity`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/MainActivity.kt) でホームタブ（`selectedTab == 0`）表示中のみ、`ON_RESUME` および分替わり境界 (`HH:mm:00`) で `viewModel.refreshHomeClock()` を呼ぶようにした。

### 1.2 修正2: メモの拡張子別検出リストの横スワイプ復元

1. **既存スワイプ判定流儀に沿った純粋ドメイン判定**:
   - [`NoteDomainLogic`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/model/NoteDomainLogic.kt)（64 行）に `evaluateCategorySwipe` / `NoteCategorySwipeOutcome` を追加。既存のホーム日付スワイプと同じ横優位判定（`HORIZONTAL_DOMINANCE_RATIO = 1.45f`）と `HomeSwipeNavigationLogic.isWithinEdgeBackZone`（端 24dp 保護）を共有し、左スワイプで次カテゴリ（`ALL → DOCUMENT → MARKDOWN → PDF → IMAGE → FILE`）、右スワイプで前カテゴリへクランプ移動する。
2. **メモ検出リスト限定の再接続（縦スクロール・他画面を壊さない構成）**:
   - 新設 [`NotesCategorySwipeModifier.kt`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/screens/NotesCategorySwipeModifier.kt)（103 行）に `notesDetectionListHorizontalSwipe` を分離し、[`NotesScreen.kt`](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/screens/NotesScreen.kt)（298 行）の `LazyColumn` のみに接続した。
   - 上部クローム行（`section_switch_and_actions`, `drive_status_banner`, `breadcrumbs` 横スクロール, `search_and_category`）の Y 座標領域を除外し、縦方向優位ドラッグ（`abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx) * 1.15f`）時は即座に `LazyColumn` 縦スクロールへ譲る。
   - 他画面（`TodayHubScreen`, `CalendarScreen`, `CalendarViews`, `LinkPlanComponents.horizontalSwipeAction`, `NoteAttachmentPickerSheet`）およびスワイプ以外のメモ動作には一切手を加えていない。

---

## 2. 単体テスト・デバッグビルド結果（`./gradlew testDebugUnitTest assembleDebug`）

本リモート VM からは Gradle / Maven リポジトリへ直接通信できないため、GitHub Actions（JDK 21 / Android SDK `36.1`、秘密情報なし・`.env.example` 使用）上で `./gradlew testDebugUnitTest assembleDebug --no-daemon --stacktrace --console=plain` を実測した。

- **コード検証 CI Run**: [GitHub Actions Run #50208883906](https://github.com/k1031oct/LinkPlan/actions/runs/50208883906)（コミット `db64e32`, 所要時間 3m10s, **success**）
- **デバッグ APK 生成**: `app-debug.apk`（**28,739,052 bytes**）ビルド成功
- **Secrets `.env` 優先順位検証**: `PASS: .env.example used without .env; temporary non-secret .env overrode merged debug manifest`
- **単体テスト＋Robolectric テスト実測**: **90 件実行 / 90 件合格 / 0 件失敗 / 0 件エラー / 0 件スキップ**（架空データのみ）
  - `HomeHighlightAndMemoSwipeTest`（新規追加）: **6 件**
  - `NotesSwipeRobolectricTest`（新規追加・Robolectric SDK 36 Compose UI）: **1 件**
  - 既存＋Phase 2 スイート: `CalendarPerfAndSyncDiffTest` (**15**), `LinkPlanDomainLogicTest` (**12**), `GwsStartupSyncCoordinatorTest` (**10**), `LinkPlanAdditionsTest` (**10**), `HomeTimelineAndHtmlEntityTest` (**9**), `DriveMediaDomainLogicTest` (**8**), `DriveFileFoldersTest` (**7**), `DriveReviewFixesTest` (**7**), `PdfGenerationRobolectricTest` (**3**), `ExampleRobolectricTest` (**1**), `ExampleUnitTest` (**1**)

### 追加した架空データテストの内訳

1. [`HomeHighlightAndMemoSwipeTest.kt`](file:///home/antigravity/k1031oct/LinkPlan/app/src/test/java/com/example/HomeHighlightAndMemoSwipeTest.kt)（純粋 JVM 単体テスト・架空データのみ）:
   - 実行中あり × 次の予定が今日（過去・実行中・次の 1 件・後続・明日を同時判定）
   - 実行中あり × 次の予定が明日（今日残りなし → 今日の実行中＋明日先頭を同時強調）
   - 実行中なし × 次の予定が今日／明日の各ケース（同開始時刻の 1 件選択タイブレーク含む）
   - 対象が無い場合（過去予定のみ・終日予定のみ・`workingLocation` のみ・時間指定タスクのみ・空予定）で強調 0 件
   - 境界値検証（`start == now` → `ONGOING`、`end == now` → `NONE`、日跨ぎ未開始予定は開始日行のみ `NEXT_UPCOMING`）
   - 全 5 テーマ × ライト／ダーク（10 組み合わせ）における背景色分離・バッジラベル・WCAG コントラスト 4.5 以上
   - メモ 6 カテゴリ（`ALL..FILE`）の左右スワイプ遷移・両端クランプ・しきい値未満／縦スクロール優位／端 24dp 保護の拒否
2. [`NotesSwipeRobolectricTest.kt`](file:///home/antigravity/k1031oct/LinkPlan/app/src/test/java/com/example/NotesSwipeRobolectricTest.kt)（Robolectric SDK 36 Compose UI テスト・架空データのみ）:
   - `NotesScreen` 実コンポーザブルに対して検出リスト空白領域およびクリック可能ファイル行上の左／右スワイプを実行し、`onOpenTextEditor` 誤発火ゼロで拡張子カテゴリが切り替わること、縦スクロール (`y` 方向スワイプ) や上部タブ行ドラッグではカテゴリが変わらないことを検証。

---

## 3. 未検証項目（明記）

以下はヘッドレス CI / 架空データテスト環境のため**未検証**であり、実機確認が必要である。

1. **実機ディスプレイでの全テーマ視認性**: `PAPER / FOREST / TERRACOTTA / COBALT / SLATE` の全 5 テーマおよびライト／ダーク／システム設定切替時の実機有機EL・液晶パネル上での発色、行密度、バッジとタイトルの視覚バランス。
2. **実機タッチ操作感と他ジェスチャー競合**: 実機でのメモ一覧の縦スクロールと横スワイプ切り替えの指当たり・感度（`48.dp` しきい値・`1.45` 比率）、OS のシステム戻るジェスチャー（端 24dp ガード境界）との体感干渉有無。
3. **時間経過・`ON_RESUME` 遷移の実機確認**: アプリを開いたまま分境界を跨いだ際やバックグラウンド復帰後に、実行中／次の予定ハイライトが実時刻に追従して切り替わる実機挙動。
4. **実アカウント同期データでの確認**: Google カレンダーの実色 (`calendarColorHex`)・多カレンダー重複・長タイトル省略時の実データ表示、実 Google Drive 接続状態でのメモ拡張子フィルタ切替。
