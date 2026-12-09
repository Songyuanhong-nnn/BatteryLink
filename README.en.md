# BatteryLink

<div align="center">

<img src="docs/banner.jpg" alt="BatteryLink" width="100%" />

**See every device's battery and connection topology from any Android device — and control them remotely.**
BLE advertisements first, LAN / hotspot as fallback. Relay-aware, rule automation, in-app updates.

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.22-7F52FF)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**Languages:**
[简体中文](README.md) · **English** · [日本語](README.ja.md) · [한국어](README.ko.md) ·
[Deutsch](docs/i18n/de.md) · [Français](docs/i18n/fr.md) · [Español](docs/i18n/es.md) ·
[Português](docs/i18n/pt.md) · [Русский](docs/i18n/ru.md) · [العربية](docs/i18n/ar.md)

[Download APK](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [Usage](docs/USAGE.md) · [Build guide](docs/TUTORIAL.md) · [Protocol](docs/PROTOCOL.md) · [Project site](https://songyuanhong-nnn.github.io/HuiYE/)

</div>

---

## What it is

BatteryLink turns "checking battery levels" into a live topology map:

- **Your device** is pinned on top with a gradient highlight — you always know where you are
- **Direct peers** (BLE / LAN) show full details: battery, charging, model, OS, RSSI, Wi-Fi/BT state
- **Relayed devices** (a watch paired to your tablet) appear as "via Tablet" with basic info only — never faked as direct
- Paired peers can be **remotely controlled**: refresh, open Wi-Fi/Bluetooth panels, torch, vibrate, volume, or quit the app
- **Rule blocks** turn "condition → action" into automation
- **In-app updates** check GitHub Releases, download the APK and launch the installer

## Features

| Area | Capability |
|---|---|
| Discovery & pairing | BLE advertisement scan + LAN UDP heartbeat; **mutual confirmation** — the target device must tap Accept |
| Battery sources | Advertisement payload, GATT status notify, standard Battery Service 0x180F, LAN heartbeat |
| Power budget | 10 s scan / 20 s pause, LOW_POWER advertising, heartbeat 5–600 s, instant change reports |
| Topology | Self / direct / relayed tiers, list & grid views, topology strip |
| Remote control | Wi-Fi panel, Bluetooth panel, torch, vibrate, volume, wake, notify, remote quit |
| Rules | Battery below / online / offline / charging start / daily time → 8 actions, 5 min cooldown |
| Alerts | Per-device threshold, dialog + high-priority notification, 3 % hysteresis |
| Schedule | Daily start/stop of the listener, restored after reboot |
| Updates | Silent check on launch + manual check, download and install in-app |
| Identity | Stable device ID (`BL-XXXXXXXXXX`), custom names for self and peers |

## Quick start

1. Download `BatteryLink-v2.2.0.apk` from [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest), or update in-app via **Settings → Update**.
2. Install on two or more Android devices and grant Bluetooth / notification permissions.
3. When a peer appears, open its detail sheet → **Request pairing**. **The peer receives a dialog and must tap Accept.**
4. For automation, create a rule in the **Rules** tab.

> Requires Android 8.0 (API 26)+ with BLE peripheral support.

## Screens

| Splash | Home | Rules | Settings |
|---|---|---|---|
| ![](docs/screenshot-splash.jpg) | ![](docs/screenshot-home.jpg) | ![](docs/screenshot-rule.jpg) | ![](docs/screenshot-settings.jpg) |

## Protocol at a glance

```
BLE advertisement (10 bytes, no connection needed)
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

GATT custom service 0xFB00
  FB01 META    read/notify  JSON metadata + peers[]
  FB02 STATUS  read/notify  battery / charging / power-save
  FB03 CONTROL write        JSON command
  FB04 EVENT   notify       command receipt

LAN (UDP 9876, hotspot or same subnet)
  announce / query / cmd / reply, JSON, magic=BLNK
```

Full frames, command table and security model: [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Why wearables' battery cannot be read

Bands such as Mi Band **cannot** have their battery read by this app. Three independent reasons, none of them an implementation gap:

1. **No third-party runtime** — a band cannot install an APK nor run `desktop_agent.py`, so there is no "peer reports its own battery" path.
2. **Private protocol + vendor auth** — band GATT services use non-standard UUIDs and require a session key issued by the vendor app (Mi Fitness / Zepp) after its own pairing. A third-party app cannot reproduce it.
3. **No standard Battery Service** — most bands neither advertise `0x180F` nor include a battery field in the advertisement, so neither advertisement-reading nor GATT-reading works.

**What does work**: if the band is connected to a phone/tablet that runs BatteryLink as a relay, the band appears as "via <parent>". When the parent can obtain the band's battery through a vendor API, that value is forwarded and labelled **"relay report"** — explicitly not a direct read.

## Boundaries (platform facts, not design choices)

| Device | Verdict |
|---|---|
| Android 8+ phone / tablet | ✅ Install directly, act as viewer and target |
| Laptop / desktop | ⚠️ No APK; run `companion/desktop_agent.py` over LAN |
| Mi Band and similar wearables | ❌ See above — battery cannot be read directly |
| HarmonyOS NEXT | ❌ Does not run Android APKs; LAN reporter only |
| Wi-Fi / Bluetooth toggle | ⚠️ Android 10+ forbids direct Wi-Fi toggling, 13+ forbids Bluetooth toggling; the system panel is opened instead |
| Background UI launch | ⚠️ Restricted by the OS; falls back to a high-priority notification |

## Build

```bash
# JDK 17+ required; Gradle wrapper is bundled
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

- compileSdk / targetSdk 34, minSdk 26, AGP 8.2.2, Kotlin 1.9.22
- Release signing: `keystore/batterylink.jks` (git-ignored). Falls back to the debug key when absent.

Step-by-step guide: [docs/TUTORIAL.md](docs/TUTORIAL.md).

## Project layout

```
BatteryLink/
├── app/src/main/java/com/batterylink/app/
│   ├── core/        BleProtocol · NodeIdentity · KnownDeviceStore · DeviceRepository
│   │                AlertCenter · RuleEngine · UpdateChecker · ApkUpdater
│   ├── ble/         BleScanner · BleConnector · BlePeripheral
│   ├── net/         LanTransport (UDP discovery / heartbeat / command / peers)
│   ├── control/     RemoteControl (pair confirmation + Wi-Fi/BT/torch/vibrate/volume/quit)
│   ├── service/     MonitorService (foreground) · ScheduleReceiver (daily schedule)
│   ├── ui/          Splash · DeviceList · DeviceDetail · Rules · Settings
│   └── model/       DeviceInfo · Rule
├── companion/desktop_agent.py   desktop reporter
├── docs/                        banner, screenshots, guides, protocol, i18n
└── keystore/                    signing key (local only, git-ignored)
```

## Update pipeline

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → semantic compare of tag_name against local versionName
  → pick the first .apk asset's browser_download_url
  → download into the app's private dir (external-files/updates)
  → FileProvider grant → system installer (in-place upgrade)
```

To ship a release: create a GitHub Release tagged `v2.3.0` and attach `BatteryLink-v2.3.0.apk`. Clients pick it up within 24 hours or on a manual check.

## Author

**Made by Banana** — Songyuanhong, Huai'an, Jiangsu, China

- GitHub: <https://github.com/Songyuanhong-nnn>
- Project site: <https://songyuanhong-nnn.github.io/HuiYE/>
- Issues: please include device model and Android version

## License

MIT, see [LICENSE](LICENSE).
