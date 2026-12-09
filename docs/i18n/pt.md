# BatteryLink

<div align="center">

<img src="../../docs/banner.jpg" alt="BatteryLink" width="100%" />

**Veja a bateria e a topologia de todos os seus dispositivos a partir de qualquer Android — e controle-os remotamente.**
Advertising BLE primeiro, LAN/roteador como alternativa. Com relés, regras automáticas e atualizações no app.

[![Release](https://img.shields.io/github/v/release/Songyuanhong-nnn/BatteryLink?color=0E7C74&label=release)](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-2BC0AE)](https://developer.android.com)
[![License](https://img.shields.io/badge/license-MIT-FFC53D)](LICENSE)

**Idiomas:**
[简体中文](../README.md) · [English](../README.en.md) · [日本語](../README.ja.md) · [한국어](../README.ko.md) ·
[Deutsch](de.md) · [Français](fr.md) · [Español](es.md) · **Português** ·
[Русский](ru.md) · [العربية](ar.md)

[Baixar APK](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) · [Guia](USAGE.md) · [Compilação](TUTORIAL.md) · [Protocolo](PROTOCOL.md)

</div>

---

## O que é

O BatteryLink transforma «ver a bateria» num mapa de topologia em tempo real:

- **O seu dispositivo** fica fixo no topo, destacado com gradiente
- **Dispositivos diretos** (BLE/LAN): bateria, carga, modelo, SO, RSSI, estado Wi-Fi/Bluetooth
- **Dispositivos retransmitidos** (um relógio ligado ao tablet) aparecem como «via Tablet» com dados básicos — nunca fingem ser diretos
- Dispositivos emparelhados podem ser **controlados remotamente**: atualizar, painéis Wi-Fi/Bluetooth, lanterna, vibração, volume, encerrar o app
- **Blocos de regras** transformam «condição → ação» em automação
- **Atualizações no app** consultam o GitHub Releases, baixam o APK e abrem o instalador

## Funcionalidades

| Área | Capacidade |
|---|---|
| Descoberta e emparelhamento | Varredura BLE + heartbeat UDP LAN; **confirmação mútua** — o destino precisa aceitar |
| Fontes de bateria | Payload de advertising, notificação GATT, Battery Service 0x180F, heartbeat LAN |
| Energia | Varredura 10 s / pausa 20 s, advertising LOW_POWER, heartbeat 5–600 s, envio imediato em mudanças |
| Topologia | Próprio / direto / retransmitido, vistas lista e grade, barra de topologia |
| Controlo remoto | Painel Wi-Fi, painel Bluetooth, lanterna, vibração, volume, despertar, notificação, encerrar o app |
| Regras | Bateria baixa / online / offline / início de carga / hora diária → 8 ações, espera de 5 min |
| Alertas | Limite por dispositivo, diálogo + notificação prioritária, histerese de 3 % |
| Agendamento | Início/paragem diária da escuta, restaurado após reiniciar |
| Atualizações | Verificação silenciosa ao iniciar + manual, download e instalação no app |
| Identidade | ID estável (`BL-XXXXXXXXXX`), nomes personalizáveis |

## Início rápido

1. Baixe `BatteryLink-v2.2.0.apk` em [Releases](https://github.com/Songyuanhong-nnn/BatteryLink/releases/latest) ou atualize em **Definições → Atualização**.
2. Instale em dois ou mais Android e conceda permissões de Bluetooth e notificações.
3. Quando um par aparecer, abra a ficha → **Pedir emparelhamento**. **O dispositivo destino mostra um diálogo e precisa aceitar.**
4. Para automatizar, crie uma regra no separador **Regras**.

> Requisitos: Android 8.0 (API 26)+ com suporte a BLE periférico.

## Ecrãs

| Arranque | Principal | Regras | Definições |
|---|---|---|---|
| ![](../../docs/screenshot-splash.jpg) | ![](../../docs/screenshot-home.jpg) | ![](../../docs/screenshot-rule.jpg) | ![](../../docs/screenshot-settings.jpg) |

## Protocolo

```
Advertising BLE (10 bytes, sem ligação)
  'B' | ver=2 | type | battery | charging | powerSave | nodeHash(4)

Serviço GATT 0xFB00
  FB01 META    read/notify  metadados JSON + peers[]
  FB02 STATUS  read/notify  bateria / carga / poupança
  FB03 CONTROL write        comando JSON
  FB04 EVENT   notify       recibo do comando

LAN (UDP 9876, hotspot ou mesma sub-rede)
  announce / query / cmd / reply, JSON, magic=BLNK
```

Detalhes: [PROTOCOL.md](PROTOCOL.md).

## Porque as pulseiras não podem ser lidas

Pulseiras como a Mi Band **não** permitem leitura direta da bateria. Três motivos independentes, nenhum é falha de implementação:

1. **Sem ambiente de terceiros** — a pulseira não instala APK nem executa `desktop_agent.py`; o caminho «o par reporta-se a si mesmo» não existe.
2. **Protocolo privado + autenticação do fabricante** — os serviços GATT usam UUID não padrão e exigem chave de sessão emitida pela app do fabricante (Mi Fitness / Zepp). Irreproduzível por terceiros.
3. **Sem Battery Service padrão** — a maioria não anuncia `0x180F` nem inclui campo de bateria no advertising. Nem leitura de advertising nem GATT funcionam.

**O que funciona**: se a pulseira estiver ligada a um telefone/tablet com BatteryLink como relé, aparece como «via <principal>». Se o principal obtiver o nível por API do fabricante, o valor é reencaminhado e marcado como **«relato de relé»** — explicitamente não é leitura direta.

## Limites (factos da plataforma)

| Dispositivo | Veredicto |
|---|---|
| Android 8+ telefone/tablet | ✅ Instalação direta, visibilidade mútua |
| Portátil/desktop | ⚠️ Sem APK; `companion/desktop_agent.py` por LAN |
| Mi Band e similares | ❌ Ver acima, leitura direta impossível |
| HarmonyOS NEXT | ❌ Não executa APK Android; apenas repórter LAN |
| Interruptor Wi-Fi/Bluetooth | ⚠️ Desde Android 10 (Wi-Fi) e 13 (Bluetooth) não é possível alternar diretamente; abre o painel do sistema |
| UI em segundo plano | ⚠️ Restringido pelo SO; recorre a notificação prioritária |

## Compilação

```bash
# Requer JDK 17+; wrapper do Gradle incluído
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- compileSdk / targetSdk 34, minSdk 26, AGP 8.2.2, Kotlin 1.9.22
- Assinatura: `keystore/batterylink.jks` (fora do repositório). Se faltar, usa a chave debug.

Guia passo a passo: [TUTORIAL.md](TUTORIAL.md).

## Fluxo de atualização

```
GET https://api.github.com/repos/Songyuanhong-nnn/BatteryLink/releases/latest
  → comparação semântica de tag_name com versionName
  → primeiro .apk dos assets
  → download para a pasta privada da app
  → permissão FileProvider → instalador do sistema
```

Para publicar: crie uma Release com etiqueta `v2.3.0` e anexe `BatteryLink-v2.3.0.apk`.

## Autor

**Made by Banana** — Songyuanhong, Huai'an, Jiangsu, China

- GitHub: <https://github.com/Songyuanhong-nnn>
- Site do projeto: <https://songyuanhong-nnn.github.io/HuiYE/>

## Licença

MIT, ver [LICENSE](../../LICENSE).
