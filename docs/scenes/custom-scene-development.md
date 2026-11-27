**English** | [简体中文](../zh-CN/scenes/custom-scene-development.md)

# Custom Scene Development

## Overview

A custom scene is a feature / app that is defined by a third party beyond the **built-in scenes** (navigation, prompter, gallery, transcription / translation, minutes, AI assistant, etc.) and that needs to interact with the device-side firmware.

- **Difference from built-in scenes**: the app identifier and the `biz` / `cmd` protocol of built-in scenes are preset by this project and the device-side firmware; a custom scene requires **the app side and the device side to agree on the app identifier and business protocol**, otherwise packets cannot be parsed or commands get no response.
- **Applicable scope**: scenes that need to render a custom view on the device, exchange custom business packets, or register a standalone app entry. Pure phone-side features do not involve this flow.
- **Division of work**: in most cases the app side registers apps and assembles and sends business packets, while the device side parses packets and renders / responds.

## H6 Custom Scene Development

The H6 firmware side is more open; the entry point for the firmware-side custom scene development documentation is <https://github.com/jueyuantech/jy_app> (firmware-side development docs). The **app-side** custom scene is carried by the `floatair-device` module and centers on "app registration + business packets".

### Key Calls

| Purpose | Call | Corresponding implementation |
| --- | --- | --- |
| Device API facade | `FADeviceApiV3` / `FADeviceApiV3Impl` | `H6DeviceManagerImpl` holds `h6DeviceApi` |
| Register apps in bulk | `FADeviceApiV3.start(Collection<FloatairApp>)` | `h6DeviceApi.start(appSpecs)` in `H6DeviceManagerImpl.onLinkConnected()` |
| Register a single app | `FADeviceApiV3.registerApp(FloatairApp, FloatairAppCallback)` → `FloatairAppHandle` | `H6DeviceManagerImpl.registerH6App(...)` |
| App descriptor | `new FloatairApp(int id, String name)` | Contains only the two fields `id` and `name` |
| Runtime core | `FADeviceApiV3.runtime()` → `FAH6Runtime` | State machine, handshake, send/receive, app registry `FAH6AppRegistry` |
| Extension client entry | `FADeviceApiV3.ext()` → `FAExtRawClient` | Produces `FAExtAppClient` or the per-scene `XxxExtClient` |
| App-level send | `FAExtAppClient.sendBizRequest(biz, cmd, data, callback)` / `sendBizPacketUnreliable(biz, cmd, data)` | Sends with its own `appId` |
| Handle-level send | `FloatairAppHandle.sendBizRequest(biz, cmd, data, callback)` | The handle returned by registration |
| Business packet structure | `FABizEnvelope` (`id` + `payload{seq, type, biz, cmd, data}`, msgpack) | For packet types see `FABizConstants` |

### Development Steps

1. **Define the app identifier**: assign a unique `FloatairApp(id, name)` to the custom scene, and agree with the device-side firmware on an app with the same name / ID.
2. **Register the app**: collect the app list (built-in scenes + custom entries) in `H6DeviceManagerImpl.buildH6AppSpecs()`, and register them in bulk via `h6DeviceApi.start(appSpecs)` inside `onLinkConnected()` after the link is connected; a single app may also be registered with `h6DeviceApi.registerApp(app, callback)` (for registration modes see "App Registration and Message Dispatch").
3. **Wait for the business channel to be ready**: business packets may be sent only after the `FAH6Runtime` state advances to `BIZ_READY` (`FADeviceApiV3.isBizReady()`).
4. **Wrap the scene client**: build `XxxExtClient` on top of `FAExtAppClient`, or obtain an app-level client via `FAExtRawClient.app(app)`, and assemble and send `biz` / `cmd` / `data`.
5. **Keep the protocol consistent**: the `biz` / `cmd` strings and the `data` field names and their value semantics must match the firmware side (see [floatair-device Device Protocol](../floatair-device.md)).

### Interaction Sequence

```mermaid
sequenceDiagram
    participant A as App(H6DeviceManagerImpl)
    participant R as FAH6Runtime
    participant X as FAExtAppClient / XxxExtClient
    participant V as Glasses(H6)

    Note over A,V: App registration
    A->>R: start(appSpecs) / registerApp(new FloatairApp(id, name), callback)
    R->>R: FAH6AppRegistry.register(appId → RegisteredApp)

    Note over R,V: Business handshake
    R->>V: sendHandshake(SystemControl)
    V-->>R: ACK
    R->>R: State advances to BIZ_READY

    Note over X,V: Custom business send
    A->>X: new XxxExtClient(ext)
    X->>R: sendBizRequest(appId, biz, cmd, data, cb)
    R->>V: biz / cmd / data (msgpack packet)
    V-->>R: ACK / NAK or biz report
    R-->>X: onSuccess / onError
```

