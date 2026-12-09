# BatteryLink v2.2.1

**远程控制链路重写 · 连接态读取电量/设备信息 · 隐私清理**
GATT operation queue · Battery & device info over an established connection · Privacy cleanup
**Made by Banana**

| Asset | Size | Note |
|---|---|---|
| `BatteryLink-v2.2.1.apk` | ≈ 1.6 MB | 固定密钥签名，可覆盖升级 / signed, in-place upgrade |

---

## 中文（简体）

### 为什么上一版"远程控制完全用不了"

不是偶发，是三处结构性缺陷叠加，任何一处都足以让指令失效：

1. **GATT 操作并发**：Android 同一时刻只允许一个 GATT 操作在飞。旧代码在服务发现回调里连续发起 `readCharacteristic`、`writeDescriptor`，紧接着又被上层塞入 `writeCharacteristic`。只要前一个操作未完成，后一个直接返回 `false` —— 指令被丢弃且无任何提示。
   **改法**：新增单线程 GATT 操作队列，读/写/订阅全部串行，回调返回后才放行下一个；提交失败自动延迟重排一次。
2. **单包长度超限**：未协商 MTU 时单次写入上限 20 字节，而配对请求与控制 JSON 普遍 60–120 字节。旧代码超限直接 `return false`，指令永远发不出去。
   **改法**：按协商 MTU 分片写入，接收端按"能否解析为完整 JSON"重组，无需额外帧头；MTU 协商失败时按 23 处理并在 1.2 s 后补做服务发现。
3. **回执收不到**：`pair_ack` 只走 notify，而第二个 CCCD 写入常常因上述并发失败，订阅未生效，发起方永远等不到确认，UI 一直停在"未配对"，按钮全灰。
   **改法**：EVENT 特征值同时支持 **read**，服务端缓存最近一次回执；客户端在校验订阅的同时也能读回结果。

### 电量与设备信息：改为连接态读取

- 建立连接后依次读取：`META`（名称/型号/系统/类型）、`STATUS`（电量/充电/省电）、标准电池服务 `0x180F/0x2A19`、设备信息服务 `0x180A`（型号/固件）。
- 新增 **GATT_READ（已连接读取）** 电量来源标注，与广播帧、中继上报明确区分。
- 已授权设备每 90 秒最多主动连接读取一次；电量未知的通用 BLE 外设也会尝试直读，而不是只等广播。
- 本机同时对外提供 `0x180A`，对端无需自定义协议即可读到型号。

### 其他修复

- 增量合并改为可空字段补丁（`DevicePatch`），修复"读到一次 META 就把连接状态降级、把充电中冲成未充电"的问题。
- 广播启动失败不再静默：`AdvertiseCallback` 的错误码会以 Toast 提示（数据超长 / 实例上限 / 不支持）。
- 蓝牙关闭再开启后可重新挂载 GATT Server 与广播。
- 隐私清理：仓库与站点移除姓名、城市等个人信息，统一署名 **Banana**。

**要求**：Android 8.0+，两端均为 v2.2.1 才能保证控制链路完整（旧版对端仍可被查看电量）。

---

## English

### Why remote control failed completely in the previous build

Three structural defects, any one of which breaks the chain:

1. **Concurrent GATT operations.** Android permits one GATT operation in flight. The old code fired `readCharacteristic` / `writeDescriptor` inside the discovery callback and then a `writeCharacteristic` from the UI layer; every subsequent call returns `false` while one is pending — commands were dropped silently.
   **Fix:** a single-threaded GATT operation queue; reads, writes and subscriptions are serialised, and the next op is released only after the callback. A rejected submission is re-queued once after a short delay.
2. **Oversized single write.** Without MTU negotiation the payload limit is 20 bytes, while pairing and control JSON are 60–120 bytes. The old code returned `false` and gave up.
   **Fix:** chunked writes sized to the negotiated MTU, reassembled on the peer by "parses as complete JSON"; falls back to 23 and retries service discovery after 1.2 s when MTU negotiation does not report.
3. **Receipts never arrived.** `pair_ack` was notify-only, and the second CCCD write usually failed due to issue 1 — the initiator never learned it was trusted, so every control button stayed disabled.
   **Fix:** the EVENT characteristic is also **readable**, with the server caching the last receipt; clients can read the result even if the subscription failed.

### Battery and device info now read over a live connection

- After connecting: `META` (name/model/OS/type), `STATUS` (battery/charging/power-save), standard Battery Service `0x180F/0x2A19`, and Device Information `0x180A` (model/firmware).
- New **GATT_READ** battery source label, distinct from advertisement and relay reports.
- Trusted peers are actively connected at most once per 90 s; generic BLE peripherals with unknown battery are also read directly instead of waiting for advertisements.
- The phone now also exposes `0x180A`, so peers can read its model without the custom protocol.

### Other fixes

- Incremental updates now use nullable patches (`DevicePatch`), fixing the bug where one META read downgraded the connection state and reset "charging" to false.
- Advertising failures are surfaced via Toast (data too large / too many advertisers / unsupported).
- The GATT server and advertising can be re-mounted after Bluetooth is toggled off and on.
- Privacy: names and city removed from the repository and sites; signed **Banana**.

---

## 日本語

