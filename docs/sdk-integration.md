**English** | [简体中文](zh-CN/sdk-integration.md)

# SDK Integration Guide

This document is the **main entry point** for device SDK integration: it explains how to integrate the SDK into the project, presents the SDK's composition, capabilities, and call entry points in a structured way, and links to topic-specific documents by subject.

## 1. Document Scope and Reading Order

This document serves as the "integration overview entry point" and covers:

- How to integrate: include the aar / module, flatDir, permissions, obfuscation (section 3);
- How to initialize and establish the main connection link (section 4);
- SDK capabilities and topic document navigation (section 5);
- Differences in H6 / H3 call entry points (section 6);
- Sample call entry index and dependency list (sections 7 and 8).

Suggested reading order:

| Order | Document | Purpose |
| --- | --- | --- |
| 1 | [Getting Started](getting-started.md) | Requirements, `local.properties`, build and run |
| 2 | Sections 2 and 3 of this document | SDK composition and integration steps |
| 3 | Section 4 of this document → [Device Management](device-management.md) | Initialization and connection, binding, reconnection |
| 4 | [Device Capabilities - H6](device-api-h6.md) → [Device Capabilities - H3](device-api-h3.md) | Call device capabilities by model |

If you only need to read the samples and do not plan to integrate it yourself, you can jump straight to [Architecture](architecture.md).

## 2. SDK Composition and Layering

The project is divided into three layers, top-down:

| Layer | Module | Package | Responsibility |
| --- | --- | --- | --- |
| Sample App | Module `:app` | `com.jueyuantech.glasses` | `DeviceManager` is the unified facade; `scene/*` scenes call device capabilities |
| Device-layer business protocol | Module `:floatair-device` | `com.jytekai.floatair.device` | Business protocol layered on top of VenusSDK that interoperates with the device-side firmware (msgpack messages); protocol changes must stay in sync on both ends |
| Low-level device SDK | aar `VenusSDK` | `com.jueyuantech.venussdk` | Glasses-side SPP link, handshake, system commands, display, files, notifications |

```
┌────────────────────────────────────────────────────────┐
│ app: HomeActivity / HomeService / scene.* / amap / stt  │
│      └── DeviceManager (facade, singleton)              │
├────────────────────────────────────────────────────────┤
│ floatair-device: FADeviceApiV3 / FAExt*Client / biz protocol │
├────────────────────────────────────────────────────────┤
│ VenusSDK (aar): SPP link / system / display / files     │
└────────────────────────────────────────────────────────┘
```

Convention: **glasses-side business links use SPP; only case-related connections and OTA use BLE**.

- For layering details and package structure, see [Architecture](architecture.md);
- For the protocol structure, public interfaces, and error codes of `:floatair-device`, see [floatair-device Device Protocol](floatair-device.md).

## 3. How to Integrate

### 3.1 Include VenusSDK (Local aar)

`VenusSDK` ships with the repository as a local aar in `app/libs/`; the actual file name is `VenusSDK_v2.0.1-master_a9213cc_release.aar`.

- `:app` includes it with `implementation` (the host provides the implementation at runtime):

  ```kotlin
  implementation(files("libs/VenusSDK_v2.0.1-master_a9213cc_release.aar"))
  ```

- `:floatair-device` includes it with `compileOnly` (compile-time reference only):

  ```kotlin
  compileOnly(files("../app/libs/VenusSDK_v2.0.1-master_a9213cc_release.aar"))
  ```

> Because `:floatair-device` references VenusSDK only via `compileOnly`, the host App must itself include the same aar via `implementation`; otherwise it fails at runtime due to missing classes.

