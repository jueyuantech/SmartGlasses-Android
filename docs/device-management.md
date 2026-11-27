**English** | [简体中文](zh-CN/device-management.md)

# Device Management (DeviceManager)

This document describes the sample app's device management facade `DeviceManager`, covering the following capabilities: search and binding, connection and auto-reconnect, device info (`deviceInfo`), device config (`systemConfig`), and status changes (`systemStatus`).

For per-capability device features (actions and wake-up, HomeMenu, display, system config, etc.), see [Device Capabilities-H6](./device-api-h6.md) and [Device Capabilities-H3](./device-api-h3.md); for the H6 in-app business protocol, see [floatair-device Device Protocol](./floatair-device.md); for project layering, see [Architecture](./architecture.md).

---

## Overview

`DeviceManager` lives in the `device` package of the `:app` module and is the **sole facade singleton** through which the entire app accesses the glasses device. Upward (Activity / Service / scene code) it exposes a unified interface for search, binding, connection management and status caching; downward it dispatches by device model to two implementations, H6 and H3. For the H6 model, it additionally layers on an in-app business protocol provided by the [`floatair-device`](./floatair-device.md) module.

The glasses-side business link runs over SPP; only case-related connections and OTA use BLE.

```
┌──────────────────────────────────────────────────────────┐
│ Activity / Scene                                          │
│      └── DeviceManager (public facade singleton)          │
│            ├── deviceServiceListeners / deviceStatusListeners ...
│            └── IDeviceManagerImpl (package-visible abstraction) │
│                 ├── H6DeviceManagerImpl ── FADeviceApiV3    │
│                 │         └── H6ClientProvider（ExtClient） │
│                 └── H3DeviceManagerImpl ── VNCommon         │
└──────────────────────────────────────────────────────────┘
```

### Core classes

| Class | Visibility | Responsibility |
| --- | --- | --- |
| `DeviceManager` | `public` | Singleton facade: binding state, connect/reconnect, status cache, listener dispatch |
| `IDeviceManagerImpl` | package-visible (`interface`) | Device implementation abstraction: connection lifecycle, handshake, status callbacks |
| `H6DeviceManagerImpl` | package-visible | H6 model implementation, calls `FADeviceApiV3` (from `:floatair-device`) |
| `H3DeviceManagerImpl` | package-visible | H3 model implementation, calls `VNCommon` directly |
| `DeviceConnectionStage` | `public` | Connection stage constants |
| `H6ClientProvider` | `public` | Holds and manages the lifecycle of the H6 per-scene extension clients (ExtClient) |

### H6 vs. H3 differences

| Dimension | H6 | H3 |
| --- | --- | --- |
| Glasses-side data channel | `VNCommon.connect(device, VNConstant.DataPath.VER_3)` | `VNCommon.connect(device, VNConstant.DataPath.VER_2)` |
| Registration before connecting | No registration before connecting; once the link is up, apps are registered in bulk via `h6DeviceApi.start(appSpecs)` (the list comes from `buildH6AppSpecs()`), or each scene may register individually; reports from an unregistered `appId` are dropped | Custom feature/scene apps are registered via `VNCommon.registerApp(...)`, then the connection is initiated |
| Status report source | Runtime events + `FASystemIndListener` (SystemInd actively reports) | `VNDeviceStatusListener` / `VNDeviceUnsolicitedListener` (H3 does not support assistant callbacks, so `VNDeviceAssistantListener` never fires) |
| Connection stage | Includes a `HANDSHAKE_READY` stage | No `HANDSHAKE_READY` stage (a ready handshake maps directly to `BIZ_READY`) |
| Some capabilities | Supported | Some capabilities return `FAErrorCodes.BIZ_UNSUPPORTED` (see [Device Capabilities-H3](./device-api-h3.md)) |

> Model values are defined in `Constants.DEVICE_MODEL_*`: `DEVICE_MODEL_UNKNOWN = -1`, `DEVICE_MODEL_H3 = 0`, `DEVICE_MODEL_H6 = 1`, `DEVICE_MODEL_DEFAULT = DEVICE_MODEL_H6`.
>
> For the registration entry points of H3 custom features / scenes, see [Custom Scene Development](./scenes/custom-scene-development.md).

---

## Initialization

Initialization is centralized in `MyApplication.initApp()` (see [MyApplication.java](../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)):

