# LinkPlan 本番化監査・第1段階レポート（Phase 1 Audit）

- **実施日**: 2026-12-17
- **監査基準コミット (`main`)**: `04401f2c0a55f22ffc2203489d46239f18f9a8b0` (`feat(maps): integrate Google Maps SDK and Places API support`)
- **作業ブランチ**: `production/linkplan-audit`
- **対象バージョン**: `versionCode = 12` / `versionName = "2.0"`
- **方針前提（確定済み Free / Pro 境界）**:
  - 無料 + 買い切り Pro（**980円・非消費型**）、広告なし、家族共有は範囲外。
  - **無料（Free）**: 時間軸サマリ、カレンダー、**繰り返しを含むタスク**、メモ、GWS 同期、マップと場所登録、**添付・リンクは 1 件につき 10 まで**、**テーマ 3 種（ペーパー／フォレスト／スレート。ライト／ダーク／システムはすべて無料）**、**PDF・画像の一覧・表示・ファイル名検索**、**Nominatim 中心の場所検索**（Google 検索は共有無料枠の範囲）。
  - **Pro（980円買い切り）**: **添付・リンク無制限**、**親子タスク**、**PDF・画像の全文検索**、**テーマ全種（全 5 種：無料 3 種＋テラコッタ／コバルト）**、**Google 場所検索は月 30 回（後から変えられる形）**で超過時は **Nominatim へフォールバック**。
  - **既存データ保護**: 既存データは無料上限を超えていても隠したり消したりしない。
  - 第1段階では設計と監査のみとし、課金 SDK 導入・機能制限実装・Firebase/GCP/Play Console 設定変更・署名鍵作成は実施しない。

---

## 1. リポジトリ状態・構成・パッケージ名・バージョン確認

### 1.1 基本メタデータ（実コード確認値）

| 項目 | 値 | 確認元 |
| --- | --- | --- |
| 基準 `HEAD` | `04401f2c0a55f22ffc2203489d46239f18f9a8b0` | `git rev-parse HEAD` |
| モジュール構成 | 単一モジュール（`:app`） | `settings.gradle.kts` |
| `applicationId` | `com.aistudio.linkplan.kxrvmt` | `app/build.gradle.kts:16` |
| `namespace` | `com.example` | `app/build.gradle.kts:12` |
| `versionCode` / `versionName` | `12` / `"2.0"` | `app/build.gradle.kts:19-20` |
| `compileSdk` | `36` (`minorApiLevel = 1`, API 36.1) | `app/build.gradle.kts:13` |
| `minSdk` / `targetSdk` | `24` / `36` | `app/build.gradle.kts:17-18` |
| `release` 難読化 (`isMinifyEnabled`) | `false`（未有効化） | `app/build.gradle.kts:46` |
| Kotlin メインソース | 52 ファイル / 29,432 行 | `app/src/main/java/com/example/**` |
| テストソース | JVM 単体テスト 8 ファイル（67 `@Test`）、Instrumented 1 ファイル（1 `@Test`）、計 3,544 行 | `app/src/test/**`, `app/src/androidTest/**` |
| Firestore ルール / テスト | `firestore.rules` (283行), `firestore.test.js` (323行 / 5テスト), `firebase.json`, `firebase-blueprint.json` | リポジトリルート |
| Android テーマ名（XML） | `Theme.MyApplication`（テンプレート既定名） | `app/src/main/res/values/themes.xml:4` |

### 1.2 現在のパッケージ名（`com.aistudio.linkplan.kxrvmt` / `namespace = "com.example"`）に関する判断材料

※本フェーズでは変更を行わず、判断材料のみを整理する。

| 観点 | 現状のまま (`com.aistudio.linkplan.kxrvmt`) のリスク・論点 | 独自ドメイン系へ変更する場合の論点 |
| --- | --- | --- |
| **Play Store の不可逆性** | Google Play は初回アプリ公開（初回ビルド登録）後に `applicationId` を**永久に変更不可**。後から変えると別アプリ扱いになり、既存ユーザー・評価・**買い切りProの購入権**を引き継げない。 | Play Console・Firebase本番・OAuth審査・Mapsキー制限を作成する**前**であれば変更コストは最も低い。 |
| **ブランド・信頼性・審査** | `com.aistudio.*` は Google AI Studio 由来の一時識別子であり、ランダム接尾辞 `kxrvmt` が Google Play 公開URL (`details?id=...`) や OS 設定に永続露出する。Google OAuth 審査や独自ブランド運用でも所有権の明確性に欠ける。 | 所有ドメインまたは開発者固有の逆ドメイン（例: 独自ドメイン配下、または `io.github.<owner>.linkplan` 等）を使うと長期運用・ブランド整合性が高い。 |
| **技術的波及範囲** | `FileProvider` の `authorities` は `${applicationId}.fileprovider` (`AndroidManifest.xml:35`)、コード側も `context.packageName` (`DriveMediaCache.kt:26`) で動的参照しているため、アプリ内ハードコードは少ない。 | 変更時は以下を再紐付けする必要がある: (1) Firebase Android アプリと `google-services.json`、(2) GCP OAuth Android クライアント ID（パッケージ名＋SHA-1）、(3) Maps/Places API キーの Android アプリ制限、(4) Play Console アプリ登録・Play Billing SKU。 |
| **`namespace = "com.example"`** | `namespace` はコード内部（`R` / `BuildConfig` のパッケージ）であり Play Store ID とは独立しているため後からでも変更可能だが、Android テンプレート由来の `com.example` や `Theme.MyApplication` が残っている。 | 本番化前または第2段階で `applicationId` と整合するパッケージへ整理すると保守性が上がる（ただし 52 ファイル＋テストの import 変更を伴う）。 |

**所見**: 本番公開前に **Play Console・本番 Firebase・OAuth クライアントを作成する前段階**で `applicationId` を最終確定すべきである（公開後の変更は不可）。

---

## 2. AI Studio 外での単体テスト・デバッグビルド再現と環境要件

### 2.1 本環境での実行結果

- **実行コマンド**: `./gradlew testDebugUnitTest --no-daemon --console=plain`
- **実行結果**: **失敗（オフライン環境によるネットワーク到達不可）**
- **エラー内容**:
  - `Downloading https://services.gradle.org/distributions/gradle-9.3.1-bin.zip`
  - `java.net.UnknownHostException: services.gradle.org`
- **原因切り分け（確認済み事実）**:
  1. 本リモートVM環境では接続済みプラグインホスト以外の外部ホストへの名前解決・通信が制限されており、`services.gradle.org` / `dl.google.com` / `repo.maven.apache.org` / `plugins.gradle.org` がいずれも `curl: (6) Could not resolve host` で到達不可。
  2. `/home/antigravity/.gradle/caches` は未生成（ローカルキャッシュなし）。プリインストール済みのシステム Gradle は `8.8` であり、プロジェクト指定の `Gradle 9.3.1` + `AGP 9.1.1` + `Kotlin 2.4.21` 依存関係は未キャッシュ。
  3. `/opt/android-sdk` のインストール済みパッケージを確認したところ、`platforms;android-36` は存在するが `AndroidVersion.ApiLevel=36`（`minorApiLevel = 1` ではないベース版）であり、`build-tools` は `33.0.2` / `34.0.0` / `35.0.0` のみ（`36.x` 未導入）。
  4. `firestore.test.js` についても、`node_modules`（`@firebase/rules-unit-testing`）および `firebase` CLI が未導入のため未実行。
- **ビルド再現用の最小コード修正**: **なし**（Gradle を実行して修正結果を検証できない環境のため、未検証の推測パッチを `app/build.gradle.kts` へ加えず、外部オンライン環境で再現する際のブロッカーと最小修正案を以下に特定・記録する）。

### 2.2 AI Studio 外での再現ビルドに必要なツールチェーン・SDK

| 項目 | 要件 | 根拠 |
| --- | --- | --- |
| **JDK** | JDK 17 以上（推奨 **JDK 21**。Gradle 9.3.1 / AGP 9.1.1 実行要件。コード互換ターゲットは `JavaVersion.VERSION_11`） | `gradle-wrapper.properties`, `app/build.gradle.kts:58-61`, `settings.gradle.kts:15` |
| **Gradle** | `9.3.1`（`./gradlew` ラッパーが取得） | `gradle/wrapper/gradle-wrapper.properties:3` |
| **AGP / Kotlin / KSP** | AGP `9.1.1` / Kotlin `2.4.21` / KSP `2.3.14` | `gradle/libs.versions.toml:2,11,13` |
| **Android SDK Platform** | `platforms;android-36.1`（`compileSdk = release(36) { minorApiLevel = 1 }`） | `app/build.gradle.kts:13` |
| **Android SDK Build-Tools** | `build-tools;36.0.0` 以上（AGP 9.1.1 / API 36.1 対応版） | `app/build.gradle.kts:13` |
| **Android Platform-Tools** | `platform-tools`（実機/エミュレータ導入・Instrumented test時） | 一般要件 |
| **ネットワーク到達先** | `services.gradle.org`, `dl.google.com`, `repo.maven.apache.org`, `plugins.gradle.org` | `settings.gradle.kts:2-22` |
| **Firestore ルールテスト（任意）** | Node.js 22+, `@firebase/rules-unit-testing`, `firebase-tools` (Firestore Emulator) | `firestore.test.js:1-6`, `firebase.json:8-16` |

