[English](../device-management.md) | **简体中文**

# 设备管理（DeviceManager）

本文档说明示例 App 的设备管理门面 `DeviceManager`，覆盖以下能力：搜索绑定、连接与自动重连、设备信息（`deviceInfo`）、设备配置（`systemConfig`）、状态变化（`systemStatus`）。

逐项设备能力（动作与唤醒、HomeMenu、显示、系统配置等）见 [设备能力-H6](./device-api-h6.md) 与 [设备能力-H3](./device-api-h3.md)；H6 应用内业务协议见 [floatair-device 设备协议](./floatair-device.md)；工程分层见 [架构说明](./architecture.md)。

---

## 概述

`DeviceManager` 位于 `:app` 模块的 `device` 包，是整个 App 访问眼镜设备的**唯一门面单例**。它向上层（Activity / Service / 场景代码）暴露统一的搜索绑定、连接管理与状态缓存接口，向下按设备型号分派到 H6 / H3 两套实现；H6 型号再叠加一层由 [`floatair-device`](./floatair-device.md) 模块提供的应用内业务协议。

眼镜侧业务链路走 SPP；仅眼镜盒相关连接与 OTA 使用 BLE。

```
┌──────────────────────────────────────────────────────────┐
│ Activity / Scene                                          │
│      └── DeviceManager（public 单例门面）                   │
│            ├── deviceServiceListeners / deviceStatusListeners ...
│            └── IDeviceManagerImpl（包内可见抽象）            │
│                 ├── H6DeviceManagerImpl ── FADeviceApiV3    │
│                 │         └── H6ClientProvider（ExtClient） │
│                 └── H3DeviceManagerImpl ── VNCommon         │
└──────────────────────────────────────────────────────────┘
```

### 核心类

| 类 | 可见性 | 职责 |
| --- | --- | --- |
| `DeviceManager` | `public` | 单例门面：绑定状态、连接/重连、状态缓存、监听器分发 |
| `IDeviceManagerImpl` | 包内可见（`interface`） | 设备实现抽象：连接生命周期、握手、状态回调 |
| `H6DeviceManagerImpl` | 包内可见 | H6 型号实现，调用 `FADeviceApiV3`（来自 `:floatair-device`） |
| `H3DeviceManagerImpl` | 包内可见 | H3 型号实现，直接调用 `VNCommon` |
| `DeviceConnectionStage` | `public` | 连接阶段常量 |
| `H6ClientProvider` | `public` | H6 各业务场景扩展客户端（ExtClient）的持有与生命周期管理 |

### H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 眼镜侧数据通道 | `VNCommon.connect(device, VNConstant.DataPath.VER_3)` | `VNCommon.connect(device, VNConstant.DataPath.VER_2)` |
| 连接前注册 | 连接前不注册；链路连通后由 `h6DeviceApi.start(appSpecs)` 批量登记应用（清单来自 `buildH6AppSpecs()`），也可由各场景单独注册；未登记 `appId` 的上报会被丢弃 | 通过 `VNCommon.registerApp(...)` 注册自定义功能/场景应用，随后发起连接 |
| 状态上报来源 | 运行时事件 + `FASystemIndListener`（SystemInd 主动上报） | `VNDeviceStatusListener` / `VNDeviceUnsolicitedListener`（H3 不支持助手回调，`VNDeviceAssistantListener` 不会触发） |
| 连接阶段 | 含 `HANDSHAKE_READY` 阶段 | 无 `HANDSHAKE_READY` 阶段（握手就绪即 `BIZ_READY`） |
| 部分能力 | 支持 | 部分能力返回 `FAErrorCodes.BIZ_UNSUPPORTED`（见 [设备能力-H3](./device-api-h3.md)） |

