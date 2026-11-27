**English** | [简体中文](../zh-CN/scenes/navigation.md)

# Navigation

> Host page: [NaviActivity.java](../../app/src/main/java/com/jueyuantech/glasses/amap/NaviActivity.java) (extends AMap `AmapRouteActivity`).
> H6 extension app client: [NavExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/nav/NavExtClient.java).
> Device capability facade: [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java).

## Scene Goal

This scene covers: **navigation based on AMap, syncing navigation info to the glasses display**. The concrete device interactions are:

1. On entering the scene, **switch the glasses to the map view** (`DeviceManager.requestSetView(VNConstant.View.MAP, ...)`), and request to keep the screen on and start the keep-alive heartbeat.
2. Listen to the **remote view id**: when the glasses switch to `VNConstant.View.MAP`, the navigation view is considered ready and the first frame is sent.
3. Translate AMap callbacks into **navigation info sent to the glasses**, with two parallel implementations:
   - **Standard mode**: a full navigation snapshot (`updateNav` + `VNNavInfo`).
   - **Enhanced mode**: a three-state `setState` snapshot (idle / navigating / arrived) + a full `setMap` mini-map frame.
4. Enhanced mode **only applies to the H6 model**; other models always fall back to standard mode.

> Logic unrelated to device interaction (start/end point selection, route-calculation page, UI, TTS announcements, local road-net asset preparation, coordinate conversion, etc.) is covered in "Implementation Reference" at the end.
>
> The third-party service used by this scene only demonstrates the integration flow and its result; developers may replace it with another service of the same kind.

## Device Interaction Entry Points

Device interaction has three layers: **view and keep-alive (DeviceManager)**, **navigation send channel (NavRemoteSink)**, and **agent selection (NavSyncAgent.create)**.

| Purpose | Call |
| --- | --- |
| Switch the glasses to the map view | `DeviceManager.requestSetView(VNConstant.View.MAP, cb)` |
| Keep the screen on | `DeviceManager.requestSetScreenOnScope(1, null)` |
| Listen to the remote view id | `DeviceManager.addRemoteViewIdListener(listener)` |
| Keep-alive heartbeat | `DeviceManager.requestSendKeepAlive()` |
| Send a standard navigation snapshot | `NavRemoteSink.updateNav(VNNavInfo)` |
| Send a state snapshot (enhanced) | `NavRemoteSink.setState(Map<String,Object>)` |
| Send the mini-map (enhanced) | `NavRemoteSink.setMap(Map<String,Object>)` |

**Send channel**: the anonymous `NavRemoteSink` inside `NaviActivity` (`mRemoteSink`) decides how navigation data is sent:

- `updateNav`: on H6 it goes through `NavExtClient.sendUpdateNav(navInfo, null)`; on other models it goes through `VNCommon.updateNav(navInfo, null)`.
- `setState` / `setMap`: both go through `getNavExtClient()` (which internally uses `H6ClientProvider.getNavClient(...)`); if no client is available it returns `false`.

**Agent selection**: `NavSyncAgent.create(context, mode, sink)` creates `EnhancedNavSyncAgent` only when the mode is `ENHANCED` and the model is `DEVICE_MODEL_H6`; otherwise it creates `StandardNavSyncAgent`. So the enhanced channel (`setState` / `setMap`) effectively only takes effect on H6.

**Device → app entry**: when the glasses switch to the map view, `DeviceManager.handleRemoteViewChanged(VNConstant.View.MAP)` → `toMapAct()` starts `NaviActivity` via the AMap `AmapNaviPage.showRouteActivity(...)`.

Model check: `DeviceManager.getInstance().getBoundDeviceModel()`; `Constants.DEVICE_MODEL_H6 = 1`, `Constants.DEVICE_MODEL_H3 = 0`.

## H6 Integration

H6 supports both **standard mode** and **enhanced mode**; navigation info is sent over the **extension app channel**: the business app is `FloatairApp(VNConstant.View.MAP, "nav")`, and everything uses unreliable packets (`sendBizPacketUnreliable`).

### Key Calls