### App Registration and Message Dispatch

The registration result directly affects two things: **whether business packets actively reported by the device can be dispatched to the app**, and **whether `appId` can be looked up by `name`**.

- **Registration timing**: the default list is collected in `H6DeviceManagerImpl.buildH6AppSpecs()`; after the link is connected, `onLinkConnected()` registers it in bulk into `FAH6AppRegistry` via `h6DeviceApi.start(appSpecs)` (at this point it is only a placeholder and `callback` is `null`); a custom app may also be registered individually after the link is connected via `h6DeviceApi.registerApp(app, callback)`.
- **The list is not reported to the firmware**: bulk registration is only a local registration on the app side, and the business handshake (`sendHandshake`) does not carry the app list, so the `appId` / `name` of a custom app must be **kept consistent separately on the app side and the firmware side**.
- **Device-side active reports**: business packets pushed from the device are looked up in the registry by `appId` and then dispatched; **reports from an unregistered `appId` are dropped outright** (for reliable packets an ACK is returned first and then the packet is dropped, and the firmware side does not retransmit), and no `FloatairAppCallback` is triggered.
- **Request–response is unaffected**: for a reliable request sent by `sendBizRequest`, its ACK / NAK responses are paired at the session layer by `seq` and do not go through the registry, so responses can be received even without registration; however, if the scene depends on data the device **actively pushes later** (status changes, chunked reports, etc.), it must be registered first.
- **Late registration**: a scene client wrapped by `FAExtAppClient` performs a late registration with `(id, name) + callback` when `register(callback)` is called; `ai` and `nav`, which are not in the default list, follow this path.

## H3 Custom Scene

- **Firmware side**: H3 does not currently support firmware-side custom development; **contact the vendor for custom development**.
- **App-side registration entry**: the registration entry for H3 custom features / scenes is in the `connect(BluetoothDevice)` flow of [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) — before `VNCommon.connect(device, VNConstant.DataPath.VER_2)`, app registration is completed through multiple `VNCommon.registerApp(...)` calls. This is the registration entry for H3 custom features / scenes.
- H3 device interaction goes uniformly through VenusSDK's `VNCommon` (static capabilities such as `setView`, `setGalleryFile`, etc.); the `FADeviceApiV3` / `FAH6Runtime` / `ExtClient` channels of H6 **do not exist**.

## H6 vs. H3 Differences

| Dimension | H6 | H3 |
| --- | --- | --- |
| Firmware-side custom development | Supported; the firmware side is an open project, see <https://github.com/jueyuantech/jy_app> | Not currently supported; requires contacting the vendor for custom development |
| App-side host module | `floatair-device` (app registration + business packets) | `VNCommon.registerApp(...)` in `H3DeviceManagerImpl.connect()` |
| App registration method | `FADeviceApiV3.start(...)` / `registerApp(FloatairApp, callback)` | `VNCommon.registerApp(...)` (registered in bulk before connecting) |
| Runtime | `FAH6Runtime` (state machine / handshake / session) | No separate runtime; uses `VNCommon` directly |
| Business send | `FAExtAppClient.sendBizRequest` / `sendBizPacketUnreliable` | No extension channel; uses `VNCommon` static methods |
| Packet model | `FABizEnvelope` (msgpack) | Packed by VenusSDK |
| Connection data channel | `VNConstant.DataPath.VER_3` | `VNConstant.DataPath.VER_2` |

## Notes

- **Cross-side coordination**: app (`appId`) allocation, packet structure and field names, `biz` / `cmd` strings, page-name mapping, error codes, etc. are all tightly coupled with the device-side firmware, and a change on either side must be synchronized on both.
- **Protocol consistency**: H6 business packets are encoded and decoded with msgpack, and field names are the encoding keys; the `data` structure / key names must match the firmware side (see "Cross-Side Modification Notes" in [floatair-device Device Protocol](../floatair-device.md)).
- **App registration conflict**: when the same `appId` is registered repeatedly on H6 with inconsistent callbacks, `registerApp` returns `null`.
- **Channel-ready prerequisite**: on H6, the business channel must enter `BIZ_READY` before sending normally; a reliable request sent while not ready fails in ways such as a timeout (`BIZ_TIMEOUT`).
- **Consistent integration surface**: whether custom or built-in, the app side routes uniformly through the `DeviceManager` facade by model, so that the same business lands on the respective channel for H6 / H3.

## Related Documents

- [floatair-device Device Protocol](../floatair-device.md)
- [Device Management](../device-management.md)
- [Device Capabilities-H6](../device-api-h6.md)
- [Device Capabilities-H3](../device-api-h3.md)
- [Architecture](../architecture.md)
