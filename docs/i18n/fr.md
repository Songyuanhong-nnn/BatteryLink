# BatteryLink

<div align="center">

<img src="../../docs/banner.jpg" alt="BatteryLink" width="100%" />

**Voir la batterie et la topologie de tous vos appareils depuis n'importe quel appareil Android — et les piloter à distance.**
Advertising BLE en priorité, LAN/partage de connexion en secours. Relais, automatisation par règles, mises à jour intégrées.

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**Langues :**
[简体中文](../README.md) · [English](../README.en.md) · [日本語](../README.ja.md) · [한국어](../README.ko.md) ·
[Deutsch](de.md) · **Français** · [Español](es.md) ·
[Português](pt.md) · [Русский](ru.md) · [العربية](ar.md)

[Télécharger l'APK](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [Guide](USAGE.md) · [Compilation](TUTORIAL.md) · [Protocole](PROTOCOL.md)

</div>

---

## Présentation

BatteryLink transforme « vérifier la batterie » en carte topologique vivante :

- **Votre appareil** reste épinglé en haut, mis en évidence par un dégradé
- **Appareils directs** (BLE/LAN) : batterie, charge, modèle, OS, RSSI, état Wi-Fi/Bluetooth
- **Appareils relayés** (une montre appairée à la tablette) apparaissent « via Tablette » avec les infos de base — jamais déguisés en connexion directe
- Les appareils appairés sont **pilotables à distance** : rafraîchir, panneaux Wi-Fi/Bluetooth, lampe, vibration, volume, quitter l'app
- Les **blocs de règles** transforment « condition → action » en automatisation
- Les **mises à jour intégrées** interrogent GitHub Releases, téléchargent l'APK et lancent l'installeur

## Fonctions

| Domaine | Détail |
|---|---|
| Découverte & appairage | Scan BLE + heartbeat UDP LAN ; **confirmation mutuelle** — l'appareil cible doit accepter |
| Sources de batterie | Payload d'advertising, notification GATT, Battery Service 0x180F, heartbeat LAN |
| Énergie | Scan 10 s / pause 20 s, advertising LOW_POWER, heartbeat 5–600 s, envoi immédiat au changement |
| Topologie | Soi-même / direct / relayé, vues liste et grille, barre de topologie |
| Contrôle distant | Panneau Wi-Fi, panneau Bluetooth, lampe, vibration, volume, réveil, notification, arrêt de l'app |
| Règles | Batterie basse / en ligne / hors ligne / début de charge / heure quotidienne → 8 actions, délai 5 min |
| Alertes | Seuil par appareil, boîte de dialogue + notification prioritaire, hystérésis 3 % |
| Planification | Démarrage/arrêt quotidien de la surveillance, restauré après redémarrage |
| Mises à jour | Vérification silencieuse au lancement + manuelle, téléchargement et installation dans l'app |
| Identité | ID stable (`BL-XXXXXXXXXX`), noms personnalisables |

## Démarrage rapide

1. Téléchargez `BatteryLink-v2.2.0.apk` depuis [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest), ou mettez à jour via **Réglages → Mise à jour**.
2. Installez sur au moins deux appareils Android, accordez Bluetooth et notifications.
3. Quand un pair apparaît, ouvrez sa fiche → **Demander l'appairage**. **L'appareil cible affiche une boîte de dialogue et doit accepter.**
4. Pour l'automatisation, créez une règle dans l'onglet **Règles**.

> Requis : Android 8.0 (API 26)+ avec support BLE périphérique.

## Écrans

| Lancement | Accueil | Règles | Réglages |
|---|---|---|---|
| ![](../../docs/screenshot-splash.jpg) | ![](../../docs/screenshot-home.jpg) | ![](../../docs/screenshot-rule.jpg) | ![](../../docs/screenshot-settings.jpg) |

## Protocole

```
Advertising BLE (10 octets, sans connexion)
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

Service GATT 0xFB00
  FB01 META    read/notify  métadonnées JSON + peers[]
  FB02 STATUS  read/notify  batterie / charge / économie
  FB03 CONTROL write        commande JSON
  FB04 EVENT   notify       accusé de réception

LAN (UDP 9876, partage de connexion ou même sous-réseau)
  announce / query / cmd / reply, JSON, magic=BLNK
```

Détails : [PROTOCOL.md](PROTOCOL.md).

## Pourquoi les wearables sont illisibles

Les bracelets type Mi Band **ne peuvent pas** être lus directement. Trois raisons indépendantes, aucune n'étant un oubli d'implémentation :

1. **Aucun environnement tiers** — un bracelet ne peut ni installer d'APK ni exécuter `desktop_agent.py` ; le chemin « le pair se signale lui-même » n'existe pas.
2. **Protocole privé + authentification constructeur** — les services GATT utilisent des UUID non standard et exigent une clé de session fournie par l'app du constructeur (Mi Fitness / Zepp). Irreproductible par un tiers.
3. **Pas de Battery Service standard** — la plupart des bracelets n'annoncent pas `0x180F` et n'incluent pas de champ batterie dans l'advertising. Ni lecture d'advertising ni lecture GATT ne fonctionnent.

**Ce qui marche** : si le bracelet est connecté à un téléphone/tablette faisant tourner BatteryLink en relais, il apparaît « via <parent> ». Si le parent obtient le niveau via une API constructeur, la valeur est transmise et étiquetée **« rapport de relais »** — explicitement pas une lecture directe.

## Limites (faits de plateforme)

| Appareil | Verdict |
|---|---|
| Android 8+ téléphone/tablette | ✅ Installation directe, visibilité mutuelle |
| PC portable/bureau | ⚠️ Pas d'APK ; `companion/desktop_agent.py` via LAN |
| Mi Band et similaires | ❌ Voir ci-dessus, lecture directe impossible |
| HarmonyOS NEXT | ❌ Pas d'APK Android ; rapport LAN uniquement |
| Bascule Wi-Fi/Bluetooth | ⚠️ Depuis Android 10 pour le Wi-Fi, 13 pour le Bluetooth, l'app ouvre le panneau système |
| UI en arrière-plan | ⚠️ Restreint par l'OS ; repli sur notification prioritaire |

## Compilation

```bash
# JDK 17+, wrapper Gradle inclus
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- compileSdk / targetSdk 34, minSdk 26, AGP 8.2.2, Kotlin 1.9.22
- Signature : `keystore/batterylink.jks` (hors dépôt). Repli sur la clé debug si absente.

Guide détaillé : [TUTORIAL.md](TUTORIAL.md).

## Flux de mise à jour

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → comparaison sémantique de tag_name avec versionName
  → premier .apk des assets
  → téléchargement dans le dossier privé de l'app
  → autorisation FileProvider → installeur système
```

Pour publier : créez une Release taguée `v2.3.0` et joignez `BatteryLink-v2.3.0.apk`.

## Auteur

**Made by Banana** — Songyuanhong, Huai'an, Jiangsu, Chine

- GitHub : <https://github.com/Songyuanhong-nnn>
- Site du projet : <https://songyuanhong-nnn.github.io/HuiYE/>

## Licence

MIT, voir [LICENSE](../../LICENSE).
