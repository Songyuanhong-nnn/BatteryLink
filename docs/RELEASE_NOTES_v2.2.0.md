# BatteryLink v2.2.0

远程控制修复 · 配对授权 · 电量来源标注 · 多语言文档
Remote-control fix · Pairing consent · Battery source labels · Multilingual docs
**Made by Banana**

| 文件 / Asset | 大小 | 说明 |
|---|---|---|
| `BatteryLink-v2.2.0.apk` | ≈ 1.6 MB | 已用固定密钥签名，可覆盖升级 / signed, in-place upgrade |
| 源码 / Source | — | `Source code (zip)` |

---

## 中文（简体）

**修复**

- **远程控制点了没反应**：根因有三处，均已修复 —
  (1) 指令在 GATT 服务发现完成前就写入，特征值句柄未就绪被静默丢弃，现改为服务就绪后再补发；
  (2) 信任档案用 `lan:<nodeId>` 存储、而指令用裸 `nodeId` 校验，永远不会命中，现统一做 id 归一化并按 `nodeHash` 兜底；
  (3) 未协商 MTU 时写入超过 20 字节会被系统截断，现按协商结果校验长度。
- **配对变成单方面行为**：原实现本机点一下就把自己标成"已配对"，对端并不知情。现改为请求-确认流程。

**新增**

- **被匹配设备必须确认**：收到配对请求会弹窗，显示请求方名称与权限范围（刷新、面板、手电、震动、音量、关闭应用），需本人点「同意」才建立信任；拒绝会回传原因，80 秒未响应自动失效。
- **电量来源标注**：每台设备新增「电量来源」字段——BLE 广播帧 / 标准电池服务 0x180F / 中继上报 / 本机系统 / 未获取，并支持直读通用 BLE 外设的 `0x180F` Battery Service。
- **手环电量说明与展开展示**：详情页对未知电量给出三条具体原因；中继手环会标注"经 XX 接入"且不可远程控制。
- **多语言文档**：简中 / English / 日本語 / 한국어 / Deutsch / Français / Español / Português / Русский / العربية 共 10 种。

**安装**：下载 `BatteryLink-v2.2.0.apk` → 允许安装未知应用 → 安装（覆盖升级要求签名一致）。
**要求**：Android 8.0+，支持 BLE；两台及以上设备才能互看。

---

## English

**Fixes**

- **Remote control did nothing.** Three root causes, all fixed:
  (1) commands were written before GATT service discovery finished, so characteristic handles were not ready and writes were dropped silently — now queued and flushed on `onReady`;
  (2) trust records were stored under `lan:<nodeId>` but commands were checked against the bare `nodeId`, so they never matched — ids are now normalized with a `nodeHash` fallback;
  (3) without MTU negotiation, writes over 20 bytes are truncated by the stack — payload length is now validated against the negotiated MTU.
- **Pairing used to be one-sided**: tapping "Pair" marked the device as paired locally while the peer knew nothing. Replaced with a request/consent handshake.

**New**

- **The target device must consent.** A pairing request opens a dialog on the peer showing the requester's name and the exact permissions (refresh, system panels, torch, vibrate, volume, remote quit). Trust is only established after the owner taps Accept; a rejection is reported back, and requests expire after 80 s.
- **Battery source labels** for every device: BLE advertisement / standard Battery Service `0x180F` / relay report / local system / not available. Generic BLE peripherals exposing `0x180F` can now be read directly.
- **Wearable battery explained in-app**: the detail sheet lists three concrete reasons when a reading is unavailable; relayed bands are marked "via <parent>" and are never controllable.
- **Documentation in 10 languages** (zh / en / ja / ko / de / fr / es / pt / ru / ar).

**Install**: download `BatteryLink-v2.2.0.apk`, allow unknown sources, install (in-place upgrade requires matching signature).
**Requires**: Android 8.0+, BLE support.

---

## 日本語

**修正**

- **遠隔操作が効かない問題**：原因は 3 つ、すべて修正しました。
  (1) GATT サービス検出完了前にコマンドを書き込み、ハンドル未準備で黙って破棄されていた → サービス準備後に送信するよう変更。
  (2) 信頼情報は `lan:<nodeId>` で保存される一方、コマンドは素の `nodeId` で照合され一致しなかった → ID 正規化と `nodeHash` フォールバックを実装。
  (3) MTU 未交渉時は 20 バイト超の書き込みが切り捨てられる → 交渉済み MTU で長さを検証。
