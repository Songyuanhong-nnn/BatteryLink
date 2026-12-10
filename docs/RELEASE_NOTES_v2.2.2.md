# BatteryLink v2.2.2

**间接设备去重 · 自引用与回环拦截 · 蓝牙中继可见**
Relay de-duplication · Self-reference & loop rejection · BLE relayed devices now visible
**Made by Banana**

| Asset | Size | Note |
|---|---|---|
| `BatteryLink-v2.2.2.apk` | ≈ 1.6 MB | 固定签名，可覆盖升级 |

---

## 中文（简体）

### 问题一：A 开热点给 B，A 里却出现"经 B 接入的 A"

`peers` 是"我直连了谁"的列表，天然包含对方。旧合并逻辑只排除了 `nodeId` 完全相同的情况，遇到以下三种写法就漏了：

- B 上报的是 `BL-xxxx`，A 本地存的是 `lan:BL-xxxx`
- A 通过蓝牙直连 B，B 通过局域网直连 A，两条链路各报一次
- B 自身是 A 的中继设备，又把自己上级（A）列为 peer，形成 A→B→A

现在把这四类判断收敛到 `RelayPolicy.rejectReason()` 一个纯函数，逐条拦截：

| 情形 | 判定 |
|---|---|
| peer 就是本机（含 `lan:` / `relay:` 前缀写法、hash 相同） | `SELF` |
| peer 就是转发者自己 | `HOST` |
| 该 hash 已有直连设备 | `DIRECT` |
| 转发者本身是本机的中继，peer 是它的上级 | `CYCLE` |

配套清理：
- 某台设备一旦直连，立即删除同 hash 的间接卡片（不再"直连 + 经 X 接入"两张并列）
- 每个 host 每轮上报时，本轮未出现的旧中继卡片立即删除
- 父设备消失或 120 s 未再上报，中继卡片自动失效（`pruneRelays`）
- 同一批 peers 内重复项按 `relay:<id>` 去重

### 问题二：蓝牙接入的间接设备不显示

间接设备列表只能通过**连接态读取 `META`**（其中带 `peers[]`）拿到，而旧逻辑只在"已授权或电量未知"时才建立 GATT 连接——于是通过蓝牙中继的设备永远不会出现。

现在：
- 任何直连的 BatteryLink 设备，首次发现即连接一次读取 `META`（限 90 s 一次）
- 已授权设备每 5 min 刷新一次 `META` 与电量
- `META` 返回空 peers 也会回调，用于标记"已读取"并清掉过期的子项
- 间接卡片记录接入路径：详情页显示「经 X（蓝牙链路）接入」或「经 X（局域网链路）接入」

**升级建议**：两端都升到 v2.2.2。单端升级时，旧端不上报 `META` 的 peers，仍看不到它下面的间接设备。

---

## English

### Issue 1 — A hosts a hotspot for B, yet A shows "A via B"

`peers` is "who I am directly connected to", so it naturally contains the receiver. The old merge only rejected an identical `nodeId`, which missed three shapes:

- B reports `BL-xxxx` while A stores `lan:BL-xxxx`
- A is directly connected to B over BLE and over LAN, so each transport reports once
- B is itself a relay under A and lists its own parent (A), producing A→B→A

All four checks now live in one pure function, `RelayPolicy.rejectReason()`:

| Case | Verdict |
|---|---|
| peer is this device (with `lan:` / `relay:` prefixes, or equal hash) | `SELF` |
| peer is the forwarder itself | `HOST` |
| a direct device already exists with this hash | `DIRECT` |
| the forwarder is this device's relay and peer is its parent | `CYCLE` |

Cleanup rules:
- When a device becomes direct, any relay card with the same hash is removed immediately
- On every peer batch from a host, relay cards absent from that batch are deleted
- Relay cards expire when the parent disappears or stops reporting for 120 s (`pruneRelays`)
- Duplicates within one batch are de-duplicated by `relay:<id>`

### Issue 2 — Devices relayed over BLE never appeared

Relay lists are only available through a **connected `META` read** (it carries `peers[]`). The old code connected only when a device was trusted or its battery was unknown, so BLE-relayed devices could never be discovered.

Now:
- Any direct BatteryLink device is connected once on first sight to read `META` (rate-limited to one attempt per 90 s)
- Trusted devices refresh `META` and battery every 5 min
- An empty peers array still invokes the callback, marking the read as done and clearing stale children
- Relay cards record the path: the detail sheet shows "via X (BLE link)" or "via X (LAN link)"

**Upgrade note**: upgrade both sides. An old peer does not expose `peers` in `META`, so its children stay invisible.

---

## 日本語

**問題 1**：`peers` は「自分が直接接続している相手」なので、受け取る側も含まれます。旧実装は `nodeId` の完全一致しか除外せず、① `lan:` 接頭辞の差、② BLE と LAN の二重報告、③ 中継の親を peer として返す A→B→A を見逃していました。判定を `RelayPolicy.rejectReason()` に集約し、`SELF` / `HOST` / `DIRECT` / `CYCLE` の 4 種で拒否します。さらに、直連になった時点で同 hash の間接カードを削除、host の各報告で消えた子を即削除、親が 120 秒応答しなければ失効させます。

**問題 2**：間接デバイスは接続して `META`（`peers[]` を含む）を読む必要がありますが、旧実装は「信頼済み or 電池不明」の時しか接続しませんでした。現在は初回発見時に必ず 1 回接続して `META` を読み、信頼済みは 5 分ごとに更新します。経路（BLE / LAN）も詳細画面に表示します。両端の更新を推奨します。

---

## 한국어

**문제 1**: `peers`는 "내가 직접 연결한 상대"이므로 수신자 자신도 포함됩니다. 기존 병합은 `nodeId` 완전 일치만 제외해 ① `lan:` 접두사 차이, ② BLE/LAN 이중 보고, ③ 중계의 상위를 peer로 반환하는 A→B→A를 놓쳤습니다. 판정을 `RelayPolicy.rejectReason()` 하나로 모아 `SELF` / `HOST` / `DIRECT` / `CYCLE` 네 가지로 거부합니다. 또한 직접 연결이 확인되면 같은 hash의 간접 카드를 즉시 제거하고, 각 보고에서 사라진 하위 항목을 삭제하며, 상위가 120초 응답하지 않으면 만료시킵니다.

**문제 2**: 간접 기기는 연결 후 `META`(=`peers[]`)를 읽어야만 알 수 있는데, 기존에는 신뢰됨/배터리 미확인일 때만 연결했습니다. 이제 최초 발견 시 1회 연결해 `META`를 읽고, 신뢰된 기기는 5분마다 갱신합니다. 상세 화면에 경로(BLE/LAN)도 표시합니다. 양쪽 모두 업데이트를 권장합니다.

---

**Made by Banana** · <https://github.com/Songyuanhong-nnn/BatteryLink>
