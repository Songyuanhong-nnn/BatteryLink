# BatteryLink

<div align="center">

<img src="docs/banner.jpg" alt="BatteryLink" width="100%" />

**在任意一台 Android 设备上，看清所有设备的电量、连接拓扑，并直接远程控制。**
BLE 广播优先，局域网 / 热点自动兜底；支持中继设备、程序块自动化与应用内更新。

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.22-7F52FF)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**语言 / Languages:**
[简体中文](README.md) · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md) ·
[Deutsch](docs/i18n/de.md) · [Français](docs/i18n/fr.md) · [Español](docs/i18n/es.md) ·
[Português](docs/i18n/pt.md) · [Русский](docs/i18n/ru.md) · [العربية](docs/i18n/ar.md)

[下载 APK](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [使用手册](docs/USAGE.md) · [构建教程](docs/TUTORIAL.md) · [通信协议](docs/PROTOCOL.md) · [项目主页](https://songyuanhong-nnn.github.io/HuiYE/)

</div>

---

## 这是什么

BatteryLink 把「看电量」做成一张实时拓扑图：

- **本机**永远置顶、渐变高亮，一眼定位自己在哪
- **直连设备**（蓝牙 / 局域网）展示完整信息：电量、充电、型号、系统、信号、WiFi/蓝牙状态
- **间接设备**（平板通过蓝牙连的手表）由中继转发，简略展示，不冒充直连
- 已配对设备可被**远程控制**：刷新、开 WiFi/蓝牙面板、手电筒、震动、音量，甚至关闭对端程序
- **程序块**把「条件 → 动作」沉淀成自动化规则
- 应用内直接**检查 GitHub Release、下载 APK 并调起安装**

## 功能一览

| 模块 | 能力 |
|---|---|
| 发现与配对 | BLE 广播扫描 + LAN UDP 心跳；**双向确认配对**，被匹配设备必须点「同意」 |
| 电量读取 | 广播帧直读、GATT 状态通知、标准电池服务 0x180F、LAN 心跳四路合一 |
| 低功耗 | 扫描 10s / 停 20s、广播 LOW_POWER、心跳 5–600s 可调、状态变化即时上报 |
| 拓扑展示 | 本机 / 直连 / 间接三级；列表与网格双视图；链路拓扑条 |
| 远程控制 | WiFi 面板、蓝牙面板、手电筒、震动、音量、唤醒、通知、关闭对端程序 |
| 程序块 | 电量低于 / 上线 / 离线 / 开始充电 / 每日定时 → 8 类动作，5 分钟冷却 |
| 提醒 | 每设备独立电量阈值，弹窗 + 高优先级通知，3% 迟滞防抖 |
| 定时 | 每天定时开启 / 关闭监听，重启自动恢复 |
| 更新 | 启动静默检查 + 设置页手动检查，应用内下载并安装 |
| 身份 | 稳定设备号（`BL-XXXXXXXXXX`）持久化，本机与对端均可自定义名称 |

## 快速开始

1. 从 [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) 下载 `BatteryLink-v2.3.0.apk`，或在应用内「设置 → 在线更新」直接下载安装。
2. 两台及以上 Android 设备安装后打开，授予蓝牙与通知权限。
3. 对端出现在列表后，点开详情 →「请求配对」，**对端会弹窗，需其本人点「同意」**。
4. 需要自动化时，到「程序块」新建规则。

> 系统要求：Android 8.0（API 26）及以上，支持 BLE 外设广播。

## 界面

| 启动 | 主页 | 程序块 | 设置 |
|---|---|---|---|
| ![](docs/screenshot-splash.jpg) | ![](docs/screenshot-home.jpg) | ![](docs/screenshot-rule.jpg) | ![](docs/screenshot-settings.jpg) |

## 通信设计（速览）

```
BLE 广播（10 字节，无需连接）
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

GATT 自定义服务 0xFB00
  FB01 META    read/notify  JSON 元数据 + peers[]
  FB02 STATUS  read/notify  电量/充电/省电
  FB03 CONTROL write        JSON 指令
  FB04 EVENT   notify       指令回执

LAN（UDP 9876，热点 / 同网段）
  announce / query / cmd / reply，JSON，magic=BLNK
```

完整报文、指令表与安全模型见 [docs/PROTOCOL.md](docs/PROTOCOL.md)。

## 关于手环电量的说明

小米手环等穿戴设备**无法**被本应用直接读取电量，原因有三层，且都不是实现疏漏：

1. **无第三方运行环境**：手环不能安装 APK，也无法运行 `desktop_agent.py`，因此不存在「对端主动上报」这条路径。
2. **私有协议 + 厂商鉴权**：手环的 BLE 服务使用非标准 UUID，读写前需厂商 App 下发的会话密钥（小米运动健康 / Zepp 内完成配对与鉴权），第三方应用无法复现。
3. **不暴露标准电池服务**：多数手环不广播 `0x180F` Battery Service，也不在广播包里携带电量字段，因此既无法广播直读，也无法 GATT 读取。

**能做的**：当手环通过手机/平板连接，且该手机/平板运行 BatteryLink 并作为中继时，手环会以「经 XX 接入」出现；若中继设备本身能从系统 API 拿到手环电量（部分厂商开放了私有接口），该数值会被一并转发。此时电量来源标注为「中继设备上报」，非直读。

## 接入边界（平台事实，非实现取舍）

| 设备 | 结论 |
|---|---|
| Android 8+ 手机 / 平板 | ✅ 直接安装，互为查看端与被看端 |
| 笔记本 / 台式机 | ⚠️ 无法装 APK；运行 `companion/desktop_agent.py` 走局域网通道 |
| 小米手环等穿戴 | ❌ 见上一节，无法直读电量 |
| 鸿蒙 NEXT | ❌ 不兼容 Android APK，只能作为 LAN 上报方 |
| Wi-Fi / 蓝牙开关 | ⚠️ Android 10+ 禁止应用直接开关 Wi-Fi，13+ 禁止开关蓝牙；改为打开对端系统面板 |
| 后台拉起界面 | ⚠️ 受系统限制，失败时降级为高优先级通知 |

## 构建

```bash
# 需要 JDK 17+，Gradle wrapper 已内置
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

- compileSdk / targetSdk 34，minSdk 26，AGP 8.2.2，Kotlin 1.9.22
- 正式签名：`keystore/batterylink.jks`（不入库）。缺失时 release 自动回退 debug 签名

分步教程见 [docs/TUTORIAL.md](docs/TUTORIAL.md)。

## 项目结构

```
BatteryLink/
├── app/src/main/java/com/batterylink/app/
│   ├── core/        BleProtocol · NodeIdentity · KnownDeviceStore · DeviceRepository
│   │                AlertCenter · RuleEngine · UpdateChecker · ApkUpdater
│   ├── ble/         BleScanner · BleConnector · BlePeripheral
│   ├── net/         LanTransport（UDP 发现/心跳/指令/peers）
│   ├── control/     RemoteControl（配对确认 + WiFi/蓝牙/手电/震动/音量/关闭）
│   ├── service/     MonitorService（前台服务）· ScheduleReceiver（定时）
│   ├── ui/          Splash · DeviceList · DeviceDetail · Rules · Settings
│   └── model/       DeviceInfo · Rule
├── companion/desktop_agent.py   笔记本接入端
├── docs/                        封面、截屏、教程、协议、多语言文档
└── keystore/                    签名（本地保留，.gitignore）
```

## 在线更新机制

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → tag_name 与本地 versionName 语义化比较
  → 取 assets 中首个 .apk 的 browser_download_url
  → 下载到应用私有目录（external-files/updates）
  → FileProvider 授权 → 系统安装器覆盖安装
```

发布新版本时，只需在 GitHub 创建 Release，**标签形如 `v2.3.0`**，并上传 `BatteryLink-v2.3.0.apk`。

## 作者

**Made by Banana** · 宋沅鸿 · 江苏淮安

- GitHub：<https://github.com/Songyuanhong-nnn>
- 项目主页：<https://songyuanhong-nnn.github.io/HuiYE/>
- 问题与建议：请开 Issue，附设备型号与 Android 版本

## 许可

MIT License，见 [LICENSE](LICENSE)。