> 型号取值见 `Constants.DEVICE_MODEL_*`：`DEVICE_MODEL_UNKNOWN = -1`、`DEVICE_MODEL_H3 = 0`、`DEVICE_MODEL_H6 = 1`、`DEVICE_MODEL_DEFAULT = DEVICE_MODEL_H6`。
>
> H3 自定义功能 / 场景的注册入口说明见《[自定义场景开发](./scenes/custom-scene-development.md)》。

---

## 初始化

初始化集中在 `MyApplication.initApp()`（见 [MyApplication.java](../../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)）：

```
MyApplication.onCreate()
  ├─ MMKV.initialize() / MmkvUtil 初始化 / 深色模式恢复 / Assistant* 初始化
  └─ if (isAgreementAccepted()) initApp()
        ├─ initExternalFilesDir()
        ├─ VNSDK.init(context, options)   // 底层 SDK 初始化
        ├─ DeviceManager.init(context)    // 设备管理门面
        ├─ UserManager.init() / SttWorker.init() / ... / NotificationPushManager.init()
        └─ startForegroundService(HomeService)
```

`DeviceManager` 入口方法：

| 方法 | 用途 |
| --- | --- |
| `static void init(Context context)` | 初始化；幂等，重复调用只保留首次的实例 |
| `static DeviceManager getInstance()` | 获取单例；未初始化抛 `IllegalStateException` |
| `static boolean isInitialized()` | 是否已初始化 |
| `static DeviceManager peekInstance()` | 可能返回 `null` 的单例获取 |
| `void initDevice()` | 手动重试初始化/连接流程（已初始化则直接返回） |

`DeviceManager` 私有构造过程：

1. 保存 `applicationContext`；
2. 从 MMKV 读取用户自动连接开关 `userAutoConnectEnabled`（key `"userAutoConnectEnabled"`，默认 `true`）；
3. `registerActivityLifecycleCallbacks()`：注册 Activity 生命周期回调，记录存活的导航页，供远程回首页时直接关闭；
4. `initDevice()`；
5. `initKeepAliveWakeLock()`：创建 `PowerManager.PARTIAL_WAKE_LOCK`，tag 为 `"Glasses:VNKeepAlive"`，`setReferenceCounted(false)`；
6. 若已绑定设备，对当前型号实现调用 `activate()`；
7. 注册默认 AI 助手监听器（把设备侧 AI 助手开/合/关键词唤醒转给 `AssistantController`）。

`initDevice()` 触发条件（全部满足才执行）：

- 已绑定设备（`isBound()`）；
- 蓝牙权限已授予（Android 12+ 需 `BLUETOOTH_SCAN` + `BLUETOOTH_CONNECT`；Android 6+ 需 `ACCESS_FINE_LOCATION`）；
- 尚未初始化过（内部 `isInitAlready`）；
- 满足 `shouldAutoConnect()`（即 `userAutoConnectEnabled && !temporaryReconnectSuppressed`）。

满足时调用 `scheduleReconnect(0)` 立即发起一次自动连接。

---

## 搜索绑定

### 搜索 / 发现

搜索与发现属于 UI 层职责，由示例页 [Scan2Activity.java](../../app/src/main/java/com/jueyuantech/glasses/Scan2Activity.java) 实现，未封装进 `DeviceManager`。该页执行的是**经典蓝牙搜索发现**：

- 注册 `BluetoothAdapter.ACTION_DISCOVERY_STARTED` / `ACTION_DISCOVERY_FINISHED` / `BluetoothDevice.ACTION_FOUND` 广播，调用 `bluetoothAdapter.startDiscovery()` 搜索附近设备，`cancelDiscovery()` 停止搜索；
- 额外通过 `BluetoothProfile` 代理读取系统已连接设备（`getProfileProxy(...).getConnectedDevices()`，A2DP / HEADSET / HEALTH）；
- 列表项仅收集具备经典蓝牙类型的设备（`device.getType() & DEVICE_TYPE_CLASSIC`）。

选中设备后：