```
MyApplication.onCreate()
  ├─ MMKV.initialize() / MmkvUtil init / dark mode restore / Assistant* init
  └─ if (isAgreementAccepted()) initApp()
        ├─ initExternalFilesDir()
        ├─ VNSDK.init(context, options)   // low-level SDK initialization
        ├─ DeviceManager.init(context)    // device management facade
        ├─ UserManager.init() / SttWorker.init() / ... / NotificationPushManager.init()
        └─ startForegroundService(HomeService)
```

`DeviceManager` entry methods:

| Method | Purpose |
| --- | --- |
| `static void init(Context context)` | Initialize; idempotent — repeated calls keep only the first instance |
| `static DeviceManager getInstance()` | Get the singleton; throws `IllegalStateException` if not initialized |
| `static boolean isInitialized()` | Whether initialization has completed |
| `static DeviceManager peekInstance()` | Singleton accessor that may return `null` |
| `void initDevice()` | Manually retry the initialization/connection flow (returns immediately if already initialized) |

`DeviceManager` private constructor flow:

1. Save `applicationContext`;
2. Read the user auto-connect toggle `userAutoConnectEnabled` from MMKV (key `"userAutoConnectEnabled"`, default `true`);
3. `registerActivityLifecycleCallbacks()`: register Activity lifecycle callbacks and track live navigation pages, so they can be closed directly when returning to the home page remotely;
4. `initDevice()`;
5. `initKeepAliveWakeLock()`: create a `PowerManager.PARTIAL_WAKE_LOCK` with tag `"Glasses:VNKeepAlive"` and `setReferenceCounted(false)`;
6. If a device is already bound, call `activate()` on the implementation for the current model;
7. Register the default AI assistant listener (forwards the device-side AI assistant open/close/keyword wake-up to `AssistantController`).

`initDevice()` trigger conditions (all must hold):

- A device is bound (`isBound()`);
- Bluetooth permissions are granted (Android 12+ requires `BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT`; Android 6+ requires `ACCESS_FINE_LOCATION`);
- It has not been initialized before (internal `isInitAlready`);
- `shouldAutoConnect()` holds (i.e. `userAutoConnectEnabled && !temporaryReconnectSuppressed`).

When satisfied, it calls `scheduleReconnect(0)` to start one auto-connect attempt immediately.

---

## Search and binding

### Search / discovery

Search and discovery are UI-layer responsibilities, implemented by the sample page [Scan2Activity.java](../app/src/main/java/com/jueyuantech/glasses/Scan2Activity.java), and are not wrapped into `DeviceManager`. That page performs **classic Bluetooth discovery**:

- Registers the `BluetoothAdapter.ACTION_DISCOVERY_STARTED` / `ACTION_DISCOVERY_FINISHED` / `BluetoothDevice.ACTION_FOUND` broadcasts, calls `bluetoothAdapter.startDiscovery()` to search for nearby devices, and `cancelDiscovery()` to stop searching;
- Additionally reads system-connected devices via the `BluetoothProfile` proxy (`getProfileProxy(...).getConnectedDevices()`, A2DP / HEADSET / HEALTH);
- The list only collects devices with the classic Bluetooth type (`device.getType() & DEVICE_TYPE_CLASSIC`).

After a device is selected:

1. Call `DeviceManager.getInstance().connect(device, model)` to initiate the connection;
2. Poll `getDeviceConnectionStage()` to show the connection stage;
3. Once `isLinkHandshakeReady()` indicates the handshake is ready, call `setBoundDevice(curDevice, model)` to persist the binding.

Binding is decoupled from device connection state; the sample flow treats a ready handshake as the moment to bind.

### Device binding

| Method | Description |
| --- | --- |
| `boolean isBound()` | Whether a device is bound (based on whether `"boundedDevice"` exists) |
| `void setBoundDevice(BluetoothDevice device, int model)` | Save the bound device and model; if the current connection has a ready handshake, keep the connection and refresh device info; otherwise reset the implementation and call `initDevice()` |
| `BluetoothDevice getBoundDevice()` | Read the bound device |
| `int getBoundDeviceModel()` | Read the bound model, defaulting to `Constants.DEVICE_MODEL_UNKNOWN` |
| `void removeBoundDevice()` | Unbind: clear the binding key and device info cache, reset connection state, release the keep-alive WakeLock |

### Case binding

| Method | Description |
| --- | --- |
| `boolean isCaseBound()` | Whether a case is bound (based on whether `"boundCaseAddress"` exists) |
| `void setBoundCase(String name, String address)` | Save the case name and address (`null` is normalized to an empty string) |
| `String getBoundCaseName()` | Read the name; falls back to the address when the name is empty |
| `String getBoundCaseAddress()` | Read the address (returns `null` for an empty string) |
| `void removeBoundCase()` | Clear the case binding |

