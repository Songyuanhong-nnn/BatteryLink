# BatteryLink v2.3.0

远程控制与电量读取链路重构
Remote-control and battery-read pipeline rebuilt
**Made by Banana**

| 文件 / Asset | 大小 | 说明 |
|---|---|---|
| `BatteryLink-v2.3.0.apk` | ≈ 1.6 MB | 固定密钥签名，可覆盖升级 / signed, in-place upgrade |

---

## 中文（简体）

**远程控制为什么之前完全不可用**

三个叠加的协议层缺陷，任何一个都会让指令失效：

1. **GATT 操作并发**：Android 同一时刻只允许一个未完成的 GATT 读写。原实现服务发现后连续发起 6 个 read 与 3 个 writeDescriptor，实际只有第一个被执行，其余被系统静默丢弃。现在所有读写与订阅进入**单队列串行执行**，并带 1.5 秒看门狗，避免设备不回回调时队列卡死。
2. **写入长度超限**：MTU 协商完成前单次写入上限 20 字节，`{"cmd":"pair_request","name":"..."}` 这类指令会被截断成非法 JSON。现在按协商后的 MTU **分片写入**，首字节标记续片/末片，对端按地址重组。
3. **信任身份错配**：BLE 链路上对端标识是 MAC，LAN 链路上是 nodeId，而信任档案按 nodeId 保存。跨通道配对后必然判定失败。现在指令统一携带 `from`（nodeId）与 `h`（nodeHash），对端优先按 nodeId 校验、MAC 兜底。

**电量读取改为连接态直读**

- 连接建立后串行读取：自定义 STATUS、标准 Battery Service `0x2A19`（读 + 通知）、Device Information `0x180A`（型号 2A24 / 固件 2A26 / 硬件 2A27 / 厂商 2A29 / 序列号 2A25）。
- 每 5 分钟对已连接设备主动重读一次 `0x2A19`，广播停发时也能刷新。
- 广播帧仍作为零连接快速路径，但电量来源会标注实际通道（广播 / 0x180F / 中继 / 本机）。

**配对**

- 请求方只发请求，不自封已配对；对端必须点「同意」。
- 90 秒未确认自动回滚等待状态。

**升级方式**：应用内「设置 → 在线更新」检查更新，或从 Releases 下载 `BatteryLink-v2.3.0.apk`。

---

## English

**Why remote control never worked**

Three stacked protocol defects, each sufficient to break it:

1. **Concurrent GATT operations.** Android allows only one outstanding GATT read/write at a time. The previous code issued six reads and three descriptor writes back-to-back after discovery; only the first executed and the rest were dropped silently. All reads, writes and subscriptions now run through a **single serialized queue** with a 1.5 s watchdog so a non-responsive peripheral cannot wedge it.
2. **Over-length writes.** Before MTU negotiation the write payload is capped at 20 bytes, so commands like `{"cmd":"pair_request","name":"..."}` were truncated into invalid JSON. Commands are now **chunked against the negotiated MTU**, with a leading byte marking continuation/final frame; the peer reassembles per address.
3. **Identity mismatch.** On BLE the peer is identified by MAC, on LAN by nodeId, while trust records are keyed by nodeId — so a cross-transport pairing could never match. Commands now carry `from` (nodeId) and `h` (nodeHash); the receiver validates by nodeId first, falling back to MAC.

**Battery now read over the live connection**

- After connect, serially read: custom STATUS, standard Battery Service `0x2A19` (read + notify), and Device Information `0x180A` (model 2A24 / firmware 2A26 / hardware 2A27 / manufacturer 2A29 / serial 2A25).
- Every 5 minutes the connected device's `0x2A19` is re-read, so values refresh even when advertising stops.
- Advertisements remain the zero-connection fast path, and each reading is labelled with its actual source (advertisement / 0x180F / relay / local).

**Pairing**

- The requester only sends a request and no longer marks itself paired; the peer must tap Accept.
- Unconfirmed requests roll back after 90 s.

**Upgrade**: in-app Settings → Update, or download `BatteryLink-v2.3.0.apk` from Releases.

---

## 日本語

**遠隔操作が機能しなかった理由**

3 つのプロトコル層の欠陥が重なっており、どれか一つでも指令は無効になります。

