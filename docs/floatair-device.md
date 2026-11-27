**English** | [简体中文](zh-CN/floatair-device.md)

# floatair-device Device-Layer Business Protocol

This document is intended for third-party developers and introduces the `:floatair-device` module (package name `com.jytekai.floatair.device`), which sits between the underlying SDK (VenusSDK) and the sample app above it and carries the **device-layer business protocol**. For the overall module structure and project layering, see [Architecture](./architecture.md).

- Module type: `com.android.library`
- `namespace`: `com.jytekai.floatair.device`
- `compileSdk = 34`, `minSdk = 24`, Java 8
- Key dependencies: `org.msgpack:msgpack-core:0.9.7`, `org.msgpack:jackson-dataformat-msgpack:0.9.7`, `com.fasterxml.jackson.core:jackson-databind:2.15.2`, `com.google.code.gson:gson:2.9.0`
- The underlying SDK is included via `compileOnly`: `../app/libs/VenusSDK_v2.0.1-master_a9213cc_release.aar`

> See [build.gradle.kts](../../floatair-device/build.gradle.kts).

---

## Overview

`floatair-device` is the implementation of the "device-layer business protocol": it exposes a stable request / callback interface upward to the sample app, and downward converts business requests into binary packets that are exchanged with the device-side firmware over the raw data channel (raw link) of VenusSDK.

Three key points:

1. **Protocol-oriented, not UI-oriented**: the module only deals with the business packets composed of `appId / biz / cmd / data` and does not care about the UI.
2. **Tightly coupled to the device-side firmware**: packet types, field names, `biz` / `cmd` strings, page names, etc. all map one-to-one with the firmware; **any protocol change must be made in sync with the device-side firmware** (see "Cross-Side Modification Notes" at the end).
3. **Isolate the SDK's volatile implementation as much as possible**: the module centralizes the VenusSDK's `VNCommon` calls into one place via `FASdkBridge` / `FAVenusSdkBridge`; error codes are defined locally by `FAErrorCodes`, avoiding direct coupling to unstable symbols in the AAR.

---

## Layering and Key Classes

```
com.jytekai.floatair.device
├── api/          FADeviceApiV3(+Impl)、FloatairApp、FloatairAppCallback、FloatairAppHandle、FloatairRequestCallback
├── core/         FASystemRawClient、FASystemIndListener、FAErrorCodes、FAFileTypeDirs
│   └── runtime/  FAH6Runtime、FAH6RuntimeListener、FAH6AppRegistry、FARuntimeState、FASdkBridge、FAVenusSdkBridge
│       └── biz/  FABizCodec、FABizConstants、FABizEnvelope、FABizPayload、FABizSessionManager、FABizSessionCallback
├── ext/          FAAppTransport、FAExtRawClient、FAExtAppClient
│   ├── assistant/ gallery/ minutes/ nav/ prompter/ translate/  per-scene ExtClient
└── log/          FALog
```

| Layer | Key classes | Responsibility |
| --- | --- | --- |
| `api` | `FADeviceApiV3` / `FADeviceApiV3Impl` | Unified external facade; aggregates the runtime / system / ext capabilities |
| `api` | `FloatairApp`, `FloatairAppCallback`, `FloatairAppHandle`, `FloatairRequestCallback` | App registration, callback, handle and request-callback model |
| `core` | `FASystemRawClient` | System capabilities (device info, config, files, notifications, control, etc.) and dispatch of proactive SystemInd reports |
| `core` | `FASystemIndListener` | System proactive report (SystemInd) listener |
| `core` | `FAErrorCodes` | Stable error codes |
| `core` | `FAFileTypeDirs` | File type → device directory mapping (package-visible) |
| `core.runtime` | `FAH6Runtime` | Runtime core: state machine, handshake, send/receive, app registry, session management |
| `core.runtime` | `FAH6RuntimeListener` | Runtime event listening (state, raw packets, business packets, send status, etc.) |
| `core.runtime` | `FAH6AppRegistry` | App registry (`appId → RegisteredApp`) |
| `core.runtime` | `FARuntimeState` | Runtime state values and state enums |
| `core.runtime` | `FASdkBridge` / `FAVenusSdkBridge` | Bridge abstraction to the underlying SDK and its VenusSDK implementation |
| `core.runtime.biz` | `FABizEnvelope` / `FABizPayload` / `FABizCodec` / `FABizConstants` / `FABizSessionManager` / `FABizSessionCallback` | Business packet structure and msgpack encode/decode, constants, request–response session management |
| `ext` | `FAAppTransport`, `FAExtRawClient`, `FAExtAppClient` | Extension client transport layer and app-level clients |
| `ext/*` | `AssistantExtClient`, etc. | Wrappers for each business scene |
| `log` | `FALog` | Global log switch and output |

