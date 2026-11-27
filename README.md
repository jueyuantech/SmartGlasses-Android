**English** | [简体中文](./README.zh-CN.md)

# SmartGlasses-Android

A developer-facing Android integration sample for smart glasses. It demonstrates how to use the SDK for **device onboarding** and **device management**, as well as scene integrations such as **navigation / translation / transcription / meeting minutes / prompter / AI voice assistant**.

> Repository: `https://github.com/jueyuantech/SmartGlasses-Android`
>
> This repository is a teaching and integration sample, not a production app. Some capabilities depend on third-party cloud services (AMap, iFlytek Spark, Alibaba Cloud Bailian, etc.), so you must apply for your own keys before running. See [Getting Started](docs/getting-started.md). These third-party services are used only to demonstrate the integration flow and the resulting behavior; you may replace them with other similar services.

## Features

| Scene | Description | Docs |
| --- | --- | --- |
| Device management | Scan & bind, connect and auto-reconnect, device info, device config, status changes | [Device Management](docs/device-management.md) |
| AI voice assistant | Voice / text input, continuous conversation, supports `push2talk` and `tap2talk` | [AI Voice Assistant](docs/scenes/assistant.md) |
| Navigation | Based on AMap, supports standard navigation and enhanced mini-map | [Navigation](docs/scenes/navigation.md) |
| Real-time transcription | Convert speech to text in real time and mirror it to the glasses | [Transcribe / Translate](docs/scenes/transcribe-translate.md) |
| Real-time translation | Two-way translation, with source / translation display modes | [Transcribe / Translate](docs/scenes/transcribe-translate.md) |
| Meeting minutes | Recording + transcription + share / export | [Minutes](docs/scenes/minutes.md) |
| Prompter | Dynamic start position, font size / speed / highlight-line adjustment, smooth scrolling | [Prompter](docs/scenes/prompter.md) |
| Gallery | Import phone photos to the glasses and manage device-side gallery files | [Gallery](docs/scenes/gallery.md) |
| Notification push | Mirror phone notifications to the glasses | [Notification Push](docs/scenes/notification.md) |
| Screen capture | Get the real-time screen from the device (screen cast / screen mirroring) | [Screen Capture](docs/scenes/screen-cast.md) |
| Remote audio | Get PCM audio from the device | [Remote Audio](docs/scenes/remote-audio.md) |
| Direct firmware upgrade | Upgrade the glasses firmware over a direct phone-to-glasses connection | [Direct Upgrade](docs/scenes/ota-glasses-direct.md) |
| Firmware upgrade via case | Upgrade the glasses firmware through the case | [Upgrade via Case](docs/scenes/ota-glasses-via-case.md) |
| Case firmware upgrade | Upgrade the case firmware itself | [Case Upgrade](docs/scenes/ota-case.md) |

## Requirements

- Android Studio (Koala or newer recommended)
- JDK 17
- Android SDK: `compileSdk = 34`, `targetSdk = 34`, `minSdk = 26`
- Gradle is provided by the bundled wrapper; no separate installation needed

## Quick Start

```bash
git clone https://github.com/jueyuantech/SmartGlasses-Android
cd SmartGlasses-Android
```

1. Open the project in Android Studio.
2. Create `local.properties` in the **project root** (the repository ignores this file) and fill in the service keys. **A missing file makes the Gradle configuration phase fail outright.** For the field list, see [Getting Started](docs/getting-started.md).
3. Sync Gradle, then run the `app` module.

For the full steps, key applications and permission details, see [Getting Started](docs/getting-started.md).

## Project Structure

```
SmartGlasses-Android/
├── app/                 Sample app (com.jueyuantech.glasses)
│   └── src/main/
│       ├── java/com/jueyuantech/glasses/
│       │   ├── device/        Device management (DeviceManager and per-model implementations)
│       │   ├── scene/         Business scenes (assistant / minutes / prompter / ota / speech / sttcore / audio ...)
│       │   ├── amap/          Navigation
│       │   ├── stt/           Speech recognition worker threads
│       │   ├── login/ net/ db/ permission/ util/ common/   Infrastructure
│       │   └── MyApplication.java  HomeActivity.java  HomeService.java
│       └── libs/              Third-party aar/jar (including VenusSDK)
└── floatair-device/     Device-layer business protocol library (com.jytekai.floatair.device)
```

## Architecture Overview

The project is organized into three layers, bottom-up:

1. **Underlying SDK** — `VenusSDK` (`com.jueyuantech.venussdk`), responsible for the SPP link, handshake, system commands, display, files, notifications, etc.
2. **Device-layer business protocol (`:floatair-device`)** — wraps the device-side business protocol on top of VenusSDK (`FADeviceApiV3` / extension clients). **Protocol changes must be kept in sync with the device firmware.** See [floatair-device](docs/floatair-device.md).
3. **Sample app (`:app`)** — `DeviceManager` manages the device centrally; `scene/*` calls device capabilities.

For detailed module layering, initialization sequence and H3/H6 differences, see [Architecture](docs/architecture.md).

## Documentation

**Basics**

- [Getting Started](docs/getting-started.md) — environment, `local.properties`, build & run, permissions
- [Architecture](docs/architecture.md) — module layering, initialization sequence, H3/H6 differences
- [SDK Integration Guide](docs/sdk-integration.md) — dependencies, initialization, handshake
- [floatair-device](docs/floatair-device.md) — device-layer business protocol and cross-end conventions

**Device**

- [Device Management](docs/device-management.md) — scan & bind, connect and reconnect, device info, device config, status changes
- [Device Capabilities - H3](docs/device-api-h3.md) — H3 capability list
- [Device Capabilities - H6](docs/device-api-h6.md) — H6 capability list and business protocol entry points

**Scene Device Interaction** (how the app interacts with the device in each scene, for H6 / H3 respectively)

- [AI Voice Assistant](docs/scenes/assistant.md)
- [Navigation](docs/scenes/navigation.md)
- [Prompter](docs/scenes/prompter.md)
- [Transcribe / Translate](docs/scenes/transcribe-translate.md)
- [Minutes](docs/scenes/minutes.md)
- [Gallery](docs/scenes/gallery.md)
- [Notification Push](docs/scenes/notification.md)
- [Screen Capture](docs/scenes/screen-cast.md)
- [Remote Audio](docs/scenes/remote-audio.md)
- [Custom Scene Development](docs/scenes/custom-scene-development.md)

**Firmware Upgrade (OTA)** (device-critical interactions)

- [Direct Glasses Upgrade](docs/scenes/ota-glasses-direct.md)
- [Upgrade Glasses via Case](docs/scenes/ota-glasses-via-case.md)
- [Case Self-Upgrade](docs/scenes/ota-case.md)

**Other**

- [FAQ](docs/faq.md)

## Third-Party Services

The project integrates the following third-party capabilities; you must apply for the corresponding keys yourself. These services are used only to demonstrate the integration flow and the resulting behavior; you may replace them with other similar services.

- **AMap**: navigation, location (`LOCAL_PROP_AMAP_KEY`)
- **iFlytek**: speech recognition / Spark LLM (`LOCAL_PROP_SPARK40_*`)
- **Alibaba Cloud Bailian**: AI assistant conversation (`LOCAL_PROP_BAILIAN_*`)
- **Microsoft Azure Speech**: speech to text (bundled SDK)

## License

This project is open-sourced under the [MIT](LICENSE) license.