1. **GATT 操作の同時実行**：Android は未完了の GATT 読み書きを同時に 1 つしか許しません。従来はサービス検出後に read 6 件と descriptor write 3 件を連続発行し、最初の 1 件以外は黙って破棄されていました。現在は**単一キューで直列化**し、1.5 秒のウォッチドッグを付けています。
2. **書き込み長の超過**：MTU 交渉前は 1 回 20 バイトまでで、長い JSON は切り捨てられていました。現在は**交渉後の MTU で分割送信**し、先頭バイトで継続／最終を表し、相手側で再結合します。
3. **身元の不一致**：BLE は MAC、LAN は nodeId で相手を識別する一方、信頼情報は nodeId 基準でした。指令に `from`（nodeId）と `h`（nodeHash）を付与し、nodeId 優先・MAC フォールバックで照合します。

**バッテリーは接続経由で取得**

- 接続後に STATUS、標準 Battery Service `0x2A19`（読み取り＋通知）、Device Information `0x180A`（型番・FW・HW・メーカー・シリアル）を順に読み取ります。
- 接続中の端末は 5 分ごとに `0x2A19` を再読み取り。アドバタイズが止まっても更新されます。
- アドバタイズは接続不要の高速経路として維持し、取得元（アドバタイズ／0x180F／中継／自機）を明示します。

**ペアリング**

- 要求側は要求のみ送信し、勝手にペア済みにしません。相手の「同意」が必要です。
- 90 秒未確認で待機状態を解除します。

---

## 한국어

**원격 제어가 동작하지 않던 이유**

프로토콜 계층 결함 3가지가 겹쳐 있었고, 어느 하나만으로도 명령이 무효가 됩니다.

1. **GATT 동시 작업**: Android는 미완료 GATT 읽기/쓰기를 동시에 하나만 허용합니다. 기존 코드는 검색 후 read 6건과 descriptor write 3건을 연속 발행해 첫 건만 실행되고 나머지는 조용히 폐기되었습니다. 이제 **단일 큐로 직렬화**하고 1.5초 워치독을 둡니다.
2. **쓰기 길이 초과**: MTU 협상 전에는 1회 20바이트 제한이라 긴 JSON이 잘렸습니다. 이제 **협상된 MTU 기준으로 분할 전송**하고 첫 바이트로 계속/마지막을 표시, 상대가 재조립합니다.
3. **신원 불일치**: BLE는 MAC, LAN은 nodeId로 상대를 식별하는데 신뢰 정보는 nodeId 기준이었습니다. 명령에 `from`(nodeId)과 `h`(nodeHash)를 실어 nodeId 우선, MAC 보조로 검증합니다.

**배터리는 연결 상태에서 직접 읽기**

- 연결 후 STATUS, 표준 Battery Service `0x2A19`(읽기+알림), Device Information `0x180A`(모델/FW/HW/제조사/시리얼)를 순차로 읽습니다.
- 연결된 기기는 5분마다 `0x2A19`를 다시 읽어 광고가 멈춰도 갱신됩니다.
- 광고는 무연결 고속 경로로 유지하며, 배터리 출처(광고/0x180F/중계/본기)를 표시합니다.

**페어링**

- 요청자는 요청만 보내고 스스로 페어링 처리하지 않습니다. 상대의 "동의"가 필요합니다.
- 90초 미확인 시 대기 상태가 해제됩니다.

---

## Deutsch

**Warum die Fernsteuerung nie funktionierte**

Drei geschichtete Protokolldefekte, jeder einzelne ausreichend:

1. **Parallele GATT-Operationen.** Android erlaubt nur eine offene GATT-Operation. Der alte Code startete nach der Erkennung sechs Reads und drei Descriptor-Writes; nur der erste lief, der Rest wurde still verworfen. Jetzt läuft alles über eine **serialisierte Warteschlange** mit 1,5 s Watchdog.
2. **Zu lange Writes.** Vor der MTU-Aushandlung sind nur 20 Byte pro Write möglich, lange JSON-Befehle wurden abgeschnitten. Befehle werden nun **gemäß ausgehandelter MTU fragmentiert**, mit Kennbyte für Fortsetzung/Ende; die Gegenseite setzt zusammen.
3. **Identitätskonflikt.** BLE identifiziert per MAC, LAN per nodeId, Vertrauensdaten lagen unter nodeId. Befehle tragen jetzt `from` (nodeId) und `h` (nodeHash); Prüfung primär per nodeId, Fallback MAC.

**Batterie wird über die Verbindung gelesen**

- Nach dem Verbinden seriell: STATUS, Standard Battery Service `0x2A19` (Read + Notify) und Device Information `0x180A` (Modell/Firmware/Hardware/Hersteller/Seriennummer).
- Verbundene Geräte werden alle 5 Minuten erneut aus `0x2A19` gelesen, auch wenn das Advertising stoppt.
- Advertising bleibt der schnelle Weg ohne Verbindung; jede Anzeige nennt ihre Quelle (Advertising / 0x180F / Relay / lokal).

