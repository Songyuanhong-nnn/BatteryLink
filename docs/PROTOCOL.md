# BatteryLink 通信协议 v2

> 本文描述 BLE 与 LAN 两条通道的报文结构、指令集与安全模型。实现见 `core/BleProtocol.kt`、`ble/*`、`net/LanTransport.kt`、`control/RemoteControl.kt`。

---

## 1. 设备身份

| 字段 | 说明 |
|---|---|
| `nodeId` | 首次启动生成的稳定标识，形如 `BL-57CCE69BCD`，持久化于 SharedPreferences |
| `nodeHash` | `CRC32(nodeId) & 0xFFFFFFFF`，用于跨通道识别同一台设备 |

BLE 通道用 MAC 作为临时 `id`，LAN 通道用 `lan:<nodeId>`。两者通过 `nodeHash` 归并，避免"同一台手机出现两张卡片"。

---

## 2. BLE

### 2.1 广播帧（manufacturer data，Company ID `0xFFFF`）

| 偏移 | 长度 | 字段 |
|---|---|---|
| 0 | 1 | magic `'B'` (0x42) |
| 1 | 1 | version = 2 |
| 2 | 1 | deviceType（1 手机 / 2 平板 / 3 笔记本 / 4 手环 / 5 手表 / 6 台式机） |
| 3 | 1 | battery 0–100 |
| 4 | 1 | charging 0/1 |
| 5 | 1 | powerSave 0/1 |
| 6 | 4 | nodeHash，大端 |

广播参数：`ADVERTISE_MODE_LOW_POWER`、`TX_POWER_LOW`、可连接、无超时。
查看端**只读广播即可刷新电量**，不建立连接。

### 2.2 GATT 服务 `0000FB00-0000-1000-8000-00805F9B34FB`

| 特征值 | 属性 | 内容 |
|---|---|---|
| `FB01` META | read / notify | JSON：`{id,h,name,model,os,type,peers:[...]}` |
| `FB02` STATUS | read / notify | 3 字节：`battery|charging|powerSave` |
| `FB03` CONTROL | write | JSON 指令 |
| `FB04` EVENT | notify | JSON 回执 |

同时暴露标准 Battery Service `0x180F` / `0x2A19`，便于通用 BLE 工具读取。

连接后请求 MTU 185；指令与回执均为 UTF-8 JSON，超过 180 字节会被拒绝发送。

### 2.3 示例

```json
// META
{"id":"BL-57CCE69BCD","h":1470399xxx,"name":"平板","model":"HUAWEI DBY-W09",
 "os":"Android 14","type":2,
 "peers":[{"id":"BL-77AA12BCDE","name":"手表","model":"Watch S1","type":5,"bat":66,"chg":false}]}

// 指令
{"cmd":"torch","on":true}

// 回执
{"cmd":"state","wifi":true,"bt":false,"bat":87,"chg":false,"ts":1765000000000}
```

---

## 3. LAN（UDP 9876）

统一包络：

```json
{"v":2,"magic":"BLNK","t":"<类型>","id":"<发送方 nodeId>","to":"<目标 nodeId, 可选>","ts":0}
```

| t | 说明 |
|---|---|
| `announce` | 心跳 + 状态 + peers，默认 30s |
| `query` | 新节点入网，请求立即应答 |
| `cmd` | 定向指令，`to` 不匹配则丢弃 |
| `reply` | 指令回执 |

`announce` 附加字段：

```json
{"h":1470399xxx,"name":"手机","model":"Xiaomi 13","os":"Android 14",
 "type":1,"bat":87,"chg":true,"ps":false,
 "peers":[{"id":"BL-..","name":"平板","model":"..","type":2,"bat":66,"chg":false}]}
```

`peers` 最多 8 个，仅包含**直连**设备摘要；接收端把它们标记为 `hop = RELAY`，`parentId` 指向转发者。

---

## 4. 指令集

| cmd | 参数 | 效果 | 需信任 |
|---|---|---|---|
| `pair_request` | `name` | 请求配对，对端自动登记并发 `pair_ack` | 否 |
| `pair_ack` | `name` | 确认配对 | 否 |
| `query` | — | 回传系统状态 | 否 |
| `refresh` | — | 立即上报状态 | 否 |
| `stop_app` | — | 停服务 + 结束进程 | 是 |
| `wifi` | `on` | 切换 Wi-Fi（API 29+ 仅打开面板） | 是 |
| `wifi_panel` | — | 打开 Wi-Fi 设置面板 | 是 |
| `bt_panel` | — | 打开蓝牙设置 | 是 |
| `torch` | `on` | 手电筒 | 是 |
| `vibrate` | `ms` | 震动 | 是 |
| `volume` | `up` | 音量 ± | 是 |
| `wake` | — | 拉起 BatteryLink 界面 | 是 |
| `notify` | `text` | 对端通知栏提醒 | 是 |

回执：

```json
{"cmd":"ack","for":"vibrate"}
{"cmd":"error","msg":"未配对，已拒绝关闭指令"}
{"cmd":"state","wifi":true,"bt":true,"bat":87,"chg":false}
```

---

## 5. 安全模型

1. **默认拒绝**：未配对设备下发的受限指令直接丢弃并回传 `error`。
2. **双向互信**：A 发 `pair_request`，B 登记 A 为信任并发 `pair_ack`，A 再登记 B。任一方取消配对即双向失效。
3. **开放控制开关**：设置页可关闭信任校验（默认关闭），仅建议在完全可信的本地网络使用。
4. **无传输加密**：BLE 依赖链路层配对加密（若设备支持），LAN 为明文 UDP。本应用定位为**同一物理空间内的辅助工具**，不放置于公网。
5. **高危操作确认**：关闭对端程序在发送端有二次确认弹窗。

---

## 6. 功耗参数

| 参数 | 默认 | 可调范围 | 位置 |
|---|---|---|---|
| 心跳间隔 | 30 s | 5–600 s | 设置页数值输入 |
| 扫描窗口 | 10 s | 固定 | `BleProtocol.scanWindowMs` |
| 扫描间歇 | 20 s | 固定 | `BleProtocol.scanPauseMs` |
| 离线判定 | 60 s（中继 90 s） | 固定 | `DeviceInfo.ONLINE_WINDOW_MS` |

状态变化（电量、充电、上线/离线）**立即上报**，不等待心跳；心跳仅用于兜底与保活。