---

## Public API

### FADeviceApiV3

The interface definition is in [api/FADeviceApiV3.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java), with the default implementation in [api/FADeviceApiV3Impl.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3Impl.java). `FADeviceApiV3Impl` creates `FAH6Runtime`, `FASystemRawClient` and `FAExtRawClient` in its constructor.

Method list (signatures and purposes):

| Method signature | Purpose |
| --- | --- |
| `void start(Collection<FloatairApp> apps)` | Starts the runtime and registers the apps in bulk (delegates to `FAH6Runtime.start`) |
| `FloatairAppHandle registerApp(FloatairApp app, FloatairAppCallback callback)` | Registers a single app with the runtime (delegates to `FAExtRawClient.registerApp`) |
| `void stop()` | Stops the runtime |
| `FAH6Runtime runtime()` | Returns the runtime object, for direct access in advanced use |
| `FARuntimeState getRuntimeState()` | Reads the current runtime state |
| `boolean isBizReady()` | Whether the business layer is ready (equivalent to `getRuntimeState().isBizReady()`) |
| `void onLinkConnected()` | Notifies the runtime after the underlying link connects, advancing the state to `LINK_CONNECTED` |
| `void beginBizHandshake()` | Actively initiates the business handshake |
| `void addRuntimeListener(FAH6RuntimeListener listener)` | Registers a runtime listener (immediately emits the current state once on registration) |
| `void removeRuntimeListener(FAH6RuntimeListener listener)` | Unregisters a runtime listener |
| `FASystemRawClient system()` | Obtains the system-capability client |
| `FAExtRawClient ext()` | Obtains the extension client entry point |

### App Registration Model

- [FloatairApp](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairApp.java): app descriptor, containing only `int id` and `String name` (`final`).
- [FloatairAppCallback](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairAppCallback.java): app callback, with two default empty implementations:
  - `void onPayload(FloatairApp app, FABizPayload payload)`
  - `void onMessage(FloatairApp app, String message)`
- [FloatairAppHandle](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairAppHandle.java): registration handle:
  - `FloatairApp getApp()`
  - `boolean isActive()`
  - `void unregister()`
  - `void sendBizRequest(String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback)`

Registration process (`FAExtRawClient.registerApp` → `FAH6Runtime.registerApp` → `FAH6AppRegistry.register`): if the same `appId` is already registered with an identical callback, the existing instance is returned; if the callback conflicts (`callback != null` and differs from the existing callback), `null` is returned.

Purposes of the registry (`FAH6AppRegistry`):

- When a device-side business packet is received, it is looked up by `appId` and dispatched (`FAH6AppRegistry.get`); **reports with an unregistered `appId` are dropped** (reliable packets are ACKed first, then dropped), without triggering any callback.
- Reverse lookup of `appId` by `name` (`FAH6AppRegistry.findAppIdByName`), used by the entry point that resolves `appId` by app name.
- `FAH6Runtime.start(appSpecs)` first calls `registerAll(appSpecs)` to register in bulk (placeholders with `callback` set to `null`); `FAH6Runtime.stop()` clears the registry.

Note the distinction: request–response ACK / NAK are paired by `seq` in [FABizSessionManager](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizSessionManager.java) (processed before the registry), and are not affected by registration; registration only decides whether a packet that the device reports proactively **without a request** can be dispatched.

### Request Model

[FloatairRequestCallback](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairRequestCallback.java) is a generic request callback:

- `default void onDelivered()` — the packet has been sent (delivered at the link layer)
- `void onSuccess(T data)` — business success, returns the payload
- `void onError(int code, String message)` — failure (error codes in `FAErrorCodes`)

The call chain of the `ext` layer is `FAExtAppClient → FAAppTransport → FAExtRawClient → FAH6Runtime`. The relationship among the three:

- [FAAppTransport](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAAppTransport.java): transport abstraction interface
  - `void sendBizRequest(int appId, String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback)`
  - `boolean sendBizPacketUnreliable(int appId, String biz, String cmd, Object data)`
  - `FloatairAppHandle registerApp(FloatairApp appSpec, FloatairAppCallback callback)`