**前版で遠隔操作が全く効かなかった理由**は 3 つの構造的欠陥です。① GATT は同時 1 操作のみだが、サービス検出直後に read/descriptor write/write を多重発行し、後続が `false` で破棄されていた → 単一スレッドの操作キューに変更。② MTU 未交渉時の上限 20 バイトを超える JSON（60–120 バイト）を送って即失敗していた → MTU 単位の分割送信と受信側での JSON 再結合。③ `pair_ack` が notify のみで、CCCD 書き込み失敗により購読が成立せず、相手は永遠に「未承認」のままだった → EVENT を read 可能にし、直近の応答をキャッシュ。

**電池と機種情報**は接続後に META / STATUS / 0x180F / 0x180A を読み取る方式へ変更し、電源ソースに「接続読み取り」を追加。90 秒に 1 回まで自動接続します。

その他：差分マージを可空パッチ化、広告失敗を Toast 通知、Bluetooth 再起動後の再登録、個人情報の削除（Banana 名義）。

---

## 한국어

이전 버전에서 원격 제어가 전혀 동작하지 않은 이유는 세 가지 구조적 결함입니다. ① GATT는 동시에 하나의 작업만 허용하는데 서비스 탐색 직후 read/descriptor write/write를 연속 발행해 뒤따르는 호출이 `false`로 폐기됨 → 단일 스레드 작업 큐로 변경. ② MTU 협상 전 20바이트 제한을 넘는 JSON(60–120바이트)을 보내 즉시 실패 → MTU 단위 분할 전송과 수신 측 JSON 재조립. ③ `pair_ack`가 notify 전용이고 CCCD 쓰기 실패로 구독이 성립되지 않아 요청자는 영원히 "미승인" 상태 → EVENT를 read 가능하게 하고 최근 응답 캐시.

배터리·기기 정보는 연결 후 META / STATUS / 0x180F / 0x180A를 읽는 방식으로 변경했고, 배터리 출처에 "연결 읽기"를 추가했습니다. 90초에 한 번까지 자동 연결합니다. 그 외: 널러블 패치 병합, 광고 실패 Toast, 블루투스 재시작 후 재등록, 개인정보 제거(Banana 명의).

---

## Deutsch / Français / Español / Português / Русский / العربية

**Kurzfassung:** Die Fernsteuerung scheiterte an drei strukturellen Fehlern — parallele GATT-Operationen (nur eine ist erlaubt), zu große Einzel-Schreibvorgänge ohne MTU-Aushandlung (>20 Byte) und nicht zugestellte Quittungen (`pair_ack` nur als Notify, CCCD-Schreiben fehlgeschlagen). Behoben durch eine serielle GATT-Warteschlange, MTU-basierte Fragmentierung mit JSON-Reassemblierung und eine lesbare EVENT-Charakteristik mit Quittungs-Cache. Batterie- und Geräteinformationen werden jetzt über die bestehende Verbindung gelesen (META, STATUS, 0x180F, 0x180A), Quelle entsprechend gekennzeichnet.

**En bref :** trois défauts structurels — opérations GATT concurrentes (une seule autorisée), écritures trop volumineuses sans négociation MTU (> 20 octets) et accusés jamais reçus (`pair_ack` en notify seul, écriture CCCD en échec). Corrigés par une file GATT sérialisée, un découpage selon le MTU avec réassemblage JSON, et une caractéristique EVENT lisible avec cache. La batterie et les infos appareil sont désormais lues sur la connexion établie (META, STATUS, 0x180F, 0x180A).

**En resumen:** tres defectos estructurales — operaciones GATT concurrentes (solo se permite una), escrituras demasiado grandes sin negociar MTU (> 20 bytes) y acuses que nunca llegaban (`pair_ack` solo por notify, escritura CCCD fallida). Corregido con una cola GATT serializada, fragmentación según MTU con reensamblado JSON y una característica EVENT legible con caché. La batería y la información del dispositivo se leen ahora sobre la conexión (META, STATUS, 0x180F, 0x180A).

**Em resumo:** três falhas estruturais — operações GATT simultâneas (só uma é permitida), escritas grandes sem negociação de MTU (> 20 bytes) e recibos que nunca chegavam (`pair_ack` apenas por notify, escrita do CCCD falhando). Corrigido com fila GATT serializada, fragmentação conforme MTU com remontagem de JSON e característica EVENT legível com cache. Bateria e informações do dispositivo passam a ser lidas na conexão (META, STATUS, 0x180F, 0x180A).

**Кратко:** три структурных дефекта — параллельные GATT-операции (разрешена только одна), слишком длинные записи без согласования MTU (> 20 байт) и недоставленные квитанции (`pair_ack` только notify, запись CCCD не удалась). Исправлено последовательной очередью GATT, фрагментацией по MTU со сборкой JSON и читаемой характеристикой EVENT с кэшем квитанций. Заряд и сведения об устройстве теперь читаются по установленному соединению (META, STATUS, 0x180F, 0x180A).

**باختصار:** ثلاثة عيوب بنيوية — عمليات GATT متزامنة (يُسمح بواحدة فقط)، كتابات أكبر من حد MTU (> 20 بايت) وإيصالات لا تصل (`pair_ack` كإشعار فقط وفشل كتابة CCCD). تم الإصلاح بطابور GATT متسلسل وتقسيم حسب MTU مع إعادة تجميع JSON، وجعل خاصية EVENT قابلة للقراءة مع تخزين آخر إيصال. تُقرأ البطارية ومعلومات الجهاز عبر الاتصال القائم (META، STATUS، 0x180F، 0x180A).

---

**Made by Banana** · <https://github.com/Songyuanhong-nnn/BatteryLink>
