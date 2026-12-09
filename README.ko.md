# BatteryLink

<div align="center">

<img src="docs/banner.jpg" alt="BatteryLink" width="100%" />

**어느 Android 기기에서든 모든 기기의 배터리 잔량과 연결 토폴로지를 확인하고 원격 제어하세요.**
BLE 광고 우선, LAN/핫스팟 자동 대체. 중계 기기, 규칙 자동화, 앱 내 업데이트 지원.

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**언어 / Languages:**
[简体中文](README.md) · [English](README.en.md) · [日本語](README.ja.md) · **한국어** ·
[Deutsch](docs/i18n/de.md) · [Français](docs/i18n/fr.md) · [Español](docs/i18n/es.md) ·
[Português](docs/i18n/pt.md) · [Русский](docs/i18n/ru.md) · [العربية](docs/i18n/ar.md)

[APK 다운로드](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [사용법](docs/USAGE.md) · [빌드 안내](docs/TUTORIAL.md) · [프로토콜](docs/PROTOCOL.md)

</div>

---

## 개요

BatteryLink는 "배터리 확인"을 실시간 토폴로지 지도로 바꿉니다.

- **내 기기**는 항상 맨 위에 고정되고 그라데이션으로 강조되어 한눈에 위치를 알 수 있습니다
- **직접 연결 기기**(BLE/LAN)는 잔량, 충전, 모델, OS, 신호 세기, Wi-Fi/블루투스 상태를 모두 표시
- **중계 기기**(태블릿에 연결된 워치 등)는 "태블릿 경유"로 표시되고 기본 정보만 제공 — 직접 연결로 오인되지 않습니다
- 페어링된 기기는 **원격 제어** 가능: 새로고침, Wi-Fi/블루투스 패널, 손전등, 진동, 볼륨, 앱 종료
- **규칙 블록**으로 "조건 → 동작"을 자동화
- **앱 내 업데이트**로 GitHub Releases 확인 후 APK 다운로드 및 설치 프로그램 실행

## 기능

| 항목 | 내용 |
|---|---|
| 검색과 페어링 | BLE 광고 스캔 + LAN UDP 하트비트. **양방향 확인** — 대상 기기가 "동의"를 눌러야 함 |
| 배터리 소스 | 광고 패킷, GATT 알림, 표준 배터리 서비스 0x180F, LAN 하트비트 4경로 |
| 전력 관리 | 10초 스캔/20초 정지, LOW_POWER 광고, 하트비트 5–600초, 변화 시 즉시 전송 |
| 토폴로지 | 내 기기/직접/중계 3단계, 목록·그리드 보기, 토폴로지 바 |
| 원격 제어 | Wi-Fi 패널, 블루투스 패널, 손전등, 진동, 볼륨, 화면 깨우기, 알림, 상대 앱 종료 |
| 규칙 | 배터리 부족/온라인/오프라인/충전 시작/매일 시각 → 8가지 동작, 5분 쿨다운 |
| 알림 | 기기별 임계값, 대화상자 + 고우선순위 알림, 3% 히스테리시스 |
| 예약 | 매일 감시 시작/종료, 재부팅 후 자동 복원 |
| 업데이트 | 시작 시 자동 확인 + 수동 확인, 앱 내 다운로드·설치 |
| 식별 | 안정적인 기기 ID(`BL-XXXXXXXXXX`), 내 기기와 상대 모두 이름 변경 가능 |

## 빠른 시작

1. [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)에서 `BatteryLink-v2.3.0.apk`를 받거나, 앱 내 **설정 → 업데이트**에서 바로 설치하세요.
2. Android 기기 2대 이상에 설치하고 블루투스·알림 권한을 허용합니다.
3. 상대 기기가 목록에 나타나면 상세 화면 → **페어링 요청**. **상대 기기에 대화상자가 뜨고, 본인이 "동의"를 눌러야 합니다.**
4. 자동화가 필요하면 **규칙** 탭에서 만드세요.

> 요구 사항: Android 8.0(API 26) 이상, BLE 주변기기 지원.

## 화면

| 시작 | 홈 | 규칙 | 설정 |
|---|---|---|---|
| ![](docs/screenshot-splash.jpg) | ![](docs/screenshot-home.jpg) | ![](docs/screenshot-rule.jpg) | ![](docs/screenshot-settings.jpg) |

## 프로토콜 요약

```
BLE 광고 (10바이트, 연결 불필요)
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

GATT 사용자 서비스 0xFB00
  FB01 META    read/notify  JSON 메타데이터 + peers[]
  FB02 STATUS  read/notify  잔량/충전/절전
  FB03 CONTROL write        JSON 명령
  FB04 EVENT   notify       명령 응답

LAN (UDP 9876, 핫스팟 또는 동일 서브넷)
  announce / query / cmd / reply, JSON, magic=BLNK
```

자세한 내용은 [docs/PROTOCOL.md](docs/PROTOCOL.md).

## 웨어러블 배터리를 읽을 수 없는 이유

Mi Band 같은 웨어러블은 이 앱에서 **직접 배터리를 읽을 수 없습니다**. 세 가지 이유가 있으며 모두 구현 누락이 아닙니다.

1. **서드파티 실행 환경 없음** — 밴드는 APK를 설치할 수 없고 `desktop_agent.py`도 실행할 수 없어 "상대가 스스로 보고"하는 경로가 없습니다.
2. **사설 프로토콜 + 벤더 인증** — 밴드의 GATT 서비스는 비표준 UUID를 사용하며, 읽기/쓰기에는 벤더 앱(Mi Fitness/Zepp)이 발급하는 세션 키가 필요합니다. 서드파티 앱이 재현할 수 없습니다.
3. **표준 배터리 서비스 미노출** — 대부분의 밴드는 `0x180F`를 광고하지 않고 광고 패킷에 배터리 필드도 넣지 않습니다. 따라서 광고 읽기도 GATT 읽기도 불가능합니다.

**가능한 것**: 밴드가 스마트폰/태블릿에 연결되어 있고 그 기기가 BatteryLink를 중계로 실행 중이면 밴드는 "~ 경유"로 표시됩니다. 상위 기기가 벤더 API로 잔량을 얻을 수 있으면 그 값이 전달되며 "중계 보고"로 명시됩니다(직접 읽기 아님).

## 제약 (플랫폼 사실)

| 기기 | 결론 |
|---|---|
| Android 8+ 폰/태블릿 | ✅ 직접 설치, 상호 조회 가능 |
| 노트북/데스크톱 | ⚠️ APK 불가. `companion/desktop_agent.py`를 LAN으로 실행 |
| Mi Band 등 웨어러블 | ❌ 위 항목 참조, 직접 읽기 불가 |
| HarmonyOS NEXT | ❌ Android APK 미지원, LAN 리포터만 가능 |
| Wi-Fi/블루투스 토글 | ⚠️ Android 10부터 Wi-Fi, 13부터 블루투스 직접 전환 불가. 시스템 패널을 엽니다 |
| 백그라운드 화면 실행 | ⚠️ OS 제한, 실패 시 고우선순위 알림으로 대체 |

## 빌드

```bash
# JDK 17+ 필요, Gradle wrapper 포함
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- compileSdk / targetSdk 34, minSdk 26, AGP 8.2.2, Kotlin 1.9.22
- 서명: `keystore/batterylink.jks` (Git 제외). 없으면 debug 서명으로 대체

자세한 절차는 [docs/TUTORIAL.md](docs/TUTORIAL.md).

## 업데이트 흐름

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → tag_name 과 versionName 의미 비교
  → assets 의 첫 .apk 선택
  → 앱 전용 디렉터리에 다운로드
  → FileProvider 권한 → 시스템 설치 프로그램
```

새 버전은 `v2.3.0` 같은 태그로 Release를 만들고 `BatteryLink-v2.3.0.apk`를 첨부하면 됩니다.

## 작성자

**Made by Banana** — Songyuanhong (중국 장쑤성 화이안)

- GitHub: <https://github.com/Songyuanhong-nnn>
- 프로젝트 사이트: <https://songyuanhong-nnn.github.io/HuiYE/>

## 라이선스

MIT License. [LICENSE](LICENSE) 참고.