- [FAExtRawClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtRawClient.java): the implementation of `FAAppTransport`, holding a `FAH6Runtime`; it converts a `FABizEnvelope` into a `FABizPayload` before invoking the callback. Besides the interface methods, it also provides:
  - `sendBizRequest(int appId, String biz, String cmd, Object data, FABizSessionCallback callback)` (an overload that goes directly through the session callback)
  - `FAExtAppClient app(FloatairApp appSpec)`, `PrompterExtClient prompter()`
  - `void unregisterApp(int appId)`, `void sendBizPacketDirect(int linkType, FABizEnvelope envelope)`
- [FAExtAppClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java): app-level client, bound to a `FloatairApp`, internally holding a `FAAppTransport`:
  - `boolean register(FloatairAppCallback callback)` / `void unregister()` / `boolean isRegistered()`
  - `void sendBizRequest(String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback)` (uses its own `appSpec.getId()` as `appId`)
  - `boolean sendBizPacketUnreliable(String biz, String cmd, Object data)`

`FAExtRawClient` also contains a private implementation `RuntimeFloatairAppHandle` that provides runtime behavior for `FloatairAppHandle`: when the handle is inactive (the app is unregistered / `isActive()==false`), `sendBizRequest` immediately fails the callback with `FAErrorCodes.BIZ_UNKNOWN_ERROR` + `"Floatair app handle is inactive"`.

---

## Business Protocol

The business protocol consists of a single "envelope" packet, serialized with **msgpack**, and sent/received over the raw link of VenusSDK.

### Packet Structure

[FABizEnvelope](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizEnvelope.java):

| Field | Type | Meaning |
| --- | --- | --- |
| `id` | `Integer` | Target / source app ID (0 indicates the system app) |
| `payload` | `Payload` | Payload |

`FABizEnvelope.Payload`:

| Field | Type | Meaning |
| --- | --- | --- |
| `seq` | `Integer` | Sequence number (for request–response pairing) |
| `type` | `Integer` | Packet type (see `FABizConstants`) |
| `biz` | `String` | Business domain (e.g. `"SystemControl"`, `"navigation"`; may be `null`) |
| `cmd` | `String` | Business command |
| `data` | `Object` | Payload data |

Two static factories:

- `static FABizEnvelope createReliableRequest(int appId, int seq, String biz, String cmd, Object data)` — `type = MSG_TYPE_DATA_RELIABLE`
- `static FABizEnvelope createBusinessAck(int appId, int seq, String biz, String cmd)` — `type = MSG_TYPE_ACK`, `data` is an empty `HashMap`

[FABizPayload](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizPayload.java) is a standalone class isomorphic to `Payload` (`seq / type / biz / cmd / data`), used to invoke callbacks toward the app layer.

### Packet Type Constants

[FABizConstants](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizConstants.java):

| Constant | Value | Meaning |
| --- | --- | --- |
| `MSG_TYPE_DATA_UNRELIABLE` | `0x00` | Unreliable data (no response) |
| `MSG_TYPE_ACK` | `0x01` | Business response (success) |
| `MSG_TYPE_NAK` | `0x02` | Business response (failure) |
| `MSG_TYPE_HANDSHAKE` | `0x03` | Handshake |
| `MSG_TYPE_HEARTBEAT` | `0x04` | Heartbeat |
| `MSG_TYPE_SYSMAN` | `0x05` | System management |
| `MSG_TYPE_DATA_UPLOAD_CONFIG` | `0x06` | Upload configuration data |
| `MSG_TYPE_DATA_RELIABLE` | `0x80` | Reliable data (requires ACK) |
| `MSG_TYPE_DATA_UPLOAD_CONFIG_RELIABLE` | `0x86` | Reliable upload configuration data |

### Encoding and Decoding

[FABizCodec](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizCodec.java):

- Internally maintains two `ObjectMapper`s:
  - `msgPackMapper`: based on `MessagePackFactory`, `JsonInclude.Include.NON_NULL` (`null` fields are not encoded).
  - `jsonMapper`: plain Jackson, `FAIL_ON_UNKNOWN_PROPERTIES = false`.
- `byte[] encode(FABizEnvelope envelope)`: msgpack encoding.
- `FABizEnvelope decode(byte[] payloadBytes)`: msgpack decoding.
- `<T> T convertData(Object data, Class<T> targetClass)` and `<T> T convertData(Object data, TypeReference<T> targetType)`: convert `data` between plain JSON models (returns `null` on failure).

> Note: `FASystemRawClient` additionally uses Gson internally to convert `data → VN*` beans (see below).

### Session Management

