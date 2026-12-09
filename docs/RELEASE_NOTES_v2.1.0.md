# BatteryLink v2.1.0

跨设备电量、拓扑与远程控制 · Cross-device battery, topology & remote control
**Made by Banana**

| 文件 / Asset | 大小 | 说明 |
|---|---|---|
| `BatteryLink-v2.1.0.apk` | ≈ 1.6 MB | 已用固定密钥签名，支持覆盖升级 / signed, supports in-place upgrade |
| 源码 / Source | — | `Source code (zip)` 由 GitHub 自动生成 |

---

## 中文（简体）

**本版重点**

- 新增：应用内在线更新 —— 启动后每 24 小时静默检查 GitHub Release，也可在「设置 → 在线更新」手动检查；发现新版本可直接**下载 APK 并调起系统安装器**。
- 新增：间接（中继）设备展示 —— 平板通过蓝牙连的手表会以"经 XX 接入"出现在列表，只同步基础电量与型号。
- 修复：设备归并逻辑重写，改用稳定 `nodeHash` 识别 BLE 与局域网上的同一台设备，同型号的两台手机不再被误合并。
- 优化：本机卡片渐变高亮并置顶；列表 / 网格双视图；启动动画与全新矢量图标。
- 优化：心跳间隔改为数值输入（5–600 秒），新增每天定时开启 / 关闭。
- 优化：电量阈值按设备独立设置，越限弹窗 + 通知，带 3% 迟滞。

**安装**：下载 `BatteryLink-v2.1.0.apk` → 允许「安装未知应用」→ 安装。
**要求**：Android 8.0+，支持 BLE；两台及以上设备才能互看。

---

## English

**Highlights**

- **In-app updates**: silent GitHub Release check every 24 h (plus manual check). Download the APK and launch the system installer without leaving the app.
- **Relay devices**: a watch paired to your tablet now appears as "via Tablet", with basic battery/model only.
- **Fixed device matching**: stable `nodeHash` (CRC32 of node ID) now links a phone seen over both BLE and LAN — two identical models are no longer merged by mistake.
- **UI overhaul**: highlighted self card pinned on top, list/grid views, new splash animation and a redesigned adaptive icon.
- **Configurable heartbeat** (5–600 s, numeric input) and **daily start/stop schedule**.
- **Per-device battery thresholds** with popup + notification and 3 % hysteresis.

**Install**: download `BatteryLink-v2.1.0.apk`, allow "install unknown apps", install.
**Requires**: Android 8.0+, BLE peripheral support.

---

## 日本語

**主な変更**

- **アプリ内アップデート対応**：24 時間ごとに GitHub Release を自動確認（手動確認も可）。APK をダウンロードし、そのままシステムインストーラーを起動できます。
- **中継デバイスの表示**：タブレット経由で接続されたウォッチを「タブレット経由」として表示（基本情報のみ）。
- **デバイス照合の修正**：BLE と LAN の同一端末を `nodeHash` で判定。同型番の 2 台が誤って統合される問題を解消。
- **UI 刷新**：自機カードを最上部でハイライト、リスト／グリッド切替、起動アニメーションと新しいアイコン。
- **設定可能なハートビート**（5〜600 秒、数値入力）と**毎日の自動開始／停止**。
- **端末ごとのバッテリーしきい値**（ポップアップ＋通知、3 % のヒステリシス）。

**インストール**：`BatteryLink-v2.1.0.apk` をダウンロード →「提供元不明のアプリ」を許可 → インストール。
**要件**：Android 8.0 以上、BLE 対応。

---

## 한국어

**주요 변경**

- **앱 내 업데이트**: 24시간마다 GitHub Release 자동 확인(수동 확인 가능). APK 다운로드 후 시스템 설치 프로그램을 바로 실행합니다.
- **중계 기기 표시**: 태블릿을 통해 연결된 워치를 "태블릿 경유"로 표시(기본 정보만).
- **기기 매칭 수정**: BLE/LAN 동일 기기를 `nodeHash`로 식별. 동일 모델 2대가 잘못 합쳐지던 문제 해결.
- **UI 개편**: 내 기기 카드 상단 강조, 목록/그리드 보기, 시작 애니메이션과 새 아이콘.
- **하트비트 직접 입력**(5~600초), **매일 자동 시작/종료**.
- **기기별 배터리 임계값**(팝업+알림, 3% 히스테리시스).

**설치**: `BatteryLink-v2.1.0.apk` 다운로드 → "알 수 없는 앱 설치" 허용 → 설치.
**요구 사항**: Android 8.0 이상, BLE 지원.

---

## Deutsch

**Neuerungen**

- **In-App-Update**: alle 24 Stunden automatische Prüfung der GitHub-Releases (auch manuell). APK herunterladen und den System-Installer direkt starten.
- **Relay-Geräte**: eine über das Tablet verbundene Uhr erscheint als „über Tablet" – mit Basisdaten.
- **Geräteabgleich korrigiert**: stabile `nodeHash` verbindet dasselbe Gerät über BLE und LAN; zwei identische Modelle werden nicht mehr zusammengeführt.
- **Neue Oberfläche**: hervorgehobene Eigen-Geräte-Karte, Listen-/Rasteransicht, Startanimation und neues Icon.
- **Konfigurierbarer Heartbeat** (5–600 s, Zahleneingabe) und **tägliches Start/Stopp**.
- **Batterieschwellen pro Gerät** (Dialog + Benachrichtigung, 3 % Hysterese).

**Installation**: `BatteryLink-v2.1.0.apk` herunterladen → „Unbekannte Apps installieren" erlauben → installieren.
**Voraussetzung**: Android 8.0+, BLE-Unterstützung.

---

