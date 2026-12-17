# LinkPlan 本番化・第2段階レポート（`drive.file` 移行・実フォルダ管理・PDF 導線・Picker 取り込み・Android CI）

- **実施日**: 2026-12-17
- **分岐元ベース**: `production/linkplan-audit` (`53c17a583bcf5c1096b986ed0fe63a2c6d054fc8` / `53c17a5`, Phase 1 監査完了コミット)
- **作業ブランチ**: `production/drive-file-folders`（`main` `04401f2` へは直接変更なし）
- **最新コード検証コミット**: `4010dd08d449a343cc5aeb154e4fee004baa6bdf` (`4010dd0`, PR #2 レビュー指摘 5 点修正＋単体テスト追加)
- **方針範囲と境界**:
  - **実施範囲**: Google Drive の `https://www.googleapis.com/auth/drive.file` 限定移行、実フォルダ管理、属性別作成（Googleドキュメント／Markdown／写真／PDF／ファイル）、PDF 3 導線（スキャン／写真から／メモ出力）＋既存 PDF 取り込み・表示・添付、Google Picker 参照取り込み、Drive 全体同期／全体検索削除、Firestore 非本文保存・旧自動同期メモ非破壊保護、すごろく固定台紙ステップ UI、Android CI（秘密情報なし＋Secrets 優先順位検証）、架空データ単体テスト。
  - **範囲外（未変更）**: 課金 SDK・Free/Pro 機能制限実装、パッケージ名 (`applicationId`) 変更、署名鍵作成、Firebase／Google Cloud Console／OAuth／Play Console 設定変更、家族共有。

---

## 1. アーキテクチャと `drive.file` 移行設計

### 1.1 OAuth スコープ変更（Calendar / Tasks は維持）

| サービス | 変更前 (`53c17a5`) | 変更後 (`production/drive-file-folders`) | 実装箇所 |
| --- | --- | --- | --- |
| **Google Calendar** | `https://www.googleapis.com/auth/calendar` | **変更なし**（増分 `syncToken`・祝日同期維持） | `GwsAuthManager.kt:24`, `GwsSyncService.kt` |
| **Google Tasks** | `https://www.googleapis.com/auth/tasks` | **変更なし**（増分・親/完了/位置変更・繰り返し維持） | `GwsAuthManager.kt:25`, `GwsSyncService.kt` |
| **Google Drive** | `https://www.googleapis.com/auth/drive`（制限付き／年次 CASA 対象） | **`https://www.googleapis.com/auth/drive.file` のみ**（非制限スコープ） | `GwsAuthManager.kt:21-26` |

- `GwsSyncService.kt` / `GwsDiffEngine.kt` から Drive 全体のプル／同期を分離し、Drive 操作は `LinkPlanDriveRepository`（`drive.file` 専用）へ一本化した。

### 1.2 `LinkPlan` ルートフォルダ特定・実フォルダ操作・復旧導線・ページング同期

- **フォルダ ID 保持＋`appProperties` 識別（名前検索のみに依存しない）**:
  - `LinkPlanRootFolderStore`（ユーザー単位で `SharedPreferences` にルートフォルダ ID を永続化）を正本として保持。
  - 初回連携時のみ Drive の `appProperties`（`linkplanRole = "root"`, `linkplanSchema = "2"`）でアプリ作成済みルートを検索し、無ければ新規 `LinkPlan` フォルダを作成して ID を保存する（`LinkPlanRootFolderOps.ensureOrVerifyRootFolder`）。
  - 同名の別フォルダがユーザーのマイドライブにあっても取り違えない。
- **消失／ゴミ箱時の明示的復旧導線**:
  - 保持中の `rootFolderId` に対して `files.get` を実行し、`trashed == true`・フォルダ以外の MIME・`403`/`404` を検出した場合、**裏で黙って再作成せず** `RootFolderStatus.MissingNeedsRecovery` を返す。
  - 画面上部の `DriveRootAndErrorBanner` (`NotesWorkspaceBanners.kt`) で 2 マスの固定台紙（`1. 状況の確認` → `2. LinkPlanルートフォルダ復旧`）を提示し、利用者の明示操作（`recreateRootFolderForRecovery`）でのみ新ルートを作成する。
- **フォルダ子要素更新の完全ページングと安全な消失判定（PR #2 修正1）**:
  - `LinkPlanDriveRepository.refreshFolderChildren` は `nextPageToken` が空になるまで全ページ（既定 100 件/ページ、安全上限 `DEFAULT_MAX_FOLDER_LIST_PAGES = 100`＝最大 10,000 件）を `seenPageTokens` で重複トークンループを検出しながら辿る。
  - **消失判定（未添付レコード削除・添付済みレコードの `DriveAccessState.MISSING` 化）は、`nextPageToken == null` で全件取得完了 (`isListingComplete == true`) を証明できた回のみ実行する**。
  - 安全上限到達や重複トークンで不完全取得となった場合は、取得できた分の追加・更新のみを反映し、消失判定・削除・`MISSING` 化を一切実行せず警告バナー（`FolderRefreshResult.warningMessage`）を表示する。途中ページの API 例外時もバッチ書き込み前に失敗を返し、既存記録を失わない。
- **実サブフォルダ CRUD と循環移動防止**:
  - `LinkPlanFolderMutationOps`（`createSubfolder` / `renameEntry` / `moveEntry`）および `LinkPlanDriveTransferOps.trashEntry` が Google Drive v3 API と Firestore メタデータ (`[[lp:drv2:...]]`) の双方を更新するため、Drive 側で開いても同じ階層構造が見える。
  - `DriveFolderTreeLogic` (`buildBreadcrumb`, `validateFolderName`, `canMoveFolder`, `canMoveFile`, `collectSubtree`) により、禁止文字・同階層の重複フォルダ名・ルート移動・自分自身・現在の親・**子孫フォルダへの移動（循環参照）**を事前拒否する。

### 1.3 属性別作成・保存場所分離・スワイプ絞り込み

- フォルダ内で「資料を追加・作成」を開くと、**保存場所**と**作成属性**（`Googleドキュメント / Markdown / 写真 / PDF / ファイル`）を独立して選択できる。
- 一覧側では既存の `MinimalNoteCategoryIndicator` と横スワイプ（`すべて / ドキュメント / Markdown / PDF / 写真 / ファイル`）をそのままフォルダ内の表示絞り込みとして維持している（`DriveFolderTreeLogic.listDirectChildren`）。
- 汎用ファイル向けに `NoteFormat.FILE` を追加し、`isBinaryMedia` は `PDF / IMAGE / FILE`、`isTextEditableNote` は `DOCUMENT / MARKDOWN / LEGACY_TEXT` と定義した（`Models.kt:165-178`）。

### 1.4 PDF 3 導線・編集非搭載・追加依存・ライセンス

PDF 編集エディタは実装せず、以下の 3 つの新規作成／出力入口と既存 PDF の取り込み・`PdfRenderer` プレビュー・添付のみを実装した。

| PDF 導線 | 実装方式・クラス | 出力・特徴 |
| --- | --- | --- |
| **スキャンしてPDF** | Google 公式 ML Kit Document Scanner (`DocumentScannerClient.kt`) | 複数ページ（最大 50）、台形・色補正、カメラ＋ギャラリー取り込み、`RESULT_FORMAT_PDF` 出力 |
| **写真からPDF** | `AndroidPdfGenerator.generatePdfFromPhotos` + `PdfBitmapDecoder` + `PdfCreationLogic` | 複数写真選択、`movePageUp` / `movePageDown` / 除外による並替、EXIF 回転補正・ダウンサンプリング、A4 (`595x842pt`) 出力、`.tmp` 原子保存で失敗時に破損ファイルを残さない |
| **メモをPDFへ** | `AndroidPdfGenerator.generatePdfFromNote` + `PdfCreationLogic` | 編集済み/確定版の Google ドキュメント・Markdown（Drive から取得した最新本文）を `StaticLayout` で A4 自動改ページ出力（見出し・箇条書き・番号・チェックリスト `[✓]`・引用・コード対応） |
| **既存PDF** | SAF ローカルファイル選択 (`application/pdf`) / Google Picker | `LinkPlan` 指定フォルダへアップロードまたは参照取り込み、`MediaPreviewSheets.kt` の `PdfRenderer` で閲覧・予定/タスク/場所へ添付 |

#### 追加・変更した依存関係とライセンス（GPL 系・不明ライセンスなし）

| ライブラリ / 変更 | バージョン | 用途 | ライセンス / 利用条件 |
| --- | --- | --- | --- |
| `com.google.android.gms:play-services-mlkit-document-scanner` | `16.0.0` | スキャンして PDF（カメラ・台形/色補正・ギャラリー読込） | Google Play Services Terms / Android SDK License（Google 公式、非 GPL） |
| `com.google.android.gms:play-services-auth` | `21.3.0 -> 22.0.0` | Google Picker (`PICKER_OAUTH_TRIGGER`) および Workspace 認可 | Google Play Services Terms / Android SDK License（Google 公式） |
| PDF 生成・閲覧 (`PdfDocument` / `PdfRenderer` / `StaticLayout`) | Android SDK 標準 | 写真から PDF、メモを PDF へ、PDF 表示 | Android SDK（外部ライブラリ追加ゼロ） |
| `androidx.navigation:navigation-compose`, `com.squareup.okhttp3:logging-interceptor` | 2.8.9 / 4.10.0 | **未使用のため `app/build.gradle.kts` からコメントアウト除外** | Apache-2.0 |

> [!WARNING]
> **Play Console 提出前の 16 KB ページサイズ確認事項（ML Kit Document Scanner）**  
> `com.google.android.gms:play-services-mlkit-document-scanner:16.0.0` は一部ネイティブライブラリ（`libyuv-decoder.so` 等）を内包する報告（`googlesamples/mlkit#1020`）がある。Android 15+ 端末向けの Google Play 16 KB ELF アラインメント要件について、本番 AAB 作成時に `./gradlew bundleRelease` 生成物（`apk analyzer` または Play Console 内部テストトラック）で事前検査すること。不適合が出た場合は最新の Play Services BOM／安定版確認または CameraX + `PdfDocument` への切替を判断する。

### 1.5 すごろく固定台紙ステッパー UI（視点固定・現在地進行）

- 「手順がある導線では、台紙を動かさず全マスを見せたまま、完了マスは要約折りたたみ・現在地 1 マスだけを開く」ルールのため、共通コンポーネント `FixedStepBoard`（[FixedStepBoard.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FixedStepBoard.kt)）と純粋状態機械 `DriveCreationBoardReducer`（[DriveCreationBoardLogic.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/model/DriveCreationBoardLogic.kt) + [DriveCreationBoardModels.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/model/DriveCreationBoardModels.kt)）を導入した。
- **適用箇所**:
  1. **フォルダ内資料追加・作成ボード**（[FolderItemCreateBoardSheet.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FolderItemCreateBoardSheet.kt)、[FolderCreateStepContents.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FolderCreateStepContents.kt)、[FolderCreateReviewAndSaveSteps.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FolderCreateReviewAndSaveSteps.kt)）: PDF 4 マス / 写真 3 マス / ファイル 3 マス / テキスト系 2 マスを 1 枚の固定台紙に表示し、`現在地: マス X / N`、左端 3dp アクセント線、`変更` 戻りボタンで完了マスへの遡及が可能。
  2. **LinkPlan ルートフォルダ消失復旧導線**（[NotesWorkspaceBanners.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/screens/NotesWorkspaceBanners.kt)）: `状況の確認` → `LinkPlanルートフォルダ復旧` の 2 マス固定台紙。

### 1.6 Google Picker 取り込みと参照専用添付

- **Google Picker 取り込み**（[DrivePickerClient.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/gws/DrivePickerClient.kt), [LinkPlanDriveQueryAndPreviewOps.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/gws/LinkPlanDriveQueryAndPreviewOps.kt)）:
  - `AuthorizationRequest` に `PICKER_OAUTH_TRIGGER = "true"`, `PICKER_ALLOW_MULTIPLE = "true"`, `setOptOutIncludingGrantedScopes(true)`, `Prompt.CONSENT` を設定し、`drive.file` スコープのみでブラウザベース Picker を起動する受け口を実装。
  - 選択されたファイルは Drive 上で**元の親フォルダを変更しない**（`files.update` の親移動を一切呼ばない）。メタデータのみ取得し、`DriveEntryKind.IMPORTED_FILE`（「取り込んだ資料」タブ）として登録する。フォルダが選ばれた場合は除外カウントしファイルのみ取り込む。
- **参照専用の添付・解除・削除**:
  - 予定・タスク・場所への添付は `EntityLink`（参照 ID のみ）で表現し、添付しても Drive ファイルを移動しない。添付解除（`unlink`）してもファイルを削除しない。
  - ファイルまたは「取り込んだ資料」を削除する際は `DeleteEntryConfirmDialog`（[NoteFolderDialogs.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/screens/NoteFolderDialogs.kt)）で**添付件数を事前警告**する。
  - 削除実行時（[LinkPlanDriveTransferOps.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/gws/LinkPlanDriveTransferOps.kt)）:
    - `IMPORTED_FILE` は元ファイルをゴミ箱に入れず、LinkPlan 内の参照のみ解除／tombstone 化する。
    - 予定・タスク・場所に添付 (`EntityLink`) が残るファイルを削除またはフォルダごと削除した場合は、Firestore ドキュメントを即削除せず `DriveAccessState.TRASHED` / `MISSING` の tombstone を残すことで、リンク先画面に壊れた参照状態（`isBroken == true` と案内・解除導線）を明示表示できる。

---

## 2. 削除した機能と整理した本番阻害要因

### 2.1 削除した旧 Drive 全体機能・重複ファイル・本文検索ページング（PR #2 修正2）

- **Drive 全体同期／全体変更取得の削除**: `GwsSyncService.kt` / `GwsDiffEngine.kt` から Drive 全体差分同期 (`syncDriveIncremental`, Changes API `startPageToken`/`GwsDriveChange`)、Shared Drives 一覧 (`GwsSharedDrive` / `listSharedDrives`)、既存任意フォルダ選択・フルマイドライブブラウズを全削除。
- **全体検索の削除とページング対応の範囲限定検索への置換**:
  - `DriveScopedSearchLogic` と `LinkPlanDriveQueryAndPreviewOps.queryScopedFullTextIds` は、`LinkPlan` 管理下ファイル（`MANAGED_FILE`）と取り込み済み資料（`IMPORTED_FILE`）のみを対象とする。`NoteSearchScopeMode`（`FILENAME_ONLY` と `FILENAME_AND_BODY`）により、将来の **Free = ファイル名検索／Pro = 本文全文検索** を 1 か所で切り替えられる構造とした（課金判定ロジック自体は未実装）。
  - **PR #2 修正2**: `queryScopedFullTextIds` は 50 件/ページで `nextPageToken` を後続ページまで辿り（既定安全上限 `DEFAULT_MAX_SEARCH_PAGES = 20`＝最大 1,000 件、`seenPageTokens` による無限ループ防止あり）、各ページの結果を既知の `knownFileIds` 集合との積集合でフィルタして未知 ID・旧同期メモ ID を完全に除外する。
  - 安全上限到達または重複トークンで打ち切った場合は `ScopedFullTextSearchResult.isTruncated = true` を返し、`DriveWorkspaceUiState.isFullTextTruncated` 経由で検索バー直下に「本文検索は上限件数までの部分結果です。より具体的な語句で絞り込んでください。」を明示表示し、完全結果として誤認させない。
- **重複／廃止 UI コンポーネントの削除**:
  - `app/src/main/java/com/example/ui/components/GwsSyncSheet.kt`（未使用重複シート）を削除。
  - `app/src/main/java/com/example/ui/components/AddNoteEntrySheets.kt`（旧 3 択シート・カメラ/写真シート・レビューシート群）を削除し、固定台紙ボード `FolderItemCreateBoardSheet` へ置換。

### 2.2 今回触れた範囲の本番阻害要因修正

- **PII ログ除去** (`FirestoreErrorHandler.kt`): Firestore エラー時のログ出力からメールアドレス・プロバイダ識別子を除外し、`users/{uid}/...` を `users/[redacted]/...` へマスクした。
- **AI Studio 開発文言除去** (`MapScreen.kt`): ユーザー向け地図上に表示されていた「AI Studio の Secrets パネルに MAPS_API_KEY を設定して…」バナーを削除した。
- **内部実装語の除去** (`PlacesSearchRepository.kt`, `LinkPlanViewModel.kt`): `PLACES_API_KEY未設定`・`Nominatim`・`HTTP 4xx` 等が直接トースト／案内へ出ないよう一般向け表現へ置換した。

---

## 3. データの持ち方・Firestore 非本文保存・旧データ非破壊保護・異常系表示

### 3.1 Firestore の保存形式（Drive 本文を置かない）と旧自動同期メモの非破壊書き込み境界（PR #2 修正3）

- Firestore `users/{uid}/notes/{noteId}` の `content` には、`DriveMetaCodec` が生成するコンパクトなメタデータ封筒のみを保存する:
  `[[lp:drv2:{"v":2,"k":...,"p":...,"sz":...,"mt":...,"tl":...,"st":...}]]`
- **PR #2 修正3（非破壊書き込み境界 `FirestoreNoteWriteDecision`）**:
  - `DriveMetaCodec.prepareNoteForFirestoreWrite(note)` を唯一の書き込み判定正本とし、`WorkspaceRepository.saveNote` および `WorkspaceRepository.applyNotesDiffBatch`（[WorkspaceRepository.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/WorkspaceRepository.kt)）の全書き込み入口で強制適用する。
  - **正常な v2 Drive エントリ／v2 封筒に本文が混入した場合**: `[[lp:drv2:...]]` 部分を抽出・再エンコードして前後へ混入した本文を完全に除去し、`Allow` でメタデータのみを書き込む（Drive 本文は一切 Firestore へ書かない）。
  - **旧自動同期メモ（旧本文直持ち／旧 `[[lp:file:...]]` filemeta／v2 封筒未付与の Drive レコード）**: `RejectLegacyDriveNote` を返す。
    - `saveNote`: Firestore へ一切書き込まず明示的に `Result.failure(IllegalStateException(...))` で拒否する。
    - `applyNotesDiffBatch`: 旧レコードを書き込みバッチから安全に除外してスキップし、既存の Firestore 本文コピーや旧 filemeta を上書きしたり v2 `MANAGED_FILE` へ変換したりしない。
  - `DriveRemoteMapper.markNoteAccessState` も `note.v2Meta == null` の旧レコードには `null` を返し、異常系ステータス更新経路から旧レコードを v2 へ変換しない。
  - **純粋なローカル非 Drive メモ**: 従来どおり `Allow` で保存可能。

### 3.2 ライブ本文取得と取得失敗時の空上書きロック

- Google ドキュメント・Markdown・旧テキストを開く際は `DriveNoteBodyManager.loadNoteBodyFromDrive`（[DriveNoteBodyManager.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/gws/DriveNoteBodyManager.kt)）が Drive API（Docs は `export?mimeType=text/html`、Markdown/テキストは `alt=media`）から直接取得する。
- オフライン・401・403・404 等で取得に失敗した場合は `NoteBodyLoadState.FailedLocked` へ遷移し、`DriveNoteBodyManager.canSaveBody` が `false` を返すため、**編集・保存ボタンがロックされ空文字 `""` で Drive 上の本文を上書きできない**。失敗時に `再読み込み` UI を表示する。

### 3.3 旧自動同期メモの表示・集計での非破壊無視

- Phase 2 より前に `auth/drive` 自動同期で Firestore に取り込まれていた `syncSource == "GWS_DRIVE"` かつ `[[lp:drv2:...]]` でないレコードについては:
  - **利用者の既存 Firestore／Drive データを削除・上書き変換する処理は一切入れない。**
  - 新しいフォルダ一覧 (`listDirectChildren`)、取り込んだ資料 (`listImportedMaterials`)、検索 (`searchKnownItems`)、ホーム直近7日件数集計 (`CalendarDisplayModel.kt`) は `v2Meta` 判定により旧レコードを自動的に無視し、新しい UI を壊さない。

### 3.4 異常系の明示表示

- **オフライン / 一時通信障害**: ルート検証・フォルダ同期・本文読込・プレビュー読込のそれぞれで「再試行 / 再読み込み」導線つきバナーを表示（空一覧偽装・無限リトライをしない）。
- **401 権限失効**: `RootFolderStatus.AuthExpired` または再連携コールバックを起動し、「再連携」アクションを表示。
- **403 / 404 / Drive 側ゴミ箱・移動**: `DriveAccessState.FORBIDDEN` / `MISSING` / `TRASHED` を記録して行表示・プレビューモーダル・添付元で理由（権限なし／削除／ゴミ箱移動）を表示。

---

## 4. Google Picker モバイル導線に必要な外部コンソール設定

※本作業では Google Cloud Console・OAuth 同意画面・Firebase Console の設定変更は一切行っていない。実環境で Google Picker 取り込みを動作させるには、開発者が以下の外部コンソール設定を実施する必要がある。

1. **Google Picker API の有効化**:
   - LinkPlan が利用している同一 Google Cloud プロジェクトで **Google Picker API** (`picker.googleapis.com`) を有効化する（既存の Google Drive API・Calendar API・Tasks API と同じプロジェクト）。
2. **OAuth 2.0 クライアント ID の整合確認**:
   - Android クライアント ID（対象 `applicationId` と署名証明書の SHA-1 指紋の一致）と、Play Services `Identity.getAuthorizationClient` / `CredentialManager` が紐づくウェブアプリケーションクライアント ID が同一 GCP プロジェクト内に構成されていること。
   - **リダイレクト受け口について**: Android 版 Google Picker API (`AuthorizationRequest` + `AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER`) では Google Play 開発者サービスがシステムブラウザ経由の OAuth 選択フローを仲介し、`ActivityResult` の `AuthorizationResult.tokenResponseParams["picked_file_ids"]` へ結果を返す。これに加え `DrivePickerClient.kt`（`DrivePickerParser.parsePickedFileIdsFromRedirectUri`）にカスタムリダイレクト URI クエリ／フラグメント（`picked_file_ids`, `error`）のフォールバック解析も実装済み。自前のバックエンド Web サーバーを用意して OAuth ウェブフローへリダイレクトする構成を採る場合のみ、承認済みリダイレクト URI と App Links / カスタムスキーム設定が必要になる。
3. **OAuth 同意画面（Google Auth Platform）のスコープ更新**:
   - 削除: `https://www.googleapis.com/auth/drive`（制限付き／CASA 対象）
   - 追加／維持: `https://www.googleapis.com/auth/drive.file`（非制限）、`https://www.googleapis.com/auth/calendar`、`https://www.googleapis.com/auth/tasks`。
   - 既定で OAuth 同意画面に旧 `drive` スコープが残っていると審査対象のままになるため、コンソール上のデータアクセス設定から外すこと。

---

## 5. CI・単体テスト・デバッグビルド再現結果と未検証事項

### 5.1 AI Studio 外 CI 構成と最小ビルド再現修正・`MAPS_API_KEY` 優先順位（PR #2 修正4）

本リモート VM からは Gradle / Maven リポジトリ（`services.gradle.org` 等）へ通信できないため、GitHub Actions ワークフロー（[.github/workflows/android-ci.yml](file:///home/antigravity/k1031oct/LinkPlan/.github/workflows/android-ci.yml) ＋ [.github/scripts/ci_report.py](file:///home/antigravity/k1031oct/LinkPlan/.github/scripts/ci_report.py)）を追加し、秘密情報なし・`.env.example` 利用で実ビルド／テストを実行・検証した。再現に必要な最小限のビルド修正は以下の 4 点。

1. `app/build.gradle.kts:52-58`: `${rootDir}/debug.keystore` が存在する場合のみ AI Studio の `debugConfig` 署名を使い、不在時は AGP 標準の debug 署名へ自動フォールバック。
2. **`app/build.gradle.kts:76-88`（PR #2 修正4: `MAPS_API_KEY` 優先順位の保証）**:
   - `defaultConfig.manifestPlaceholders["MAPS_API_KEY"]` の明示代入を削除し、アプリ本体バリアント（`debug` / `release`）のマニフェストは **`secrets-gradle-plugin` v2.0.1（`.env` > `.env.example`）のみが単独で管理する**状態へ戻した。
   - `secrets-gradle-plugin` v2.0.1 はアプリバリアントの `variant.manifestPlaceholders` のみに注入し AGP 9 の `hostTests[HostTestBuilder.UNIT_TEST_TYPE]`（`processDebugUnitTestManifest`）へ注入しないため、`androidComponents.onVariants` で **`HostTestBuilder.UNIT_TEST_TYPE` のみ**へ `variant.manifestPlaceholders.getting("MAPS_API_KEY").orElse("YOUR_GOOGLE_MAPS_API_KEY")` を遅延伝播する構成とした。
   - **CI 実測による優先順位証明**: `.github/workflows/android-ci.yml` の `Verify Secrets .env Precedence (Non-Secret Sentinel)` ステップで、秘密なしビルドの merged manifest に `.env.example` 値が入ること、および一時 `.env` に非秘密ダミー値 (`DUMMY_SECRETS_PRIORITY_CHECK`, `trap` で即削除) を置いた `:app:processDebugMainManifest` では `.env` 側が `.env.example` を上書きして merged manifest へ反映されることを自動検証し、CI Run `#50093963875` で `PASS` を確認した。
3. `GoogleAuthHelper.kt:25-31`: CI の `app/google-services.json` 不在環境で `R.string.default_web_client_id` が未生成でもコンパイルが通るよう `Resources.getIdentifier("default_web_client_id", ...)` による動的解決へ変更（`google-services.json` 同梱ビルド時はそのまま参照される）。
4. `ExampleRobolectricTest.kt:19`: テンプレート残存値 `"My Application"` を `strings.xml` の実アプリ名 `"LinkPlan"` へ整合させた。

### 5.2 実測した CI・単体テスト・デバッグビルド結果（`production/drive-file-folders`）

- **最新コード検証 CI Run**:
  - Push Run: [GitHub Actions Run #50093963875](https://github.com/k1031oct/LinkPlan/actions/runs/50093963875)（対象コミット: `4010dd08d449a343cc5aeb154e4fee004baa6bdf`, 所要時間 6m45s, `success`）
  - PR Run: [GitHub Actions Run #50093974760](https://github.com/k1031oct/LinkPlan/actions/runs/50093974760)（対象コミット: `4010dd08d449a343cc5aeb154e4fee004baa6bdf`, `success`）
- **ビルドコマンド**: `./gradlew testDebugUnitTest assembleDebug --no-daemon --stacktrace --console=plain`（JDK 21 / Android SDK `platforms;android-36.1`, `build-tools;36.1.0`）
- **デバッグ APK 生成結果**: `app-debug.apk`（**28,722,668 bytes**）生成成功（終了コード 0）
- **Secrets 優先順位検証ステップ**: `PASS: .env.example used without .env; temporary non-secret .env overrode merged debug manifest`
- **単体テスト＋Robolectric テスト実測結果**: **83 件実行 / 83 件合格 / 0 件失敗 / 0 件エラー / 0 件スキップ**
  - `CalendarPerfAndSyncDiffTest`: **15 件**
  - `LinkPlanDomainLogicTest`: **12 件**
  - `GwsStartupSyncCoordinatorTest`: **10 件**（Drive 全体同期削除後の Calendar / Tasks 起動時チェック）
  - `LinkPlanAdditionsTest`: **10 件**
  - `HomeTimelineAndHtmlEntityTest`: **9 件**（v2 メタ時刻による直近7日更新・フォルダ除外等）
  - `DriveMediaDomainLogicTest`: **8 件**
  - `DriveFileFoldersTest`: **7 件**（**架空データのみ**: 階層・循環移動防止、属性別作成・スワイプ絞り込み、ルート消失時 `MissingNeedsRecovery` と明示復旧、Picker URI 解析・非移動取り込み・添付中削除 tombstone 化、Firestore 非本文保存＋`FailedLocked` empty-overwrite 防止、検索範囲限定・`FILENAME_ONLY` vs `FILENAME_AND_BODY`・旧自動同期メモ非破壊無視、すごろく固定台紙の1マス展開制御）
  - `DriveReviewFixesTest`: **7 件**（**架空データのみ・PR #2 追加**: 550 件・6 ページ完全取得時の非削除/非 `MISSING`、複数ページ完全取得時の実消失のみ削除/`MISSING` 反映、2 ページ目途中通信失敗時の既存記録保護、上限打ち切り/重複トークンループ時の取得分のみ upsert＋消失判定スキップ、50 件超 3 ページの本文検索後続ページ一致＋未知 ID 除外、本文検索の無限ループ防止＋上限打ち切り時の `isFullTextTruncated` 伝播と切替リセット、旧本文・旧 `[[lp:file:...]]` filemeta の非上書き/非変換＋正常 v2＋v2 本文混入除去）
  - `PdfGenerationRobolectricTest`: **3 件**（**Robolectric SDK 36・架空データのみ**: 複数写真並び替え順 `[140x200, 120x160, 180x120]` のデコード＋A4 3ページ描画、画像欠損時 `.tmp`/出力非残存クリーンアップ、`DOCUMENT` チェックリスト出力＋長文 `MARKDOWN` の A4 複数ページ分割描画）
  - `ExampleRobolectricTest`: **1 件**
  - `ExampleUnitTest`: **1 件**

### 5.3 未検証事項（明記）

以下は本環境の制約およびコンソール／課金外スコープのため**未検証**であり、実機／実プロジェクト環境での結合テストが必要である。

1. 実 Google アカウントでのサインイン（`google-services.json` 同梱環境）・Calendar / Tasks / `drive.file` のライブ OAuth 認可フロー。
2. 実 Google Drive API に対する `LinkPlan` ルートフォルダ作成・再作成・フォルダCRUD・ファイルアップロード／本文取得・書き込みのライブ疎通。
3. Google Cloud Console 上で Picker API 等を設定した後の実機 Android 上での Google Picker ブラウザ起動・複数選択・アプリへの `picked_file_ids` 返却。
4. 実機カメラ撮影および Google Play 開発者サービス経由の ML Kit Document Scanner ライブ動作・初回モデルダウンロード・生成された実 PDF バイナリの `PdfRenderer` 実機表示（今回の Robolectric テストは `PdfDocumentSession` テストダブル経由でページ構成・デコード順・改ページ・失敗時クリーンアップを検証しており、実機 Skia PDF エンコーダ出力バイトと `PdfRenderer` 描画そのものは実機未検証）。
5. Android 15/16 実機および Play Console への AAB アップロードにおける 16 KB ページサイズ適合検査。
6. `firestore.test.js`（Firestore Rules テスト：ローカルに Firebase Emulator / `node_modules` 未導入のため未実行）および `./gradlew connectedDebugAndroidTest`。

---

## 6. 開発ルール点検（新規・変更コード中心）

| ルール項目 | 点検結果 | 実ファイル・数値・根拠 |
| --- | --- | --- |
| **小さいファイル（目安300行）・モジュール化** | **第2段階新規・主要ファイル全 43 ファイルが 300 行以下へ分割完了（最大 297 行）** | PR #2 修正5 で 300 行超だった第2段階の 10 ファイルを責務分割し、**第2段階新規・主要 43 ファイルすべてが 297 行以下**（重複処理なし・正本維持）:<br>- 250–297 行: `NoteEditorSections.kt` (297), `NotesScreen.kt` (293), `NotesDirectoryRows.kt` (285), `NoteEditorSheet.kt` (280), `AndroidPdfGenerator.kt` (275), `DriveDomainLogic.kt` (271), `DriveNoteBodyManager.kt` (266), `NotesWorkspaceBanners.kt` (264), `FolderCreateStepContents.kt` (262), `DriveWorkspaceController.kt` (261), `DriveFolderTreeLogic.kt` (258), `FolderCreateReviewAndSaveSteps.kt` (252)<br>- 150–249 行: `LinkPlanDriveRepository.kt` (247), `DriveWorkspaceEditorOps.kt` (232), `LinkPlanDriveQueryAndPreviewOps.kt` (215), `DriveCreationBoardExecutor.kt` (213), `DriveMetaCodec.kt` (205), `NoteFolderDialogs.kt` (199), `FolderItemCreateBoardSheet.kt` (194), `DrivePickerClient.kt` (189), `FixedStepBoard.kt` (183), `DriveCreationBoardLogic.kt` (183), `LinkPlanDriveTransferOps.kt` (183), `DriveFolderPickerSheet.kt` (161), `NoteFolderMoveDialog.kt` (150)<br>- 149 行以下: `DriveCreationBoardModels.kt` (149), `PdfCreationLogic.kt` (148), `LinkPlanFolderMutationOps.kt` (144), `DriveWorkspaceMutationOps.kt` (142), `DrivePendingFilesUploadOps.kt` (139), `LinkPlanRootFolderOps.kt` (135), `NotesDialogHost.kt` (109), `DriveScopedSearchLogic.kt` (107), `GwsApiFactory.kt` (91), `DriveWorkspaceRootOps.kt` (88), `PdfBitmapDecoder.kt` (88), `DriveRemoteMapper.kt` (86), `NoteEditorHeader.kt` (73), `PdfDocumentSession.kt` (71), `DocumentScannerClient.kt` (71), `DriveUiStates.kt` (59), `LinkPlanRootFolderStore.kt` (59), `DriveFolderModels.kt` (57)<br>**範囲外のため未分割の既存ファイル**: `GwsApis.kt` (324 行：既存の Calendar / Tasks / Drive 共通 API・DTO 定義で Calendar/Tasks 領域を触らないため維持)、および既存大規模画面・中核ファイル（`CalendarViews.kt` 1,812 行、`MapScreen.kt` 2,023 行、`LinkPlanViewModel.kt` 1,784 行、`MainActivity.kt` 1,444 行、`WorkspaceRepository.kt` 852 行 等）。 |
| **重複なし・正本は 1 つ** | **適合** | Drive ルート ID 正本は `LinkPlanRootFolderStore`、メタデータ＆書き込み境界正本は `DriveMetaCodec.prepareNoteForFirestoreWrite`、HTTP/Moshi インスタンスは `GwsApiFactory` へ統合、`GwsSyncSheet.kt` と `AddNoteEntrySheets.kt` の重複シート削除。分割後の Helper 群はすべて単一責務・委譲構造で重複ロジックなし。 |
| **テーマ配色・ライト／ダーク／システム** | **適合** | 変更 UI はすべて `LocalLinkPlanColors.current`（`noteAccent`, `onNoteAccent`, `noteContainer`, `gwsSynced`）と `MaterialTheme.colorScheme` を参照し、ライト／ダーク／全 5 テーマへ自動追従。 |
| **鋭角・枠線なしで配色により領域表現** | **適合** | 新設・更新した全 Drive／ステップ UI で `RoundedCornerShape`・`.border()`・`BorderStroke` 使用ゼロ。`RectangleShape` と背景色面・左端 3dp ストリップのみで領域を表現（部分検索結果通知バー含む）。 |
| **ボタン寸法統一・同カテゴリ隣接** | **概ね良好** | 資料作成・保存・確認のアクションは `heightIn(min = 40.dp)`〜`48.dp`、階層操作（「新規フォルダ」「資料を追加・作成」）や一覧アクション（「フォルダ」／「取り込んだ資料」・カテゴリ絞り込み）を隣接配置。一部一覧行アイコンボタンは 36–40dp 維持。 |
| **すごろく固定台紙ステップ表示** | **適合** | PDF 作成（スキャン／写真から並替／メモ出力）、写真・ファイル追加、ルートフォルダ消失復旧を `FixedStepBoard` で実装し、台紙固定＋現在地 1 マス展開＋完了セルの `変更` 戻り導線を実装。 |
| **フォルダ管理 UI 慣習・情報最小化** | **適合** | 一般的なファイラー慣習に沿ったブレッドクラム階層・サブフォルダ優先＋ファイル一覧・`…` 行メニュー（開く／Drive で開く／名前変更／移動／PDF 出力／削除）・参照解除確認ダイアログを採用。 |
| **既存機能非破壊** | **CI 単体テスト合格** | カレンダー・タスク（繰り返し・親子）・時間軸サマリ・マップ・テーマ・Calendar/Tasks 差分同期の既存／拡張スイート 66 件＋第2段階新規 17 件（合計 83 件）が CI で全合格。 |