- **片方向だったペアリング**：押した側だけが「ペア済み」になり相手は関知しなかった → 要求／同意方式へ変更。

**新機能**

- **相手端末の同意が必須**：要求時に相手へダイアログを表示し、要求者名と権限範囲（更新・パネル・ライト・振動・音量・アプリ終了）を明示。本人が「同意」して初めて信頼を確立し、拒否は理由を返却、80 秒で失効。
- **電池ソース表示**：BLE アドバタイズ／標準バッテリーサービス `0x180F`／中継レポート／自機システム／未取得。`0x180F` を持つ汎用 BLE 周辺機器は直接読み取り可能に。
- **ウェアラブルの扱いを明示**：残量不明時は具体的原因を 3 点表示。中継されたバンドは「〜経由」と表示し、遠隔操作は不可。
- **10 言語のドキュメント**。

**インストール**：`BatteryLink-v2.2.0.apk` をダウンロード → 不明なアプリを許可 → インストール。
**要件**：Android 8.0 以上、BLE 対応。

---

## 한국어

**수정**

- **원격 제어가 동작하지 않던 문제** — 원인 3가지 모두 수정:
  (1) GATT 서비스 탐색이 끝나기 전에 명령을 기록해 핸들이 준비되지 않아 조용히 폐기됨 → 서비스 준비 후 전송;
  (2) 신뢰 정보는 `lan:<nodeId>`로 저장되는데 명령은 순수 `nodeId`로 검증해 절대 일치하지 않음 → ID 정규화 + `nodeHash` 보조 판정;
  (3) MTU 협상 전 20바이트 초과 쓰기는 잘림 → 협상된 MTU 기준으로 길이 검증.
- **단방향이던 페어링** — 누른 쪽만 "페어링됨"으로 표시되고 상대는 알지 못함 → 요청/동의 방식으로 변경.

**신규**

- **대상 기기의 동의 필수**: 요청 시 상대에 대화상자가 뜨고 요청자 이름과 권한 범위(새로고침·패널·손전등·진동·볼륨·앱 종료)를 표시. 소유자가 "동의"해야 신뢰가 성립하며, 거부 시 사유 반환, 80초 후 만료.
- **배터리 출처 표시**: BLE 광고 / 표준 배터리 서비스 `0x180F` / 중계 보고 / 내 기기 시스템 / 미획득. `0x180F`를 제공하는 일반 BLE 주변기기는 직접 읽기 지원.
- **웨어러블 처리 명시**: 배터리 미확인 시 구체적 원인 3가지 표시, 중계된 밴드는 "~ 경유"로 표시되고 원격 제어 불가.
- **문서 10개 언어 지원**.

**설치**: `BatteryLink-v2.2.0.apk` 다운로드 → 알 수 없는 앱 허용 → 설치.
**요구 사항**: Android 8.0 이상, BLE 지원.

---

## Deutsch

**Behoben**

- **Fernsteuerung ohne Wirkung** — drei Ursachen, alle behoben:
  (1) Befehle wurden vor Abschluss der GATT-Diensterkennung geschrieben; Handles waren nicht bereit und Schreibvorgänge wurden still verworfen → jetzt Warteschlange + Senden bei `onReady`;
  (2) Vertrauensdatensätze lagen unter `lan:<nodeId>`, Befehle wurden gegen die reine `nodeId` geprüft → nie Treffer; jetzt ID-Normalisierung mit `nodeHash`-Fallback;
  (3) ohne MTU-Aushandlung werden Schreibvorgänge über 20 Byte abgeschnitten → Längenprüfung gegen ausgehandelte MTU.
- **Einseitiges Pairing** — nur das auslösende Gerät hielt sich für gepaart. Jetzt Anfrage/Bestätigung.

**Neu**

- **Zielgerät muss zustimmen**: Dialog mit Name und Berechtigungsumfang (Aktualisieren, Panels, Taschenlampe, Vibration, Lautstärke, App beenden). Vertrauen entsteht erst nach „Zustimmen"; Ablehnung wird gemeldet, Anfragen verfallen nach 80 s.
- **Batteriequellen-Anzeige**: BLE-Advertising / Standard Battery Service `0x180F` / Relay-Meldung / eigenes System / nicht verfügbar. Generische BLE-Peripherie mit `0x180F` wird direkt gelesen.
- **Wearables erklärt**: Bei fehlendem Wert nennt die Detailansicht drei konkrete Gründe; weitergereichte Bänder sind „über <Elterngerät>" und nicht steuerbar.
- **Dokumentation in 10 Sprachen**.