1. 调用 `DeviceManager.getInstance().connect(device, model)` 发起连接；
2. 轮询 `getDeviceConnectionStage()` 展示连接阶段；
3. 通过 `isLinkHandshakeReady()` 判定握手就绪后，调用 `setBoundDevice(curDevice, model)` 完成持久化绑定。

绑定与设备连接状态解耦，示例流程以握手就绪作为绑定时机。

### 设备绑定

| 方法 | 说明 |
| --- | --- |
| `boolean isBound()` | 是否已绑定设备（以 `"boundedDevice"` 是否存在为准） |
| `void setBoundDevice(BluetoothDevice device, int model)` | 保存绑定设备与型号；若当前连接已握手就绪则保持连接并刷新设备信息，否则重置实现并 `initDevice()` |
| `BluetoothDevice getBoundDevice()` | 读取已绑定设备 |
| `int getBoundDeviceModel()` | 读取已绑定型号，缺省返回 `Constants.DEVICE_MODEL_UNKNOWN` |
| `void removeBoundDevice()` | 解绑：清除绑定 key 与设备信息缓存、重置连接状态、释放保活 WakeLock |

### 眼镜盒绑定

| 方法 | 说明 |
| --- | --- |
| `boolean isCaseBound()` | 是否已绑定眼镜盒（以 `"boundCaseAddress"` 是否存在为准） |
| `void setBoundCase(String name, String address)` | 保存眼镜盒名称与地址（`null` 归一化为空串） |
| `String getBoundCaseName()` | 读取名称；名称为空时回退为地址 |
| `String getBoundCaseAddress()` | 读取地址（空串返回 `null`） |
| `void removeBoundCase()` | 清除眼镜盒绑定 |

### MMKV 持久化 key

| key | 内容 | 写入方 |
| --- | --- | --- |
| `"boundedDevice"` | 已绑定 `BluetoothDevice`（Parcelable） | `setBoundDevice` |
| `"boundedDeviceModel"` | 已绑定设备型号 | `setBoundDevice` |
| `"boundedDeviceInfo"` | 设备信息 `VNDeviceInfo` 缓存 | `fetchDeviceInfoIfNull` |
| `"userAutoConnectEnabled"` | 用户全局自动连接开关 | `setUserAutoConnectEnabled` |
| `"boundCaseName"` | 眼镜盒名称 | `setBoundCase` |
| `"boundCaseAddress"` | 眼镜盒地址 | `setBoundCase` |

---

## 连接与自动重连

`DeviceManager` 区分两条连接链路：

- **自动连接链路**（后台/重启后）：由 `shouldAutoConnect()` 决定是否发起，失败后周期重试；
- **手动连接链路**（用户触发）：带前台“搜索连接中”态与超时回退。

### 主动连接

| 方法 | 说明 |
| --- | --- |
| `void connect(BluetoothDevice device, int model)` | 底层连接入口：按型号取实现、`activate()`、`impl.connect(device)`；`device == null` 时直接返回 |
| `void connectBoundDevice()` | 自动链路：校验绑定与权限后连接已绑定设备 |
| `void connectBoundDeviceManually()` | 手动链路：启动超时并连接已绑定设备 |
| `void disconnectCurrentDevice()` | 统一主动断开：清理自动/手动连接态并调用 `impl.disconnect()` |
| `boolean isDeviceConnected()` | 是否已连接（内部连接态 == `VNConstant.ServiceState.CONNECT_SUCCESS`） |

`connect(device, model)` 内部流程：

```java
public void connect(@Nullable BluetoothDevice device, int model) {
    if (device == null) {
        // 直接进入空连接态
        return;
    }
    manualConnectTimedOut = false;
    IDeviceManagerImpl impl = ensureDeviceManagerImplByModel(model);
    activeDeviceManagerImpl = impl;
    impl.activate();
    impl.connect(device);
}
```

