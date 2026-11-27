**English** | [简体中文](zh-CN/faq.md)

# FAQ

This document collects common issues and troubleshooting directions encountered during integration. For issues related to device connection, see [Device Management](device-management.md); for capability invocation, see [Device Capabilities-H3](device-api-h3.md) and [Device Capabilities-H6](device-api-h6.md).

## Build and Environment

### Sync / build reports `FileNotFoundException: local.properties`

**Cause**: [app/build.gradle.kts](../app/build.gradle.kts#L18-L20) unconditionally reads `local.properties` from the project root during the configuration phase, while `.gitignore` ignores that file.

**Solution**: Create `local.properties` in the project root and fill in the required fields; see [Getting Started](getting-started.md#3-localproperties-configuration).

### `jcenter()` deprecation warning

[settings.gradle.kts](../settings.gradle.kts#L6) and the dependency repositories still retain `jcenter()`, so Gradle warns that the repository is about to shut down. If all dependencies can be resolved from `mavenCentral` / Alibaba Cloud mirrors, that line can be removed.

### AGP warning for `compileSdk = 34`

The project uses AGP 8.1.0, which warns of being untested with `compileSdk = 34`. This has been suppressed in [gradle.properties](../gradle.properties#L26-L27) via `android.suppressUnsupportedCompileSdk=34`.

### APK filename contains `unknown`

The APK name is assembled by a script from git info (branch/commit). When built outside a git repository it shows `unknown`, which does not affect functionality.

## Permissions and Connection

### Cannot discover the device (Android 12+)

The Bluetooth scan permission must declare `android:usesPermissionFlags="neverForLocation"`; otherwise the system enforces the location permission and the device cannot be discovered. Below Android 12, scanning relies on the location permission. See [AndroidManifest.xml](../app/src/main/AndroidManifest.xml#L14-L28) and [Getting Started](getting-started.md#6-permissions).

### Connected but commands get no response

For H6, the device connection has two stages, **link connection** and **business ready**, and business commands may be sent only after entering `BIZ_READY`. If a device restart makes the command channel briefly unresponsive, the protocol layer applies backoff retries. See [Device Management](device-management.md).

### Connection drops after the app goes to the background

The connection is maintained by the foreground service `HomeService` (`foregroundServiceType="connectedDevice"`) together with a WakeLock. Make sure it is not restricted by the system's power-saving policy, and if necessary guide the user to disable battery optimization.

## Voice and AI Assistant

### iFlytek speech reports `10407`

The `appid` must match the downloaded iFlytek SDK, otherwise initialization fails. This appid comes from `BuildConfig.PROP_SPARK40_APP_ID` (that is, `LOCAL_PROP_SPARK40_APP_ID` in `local.properties`).

### AI assistant unavailable

The AI assistant depends on Alibaba Cloud Bailian and requires the three `LOCAL_PROP_BAILIAN_*` fields to be configured correctly; when left empty the assistant is unavailable (other features are unaffected).

### How to customize the wake word

The wake word cannot be configured through the SDK; contact the vendor for customization. Voice wake-up is provided by H6, and the app side only toggles it via `requestSetKeywordSpottingEnabled`, see [Device Capabilities-H6](device-api-h6.md).

### Navigation unavailable / blank map

A valid `LOCAL_PROP_AMAP_KEY` is required, along with location-related permissions; the enhanced mini-map also depends on device-side firmware support.

## Device Capabilities

### Some commands return `2004` (`BIZ_UNSUPPORTED`)

H3 and H6 have different capability sets. Check by model before invoking; for the full list see [Device Capabilities-H3](device-api-h3.md) and [Device Capabilities-H6](device-api-h6.md).

### Callback `-10001` after invocation

When the screen is **off**, H6 locally intercepts write operations and calls back this error code; this is expected behavior, and the device screen must be turned on / woken up first.

### Device model is `UNKNOWN(-1)`

The model must be selected manually in the UI (H3 / H6); there is no automatic detection rule in the code. If it is not selected, the value may be `DEVICE_MODEL_UNKNOWN`. See [Constants](../app/src/main/java/com/jueyuantech/glasses/common/Constants.java#L141-L144).

## Firmware Upgrade (OTA)

- Upgrading the glasses firmware over a direct connection requires **H6 firmware 2.0+**, and a battery check must be performed before the upgrade: **glasses ≥ 70%**, **phone ≥ 30%**.
- During an upgrade via the case, **do not leave the page**; uploading an already-ready upgrade package may be skipped.
- For the detailed flows of the upgrade methods, see [OTA glasses direct](scenes/ota-glasses-direct.md), [OTA glasses via case](scenes/ota-glasses-via-case.md), [OTA case](scenes/ota-case.md).

## Other

### Connection / business crashes or null fields after enabling obfuscation

Classes such as `FABizEnvelope` / `FABizPayload` / `FloatairApp` in `floatair-device` rely on Jackson/msgpack reflective serialization, and the sample project has obfuscation disabled by default (`isMinifyEnabled = false`) and therefore does not expose the issue. When enabling obfuscation, add keep rules (including the static nested classes of each `*ExtClient`). See [floatair-device](floatair-device.md).

### UI update in a callback crashes (`CalledFromWrongThreadException`)

Business response callbacks may not be fired on the main thread; for any UI-related operations, switch back to the main thread yourself.

### Error code reference

From [FAErrorCodes.java](../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java):

| Code | Constant | Meaning |
| --- | --- | --- |
| 1001 | `LINK_TIMEOUT` | Link timeout |
| 1002 | `LINK_SEND_FAILED` | Link send failed |
| 2001 | `BIZ_TIMEOUT` | Business response timeout |
| 2002 | `BIZ_RESPONSE_ERROR` | Business response error |
| 2003 | `BIZ_UNKNOWN_ERROR` | Unknown business error |
| 2004 | `BIZ_UNSUPPORTED` | Not supported by the current model |
| 2005 | `BIZ_NOT_READY` | Business not ready |
| 19 | `BIZ_GUIDE_STEP_MISMATCH` | Guide step mismatch |
| -10001 | — | Write operation locally intercepted while the H6 screen is off |