### 2.3 環境変数名・Secrets・設定ファイル注入箇所一覧（値は非記載）

| 種別 | 名前 / ファイルパス | 注入先 / 参照箇所 | 欠如時の挙動（AI Studio外） |
| --- | --- | --- | --- |
| 環境変数 | `ANDROID_HOME`（または `local.properties` の `sdk.dir`） | Gradle Android プラグイン | 未設定時はビルド失敗 |
| 環境変数 | `JAVA_HOME` | `./gradlew` | JDK 17 未満だとビルド失敗 |
| 環境変数（Release署名） | `KEYSTORE_PATH`（既定: `${rootDir}/my-upload-key.jks`）, `STORE_PASSWORD`, `KEY_PASSWORD`（`keyAlias` は `"upload"` 固定） | `app/build.gradle.kts:28-34` | `assembleRelease` / `bundleRelease` 実行時に必須 |
| ファイル（Debug署名） | `${rootDir}/debug.keystore`（`.gitignore:18` 対象・リポジトリ未同梱） | `app/build.gradle.kts:35-40, 55` (`signingConfigs.debugConfig`) | **要最小修正**: クローン直後に存在しないため `:app:packageDebug` / `assembleDebug` が失敗する |
| Secrets Gradle Plugin | `.env`（`.gitignore:17` 対象）、フォールバック `.env.example` | `app/build.gradle.kts:75-79` | `.env` 不在時は `.env.example` のプレースホルダ値でコンパイルは通る |
| Secret キー名 | `MAPS_API_KEY` | `AndroidManifest.xml:21` (`${MAPS_API_KEY}`), `BuildConfig.MAPS_API_KEY` (`MapScreen.kt:209`) | 未設定/プレースホルダ時は代替タイル地図 (`InteractiveSlippyMap`) にフォールバック |
| Secret キー名 | `PLACES_API_KEY` | `BuildConfig.PLACES_API_KEY` (`PlacesSearchRepository.kt:153`) | 未設定/プレースホルダ時は Nominatim 検索へフォールバック |
| Secret 無視リスト | `FIREBASE_APPCHECK_DEBUG_TOKEN` | `app/build.gradle.kts:78` (`ignoreList`) | BuildConfig には出力されない |
| Firebase 構成 | `app/google-services.json`（リポジトリ未同梱） | `app/build.gradle.kts:8, 81`, `gradle.properties:28` | `MissingGoogleServicesStrategy.WARN` + `missing.passthrough=true` により**ビルドは通る**が、実行時に `R.string.default_web_client_id` (`GoogleAuthHelper.kt:49,94`) や Firebase 初期化が欠落しログイン不可 |
| Firestore DB ID | `app/src/main/res/values/firebase_applet_config.xml` の `R.string.firestore_database_id`（および `firebase.json:4`） | `MainActivity.kt:282`, `WorkspaceRepository.kt:44` | AI Studio 自動生成の命名 DB ID がハードコードされており、本番 Firebase プロジェクトでは差し替えが必要 |
| ルールテスト用環境変数 | `GCP_PROJECT`, `FIRESTORE_EMULATOR_HOST` | `firestore.test.js:10, 15` | 未設定時は既定値（`demo-no-project`, `127.0.0.1:8085`） |

### 2.4 AI Studio 外でのデバッグビルド再現に向けた最小修正案（オンライン環境検証待ち）

`app/build.gradle.kts:52-56` では `buildTypes.debug` が無条件に `signingConfigs.getByName("debugConfig")`（`${rootDir}/debug.keystore` 固定）を参照している。リポジトリ外で署名鍵を作成せずに `./gradlew assembleDebug` を再現するには、以下のように「`${rootDir}/debug.keystore` が存在する場合のみ `debugConfig` を使い、不在時は AGP 標準の `debug` 署名へフォールバックする」最小修正が有効である（AI Studio 環境の挙動を壊さない）:

```kotlin
// 提案（未適用・オンライン環境で検証後に適用）
debug {
  val customDebugKeystore = file("${rootDir}/debug.keystore")
  if (customDebugKeystore.exists()) {
    signingConfig = signingConfigs.getByName("debugConfig")
  }
}
```

---

## 3. 依存関係・ライセンス・権限・OAuth スコープ・外部送信先棚卸し

### 3.1 直接依存関係とライセンス（`app/build.gradle.kts` / `gradle/libs.versions.toml` ベース）

> **注記**: オフライン環境のため `./gradlew app:dependencies` による推移的依存・POM ライセンス自動抽出は未実行（「未確認事項」参照）。以下は直接宣言されている依存・プラグイン・同梱アセットの棚卸しである。

#### A. ランタイム依存（`implementation`）

| ライブラリ / BOM | バージョン | 用途 | 代表ライセンス | 備考 |
| --- | --- | --- | --- | --- |
| `androidx.compose:compose-bom` (+ ui, ui-graphics, ui-tooling-preview, material3, material-icons-core, **material-icons-extended**) | `2024.09.00` | UI フレームワーク | Apache-2.0 | `material-icons-extended` は未難読化時 APK 容量を大幅増 |
| `androidx.activity:activity-compose` | `1.10.1` | Compose Activity / Photo Picker / SAF | Apache-2.0 | |
| `androidx.core:core-ktx` | `1.18.0` | AndroidX Core / FileProvider | Apache-2.0 | |
| `androidx.lifecycle:lifecycle-{runtime-ktx, runtime-compose, viewmodel-compose}` | `2.8.7` | Lifecycle / ViewModel | Apache-2.0 | |
| `androidx.navigation:navigation-compose` | `2.8.9` | （**未使用**） | Apache-2.0 | `app/src/` 内で参照ゼロ。削除候補 |
| `androidx.credentials:credentials` / `credentials-play-services-auth` | `1.5.0` | Credential Manager Google サインイン | Apache-2.0 | |
| `com.google.android.libraries.identity.googleid:googleid` | `1.1.1` | Google ID Token 取得 | Apache-2.0 | |
| `com.google.firebase:firebase-bom` (+ `firebase-firestore`, `firebase-auth`) | `35.1.0` | 認証・クラウド DB | Apache-2.0（一部 Play Services 推移依存あり） | |
| `com.google.android.gms:play-services-auth` | `21.3.0` | GWS OAuth (`AuthorizationClient`) | Android SDK License（プロプライエタリ） | 推移依存含め Play Services 利用規約対象 |
| `com.google.android.gms:play-services-location` | `21.3.0` | 現在地取得 (`FusedLocationProviderClient`) | Android SDK License | |
| `com.google.android.gms:play-services-maps` | `19.2.0` | Google Maps SDK for Android | Android SDK License / Google Maps Platform Terms | |
| `com.google.maps.android:maps-compose` | `6.4.4` | Compose 用 Google Maps ラッパー | Apache-2.0 | |
| `io.coil-kt:coil-compose` | `2.7.0` | 画像・サムネイル・代替地図タイル読み込み | Apache-2.0 | |
| `com.squareup.retrofit2:retrofit`, `converter-moshi` | `2.12.0` | GWS / Places / Nominatim HTTP API | Apache-2.0 | |
| `com.squareup.okhttp3:okhttp` | `4.10.0` | HTTP クライアント | Apache-2.0 | |
| `com.squareup.okhttp3:logging-interceptor` | `4.10.0` | （**未使用**） | Apache-2.0 | `app/src/` 内で参照ゼロ。削除候補 |
| `com.squareup.moshi:moshi-kotlin` (+ KSP `moshi-kotlin-codegen`) | `1.15.2` | JSON シリアライズ | Apache-2.0 | |
| `org.jetbrains.kotlinx:kotlinx-coroutines-{core, android}` | `1.10.2` | 非同期処理 | Apache-2.0 | |

#### B. テスト・デバッグ・ビルドプラグイン・同梱アセット

| 種別 | 項目 | バージョン | ライセンス |
| --- | --- | --- | --- |
| テスト | `junit:junit` (`4.13.2`), `androidx.test.*`, `kotlinx-coroutines-test` (`1.10.2`), `org.robolectric:robolectric` (`4.16.1`), `compose-ui-test-*`, `espresso-core` (`3.7.0`) | 各種 | EPL-1.0 (JUnit), Apache-2.0, MIT (Robolectric) |
| プラグイン | AGP `9.1.1`, Kotlin Compose `2.4.21`, KSP `2.3.14`, Secrets Gradle Plugin `2.0.1`, Google Services `4.5.0`, Foojay Resolver `1.0.0` | 各種 | Apache-2.0 |
| 同梱フォント | `app/src/main/res/font/noto_sans_jp.ttf`, `plus_jakarta_sans.ttf` | 同梱 | **SIL Open Font License 1.1 (OFL-1.1)**（著作権・ライセンス表記が必要） |
| 外部データ / タイル | OpenStreetMap / Nominatim、国土地理院タイル、Google Maps / Places | API 利用 | **ODbL 1.0**（OSM帰属表示必須）、**国土地理院コンテンツ利用規約**（出典明記必須）、Google Maps Platform Terms（"Powered by Google" 表示・30日座標キャッシュ制限） |

