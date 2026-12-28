# LinkPlan

Google Workspace連携対応のカレンダー・メモ・タスク・マップ統合スケジュール管理アプリ（Android）です。

## 現在の状態

- v12 ／ release 14
- 無料コア＋¥980買い切りPro、広告なし（無料範囲のデータは隠さない方針）
- Google Drive連携は `drive.file` スコープのみを使用

## 構成

| パス | 説明 |
| :--- | :--- |
| `app/` | Android アプリ本体（Kotlin / Gradle） |
| `docs/production/` | 本番運用まわりのドキュメント |
| `firebase.json` / `firestore.rules` / `firebase-blueprint.json` | Firebase / Firestore の設定 |
| `public/` | 静的アセット |
| `metadata.json` | Google AI Studio 由来のプロジェクトメタデータ |

## ビルド

Gradle Wrapper（`gradlew` / `gradlew.bat`）でビルドします。