**Pairing**

- Der Anfragende sendet nur eine Anfrage und markiert sich nicht selbst als gepaart; das Gegenüber muss zustimmen.
- Unbestätigte Anfragen verfallen nach 90 s.

---

## Français

**Pourquoi le contrôle à distance ne fonctionnait pas**

Trois défauts de protocole cumulés, chacun suffisant :

1. **Opérations GATT concurrentes.** Android n'autorise qu'une opération GATT à la fois. L'ancien code lançait six lectures et trois écritures de descripteur à la suite ; seule la première s'exécutait, le reste était ignoré silencieusement. Tout passe désormais par une **file sérialisée** avec chien de garde de 1,5 s.
2. **Écritures trop longues.** Avant négociation du MTU, la charge utile est limitée à 20 octets ; les commandes JSON étaient tronquées. Elles sont maintenant **fragmentées selon le MTU négocié**, avec un octet d'en-tête continuation/fin et réassemblage côté pair.
3. **Incohérence d'identité.** BLE identifie par MAC, LAN par nodeId, alors que la confiance était indexée par nodeId. Les commandes portent `from` (nodeId) et `h` (nodeHash) ; validation par nodeId puis repli MAC.

**Batterie lue via la connexion**

- Après connexion, lecture sérialisée : STATUS, Battery Service standard `0x2A19` (lecture + notification), Device Information `0x180A` (modèle/micrologiciel/matériel/fabricant/numéro de série).
- Relecture de `0x2A19` toutes les 5 minutes sur les appareils connectés, même sans advertising.
- L'advertising reste la voie rapide sans connexion ; chaque valeur indique sa source (advertising / 0x180F / relais / local).

**Appairage**

- Le demandeur n'envoie qu'une requête et ne se marque plus appairé ; le pair doit accepter.
- Les requêtes non confirmées expirent après 90 s.

---

## Español

**Por qué el control remoto no funcionaba**

Tres defectos de protocolo acumulados, cualquiera de ellos suficiente:

1. **Operaciones GATT concurrentes.** Android solo permite una operación GATT pendiente. El código anterior lanzaba seis lecturas y tres escrituras de descriptor seguidas; solo se ejecutaba la primera y el resto se descartaba en silencio. Ahora todo pasa por una **cola serializada** con watchdog de 1,5 s.
2. **Escrituras demasiado largas.** Antes de negociar el MTU el límite es 20 bytes; los comandos JSON se truncaban. Ahora se **fragmentan según el MTU negociado**, con byte inicial de continuación/fin y reensamblado en el par.
3. **Identidad incoherente.** BLE identifica por MAC, LAN por nodeId, y la confianza se guardaba por nodeId. Los comandos llevan `from` (nodeId) y `h` (nodeHash); se valida por nodeId con respaldo MAC.

**Batería leída por la conexión**

- Tras conectar, lectura serializada: STATUS, Battery Service estándar `0x2A19` (lectura + notificación) y Device Information `0x180A` (modelo/firmware/hardware/fabricante/serie).
- Se relee `0x2A19` cada 5 minutos en dispositivos conectados, aunque cese el advertising.
- El advertising sigue siendo la vía rápida sin conexión; cada valor indica su origen (advertising / 0x180F / relé / local).

**Emparejamiento**

- El solicitante solo envía la petición y ya no se marca como emparejado; el par debe aceptar.
- Las peticiones sin confirmar caducan a los 90 s.

---

## Português

**Porque o controlo remoto não funcionava**

Três defeitos de protocolo acumulados, qualquer um suficiente:

1. **Operações GATT concorrentes.** O Android só permite uma operação GATT pendente. O código anterior lançava seis leituras e três escritas de descritor seguidas; apenas a primeira corria e o resto era descartado em silêncio. Agora tudo passa por uma **fila serializada** com watchdog de 1,5 s.
2. **Escritas demasiado longas.** Antes da negociação de MTU o limite é 20 bytes; os comandos JSON eram truncados. Passam a ser **fragmentados conforme o MTU negociado**, com byte inicial de continuação/fim e remontagem no par.
3. **Identidade incoerente.** BLE identifica por MAC, LAN por nodeId, e a confiança era guardada por nodeId. Os comandos levam `from` (nodeId) e `h` (nodeHash); validação por nodeId com recurso a MAC.

**Bateria lida pela ligação**