### 3.2 Android 権限とマニフェスト構成（`app/src/main/AndroidManifest.xml`）

| 権限 / 設定 | レベル | 使用箇所・用途 | 監査所見 |
| --- | --- | --- | --- |
| `android.permission.INTERNET` | Normal | Firebase / GWS / Maps / Places / Nominatim 通信 | 必須 |
| `android.permission.ACCESS_NETWORK_STATE` | Normal | ネットワーク状態検知（SDK含む） | 必須 |
| `android.permission.ACCESS_COARSE_LOCATION` | Dangerous | 概算位置情報 | マニフェスト宣言あり |
| `android.permission.ACCESS_FINE_LOCATION` | Dangerous | マップ画面の「現在地へ移動」および青い現在地ドット表示（`MapScreen.kt:215-318`） | `MapScreen.kt:216,303,316` は `ACCESS_FINE_LOCATION` のみをチェック・要求しており、Android 12+ でユーザーが「おおよそ（COARSE のみ）」を選んだ場合の扱いが不完全（`isMyLocationEnabled` や `lastLocation` が動かない） |
| カメラ / 写真 / ファイル | **権限不要** | `TakePicture` + `FileProvider`、Android Photo Picker、SAF `OpenMultipleDocuments`（`MainActivity.kt:371-405`） | ゼロ権限設計で非常に良好 |
| `android:allowBackup="true"` | Manifest 設定 | `backup_rules.xml` / `data_extraction_rules.xml` が**空のテンプレート**のまま | **要注意**: `SharedPreferences`（GWS 同期トークンを保存する `linkplan_gws_sync_state` や `linkplan_places_quota`）や `files/linkplan_workspace_cache/*.json`（ユーザーの全予定・タスク・メモ・場所の平文 JSON キャッシュ）が Android Auto Backup に含まれる状態。本番前に除外ルールを明示設定すべき |

### 3.3 コード上の OAuth スコープと認証

| 機能 | 実装箇所 | スコープ / 認証方式 | Google 審査区分 |
| --- | --- | --- | --- |
| アプリサインイン | `GoogleAuthHelper.kt:48-110` | Android Credential Manager (`GetGoogleIdOption` / `GetSignInWithGoogleOption`) → Google ID Token → Firebase Auth | 非機密（OpenID / profile / email） |
| Google カレンダー連携 | `GwsAuthManager.kt:22` | `https://www.googleapis.com/auth/calendar` | **Sensitive（機密スコープ）** — OAuth 審査必須 |
| Google タスク連携 | `GwsAuthManager.kt:23` | `https://www.googleapis.com/auth/tasks` | **Sensitive（機密スコープ）** — OAuth 審査必須 |
| Google ドライブ連携 | `GwsAuthManager.kt:24` | `https://www.googleapis.com/auth/drive` | **Restricted（制限付きスコープ）** — **OAuth 審査に加え、第三者機関による年次 CASA Tier 2 セキュリティ評価が必須**（最重要ブロッカー。詳細は第6章） |

### 3.4 外部送信先と送信・取得データ種別

| 外部送信先（ホスト / SDK） | 実装箇所 | 送信されるデータ | 取得・保存されるデータ |
| --- | --- | --- | --- |
| **Firebase Authentication** | `GoogleAuthHelper.kt`, `MainActivity.kt` | Google ID Token | UID、メールアドレス、表示名、プロバイダ情報 |
| **Cloud Firestore** | `WorkspaceRepository.kt` | ユーザー自身の予定・タスク・メモ・保存場所・アイテム間リンク（`/users/{uid}/*`） | 同左（およびローカル JSON キャッシュ `WorkspaceLocalCacheStore.kt` に平文保存） |
| **Google Calendar API v3** (`https://www.googleapis.com/calendar/v3/`) | `GwsSyncService.kt:145`, `GwsApis.kt` | OAuth アクセストークン、カレンダー一覧/イベント取得条件、作成/編集/削除する予定（タイトル・日時・説明・場所） | カレンダー一覧、予定、勤務地 (`workingLocation`)、祝日カレンダー |
| **Google Tasks API v1** (`https://tasks.googleapis.com/tasks/v1/`) | `GwsSyncService.kt:152`, `GwsApis.kt` | OAuth アクセストークン、作成/編集/移動/削除するタスク（タイトル・メモ・期限・親タスクID・完了状態） | タスクリスト、タスク一覧 |
| **Google Drive API v3** (`https://www.googleapis.com/drive/v3/`, `upload/drive/v3/`) | `GwsSyncService.kt:159`, `GwsApis.kt`, `NotesScreen.kt:274`, `NoteAttachmentPickerSheet.kt:260` | OAuth アクセストークン、検索クエリ (`name`/`fullText`)、アップロードする写真・PDF・Markdown・ドキュメント本体、サムネイル取得時の Bearer ヘッダ | ファイル一覧、フォルダ構造、共有ドライブ、ドキュメント/PDF/画像本体（`cacheDir/drive_preview` に一時キャッシュ）、`thumbnailLink`、`webViewLink` |
| **Google Maps SDK for Android** | `MapScreen.kt:1223`, `AndroidManifest.xml:20` | Maps API キー、地図表示範囲座標、SDK 診断/利用データ | 地図タイル・描画データ |
| **Google Places API (New)** (`https://places.googleapis.com/v1/places:*`) | `PlacesSearchRepository.kt:107-169` | Places API キー (`X-Goog-Api-Key`)、検索語、地図中心/現在地バイアス（半径50km）、セッショントークン、`placeId` | 候補名称・住所・座標・`placeId`（住所は Firestore に永続保存せず、座標のみ30日TTL管理） |
| **OpenStreetMap Nominatim** (`https://nominatim.openstreetmap.org/`) | `NominatimApi.kt:53,64` | 検索語、地図範囲 (`viewbox`)、逆ジオコーディング用緯度経度、`User-Agent` (`LinkPlanAndroid/2.0 (https://linkplan.app)`) | 地名・住所・座標 |
| **OpenStreetMap タイル / 国土地理院タイル** (`tile.openstreetmap.org`, `cyberjapandata.gsi.go.jp`) | `MapScreen.kt:1330,1994-2008` | タイル座標 (`z/x/y`)、`User-Agent` (`LinkPlanAndroid/1.0 (Android)`)（※`MAPS_API_KEY` 未設定時の代替マップ時のみ） | 地図画像タイル |

### 3.5 Play Data Safety & プライバシーポリシーに必要な整理材料

#### Play Data Safety（データセーフティ）申告の主要項目
- **収集するデータ（機能提供・アカウント管理のため）**:
  - **個人情報**: メールアドレス、ユーザーID（Firebase Auth UID）、（Google プロフィール表示名）。
  - **位置情報**: 正確な位置情報・おおよその位置情報（任意機能：マップ現在地ボタン押下時、および場所検索時の中心バイアスとして Places / Nominatim へ送信）。
  - **アプリ内ユーザーコンテンツ**: 予定、タスク、メモ、保存場所、添付リンク、アップロードする写真・PDF・ファイル（Firestore およびユーザー自身の Google Workspace へ保存）。
  - **購入履歴**（第2段階以降）: Play Billing による Pro 購入状態・購入トークン。
  - **アプリ診断 / 識別子**: Firebase SDK / Google Maps SDK / Play Services が内部的に送信する診断・クラッシュ・デバイス情報（Google 公式 SDK 申告ガイドに沿って確認が必要）。
- **第三者共有**: 広告・トラッキング目的の共有は**なし**。ただし Google Workspace API・Google Maps/Places・OpenStreetMap Nominatim への送信は「ユーザーが要求した機能実行のためのデータ処理/外部送信」としてプライバシーポリシーに明記する。
- **通信・保存のセキュリティ**:
  - 通信経路はすべて HTTPS/TLS で暗号化。
  - **要修正（本番前）**: `FirestoreErrorHandler.kt:39-55` が Firestore エラー時に `userId`・`email`・`providerInfo` を `Log.e` で Logcat へ出力している。本番ビルドでは PII をログ出力しないよう除去・マスキング必須。
  - **要修正（本番前）**: `android:allowBackup="true"` の除外ルール整備（`linkplan_gws_sync_state` と `linkplan_workspace_cache`）。
- **アカウント・データ削除要件（Google Play ポリシー必須）**:
  - Google サインインを使うため、**アプリ内**および**公開Webページ上**の両方で、Firestore 上のユーザーデータ（`/users/{uid}/*`）削除および Google Workspace 連携解除（権限取消）の手順・実行手段を提供する必要がある。現状は「サインアウト」のみでデータ削除導線が未実装。

