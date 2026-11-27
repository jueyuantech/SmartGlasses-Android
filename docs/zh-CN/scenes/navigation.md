[English](../../scenes/navigation.md) | **简体中文**

# 导航（Navigation）

> 承载页面：[NaviActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/NaviActivity.java)（继承高德 `AmapRouteActivity`）。
> H6 扩展应用客户端：[NavExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/nav/NavExtClient.java)。
> 设备能力门面：[DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)。

## 场景目标

本场景介绍：**基于高德地图（AMap）导航，把导航信息同步到眼镜显示**。围绕设备的具体交互有：

1. 进入场景时让**眼镜切到地图视图**（`DeviceManager.requestSetView(VNConstant.View.MAP, ...)`），并请求屏幕常亮、启动保活心跳。
2. 监听**远端视图号**：眼镜切到 `VNConstant.View.MAP` 时视为导航视图已就绪，触发首帧下发。
3. 把高德回调翻译为**向眼镜下发导航信息**，有两套并列实现：
   - **标准模式**：完整导航快照（`updateNav` + `VNNavInfo`）。
   - **增强模式**：`setState` 三态快照（空闲 / 导航中 / 已到达）+ `setMap` 小地图完整帧。
4. 增强模式**仅对 H6 机型生效**，其余机型一律回落标准模式。

> 与设备交互无关的逻辑（起终点选择、算路页面、UI、TTS 播报、本地路网资源包准备、坐标转换等）见文末「实现参考」。
>
> 本场景依赖的第三方服务仅用于演示接入流程与实现效果，开发者可参照替换为其他同类服务。

## 设备交互入口

设备交互分三层：**视图与保活（DeviceManager）**、**导航下发通道（NavRemoteSink）**、**代理选择（NavSyncAgent.create）**。

| 目的 | 调用 |
| --- | --- |
| 切换眼镜到地图视图 | `DeviceManager.requestSetView(VNConstant.View.MAP, cb)` |
| 屏幕常亮 | `DeviceManager.requestSetScreenOnScope(1, null)` |
| 监听远端视图号 | `DeviceManager.addRemoteViewIdListener(listener)` |
| 保活心跳 | `DeviceManager.requestSendKeepAlive()` |
| 下发标准导航快照 | `NavRemoteSink.updateNav(VNNavInfo)` |
| 下发状态快照（增强） | `NavRemoteSink.setState(Map<String,Object>)` |
| 下发小地图（增强） | `NavRemoteSink.setMap(Map<String,Object>)` |

**下发通道**：`NaviActivity` 内的匿名 `NavRemoteSink`（`mRemoteSink`）决定导航数据的下发方式：

- `updateNav`：H6 走 `NavExtClient.sendUpdateNav(navInfo, null)`，其余机型走 `VNCommon.updateNav(navInfo, null)`。
- `setState` / `setMap`：统一经 `getNavExtClient()`（内部走 `H6ClientProvider.getNavClient(...)`）；取不到客户端返回 `false`。

**代理选择**：`NavSyncAgent.create(context, mode, sink)` 仅在「模式为 `ENHANCED` 且机型为 `DEVICE_MODEL_H6`」时创建 `EnhancedNavSyncAgent`，否则创建 `StandardNavSyncAgent`。因此增强通道（`setState` / `setMap`）实际只在 H6 上生效。

**设备 → App 入口**：眼镜切到地图视图时，`DeviceManager.handleRemoteViewChanged(VNConstant.View.MAP)` → `toMapAct()` 通过高德 `AmapNaviPage.showRouteActivity(...)` 启动 `NaviActivity`。

机型判定：`DeviceManager.getInstance().getBoundDeviceModel()`；`Constants.DEVICE_MODEL_H6 = 1`、`Constants.DEVICE_MODEL_H3 = 0`。

## H6 对接

H6 同时支持**标准模式**与**增强模式**，导航信息经**扩展应用通道**下发：业务应用为 `FloatairApp(VNConstant.View.MAP, "nav")`，全部用不可靠报文（`sendBizPacketUnreliable`）。

### 关键调用