| Purpose | Call | Implementation |
| --- | --- | --- |
| Get the navigation client | `H6ClientProvider.getInstance().getNavClient(listener)` | `new NavExtClient(transport)`; returns an instance only after successful registration |
| Release the navigation client | `H6ClientProvider.getInstance().releaseNavClient(client)` | Called from `NaviActivity.onDestroy()` |
| Standard: send a navigation snapshot | `NavExtClient.sendUpdateNav(VNNavInfo, null)` | `sendBizPacketUnreliable(biz=null, cmd=updateNav)` |
| Enhanced: send a state snapshot | `NavExtClient.sendSetState(Map)` | `sendBizPacketUnreliable(biz="navigation", cmd=setState)` |
| Enhanced: send the mini-map | `NavExtClient.sendSetMap(Map)` | `sendBizPacketUnreliable(biz="navigation", cmd=setMap)` |
| Switch the map view / keep the screen on | `DeviceManager.requestSetView(MAP, ...)` → `requestSetScreenOnScope(1, null)` | Forwarded by `H6DeviceManagerImpl` to the device system capabilities |

Command constants (`NavExtClient`):

| Constant | Value |
| --- | --- |
| `CMD_UPDATE_NAV` | `updateNav` |
| `CMD_SET_STATE` | `setState` |
| `CMD_SET_MAP` | `setMap` |

**Standard mode payload (`VNNavInfo`, assembled by `StandardNavSyncAgent`)**: `setIconType`, turn icon, `setCurStepRetainDistance`, `setNextRoadName`, `setSpeed`, `setRemainDistance`, `setRemainTime`, `setNavMode(1)`. The turn icon is encoded only when the **icon type changes** (on H6 it uses `VNUtils.encodeBmpBytesFromChannel(bitmap, 48, 48, VNConstant.ColorChannel.G)` → `setIconBytes`).

**Enhanced mode payload (`Map`, assembled by `EnhancedNavSyncAgent`)**:

| Snapshot | Fields |
| --- | --- |
| Idle `setState` | `state=0`, `speed` |
| Navigating `setState` | `state=1`, `mode=1`, `speed`, `remainingDistance`, `remainingTime`, `arrivalTime`, `maneuverDistance`, `roadName`; `iconBytes` is attached when the turn icon changes |
| Arrived `setState` | `state=2`, `mode=1`, `distance`, `usedTime`, `averageSpeed`, `highestSpeed` |
| Mini-map `setMap` | `positionX`, `positionY`, `segments` (each row `[type, startX, startY, endX, endY]`; `type`: `0=road`, `1=route`) |

**Send cadence**: in standard mode, each send is followed by two retransmissions at `200ms` / `800ms`; in enhanced mode, `setState` while navigating is at least `500ms` apart (turn-icon changes are not throttled), and `setMap` is at least `1000ms` apart. When the view is not ready, standard mode buffers the data first and resends it in `onViewOpened()`; in enhanced mode, `onViewOpened()` first sends an idle state once and starts cruise-speed tracking.

> `sendUpdateNav` sends `cmd=updateNav` with `biz=null`, unlike `setState` / `setMap`, which use `biz="navigation"`; any change must stay consistent with the device-side firmware protocol.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant V as Glasses (H6)
    participant D as DeviceManager
    participant A as NaviActivity
    participant M as AMapNavi
    participant S as NavSyncAgent
    participant N as NavExtClient

    Note over V,A: Enter the map view from the glasses
    V->>D: Report remote view = MAP
    D->>A: handleRemoteViewChanged(MAP) → toMapAct() starts NaviActivity
    A->>A: NavModeResolver.resolveEffectiveMode()
    A->>S: NavSyncAgent.create(mode, mRemoteSink)
    A->>D: requestSetView(MAP, cb)
    D->>V: setView(MAP)
    V-->>D: onSuccess
    D-->>A: onSuccess → requestSetScreenOnScope(1) + onViewOpened()
    A->>D: addRemoteViewIdListener(cb)
    D->>V: requestSendKeepAlive() every 15s

    Note over M,N: Standard mode
    M->>A: onNaviInfoUpdate(info)
    A->>S: onNaviInfoUpdated(info, turnIcon, path)
    S->>N: sendUpdateNav(VNNavInfo, null)
    N->>V: biz(empty) / cmd=updateNav (unreliable packet)
    Note right of S: Two retransmissions at 200ms / 800ms

    Note over M,N: Enhanced mode (H6 only)
    M->>A: onStartNavi()
    A->>S: onStartNavi()
    M->>A: onNaviInfoUpdate(info)
    A->>S: onNaviInfoUpdated(info, turnIcon, path)
    S->>N: sendSetState(state=1)
    N->>V: biz=navigation / cmd=setState
    S->>N: sendSetMap(position + segments)
    N->>V: biz=navigation / cmd=setMap
    M->>A: onArriveDestination()
    A->>S: onArriveDestination()
    S->>N: sendSetState(state=2)
    N->>V: biz=navigation / cmd=setState