#### プライバシーポリシーに含めるべき必須記載事項
1. 収集・処理する情報（Google アカウント情報、予定・タスク・メモ・場所・リンク、位置情報、アップロードファイル、課金状態）。
2. **Google API Services User Data Policy（Limited Use 要件）の明記**: Calendar / Tasks / Drive から取得したデータについて「LinkPlan のユーザー向け同期・表示機能の提供・改善のみに使用し、第三者への販売・広告利用・AI/ML 学習には使用しない」旨の宣言（OAuth 審査で必須チェック項目）。
3. 利用する外部サービス一覧とそれぞれのプライバシーポリシーへのリンク（Firebase Auth / Cloud Firestore、Google Workspace APIs、Google Maps / Places、OpenStreetMap / Nominatim、Google Play Billing、国土地理院タイルを使う場合はその旨）。
4. データの保管場所（Cloud Firestore・ユーザー自身の Google Workspace・端末内ローカルキャッシュ）と削除方法・問い合わせ窓口。

---

## 4. 開発ルール点検結果

※本フェーズでは大規模リファクタを行わず、ルール別の適合状況と逸脱箇所（ファイル名・行番号）を記録する。

| 点検項目 | 評価 | 確認された事実・逸脱箇所（ファイル名つき） |
| --- | --- | --- |
| **1. 機能ごとの小さいファイル（目安300行）** | **要改善（多数超過）** | メイン 52 ファイル中 **34 ファイル（65.4%）が 300 行超**、23 ファイルが 500 行超、6 ファイルが 1,000 行超。<br>主な肥大ファイル: `viewmodel/LinkPlanViewModel.kt` (2,532行), `ui/screens/MapScreen.kt` (2,038行), `ui/screens/CalendarViews.kt` (1,863行), `MainActivity.kt` (1,315行), `data/gws/GwsSyncService.kt` (1,143行), `model/CalendarDisplayModel.kt` (1,123行), `ui/screens/NotesScreen.kt` (974行), `model/CalendarDomainLogic.kt` (945行), `data/gws/GwsDiffEngine.kt` (920行), `ui/components/SettingsSheet.kt` (875行), `model/NoteFormattingLogic.kt` (868行), `data/WorkspaceRepository.kt` (822行), `ui/components/AddNoteEntrySheets.kt` (798行), `model/HomeTimelineBuilder.kt` (721行), `ui/theme/Theme.kt` (707行), `ui/screens/TaskEditorSheet.kt` (698行), `ui/components/RichNoteEditor.kt` (691行), `ui/components/MediaPreviewSheets.kt` (670行), `model/Models.kt` (598行), `ui/screens/CalendarScreen.kt` (577行), `ui/screens/TodayHubScreen.kt` (529行), `ui/components/DriveFolderPickerSheet.kt` (528行), `ui/screens/TasksScreen.kt` (513行), `ui/components/NoteAttachmentPickerSheet.kt` (471行), `ui/screens/HomeTimelineRows.kt` (463行), `ui/components/LinkPlanComponents.kt` (423行), `model/DriveDomainLogic.kt` (414行), `data/gws/GwsApis.kt` (385行), `data/UiPreferencesStore.kt` (377行), `ui/components/TaskRecurrenceSection.kt` (372行), `model/TaskDomainLogic.kt` (365行), `data/map/PlacesSearchRepository.kt` (365行), `data/WorkspaceLocalCacheStore.kt` (334行), `ui/components/GwsSyncSheet.kt` (325行)。 |
| **2. モジュール化** | **要改善** | ・Gradle モジュールは `:app` 単一。<br>・`viewmodel/LinkPlanViewModel.kt` に全ドメイン（予定・タスク・メモ・Drive・マップ・リンク・テーマ・GWS認証）が集中した God ViewModel。<br>・`MainActivity.kt` が DI 組み立て・ナビゲーション・全モーダルシート状態・各種 ActivityResultLauncher を兼任。<br>・**層逆転依存**: `ui/components/NoteAttachmentPickerSheet.kt:60` が `ui/screens/CalendarViews.kt:187` 定義の `horizontalSwipeAction` を参照しており、`components -> screens` の逆依存が発生。<br>・未使用依存 `navigation-compose`, `logging-interceptor` が `app/build.gradle.kts` に残存。 |
| **3. 処理の重複なし・正本は1つ** | **要改善** | ・**未使用重複画面**: `ui/components/GwsSyncSheet.kt` (325行) はどこからも呼ばれず、`ui/components/SettingsSheet.kt` と GWS 同期・Drive フォルダ・サインアウト UI が重複。<br>・**横スワイプ検出の二重実装**: `ui/screens/TodayHubScreen.kt` (`homeTimelineHorizontalSwipe`) と `ui/screens/CalendarViews.kt:187` (`horizontalSwipeAction`)。<br>・**API キー有効性判定の重複**: `data/map/PlacesSearchRepository.kt:171-176` と `ui/screens/MapScreen.kt:208-211`。<br>・**HTTP/JSON クライアント生成の分散**: `Moshi.Builder()` が 7 箇所（`PlacesSearchRepository.kt`, `NominatimApi.kt`, `GwsSyncService.kt`, `PlaceDomainLogic.kt`, `EventMetaCodec.kt`, `TaskMetaCodec.kt`, `DriveDomainLogic.kt`）、`OkHttpClient.Builder()` が 4 箇所（`GwsSyncService.kt`, `PlacesSearchRepository.kt`, `NominatimApi.kt`, `MapScreen.kt`）。<br>・**User-Agent 不整合**: `NominatimApi.kt:53` は `"LinkPlanAndroid/2.0 (https://linkplan.app)"`、`MapScreen.kt:144` は `"LinkPlanAndroid/1.0 (Android)"` と版数・形式が不一致。<br>・**Drive サムネイル ImageRequest 構築の重複**: `ui/screens/NotesScreen.kt:272-283` と `ui/components/NoteAttachmentPickerSheet.kt:258-269`。<br>・`MainActivity.kt:479` の `noteToUnified` が `DriveDomainLogic.kt` と分離してローカル定義されている。 |
| **4. テーマとライト／ダーク／システム** | **概ね良好（一部逸脱あり）** | ・`ui/theme/Theme.kt` と `data/UiPreferencesStore.kt` に 5 配色テーマ（`PAPER`/`FOREST`/`TERRACOTTA`/`COBALT`/`SLATE`）× 3 モード（`SYSTEM`/`LIGHT`/`DARK`）が実装済みで、ステータスバー・ナビゲーションバー配色も `MainActivity.kt:238-243` で連動。<br>・**逸脱**: `ui/components/MediaPreviewSheets.kt:96,103,212,221,527,580` 等で `Color(0xFF0E1014)` / `Color(0xFF171A21)` / `Color.White` が直書きされており、ライトテーマや配色テーマと連動しない。ほか `CalendarViews.kt:159`, `CalendarScreen.kt:495`, `MapScreen.kt:1519` に直書き色。<br>・`ui/theme/Type.kt:115` の `labelSmall` に欧文専用 `DisplayFontFamily` (`plus_jakarta_sans`) が割り当てられており、日本語ラベルがシステムフォントへフォールバックする。 |
| **5. 初回チュートリアルと再表示** | **未実装（重大逸脱）** | ・初回起動チュートリアル・オンボーディングが**存在しない**（`UiPreferencesStore.kt` に完了フラグなし、`MainActivity.kt` に表示制御なし）。<br>・`ui/components/SettingsSheet.kt` にも「チュートリアルを再表示」メニューが存在しない。 |
| **6. ミニマルなボトムメニュー** | **一部逸脱** | ・`MainActivity.kt:1242-1315` (`WorkspaceSummaryBottomBar`) は 4 タブ（カレンダー・タスク・メモ・マップ）× アイコンなしテキスト 2 行（名称＋サマリ件数）でミニマル志向。<br>・**逸脱/課題**: (1) ボトムバーに「ホーム」が無く、他タブからホームへ戻るには TopAppBar 左上 (`topbar_home_return`) を押す必要がある一方、横幅 700dp 以上の `NavigationRail` (`MainActivity.kt:565-613`) には「ホーム」が含まれており端末幅で構造が不整合。(2) 2 行目の件数サマリ文言は狭画面・文字拡大時に省略されやすい。 |
| **7. 鋭角・枠線なし・配色で輪郭** | **概ね良好（一部例外）** | ・`ui/theme/Theme.kt:586-592` で `Shapes` すべて `RoundedCornerShape(0.dp)`、各シートも `shape = RectangleShape`, `dragHandle = null`, 枠線 `.border()` / `BorderStroke` ゼロ、ボタン `elevation = 0.dp` を徹底。<br>・**例外箇所**: (1) Material3 標準 `Switch`（丸角カプセル形状）が `SettingsSheet.kt:573`, `CalendarScreen.kt:298,519`, `TaskEditorSheet.kt:539`, `NotesScreen.kt:854` で使用されている。(2) `MainActivity.kt:696` の `FloatingActionButton` は `elevation` 未指定のため標準シャドウあり。(3) `LinkPlanComponents.kt:55` の `flatTextFieldColors` でフォーカス時に下線インジケータが出る。(4) `AlertDialog`（`MainActivity.kt:1212`, `RichNoteEditor.kt:223`, `DriveFolderPickerSheet.kt:78`, `TaskEditorSheet.kt:633`）に標準 elevation あり。 |
| **8. 統一されたボタン寸法とカテゴリ配置** | **要改善** | ・共通の寸法定数（`Dimens` 等）が存在せず、ボタン・セグメント高さが **34dp / 36dp / 38dp / 40dp / 42dp / 44dp / 46dp / 48dp / 50dp / 54dp** と画面ごとに不統一。<br>例: `SettingsSheet.kt:163(46dp)/223(44dp)/316(44dp)/423(48dp)/677(40dp)`, `TaskEditorSheet.kt:237(40dp)/275(38dp)/584(48dp)`, `MapScreen.kt:998(36dp)/1645(38dp)/1833(50dp)`, `AuthScreen.kt:187(54dp)`, `CalendarViews.kt:454(42dp)`, `TasksScreen.kt:121(40dp)`, `DriveFolderPickerSheet.kt:515(36dp)`。<br>・**カテゴリ配置の不統一**: タスク画面は均等 4 分割タブ (`TasksScreen.kt:109`)、カレンダー画面は左寄せスワイプ＋ドロップダウン (`CalendarViews.kt:239`)、メモ画面は `NoteAttachmentPickerSheet.kt:361-444` (`MinimalNoteCategoryIndicator`) が左にドロップダウンインジケータを置きつつ右にも全 5 カテゴリを並列表示しており二重 UI かつ 1 項目のタップ領域が `padding(4.dp)` と小さく狭画面で潰れる。 |
| **9. 設定メニュー** | **基本実装済み・本番項目不足** | ・`ui/components/SettingsSheet.kt` に外観モード・配色テーマ・カレンダー設定・GWS 連携・Drive 保存先・アカウント・バージョンが集約。<br>・**不足項目**: チュートリアル再表示、Pro プラン購入/復元導線（第2段階）、プライバシーポリシー・利用規約リンク、OSS ライセンス・地図出典表記、アカウント/データ削除案内。また 875 行の単一スクロールシートで肥大化。 |
| **10. 同種アプリの慣習的UI** | **一部逸脱** | ・ボトムナビにホームがなく左上ロゴタップで戻る導線は初見で気付きにくい（Android の標準バック操作・ボトムナビ慣習から外れる）。<br>・`MainActivity.kt:698-705` でホーム画面の FAB が常に「予定追加」に固定され、ホームからタスク/メモを追加する操作が直接見えない。<br>・`NotesScreen.kt` には検索バーがあるが `TasksScreen.kt` には検索バーがない。 |
| **11. 最小限の情報** | **概ね良好（開発文言露出あり）** | ・ホーム画面 (`TodayHubScreen.kt`) やトップバーの `MinimalGwsStatusAction` (`LinkPlanComponents.kt:131`) は情報抑制が効いている。<br>・**逸脱（本番前に必須修正）**: (1) `ui/screens/MapScreen.kt:722` に `"Googleマップを表示するには、AI Studio の Secrets パネルに MAPS_API_KEY を設定して再ビルドしてください（現在は代替マップを表示中）。"` と AI Studio 開発文言がユーザー UI に露出。(2) `data/map/PlacesSearchRepository.kt:188,235,274,309` に `"PLACES_API_KEY未設定"`, `"Nominatim"` 等の内部実装語がユーザー向け通知文言に露出。 |