[FABizSessionManager](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizSessionManager.java) handles "request → response" pairing and timeouts:

- Internal `transactionMap`: `seq → Transaction` (`ConcurrentHashMap`).
- Timer: single-threaded scheduler, thread name `FA-Biz-Session`.
- Constant: `DEFAULT_BIZ_TIMEOUT_MS = 5_000`.
- Key methods:
  - `startTransaction(FABizEnvelope envelope, FABizSessionCallback callback[, long timeoutMs])`: registers a transaction keyed by `payload.seq` and starts the timeout timer; when `timeoutMs <= 0` the default 5000ms is used.
  - `notifyDelivered(int seq)`: invokes `onDelivered()` (does not remove the transaction).
  - `notifyError(int seq, int code, String message)`: removes the transaction, cancels the timer and invokes `onError`.
  - `boolean dispatch(FABizEnvelope envelope)`: handles **ACK / NAK** responses. On a hit, the transaction is removed and the callback invoked: `MSG_TYPE_ACK` → `onSuccess(envelope)`; `MSG_TYPE_NAK` → `onError`, with the error code taken first from `code` in the response `data`, otherwise `FAErrorCodes.BIZ_RESPONSE_ERROR`, and the message taken first from `message/msg/errorMessage/errorMsg/reason/detail/desc`, otherwise `"Business NAK"`.
  - `clear()`: cancels all timers and clears everything.
- Timeout handling `handleBizTimeout(int seq)`: removes the transaction and invokes the callback with `FAErrorCodes.BIZ_TIMEOUT` + `"Business Response Timeout"`.

[FABizSessionCallback](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizSessionCallback.java) is an abstract class:

- `public void onDelivered()`
- `public abstract void onSuccess(FABizEnvelope envelope)`
- `public abstract void onError(int code, String message)`

### System Capabilities and SystemInd

[FASystemRawClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java) is the client for the system app (`appId = 0`), covering device info, config, files, notifications, control, etc. All of its requests ultimately call `runtime.sendBizRequest(appId, biz, cmd, data, ...)`; responses are converted to VenusSDK `VN*` beans via Gson and then passed to the `VNCommonCallBack<T>` callback.

Typical groups (excerpt; refer to the source for signatures):

- Device / state: `getDeviceInfo`, `getSystemConfig`, `getSystemStatus`, `getRomUsage`, `setSysState`
- Page: `getView`, `setView`, `clearView`
- File: `getFileList` (no args / by `fileType` / by `dir`), `writeFile`, `writeFileByBinary`, `isFileExist`, `removeFile`, `clearFolder`
- Display / config: `getBrightness` / `setBrightness`, `getFontSize` / `setFontSize`, `getLanguage` / `setLanguage`, `getDisplayConfig` / `setDisplayConfig`, `setDisplayDistance` / `setDisplayDistanceLevel` / `setDisplayPopupDepth` / `setDisplayPosition` / `getDisplayPosition`, `setTimeConfig` / `getTimeConfig`, `getHomeMenuConfig` / `setHomeMenuConfig`, `setHeadGestureConfig`, `setAppConfig`
- Toggles: `get/setKeywordSpottingEnabled`, `get/setWearDetectionEnabled`, `get/setAutoBrightnessEnabled`, `get/setTouchpadEnabled`, `get/setIdleDetectionEnabled`, `get/setNotificationEnabled`, `get/setImuDoubleTapEnabled`, `get/setInactivityTimeout`, `get/setPoweroffTimeout`
- Notification: `addNotification` / `updateNotification` / `removeNotification`
- Assistant / guide: `openAssistant` / `closeAssistant`, `openGuide` / `closeGuide`, `updateAssistantSttInfo`
- Interaction and display: `setScreenOnScope`, `sendKeepAlive`, `sendTouchEvent`, `setUploadProgressVisible`, `showProgress` / `dismissProgress`, `showToast`
- Operations: `unbind`, `reboot`, `recovery`, `factoryReset`
- Low-level direct send: `sendRaw(int linkType, byte[] payload, int timeoutMs)`

SystemInd reports: `FASystemRawClient` listens to the runtime internally; when `biz == "SystemInd"`, it first broadcasts `onSystemPayload`, then dispatches by `cmd` to the individual listener methods:

| SystemInd `cmd` | Dispatched callback | data field |
| --- | --- | --- |
| `onChargeStateChanged` | `onChargeStateChanged(int)` | `chargeState` |
| `onBatteryChanged` | `onBatteryChanged(int)` | `battery` |
| `onSysStateChanged` | `onSysStateChanged(int)` | `sysState` |
| `onAssistantOpen` | `onAssistantOpen()` | — |
| `onAssistantClose` | `onAssistantClose()` | — |
| `onKeywordSpotting` | `onKeywordSpotting()` | — |
| `onGuideOpen` | `onGuideOpen()` | — |
| `onGuideClose` | `onGuideClose()` | — |
| `onViewChangedByName` | `onViewChanged(int viewId, String viewName)` | `viewName` |
| `onTouchEvent` | `onTouchEvent(int)` | `event` |
| `onAttachmentTypeChanged` | `onAttachmentStateChanged(int side, int type)` | `attachmentSide`, `attachmentType` |

The listener interface is in [core/FASystemIndListener.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemIndListener.java); the comment on `onAttachmentStateChanged` states: `attachmentSide` 0=primary side (right)/1=secondary side (left); `attachmentType` 0=no accessory/1=glasses case/2=external power/3=speaker (earphone).

File type → directory ([core/FAFileTypeDirs.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAFileTypeDirs.java), package-visible): `PROMPTER → /data/prompter`, `GALLERY → /data/gallery`, `READER → /data/reader`, `I18N → /data/i18n`, `FONT → /data/font`; other types throw `IllegalArgumentException`.

View name mapping (`resolveViewIdByName` / `resolveViewNameById` inside `FASystemRawClient`):

| viewName | View constant |
| --- | --- |
| `home` | `VNConstant.View.HOME` |
| `transcribe` | `VNConstant.View.TRANSCRIBE` |
| `translate` | `VNConstant.View.TRANSLATE` |
| `navigation` | `VNConstant.View.MAP` |
| `prompter` | `VNConstant.View.PROMPTER` |
| `music` | `VNConstant.View.MUSIC` |
| `gallery` | `VNConstant.View.GALLERY` |
| `ai` | `VNConstant.View.AI` |
| `reader` | `VNConstant.View.READER` |
| `recorder` | literal `1002` |

Unknown names fall back to looking up `appId` by `name` in the app registry; if nothing matches, `VNConstant.View.UNKNOWN` is returned.

---

## Runtime and Bridge

### FAH6Runtime

[FAH6Runtime](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6Runtime.java) is the runtime core:

- Constants: `BIZ_HANDSHAKE_TIMEOUT_RETRY_DELAY_MS = 200`, `BIZ_HANDSHAKE_RETRY_DELAY_MS = 3000`, `DEFAULT_LINK_TIMEOUT_MS = 2000`, `DEFAULT_BIZ_TIMEOUT_MS = 5000`.
- Internally holds `FASdkBridge`, `FAH6AppRegistry`, `FABizCodec`, `FABizSessionManager`, and maintains a `Handler` (main-thread Looper), a listener list, an `AtomicInteger` sequence counter and `runtimeState`.
- Lifecycle:
  - `start(Collection<FloatairApp> appSpecs)`: sets the raw data receiver and registers the apps in bulk; if already connected, enters `LINK_CONNECTED` directly and begins the handshake; otherwise sets `DISCONNECTED`.
  - `stop()`: cancels the handshake, clears the registry and sessions, unregisters the receiver, and sets `DISCONNECTED`.
  - `onLinkConnected()` / `onDisconnected()`: called externally when the link connects / disconnects.
- State machine (`updateState`): `DISCONNECTED → LINK_CONNECTED → BIZ_HANDSHAKING → BIZ_READY`, with state changes broadcast to `FAH6RuntimeListener`.
- Handshake `beginBizHandshake()` / `attemptBizHandshake()`: sends `sendBizRequest(0, "SystemControl", "sendHandshake", null, ...)`; on success → `BIZ_READY`; on failure, schedules a retry by error code (200ms delay for timeout types, 3000ms otherwise). Internally uses `runtimeGeneration` to isolate callbacks from an older handshake round.
- Receiving `rawReceiver` (`VNRawReceiver`): for `MSG_TYPE_DATA_RELIABLE` / `MSG_TYPE_DATA_UNRELIABLE` packets, first `decode`, then hand to `bizSessionManager.dispatch` to handle ACK/NAK; non-response packets go to `handleIncomingBizReport`.
- Sending:
  - `sendBizRequest(appId, biz, cmd, data, callback[, bizTimeoutMs])`: reliable packet, registers a transaction; link timeout / failure invokes callbacks such as `LINK_TIMEOUT`.
  - `sendBizPacketUnreliable(appId, biz, cmd, data)`: unreliable packet, encoded then sent directly via `sendRawDirect`.
  - `sendBizPacketDirect(int linkType, FABizEnvelope envelope)`: directly sends with the specified linkType.
  - `sendRaw(int linkType, byte[] payload, int timeoutMs)`: raw send.