| 目的 | 调用 | 对应实现 |
| --- | --- | --- |
| 获取导航客户端 | `H6ClientProvider.getInstance().getNavClient(listener)` | `new NavExtClient(transport)`，注册成功才返回实例 |
| 释放导航客户端 | `H6ClientProvider.getInstance().releaseNavClient(client)` | `NaviActivity.onDestroy()` 调用 |
| 标准：下发导航快照 | `NavExtClient.sendUpdateNav(VNNavInfo, null)` | `sendBizPacketUnreliable(biz=null, cmd=updateNav)` |
| 增强：下发状态快照 | `NavExtClient.sendSetState(Map)` | `sendBizPacketUnreliable(biz="navigation", cmd=setState)` |
| 增强：下发小地图 | `NavExtClient.sendSetMap(Map)` | `sendBizPacketUnreliable(biz="navigation", cmd=setMap)` |
| 切换地图视图 / 常亮 | `DeviceManager.requestSetView(MAP, ...)` → `requestSetScreenOnScope(1, null)` | 由 `H6DeviceManagerImpl` 转发到设备系统能力 |

命令常量（`NavExtClient`）：

| 常量 | 值 |
| --- | --- |
| `CMD_UPDATE_NAV` | `updateNav` |
| `CMD_SET_STATE` | `setState` |
| `CMD_SET_MAP` | `setMap` |

**标准模式载荷（`VNNavInfo`，`StandardNavSyncAgent` 组装）**：`setIconType`、转向图、`setCurStepRetainDistance`、`setNextRoadName`、`setSpeed`、`setRemainDistance`、`setRemainTime`、`setNavMode(1)`。转向图仅在**图标类型变化**时编码（H6 走 `VNUtils.encodeBmpBytesFromChannel(bitmap, 48, 48, VNConstant.ColorChannel.G)` → `setIconBytes`）。

**增强模式载荷（`Map`，`EnhancedNavSyncAgent` 组装）**：

| 快照 | 字段 |
| --- | --- |
| 空闲 `setState` | `state=0`、`speed` |
| 导航中 `setState` | `state=1`、`mode=1`、`speed`、`remainingDistance`、`remainingTime`、`arrivalTime`、`maneuverDistance`、`roadName`；转向图变化时附 `iconBytes` |
| 已到达 `setState` | `state=2`、`mode=1`、`distance`、`usedTime`、`averageSpeed`、`highestSpeed` |
| 小地图 `setMap` | `positionX`、`positionY`、`segments`（每行 `[type, startX, startY, endX, endY]`，`type`：`0=道路`、`1=路线`） |

**下发节奏**：标准模式每次下发补 `200ms` / `800ms` 两次重发；增强模式 `setState` 导航中至少间隔 `500ms`（转向图变化不受限），`setMap` 至少间隔 `1000ms`。视图未就绪时标准模式先暂存、`onViewOpened()` 时补发；增强模式 `onViewOpened()` 先下发一次空闲态并开始巡航速度追踪。

> `sendUpdateNav` 以 `biz=null` 发送 `cmd=updateNav`，与 `setState` / `setMap` 使用 `biz="navigation"` 不同，改动时需与设备端固件协议保持一致。

### 交互时序

```mermaid
sequenceDiagram
    participant V as 眼镜(H6)
    participant D as DeviceManager
    participant A as NaviActivity
    participant M as AMapNavi
    participant S as NavSyncAgent
    participant N as NavExtClient

    Note over V,A: 从眼镜进入地图视图
    V->>D: 上报远端视图 = MAP
    D->>A: handleRemoteViewChanged(MAP) → toMapAct() 启动 NaviActivity
    A->>A: NavModeResolver.resolveEffectiveMode()
    A->>S: NavSyncAgent.create(mode, mRemoteSink)
    A->>D: requestSetView(MAP, cb)
    D->>V: setView(MAP)
    V-->>D: onSuccess
    D-->>A: onSuccess → requestSetScreenOnScope(1) + onViewOpened()
    A->>D: addRemoteViewIdListener(cb)
    D->>V: requestSendKeepAlive() 每 15s

    Note over M,N: 标准模式
    M->>A: onNaviInfoUpdate(info)
    A->>S: onNaviInfoUpdated(info, turnIcon, path)
    S->>N: sendUpdateNav(VNNavInfo, null)
    N->>V: biz(空) / cmd=updateNav（不可靠报文）
    Note right of S: 补 200ms / 800ms 两次重发

    Note over M,N: 增强模式（仅 H6）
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

增强模式三态转换（与文字一致）：

```mermaid
stateDiagram-v2
    [*] --> 空闲: onViewOpened() → setState(state=0, speed=0)
    空闲 --> 导航中: onStartNavi() 复位统计并 setMap(空帧)；首个 onNaviInfoUpdated → setState(state=1)
    导航中 --> 已到达: onArriveDestination() → setState(state=2) + setMap(空帧)
    已到达 --> 空闲: 3s 后 → setState(state=0, 巡航速度)