---

## 5. A案（無料＋買い切り Pro）実装設計

※本フェーズでは設計のみを行い、課金 SDK 導入・機能制限実装は行わない。確定した Free／Pro 境界および上限値を反映しつつ、Google Places 月次上限（初期値 30 回）は**アプリ再ビルドなしで後から変更できる設定構造**として設計する。

### 5.1 権利判定の正本設計（Single Source of Truth）

UI や各画面に `if (isPro)` を散在させず、ドメイン層に**1か所の正本（`EntitlementPolicy`）**を置き、すべての機能ゲート（ViewModel の書き込み前検証＋UI の表示判定＋検索クエリ生成）が同じ正本を参照する構成とする。

```mermaid
flowchart LR
    Billing["PlayBillingDataSource<br/>(BillingClient INAPP / 980円)"] --> Repo["EntitlementRepository<br/>(正本 StateFlow)"]
    Cache["EntitlementLocalCache<br/>(オフライン猶予キャッシュ)"] <--> Repo
    Config["PlanLimitsConfig<br/>(既定値＋動的設定: Places月30回等)"] --> Policy["EntitlementPolicy<br/>(権利判定の唯一の正本)"]
    Repo --> Policy
    Policy --> VM["LinkPlanViewModel<br/>(操作前ガード)"]
    Policy --> UI["Compose UI<br/>(ロック表示 / 案内)"]
    Policy --> Drive["DriveDomainLogic<br/>(PDF/画像: ファイル名検索 vs 全文検索)"]
    Policy --> Places["PlacesSearchCoordinator<br/>(Pro優先・月30回可変 + Nominatimフォールバック)"]
```

#### コア型設計（`model/Entitlement.kt` 案）

```kotlin
enum class PlanTier { FREE, PRO }

enum class EntitlementSource {
    PLAY_BILLING_VERIFIED, // Play Billing queryPurchasesAsync で確認済み
    OFFLINE_CACHE,         // オフライン時のローカルキャッシュ猶予
    DEFAULT_FREE           // 未購入 / 返金・取消後
}

enum class PurchasePendingState { NONE, PENDING_PAYMENT }

data class EntitlementSnapshot(
    val tier: PlanTier = PlanTier.FREE,
    val source: EntitlementSource = EntitlementSource.DEFAULT_FREE,
    val pendingState: PurchasePendingState = PurchasePendingState.NONE,
    val lastVerifiedEpochMillis: Long? = null,
    val purchaseTokenHash: String? = null // トークン生値はUIへ出さない
) {
    val isPro: Boolean get() = tier == PlanTier.PRO
}

/**
 * プラン上限の単一設定正本。
 * proPlacesMonthlyLimit は初期値 30 としつつ、サーバー設定／Remote Config から
 * 動的上書き可能な構造にして、運用後にコード改変なしで調整できるようにする。
 */
data class PlanLimitsConfig(
    val freeMaxAttachmentsAndLinksPerItem: Int = 10, // 1アイテム（予定・タスク・メモ・場所）につき10まで
    val freeAllowedThemes: Set<AppThemeId> = setOf(
        AppThemeId.PAPER,
        AppThemeId.FOREST,
        AppThemeId.SLATE
    ), // ライト／ダーク／システム (ThemeMode) は全ユーザー無料
    val proPlacesMonthlyLimit: Int = 30, // 初期値30回/月（後から変更可能な動的設定を優先適用）
    val freePlacesSharedTierEnabled: Boolean = true // 無料はNominatim中心、Google検索は共有無料枠の範囲内
)

enum class GatedFeature {
    UNLIMITED_ATTACHMENTS_AND_LINKS,
    SUBTASKS,
    MEDIA_FULLTEXT_SEARCH_PDF_IMAGE,
    PRO_THEMES,
    PRO_GOOGLE_PLACES_SEARCH
}

sealed interface FeatureAccessDecision {
    data object Allowed : FeatureAccessDecision
    data class Blocked(
        val feature: GatedFeature,
        val reason: String,
        val canFallbackToFreeBehavior: Boolean = false
    ) : FeatureAccessDecision
}
```

#### 既存コードとの接続ポイント（確定仕様マッピング）

