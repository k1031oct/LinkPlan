# LinkPlan 本番化・第2段階レポート（`drive.file` 移行・実フォルダ管理・PDF 導線・Picker 取り込み・Android CI）

- **実施日**: 2026-12-17
- **分岐元ベース**: `production/linkplan-audit` (`53c17a583bcf5c1096b986ed0fe63a2c6d054fc8` / `53c17a5`, Phase 1 監査完了コミット)
- **作業ブランチ**: `production/drive-file-folders`（`main` `04401f2` へは直接変更なし）
- **最新検証済みコードコミット**: `3dc20b2671f39c3a12cf08196e686df9b4a88b1b` (`3dc20b2`)
- **方針範囲と境界**:
  - **実施範囲**: Google Drive の `https://www.googleapis.com/auth/drive.file` 限定移行、実フォルダ管理、属性別作成（Googleドキュメント／Markdown／写真／PDF／ファイル）、PDF 3 導線（スキャン／写真から／メモ出力）＋既存 PDF 取り込み・表示・添付、Google Picker 参照取り込み、Drive 全体同期／全体検索削除、Firestore 非本文保存、すごろく固定台紙ステップ UI、Android CI（秘密情報なし）、架空データ単体テスト。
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

### 1.2 `LinkPlan` ルートフォルダ特定・実フォルダ操作・復旧導線

- **フォルダ ID 保持＋`appProperties` 識別（名前検索のみに依存しない）**:
  - `LinkPlanRootFolderStore`（ユーザー単位で `SharedPreferences` にルートフォルダ ID を永続化）を正本として保持。
  - 初回連携時のみ Drive の `appProperties`（`linkplanRole = "root"`, `linkplanSchema = "2"`）でアプリ作成済みルートを検索し、無ければ新規 `LinkPlan` フォルダを作成して ID を保存する（`LinkPlanDriveRepository.ensureOrVerifyRootFolder`）。
  - 同名の別フォルダがユーザーのマイドライブにあっても取り違えない。
- **消失／ゴミ箱時の明示的復旧導線**:
  - 保持中の `rootFolderId` に対して `files.get` を実行し、`trashed == true`・フォルダ以外の MIME・`403`/`404` を検出した場合、**裏で黙って再作成せず** `RootFolderStatus.MissingNeedsRecovery` を返す。
  - 画面上部の `DriveRootAndErrorBanner` (`NotesWorkspaceBanners.kt`) で 2 マスの固定台紙（`1. 状況の確認` → `2. LinkPlanルートフォルダ復旧`）を提示し、利用者の明示操作（`recreateRootFolderForRecovery`）でのみ新ルートを作成する。
- **実サブフォルダ CRUD と循環移動防止**:
  - `createSubfolder` / `renameEntry` / `moveEntry` / `trashEntry` が Google Drive v3 API と Firestore メタデータ (`[[lp:drv2:...]]`) の双方を更新するため、Drive 側で開いても同じ階層構造が見える。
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
| **写真からPDF** | `AndroidPdfGenerator.generatePdfFromPhotos` + `PdfCreationLogic` | 複数写真選択、`movePageUp` / `movePageDown` / 除外による並替、EXIF 回転補正・ダウンサンプリング、A4 (`595x842pt`) 出力、`.tmp` 原子保存で失敗時に破損ファイルを残さない |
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

- 「手順がある導線では、台紙を動かさず全マスを見せたまま、完了マスは要約折りたたみ・現在地 1 マスだけを開く」ルールのため、共通コンポーネント `FixedStepBoard`（[FixedStepBoard.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FixedStepBoard.kt)）と純粋状態機械 `DriveCreationBoardReducer`（[DriveCreationBoardLogic.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/model/DriveCreationBoardLogic.kt)）を導入した。
- **適用箇所**:
  1. **フォルダ内資料追加・作成ボード**（[FolderItemCreateBoardSheet.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FolderItemCreateBoardSheet.kt)、[FolderCreateStepContents.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FolderCreateStepContents.kt)、[FolderCreateReviewAndSaveSteps.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/components/FolderCreateReviewAndSaveSteps.kt)）: PDF 4 マス / 写真 3 マス / ファイル 3 マス / テキスト系 2 マスを 1 枚の固定台紙に表示し、`現在地: マス X / N`、左端 3dp アクセント線、`変更` 戻りボタンで完了マスへの遡及が可能。
  2. **LinkPlan ルートフォルダ消失復旧導線**（[NotesWorkspaceBanners.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/ui/screens/NotesWorkspaceBanners.kt)）: `状況の確認` → `LinkPlanルートフォルダ復旧` の 2 マス固定台紙。

### 1.6 Google Picker 取り込みと参照専用添付