```

Enhanced mode three-state transitions (consistent with the text):

```mermaid
stateDiagram-v2
    [*] --> Idle: onViewOpened() → setState(state=0, speed=0)
    Idle --> Navigating: onStartNavi() resets stats and setMap(empty frame); first onNaviInfoUpdated → setState(state=1)
    Navigating --> Arrived: onArriveDestination() → setState(state=2) + setMap(empty frame)
    Arrived --> Idle: after 3s → setState(state=0, cruise speed)
```

## H3 Integration

H3 **only has standard mode**. The navigation snapshot does not go through `DeviceManager` / `H3DeviceManagerImpl`; instead, `NaviActivity.mRemoteSink.updateNav` calls VenusSDK's `VNCommon.updateNav(...)` directly; in this scene, `DeviceManager` only handles view switching and keep-alive.

### Key Calls

| Purpose | Call | Implementation |
| --- | --- | --- |
| Standard: send a navigation snapshot | `VNCommon.updateNav(navInfo, null)` | VenusSDK handles packet assembly and link delivery |
| Switch the map view | `DeviceManager.requestSetView(VNConstant.View.MAP, cb)` | `H3DeviceManagerImpl.requestSetView` → `VNCommon.setView(viewId, cb)` |
| Listen to the remote view id | `DeviceManager.addRemoteViewIdListener(listener)` | Same as above (implemented uniformly in the facade) |
| Keep-alive heartbeat | `DeviceManager.requestSendKeepAlive()` | `H3DeviceManagerImpl.sendKeepAlive` → `VNCommon.sendKeepAlive()` |
| Keep the screen on | `DeviceManager.requestSetScreenOnScope(1, null)` | Not supported on H3; `H3DeviceManagerImpl.setScreenOnScope` returns `BIZ_UNSUPPORTED` |

- The payload is the same as standard mode (`VNNavInfo`); the turn icon is encoded in the **non-H6 branch**: `VNUtils.encodeBmpBase64FromChannel(turnIcon, 48, 48, VNConstant.ColorChannel.G)` → `navInfo.setIconBitmap(...)`.
- The enhanced channel (`setState` / `setMap`) is never triggered on H3: `NavSyncAgent.create` does not create an `EnhancedNavSyncAgent` for H3.
- H3's `H3DeviceManagerImpl` has no navigation send method; do not look for `updateNav` in that implementation.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant V as Glasses (H3)
    participant D as DeviceManager
    participant A as NaviActivity
    participant M as AMapNavi
    participant S as NavSyncAgent
    participant C as VNCommon(VenusSDK)

    Note over V,A: Enter the map view from the glasses
    V->>D: Report remote view = MAP
    D->>A: handleRemoteViewChanged(MAP) → toMapAct() starts NaviActivity
    A->>S: NavSyncAgent.create(STANDARD, mRemoteSink)
    A->>D: requestSetView(MAP, cb)
    D->>C: setView(MAP)
    C->>V: setView(MAP)
    V-->>C: onSuccess
    C-->>A: onSuccess → onViewOpened()
    A->>D: addRemoteViewIdListener(cb)
    D->>C: requestSendKeepAlive() every 15s

    Note over M,C: Standard mode send
    M->>A: onNaviInfoUpdate(info)
    A->>S: onNaviInfoUpdated(info, turnIcon, path)
    S->>A: sink.updateNav(VNNavInfo)
    A->>C: VNCommon.updateNav(VNNavInfo, null)
    C->>V: navigation snapshot
```

## H6 vs. H3 Differences