| 機能 | 既存コード箇所 | 無料（Free）時の扱い（既存データ保護前提） | Pro（980円買い切り）時の扱い |
| --- | --- | --- | --- |
| **基本機能（時間軸・カレンダー・繰り返しを含むタスク・メモ・GWS同期・マップと場所登録）** | `TodayHubScreen.kt`, `CalendarScreen.kt`, `TasksScreen.kt`, `TaskRecurrenceSection.kt`, `NotesScreen.kt`, `GwsSyncService.kt`, `MapScreen.kt` | **すべて利用可能**（繰り返しタスクの新規作成・編集・停止・完了時次回生成を含む） | すべて利用可能 |
| **添付・リンク（1件につき10まで／無制限）** | `LinkPlanViewModel.kt:212` (`linkCountFor`), `:2415` (`attachUnifiedItemsToEntity`), `:2477` (`linkEntities`), `LinkPlanComponents.kt:256-305` | 1件につき **10まで** 新規追加可能。操作起点アイテムの `linkCountFor(sourceType, sourceId)`（一括添付時は `現在件数 + 新規非重複件数 <= 10`）を `EntitlementPolicy` で事前判定。11件目以上の新規追加のみ制限し、既存11件以上の閲覧・遷移・解除はすべて可能（※双方向リンクの相手側 `target` にも10件上限を課すか起点側のみとするかは第2段階実装テストで明文化） | 無制限 |
| **親子タスク** | `LinkPlanViewModel.kt:1093` (`addSubtask`), `TasksScreen.kt`, `TaskEditorSheet.kt` | 新規子タスク作成のみ制限。既存の子タスク表示・完了切替・編集・親からの解除 (`detachSubtask`)・削除は常に可能 | 利用可能 |
| **PDF／画像（一覧・表示・ファイル名検索 vs 全文検索）** | `DriveDomainLogic.kt:184-224` (`buildSupportedFilesQuery`), `:291-394` (`mergeAndFilterNotesAndDriveFiles`), `LinkPlanViewModel.kt:1378` (`refreshDriveBrowse`), `NotesScreen.kt:121-142`, `NoteAttachmentPickerSheet.kt` | **一覧表示・プレビュー表示・ファイル名検索は無料**。<br>実装フック: `buildSupportedFilesQuery` に `allowBinaryMediaFullText: Boolean` を追加し、無料時は `PDF`/`IMAGE` に **`name contains` のみ** を適用（`ALL` カテゴリ検索時も `fullText contains` は Document/Markdown/Text のみに限定し、PDF/画像は `name contains` のみ）。`mergeAndFilterNotesAndDriveFiles` でも無料時は `PDF`/`IMAGE` に `driveFullTextHitIds` を適用しない（ローカルの `item.title` ファイル名一致は既存のまま動作） | PDF・画像の **全文検索 (`fullText contains`)** を含む全検索が利用可能 |
| **テーマ（無料3種 vs 全5種）** | `LinkPlanViewModel.kt:537` (`setAppTheme`), `SettingsSheet.kt:180-204` (`ThemeOptionTile`), `Models.kt:146-162` (`AppThemeId`) | **ペーパー (`PAPER`)・フォレスト (`FOREST`)・スレート (`SLATE`) の 3 種**が利用可能。**ライト／ダーク／システム (`ThemeMode`) はすべて無料**。`TERRACOTTA` / `COBALT` の選択のみ Pro 案内を表示 | 全 5 種（`PAPER` / `FOREST` / `SLATE` / `TERRACOTTA` / `COBALT`）利用可能 |
| **Google 場所検索** | `PlacesSearchRepository.kt`, `LinkPlanViewModel.kt:2158-2310`, `NominatimApi.kt` | **Nominatim 中心**。Google 検索は共有無料枠に余裕がある場合のみ利用し、上限超過・枠枯渇時は Nominatim へ自動フォールバック | **Pro 優先・月 30 回（後から変更可能）** まで Google 場所検索を利用可能。月上限超過時は Nominatim へ自動フォールバック |

### 5.2 Play Billing（買い切り非消費型・980円）ライフサイクル設計

1. **商品種別**: Google Play Billing Library（v7+）の **ワンタイム商品（`BillingClient.ProductType.INAPP` / 非消費型）**。
   - 商品 ID 案: `linkplan_pro_lifetime`（価格: **980円**、Play Console にて設定。表示価格はハードコードせず `ProductDetails.oneTimePurchaseOfferDetails.formattedPrice` を常に参照）。
   - 消費（`consumeAsync`）は**絶対に呼ばない**。購入完了後、`Purchase.PurchaseState.PURCHASED` かつ `!purchase.isAcknowledged` の場合は必ず `acknowledgePurchase` を実行する（3日以内に承認しないと Google Play が自動返金するため）。
2. **購入復元（Restore）**:
   - **自動復元**: アプリ起動時・`onResume` 時・Play Billing 接続完了時に `queryPurchasesAsync(ProductType.INAPP)` を実行し、`PURCHASED` 状態の購入があれば即座に `PRO` へ反映。同一 Google Play アカウントであれば機種変更・再インストール後も自動復元される。
   - **手動復元**: `SettingsSheet` に「購入を復元」ボタンを設置し、明示的に `queryPurchasesAsync` を再実行して結果（「Pro を復元しました」「購入履歴が見つかりません」）をユーザーへ通知する。
   - **アカウント切替時の注意**: Play Billing の購入権は端末の **Google Play ストアアカウント**に紐づく一方、LinkPlan データは **Firebase Auth の Google アカウント**に紐づく。両アカウントが異なる場合の混乱を避けるため、購入画面・復元画面に「購入は現在の Google Play アカウントに紐づきます」と明記する。
3. **オフライン時の扱い**:
   - Play Billing は端末内 Play ストアアプリのキャッシュからも `queryPurchasesAsync` を返すが、キャッシュ未取得や Play サービス一時障害に備え、直近検証済みの `EntitlementSnapshot`（最終検証時刻＋改ざん検知用の軽量整合情報）をローカル保存する。
   - オフライン時はキャッシュされた `PRO` 状態を維持（例: 猶予期間内は即座に無料落ちさせない）し、オンライン復帰時の次回 `queryPurchasesAsync` で正本と再同期する。
4. **保留（Pending）・返金（Refund）・取消（Revocation）時の扱い**:
   - **保留 (`PurchaseState.PENDING`)**: コンビニ払い・キャリア決済等で発生。この段階では `PRO` を付与せず、`pendingState = PENDING_PAYMENT` として「お支払いの確認待ちです」と表示し、`onPurchasesUpdated` または次回起動の `queryPurchasesAsync` で `PURCHASED` になった時点で承認＋付与する。
   - **返金／取消**: Google Play 上で返金・キャンセルされると、次回の `queryPurchasesAsync` 結果から該当購入が消滅する（サーバー検証併用時は Google Play Developer API の `purchases.products.get` / Voided Purchases API でも検知可能）。`EntitlementRepository` は `PRO` 購入が存在しないことを確認した時点で速やかに `PlanTier.FREE` へ戻し、ローカルキャッシュも更新する。
5. **無料へ戻っても既存データを隠さない・消さない原則**:
   - **絶対原則**: `PlanTier.FREE` になっても Firestore・Google Workspace・ローカルキャッシュの既存データは一切削除・非表示・閲覧ロックしない。
   - 具体的には:
     - **添付／リンク**: 1件につき 10 を超えて既に存在する添付・リンクはすべて通常通り表示・タップ遷移・解除（削除）が可能。「11件目以降の新規追加」のみブロックする。
     - **親子タスク**: 既存の親子階層はそのまま表示し、子タスクの完了切替・編集・親からの解除・削除は可能。「新規子タスク追加」のみ制限する。
     - **繰り返しタスク**: **無料機能**のため制限なし（無料へ戻っても従来通りそのまま作成・編集・継続・停止が可能）。
     - **PDF／画像**: 既に同期・登録されている PDF・画像の一覧表示・プレビュー閲覧・外部アプリで開く操作・**ファイル名検索**はすべて継続可能。「PDF／画像の全文検索 (`fullText`)」のみ制限する。
     - **テーマ**: 無料復帰時に Pro 専用テーマ（`TERRACOTTA` / `COBALT`）が選択中だった場合、ワークスペースデータには一切触れず、次回起動またはテーマ評価時に既定の無料テーマ（`PAPER`）へ安全にフォールバックし、ライト／ダーク／システム設定（`ThemeMode`）は維持する。

### 5.3 Google Places 月上限（初期値 30 回・可変）・API キー保護の構成案と費用構造比較

#### 現状の前提と脆弱性（コード確認済み）
1. **サーバーレス（クライアント直結）**: 現在バックエンドサーバーは存在せず、Firestore は `firestore.rules` により `/users/{userId}/*` の本人領域のみ（グローバル共有枠カウンタや改ざん不可の月次カウンタを置く安全な保存先がない）。
2. **クライアント内カウンタの限界**: 現在の `SharedPrefsPlacesQuotaStore` (`UiPreferencesStore.kt:298-334`) は端末ローカルの `SharedPreferences` に日次カウント（`AUTOCOMPLETE: 320`, `DETAILS: 320`, `SEARCH_TEXT: 160`）を端末時計基準で記録しているのみ。**アプリデータ削除・再インストール・端末時計変更・複数端末利用**で容易にリセットされ、Pro 月 30 回上限や全ユーザー共有無料枠の防衛にはならない。
3. **API キー露出とヘッダ不備**: `PlacesSearchRepository.kt:108-129, 153` は `BuildConfig.PLACES_API_KEY` を APK 内に埋め込み、Retrofit から `https://places.googleapis.com/v1/places:*` へ直接送信している。しかも **`X-Android-Package` / `X-Android-Cert` ヘッダを送っていない**ため、GCP 側で API キーに Android アプリ制限をかけると 403 で失敗し、逆に制限を外すと APK からキーを抽出した第三者に悪用される危険がある。
4. **「980円買い切り × 月 30 回（可変）」の採算・カウント設計**:
   - **手取り収益**: 980円買い切り（Google Play 15% 手数料適用時、税前手取り約 833 円 / 税別約 757 円、初回 1 回のみ）。
   - **変動費の構造**: Google Places API (New) は月次無料枠を超過した分からリクエスト従量課金となる（例: Text Search / Autocomplete+Details で 1,000 回あたり約 \$17〜\$32 規模、最新 SKU 単価は Google Cloud 料金表で要確認）。仮に無料枠超過後に 1 検索 ≈ 3〜5 円とすると、月 30 回フル利用する Pro ユーザー 1 人あたり **月 90〜150 円の継続原価**が発生し、5〜8 か月で 980 円の粗利を消化し切る。
   - **「1回」の数え方の整理（重要）**: 現状コードのように入力途中デバウンスごとの `autocomplete`・選択時の `getPlace`・確定時の `searchText`・30 日経過座標の `refreshCoordinatesOnly` を別々に叩くと、1 回の場所検索で複数 API コールを消費してしまう。Pro 月 30 回をユーザー体感と原価の両面で守るには、**(a) Google 検索は「検索確定 1 回（または Autocomplete セッション＋Details 選択 1 回）＝ 1 カウント」と明確定義し、検索確定型 (`searchText`) 中心に寄せて入力中キーストローク課金を抑える**、**(b) `proPlacesMonthlyLimit`（初期値 30）をサーバー設定／Remote Config で後から変更可能にし、実利用分布と無料枠消化率に応じて調整できる構造にする**ことが必須である。