H3 在 `connect(device)` 中先通过 `VNCommon.registerApp(...)` 注册自定义功能 / 场景应用，随后执行 `VNCommon.connect(device, VNConstant.DataPath.VER_2)`；H6 的 `connect(device)` 在连接前不注册应用，链路连通后在 `onLinkConnected()` 中先由 `h6DeviceApi.start(appSpecs)` 批量登记应用（清单来自 `buildH6AppSpecs()`，含内置场景与自定义条目），再启动 `FADeviceApiV3` 运行时并将扩展传输层安装到 `H6ClientProvider`。除批量登记外，未列入默认清单的应用（如 `ai`、`nav`）也可由各场景在使用前经 `h6DeviceApi.registerApp(app, callback)` 单独注册。未登记 `appId` 的设备主动上报会被丢弃，规则见 [自定义场景开发](./scenes/custom-scene-development.md)。

### 自动重连

1. 断线时收到实现的 `onDisconnected(state)` → `handleDisconnectedState(state)`：
   - 更新连接态并通知 `DeviceServiceListener`；
   - 释放保活 WakeLock、重置状态、清空系统配置缓存；
   - 若 `shouldAutoConnect()` 为真 → `scheduleReconnect(1000 * 5L)`，即 **5 秒后重试**；否则关闭自动重连展示态。
2. `scheduleReconnect(delayMs)` 置 `autoReconnectInProgress = true`（维持“搜索连接中”展示），并按延迟发送内部 `MSG_CONNECT`。
3. 连接就绪（实现回调 `onReady()`）→ `handleActiveImplReady()`：清除待发连接消息、关闭自动/手动连接态，随后依次拉取系统状态（立即）、设备信息（+500ms）、系统配置（+800ms）。

### 手动连接与超时

- `connectBoundDeviceManually()` 置 `manualConnectInProgress = true`，并通过 `MSG_MANUAL_CONNECT_TIMEOUT` 启动超时，超时常量 `MANUAL_CONNECT_TIMEOUT_MS = 15_000L`（15 秒）。
- 超时回调 `handleManualConnectTimeout()`：若仍在手动连接且未连接，则置 `manualConnectTimedOut = true` 并调用 `impl.disconnect()` 断开。
- 查询连接阶段时，若 `manualConnectTimedOut && !isDeviceConnected()`，`getDeviceConnectionStage()` 直接返回 `DISCONNECTED`。

### 两个重连压制开关

| 开关 | 字段 | 作用域 | 写入口 |
| --- | --- | --- | --- |
| 用户全局自动连接开关 | `userAutoConnectEnabled` | 持久化（MMKV `"userAutoConnectEnabled"`） | `setUserAutoConnectEnabled(boolean)` / `isUserAutoConnectEnabled()` |
| 临时压制 | `temporaryReconnectSuppressed` | 仅运行期（如 OTA 等流程） | `setTemporaryReconnectSuppressed(boolean)` |

- `shouldAutoConnect() = userAutoConnectEnabled && !temporaryReconnectSuppressed`。
- `isAutoConnect()` 等价于 `shouldAutoConnect()`；`setAutoConnect(boolean)` 等价于 `setTemporaryReconnectSuppressed(!autoConnect)`。
- 关闭全局开关或压制重连时，移除待发连接消息并关闭自动重连展示态；重新打开时按条件立即发起连接。

### 连接态查询

| 方法 | 说明 |
| --- | --- |
| `boolean isAutoReconnectInProgress()` | 是否处于自动重连周期 |
| `boolean isManualConnectInProgress()` | 是否处于手动连接尝试 |
| `boolean isConnectionAttemptInProgress()` | 任一连接尝试进行中 |
| `boolean isLinkHandshakeReady()` | 链路握手是否就绪（委托实现） |
| `int getDeviceConnectionStage()` | 当前连接阶段（见下文“连接状态机”） |

### 连接期保活

实现回调 `onReady()` 时获取保活 WakeLock（`PARTIAL_WAKE_LOCK`，tag `"Glasses:VNKeepAlive"`）；断线（`handleDisconnectedState`）或解绑（`removeBoundDevice`）时释放。

