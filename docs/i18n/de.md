# BatteryLink

<div align="center">

<img src="../../docs/banner.jpg" alt="BatteryLink" width="100%" />

**Batteriestand und Verbindungstopologie aller Geräte von jedem Android-Gerät aus sehen — und sie fernsteuern.**
BLE-Advertising zuerst, LAN/Hotspot als Rückfallebene. Relay-fähig, Regelautomatisierung, In-App-Updates.

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**Sprachen:**
[简体中文](../README.md) · [English](../README.en.md) · [日本語](../README.ja.md) · [한국어](../README.ko.md) ·
**Deutsch** · [Français](fr.md) · [Español](es.md) ·
[Português](pt.md) · [Русский](ru.md) · [العربية](ar.md)

[APK herunterladen](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [Anleitung](USAGE.md) · [Build-Guide](TUTORIAL.md) · [Protokoll](PROTOCOL.md)

</div>

---

## Was es ist

BatteryLink macht aus „Batteriestand prüfen" eine lebende Topologiekarte:

- **Das eigene Gerät** steht immer oben, mit Farbverlauf hervorgehoben
- **Direkt verbundene Geräte** (BLE/LAN) zeigen alle Details: Ladestand, Laden, Modell, OS, RSSI, WLAN/Bluetooth
- **Weitergereichte Geräte** (z. B. eine Uhr am Tablet) erscheinen als „über Tablet" mit Basisdaten — nie als Direktverbindung getarnt
- Gepaarte Geräte lassen sich **fernsteuern**: aktualisieren, WLAN-/Bluetooth-Panel öffnen, Taschenlampe, Vibration, Lautstärke, App beenden
- **Regelblöcke** machen aus „Bedingung → Aktion" Automatisierung
- **In-App-Updates** prüfen GitHub Releases, laden die APK und starten den Installer

## Funktionen

| Bereich | Umfang |
|---|---|
| Erkennung & Pairing | BLE-Scan + LAN-UDP-Heartbeat; **beidseitige Bestätigung** — das Zielgerät muss zustimmen |
| Batteriequellen | Advertising-Payload, GATT-Notify, Standard Battery Service 0x180F, LAN-Heartbeat |
| Energie | 10 s Scan / 20 s Pause, LOW_POWER-Advertising, Heartbeat 5–600 s, sofortige Änderungsmeldung |
| Topologie | Eigenes / direktes / weitergereichtes Gerät, Listen- und Rasteransicht |
| Fernsteuerung | WLAN-Panel, Bluetooth-Panel, Taschenlampe, Vibration, Lautstärke, Wecken, Benachrichtigung, Beenden |
| Regeln | Akku niedrig / online / offline / Ladebeginn / tägliche Zeit → 8 Aktionen, 5 min Abklingzeit |
| Warnungen | Schwelle pro Gerät, Dialog + hochpriorisierte Benachrichtigung, 3 % Hysterese |
| Zeitplan | Tägliches Starten/Stoppen der Überwachung, nach Neustart wiederhergestellt |
| Updates | Stille Prüfung beim Start + manuell, Download und Installation in der App |
| Identität | Stabile Geräte-ID (`BL-XXXXXXXXXX`), eigene und fremde Namen anpassbar |

## Schnellstart

1. `BatteryLink-v2.2.0.apk` von [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) laden oder in der App unter **Einstellungen → Update** aktualisieren.
2. Auf mindestens zwei Android-Geräten installieren und Bluetooth-/Benachrichtigungsrechte erteilen.
3. Erscheint ein Peer, Detailansicht öffnen → **Pairing anfragen**. **Das Zielgerät zeigt einen Dialog und muss zustimmen.**
4. Für Automatisierung im Tab **Regeln** eine Regel anlegen.

> Voraussetzung: Android 8.0 (API 26)+ mit BLE-Peripheral-Unterstützung.

## Screens

| Start | Startseite | Regeln | Einstellungen |
|---|---|---|---|
| ![](../../docs/screenshot-splash.jpg) | ![](../../docs/screenshot-home.jpg) | ![](../../docs/screenshot-rule.jpg) | ![](../../docs/screenshot-settings.jpg) |

## Protokoll

```
BLE Advertising (10 Byte, ohne Verbindung)
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

GATT-Dienst 0xFB00
  FB01 META    read/notify  JSON-Metadaten + peers[]
  FB02 STATUS  read/notify  Akku / Laden / Energiesparen
  FB03 CONTROL write        JSON-Befehl
  FB04 EVENT   notify       Befehlsquittung

LAN (UDP 9876, Hotspot oder gleiches Subnetz)
  announce / query / cmd / reply, JSON, magic=BLNK
```

Details: [PROTOCOL.md](PROTOCOL.md).

## Warum Wearables nicht auslesbar sind

Bänder wie die Mi Band lassen ihren Akkustand **nicht** direkt auslesen. Drei voneinander unabhängige Gründe, keiner davon eine Implementierungslücke:

1. **Keine Drittanbieter-Laufzeit** — ein Band kann keine APK installieren und `desktop_agent.py` nicht ausführen; der Pfad „Peer meldet selbst" existiert nicht.
2. **Proprietäres Protokoll + Hersteller-Auth** — die GATT-Dienste nutzen Nicht-Standard-UUIDs und verlangen einen Sitzungsschlüssel der Hersteller-App (Mi Fitness / Zepp). Für Dritte nicht reproduzierbar.
3. **Kein Standard Battery Service** — die meisten Bänder advertisen weder `0x180F` noch ein Akkufeld. Weder Advertising- noch GATT-Lesen funktioniert.

**Was geht**: Hängt das Band an einem Telefon/Tablet, das BatteryLink als Relay betreibt, erscheint es als „über <Elterngerät>". Kann das Elterngerät den Stand über eine Hersteller-API holen, wird er weitergegeben und als **„Relay-Meldung"** gekennzeichnet — ausdrücklich kein Direktauslesen.

## Grenzen (Plattformfakten)

| Gerät | Ergebnis |
|---|---|
| Android 8+ Telefon/Tablet | ✅ Direkt installierbar, gegenseitig sichtbar |
| Notebook/Desktop | ⚠️ Keine APK; `companion/desktop_agent.py` über LAN |
| Mi Band & Co. | ❌ Siehe oben, kein Direktauslesen |
| HarmonyOS NEXT | ❌ Keine Android-APKs; nur LAN-Reporter |
| WLAN/Bluetooth-Schalter | ⚠️ Ab Android 10 kein direktes WLAN-Toggeln, ab 13 kein Bluetooth-Toggeln; es öffnet sich das Systempanel |
| UI im Hintergrund starten | ⚠️ Vom OS eingeschränkt; Rückfall auf hochpriorisierte Benachrichtigung |

## Build

```bash
# JDK 17+, Gradle Wrapper enthalten
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- compileSdk / targetSdk 34, minSdk 26, AGP 8.2.2, Kotlin 1.9.22
- Signatur: `keystore/batterylink.jks` (nicht im Repo). Fehlt sie, wird mit dem Debug-Key signiert.

Schritt für Schritt: [TUTORIAL.md](TUTORIAL.md).

## Update-Ablauf

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → tag_name semantisch mit versionName vergleichen
  → erste .apk aus assets wählen
  → in das private App-Verzeichnis laden
  → FileProvider-Freigabe → System-Installer
```

Neue Version: Release mit Tag `v2.3.0` anlegen und `BatteryLink-v2.3.0.apk` anhängen.

## Autor

**Made by Banana** — Songyuanhong, Huai'an, Jiangsu, China

- GitHub: <https://github.com/Songyuanhong-nnn>
- Projektseite: <https://songyuanhong-nnn.github.io/HuiYE/>

## Lizenz

MIT, siehe [LICENSE](../../LICENSE).