**Installation**: `BatteryLink-v2.2.0.apk` laden, unbekannte Quellen erlauben, installieren.
**Voraussetzung**: Android 8.0+, BLE.

---

## Français

**Corrections**

- **Commande à distance sans effet** — trois causes, toutes corrigées :
  (1) les commandes étaient écrites avant la fin de la découverte GATT, les handles n'étaient pas prêts et les écritures étaient ignorées silencieusement → file d'attente puis envoi sur `onReady` ;
  (2) les enregistrements de confiance étaient stockés sous `lan:<nodeId>` alors que les commandes étaient vérifiées avec le `nodeId` brut → aucun match ; normalisation des identifiants + repli sur `nodeHash` ;
  (3) sans négociation MTU, les écritures > 20 octets sont tronquées → validation de la longueur selon le MTU négocié.
- **Appairage unilatéral** — seul le demandeur se croyait appairé. Remplacé par requête/consentement.

**Nouveautés**

- **L'appareil cible doit accepter** : une boîte de dialogue affiche le nom du demandeur et l'étendue des droits (rafraîchir, panneaux, lampe, vibration, volume, fermeture de l'app). La confiance n'est créée qu'après « Accepter » ; un refus est renvoyé, la demande expire en 80 s.
- **Source de batterie affichée** : advertising BLE / Battery Service standard `0x180F` / rapport de relais / système local / indisponible. Les périphériques BLE exposant `0x180F` sont lus directement.
- **Wearables expliqués dans l'app** : trois raisons concrètes en cas d'absence de valeur ; les bracelets relayés sont marqués « via <parent> » et non pilotables.
- **Documentation en 10 langues**.

**Installation** : `BatteryLink-v2.2.0.apk`, autoriser les sources inconnues, installer.
**Requis** : Android 8.0+, BLE.

---

## Español

**Correcciones**

- **El control remoto no hacía nada** — tres causas, todas corregidas:
  (1) las órdenes se escribían antes de terminar el descubrimiento GATT, con handles no listos y escrituras descartadas en silencio → cola y envío en `onReady`;
  (2) la confianza se guardaba como `lan:<nodeId>` mientras las órdenes se validaban con el `nodeId` puro → nunca coincidía; ahora normalización de ID con respaldo `nodeHash`;
  (3) sin negociar MTU, las escrituras > 20 bytes se truncan → validación frente al MTU negociado.
- **Emparejamiento unilateral** — solo el emisor se marcaba como emparejado. Ahora es solicitud/consentimiento.

**Novedades**

- **El dispositivo destino debe aceptar**: diálogo con el nombre del solicitante y el alcance (refrescar, paneles, linterna, vibración, volumen, cerrar la app). La confianza solo se crea al pulsar «Aceptar»; el rechazo se informa y la solicitud caduca a los 80 s.
- **Origen de la batería**: advertising BLE / Battery Service estándar `0x180F` / informe de relé / sistema local / no disponible. Los periféricos BLE con `0x180F` se leen directamente.
- **Wearables explicados**: tres motivos concretos cuando no hay lectura; los relojes retransmitidos se marcan «vía <padre>» y no son controlables.
- **Documentación en 10 idiomas**.

**Instalación**: `BatteryLink-v2.2.0.apk`, permitir orígenes desconocidos, instalar.
**Requisitos**: Android 8.0+, BLE.

---

## Português

**Correções**

- **O controlo remoto não fazia nada** — três causas, todas corrigidas:
  (1) os comandos eram escritos antes de terminar a descoberta GATT, com handles não prontos e escritas descartadas em silêncio → fila e envio em `onReady`;
  (2) a confiança era guardada como `lan:<nodeId>` mas os comandos eram validados com o `nodeId` puro → nunca coincidia; agora normalização de ID com recurso a `nodeHash`;
  (3) sem negociação de MTU, escritas acima de 20 bytes são truncadas → validação face ao MTU negociado.
- **Emparelhamento unilateral** — apenas o emissor se marcava como emparelhado. Passou a pedido/consentimento.

**Novidades**

- **O dispositivo de destino tem de aceitar**: diálogo com o nome do requerente e o âmbito (atualizar, painéis, lanterna, vibração, volume, fechar a app). A confiança só é criada após «Aceitar»; a recusa é comunicada e o pedido expira em 80 s.
- **Origem da bateria**: advertising BLE / Battery Service padrão `0x180F` / relato de relé / sistema local / indisponível. Periféricos BLE com `0x180F` passam a ser lidos diretamente.
- **Wearables explicados**: três motivos concretos quando não há leitura; os relógios retransmitidos aparecem «via <principal>» e não são controláveis.
- **Documentação em 10 idiomas**.

**Instalação**: `BatteryLink-v2.2.0.apk`, permitir origens desconhecidas, instalar.
**Requisitos**: Android 8.0+, BLE.

---

## Русский

**Исправлено**

- **Удалённое управление не работало** — три причины, все устранены:
  (1) команды записывались до завершения обнаружения GATT-сервисов, дескрипторы не были готовы, записи молча отбрасывались → теперь очередь и отправка по `onReady`;
  (2) доверие хранилось под `lan:<nodeId>`, а команды проверялись по «чистому» `nodeId` → совпадений не было; добавлена нормализация ID с резервом по `nodeHash`;
  (3) без согласования MTU записи длиннее 20 байт обрезаются → длина проверяется по согласованному MTU.
- **Одностороннее сопряжение** — только инициатор считал устройство сопряжённым. Теперь запрос/согласие.

**Новое**

- **Целевое устройство должно подтвердить**: диалог показывает имя запрашивающего и объём прав (обновление, панели, фонарик, вибрация, громкость, завершение приложения). Доверие возникает только после «Согласиться»; отказ возвращается, запрос истекает через 80 с.
- **Источник заряда**: BLE-реклама / стандартный Battery Service `0x180F` / отчёт транзита / локальная система / недоступно. Периферия с `0x180F` читается напрямую.
- **Пояснение по браслетам**: при отсутствии значения показываются три конкретные причины; транзитные браслеты помечаются «через <родитель>» и не управляются.
- **Документация на 10 языках**.

**Установка**: `BatteryLink-v2.2.0.apk`, разрешить неизвестные источники, установить.
**Требования**: Android 8.0+, BLE.

---

## العربية

**الإصلاحات**

- **التحكّم عن بُعد لم يكن يعمل** — ثلاثة أسباب، جميعها مُصلحة:
  (1) كانت الأوامر تُكتب قبل انتهاء اكتشاف خدمات GATT فتُهمَل بصمت → أصبحت تُصطف وتُرسل عند `onReady`;
  (2) كانت الثقة تُحفظ باسم `lan:<nodeId>` بينما تُفحص الأوامر بالمعرّف المجرّد → لا تطابق أبدًا؛ أُضيف توحيد المعرّفات مع احتياطي `nodeHash`;
  (3) دون التفاوض على MTU تُقطع الكتابات الأطول من 20 بايت → يُتحقّق الطول وفق MTU المتفاوض عليه.
- **الاقتران كان أحاديًا** — الطرف الطالب فقط يعتبره مقترنًا. أصبح طلبًا وموافقة.

**الجديد**

- **يجب موافقة الجهاز الهدف**: يظهر حوار باسم الطالب ونطاق الصلاحيات (تحديث، لوحات النظام، الكشاف، الاهتزاز، الصوت، إغلاق التطبيق). لا تُنشأ الثقة إلا بعد «موافقة»، ويُبلَّغ الرفض وتنتهي الطلبات بعد 80 ثانية.
- **مصدر البطارية**: إعلان BLE / خدمة البطارية القياسية `0x180F` / تقرير وسيط / نظام الجهاز / غير متاح. الأجهزة الطرفية التي تعلن `0x180F` تُقرأ مباشرة.
- **توضيح حالة الأسورة**: عند غياب القيمة تُعرض ثلاثة أسباب محددة، والأسورة الوسيطة تُوسم «عبر <الجهاز الأصل>» وغير قابلة للتحكّم.
- **التوثيق بـ 10 لغات**.

**التثبيت**: نزّل `BatteryLink-v2.2.0.apk`، اسمح بالمصادر غير المعروفة، ثبّت.
**المتطلبات**: Android 8.0+، دعم BLE.

---

## 已知边界 / Known limitations

- Wi-Fi / Bluetooth cannot be toggled directly on Android 10 / 13+; the system panel is opened instead.
- Wearables (Mi Band, etc.) do not expose battery; only relayed summaries appear, labelled as such.
- HarmonyOS NEXT does not run Android APKs.
- Desktops join through `companion/desktop_agent.py` over LAN.

**Made by Banana** · <https://github.com/Songyuanhong-nnn/BatteryLink> · Site: <https://songyuanhong-nnn.github.io/HuiYE/>