---

## 设备信息（deviceInfo）

设备信息以 `VNDeviceInfo` 形式缓存于 MMKV key `"boundedDeviceInfo"`。

| 方法 | 说明 |
| --- | --- |
| `VNDeviceInfo getDeviceInfo()` | 读取设备信息缓存；解码失败时清缓存并返回 `null` |
| `void removeDeviceInfo()` | 清除设备信息缓存 |
| `void requestDeviceInfo(VNCommonCallBack<VNDeviceInfo> callback)` | 主动向设备请求设备信息 |
| `void fetchDeviceInfoIfNull()`（内部） | 拉取设备信息并写入 MMKV 缓存；失败按 1s 延迟重试 |

拉取时机：连接就绪（`handleActiveImplReady()`）后延迟 500ms 触发；`setBoundDevice` 成功后亦触发一次。

---

## 设备配置（systemConfig）

设备配置以 `VNSystemConfig` 形式缓存在 `DeviceManager` 内存字段 `cachedSystemConfig`。

| 方法 | 说明 |
| --- | --- |
| `VNSystemConfig getCachedSystemConfig()` | 读取当前缓存的系统配置 |
| `void requestSystemConfig(VNCommonCallBack<VNSystemConfig> callback)` | 主动向设备请求系统配置 |
| `void requestSystemConfigRefresh()` | 触发一次系统配置刷新（内部发送 `MSG_FETCH_SYSTEM_CONFIG`） |
| `void fetchSystemConfig()`（内部） | 拉取系统配置并写入缓存；带并发保护 |

并发保护：

- `systemConfigRequestInFlight`：标记“在途请求”，避免并发重复请求；
- `systemConfigRefreshPending`：请求进行中又触发刷新时置位，待当前请求结束后补拉一次。

拉取时机：连接就绪后延迟 800ms 触发；未连接时 `fetchSystemConfig()` 直接返回；断线时缓存与两个标记一并清空。

---

## 状态变化（systemStatus）

设备状态以 `VNSystemStatus` 为来源，`DeviceManager` 缓存 `sysState` / `chargeState` / `battery` 并对外分发。

| 方法 | 说明 |
| --- | --- |
| `void requestSystemStatus(VNCommonCallBack<VNSystemStatus> callback)` | 主动向设备请求系统状态 |
| `void fetchSystemStatus()`（内部） | 拉取系统状态并分发；失败按 2s 延迟重试，直至成功 |
| `int getSysState()` | 当前系统状态 |
| `int getChargeState()` | 当前充电状态 |
| `int getBattery()` | 当前电量（写入前经 `clampBatteryLevel` 限制到 `[0, 100]`） |

拉取时机：连接就绪后立即触发；后续状态由设备主动上报。

### 监听器

| 监听器接口 | 回调方法 | 注册 / 注销 | 注册时是否立即回调 |
| --- | --- | --- | --- |
| `DeviceServiceListener` | `onStateChanged(int sysState)`（实参为设备服务连接态，如 `CONNECT_SUCCESS` / `CONNECT_ERROR`） | `addDeviceServiceListener` / `removeDeviceServiceListener` | 否 |
| `DeviceStatusListener` | `onSysStateChanged(int)`、`onChargeStateChanged(int)`、`onBatteryChanged(int)`、`onViewChanged(int)`、`onResourceErr()`、`onBrightnessChanged(int)` | `addDeviceStatusListener` / `removeDeviceStatusListener` | 是（`onSysStateChanged` / `onChargeStateChanged` / `onBatteryChanged` 用当前缓存值回调，`onBrightnessChanged` 在缓存非空时回调） |

### 内部消息

`DeviceManager` 通过主线程 `Handler`（`new Handler(Looper.getMainLooper())`）处理以下消息：