Source: [app/build.gradle.kts](../app/build.gradle.kts#L175), [floatair-device/build.gradle.kts](../floatair-device/build.gradle.kts#L42).

### 3.2 Include :floatair-device and Its Dependencies

```kotlin
implementation(project(":floatair-device"))
```

The dependencies this module exposes (which the host must also satisfy), per [floatair-device/build.gradle.kts](../floatair-device/build.gradle.kts#L30-L42):

| Dependency | Version |
| --- | --- |
| `org.msgpack:msgpack-core` | `0.9.7` |
| `org.msgpack:jackson-dataformat-msgpack` | `0.9.7` |
| `com.fasterxml.jackson.core:jackson-databind` | `2.15.2` |
| `com.google.code.gson:gson` | `2.9.0` |

### 3.3 flatDir Configuration

The repository root [settings.gradle.kts](../settings.gradle.kts#L11-L29) declares `flatDir` in both `pluginManagement` and `dependencyResolutionManagement` to resolve local aar / jar files:

```kotlin
flatDir { dirs("app/libs") }
```

### 3.4 Permission Declarations

SDK-related permissions that must be declared in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml):

| Category | Permission | Notes |
| --- | --- | --- |
| Bluetooth | `BLUETOOTH`, `BLUETOOTH_ADMIN` | Classic Bluetooth (SPP link) |
| Bluetooth | `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` | Android 12+ Bluetooth scan / connect; `BLUETOOTH_SCAN` declares `usesPermissionFlags="neverForLocation"` |
| Location | `ACCESS_FINE_LOCATION` | Bluetooth scan (required on Android 6–11); officially recommended for Android 12 and below |
| Location | `ACCESS_COARSE_LOCATION` | Limited to `maxSdkVersion="30"` |
| Nearby devices | `NEARBY_WIFI_DEVICES` | Nearby WiFi device discovery; declares `usesPermissionFlags="neverForLocation"` |
| Foreground service | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Connected-state foreground service `HomeService` |
| Keep-alive | `WAKE_LOCK` | Keep-alive WakeLock during connection |
| Audio | `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS` | Device-side audio capture and playback |
| Notifications | `POST_NOTIFICATIONS` | Notification push scene |

> On Android 12, when location permission is not requested, Bluetooth permissions must declare `android:usesPermissionFlags="neverForLocation"`, otherwise no device is found; `ACCESS_COARSE_LOCATION` must be limited to `maxSdkVersion="30"`.

### 3.5 Obfuscation Configuration

The project currently has no built-in keep rules specific to VenusSDK / `:floatair-device`:

- [app/proguard-rules.pro](../app/proguard-rules.pro) contains only keep rules for third parties (e.g. Umeng);
- [floatair-device/proguard-rules.pro](../floatair-device/proguard-rules.pro) is an empty template file, exposed via `consumerProguardFiles`;
- The `:app` release build has `isMinifyEnabled = false`, so code shrinking is disabled.

If you enable obfuscation in your own project, add keep rules for the SDK-related classes yourself.

## 4. SDK Initialization and Main Connection Link

Initialization is centralized in `MyApplication`; the sequence is in [MyApplication.java](../app/src/main/java/com/jueyuantech/glasses/MyApplication.java#L134-L164):

```
MyApplication.onCreate()
  ├─ AutoSize adaptation strategy / MMKV initialization
  ├─ applyNightMode()
  ├─ AssistantController.init() / AssistantSceneStore.init()
  └─ if (agreement accepted) initApp()
        ├─ initExternalFilesDir()                 // VenusImage / VenusOTA / VenusFTP / VenusMock
        ├─ VNSDK.init(context, VNOptions)         // low-level SDK initialization
        ├─ DeviceManager.init(context)            // device management facade
        ├─ UserManager.init() / SttWorker.init() / PrompterFollowWorker.init() / DBWorker.init()
        ├─ NotificationPushManager.init()
        └─ startForegroundService(HomeService)    // connected-state persistent foreground service
```

### 4.1 Low-Level SDK: VNSDK.init

```java
VNOptions options = new VNOptions();
options.setHeartbeatEnabled(heartbeat == HEARTBEAT_ENABLED);   // configurable heartbeat
VNSDK.init(mContext, options);
```

### 4.2 Device Management Facade: DeviceManager.init

```java
DeviceManager.init(mContext);   // idempotent; must precede any getInstance() call
```

### 4.3 Connection and Handshake

Binding / unbinding, connection and auto-reconnection, the connection-stage state machine, and status listeners are all encapsulated by `DeviceManager`; see [Device Management](device-management.md) for details. For capability requests, see [Device Capabilities - H6](device-api-h6.md) and [Device Capabilities - H3](device-api-h3.md).

## 5. Supported Capabilities Overview

For the device capability navigation entry point, see [Device Capabilities Navigation](device-api.md). The topic document links and one-line descriptions are as follows:

### 5.1 Base Capabilities

| Topic | Description |
| --- | --- |
| [Device Management](device-management.md) | `DeviceManager` facade: binding / connection / auto-reconnection, connection stage, listeners, keep-alive and foreground service |
| [Device Capabilities - H6](device-api-h6.md) | H6 model capabilities: device info, view, display, system configuration, interaction, AI assistant, motion and wake word, notifications, files, device control, H6 business protocol entry |
| [Device Capabilities - H3](device-api-h3.md) | The capability set actually supported by the H3 model |
| [floatair-device Device Protocol](floatair-device.md) | Device-layer business protocol: message structure, msgpack encoding/decoding, session management, extension clients, and error codes |

> H6 and H3 have different capability sets: requests unsupported by H3 fail with a `FAErrorCodes.BIZ_UNSUPPORTED` (`2004`) callback. Refer to each model's document for the differences.

### 5.2 Scene Device Interaction

| Scene | Description |
| --- | --- |
| [AI voice assistant](scenes/assistant.md) | Capture glasses-side audio to drive voice Q&A and send recognition / answer / system text to the glasses display (the full-screen AI channel works on both H3 and H6; the floating-window assistant is H6 only) |
| [Navigation](scenes/navigation.md) | Based on AMap navigation; sync navigation info to the glasses display |
| [Prompter](scenes/prompter.md) | Send the script, font size, and layout to drive scrolling and highlighting of the prompter page on the glasses |
| [Transcription / Translation](scenes/transcribe-translate.md) | Recognize / translate glasses-side live speech on the App side and send both the original and translated text to the display |
| [Minutes](scenes/minutes.md) | Record → transcribe → export link; on the glasses, only the recorder view is switched and the recording status is shown (H6 only) |
| [Gallery](scenes/gallery.md) | Import phone photos to the glasses for display and manage gallery files on the device |
| [Notification push](scenes/notification.md) | Sync phone system notifications to the glasses display (add / update / remove) |
| [Capture device screen](scenes/screen-cast.md) | Capture the live view from the device (screen cast / screen mirroring) and render it on the App side (H6 only) |
| [Capture audio from the device](scenes/remote-audio.md) | Capture the PCM audio stream from the glasses |
| [Custom scene development](scenes/custom-scene-development.md) | The H6 firmware side is open source; the APP side registers custom scenes through an extension client; H3 does not yet support firmware-side development |

### 5.3 OTA

| Upgrade method | Description |
| --- | --- |
| [OTA directly to the glasses](scenes/ota-glasses-direct.md) | The phone connects directly to the glasses (H6), pushes the full firmware package, and triggers the upgrade (glasses firmware 2.0+) |
| [OTA via the case](scenes/ota-glasses-via-case.md) | The phone distributes firmware through the H6 case, and the case upgrades the glasses leg by leg (BLE GATT) |
| [OTA to the case](scenes/ota-case.md) | The phone connects to the H6 case and writes the firmware to the case itself to perform a self-upgrade (BLE GATT) |

## 6. Differences in H6 / H3 Call Entry Points

Both models are exposed uniformly through `DeviceManager`, and the `requestXxx(...)` methods are identical to callers above; the differences appear in the implementation paths below.

### H6 (`H6DeviceManagerImpl`)

- Low-level calls go through `FADeviceApiV3` (from `:floatair-device`):
  - Generic system capabilities are dispatched via `FADeviceApiV3.system()` (`FASystemRawClient`);
  - Business scene capabilities are dispatched via the various `ExtClient`s produced by `FADeviceApiV3.ext()` (`FAExtRawClient`);
- `DeviceManager` additionally exposes H6 business protocol entry points: `registerH6App(...)`, `sendH6BizRequest(...)`, `addH6BizPayloadListener(...)` / `removeH6BizPayloadListener(...)`;
- H6 has two-stage state: link connected and business ready (including `HANDSHAKE_READY`); business commands can only be dispatched after business is ready.

Per-scene `ExtClient`s: `AssistantExtClient`, `GalleryExtClient`, `MinutesExtClient`, `NavExtClient`, `PrompterExtClient`, `TranscribeExtClient`, `TranslateExtClient`.

### H3 (`H3DeviceManagerImpl`)

- Low-level calls go directly to `VNCommon`;
- `DeviceManager.requestXxx(...)` → `H3DeviceManagerImpl` → `VNCommon`;
- No in-app business protocol entry point; handshake ready means business ready (no separate `HANDSHAKE_READY`).

Model selection: `Constants.DEVICE_MODEL_UNKNOWN = -1` / `DEVICE_MODEL_H3 = 0` / `DEVICE_MODEL_H6 = 1`, defaulting to H6.

## 7. Sample Call Entry Index

Key entry points within `:app`, listed by category (source files with absolute paths appear in parentheses):

| Category | Entry point |
| --- | --- |
| Initialization | `MyApplication` ([source](../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)) |
| Device facade | `device/DeviceManager`, `device/H6DeviceManagerImpl`, `device/H3DeviceManagerImpl`, `device/H6ClientProvider` |
| Search / bind | `Scan2Activity` ([source](../app/src/main/java/com/jueyuantech/glasses/Scan2Activity.java)) |
| Connection keep-alive | `HomeService` (foreground service, [source](../app/src/main/java/com/jueyuantech/glasses/HomeService.java)) |
| AI voice assistant | `scene/assistant/AssistantActivity` |
| Navigation | `amap/NaviActivity` |
| Prompter | `scene/prompter/PrompterProActivity`, etc. |
| Transcription / Translation | `scene/transcribe/TranscribeActivity`, `scene/translate/TranslateActivity` |
| Minutes | `scene/minutes/MinutesActivity` |
| Gallery | `GalleryActivity` |
| Notification push | `NotificationPushListenerService`, `NotificationPushConfigActivity` |
| Capture audio from the device | `scene/audio/RemoteAudioTestActivity` |
| OTA | `scene/ota/OtaForGlassesService`, `OtaByCaseService`, `OtaForCaseService` |

For each scene's call chain, callbacks, and data flow, see the corresponding scene document in section 5.

## 8. Dependency List

Dependencies in `:app` related to the device / `floatair-device` (full list in [app/build.gradle.kts](../app/build.gradle.kts#L120-L177)):

| Dependency | Version / Form | Purpose |
| --- | --- | --- |
| `VenusSDK` aar | `libs/VenusSDK_v2.0.1-master_a9213cc_release.aar` | Low-level device SDK (required) |
| `:floatair-device` | `project` | Device-layer business protocol |
| `org.msgpack:msgpack-core` | `0.9.7` | Business protocol encoding/decoding |
| `org.msgpack:jackson-dataformat-msgpack` | `0.9.7` | Business protocol encoding/decoding |
| `com.fasterxml.jackson.core:jackson-databind` | `2.15.2` | JSON serialization |
| `com.google.code.gson:gson` | `2.9.0` | JSON serialization |

For `:floatair-device` module dependencies, see [floatair-device/build.gradle.kts](../floatair-device/build.gradle.kts#L30-L42); key items are in section 3.2.

For build or run issues, see [FAQ](faq.md) first.