5. **Nominatim 公開サーバーの利用規約リスク**: `https://nominatim.openstreetmap.org/` は最大 1 req/sec・オートコンプリート禁止・商用モバイルアプリの大量アクセス禁止。無料・フォールバック時は検索確定時のみ（オートコンプリートなし・レート制限厳守）に限定しつつ、ユーザー増に備えた代替ジオコーダ（セルフホスト Photon/Nominatim や Android `Geocoder` 併用等）も視野に入れる必要がある。

#### 「月 30 回を後から変えられる形」の設計
- **サーバー側設定（推奨・案2/案3）**: Firestore のサーバー専用設定ドキュメント（例: `system_config/places_policy`）または Cloud Run 環境変数に `pro_monthly_limit = 30`, `free_shared_monthly_pool = <運用値>` を保持。プロキシ API が毎リクエスト（短時間キャッシュ付き）で参照し、レスポンスヘッダ／JSON に `{ limit, used, remaining, resetAt }` を返却する。アプリ側は表示とフォールバック判定をそのレスポンスに従うだけでよく、**アプリアップデートなしで上限回数の増減・緊急停止が可能**。
- **クライアント補助（案1/初期段階）**: Firebase Remote Config（またはサーバー応答キャッシュ）で `pro_places_monthly_limit`（既定値 `30`）を取得し、`PlanLimitsConfig` へ注入する。

#### 現実的な構成案の比較

| 構成案 | アーキテクチャ概要 | APIキー保護 | 月30回上限・Pro優先・可変性の強制力 | 固定費・変動費の形 | 推奨フェーズ |
| --- | --- | --- | --- | --- | --- |
| **案1: クライアント完結＋Remote Config＋GCP日次クォータ上限** | サーバーなし。Retrofit に `X-Android-Package`/`X-Android-Cert` を付与（または Places SDK for Android へ切替）。上限値 `30` は Remote Config で可変化し、端末内＋本人Firestoreに月次カウンタを記録。GCP API の日次/分次クォータ上限を緊急ブレーキにする。 | △（キーはAPK内に残るが Android パッケージ+署名制限で外部流用を緩和） | △（端末カウンタは回避可能。GCP 日次クォータ到達時は **Pro ユーザー含め全員停止** となり Pro 優先を守れない） | サーバー固定費 **0円**。Google Places は無料枠内なら **0円**（GCP クォータ上限を無料枠内に固定すれば超過課金リスクを抑制可） | クローズドテスト・小規模検証まで |
| **案2: 軽量サーバーレスプロキシ（Cloud Run / Cloud Functions + Firebase Auth + App Check + Firestore サーバー専用カウンタ）** | Android アプリから `PLACES_API_KEY` を**完全削除**。アプリは Firebase ID Token（＋Play Integrity / App Check）付きでプロキシ API を呼ぶ。サーバーが (a) Play Billing 購入トークン検証結果（`purchases.products.get` をキャッシュ）で Free/Pro を判定、(b) サーバー設定から `pro_monthly_limit`（初期値 `30`、いつでも変更可）を読み込み、Firestore サーバー専用コレクション（`firestore.rules` でクライアント書込不可）の「ユーザー別月間カウンタ」と「Free 共有無料枠カウンタ」をトランザクション加算、(c) 上限内なら Places API (New) を代理呼び出しし最小フィールド＋残回数を返却、上限超過なら `429 QUOTA_EXCEEDED` を返してアプリ側が Nominatim へフォールバック。 | ◎（キーはサーバーの Secret Manager のみ。APK に一切含まれない） | ◎（ユーザー別月 30 回上限・Free 共有枠・Pro 優先枠・上限変更をサーバーで厳密強制可能。改ざん不可） | Firebase Blaze プラン要。Cloud Run / Cloud Functions は月200万リクエスト等の無料枠が大きく、小〜中規模では**サーバー費はほぼ 0〜数百円/月**。Places API もサーバー側で総量上限を厳密制御できるため、**980円買い切り**の原価暴走を構造的に防止可能。 | **本番 Pro 販売時の推奨構成** |
| **案3: 段階導入（ハイブリッド）【推奨】** | **Step A（クローズドテスト）**: 案1（Android 証明書制限＋Free はオートコンプリート無効・Nominatim 優先＋Remote Config による月 30 回可変設定＋GCP 日次ハードキャップ＋予算アラート）で早期検証。<br>**Step B（980円買い切り Pro 本番販売前）**: 案2 の薄いプロキシ（1エンドポイント群のみ）を導入し、`PLACES_API_KEY` をアプリから撤去、Pro 月 30 回上限（可変）と Free 共有枠をサーバー正本で制御。 | テスト期△ → 本番◎ | テスト期△ → 本番◎ | 初期開発コストを最小化しつつ、課金開始後の原価暴走リスクを確実に遮断 | **最有力** |

> **補足（Google Maps SDK の `MAPS_API_KEY` について）**: 地図描画用の `MAPS_API_KEY` は Android SDK 仕様上マニフェストに配置する必要があるため、必ず **Places 用キーとは分離**し、Maps SDK for Android のみ許可＋本番パッケージ名・SHA-1（アップロード鍵＆Play App Signing 鍵）で厳格に制限すること。Maps SDK for Android の基本マップ表示（Dynamic Maps）は無料枠・単価体系を Google Cloud 最新料金表で事前確認する。

---

## 6. 本番公開までの障害一覧（依存関係順）

```mermaid
flowchart TD
    B1["1. パッケージ名確定<br/>(applicationId / namespace)"] --> B2["2. 署名設定<br/>(Upload Key + Play App Signing<br/>SHA-1/SHA-256確定)"]
    B1 --> B4["4. Play Console 登録<br/>(アプリ作成・Data safety・削除導線)"]
    B6["6. プライバシーポリシー公開<br/>(独自ドメイン HTTPS +<br/>Google Limited Use 記載)"] --> B3["3. OAuth 同意画面の本番公開・審査<br/>(Calendar/Tasks Sensitive +<br/>Drive Restricted/CASA判断)"]
    B2 --> B3
    B2 --> B4
    B6 --> B4
    B4 --> B5["5. Play Billing 商品登録<br/>(内部テストAAB + 非消費型Pro SKU)"]
    B3 --> B7["7. クローズドテスト<br/>(12人×14日要件・審査対応)"]
    B5 --> B7
```

### 障害 1: パッケージ名（`applicationId` / `namespace`）の最終確定
- **現状の障害**: `applicationId = "com.aistudio.linkplan.kxrvmt"`, `namespace = "com.example"`。
- **依存関係**: **最上流（すべての後続工程の前提）**。Play Console 登録後は `applicationId` を変更できない。
- **対応事項**:
  - 本番用 `applicationId` を確定する（変更する場合は本番 Firebase アプリ、OAuth Android クライアント、Maps API キー制限を新 ID で作成）。
  - `app/src/main/res/values/firebase_applet_config.xml` の AI Studio 命名 DB ID を本番 Firebase 構成へ切り替え、ビルドフレーバー／環境別に分離する。

### 障害 2: 署名（Upload Key・Play App Signing・デバッグ署名再現性）
- **現状の障害**:
  - `app/build.gradle.kts:28-40` が AI Studio 向け `debug.keystore` / `my-upload-key.jks` 前提。
  - `release` の `isMinifyEnabled = false`（R8 難読化・リソース縮小が無効で APK 肥大＆逆コンパイル容易）。
- **依存関係**: 障害 1（パッケージ名確定）に依存。障害 3（OAuth）・障害 4（Play Console）の前提。
- **対応事項**:
  - 本番用 Upload Keystore を安全なローカル／シークレット管理基盤で生成（リポジトリ外管理）し、Play App Signing を有効化。
  - **Upload Key と Play App Signing Key の両方**の SHA-1 / SHA-256 を Firebase および GCP OAuth Android クライアント・Maps API キー制限へ登録（Play App Signing の SHA-1 を登録し忘れると、Play ストア経由で配信したアプリで Google サインイン・GWS OAuth・Maps が全滅する）。
  - `isMinifyEnabled = true` 導入と `proguard-rules.pro`（Moshi / Firestore `@Keep` / Play Billing / Retrofit）検証。