- Após ligar, leitura serializada: STATUS, Battery Service padrão `0x2A19` (leitura + notificação) e Device Information `0x180A` (modelo/firmware/hardware/fabricante/série).
- Releitura de `0x2A19` a cada 5 minutos nos dispositivos ligados, mesmo sem advertising.
- O advertising continua a ser a via rápida sem ligação; cada valor indica a origem (advertising / 0x180F / relé / local).

**Emparelhamento**

- O requerente apenas envia o pedido e deixa de se marcar como emparelhado; o par tem de aceitar.
- Pedidos não confirmados expiram aos 90 s.

---

## Русский

**Почему удалённое управление не работало**

Три наложенных дефекта протокола, каждого достаточно:

1. **Параллельные GATT-операции.** Android допускает только одну незавершённую операцию. Прежний код после обнаружения запускал шесть чтений и три записи дескрипторов; выполнялось лишь первое, остальное молча отбрасывалось. Теперь всё идёт через **последовательную очередь** со сторожевым таймером 1,5 с.
2. **Слишком длинные записи.** До согласования MTU предел — 20 байт, длинные JSON-команды обрезались. Теперь команды **фрагментируются по согласованному MTU**, первый байт помечает продолжение/конец, получатель собирает обратно.
3. **Несовпадение идентичности.** BLE опознаёт по MAC, LAN — по nodeId, а доверие хранилось по nodeId. Команды теперь несут `from` (nodeId) и `h` (nodeHash); проверка по nodeId с резервом по MAC.

**Заряд читается через соединение**

- После подключения последовательно: STATUS, стандартный Battery Service `0x2A19` (чтение + уведомления) и Device Information `0x180A` (модель/прошивка/аппаратура/производитель/серийник).
- Каждые 5 минут `0x2A19` перечитывается у подключённых устройств, даже если реклама прекратилась.
- Реклама остаётся быстрым путём без подключения; каждое значение помечается источником (реклама / 0x180F / транзит / локально).

**Сопряжение**

- Инициатор только отправляет запрос и больше не считает себя сопряжённым; партнёр должен согласиться.
- Неподтверждённые запросы истекают через 90 с.

---

## العربية

**سبب عدم عمل التحكّم عن بُعد**

ثلاثة عيوب متراكبة في طبقة البروتوكول، يكفي أيٌّ منها:

1. **تنفيذ عمليات GATT بالتوازي.** لا يسمح أندرويد بأكثر من عملية GATT واحدة غير مكتملة. كان الكود السابق يُطلق ست قراءات وثلاث كتابات وصف متتالية، فنُفِّذت الأولى فقط وأُهمل الباقي بصمت. الآن تمر كل العمليات عبر **طابور متسلسل** مع مؤقّت حراسة 1.5 ثانية.
2. **كتابة أطول من الحد.** قبل التفاوض على MTU الحدّ 20 بايت، فكانت أوامر JSON الطويلة تُقتطع. تُقسَّم الأوامر الآن **وفق MTU المتفاوض عليه**، وبايت أول يميّز الاستمرار/النهاية، ويعيد الطرف الآخر التجميع.
3. **تعارض الهوية.** BLE يعرّف بـ MAC وLAN بـ nodeId، بينما حُفظت الثقة بـ nodeId. تحمل الأوامر الآن `from` (nodeId) و`h` (nodeHash)، ويُتحقَّق بـ nodeId أولاً ثم MAC.

**قراءة البطارية عبر الاتصال**

- بعد الاتصال تُقرأ بالتسلسل: STATUS، وخدمة البطارية القياسية `0x2A19` (قراءة + إشعار)، وDevice Information `0x180A` (الطراز/البرنامج الثابت/العتاد/المصنّع/الرقم التسلسلي).
- تُعاد قراءة `0x2A19` كل 5 دقائق للأجهزة المتصلة، حتى مع توقف الإعلان.
- يبقى الإعلان مسارًا سريعًا دون اتصال، ويُوسم كل عرض بمصدره (إعلان / 0x180F / وسيط / محلي).

**الاقتران**

- الطالب يرسل الطلب فقط ولا يعتبر نفسه مقترنًا؛ يجب أن يوافق الطرف الآخر.
- الطلبات غير المؤكدة تنتهي بعد 90 ثانية.

---

## 已知边界 / Known limitations

- Wearables that never expose `0x180F` and require vendor session keys still cannot be read directly; they appear only as relayed summaries.
- Wi-Fi / Bluetooth cannot be toggled by third-party apps on Android 10 / 13+; system panels are opened instead.
- HarmonyOS NEXT does not run Android APKs.
- Relay devices are read-only by design.

**Made by Banana** · <https://github.com/Songyuanhong-nnn/BatteryLink> · <https://songyuanhong-nnn.github.io/>