- **Google Picker 取り込み**（[DrivePickerClient.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/gws/DrivePickerClient.kt)）:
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

### 2.1 削除した旧 Drive 全体機能・重複ファイル

- **Drive 全体同期／全体変更取得の削除**: `GwsSyncService.kt` / `GwsDiffEngine.kt` から Drive 全体差分同期 (`syncDriveIncremental`, Changes API `startPageToken`/`GwsDriveChange`)、Shared Drives 一覧 (`GwsSharedDrive` / `listSharedDrives`)、既存任意フォルダ選択・フルマイドライブブラウズを全削除。
- **全体検索の削除と範囲限定検索への置換**: `DriveScopedSearchLogic` と `LinkPlanDriveRepository.queryScopedFullTextIds` は、`LinkPlan` 管理下ファイル（`MANAGED_FILE`）と取り込み済み資料（`IMPORTED_FILE`）のみを対象とする。`NoteSearchScopeMode`（`FILENAME_ONLY` と `FILENAME_AND_BODY`）により、将来の **Free = ファイル名検索／Pro = 本文全文検索** を 1 か所で切り替えられる構造とした（課金判定ロジック自体は未実装）。API が返した未知ファイル ID や旧同期メモ ID が混ざっても、ローカル管理集合との積集合で完全に除外する。
- **重複／廃止 UI コンポーネントの削除**:
  - `app/src/main/java/com/example/ui/components/GwsSyncSheet.kt`（未使用重複シート）を削除。
  - `app/src/main/java/com/example/ui/components/AddNoteEntrySheets.kt`（旧 3 択シート・カメラ/写真シート・レビューシート群）を削除し、固定台紙ボード `FolderItemCreateBoardSheet` へ置換。

### 2.2 今回触れた範囲の本番阻害要因修正

- **PII ログ除去** (`FirestoreErrorHandler.kt`): Firestore エラー時のログ出力からメールアドレス・プロバイダ識別子を除外し、`users/{uid}/...` を `users/[redacted]/...` へマスクした。
- **AI Studio 開発文言除去** (`MapScreen.kt`): ユーザー向け地図上に表示されていた「AI Studio の Secrets パネルに MAPS_API_KEY を設定して…」バナーを削除した。
- **内部実装語の除去** (`PlacesSearchRepository.kt`, `LinkPlanViewModel.kt`): `PLACES_API_KEY未設定`・`Nominatim`・`HTTP 4xx` 等が直接トースト／案内へ出ないよう一般向け表現へ置換した。

---

## 3. データの持ち方・Firestore 非本文保存・旧データ移行・異常系表示

### 3.1 Firestore の保存形式（Drive 本文を置かない）

- Firestore `users/{uid}/notes/{noteId}` の `content` には、`DriveMetaCodec` が生成するコンパクトなメタデータ封筒のみを保存する:
  `[[lp:drv2:<v>|<kind>|<parentFolderId>|<sizeBytes>|<modifiedEpochMillis>|<accessState>|<thumbnailLink>]]`
- `WorkspaceRepository.saveNote` と `WorkspaceRepository.applyNotesDiffBatch`（[WorkspaceRepository.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/WorkspaceRepository.kt)）の**全書き込み入口で `DriveMetaCodec.sanitizeNoteForFirestore(note)` を強制適用**し、誤って Drive 本文文字列が渡されても保存前にメタデータ表現へ正規化する（ローカル Drive ファイル以外は本文を一切 Firestore へ書かない）。

### 3.2 ライブ本文取得と取得失敗時の空上書きロック

