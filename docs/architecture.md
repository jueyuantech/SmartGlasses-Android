**English** | [简体中文](zh-CN/architecture.md)

# Architecture

This document explains the project's module breakdown, layering, initialization sequence, and the differences between the two device types, H3 and H6.

## 1. Layering Overview

The project is divided into three layers, bottom-up:

| Layer | Module | Notes |
| --- | --- | --- |
| Low-level device SDK | `VenusSDK` (`com.jueyuantech.venussdk`) | Glasses-side SPP link, handshake, system commands, display, files, notifications, etc. |
| Device-layer business protocol | Module `:floatair-device` (`com.jytekai.floatair.device`) | Business protocol layered on top of VenusSDK that **interoperates with the device-side firmware**; **protocol changes must stay in sync on both ends**, see [floatair-device](floatair-device.md) |
| Sample App | Module `:app` (`com.jueyuantech.glasses`) | `DeviceManager` centrally manages devices; `scene/*` scenes call device capabilities |

```
┌────────────────────────────────────────────────────────────┐
│ app: HomeActivity / HomeService / scene.* / amap / stt ...  │
│      └── DeviceManager (device management facade, singleton) │
│            └── IDeviceManagerImpl                            │
│                 ├── H3DeviceManagerImpl                      │
│                 └── H6DeviceManagerImpl ── H6ClientProvider  │
├────────────────────────────────────────────────────────────┤
│ floatair-device: FADeviceApiV3 / FAExt*Client / biz protocol │
├────────────────────────────────────────────────────────────┤
│ VenusSDK (aar): SPP link / system / display / files          │
└────────────────────────────────────────────────────────────┘
```

## 2. Modules and Package Structure

### 2.1 `floatair-device`

```
com.jytekai.floatair.device
├── api/          FADeviceApiV3(+Impl)、FloatairApp、FloatairAppCallback、FloatairAppHandle、FloatairRequestCallback
├── core/         FASystemRawClient、FASystemIndListener、FAErrorCodes、FAFileTypeDirs
│   └── runtime/  FAH6Runtime、FAH6AppRegistry、FARuntimeState、FASdkBridge、FAVenusSdkBridge
│       └── biz/  FABizCodec、FABizEnvelope、FABizPayload、FABizConstants、FABizSessionManager/Callback
├── ext/          FAExtRawClient、FAExtAppClient、FAAppTransport
│   ├── assistant/ gallery/ minutes/ nav/ prompter/ translate/  ExtClient per scene
└── log/          FALog
```

### 2.2 `app`

```
com.jueyuantech.glasses
├── MyApplication.java / HomeActivity.java / HomeService.java / SplashActivity.java / Scan2Activity.java
├── device/       DeviceManager、IDeviceManagerImpl、H3DeviceManagerImpl、H6DeviceManagerImpl、DeviceConnectionStage、H6ClientProvider
├── scene/        business scenes
│   ├── assistant/    AI voice assistant (Controller / SceneStore / Session)
│   ├── speech/       shared speech engine (capture / process / config / session)
│   ├── sttcore/      transcription/translation core scene
│   ├── minutes/      minutes
│   ├── prompter/     prompter (Pro)
│   ├── ota/          firmware upgrade (three sets of Service / Activity)
│   ├── translate/ transcribe/   translation / transcription pages
│   └── audio/        audio capture test from the device
├── amap/         navigation (includes roadnet / sync subpackages: standard and enhanced sync)
├── stt/          speech recognition worker threads (SttWorker / PrompterFollowWorker)
├── net/ db/ login/ permission/ util/ common/ adapter/ bean/ eng/   infrastructure
└── ...
```

`com.jueyuantech.glasses.stt` **is still in use** and is not a deprecated directory. At minimum, the following direct dependency entry points exist:

- `MyApplication.initApp()` initializes `SttWorker` and `PrompterFollowWorker`
- `DBWorker` subscribes to `SttWorker`
- The legacy `PrompterActivity` still uses `PrompterFollowWorker`
- `DeviceManager` stops `PrompterFollowWorker` when the device disconnects

