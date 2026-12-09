# 构建与发布教程

> 从零环境到 GitHub Release，再到应用内自动更新链路。Made by Banana。

---

## 1. 环境要求

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | 17 – 21 | AGP 8.2 要求 17+；JDK 25 运行 Gradle 会失败 |
| Android SDK | Platform 34 + Build-Tools 34 | 缺失时 AGP 会自动下载（需接受许可） |
| Gradle | 8.4（wrapper 已内置） | 直接 `./gradlew` 即可 |
| 磁盘 | ≥ 2 GB | 依赖缓存 |

检查：

```bash
java -version
echo $ANDROID_HOME      # 未设置则写 local.properties: sdk.dir=...
```

`local.properties`（不入库）：

```properties
sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
```

---

## 2. 构建

```bash
git clone https://github.com/Songyuanhong-nnn/BatteryLink.git
cd BatteryLink

./gradlew :app:assembleDebug      # 调试包
./gradlew :app:assembleRelease    # 发布包（R8 + 资源收缩）
```

产物：

```
app/build/outputs/apk/debug/app-debug.apk      # 约 16 MB
app/build/outputs/apk/release/app-release.apk  # 约 1.6 MB
```

Windows 用 `gradlew.bat`；Android Studio 直接 `Build → Build APK(s)`。

---

## 3. 签名

发布包必须用固定 keystore 签名，否则用户无法覆盖升级。

```bash
mkdir -p keystore
keytool -genkeypair -v \
  -keystore keystore/batterylink.jks \
  -alias batterylink \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass batterylink -keypass batterylink \
  -dname "CN=Banana, OU=BatteryLink, O=Banana, L=Huaian, ST=Jiangsu, C=CN"
```

`app/build.gradle.kts` 已配置：

```kotlin
signingConfigs.create("release") {
    storeFile = file("../keystore/batterylink.jks")
    storePassword = System.getenv("BL_KEYSTORE_PWD") ?: "batterylink"
    keyAlias = System.getenv("BL_KEY_ALIAS") ?: "batterylink"
    keyPassword = System.getenv("BL_KEY_PWD") ?: "batterylink"
}
```

验证签名：

```bash
$ANDROID_HOME/build-tools/34.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

> **keystore 不入库**（.gitignore 已排除）。丢失后无法覆盖升级，只能卸载重装。

---

## 4. 版本号

`app/build.gradle.kts`：

```kotlin
versionCode = 3          // 每发一次必须 +1
versionName = "2.1.0"    // 展示与更新比较用
```

更新检查按 `versionName` 做语义化比较（`2.1.10 > 2.1.9`）。

---

## 5. 发布到 GitHub Release

1. 本地打标签并推送：

```bash
git tag v2.1.0
git push origin v2.1.0
```

2. 网页端：Repository → Releases → **Draft a new release**
   - Tag：`v2.1.0`
   - Title：`BatteryLink v2.1.0`
   - 说明：粘贴 `docs/RELEASE_NOTES_v2.1.0.md`
   - 附件：上传 `BatteryLink-v2.1.0.apk`
3. 发布。

或用 API（需有 `repo` 权限的 token）：

```bash
TAG=v2.1.0
curl -X POST -H "Authorization: token $GH_TOKEN" \
  https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases \
  -d "{\"tag_name\":\"$TAG\",\"name\":\"BatteryLink $TAG\",\"body\":\"$(cat docs/RELEASE_NOTES_v2.1.0.md)\"}"

# 上传 APK（先取 upload_url）
curl -X POST -H "Authorization: token $GH_TOKEN" \
  -H "Content-Type: application/vnd.android.package-archive" \
  --data-binary @BatteryLink-v2.1.0.apk \
  "https://uploads.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/<id>/assets?name=BatteryLink-$TAG.apk"
```

---

## 6. 应用内更新是怎么工作的

```
设置页 / 启动 24h 静默检查
        │
        ▼
GET /repos/Songyuanhong-nnn/BatteryLink/releases/latest
        │  tag_name, body, assets[].browser_download_url
        ▼
versionName 语义化比较 → hasUpdate
        │
        ▼
下载 APK → external-files/updates/xxx.apk（带进度）
        │
        ▼
FileProvider 授权 → ACTION_VIEW(application/vnd.android.package-archive)
        │
        ▼
系统安装器覆盖安装（签名一致）
```

代码位置：

| 环节 | 文件 |
|---|---|
| 版本查询 | `core/UpdateChecker.kt` |
| 下载与安装 | `core/ApkUpdater.kt` |
| 启动静默检查 | `core/DeviceRepository.autoCheckUpdate()` → `MainActivity` |
| UI | `ui/SettingsScreen.kt`（检查 / 下载并安装 / 进度） |
| 权限 | `REQUEST_INSTALL_PACKAGES` + `FileProvider`（manifest） |

发布新版本时**只需保证**：

1. `versionName` 比上一版大
2. Release 标签以 `v` 开头（`v2.2.0`）
3. Release 附件名以 `.apk` 结尾（应用取第一个 .apk）

---

## 7. 目录与产物清单

```
BatteryLink/
├── app/                     源码
├── companion/               桌面端上报脚本
├── docs/                    banner、截图、教程、协议、发行说明
├── keystore/                签名（本地，不入库）
├── BatteryLink-v2.1.0.apk   待上传的发布包
├── README.md
└── LICENSE
```

---

## 8. 排错

| 报错 | 处理 |
|---|---|
| `Failed to find target android-34` | 安装 Platform 34，或在 SDK Manager 接受许可 |
| `Unsupported class file major version` | Gradle 用了 JDK 25；切换到 JDK 17/21 |
| `schannel: CRYPT_E_NO_REVOCATION_CHECK` | 公司网络吊销检查失败：`git -c http.schannelCheckRevoke=false push` |
| Release 构建被 lint 拦截 | 查看 `app/build/reports/lint-results-release.html`，按提示修正资源或清单 |
| 安装提示"应用未安装" | 签名不一致或 versionCode 回退；卸载旧版后重装 |
