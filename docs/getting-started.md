**English** | [简体中文](zh-CN/getting-started.md)

# Getting Started

This document explains how to build and run the SmartGlasses-Android sample project locally.

Repository: `https://github.com/jueyuantech/SmartGlasses-Android`

## 1. Requirements

| Item | Version | Notes |
| --- | --- | --- |
| Android Studio | Koala (2024.1) or later | Must support AGP 8.1 |
| JDK | 17 | Required by AGP 8.1.0 |
| Gradle | 8.11.1 | Downloaded automatically by the repository's `gradle-wrapper`; no manual install needed |
| Android Gradle Plugin | 8.1.0 | See the root [build.gradle.kts](../build.gradle.kts) |
| Android SDK | `compileSdk = 34`, `targetSdk = 34` | `app` module `minSdk = 26`, `floatair-device` module `minSdk = 24` |

## 2. Get the Code

```bash
git clone https://github.com/jueyuantech/SmartGlasses-Android
cd SmartGlasses-Android
```

## 3. `local.properties` Configuration

> **Required reading**: at the **Gradle configuration phase**, [app/build.gradle.kts](../app/build.gradle.kts#L18-L20) unconditionally reads `local.properties` from the project root. If the file does not exist, a `FileNotFoundException` is thrown immediately and the sync/build fails; because the repository's `.gitignore` ignores it, you **must create it manually**.

Create `local.properties` in the project root:

```properties
# AMap (navigation / location)
LOCAL_PROP_AMAP_KEY=

# iFlytek Spark 4.0 (speech recognition)
LOCAL_PROP_SPARK40_APP_ID=
LOCAL_PROP_SPARK40_API_SECRET=
LOCAL_PROP_SPARK40_API_KEY=

# Alibaba Cloud Bailian (AI voice assistant; may be left empty, the assistant is unavailable when empty)
LOCAL_PROP_BAILIAN_WORKSPACE_ID=
LOCAL_PROP_BAILIAN_APP_ID=
LOCAL_PROP_BAILIAN_API_KEY=

# ICP filing number (shown on the About page)
LOCAL_PROP_ICP_NUMBER=
```

### Field Reference

| Field | Purpose | Provider | Impact When Missing |
| --- | --- | --- | --- |
| `LOCAL_PROP_AMAP_KEY` | AMap key, injected into the Manifest's `com.amap.api.v2.apikey` | [AMap Open Platform](https://lbs.amap.com/) | Navigation/location unavailable |
| `LOCAL_PROP_SPARK40_APP_ID` | iFlytek APPID (must match the downloaded SDK) | [iFlytek Open Platform](https://www.xfyun.cn/) | Speech recognition fails to initialize (e.g. `10407`) |
| `LOCAL_PROP_SPARK40_API_SECRET` | iFlytek API Secret | iFlytek Open Platform | As above |
| `LOCAL_PROP_SPARK40_API_KEY` | iFlytek API Key | iFlytek Open Platform | As above |
| `LOCAL_PROP_BAILIAN_WORKSPACE_ID` | Alibaba Cloud Bailian workspace id | [Alibaba Cloud Bailian](https://bailian.console.aliyun.com/) | AI assistant unavailable (may be empty) |
| `LOCAL_PROP_BAILIAN_APP_ID` | Bailian app id | Alibaba Cloud Bailian | As above |
| `LOCAL_PROP_BAILIAN_API_KEY` | Bailian API Key | Alibaba Cloud Bailian | As above |
| `LOCAL_PROP_ICP_NUMBER` | ICP filing number | Register it yourself | Empty on the About page |

These fields are injected as `BuildConfig.PROP_*` (see [app/build.gradle.kts](../app/build.gradle.kts#L46-L65)). The three Bailian fields fall back to empty strings when missing; the remaining fields are written as the literal `"null"` when missing and render as unavailable at runtime.

> The third-party services in the table above are used only to demonstrate the integration flow and its effects; developers may replace them with equivalent services.

## 4. Bundled Dependencies (`app/libs`)

The project ships the following local dependencies with the repository; no separate download is needed:

```
app/libs/
├── VenusSDK_v2.0.1-master_a9213cc_release.aar   # Device core SDK (required)
├── SparkChain.aar                               # iFlytek Spark chain
├── Msc.jar                                      # iFlytek speech
├── multimodal_dialog_sdk-1.0.6.5.aar            # Multimodal dialog
├── convsdk-release_v1.4.8.aar                   # Dialog capability
├── AMap3DMap_*_AMapNavi_*_AMapSearch_*_AMapLocation_*.jar   # AMap
└── arm64-v8a/ armeabi-v7a/                      # AMap native libraries
```

`VenusSDK` is the required SDK for device integration and is referenced by both `app` and `floatair-device`; see the [SDK Integration Guide](sdk-integration.md).

## 5. Build and Run

- With Android Studio: run the `app` configuration directly after `Sync Project`.
- Or from the command line:

```bash
./gradlew :app:assembleDebug
```

The output APK is named `SmartGlasses-<versionName>-<branch>_<time>_<buildType>.apk`.

## 6. Permissions

Audio, Bluetooth, location, and other capabilities depend on the following permissions (full list in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml)):

| Category | Permissions |
| --- | --- |
| Network | `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` |
| Bluetooth | `BLUETOOTH`, `BLUETOOTH_ADMIN`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` |
| Location | `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `ACCESS_LOCATION_EXTRA_COMMANDS`, `NEARBY_WIFI_DEVICES` |
| Audio | `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS` |
| Foreground service | `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_MICROPHONE` |
| Notifications | `POST_NOTIFICATIONS` |
| Other | `READ_PHONE_STATE`, `WAKE_LOCK`, `SYSTEM_ALERT_WINDOW`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `QUERY_ALL_PACKAGES`, `BROADCAST_STICKY` |

> On Android 12, when location permission is not requested, Bluetooth permissions must declare `android:usesPermissionFlags="neverForLocation"`, otherwise no device is found; `ACCESS_COARSE_LOCATION` is limited to `maxSdkVersion="30"`.

Runtime permissions are requested through the onboarding pages under `permission/`; `HomeService` maintains the connection as a foreground service (of type `connectedDevice`).

## 7. First Launch Flow

1. `SplashActivity` (splash page, the `LAUNCHER` entry in the Manifest).
2. User agreement confirmation and permission onboarding.
3. Enter the `HomeActivity` main screen and open each scene by capability.

## 8. Troubleshooting

If the build or run fails, see [FAQ](faq.md) first.
