# BatteryLink v2.3.0

**配对改为「被控端本地授权」· 控制改为局域网优先 · 列表层强制去重**
Consent on the controlled device · LAN-first control · Render-layer de-duplication
**Made by Banana**

| Asset | Size | Note |
|---|---|---|
| `BatteryLink-v2.3.0.apk` | ≈ 1.6 MB | 固定签名，可覆盖升级 |

---

## 中文（简体）

这一版换了思路，不再继续修补握手细节。

### 一、配对：从「等对方弹窗」改为「在对方屏幕上直接授权」

旧方案要求对端在前台弹窗并回 `pair_ack`。实测中对方"没有反应"的成因可能有三：对端在后台被冻结、通知被系统拦截、或回执经 GATT 写入失败——三种情况发起端都无法区分，只能干等。

新方案把裁决权放在**被控端本地**，不依赖任何网络回执：

1. 发起端点「请求配对」→ 发出 `pair_request`，同时开始每 3 s 轮询一次（最多 60 s）。
2. 被控端有两条路可以授权，任一条都生效：
   - **通知栏按钮**：请求到达即弹出带「允许 / 拒绝」按钮的通知，锁屏也能点，不要求 App 在前台。
   - **详情页按钮**：在「设备」列表点开对方 → 点「允许 XXX 控制本机（本机授权）」。
3. 授权结果由**发起端主动查询**确认：轮询时对端在状态回执里带 `trust: yes/no`，发起端据此更新，不再依赖对端主动回调。

这样即使通知被拦、弹窗没弹，被控端只要打开 App 点一次「允许」，配对就能成立。

### 二、控制：局域网优先，蓝牙回退

同一台设备若同时存在局域网通道（同一 Wi-Fi / 热点），指令优先走 UDP：

- UDP 无连接、无 MTU 限制、无 GATT 队列串行问题，可靠性显著高于 GATT 写入
- 局域网不可达时自动回退蓝牙 GATT（按 MTU 分片）
- 每条指令的回执都会写入设备详情页「最近指令」一栏，显示"已执行：xxx"或"被拒绝：原因"，不再出现点了没反应的静默失败

### 三、间接设备重复：加一道不可绕过的闸门

前几版都在合并逻辑里做判断，但合并受多线程回调影响，总有漏判。这一版把去重下沉到**渲染层**：

- `DeviceFold` 按设备身份（稳定设备号 > nodeHash > 通道 id）折叠，同一身份只输出一张卡片
- 代表卡片优先级：直连 > 间接；在线 > 离线；有电量 > 无电量；较新 > 较旧
- 配合 `RelayPolicy` 在准入阶段拦截自引用（SELF）、指向转发者（HOST）、已直连（DIRECT）、回环（CYCLE）
- 该逻辑已补 **11 条单元测试**，全部通过（`./gradlew :app:testDebugUnitTest`）

### 升级建议

两端都升到 v2.3.0。若只有一端升级：新版可以看到旧版设备并请求配对，但旧版不会显示「允许」按钮，也不会在状态里带 `trust` 字段，配对无法完成。

---

## English

This release changes the approach rather than patching the handshake again.

### 1. Pairing: consent happens on the controlled device

The old flow required the peer to show a dialog in the foreground and reply with `pair_ack`. In practice "no reaction" can come from three causes — the peer frozen in the background, the notification suppressed, or the GATT write failing — and the initiator cannot distinguish them.

The new flow puts the decision on the **controlled device**, with no dependency on a network receipt:

1. The initiator sends `pair_request` and then polls every 3 s for up to 60 s.
2. The controlled device has two independent ways to grant:
   - **Notification actions** — Allow / Deny buttons appear immediately, usable from the lock screen without the app in the foreground.
   - **Detail sheet button** — open the peer in the device list and tap "Allow X to control this device".
3. Confirmation is **pulled by the initiator**: the peer's state reply carries `trust: yes/no`, so a lost callback no longer blocks pairing.

### 2. Control: LAN first, BLE fallback

When a LAN channel exists for the same device (same Wi-Fi or hotspot), commands go over UDP: connectionless, no MTU ceiling, no serialised GATT queue. BLE GATT (chunked by MTU) is used only when LAN is unreachable. Every command's receipt is written to the "last command" row in the detail sheet, so silent failures are gone.

### 3. Relay duplicates: an unavoidable gate at render time

Previous versions relied on merge logic, which is subject to concurrent callbacks and can still miss cases. De-duplication now happens in `DeviceFold` at render time: one card per identity (stable ID > nodeHash > channel id), preferring direct over relayed, online over offline, known battery over unknown, newer over older. `RelayPolicy` still rejects SELF / HOST / DIRECT / CYCLE at admission. Covered by **11 unit tests**, all passing.

### Upgrade note

Upgrade both sides. With only one side upgraded, the new build can see and request pairing with the old one, but the old build shows no Allow button and sends no `trust` field, so pairing cannot complete.

---

## 日本語

**方針転換**：ハンドシェイクの修正を重ねるのをやめました。

1. **ペアリング**：判断を**被制御側の端末**に移しました。要求側は 3 秒ごとに 60 秒までポーリングし、相手の状態応答に含まれる `trust` を見て確定します。被制御側は ①通知の「許可／拒否」ボタン（ロック画面でも可）②詳細画面の「許可」ボタン、のどちらでも承認できます。通知が抑止されても、アプリを開いて一度押せば成立します。
2. **制御**：同一機器に LAN 経路があれば UDP を優先（接続不要・MTU 制限なし・GATT キューなし）、不可時のみ BLE GATT にフォールバック。実行結果は詳細画面の「最近のコマンド」に必ず表示します。
3. **間接機器の重複**：`DeviceFold` により描画時に同一身元を 1 枚へ折り畳みます（直連 > 間接、オンライン > オフライン など）。`RelayPolicy` と合わせ、**11 件の単体テスト**が全て通過。

両端の更新を推奨します。片側のみの場合、旧版には「許可」ボタンも `trust` フィールドもないためペアリングは完了しません。

---

## 한국어

**접근 방식 전환**: 핸드셰이크 미세 수정을 중단했습니다.

1. **페어링**: 판단을 **제어받는 기기**로 옮겼습니다. 요청 측은 3초마다 최대 60초 폴링하며 상대 상태 응답의 `trust` 값으로 확정합니다. 제어받는 쪽은 ①알림의 「허용/거부」 버튼(잠금화면에서도 가능) ②상세 화면의 「허용」 버튼 중 하나로 승인할 수 있습니다. 알림이 차단되어도 앱을 열어 한 번 누르면 성립합니다.
2. **제어**: 같은 기기에 LAN 경로가 있으면 UDP 우선(연결 불필요, MTU 제한 없음, GATT 큐 없음), 불가할 때만 BLE GATT로 대체합니다. 실행 결과는 상세 화면 「최근 명령」에 반드시 표시됩니다.
3. **간접 기기 중복**: `DeviceFold`가 렌더링 단계에서 동일 신원을 한 장으로 접습니다(직접 > 간접, 온라인 > 오프라인 등). `RelayPolicy`와 함께 **11개 단위 테스트** 전부 통과.

양쪽 모두 업데이트를 권장합니다. 한쪽만 업데이트하면 구버전에는 「허용」 버튼도 `trust` 필드도 없어 페어링이 완료되지 않습니다.

---

**Made by Banana** · <https://github.com/Songyuanhong-nnn/BatteryLink>