### MMKV persistence keys

| key | Content | Writer |
| --- | --- | --- |
| `"boundedDevice"` | Bound `BluetoothDevice` (Parcelable) | `setBoundDevice` |
| `"boundedDeviceModel"` | Bound device model | `setBoundDevice` |
| `"boundedDeviceInfo"` | Device info `VNDeviceInfo` cache | `fetchDeviceInfoIfNull` |
| `"userAutoConnectEnabled"` | User global auto-connect toggle | `setUserAutoConnectEnabled` |
| `"boundCaseName"` | Case name | `setBoundCase` |
| `"boundCaseAddress"` | Case address | `setBoundCase` |

---

## Connection and auto-reconnect

`DeviceManager` distinguishes two connection links:

- **Auto-connect link** (background / after restart): whether to initiate is decided by `shouldAutoConnect()`, retried periodically on failure;
- **Manual connection link** (user-triggered): carries a foreground "searching and connecting" state with a timeout fallback.

### Active connection

| Method | Description |
| --- | --- |
| `void connect(BluetoothDevice device, int model)` | Low-level connection entry: pick the implementation by model, `activate()`, `impl.connect(device)`; returns immediately when `device == null` |
| `void connectBoundDevice()` | Auto link: after validating binding and permissions, connect the bound device |
| `void connectBoundDeviceManually()` | Manual link: start a timeout and connect the bound device |
| `void disconnectCurrentDevice()` | Unified active disconnect: clear the auto/manual connection state and call `impl.disconnect()` |
| `boolean isDeviceConnected()` | Whether connected (internal connection state == `VNConstant.ServiceState.CONNECT_SUCCESS`) |

`connect(device, model)` internal flow:

```java
public void connect(@Nullable BluetoothDevice device, int model) {
    if (device == null) {
        // enter the empty connection state directly
        return;
    }
    manualConnectTimedOut = false;
    IDeviceManagerImpl impl = ensureDeviceManagerImplByModel(model);
    activeDeviceManagerImpl = impl;
    impl.activate();
    impl.connect(device);
}
```

In `connect(device)`, H3 first registers custom feature / scene apps via `VNCommon.registerApp(...)`, then executes `VNCommon.connect(device, VNConstant.DataPath.VER_2)`; H6's `connect(device)` registers no apps before connecting — once the link is up, `onLinkConnected()` first registers apps in bulk via `h6DeviceApi.start(appSpecs)` (the list comes from `buildH6AppSpecs()`, including built-in scenes and custom entries), then starts the `FADeviceApiV3` runtime and installs the extension transport layer into `H6ClientProvider`. Beyond bulk registration, apps not in the default list (such as `ai`, `nav`) may also be registered individually by each scene before use via `h6DeviceApi.registerApp(app, callback)`. Active reports from an unregistered `appId` are dropped; for the rules, see [Custom Scene Development](./scenes/custom-scene-development.md).

### Auto-reconnect

1. On disconnect, receive the implementation's `onDisconnected(state)` → `handleDisconnectedState(state)`:
   - Update the connection state and notify `DeviceServiceListener`;
   - Release the keep-alive WakeLock, reset state, clear the system config cache;
   - If `shouldAutoConnect()` is true → `scheduleReconnect(1000 * 5L)`, i.e. **retry after 5 seconds**; otherwise turn off the auto-reconnect display state.
2. `scheduleReconnect(delayMs)` sets `autoReconnectInProgress = true` (keeping the "searching and connecting" display) and posts an internal `MSG_CONNECT` after the delay.
3. Connection ready (implementation callback `onReady()`) → `handleActiveImplReady()`: clears pending connect messages, turns off the auto/manual connection state, then fetches system status (immediately), device info (+500ms), and system config (+800ms) in order.

### Manual connection and timeout

- `connectBoundDeviceManually()` sets `manualConnectInProgress = true` and starts a timeout via `MSG_MANUAL_CONNECT_TIMEOUT`; the timeout constant is `MANUAL_CONNECT_TIMEOUT_MS = 15_000L` (15 seconds).
- Timeout callback `handleManualConnectTimeout()`: if a manual connection is still in progress and not connected, sets `manualConnectTimedOut = true` and calls `impl.disconnect()` to disconnect.
- When querying the connection stage, if `manualConnectTimedOut && !isDeviceConnected()`, `getDeviceConnectionStage()` returns `DISCONNECTED` directly.

### Two reconnect suppression switches