- Incoming packet handling `handleIncomingBizReport`: replies `sendBusinessAck` for reliable packets; `appId == 0` and `biz == "SystemInd"` → `dispatchSystemPayload`; otherwise looks up the registry, and on a hit calls `dispatchAppEnvelope` (triggering in order `onBizEnvelopeReceived`, `dispatchPayload` / `onBizPayloadReceived`, and as needed `dispatchMessage` / `onBizMessageReceived`); if unregistered, drops.
- Sequence number `nextBizSeq()`: increments, wrapping back to `1` after exceeding `0xFFFF`.

### FAH6RuntimeListener

[FAH6RuntimeListener](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6RuntimeListener.java) (all default empty implementations):

- `onRuntimeStateChanged(FARuntimeState state)`
- `onRawPacketReceived(int linkType, int sid, byte[] payloadBytes)`
- `onOutgoingBizData(FABizEnvelope envelope, byte[] msgPackBytes)`
- `onLinkSendStatus(int linkType, FARuntimeState.LinkSendStatus status, int code, String message)`
- `onBizEnvelopeReceived(FloatairApp appSpec, FABizEnvelope envelope)`
- `onBizPayloadReceived(FloatairApp appSpec, FABizPayload payload)`
- `onBizMessageReceived(FloatairApp appSpec, String message)`
- `onSystemBizPayloadReceived(FABizPayload payload)`

### FAH6AppRegistry

[FAH6AppRegistry](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6AppRegistry.java): a `LinkedHashMap<Integer, RegisteredApp>` implementation, with all methods `synchronized`.

- `registerAll(Collection<FloatairApp>)` (calls `clear` first, then registers one by one), `register(FloatairApp, FloatairAppCallback)`
- `get(int appId)`, `unregister(int appId)`, `unregister(int appId, RegisteredApp expected)`, `isActive(int appId, RegisteredApp expected)`
- `findAppIdByName(String appName)`, `clear()`
- Static inner class `RegisteredApp`: holds `appSpec` and `callback`, and provides `getAppSpec()`, `getCallback()`, `dispatchPayload(FABizPayload)`, `dispatchMessage(String)`

### FARuntimeState

[FARuntimeState](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FARuntimeState.java): immutable state value.

- Enum `ConnectionStage`: `DISCONNECTED`, `LINK_CONNECTED`, `BIZ_HANDSHAKING`, `BIZ_READY`
- Enum `LinkSendStatus`: `DELIVERED`, `TIMEOUT`, `ERROR`
- Enum `BizResultStatus`: `BIZ_ACK`, `BIZ_NCK`, `BIZ_TIMEOUT`
- Methods: `getConnectionStage()`, `isBizReady()` (`stage == BIZ_READY`), `getUpdatedAtMs()`

### FASdkBridge / FAVenusSdkBridge

[FASdkBridge](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FASdkBridge.java) is the abstraction over the underlying SDK:

- `boolean isConnected()`
- `void setRawReceiver(VNRawReceiver receiver)`
- `void sendRaw(int linkType, byte[] payload, int timeoutMs, VNRawSendCallback callback)`
- `void sendRawDirect(int linkType, byte[] payload)`

[FAVenusSdkBridge](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAVenusSdkBridge.java) is the default implementation, delegating one by one to the VenusSDK's `VNCommon`: `VNCommon.isConnected()`, `VNCommon.setRawReceiver(...)`, `VNCommon.sendRaw(...)`, `VNCommon.sendRawDirect(...)`.

> The default constructor of `FAH6Runtime` uses `FAVenusSdkBridge`; a custom bridge can also be injected via `FAH6Runtime(FASdkBridge)` (useful for testing / replacing the underlying implementation).

---

## Extension Clients

The extension clients use a three-stage design of "transport layer + app layer + scene layer":

```
Scene ExtClient (e.g. NavExtClient)
    └── FAExtAppClient (binds one FloatairApp, using its id as appId)
            └── FAAppTransport (interface)
                    └── FAExtRawClient (implementation, holds FAH6Runtime)
```

Usage: first obtain the `FAExtRawClient` via `FADeviceApiV3.ext()`, then produce concrete clients from it (`ext.app(app)`, `ext.prompter()`), or directly `new XxxExtClient(faExtRawClient)`.