## Français

**Nouveautés**

- **Mise à jour intégrée** : vérification silencieuse des Releases GitHub toutes les 24 h (ou manuelle). Téléchargement de l'APK et lancement direct de l'installeur système.
- **Appareils relais** : une montre connectée via la tablette apparaît comme « via Tablette », avec les informations de base.
- **Appairage corrigé** : un `nodeHash` stable identifie le même appareil en BLE et en LAN ; deux modèles identiques ne sont plus fusionnés par erreur.
- **Interface repensée** : carte « cet appareil » mise en avant, vues liste/grille, animation de démarrage et nouvelle icône.
- **Battement configurable** (5–600 s, saisie numérique) et **démarrage/arrêt quotidien programmé**.
- **Seuils de batterie par appareil** (popup + notification, hystérésis de 3 %).

**Installation** : télécharger `BatteryLink-v2.1.0.apk`, autoriser « installer des applis inconnues », installer.
**Prérequis** : Android 8.0+, BLE.

---

## Español

**Novedades**

- **Actualización integrada**: comprobación silenciosa de GitHub Releases cada 24 h (también manual). Descarga el APK y abre el instalador del sistema.
- **Dispositivos retransmitidos**: un reloj conectado a la tablet aparece como «vía Tablet», solo con datos básicos.
- **Emparejamiento corregido**: un `nodeHash` estable identifica el mismo equipo por BLE y LAN; dos modelos iguales ya no se fusionan por error.
- **Interfaz renovada**: tarjeta del dispositivo propio destacada, vistas lista/cuadrícula, animación de inicio e icono nuevo.
- **Latido configurable** (5–600 s, entrada numérica) e **inicio/parada diarios programados**.
- **Umbral de batería por dispositivo** (ventana + notificación, histéresis del 3 %).

**Instalación**: descarga `BatteryLink-v2.1.0.apk`, permite «instalar apps desconocidas» e instala.
**Requisitos**: Android 8.0+, soporte BLE.

---

## Русский

**Что нового**

- **Обновление внутри приложения**: тихая проверка GitHub Releases каждые 24 часа (и вручную). Загрузка APK и запуск системного установщика.
- **Транзитные устройства**: часы, подключённые через планшет, отображаются как «через Планшет» — только базовые данные.
- **Исправлено сопоставление**: стабильный `nodeHash` связывает одно устройство по BLE и LAN; две одинаковые модели больше не сливаются.
- **Новый интерфейс**: выделенная карточка своего устройства, список/сетка, анимация запуска и новая иконка.
- **Настраиваемый heartbeat** (5–600 с, ввод числом) и **ежедневный запуск/остановка**.
- **Порог заряда для каждого устройства** (всплывающее окно + уведомление, гистерезис 3 %).

**Установка**: скачайте `BatteryLink-v2.1.0.apk`, разрешите установку из неизвестных источников, установите.
**Требования**: Android 8.0+, поддержка BLE.

---

## Português

**Novidades**

- **Atualização no app**: verificação silenciosa das Releases do GitHub a cada 24 h (ou manual). Baixa o APK e abre o instalador do sistema.
- **Dispositivos retransmitidos**: um relógio ligado ao tablet aparece como «via Tablet», apenas com dados básicos.
- **Correspondência corrigida**: um `nodeHash` estável identifica o mesmo aparelho via BLE e LAN; dois modelos iguais não são mais unidos por engano.
- **Interface renovada**: cartão do próprio aparelho destacado, visões lista/grade, animação de início e novo ícone.
- **Heartbeat configurável** (5–600 s, entrada numérica) e **início/parada diários agendados**.
- **Limite de bateria por dispositivo** (popup + notificação, histerese de 3 %).

**Instalação**: baixe `BatteryLink-v2.1.0.apk`, permita «instalar apps desconhecidos» e instale.
**Requisitos**: Android 8.0+, suporte a BLE.

---

## العربية

**أبرز التحديثات**

- **تحديث داخل التطبيق**: فحص صامت لإصدارات GitHub كل 24 ساعة (أو يدويًا)، وتنزيل ملف APK ثم تشغيل مثبّت النظام مباشرة.
- **الأجهزة الوسيطة**: الساعة المتصلة عبر الجهاز اللوحي تظهر بعبارة «عبر الجهاز اللوحي» مع البيانات الأساسية فقط.
- **إصلاح مطابقة الأجهزة**: استخدام `nodeHash` ثابت لتوحيد الجهاز نفسه عبر البلوتوث والشبكة المحلية، ومنع دمج جهازين متطابقين بالخطأ.
- **واجهة محدّثة**: تمييز بطاقة جهازك في الأعلى، عرض قائمة/شبكة، حركة بدء وأيقونة جديدة.
- **فاصل نبض قابل للضبط** (5–600 ثانية) و**تشغيل/إيقاف يومي مجدول**.
- **حدّ بطارية لكل جهاز** (نافذة منبثقة + إشعار، مع تأخير 3٪ لمنع التكرار).

**التثبيت**: نزّل `BatteryLink-v2.1.0.apk`، اسمح بتثبيت التطبيقات غير المعروفة، ثم ثبّت.
**المتطلبات**: Android 8.0 أو أحدث، دعم BLE.

---

## 已知边界 / Known limitations

- Wi-Fi / Bluetooth cannot be toggled directly by third-party apps on Android 10 / 13+; BatteryLink opens the system panel instead.
- Xiaomi bands and other wearables cannot run third-party apps and are not supported.
- HarmonyOS NEXT does not run Android APKs.
- Desktops/laptops join through `companion/desktop_agent.py` over LAN.

**Made by Banana** · <https://github.com/Songyuanhong-nnn/BatteryLink>