```

## H3 对接

H3 **只有标准模式**。导航快照不经过 `DeviceManager` / `H3DeviceManagerImpl`，而是由 `NaviActivity.mRemoteSink.updateNav` 直连 VenusSDK 的 `VNCommon.updateNav(...)`；`DeviceManager` 在该场景只负责视图切换与保活。

### 关键调用

| 目的 | 调用 | 对应实现 |
| --- | --- | --- |
| 标准：下发导航快照 | `VNCommon.updateNav(navInfo, null)` | VenusSDK 负责组包与链路下发 |
| 切换地图视图 | `DeviceManager.requestSetView(VNConstant.View.MAP, cb)` | `H3DeviceManagerImpl.requestSetView` → `VNCommon.setView(viewId, cb)` |
| 监听远端视图号 | `DeviceManager.addRemoteViewIdListener(listener)` | 同上（门面统一实现） |
| 保活心跳 | `DeviceManager.requestSendKeepAlive()` | `H3DeviceManagerImpl.sendKeepAlive` → `VNCommon.sendKeepAlive()` |
| 屏幕常亮 | `DeviceManager.requestSetScreenOnScope(1, null)` | H3 **不支持**，`H3DeviceManagerImpl.setScreenOnScope` 返回 `BIZ_UNSUPPORTED` |

- 载荷与标准模式一致（`VNNavInfo`）；转向图在**非 H6 分支**编码：`VNUtils.encodeBmpBase64FromChannel(turnIcon, 48, 48, VNConstant.ColorChannel.G)` → `navInfo.setIconBitmap(...)`。
- 增强通道（`setState` / `setMap`）在 H3 上不会被触发：`NavSyncAgent.create` 不会为 H3 创建 `EnhancedNavSyncAgent`。
- H3 的 `H3DeviceManagerImpl` 无导航下发方法；不要在该实现里寻找 `updateNav`。

### 交互时序

```mermaid
sequenceDiagram
    participant V as 眼镜(H3)
    participant D as DeviceManager
    participant A as NaviActivity
    participant M as AMapNavi
    participant S as NavSyncAgent
    participant C as VNCommon(VenusSDK)

    Note over V,A: 从眼镜进入地图视图
    V->>D: 上报远端视图 = MAP
    D->>A: handleRemoteViewChanged(MAP) → toMapAct() 启动 NaviActivity
    A->>S: NavSyncAgent.create(STANDARD, mRemoteSink)
    A->>D: requestSetView(MAP, cb)
    D->>C: setView(MAP)
    C->>V: setView(MAP)
    V-->>C: onSuccess
    C-->>A: onSuccess → onViewOpened()
    A->>D: addRemoteViewIdListener(cb)
    D->>C: requestSendKeepAlive() 每 15s

    Note over M,C: 标准模式下发
    M->>A: onNaviInfoUpdate(info)
    A->>S: onNaviInfoUpdated(info, turnIcon, path)
    S->>A: sink.updateNav(VNNavInfo)
    A->>C: VNCommon.updateNav(VNNavInfo, null)
    C->>V: 导航快照