| Aspect | H6 | H3 |
| --- | --- | --- |
| Effective mode | Standard + enhanced | Standard only |
| Standard navigation send | `NavExtClient.sendUpdateNav` (`biz=null` / `cmd=updateNav`) | `VNCommon.updateNav` |
| Enhanced channel | `NavExtClient.sendSetState` / `sendSetMap` (`biz=navigation`) | None |
| Client lifecycle | Requires `H6ClientProvider.getNavClient` / `releaseNavClient` | None |
| Remote view listener entry | Same facade `DeviceManager` (`setView` goes through H6 system capability) | Same facade `DeviceManager` (`setView` goes through `VNCommon.setView`) |
| Turn icon field | `setIconBytes(byte[])` | `setIconBitmap(base64 String)` |
| Keep screen on | `requestSetScreenOnScope(1, ...)` works | Not supported (`BIZ_UNSUPPORTED`) |
| Connection data path | `VNConstant.DataPath.VER_3` | `VNConstant.DataPath.VER_2` |

## Minimum Implementation Requirements

- The device is bound and the link handshake is complete; on H6, `H6DeviceManagerImpl.onLinkConnected()` must have run `H6ClientProvider.installTransport(...)`, otherwise `getNavClient` returns `null`.
- Check the model: `DeviceManager.getInstance().getBoundDeviceModel()` (`DEVICE_MODEL_H6=1` / `DEVICE_MODEL_H3=0`).
- Mode resolution: `NavModeResolver.resolveEffectiveMode()`; a device matching the signature `("JYTek","H6","jytek")` is forced to `ENHANCED`, otherwise it reads MMKV `Constants.MMKV_NAV_INFO_MODE_KEY` (`0=standard`, `1=enhanced`, default standard).
- Enhanced mode depends on the local road-net asset package: `setMap` should not be sent when the assets are not ready. Currently, when the entry path's `requiresRoadDataGate()` is true (enhanced **and** H6), it goes through `enterWithoutMap()` → `setMapEnabled(false)`, i.e. the **mini-map is not sent for now**.
- The AMap Key and location permission are required (both standard and enhanced rely on AMap navigation callbacks and location).
- Every device operation must provide a `VNCommonCallBack` (`onDelivered` / `onSuccess` / `onError`).

## Implementation Reference

| File | Description |
| --- | --- |
| [NaviActivity.java](../../app/src/main/java/com/jueyuantech/glasses/amap/NaviActivity.java) | Navigation scene page: view switching, keep-alive, `NavRemoteSink` sending, and converting AMap callbacks to `NavSyncAgent` |
| [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | Device capability facade (view / keep screen on / keep-alive / remote view listening) |
| [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) | H6 implementation; forwards `setView` / `sendKeepAlive` / `setScreenOnScope` |
| [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) | H3 implementation; forwards `setView` / `sendKeepAlive` to `VNCommon` |
| [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) | H6 extension client sharing and lifecycle management (`getNavClient` / `releaseNavClient`) |
| [NavExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/nav/NavExtClient.java) | H6 navigation extension app client (`sendUpdateNav` / `sendSetState` / `sendSetMap`) |
| [FAExtAppClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java) | Extension app client base class (registration / `sendBizPacketUnreliable`) |
| [NavSyncAgent.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavSyncAgent.java) | Sync agent interface and factory (`create`) |
| [StandardNavSyncAgent.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/StandardNavSyncAgent.java) | Standard mode implementation (`updateNav` + retransmission) |
| [EnhancedNavSyncAgent.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/EnhancedNavSyncAgent.java) | Enhanced mode implementation (`setState` three states + `setMap`) |
| [NavRemoteSink.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavRemoteSink.java) | Navigation send channel interface |
| [NavTextFormatter.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavTextFormatter.java) | Navigation text formatting (distance / duration / speed) |
| [NavModeResolver.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavModeResolver.java) | Resolves the effective mode |
| [NavInfoMode.java](../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavInfoMode.java) | Mode enum (`STANDARD` / `ENHANCED`) |
| [PhoneSpeedTracker.java](../../app/src/main/java/com/jueyuantech/glasses/amap/PhoneSpeedTracker.java) | Enhanced mode cruise-speed collection (system location) |
| [NavigationMiniMapEncoder.java](../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/NavigationMiniMapEncoder.java) | Mini-map encoding (`223×167`, north-up) |
| [RoadRepository.java](../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/RoadRepository.java) | Local road-net reading (enhanced mode base map) |
| [ChinaCoordinateConverter.java](../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/ChinaCoordinateConverter.java) | GCJ-02 / WGS-84 conversion |
| [RoadDataPackageManager.java](../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/RoadDataPackageManager.java) | Local road-net asset package management |
| [Constants.java](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | Model and navigation mode constants |