### 障害 3: OAuth 同意画面の本番公開と審査（Calendar / Tasks / Drive スコープ）
- **現状の障害（最大級の技術・コスト・期間リスク）**:
  - `GwsAuthManager.kt:22-24` が以下 3 スコープを同時要求している:
    1. `https://www.googleapis.com/auth/calendar`（**Sensitive**）
    2. `https://www.googleapis.com/auth/tasks`（**Sensitive**）
    3. `https://www.googleapis.com/auth/drive`（**Restricted**）
  - **`.../auth/drive`（フルアクセス）は Restricted スコープ**であり、Google OAuth 本番審査に加えて **第三者機関による年次 CASA Tier 2 セキュリティ評価（有償・数週間〜数か月）** が必須となる。
  - テスト状態（Testing）のままではテストユーザー上限 100 名かつトークン有効期限 7 日に制限され、一般公開できない。
- **依存関係**: 障害 1（パッケージ名）、障害 2（SHA-1）、障害 6（検証済みドメイン上のプライバシーポリシー＆ホームページ公開）に依存。
- **対応事項（意思決定が最優先）**:
  - **重要判断**: Drive スコープを `https://www.googleapis.com/auth/drive.file`（非制限・アプリ作成ファイル＋Google Picker/SAFでユーザーが選んだファイルのみアクセス可能、CASA 不要）へ縮小できるか、それとも全 Drive 検索／共有ドライブ閲覧のために CASA Tier 2 を受審するかを早期に決定する。
    - `drive.file` へ縮小する場合: Drive 内の既存任意ファイル一覧・共有ドライブ横断検索の仕様変更が必要になるが、審査期間と年次監査コストを大幅に削減できる。
  - OAuth 審査準備物: 検証済みドメインのホームページ・プライバシーポリシー、英語または審査対応のスコープ利用説明、各スコープの動作を示す YouTube デモ動画（アプリ名・クライアント ID・同意画面・実際の同期動作を撮影）。

### 障害 4: Play Console セットアップとアプリ側ポリシー準拠
- **現状の障害**:
  - `FirestoreErrorHandler.kt:39-55` でメールアドレス・UID が Logcat に出力される（PII 漏洩）。
  - `MapScreen.kt:722` に AI Studio 開発者向け文言が残存、`PlacesSearchRepository.kt` に内部実装語が露出。
  - `AndroidManifest.xml:11` の `allowBackup="true"` に対するバックアップ除外設定が未定義。
  - アプリ内・Web 上のアカウント／データ削除導線が未実装。
  - 初回チュートリアルおよび再表示機能が未実装。
- **依存関係**: 障害 1（パッケージ名）、障害 2（署名）、障害 6（プライバシーポリシー URL）に依存。
- **対応事項**:
  - Play Console アプリ作成、コンテンツレーティング、Data safety 申告、アプリアクセス手順（Google ログイン必須のため審査用テストアカウントを用意）、アカウント/データ削除 URL 登録。
  - 上記コード上の本番阻害要因（Logcat PII、AI Studio 文言、Auto Backup 除外、位置情報 COARSE のみ許可時のハンドリング、データ削除機能）の修正。

### 障害 5: 商品登録（Play Billing）
- **現状の障害**: Billing SDK 未導入、Play Console 商品未登録（※価格 980 円・無料上限 10/件・無料テーマ 3 種・Places 月 30 回可変の仕様値は確定済み）。
- **依存関係**: 障害 4（Play Console アプリ作成＋Billing 権限付き内部テスト AAB の初回アップロード）に依存。
- **対応事項**:
  - 第2段階で Play Billing Library 導入・`EntitlementRepository` / `EntitlementPolicy` 実装・内部テストトラックへ AAB アップロード。
  - Play Console で買い切り非消費型 SKU（980円）を作成・有効化し、ライセンステスターを登録して購入・復元・保留・返金テストを実施。

### 障害 6: プライバシーポリシー・利用規約・クレジット公開
- **現状の障害**: 公開 URL 未整備、アプリ内（`AuthScreen.kt` / `SettingsSheet.kt`）にリンク・OSS ライセンス表示なし。`NominatimApi.kt:53` の `https://linkplan.app` も実在/所有確認が必要。
- **依存関係**: 障害 3（OAuth 審査）および障害 4（Play Console）の**先行前提**（早期着手が必要）。
- **対応事項**:
  - 所有ドメイン（Google Search Console で所有権確認済み）にプライバシーポリシー、利用規約、サポート/データ削除案内ページを公開。
  - Google API Services User Data Policy（Limited Use）を明記。
  - アプリ内設定画面にプライバシーポリシーリンク、OSS ライセンス画面（`noto_sans_jp` / `plus_jakarta_sans` の OFL 1.1 および Gradle 推移依存ライセンス）、地図データ出典表記を実装。

### 障害 7: クローズドテスト（Closed Testing）
- **現状の障害**: テスト体制・テスターアカウント・OAuth テスト許可リスト未整備。
- **依存関係**: 障害 2〜6 すべてに依存（ただし OAuth 審査完了前でも、テストユーザー 100 名以内の OAuth Testing allowlist を使えばクローズドテストの先行開始自体は可能。ただしトークン 7 日失効に注意）。
- **対応事項**:
  - 個人 Play Console アカウントの場合、本番リリース申請条件（現行要件: 12 名以上のオプトイン済みテスターによる 14 日間連続テスト。申請前に最新 Play Console 要件を再確認すること）を満たす計画を立てる。
  - クローズドテスト開始前に、内部テストで Play App Signing 配信バイナリによる Google サインイン・GWS 同期・Maps/Places・Play Billing テスト購入／復元を一通り検証する。

---

## 7. 未確認事項・第2段階への申し送り

### 7.1 本監査で未確認の事項（外部環境・オンライン実行待ち）
1. **Gradle 単体テスト (`./gradlew testDebugUnitTest`) およびデバッグビルド (`./gradlew assembleDebug`) の実実行結果**: 本 VM は外部 Maven/Gradle ホストへ接続不可のため未実行。オンライン環境（JDK 21 + Android SDK `platforms;android-36.1` + `build-tools;36.x`）で実行確認が必要。
2. **推移的依存関係と全ライセンスの自動抽出**: `./gradlew :app:dependencies` およびライセンスプラグインによる推移的依存の完全一覧は未取得。
3. **Firestore セキュリティルールテスト (`firestore.test.js`) の実実行**: `@firebase/rules-unit-testing` と Firebase Emulator 未導入のため未実行。
4. **本番 GCP / Firebase / Play Console の現在の設定実態**: 変更禁止・外部コンソール参照不可のため、既存 Firebase プロジェクト構成、Maps/Places API の最新料金・無料枠閾値、ドメイン所有状況（`linkplan.app` 等）は未確認。

### 7.2 次工程（Phase 2）の推奨順序
1. **意思決定ゲート（コード変更前）**:
   - 本番 `applicationId` の確定
   - `https://www.googleapis.com/auth/drive`（CASA Tier 2） vs `drive.file` の方針確定
   - 公開ドメイン（プライバシーポリシー／OAuth 検証用）の確定
   - 実装細部の最終確認（双方向リンクの「1件につき10まで」を起点側のみ判定するか両端判定するか、および Google 場所検索「1回」のカウント単位）
2. **Phase 2-A（基盤・ビルド・コンプライアンス整備）**:
   - オンライン環境／CI（GitHub Actions 等）での `testDebugUnitTest`・`assembleDebug` 再現と `debugConfig` フォールバック最小修正
   - 推移的依存ライセンス抽出・OSS ライセンス画面組み込み
   - 本番阻害バグ修正（`FirestoreErrorHandler.kt` の PII ログ削除、`MapScreen.kt:722` の AI Studio 文言削除、`allowBackup` 除外ルール、未使用 `GwsSyncSheet.kt`・未使用依存整理、位置情報 COARSE 対応）
   - 初回チュートリアル＋設定からの再表示、データ削除導線、プライバシーポリシーリンク追加
3. **Phase 2-B（A案実装・検証）**:
   - `EntitlementRepository` / `EntitlementPolicy`（正本1か所）と Play Billing 非消費型 Pro（980円）の導入
   - PDF/画像の無料ファイル名検索（`name contains`）vs Pro 全文検索（`fullText contains`）分離、添付/リンク1件10上限、親子タスク制御、無料3テーマ／Pro全5テーマ制御の実装
   - Places プロキシ（Cloud Run / Cloud Functions + App Check）と動的変更可能な月 30 回上限＋Nominatim フォールバックの実装
   - R8 (`isMinifyEnabled = true`) 有効化と内部テスト → クローズドテスト実施
