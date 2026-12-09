# BatteryLink

<div align="center">

<img src="docs/banner.jpg" alt="BatteryLink" width="100%" />

**どの Android 端末からでも、全デバイスのバッテリー残量と接続トポロジーを一覧し、そのまま遠隔操作できます。**
BLE アドバタイズを優先し、LAN／テザリングへ自動フォールバック。中継デバイス、ルール自動化、アプリ内更新に対応。

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**言語 / Languages:**
[简体中文](README.md) · [English](README.en.md) · **日本語** · [한국어](README.ko.md) ·
[Deutsch](docs/i18n/de.md) · [Français](docs/i18n/fr.md) · [Español](docs/i18n/es.md) ·
[Português](docs/i18n/pt.md) · [Русский](docs/i18n/ru.md) · [العربية](docs/i18n/ar.md)

[APK をダウンロード](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [使い方](docs/USAGE.md) · [ビルド手順](docs/TUTORIAL.md) · [プロトコル](docs/PROTOCOL.md)

</div>

---

## 概要

BatteryLink は「バッテリー残量を見る」ことをリアルタイムのトポロジー図に変えます。

- **自分の端末**は常に最上部に固定され、グラデーションで強調表示されます
- **直接接続された端末**（BLE／LAN）は残量・充電・型番・OS・電波強度・Wi-Fi/Bluetooth 状態を完全表示
- **中継端末**（タブレット経由で接続されたウォッチなど）は「タブレット経由」として基本情報のみ表示し、直接接続と誤認させません
- ペアリング済みの端末は**遠隔操作**が可能：状態更新、Wi-Fi／Bluetooth パネル表示、ライト、振動、音量、アプリ終了
- **ルールブロック**で「条件 → アクション」を自動化
- **アプリ内更新**で GitHub Releases を確認し、APK をダウンロードしてインストーラーを起動

## 機能

| 項目 | 内容 |
|---|---|
| 検出とペアリング | BLE アドバタイズ + LAN UDP ハートビート。**双方確認方式**で、相手端末が「同意」を押す必要あり |
| 残量取得 | アドバタイズ、GATT 通知、標準バッテリーサービス 0x180F、LAN ハートビートの 4 経路 |
| 省電力 | 10 秒スキャン／20 秒停止、LOW_POWER アドバタイズ、ハートビート 5〜600 秒、変化時は即時送信 |
| トポロジー | 自機／直接／中継の 3 階層、リスト／グリッド表示、トポロジーバー |
| 遠隔操作 | Wi-Fi パネル、Bluetooth パネル、ライト、振動、音量、画面起動、通知、相手アプリ終了 |
| ルール | 残量低下／オンライン／オフライン／充電開始／毎日時刻 → 8 種類のアクション、5 分クールダウン |
| 通知 | 端末ごとのしきい値、ダイアログ＋高優先度通知、3% のヒステリシス |
| スケジュール | 毎日の監視開始／停止、再起動後も自動復元 |
| 更新 | 起動時のサイレント確認＋手動確認、アプリ内でダウンロード・インストール |
| 識別 | 安定した端末 ID（`BL-XXXXXXXXXX`）、自機・相手ともに名前変更可 |

## クイックスタート

1. [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) から `BatteryLink-v2.3.0.apk` をダウンロード、またはアプリ内「設定 → 更新」から直接更新。
2. Android 端末 2 台以上にインストールし、Bluetooth と通知の権限を許可。
3. 相手端末が一覧に現れたら詳細を開き「ペアリングを要求」。**相手端末にダイアログが出るので、本人が「同意」を押す必要があります。**
4. 自動化したい場合は「ルール」タブで作成。

> 要件：Android 8.0（API 26）以上、BLE ペリフェラル対応。

## 画面

| 起動 | ホーム | ルール | 設定 |
|---|---|---|---|
| ![](docs/screenshot-splash.jpg) | ![](docs/screenshot-home.jpg) | ![](docs/screenshot-rule.jpg) | ![](docs/screenshot-settings.jpg) |

## プロトコル概要

```
BLE アドバタイズ（10 バイト、接続不要）
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

GATT カスタムサービス 0xFB00
  FB01 META    read/notify  JSON メタデータ + peers[]
  FB02 STATUS  read/notify  残量／充電／省電力
  FB03 CONTROL write        JSON コマンド
  FB04 EVENT   notify       コマンド応答

LAN（UDP 9876、テザリング／同一サブネット）
  announce / query / cmd / reply、JSON、magic=BLNK
```

詳細は [docs/PROTOCOL.md](docs/PROTOCOL.md)。

## ウェアラブルの残量が読めない理由

Mi Band などのウェアラブルは、本アプリから**直接残量を読めません**。理由は 3 つあり、いずれも実装漏れではありません。

1. **サードパーティ実行環境がない** — バンドは APK をインストールできず `desktop_agent.py` も動かないため、「相手が自分で報告する」経路が存在しません。
2. **独自プロトコル＋ベンダー認証** — バンドの GATT サービスは非標準 UUID を使い、読み書きにはベンダーアプリ（Mi Fitness／Zepp）が発行するセッションキーが必要です。第三者アプリでは再現できません。
3. **標準バッテリーサービスを公開していない** — 多くのバンドは `0x180F` をアドバタイズせず、アドバタイズに残量フィールドも含めません。したがってアドバタイズ読み取りも GATT 読み取りも成立しません。

**できること**：バンドがスマホ／タブレットに接続され、その端末が BatteryLink を中継として動かしている場合、バンドは「〜経由」として表示されます。親端末がベンダー API 経由で残量を取得できれば、その値が転送され「中継レポート」と明示されます（直接読み取りではありません）。

## 制約（プラットフォーム仕様）

| デバイス | 結論 |
|---|---|
| Android 8+ スマホ／タブレット | ✅ 直接インストール、相互に表示可能 |
| ノート PC／デスクトップ | ⚠️ APK 不可。`companion/desktop_agent.py` を LAN で実行 |
| Mi Band などのウェアラブル | ❌ 上記のとおり直接読み取り不可 |
| HarmonyOS NEXT | ❌ Android APK 非対応。LAN レポーターのみ |
| Wi-Fi／Bluetooth のオンオフ | ⚠️ Android 10 以降 Wi-Fi、13 以降 Bluetooth の直接切替は不可。システムパネルを開きます |
| バックグラウンドでの画面起動 | ⚠️ OS 制限あり。失敗時は高優先度通知にフォールバック |

## ビルド

```bash
# JDK 17+ が必要。Gradle wrapper 同梱
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- compileSdk / targetSdk 34、minSdk 26、AGP 8.2.2、Kotlin 1.9.22
- 署名：`keystore/batterylink.jks`（Git 管理外）。無い場合は debug 署名にフォールバック

手順の詳細は [docs/TUTORIAL.md](docs/TUTORIAL.md)。

## 更新の仕組み

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → tag_name と versionName をセマンティック比較
  → assets の最初の .apk を取得
  → アプリ専用領域へダウンロード
  → FileProvider 経由でシステムインストーラーを起動
```

新バージョンは `v2.3.0` のようなタグで Release を作成し、`BatteryLink-v2.3.0.apk` を添付するだけです。

## 作者

**Made by Banana** — Songyuanhong（中国 江蘇省 淮安）

- GitHub: <https://github.com/Songyuanhong-nnn>
- プロジェクトサイト: <https://songyuanhong-nnn.github.io/HuiYE/>

## ライセンス

MIT License。[LICENSE](LICENSE) を参照。