Each scene client and its corresponding app id / business domain / command:

| Scene | Class | app (id / name) | Main commands (constant = value) |
| --- | --- | --- | --- |
| AI voice assistant | [AssistantExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/assistant/AssistantExtClient.java) | `VNConstant.View.AI` / `"ai"` | `CMD_UPDATE_STT_INFO = "updateSttInfo"` (unreliable) |
| Gallery | [GalleryExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/gallery/GalleryExtClient.java) | `VNConstant.View.GALLERY` / `"gallery"` | `CMD_SET_GALLERY_FILE = "setGalleryFile"` |
| Minutes | [MinutesExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/minutes/MinutesExtClient.java) | `1002` / `"recorder"` | `CMD_SET_STATE = "setState"`, `CMD_SET_TICK = "setTick"` |
| Navigation | [NavExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/nav/NavExtClient.java) | `VNConstant.View.MAP` / `"nav"` | `CMD_UPDATE_NAV = "updateNav"`, `CMD_SET_STATE = "setState"`, `CMD_SET_MAP = "setMap"` (the latter two with biz=`"navigation"`, both unreliable) |
| Prompter | [PrompterExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/prompter/PrompterExtClient.java) | `VNConstant.View.PROMPTER` / `"prompter"` | `setFontConfig`, `setPrompterFile`, `seekTo`, `setState`, `setTick`, `setFileListMenu`, `getTextLayout`, `onMenuSelected`, `onFileListMenuSelect`, `onPrompterRunningDoc` |
| Transcription | [TranscribeExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranscribeExtClient.java) | `VNConstant.View.TRANSCRIBE` / `"transcribe"` | `setTextMode`, `setAudioSourceIndicator`, `setMicDirectional`, `setLanguageHint`, `setTextDirection`, `setState`, `updateSttInfo`, `setFontConfig` |
| Translation | [TranslateExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranslateExtClient.java) | `VNConstant.View.TRANSLATE` / `"translate"` | `setTextMode`, `setTransMode`, `setAudioSourceIndicator`, `setMicDirectional`, `setLanguageHint`, `setTextDirection`, `setState`, `updateSttInfo`, `setFontConfig` |

Common conventions for each client:

- `boolean register(Listener)` / `void unregister()` / `boolean isRegistered()`;
- Event callbacks: `Assistant/Gallery/Minutes/Nav/Transcribe/Translate` use `Listener.onPayload(FABizPayload)`; `Prompter` uses the more granular `onTextLayoutAck / onMenuSelected / onRunningDocChanged` (dispatched by `payload.cmd`);
- Command dispatch: most use `FAExtAppClient.sendBizRequest(...)` (reliable); high-frequency data (STT, navigation) uses `sendBizPacketUnreliable(...)`;
- Config-type commands wrap the value in a `Map<String, Object>` (e.g. `sendSetFontConfig` of `Transcribe/Translate` uses the keys `weight` / `rowSpace` / `wordSpace`, and `sendSetTextMode` uses the key `textMode`).

The prompter also has a set of public payload data classes (all fields `public`): `MenuItemPayload`, `ShowFileListMenuPayload`, `SeekToPayload`, `OnMenuSelectedPayload`, `GetTextLayoutAckParam`, `SetStatePayload`, `SetTickPayload`; it also provides static conversion methods `toGetTextLayoutAckParam` / `toOnMenuSelectedPayload` / `toRunningDocPath` / `castOrConvert`.

> `NavExtClient.sendUpdateNav` uses an unreliable send with `biz = null`, and reports `"navInfo is null"` / `"send updateNav failed"` through the callback with the literal `-1` (not a constant in `FAErrorCodes`).

---

## Error Codes

[core/FAErrorCodes.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java) defines stable error codes (a comment notes that their values correspond to the public VenusSDK definitions, to avoid depending on obfuscated AAR symbols):

| Constant | Value | Meaning |
| --- | --- | --- |
| `LINK_TIMEOUT` | `1001` | Link send timeout |
| `LINK_SEND_FAILED` | `1002` | Link send failure |
| `BIZ_TIMEOUT` | `2001` | Business response timeout |
| `BIZ_RESPONSE_ERROR` | `2002` | Business response error |
| `BIZ_UNKNOWN_ERROR` | `2003` | Business unknown error |
| `BIZ_UNSUPPORTED` | `2004` | Business unsupported |
| `BIZ_NOT_READY` | `2005` | Business not ready |
| `BIZ_GUIDE_STEP_MISMATCH` | `19` | Guide step mismatch |