| Switch | Field | Scope | Writer |
| --- | --- | --- | --- |
| User global auto-connect toggle | `userAutoConnectEnabled` | Persisted (MMKV `"userAutoConnectEnabled"`) | `setUserAutoConnectEnabled(boolean)` / `isUserAutoConnectEnabled()` |
| Temporary suppression | `temporaryReconnectSuppressed` | Runtime only (e.g. OTA and similar flows) | `setTemporaryReconnectSuppressed(boolean)` |

- `shouldAutoConnect() = userAutoConnectEnabled && !temporaryReconnectSuppressed`.
- `isAutoConnect()` is equivalent to `shouldAutoConnect()`; `setAutoConnect(boolean)` is equivalent to `setTemporaryReconnectSuppressed(!autoConnect)`.
- Turning off the global toggle or suppressing reconnect removes the pending connect message and turns off the auto-reconnect display state; turning it back on initiates a connection immediately when the conditions hold.

### Connection state queries

| Method | Description |
| --- | --- |
| `boolean isAutoReconnectInProgress()` | Whether an auto-reconnect cycle is in progress |
| `boolean isManualConnectInProgress()` | Whether a manual connection attempt is in progress |
| `boolean isConnectionAttemptInProgress()` | Whether any connection attempt is in progress |
| `boolean isLinkHandshakeReady()` | Whether the link handshake is ready (delegated to the implementation) |
| `int getDeviceConnectionStage()` | Current connection stage (see "Connection state machine" below) |

### Keep-alive during connection

On the implementation's `onReady()` callback, acquire the keep-alive WakeLock (`PARTIAL_WAKE_LOCK`, tag `"Glasses:VNKeepAlive"`); release it on disconnect (`handleDisconnectedState`) or unbind (`removeBoundDevice`).

---

## Device info (deviceInfo)

Device info is cached in MMKV key `"boundedDeviceInfo"` as a `VNDeviceInfo`.

| Method | Description |
| --- | --- |
| `VNDeviceInfo getDeviceInfo()` | Read the device info cache; on decode failure, clear the cache and return `null` |
| `void removeDeviceInfo()` | Clear the device info cache |
| `void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback)` | Actively request device info from the device |
| `void fetchDeviceInfoIfNull()` (internal) | Fetch device info and write it to the MMKV cache; on failure, retry after a 1s delay |

Fetch timing: triggered 500ms after connection ready (`handleActiveImplReady()`); also triggered once after `setBoundDevice` succeeds.

---

## Device config (systemConfig)

Device config is cached in the `DeviceManager` in-memory field `cachedSystemConfig` as a `VNSystemConfig`.

| Method | Description |
| --- | --- |
| `VNSystemConfig getCachedSystemConfig()` | Read the currently cached system config |
| `void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback)` | Actively request the system config from the device |
| `void requestSystemConfigRefresh()` | Trigger one system config refresh (internally posts `MSG_FETCH_SYSTEM_CONFIG`) |
| `void fetchSystemConfig()` (internal) | Fetch the system config and write it to the cache; with concurrency protection |

Concurrency protection:

- `systemConfigRequestInFlight`: marks an "in-flight request" to avoid concurrent duplicate requests;
- `systemConfigRefreshPending`: set when a refresh is triggered while a request is in progress, so one more fetch is performed after the current request finishes.

Fetch timing: triggered 800ms after connection ready; when not connected, `fetchSystemConfig()` returns immediately; on disconnect, the cache and both markers are cleared together.

---

## Status changes (systemStatus)

Device status is sourced from `VNSystemStatus`; `DeviceManager` caches `sysState` / `chargeState` / `battery` and dispatches them outward.

| Method | Description |
| --- | --- |
| `void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback)` | Actively request the system status from the device |
| `void fetchSystemStatus()` (internal) | Fetch the system status and dispatch it; on failure, retry after a 2s delay until it succeeds |
| `int getSysState()` | Current system state |
| `int getChargeState()` | Current charge state |
| `int getBattery()` | Current battery level (clamped to `[0, 100]` via `clampBatteryLevel` before writing) |

Fetch timing: triggered immediately after connection ready; subsequent status is actively reported by the device.

### Listeners