| 常量 | 值 | 触发 |
| --- | --- | --- |
| `MSG_NOTIFY_SYS_STATE_CHANGED` | `1` | 分发系统状态 |
| `MSG_NOTIFY_CHARGE_STATE_CHANGED` | `2` | 分发充电状态 |
| `MSG_NOTIFY_BATTERY_STATE_CHANGED` | `3` | 分发电量 |
| `MSG_NOTIFY_SERVICE_STATE_CHANGED` | `4` | 分发连接服务态 |
| `MSG_NOTIFY_BRIGHTNESS_CHANGED` | `5` | 分发亮度 |
| `MSG_CONNECT` | `100` | 发起一轮连接 |
| `MSG_FETCH_SYSTEM_STATUS` | `101` | 拉取系统状态 |
| `MSG_FETCH_DEVICE_INFO` | `102` | 拉取设备信息 |
| `MSG_FETCH_SYSTEM_CONFIG` | `103` | 拉取系统配置 |
| `MSG_MANUAL_CONNECT_TIMEOUT` | `104` | 手动连接超时 |

### 线程注意

- `DeviceServiceListener.onStateChanged` 与 `DeviceStatusListener.onSysStateChanged` / `onChargeStateChanged` / `onBatteryChanged` / `onBrightnessChanged` 经内部主线程 `Handler` 分发，**在 Android 主线程回调**；
- `DeviceStatusListener.onViewChanged` / `onResourceErr` 由触发线程直接分发，**不保证为主线程**；如需操作 UI，请自行切回主线程。

> 监听器注册后应在适当时机注销。`DeviceManager` 内部以 `ArrayList` + `synchronized` 维护监听器列表。

---

## 连接状态机

连接阶段常量定义在 [DeviceConnectionStage.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceConnectionStage.java)：

| 常量 | 值 | 含义 |
| --- | --- | --- |
| `DeviceConnectionStage.DISCONNECTED` | `0` | 未连接 |
| `DeviceConnectionStage.CONNECTING` | `1` | 连接中 |
| `DeviceConnectionStage.CONNECTED` | `2` | 链路已连接 |
| `DeviceConnectionStage.HANDSHAKE_READY` | `3` | 握手就绪 |
| `DeviceConnectionStage.BIZ_READY` | `4` | 业务就绪 |

查询入口：

```java
public int getDeviceConnectionStage();
public boolean isLinkHandshakeReady();
```

- `getDeviceConnectionStage()`：先处理手动连接超时（超时且未连接 → `DISCONNECTED`），否则委托 `activeDeviceManagerImpl.getConnectionStage()`。
- H6 阶段映射：以 `FADeviceApiV3.isBizReady()` 判定 `BIZ_READY`；`CONNECTING → CONNECTING`、`CONNECTED → CONNECTED`、`VNConstant.ConnectionStage.HANDSHAKE_READY → HANDSHAKE_READY`，其余为 `DISCONNECTED`。
- H3 阶段映射：握手就绪（`VNCommon.isHandshakeReady()`）直接归为 `BIZ_READY`；`CONNECTING → CONNECTING`、`CONNECTED → CONNECTED`，其余为 `DISCONNECTED`。

连接建立后的状态拉取（`handleActiveImplReady()`）：

```
onReady()
  → removeMessages(MSG_CONNECT)
  → 关闭自动/手动连接态
  → 立即  拉取系统状态（失败则每 2s 重试，直至成功）
  → +500ms 拉取设备信息（失败则每 1s 重试）
  → +800ms 拉取系统配置
```

---

## 相关文档

- 设备能力-H6：[device-api-h6.md](./device-api-h6.md)
- 设备能力-H3：[device-api-h3.md](./device-api-h3.md)
- H6 业务协议：[floatair-device.md](./floatair-device.md)
- 架构与分层：[architecture.md](./architecture.md)
- 自定义场景开发：[scenes/custom-scene-development.md](./scenes/custom-scene-development.md)