Additional notes (actual usages visible in the source):

- `BIZ_TIMEOUT`: business response timeout in `FABizSessionManager`.
- `BIZ_RESPONSE_ERROR`: the default error code for a NAK response that gives no `code`; `FAExtRawClient` uses this code with `"H6 biz payload is empty"` when the response payload is empty.
- `BIZ_UNKNOWN_ERROR`: encoding failure (`"Encode biz envelope failed: ..."`), parsing failure (`"Parse Failed"`), inactive handle (`"Floatair app handle is inactive"`).
- `LINK_TIMEOUT`: invoked on a reliable packet's link timeout (message `"Link Timeout"`).
- `FAErrorCodes` is `final` with a private constructor, serving only as a constant container.

---

## Cross-Side Modification Notes

`floatair-device` is tightly coupled to the device-side firmware. If any of the following changes, it **must be changed in sync with the device-side firmware (and VenusSDK where necessary)**; otherwise packets may fail to parse, commands may get no response, or state may become inconsistent:

1. **Packet structure and field names**: the field names of `FABizEnvelope` / `FABizEnvelope.Payload` are the msgpack keys (`id`, `payload`, `seq`, `type`, `biz`, `cmd`, `data`). Adding, removing or renaming fields requires both sides to agree.
2. **Packet type constants**: all values of `FABizConstants` (`0x00`, `0x01`, `0x02`, `0x03`, `0x04`, `0x05`, `0x06`, `0x80`, `0x86`) as well as the meaning of ACK / NAK.
3. **Handshake protocol**: the success / failure meaning of `sendHandshake` (biz=`"SystemControl"`, appId=0), and the criteria for entering `BIZ_READY`.
4. **SystemInd reports**: `biz = "SystemInd"` and all `cmd`s (`onChargeStateChanged`, `onBatteryChanged`, `onSysStateChanged`, `onAssistantOpen`, `onAssistantClose`, `onKeywordSpotting`, `onGuideOpen`, `onGuideClose`, `onViewChangedByName`, `onTouchEvent`, `onAttachmentTypeChanged`) and their `data` field names / value meanings.
5. **App (appId) allocation**: system app `0`, `recorder = 1002`, and the app IDs of each scene (most taken from `VNConstant.View.*`). ID conflicts or misassignment cause packet routing errors.
6. **Scene commands**: the `cmd` strings of each `ExtClient` (e.g. `setGalleryFile`, `updateNav`, `setTextMode`, `setPrompterFile`, `updateSttInfo`, etc.), the `biz` strings (e.g. `"navigation"`), and the request `data` structure / key names.
7. **View name mapping**: `viewName ↔ View` in `FASystemRawClient` (`home`/`transcribe`/`translate`/`navigation`/`prompter`/`music`/`gallery`/`ai`/`reader`/`recorder`) and the meaning of `clearView`.
8. **File directory conventions**: `/data/prompter`, `/data/gallery`, `/data/reader`, `/data/i18n`, `/data/font` in `FAFileTypeDirs`; and the fields `dir` / `name` / `type` / `size` / `crc32` / `pkt`, etc. used for device-side file reads and writes.
9. **Error codes**: the values of `FAErrorCodes` correspond to the meaning of the `code` returned by the device side (especially `19`).
10. **ACK / timeout behavior**: the business ACK reply for reliable packets and the timeout and retry cadence of `FABizSessionManager` (handshake retry delay `200ms` / `3000ms`, link timeout `2000ms`, business timeout `5000ms`) must match the device-side timing.
11. **Sequence number wraparound**: the sequence number wraps to `1` at `0xFFFF`; the device side must handle it by the same rule.

---

## Related Files

- Project architecture and layering: [architecture.md](./architecture.md)
- SDK integration and initialization: [sdk-integration.md](./sdk-integration.md)
- Quick start: [getting-started.md](./getting-started.md)
- Device management: [device-management.md](./device-management.md)
- Device capability navigation: [device-api.md](./device-api.md)
- Device capabilities - H6: [device-api-h6.md](./device-api-h6.md)
- Module build script: [../floatair-device/build.gradle.kts](../../floatair-device/build.gradle.kts)
- Public API: [../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java)
- Runtime core: [../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6Runtime.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6Runtime.java)
- Business protocol: [../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizEnvelope.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizEnvelope.java)
- System capabilities: [../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java)
- Error codes: [../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java)
