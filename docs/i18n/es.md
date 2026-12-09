# BatteryLink

<div align="center">

<img src="../../docs/banner.jpg" alt="BatteryLink" width="100%" />

**Consulta la batería y la topología de todos tus dispositivos desde cualquier Android, y contrólalos en remoto.**
Advertising BLE primero, LAN/punto de acceso como respaldo. Con relés, reglas automáticas y actualizaciones integradas.

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**Idiomas:**
[简体中文](../README.md) · [English](../README.en.md) · [日本語](../README.ja.md) · [한국어](../README.ko.md) ·
[Deutsch](de.md) · [Français](fr.md) · **Español** ·
[Português](pt.md) · [Русский](ru.md) · [العربية](ar.md)

[Descargar APK](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [Guía](USAGE.md) · [Compilación](TUTORIAL.md) · [Protocolo](PROTOCOL.md)

</div>

---

## Qué es

BatteryLink convierte «mirar la batería» en un mapa topológico en vivo:

- **Tu dispositivo** queda fijado arriba, resaltado con degradado
- **Dispositivos directos** (BLE/LAN): batería, carga, modelo, SO, RSSI, estado Wi-Fi/Bluetooth
- **Dispositivos retransmitidos** (un reloj conectado a la tablet) aparecen como «vía Tablet» con datos básicos — nunca fingen ser directos
- Los dispositivos emparejados se pueden **controlar en remoto**: refrescar, paneles Wi-Fi/Bluetooth, linterna, vibración, volumen, cerrar la app
- Los **bloques de reglas** convierten «condición → acción» en automatización
- Las **actualizaciones integradas** consultan GitHub Releases, descargan el APK y abren el instalador

## Funciones

| Área | Capacidad |
|---|---|
| Descubrimiento y emparejamiento | Escaneo BLE + heartbeat UDP LAN; **confirmación mutua** — el dispositivo destino debe aceptar |
| Fuentes de batería | Payload de advertising, notificación GATT, Battery Service 0x180F, heartbeat LAN |
| Energía | Escaneo 10 s / pausa 20 s, advertising LOW_POWER, heartbeat 5–600 s, envío inmediato al cambiar |
| Topología | Propio / directo / retransmitido, vistas lista y cuadrícula, barra de topología |
| Control remoto | Panel Wi-Fi, panel Bluetooth, linterna, vibración, volumen, despertar, notificación, cerrar la app |
| Reglas | Batería baja / en línea / fuera de línea / inicio de carga / hora diaria → 8 acciones, espera 5 min |
| Avisos | Umbral por dispositivo, diálogo + notificación prioritaria, histéresis del 3 % |
| Programación | Inicio/parada diaria de la escucha, restaurada tras reiniciar |
| Actualizaciones | Comprobación silenciosa al iniciar + manual, descarga e instalación en la app |
| Identidad | ID estable (`BL-XXXXXXXXXX`), nombres personalizables |

## Inicio rápido

1. Descarga `BatteryLink-v2.2.0.apk` desde [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) o actualiza desde **Ajustes → Actualización**.
2. Instala en dos o más Android y concede permisos de Bluetooth y notificaciones.
3. Cuando aparezca un par, abre su ficha → **Solicitar emparejamiento**. **El dispositivo destino muestra un diálogo y debe aceptar.**
4. Para automatizar, crea una regla en la pestaña **Reglas**.

> Requisitos: Android 8.0 (API 26)+ con soporte BLE periférico.

## Pantallas

| Inicio | Principal | Reglas | Ajustes |
|---|---|---|---|
| ![](../../docs/screenshot-splash.jpg) | ![](../../docs/screenshot-home.jpg) | ![](../../docs/screenshot-rule.jpg) | ![](../../docs/screenshot-settings.jpg) |

## Protocolo

```
Advertising BLE (10 bytes, sin conexión)
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

Servicio GATT 0xFB00
  FB01 META    read/notify  metadatos JSON + peers[]
  FB02 STATUS  read/notify  batería / carga / ahorro
  FB03 CONTROL write        comando JSON
  FB04 EVENT   notify       acuse del comando

LAN (UDP 9876, punto de acceso o misma subred)
  announce / query / cmd / reply, JSON, magic=BLNK
```

Detalles: [PROTOCOL.md](PROTOCOL.md).

## Por qué las pulseras no se pueden leer

Las pulseras tipo Mi Band **no** permiten leer la batería directamente. Tres motivos independientes, ninguno es una omisión de implementación:

1. **Sin entorno de terceros** — una pulsera no instala APK ni ejecuta `desktop_agent.py`; no existe la vía «el par se reporta a sí mismo».
2. **Protocolo privado + autenticación del fabricante** — los servicios GATT usan UUID no estándar y requieren una clave de sesión emitida por la app del fabricante (Mi Fitness / Zepp). Irreproducible por terceros.
3. **Sin Battery Service estándar** — la mayoría no anuncia `0x180F` ni incluye campo de batería en el advertising. Ni lectura de advertising ni GATT funcionan.

**Lo que sí funciona**: si la pulsera está conectada a un teléfono/tablet que ejecuta BatteryLink como relé, aparece como «vía <padre>». Si el padre obtiene el nivel por API del fabricante, se reenvía y se etiqueta **«reporte de relé»** — explícitamente no es lectura directa.

## Límites (hechos de plataforma)

| Dispositivo | Veredicto |
|---|---|
| Android 8+ teléfono/tablet | ✅ Instalación directa, visibilidad mutua |
| Portátil/sobremesa | ⚠️ Sin APK; `companion/desktop_agent.py` por LAN |
| Mi Band y similares | ❌ Ver arriba, lectura directa imposible |
| HarmonyOS NEXT | ❌ No ejecuta APK de Android; solo reportero LAN |
| Interruptor Wi-Fi/Bluetooth | ⚠️ Desde Android 10 (Wi-Fi) y 13 (Bluetooth) no se puede alternar directamente; se abre el panel del sistema |
| UI en segundo plano | ⚠️ Restringido por el SO; respaldo con notificación prioritaria |

## Compilación

```bash
# Requiere JDK 17+; el wrapper de Gradle está incluido
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- compileSdk / targetSdk 34, minSdk 26, AGP 8.2.2, Kotlin 1.9.22
- Firma: `keystore/batterylink.jks` (fuera del repo). Si falta, se usa la clave debug.

Guía paso a paso: [TUTORIAL.md](TUTORIAL.md).

## Flujo de actualización

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → comparación semántica de tag_name con versionName
  → primer .apk de assets
  → descarga al directorio privado de la app
  → permiso FileProvider → instalador del sistema
```

Para publicar: crea una Release con etiqueta `v2.3.0` y adjunta `BatteryLink-v2.3.0.apk`.

## Autor

**Made by Banana** — Songyuanhong, Huai'an, Jiangsu, China

- GitHub: <https://github.com/Songyuanhong-nnn>
- Sitio del proyecto: <https://songyuanhong-nnn.github.io/HuiYE/>

## Licencia

MIT, ver [LICENSE](../../LICENSE).