## 3. Initialization Sequence

The entry point is [MyApplication](../app/src/main/java/com/jueyuantech/glasses/MyApplication.java); `UserManager`, `SttWorker`, `PrompterFollowWorker`, `DBWorker`, etc. are initialized before any scene uses them:

```
MyApplication.onCreate()
  ├─ AutoSize adaptation strategy (no proportional scaling on large screens >= 600dp)
  ├─ MMKV.initialize()
  ├─ applyNightMode()
  ├─ AssistantController.init() / AssistantSceneStore.init()
  └─ if (agreement accepted) initApp()
        ├─ initExternalFilesDir()                 // VenusImage / VenusOTA / VenusFTP / VenusMock
        ├─ VNSDK.init(context, VNOptions)
        ├─ DeviceManager.init(context)
        ├─ UserManager.init() / SttWorker.init() / PrompterFollowWorker.init() / DBWorker.init()
        ├─ NotificationPushManager.init()
        └─ startForegroundService(HomeService)
```

For initialization details and dependency setup, see the [SDK Integration Guide](sdk-integration.md).

## 4. Device Management Abstraction

- `DeviceManager`: the outward-facing facade (singleton); every scene in the App operates the device through it.
- `IDeviceManagerImpl`: the device management implementation interface, split by model:
  - `H3DeviceManagerImpl` (`DEVICE_MODEL_H3 = 0`)
  - `H6DeviceManagerImpl` (`DEVICE_MODEL_H6 = 1`, which works with `H6ClientProvider` to provide the in-app business protocol client for H6)
- `DeviceConnectionStage`: connection stage state.
- Model constants are defined in [Constants](../app/src/main/java/com/jueyuantech/glasses/common/Constants.java#L141-L144): `DEVICE_MODEL_UNKNOWN = -1` / `H3 = 0` / `H6 = 1`, defaulting to H6.

For binding, connection, reconnection, and listeners, see [Device Management](device-management.md); for capability requests, see [Device Capabilities - H3](device-api-h3.md) and [Device Capabilities - H6](device-api-h6.md).

## 5. Scene Layer

Each scene appears on the `app` side as an "Activity/Service + Store/Controller" and corresponds to one `ext/*ExtClient` on the `floatair-device` side:

| Scene | app side | Protocol side |
| --- | --- | --- |
| AI voice assistant | `scene/assistant`, `scene/sttcore` | `ext/assistant/AssistantExtClient` |
| Navigation | `amap`, `amap/sync` | `ext/nav/NavExtClient` |
| Prompter | `scene/prompter` | `ext/prompter/PrompterExtClient` |
| Transcription / Translation | `scene/transcribe`, `scene/translate`, `scene/speech` | `ext/translate/TranscribeExtClient`, `TranslateExtClient` |
| Minutes | `scene/minutes` | `ext/minutes/MinutesExtClient` |
| Gallery | `GalleryActivity` | `ext/gallery/GalleryExtClient` |

For scene details, see the corresponding documents under `docs/scenes/`.

## 6. H3 vs. H6 Differences

| Dimension | H3 | H6 |
| --- | --- | --- |
| Model constant | `DEVICE_MODEL_H3 = 0` | `DEVICE_MODEL_H6 = 1` |
| Management implementation | `H3DeviceManagerImpl` | `H6DeviceManagerImpl` + `H6ClientProvider` |
| In-app business protocol | None | Supported (`floatair-device` biz protocol, msgpack) |
| Firmware upgrade (OTA) | Directly upgrade the glasses | Directly upgrade the glasses (firmware 2.0+) / upgrade the glasses via the case / upgrade the case itself |
| Other | — | Supports in-app always-on display and magnetic accessory status reporting |

When the device model is unrecognized, `DEVICE_MODEL_UNKNOWN = -1`. At runtime, the corresponding implementation is selected based on the device actually connected.