```

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 生效模式 | 标准 + 增强 | 仅标准 |
| 标准导航下发 | `NavExtClient.sendUpdateNav`（`biz=null` / `cmd=updateNav`） | `VNCommon.updateNav` |
| 增强通道 | `NavExtClient.sendSetState` / `sendSetMap`（`biz=navigation`） | 无 |
| 客户端生命周期 | 需 `H6ClientProvider.getNavClient` / `releaseNavClient` | 无 |
| 远端视图监听入口 | 同一门面 `DeviceManager`（`setView` 走 H6 系统能力） | 同一门面 `DeviceManager`（`setView` 走 `VNCommon.setView`） |
| 转向图字段 | `setIconBytes(byte[])` | `setIconBitmap(base64 String)` |
| 屏幕常亮 | `requestSetScreenOnScope(1, ...)` 生效 | 不支持（`BIZ_UNSUPPORTED`） |
| 连接数据通道 | `VNConstant.DataPath.VER_3` | `VNConstant.DataPath.VER_2` |

## 最小实现条件

- 设备已绑定且链路握手完成；H6 需 `H6DeviceManagerImpl.onLinkConnected()` 已执行 `H6ClientProvider.installTransport(...)`，否则 `getNavClient` 返回 `null`。
- 判定机型：`DeviceManager.getInstance().getBoundDeviceModel()`（`DEVICE_MODEL_H6=1` / `DEVICE_MODEL_H3=0`）。
- 模式解析：`NavModeResolver.resolveEffectiveMode()`，命中签名 `("JYTek","H6","jytek")` 的设备强制 `ENHANCED`，否则读 MMKV `Constants.MMKV_NAV_INFO_MODE_KEY`（`0=标准`、`1=增强`，默认标准）。
- 增强模式依赖本地路网资源包：资源未就绪时不应发送 `setMap`。当前进入路径 `requiresRoadDataGate()` 为真（增强 **且** H6）时走 `enterWithoutMap()` → `setMapEnabled(false)`，即**暂不发送小地图**。
- 高德 Key 与定位权限必需（标准/增强均依赖高德导航回调与定位）。
- 每次设备操作都要提供 `VNCommonCallBack`（`onDelivered` / `onSuccess` / `onError`）。

## 实现参考

| 文件 | 说明 |
| --- | --- |
| [NaviActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/NaviActivity.java) | 导航场景页：视图切换、保活、`NavRemoteSink` 下发、高德回调转 `NavSyncAgent` |
| [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | 设备能力门面（视图 / 常亮 / 保活 / 远端视图监听） |
| [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) | H6 实现，`setView` / `sendKeepAlive` / `setScreenOnScope` 转发 |
| [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) | H3 实现，`setView` / `sendKeepAlive` 转发到 `VNCommon` |
| [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) | H6 扩展客户端共享与生命周期管理（`getNavClient` / `releaseNavClient`） |
| [NavExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/nav/NavExtClient.java) | H6 导航扩展应用客户端（`sendUpdateNav` / `sendSetState` / `sendSetMap`） |
| [FAExtAppClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java) | 扩展应用客户端基类（注册 / `sendBizPacketUnreliable`） |
| [NavSyncAgent.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavSyncAgent.java) | 同步代理接口与工厂（`create`） |
| [StandardNavSyncAgent.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/StandardNavSyncAgent.java) | 标准模式实现（`updateNav` + 重发） |
| [EnhancedNavSyncAgent.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/EnhancedNavSyncAgent.java) | 增强模式实现（`setState` 三态 + `setMap`） |
| [NavRemoteSink.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavRemoteSink.java) | 导航下发通道接口 |
| [NavTextFormatter.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavTextFormatter.java) | 导航文字格式（距离 / 时长 / 速度） |
| [NavModeResolver.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavModeResolver.java) | 实际生效模式解析 |
| [NavInfoMode.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/sync/NavInfoMode.java) | 模式枚举（`STANDARD` / `ENHANCED`） |
| [PhoneSpeedTracker.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/PhoneSpeedTracker.java) | 增强模式巡航速度采集（系统定位） |
| [NavigationMiniMapEncoder.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/NavigationMiniMapEncoder.java) | 小地图编码（`223×167` 北向朝上） |
| [RoadRepository.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/RoadRepository.java) | 本地路网读取（增强模式底图） |
| [ChinaCoordinateConverter.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/ChinaCoordinateConverter.java) | GCJ-02 / WGS-84 互转 |
| [RoadDataPackageManager.java](../../../app/src/main/java/com/jueyuantech/glasses/amap/roadnet/RoadDataPackageManager.java) | 本地路网资源包管理 |
| [Constants.java](../../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | 机型与导航模式常量 |