| Listener interface | Callback methods | Register / unregister | Immediate callback on register |
| --- | --- | --- | --- |
| `DeviceServiceListener` | `onStateChanged(int sysState)` (the argument is the device service connection state, such as `CONNECT_SUCCESS` / `CONNECT_ERROR`) | `addDeviceServiceListener` / `removeDeviceServiceListener` | No |
| `DeviceStatusListener` | `onSysStateChanged(int)`, `onChargeStateChanged(int)`, `onBatteryChanged(int)`, `onViewChanged(int)`, `onResourceErr()`, `onBrightnessChanged(int)` | `addDeviceStatusListener` / `removeDeviceStatusListener` | Yes (`onSysStateChanged` / `onChargeStateChanged` / `onBatteryChanged` fire with the current cached value, and `onBrightnessChanged` fires when the cache is non-null) |

### Internal messages

`DeviceManager` processes the following messages on a main-thread `Handler` (`new Handler(Looper.getMainLooper())`):

| Constant | Value | Trigger |
| --- | --- | --- |
| `MSG_NOTIFY_SYS_STATE_CHANGED` | `1` | Dispatch system state |
| `MSG_NOTIFY_CHARGE_STATE_CHANGED` | `2` | Dispatch charge state |
| `MSG_NOTIFY_BATTERY_STATE_CHANGED` | `3` | Dispatch battery level |
| `MSG_NOTIFY_SERVICE_STATE_CHANGED` | `4` | Dispatch connection service state |
| `MSG_NOTIFY_BRIGHTNESS_CHANGED` | `5` | Dispatch brightness |
| `MSG_CONNECT` | `100` | Initiate one connection round |
| `MSG_FETCH_SYSTEM_STATUS` | `101` | Fetch system status |
| `MSG_FETCH_DEVICE_INFO` | `102` | Fetch device info |
| `MSG_FETCH_SYSTEM_CONFIG` | `103` | Fetch system config |
| `MSG_MANUAL_CONNECT_TIMEOUT` | `104` | Manual connection timeout |

### Threading notes

- `DeviceServiceListener.onStateChanged` and `DeviceStatusListener.onSysStateChanged` / `onChargeStateChanged` / `onBatteryChanged` / `onBrightnessChanged` are dispatched via the internal main-thread `Handler` and **fire on the Android main thread**;
- `DeviceStatusListener.onViewChanged` / `onResourceErr` are dispatched directly by the triggering thread and **are not guaranteed to run on the main thread**; switch back to the main thread yourself if you need to touch UI.

> Listeners should be unregistered at an appropriate time after registration. `DeviceManager` maintains its listener lists internally with `ArrayList` + `synchronized`.

---

## Connection state machine

The connection stage constants are defined in [DeviceConnectionStage.java](../app/src/main/java/com/jueyuantech/glasses/device/DeviceConnectionStage.java):

| Constant | Value | Meaning |
| --- | --- | --- |
| `DeviceConnectionStage.DISCONNECTED` | `0` | Not connected |
| `DeviceConnectionStage.CONNECTING` | `1` | Connecting |
| `DeviceConnectionStage.CONNECTED` | `2` | Link connected |
| `DeviceConnectionStage.HANDSHAKE_READY` | `3` | Handshake ready |
| `DeviceConnectionStage.BIZ_READY` | `4` | Business ready |

Query entry points:

```java
public int getDeviceConnectionStage();
public boolean isLinkHandshakeReady();
```

- `getDeviceConnectionStage()`: first handles the manual connection timeout (timed out and not connected → `DISCONNECTED`), otherwise delegates to `activeDeviceManagerImpl.getConnectionStage()`.
- H6 stage mapping: `BIZ_READY` is determined by `FADeviceApiV3.isBizReady()`; `CONNECTING → CONNECTING`, `CONNECTED → CONNECTED`, `VNConstant.ConnectionStage.HANDSHAKE_READY → HANDSHAKE_READY`, everything else is `DISCONNECTED`.
- H3 stage mapping: a ready handshake (`VNCommon.isHandshakeReady()`) is classified directly as `BIZ_READY`; `CONNECTING → CONNECTING`, `CONNECTED → CONNECTED`, everything else is `DISCONNECTED`.

Status fetching after the connection is established (`handleActiveImplReady()`):

```
onReady()
  → removeMessages(MSG_CONNECT)
  → turn off the auto/manual connection state
  → immediately fetch system status (retry every 2s on failure until it succeeds)
  → +500ms fetch device info (retry every 1s on failure)
  → +800ms fetch system config
```

---

## Related documents

- Device Capabilities-H6: [device-api-h6.md](./device-api-h6.md)
- Device Capabilities-H3: [device-api-h3.md](./device-api-h3.md)
- H6 business protocol: [floatair-device.md](./floatair-device.md)
- Architecture and layering: [architecture.md](./architecture.md)
- Custom scene development: [scenes/custom-scene-development.md](./scenes/custom-scene-development.md)