- Google ドキュメント・Markdown・旧テキストを開く際は `DriveNoteBodyManager.loadNoteBodyFromDrive`（[DriveNoteBodyManager.kt](file:///home/antigravity/k1031oct/LinkPlan/app/src/main/java/com/example/data/gws/DriveNoteBodyManager.kt)）が Drive API（Docs は `export?mimeType=text/html`、Markdown/テキストは `alt=media`）から直接取得する。
- オフライン・401・403・404 等で取得に失敗した場合は `NoteBodyLoadState.FailedLocked` へ遷移し、`DriveNoteBodyManager.canSaveBody` が `false` を返すため、**編集・保存ボタンがロックされ空文字 `""` で Drive 上の本文を上書きできない**。失敗時に `再読み込み` UI を表示する。

### 3.3 旧自動同期メモの扱い（非破壊・自動無視）

- Phase 2 より前に `auth/drive` 自動同期で Firestore に取り込まれていた `syncSource == "GWS_DRIVE"` かつ `[[lp:drv2:...]]` でないレコード（旧本文直持ち／旧 `[[lp:file:...]]`）については:
  - **利用者の既存 Firestore／Drive データを削除する処理は一切入れない。**
  - 新しいフォルダ一覧 (`listDirectChildren`)、取り込んだ資料 (`listImportedMaterials`)、検索 (`searchKnownItems`)、ホーム直近7日件数集計 (`CalendarDisplayModel.kt`) は `DriveMetaCodec.isLegacyAutoSyncedDriveNote` / `v2Meta` 判定により旧レコードを自動的に無視し、新しい UI を壊さない。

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

### 5.1 AI Studio 外 CI 構成と最小ビルド再現修正

本リモート VM からは Gradle / Maven リポジトリ（`services.gradle.org` 等）へ通信できないため、GitHub Actions ワークフロー（[.github/workflows/android-ci.yml](file:///home/antigravity/k1031oct/LinkPlan/.github/workflows/android-ci.yml) ＋ [.github/scripts/ci_report.py](file:///home/antigravity/k1031oct/LinkPlan/.github/scripts/ci_report.py)）を追加し、秘密情報なし・`.env.example` 利用で実ビルド／テストを実行・検証した。再現に必要な最小限のビルド修正は以下の 4 点。

1. `app/build.gradle.kts:52-58`: `${rootDir}/debug.keystore` が存在する場合のみ AI Studio の `debugConfig` 署名を使い、不在時は AGP 標準の debug 署名へ自動フォールバック。
2. `app/build.gradle.kts:21-22`: `defaultConfig.manifestPlaceholders["MAPS_API_KEY"]` に `.env.example` 同等フォールバックを設定し、`isIncludeAndroidResources = true` 下の AGP 9 `processDebugUnitTestManifest` マニフェストマージを成功させた（アプリ本体側は引き続き `secrets-gradle-plugin` が `.env`/`.env.example` を適用）。
3. `GoogleAuthHelper.kt:25-31`: CI の `app/google-services.json` 不在環境で `R.string.default_web_client_id` が未生成でもコンパイルが通るよう `Resources.getIdentifier("default_web_client_id", ...)` による動的解決へ変更（`google-services.json` 同梱ビルド時はそのまま参照される）。
4. `ExampleRobolectricTest.kt:19`: テンプレート残存値 `"My Application"` を `strings.xml` の実アプリ名 `"LinkPlan"` へ整合させた。

### 5.2 実測した CI・単体テスト・デバッグビルド結果（`production/drive-file-folders`）

- **最新コード検証 CI Run**: [GitHub Actions Run #50081249392](https://github.com/k1031oct/LinkPlan/actions/runs/50081249392)（対象コミット: `3dc20b2671f39c3a12cf08196e686df9b4a88b1b`, 所要時間 5m54s）
- **ビルドコマンド**: `./gradlew testDebugUnitTest assembleDebug --no-daemon --stacktrace --console=plain`（JDK 21 / Android SDK `platforms;android-36.1`, `build-tools;36.1.0`）
- **デバッグ APK 生成結果**: `app-debug.apk`（**28,706,284 bytes**）生成成功（終了コード 0）
- **単体テスト＋Robolectric テスト実測結果**: **76 件実行 / 76 件合格 / 0 件失敗 / 0 件エラー / 0 件スキップ**
  - `CalendarPerfAndSyncDiffTest`: **15 件**
  - `LinkPlanDomainLogicTest`: **12 件**
  - `GwsStartupSyncCoordinatorTest`: **10 件**（Drive 全体同期削除後の Calendar / Tasks 起動時チェック）
  - `LinkPlanAdditionsTest`: **10 件**
  - `HomeTimelineAndHtmlEntityTest`: **9 件**（v2 メタ時刻による直近7日更新・フォルダ除外等）
  - `DriveMediaDomainLogicTest`: **8 件**
  - `DriveFileFoldersTest`: **7 件**（**架空データのみ**: 階層・循環移動防止、属性別作成・スワイプ絞り込み、ルート消失時 `MissingNeedsRecovery` と明示復旧、Picker URI 解析・非移動取り込み・添付中削除 tombstone 化、Firestore 非本文保存＋`FailedLocked`  empty-overwrite 防止、検索範囲限定・`FILENAME_ONLY` vs `FILENAME_AND_BODY`・旧自動同期メモ非破壊無視、すごろく固定台紙の1マス展開制御）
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
6. `firestore.test.js`（ローカルに Firebase Emulator / `node_modules` 未導入のため未実行）および `./gradlew connectedDebugAndroidTest`。

---

## 6. 開発ルール点検（新規・変更コード中心）

| ルール項目 | 点検結果 | 実ファイル・数値・根拠 |
| --- | --- | --- |
| **小さいファイル（目安300行）・モジュール化** | **新設・主要改修の分割完了／既存画面は範囲外の大規模リファクタ抑止** | Phase 2 新規／主要モジュール 31 ファイル（合計 7,131 行）へ役割分離。例: `DriveMetaCodec.kt` (210行), `DriveScopedSearchLogic.kt` (107行), `PdfCreationLogic.kt` (148行), `DriveRemoteMapper.kt` (88行), `GwsApiFactory.kt` (91行), `LinkPlanRootFolderStore.kt` (59行), `PdfDocumentSession.kt` (71行), `DocumentScannerClient.kt` (71行), `FixedStepBoard.kt` (183行), `FolderItemCreateBoardSheet.kt` (194行), `DriveFolderPickerSheet.kt` (161行), `DrivePickerClient.kt` (189行), `DriveNoteBodyManager.kt` (266行), `DriveWorkspaceEditorOps.kt` (232行), `FolderCreateStepContents.kt` (262行), `FolderCreateReviewAndSaveSteps.kt` (252行), `NotesDirectoryRows.kt` (285行), `NotesWorkspaceBanners.kt` (252行), `NoteEditorSections.kt` (297行), `NotesScreen.kt` (313行), `NoteEditorSheet.kt` (318行), `DriveFolderTreeLogic.kt` (311行), `DriveCreationBoardExecutor.kt` (329行), `DriveCreationBoardLogic.kt` (330行), `NoteFolderDialogs.kt` (334行), `LinkPlanDriveTransferOps.kt` (337行), `AndroidPdfGenerator.kt` (350行), `DriveWorkspaceController.kt` (366行), `LinkPlanDriveRepository.kt` (396行)。<br>既存肥大ファイルのうち今回は大規模リファクタ対象外の画面（`CalendarViews.kt` 1,812行、`MapScreen.kt` 2,023行、`LinkPlanViewModel.kt` 1,784行等）は Drive 領域の切り出しのみ実施。 |
| **重複なし・正本は 1 つ** | **適合** | Drive ルート ID 正本は `LinkPlanRootFolderStore`、メタデータ正本は `DriveMetaCodec`、HTTP/Moshi インスタンスは `GwsApiFactory` へ統合、`GwsSyncSheet.kt` と `AddNoteEntrySheets.kt` の重複シート削除。 |
| **テーマ配色・ライト／ダーク／システム** | **適合** | 変更 UI はすべて `LocalLinkPlanColors.current`（`noteAccent`, `onNoteAccent`, `noteContainer`, `gwsSynced`）と `MaterialTheme.colorScheme` を参照し、ライト／ダーク／全 5 テーマへ自動追従。 |
| **鋭角・枠線なしで配色により領域表現** | **適合** | 新設・更新した全 Drive／ステップ UI（`FixedStepBoard.kt`, `FolderItemCreateBoardSheet.kt`, `FolderCreateStepContents.kt`, `FolderCreateReviewAndSaveSteps.kt`, `NotesScreen.kt`, `NotesWorkspaceBanners.kt`, `NotesDirectoryRows.kt`, `NoteFolderDialogs.kt`, `NoteEditorSheet.kt`, `NoteEditorSections.kt`）で `RoundedCornerShape`・`.border()`・`BorderStroke` 使用ゼロ（`rg` 確認済み）。`RectangleShape` と背景色面・左端 3dp ストリップのみで領域を表現。 |
| **ボタン寸法統一・同カテゴリ隣接** | **概ね良好** | 資料作成・保存・確認のアクションは `heightIn(min = 40.dp)`〜`48.dp`、階層操作（「新規フォルダ」「資料を追加・作成」）や一覧アクション（「フォルダ」／「取り込んだ資料」・カテゴリ絞り込み）を隣接配置。一部一覧行アイコンボタンは 36–40dp 維持。 |
| **すごろく固定台紙ステップ表示** | **適合** | PDF 作成（スキャン／写真から並替／メモ出力）、写真・ファイル追加、ルートフォルダ消失復旧を `FixedStepBoard` で実装し、台紙固定＋現在地 1 マス展開＋完了セルの `変更` 戻り導線を実装。 |
| **フォルダ管理 UI 慣習・情報最小化** | **適合** | 一般的なファイラー慣習に沿ったブレッドクラム階層・サブフォルダ優先＋ファイル一覧・`…` 行メニュー（開く／Drive で開く／名前変更／移動／PDF 出力／削除）・参照解除確認ダイアログを採用。 |
| **既存機能非破壊** | **CI 単体テスト合格** | カレンダー・タスク（繰り返し・親子）・時間軸サマリ・マップ・テーマ・Calendar/Tasks 差分同期の既存／拡張スイート 66 件＋新規 10 件（合計 76 件）が CI で全合格。 |
