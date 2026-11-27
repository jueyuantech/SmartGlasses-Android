[English](../floatair-device.md) | **简体中文**

# floatair-device 设备层业务协议

本文档面向第三方开发者，介绍 `:floatair-device` 模块（包名 `com.jytekai.floatair.device`）——它位于底层 SDK（VenusSDK）与上层示例 App 之间，承载**设备层业务协议**。模块整体结构与工程分层另见 [架构说明](./architecture.md)。

- 模块类型：`com.android.library`
- `namespace`：`com.jytekai.floatair.device`
- `compileSdk = 34`，`minSdk = 24`，Java 8
- 关键依赖：`org.msgpack:msgpack-core:0.9.7`、`org.msgpack:jackson-dataformat-msgpack:0.9.7`、`com.fasterxml.jackson.core:jackson-databind:2.15.2`、`com.google.code.gson:gson:2.9.0`
- 底层 SDK 以 `compileOnly` 方式引入：`../app/libs/VenusSDK_v2.0.1-master_a9213cc_release.aar`

> 详见 [build.gradle.kts](../../floatair-device/build.gradle.kts)。

---

## 概述

`floatair-device` 是「设备层业务协议」的实现：向上为示例 App 暴露稳定的请求 / 回调接口，向下把业务请求转换成一段段二进制报文，通过 VenusSDK 的裸数据通道（raw link）与设备端固件通信。

三个要点：

1. **面向协议而非面向 UI**：模块只关心 `appId / biz / cmd / data` 构成的业务报文，不关心界面。
2. **与设备端固件强耦合**：报文类型、字段名、`biz` / `cmd` 字符串、页面名等均与固件一一对应，**任何协议变更都必须与设备端固件同步修改**（见文末「跨端修改注意事项」）。
3. **尽量隔离 SDK 易变实现**：模块通过 `FASdkBridge` / `FAVenusSdkBridge` 把 VenusSDK 的 `VNCommon` 调用集中到一处；错误码用 `FAErrorCodes` 自行定义，避免直接耦合到 AAR 中不稳定的符号。

---

## 分层与关键类

```
com.jytekai.floatair.device
├── api/          FADeviceApiV3(+Impl)、FloatairApp、FloatairAppCallback、FloatairAppHandle、FloatairRequestCallback
├── core/         FASystemRawClient、FASystemIndListener、FAErrorCodes、FAFileTypeDirs
│   └── runtime/  FAH6Runtime、FAH6RuntimeListener、FAH6AppRegistry、FARuntimeState、FASdkBridge、FAVenusSdkBridge
│       └── biz/  FABizCodec、FABizConstants、FABizEnvelope、FABizPayload、FABizSessionManager、FABizSessionCallback
├── ext/          FAAppTransport、FAExtRawClient、FAExtAppClient
│   ├── assistant/ gallery/ minutes/ nav/ prompter/ translate/  各场景 ExtClient
└── log/          FALog
```

| 分层 | 关键类 | 职责 |
| --- | --- | --- |
| `api` | `FADeviceApiV3` / `FADeviceApiV3Impl` | 对外统一门面；聚合 runtime / system / ext 三部分能力 |
| `api` | `FloatairApp`、`FloatairAppCallback`、`FloatairAppHandle`、`FloatairRequestCallback` | 应用注册、回调、句柄与请求回调模型 |
| `core` | `FASystemRawClient` | 系统类能力（设备信息、配置、文件、通知、控制等）与 SystemInd 主动上报的分发 |
| `core` | `FASystemIndListener` | 系统主动上报（SystemInd）监听器 |
| `core` | `FAErrorCodes` | 稳定错误码 |
| `core` | `FAFileTypeDirs` | 文件类型 → 设备目录映射（包内可见） |
| `core.runtime` | `FAH6Runtime` | 运行时核心：状态机、握手、收发、应用注册表、会话管理 |
| `core.runtime` | `FAH6RuntimeListener` | 运行时事件监听（状态、裸包、业务报文、下发状态等） |
| `core.runtime` | `FAH6AppRegistry` | 应用注册表（`appId → RegisteredApp`） |
| `core.runtime` | `FARuntimeState` | 运行时状态值与状态枚举 |
| `core.runtime` | `FASdkBridge` / `FAVenusSdkBridge` | 与底层 SDK 的桥接抽象及其 VenusSDK 实现 |
| `core.runtime.biz` | `FABizEnvelope` / `FABizPayload` / `FABizCodec` / `FABizConstants` / `FABizSessionManager` / `FABizSessionCallback` | 业务报文结构与 msgpack 编解码、常量、请求—响应会话管理 |
| `ext` | `FAAppTransport`、`FAExtRawClient`、`FAExtAppClient` | 扩展客户端传输层与应用级客户端 |
| `ext/*` | `AssistantExtClient` 等 | 各业务场景的封装 |
| `log` | `FALog` | 全局日志开关与输出 |

---

## 对外接口

### FADeviceApiV3

接口定义见 [api/FADeviceApiV3.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java)，默认实现为 [api/FADeviceApiV3Impl.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3Impl.java)。`FADeviceApiV3Impl` 在构造时创建 `FAH6Runtime`、`FASystemRawClient` 与 `FAExtRawClient`。

方法清单（签名与用途）：

| 方法签名 | 用途 |
| --- | --- |
| `void start(Collection<FloatairApp> apps)` | 启动运行时并批量注册应用（转调 `FAH6Runtime.start`） |
| `FloatairAppHandle registerApp(FloatairApp app, FloatairAppCallback callback)` | 注册单个应用到运行时（转调 `FAExtRawClient.registerApp`） |
| `void stop()` | 停止运行时 |
| `FAH6Runtime runtime()` | 返回运行时对象，供高级用法直接访问 |
| `FARuntimeState getRuntimeState()` | 读取当前运行时状态 |
| `boolean isBizReady()` | 业务是否就绪（等价于 `getRuntimeState().isBizReady()`） |
| `void onLinkConnected()` | 底层链路连接后通知运行时，将状态推进到 `LINK_CONNECTED` |
| `void beginBizHandshake()` | 主动发起业务握手 |
| `void addRuntimeListener(FAH6RuntimeListener listener)` | 注册运行时监听器（注册时会立即回吐一次当前状态） |
| `void removeRuntimeListener(FAH6RuntimeListener listener)` | 注销运行时监听器 |
| `FASystemRawClient system()` | 获取系统能力客户端 |
| `FAExtRawClient ext()` | 获取扩展客户端入口 |

### 应用注册模型

- [FloatairApp](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairApp.java)：应用描述，仅含 `int id` 与 `String name`（`final`）。
- [FloatairAppCallback](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairAppCallback.java)：应用回调，两个默认空实现：
  - `void onPayload(FloatairApp app, FABizPayload payload)`
  - `void onMessage(FloatairApp app, String message)`
- [FloatairAppHandle](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairAppHandle.java)：注册句柄：
  - `FloatairApp getApp()`
  - `boolean isActive()`
  - `void unregister()`
  - `void sendBizRequest(String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback)`

注册过程（`FAExtRawClient.registerApp` → `FAH6Runtime.registerApp` → `FAH6AppRegistry.register`）：若同一 `appId` 已注册且回调一致，返回已有实例；若回调冲突（`callback != null` 且与已有回调不同），返回 `null`。

注册表（`FAH6AppRegistry`）的用途：

- 收到设备端业务报文时按 `appId` 查找并分发（`FAH6AppRegistry.get`）；**未注册的 `appId` 上报报文会被丢弃**（可靠包先回 ACK 再丢弃），不触发任何回调。
- 按 `name` 反查 `appId`（`FAH6AppRegistry.findAppIdByName`），供「按应用名解析 `appId`」的入口使用。
- `FAH6Runtime.start(appSpecs)` 会先 `registerAll(appSpecs)` 批量登记（`callback` 为 `null` 的占位）；`FAH6Runtime.stop()` 清空注册表。

需要区分：请求—响应的 ACK / NAK 由 [FABizSessionManager](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizSessionManager.java) 按 `seq` 配对（先于注册表处理），不受注册影响；注册只决定设备**未经请求**主动上报的报文能否分发。

### 请求模型

[FloatairRequestCallback](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FloatairRequestCallback.java) 是泛型请求回调：

- `default void onDelivered()` —— 报文已下发（链路层已交付）
- `void onSuccess(T data)` —— 业务成功，返回载荷
- `void onError(int code, String message)` —— 失败（错误码见 `FAErrorCodes`）

`ext` 层的调用链为 `FAExtAppClient → FAAppTransport → FAExtRawClient → FAH6Runtime`。三者关系：

- [FAAppTransport](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAAppTransport.java)：传输抽象接口
  - `void sendBizRequest(int appId, String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback)`
  - `boolean sendBizPacketUnreliable(int appId, String biz, String cmd, Object data)`
  - `FloatairAppHandle registerApp(FloatairApp appSpec, FloatairAppCallback callback)`
- [FAExtRawClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtRawClient.java)：`FAAppTransport` 的实现，持有一个 `FAH6Runtime`；把 `FABizEnvelope` 转成 `FABizPayload` 后回调。除接口方法外还提供：
  - `sendBizRequest(int appId, String biz, String cmd, Object data, FABizSessionCallback callback)`（直接走会话回调的重载）
  - `FAExtAppClient app(FloatairApp appSpec)`、`PrompterExtClient prompter()`
  - `void unregisterApp(int appId)`、`void sendBizPacketDirect(int linkType, FABizEnvelope envelope)`
- [FAExtAppClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java)：应用级客户端，绑定一个 `FloatairApp`，内部持有 `FAAppTransport`：
  - `boolean register(FloatairAppCallback callback)` / `void unregister()` / `boolean isRegistered()`
  - `void sendBizRequest(String biz, String cmd, Object data, FloatairRequestCallback<FABizPayload> callback)`（用自身 `appSpec.getId()` 作为 `appId`）
  - `boolean sendBizPacketUnreliable(String biz, String cmd, Object data)`

`FAExtRawClient` 内部还有一个私有实现 `RuntimeFloatairAppHandle`，为 `FloatairAppHandle` 提供运行时行为：句柄失活（应用未注册 / `isActive()==false`）时，`sendBizRequest` 直接以 `FAErrorCodes.BIZ_UNKNOWN_ERROR` + `"Floatair app handle is inactive"` 回调失败。

---

## 业务协议

业务协议由「一封报文（Envelope）」构成，使用 **msgpack** 序列化，通过 VenusSDK 的 raw link 收发。

### 报文结构

[FABizEnvelope](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizEnvelope.java)：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `id` | `Integer` | 目标 / 来源应用 ID（0 表示系统应用） |
| `payload` | `Payload` | 载荷 |

`FABizEnvelope.Payload`：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `seq` | `Integer` | 序号（请求—响应配对用） |
| `type` | `Integer` | 报文类型（见 `FABizConstants`） |
| `biz` | `String` | 业务域（如 `"SystemControl"`、`"navigation"`；可为 `null`） |
| `cmd` | `String` | 业务指令 |
| `data` | `Object` | 载荷数据 |

两个静态工厂：

- `static FABizEnvelope createReliableRequest(int appId, int seq, String biz, String cmd, Object data)` —— `type = MSG_TYPE_DATA_RELIABLE`
- `static FABizEnvelope createBusinessAck(int appId, int seq, String biz, String cmd)` —— `type = MSG_TYPE_ACK`，`data` 为空 `HashMap`

[FABizPayload](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizPayload.java) 是与 `Payload` 同构的独立类（`seq / type / biz / cmd / data`），用于向应用层回调。

### 报文类型常量

[FABizConstants](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizConstants.java)：

| 常量 | 值 | 含义 |
| --- | --- | --- |
| `MSG_TYPE_DATA_UNRELIABLE` | `0x00` | 不可靠数据（无应答） |
| `MSG_TYPE_ACK` | `0x01` | 业务应答（成功） |
| `MSG_TYPE_NAK` | `0x02` | 业务应答（失败） |
| `MSG_TYPE_HANDSHAKE` | `0x03` | 握手 |
| `MSG_TYPE_HEARTBEAT` | `0x04` | 心跳 |
| `MSG_TYPE_SYSMAN` | `0x05` | 系统管理 |
| `MSG_TYPE_DATA_UPLOAD_CONFIG` | `0x06` | 上传配置数据 |
| `MSG_TYPE_DATA_RELIABLE` | `0x80` | 可靠数据（需 ACK） |
| `MSG_TYPE_DATA_UPLOAD_CONFIG_RELIABLE` | `0x86` | 可靠的上传配置数据 |

### 编解码

[FABizCodec](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizCodec.java)：

- 内部维护两个 `ObjectMapper`：
  - `msgPackMapper`：基于 `MessagePackFactory`，`JsonInclude.Include.NON_NULL`（`null` 字段不编码）。
  - `jsonMapper`：普通 Jackson，`FAIL_ON_UNKNOWN_PROPERTIES = false`。
- `byte[] encode(FABizEnvelope envelope)`：msgpack 编码。
- `FABizEnvelope decode(byte[] payloadBytes)`：msgpack 解码。
- `<T> T convertData(Object data, Class<T> targetClass)` 与 `<T> T convertData(Object data, TypeReference<T> targetType)`：将 `data` 在普通 JSON 模型间转换（转换失败返回 `null`）。

> 注：`FASystemRawClient` 内部另用 Gson 做 `data → VN*` bean 的转换（见下）。

### 会话管理

[FABizSessionManager](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizSessionManager.java) 负责「请求 → 应答」配对与超时：

- 内部 `transactionMap`：`seq → Transaction`（`ConcurrentHashMap`）。
- 计时器：单线程调度器，线程名 `FA-Biz-Session`。
- 常量：`DEFAULT_BIZ_TIMEOUT_MS = 5_000`。
- 关键方法：
  - `startTransaction(FABizEnvelope envelope, FABizSessionCallback callback[, long timeoutMs])`：以 `payload.seq` 为 key 登记事务并启动超时定时器；`timeoutMs <= 0` 时取默认 5000ms。
  - `notifyDelivered(int seq)`：回调 `onDelivered()`（不移除事务）。
  - `notifyError(int seq, int code, String message)`：移除事务、取消定时器并回调 `onError`。
  - `boolean dispatch(FABizEnvelope envelope)`：处理 **ACK / NAK** 应答。命中事务后移除并回调：`MSG_TYPE_ACK` → `onSuccess(envelope)`；`MSG_TYPE_NAK` → `onError`，错误码优先取应答 `data` 中的 `code`，否则用 `FAErrorCodes.BIZ_RESPONSE_ERROR`，消息优先取 `message/msg/errorMessage/errorMsg/reason/detail/desc`，否则 `"Business NAK"`。
  - `clear()`：取消全部定时器并清空。
- 超时处理 `handleBizTimeout(int seq)`：移除事务并以 `FAErrorCodes.BIZ_TIMEOUT` + `"Business Response Timeout"` 回调。

[FABizSessionCallback](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizSessionCallback.java) 为抽象类：

- `public void onDelivered()`
- `public abstract void onSuccess(FABizEnvelope envelope)`
- `public abstract void onError(int code, String message)`

### 系统能力与 SystemInd

[FASystemRawClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java) 是系统应用（`appId = 0`）的客户端，覆盖设备信息、配置、文件、通知、控制等。其所有请求最终调用 `runtime.sendBizRequest(appId, biz, cmd, data, ...)`；响应经 Gson 转换为 VenusSDK 的 `VN*` bean 后回调 `VNCommonCallBack<T>`。

典型分组（节选，签名以源码为准）：

- 设备 / 状态：`getDeviceInfo`、`getSystemConfig`、`getSystemStatus`、`getRomUsage`、`setSysState`
- 页面：`getView`、`setView`、`clearView`
- 文件：`getFileList`（无参 / 按 `fileType` / 按 `dir`）、`writeFile`、`writeFileByBinary`、`isFileExist`、`removeFile`、`clearFolder`
- 显示 / 配置：`getBrightness` / `setBrightness`、`getFontSize` / `setFontSize`、`getLanguage` / `setLanguage`、`getDisplayConfig` / `setDisplayConfig`、`setDisplayDistance` / `setDisplayDistanceLevel` / `setDisplayPopupDepth` / `setDisplayPosition` / `getDisplayPosition`、`setTimeConfig` / `getTimeConfig`、`getHomeMenuConfig` / `setHomeMenuConfig`、`setHeadGestureConfig`、`setAppConfig`
- 开关项：`get/setKeywordSpottingEnabled`、`get/setWearDetectionEnabled`、`get/setAutoBrightnessEnabled`、`get/setTouchpadEnabled`、`get/setIdleDetectionEnabled`、`get/setNotificationEnabled`、`get/setImuDoubleTapEnabled`、`get/setInactivityTimeout`、`get/setPoweroffTimeout`
- 通知：`addNotification` / `updateNotification` / `removeNotification`
- 助手 / 引导：`openAssistant` / `closeAssistant`、`openGuide` / `closeGuide`、`updateAssistantSttInfo`
- 交互与展示：`setScreenOnScope`、`sendKeepAlive`、`sendTouchEvent`、`setUploadProgressVisible`、`showProgress` / `dismissProgress`、`showToast`
- 运维：`unbind`、`reboot`、`recovery`、`factoryReset`
- 底层直发：`sendRaw(int linkType, byte[] payload, int timeoutMs)`

SystemInd 上报：`FASystemRawClient` 内部监听运行时，当 `biz == "SystemInd"` 时，先广播 `onSystemPayload`，再按 `cmd` 分发到各监听方法：

| SystemInd `cmd` | 分发的回调 | data 字段 |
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
| `onAttachmentTypeChanged` | `onAttachmentStateChanged(int side, int type)` | `attachmentSide`、`attachmentType` |

监听器接口见 [core/FASystemIndListener.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemIndListener.java)；其中 `onAttachmentStateChanged` 的注释说明：`attachmentSide` 0=主侧(右)/1=从侧(左)；`attachmentType` 0=无附件/1=眼镜盒/2=外接电源/3=扬声器(耳机)。

文件类型 → 目录（[core/FAFileTypeDirs.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAFileTypeDirs.java)，包内可见）：`PROMPTER → /data/prompter`、`GALLERY → /data/gallery`、`READER → /data/reader`、`I18N → /data/i18n`、`FONT → /data/font`，其它类型抛 `IllegalArgumentException`。

页面名映射（`FASystemRawClient` 内部 `resolveViewIdByName` / `resolveViewNameById`）：

| viewName | View 常量 |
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
| `recorder` | 字面量 `1002` |

未知名称会回退到应用注册表按 `name` 查找 `appId`；均未命中时返回 `VNConstant.View.UNKNOWN`。

---

## 运行时与桥接

### FAH6Runtime

[FAH6Runtime](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6Runtime.java) 是运行时核心：

- 常量：`BIZ_HANDSHAKE_TIMEOUT_RETRY_DELAY_MS = 200`、`BIZ_HANDSHAKE_RETRY_DELAY_MS = 3000`、`DEFAULT_LINK_TIMEOUT_MS = 2000`、`DEFAULT_BIZ_TIMEOUT_MS = 5000`。
- 内部持有 `FASdkBridge`、`FAH6AppRegistry`、`FABizCodec`、`FABizSessionManager`，并维护 `Handler`（主线程 Looper）、监听器列表、`AtomicInteger` 序号计数器与 `runtimeState`。
- 生命周期：
  - `start(Collection<FloatairApp> appSpecs)`：设置裸数据接收器、批量注册应用；若已连接则直接进入 `LINK_CONNECTED` 并开始握手，否则置 `DISCONNECTED`。
  - `stop()`：取消握手、清空注册表与会话、注销接收器、置 `DISCONNECTED`。
  - `onLinkConnected()` / `onDisconnected()`：由外部在链路连接 / 断开时调用。
- 状态机（`updateState`）：`DISCONNECTED → LINK_CONNECTED → BIZ_HANDSHAKING → BIZ_READY`，状态变化广播给 `FAH6RuntimeListener`。
- 握手 `beginBizHandshake()` / `attemptBizHandshake()`：发送 `sendBizRequest(0, "SystemControl", "sendHandshake", null, ...)`；成功 → `BIZ_READY`；失败按错误码安排重试（超时类延迟 200ms，其它 3000ms）。内部用 `runtimeGeneration` 隔离旧的一轮握手回调。
- 接收 `rawReceiver`（`VNRawReceiver`）：对 `MSG_TYPE_DATA_RELIABLE` / `MSG_TYPE_DATA_UNRELIABLE` 报文先 `decode`，交给 `bizSessionManager.dispatch` 处理 ACK/NAK；非应答报文走 `handleIncomingBizReport`。
- 发送：
  - `sendBizRequest(appId, biz, cmd, data, callback[, bizTimeoutMs])`：可靠报文，登记事务，链路超时 / 失败会回调 `LINK_TIMEOUT` 等。
  - `sendBizPacketUnreliable(appId, biz, cmd, data)`：不可靠报文，编码后 `sendRawDirect` 直发。
  - `sendBizPacketDirect(int linkType, FABizEnvelope envelope)`：按指定 linkType 直发。
  - `sendRaw(int linkType, byte[] payload, int timeoutMs)`：裸发送。
- 收包处理 `handleIncomingBizReport`：对可靠报文回 `sendBusinessAck`；`appId == 0` 且 `biz == "SystemInd"` → `dispatchSystemPayload`；否则查注册表，命中则 `dispatchAppEnvelope`（依次触发 `onBizEnvelopeReceived`、`dispatchPayload` / `onBizPayloadReceived`、按需 `dispatchMessage` / `onBizMessageReceived`），未注册则丢弃。
- 序号 `nextBizSeq()`：自增，超过 `0xFFFF` 后回绕到 `1`。

### FAH6RuntimeListener

[FAH6RuntimeListener](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6RuntimeListener.java)（均为默认空实现）：

- `onRuntimeStateChanged(FARuntimeState state)`
- `onRawPacketReceived(int linkType, int sid, byte[] payloadBytes)`
- `onOutgoingBizData(FABizEnvelope envelope, byte[] msgPackBytes)`
- `onLinkSendStatus(int linkType, FARuntimeState.LinkSendStatus status, int code, String message)`
- `onBizEnvelopeReceived(FloatairApp appSpec, FABizEnvelope envelope)`
- `onBizPayloadReceived(FloatairApp appSpec, FABizPayload payload)`
- `onBizMessageReceived(FloatairApp appSpec, String message)`
- `onSystemBizPayloadReceived(FABizPayload payload)`

### FAH6AppRegistry

[FAH6AppRegistry](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6AppRegistry.java)：`LinkedHashMap<Integer, RegisteredApp>` 实现，方法均 `synchronized`。

- `registerAll(Collection<FloatairApp>)`（先 `clear` 再逐个注册）、`register(FloatairApp, FloatairAppCallback)`
- `get(int appId)`、`unregister(int appId)`、`unregister(int appId, RegisteredApp expected)`、`isActive(int appId, RegisteredApp expected)`
- `findAppIdByName(String appName)`、`clear()`
- 静态内部类 `RegisteredApp`：持有 `appSpec` 与 `callback`，提供 `getAppSpec()`、`getCallback()`、`dispatchPayload(FABizPayload)`、`dispatchMessage(String)`

### FARuntimeState

[FARuntimeState](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FARuntimeState.java)：不可变状态值。

- 枚举 `ConnectionStage`：`DISCONNECTED`、`LINK_CONNECTED`、`BIZ_HANDSHAKING`、`BIZ_READY`
- 枚举 `LinkSendStatus`：`DELIVERED`、`TIMEOUT`、`ERROR`
- 枚举 `BizResultStatus`：`BIZ_ACK`、`BIZ_NCK`、`BIZ_TIMEOUT`
- 方法：`getConnectionStage()`、`isBizReady()`（`stage == BIZ_READY`）、`getUpdatedAtMs()`

### FASdkBridge / FAVenusSdkBridge

[FASdkBridge](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FASdkBridge.java) 是底层 SDK 的抽象：

- `boolean isConnected()`
- `void setRawReceiver(VNRawReceiver receiver)`
- `void sendRaw(int linkType, byte[] payload, int timeoutMs, VNRawSendCallback callback)`
- `void sendRawDirect(int linkType, byte[] payload)`

[FAVenusSdkBridge](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAVenusSdkBridge.java) 是默认实现，逐一委托给 VenusSDK 的 `VNCommon`：`VNCommon.isConnected()`、`VNCommon.setRawReceiver(...)`、`VNCommon.sendRaw(...)`、`VNCommon.sendRawDirect(...)`。

> `FAH6Runtime` 的默认构造使用 `FAVenusSdkBridge`；也可通过 `FAH6Runtime(FASdkBridge)` 注入自定义桥接（便于测试 / 替换底层实现）。

---

## 扩展客户端

扩展客户端采用「传输层 + 应用层 + 场景层」的三段式：

```
场景 ExtClient（如 NavExtClient）
    └── FAExtAppClient（绑定一个 FloatairApp，用其 id 作 appId）
            └── FAAppTransport（接口）
                    └── FAExtRawClient（实现，持有 FAH6Runtime）
```

使用方式：先通过 `FADeviceApiV3.ext()` 取到 `FAExtRawClient`，再由它产出具体客户端（`ext.app(app)`、`ext.prompter()`），或直接 `new XxxExtClient(faExtRawClient)`。

各场景客户端及其对应的应用标识 / 业务域 / 指令：

| 场景 | 类 | app（id / name） | 主要指令（常量 = 值） |
| --- | --- | --- | --- |
| AI 语音助手 | [AssistantExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/assistant/AssistantExtClient.java) | `VNConstant.View.AI` / `"ai"` | `CMD_UPDATE_STT_INFO = "updateSttInfo"`（不可靠） |
| 相册 | [GalleryExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/gallery/GalleryExtClient.java) | `VNConstant.View.GALLERY` / `"gallery"` | `CMD_SET_GALLERY_FILE = "setGalleryFile"` |
| 会议记录 | [MinutesExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/minutes/MinutesExtClient.java) | `1002` / `"recorder"` | `CMD_SET_STATE = "setState"`、`CMD_SET_TICK = "setTick"` |
| 导航 | [NavExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/nav/NavExtClient.java) | `VNConstant.View.MAP` / `"nav"` | `CMD_UPDATE_NAV = "updateNav"`、`CMD_SET_STATE = "setState"`、`CMD_SET_MAP = "setMap"`（后两者 biz=`"navigation"`，均不可靠） |
| 提词器 | [PrompterExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/prompter/PrompterExtClient.java) | `VNConstant.View.PROMPTER` / `"prompter"` | `setFontConfig`、`setPrompterFile`、`seekTo`、`setState`、`setTick`、`setFileListMenu`、`getTextLayout`、`onMenuSelected`、`onFileListMenuSelect`、`onPrompterRunningDoc` |
| 转写 | [TranscribeExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranscribeExtClient.java) | `VNConstant.View.TRANSCRIBE` / `"transcribe"` | `setTextMode`、`setAudioSourceIndicator`、`setMicDirectional`、`setLanguageHint`、`setTextDirection`、`setState`、`updateSttInfo`、`setFontConfig` |
| 翻译 | [TranslateExtClient](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranslateExtClient.java) | `VNConstant.View.TRANSLATE` / `"translate"` | `setTextMode`、`setTransMode`、`setAudioSourceIndicator`、`setMicDirectional`、`setLanguageHint`、`setTextDirection`、`setState`、`updateSttInfo`、`setFontConfig` |

各客户端的通用约定：

- `boolean register(Listener)` / `void unregister()` / `boolean isRegistered()`；
- 事件回调：`Assistant/Gallery/Minutes/Nav/Transcribe/Translate` 使用 `Listener.onPayload(FABizPayload)`；`Prompter` 使用更细粒度的 `onTextLayoutAck / onMenuSelected / onRunningDocChanged`（按 `payload.cmd` 分流）；
- 指令下发：多数用 `FAExtAppClient.sendBizRequest(...)`（可靠），高频数据（STT、导航）用 `sendBizPacketUnreliable(...)`；
- 配置类指令把值包成 `Map<String, Object>`（如 `Transcribe/Translate` 的 `sendSetFontConfig` 使用键 `weight` / `rowSpace` / `wordSpace`，`sendSetTextMode` 使用键 `textMode`）。

提词器另有一组公开的载荷数据类（字段均为 `public`）：`MenuItemPayload`、`ShowFileListMenuPayload`、`SeekToPayload`、`OnMenuSelectedPayload`、`GetTextLayoutAckParam`、`SetStatePayload`、`SetTickPayload`；并提供静态转换方法 `toGetTextLayoutAckParam` / `toOnMenuSelectedPayload` / `toRunningDocPath` / `castOrConvert`。

> `NavExtClient.sendUpdateNav` 使用 `biz = null` 的不可靠下发，并通过回调以字面量 `-1` 报告 `"navInfo is null"` / `"send updateNav failed"`（非 `FAErrorCodes` 中的常量）。

---

## 错误码

[core/FAErrorCodes.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java) 定义了稳定错误码（注释说明其数值与 VenusSDK 公开定义对应，以避免依赖混淆后的 AAR 符号）：

| 常量 | 值 | 含义 |
| --- | --- | --- |
| `LINK_TIMEOUT` | `1001` | 链路发送超时 |
| `LINK_SEND_FAILED` | `1002` | 链路发送失败 |
| `BIZ_TIMEOUT` | `2001` | 业务响应超时 |
| `BIZ_RESPONSE_ERROR` | `2002` | 业务应答错误 |
| `BIZ_UNKNOWN_ERROR` | `2003` | 业务未知错误 |
| `BIZ_UNSUPPORTED` | `2004` | 业务不支持 |
| `BIZ_NOT_READY` | `2005` | 业务未就绪 |
| `BIZ_GUIDE_STEP_MISMATCH` | `19` | 引导步骤不匹配 |

补充说明（源码中可见的实际使用）：

- `BIZ_TIMEOUT`：`FABizSessionManager` 业务响应超时。
- `BIZ_RESPONSE_ERROR`：NAK 应答且未给出 `code` 时的默认错误码；`FAExtRawClient` 在应答载荷为空时以 `"H6 biz payload is empty"` 使用该码。
- `BIZ_UNKNOWN_ERROR`：编码失败（`"Encode biz envelope failed: ..."`）、解析失败（`"Parse Failed"`）、句柄失活（`"Floatair app handle is inactive"`）。
- `LINK_TIMEOUT`：可靠报文链路超时时回调（消息 `"Link Timeout"`）。
- `FAErrorCodes` 为 `final` 且构造器私有，仅作常量容器。

---

## 跨端修改注意事项

`floatair-device` 与设备端固件强耦合。以下内容若发生变更，**必须与设备端固件（及必要时 VenusSDK）同步修改**，否则将出现报文无法解析、指令无响应或状态错乱：

1. **报文结构与字段名**：`FABizEnvelope` / `FABizEnvelope.Payload` 的字段名即 msgpack 键（`id`、`payload`、`seq`、`type`、`biz`、`cmd`、`data`）。字段增删 / 改名需两端一致。
2. **报文类型常量**：`FABizConstants` 的全部取值（`0x00`、`0x01`、`0x02`、`0x03`、`0x04`、`0x05`、`0x06`、`0x80`、`0x86`）以及 ACK / NAK 的含义。
3. **握手协议**：`sendHandshake`（biz=`"SystemControl"`、appId=0）的成功 / 失败含义，以及进入 `BIZ_READY` 的判定。
4. **SystemInd 上报**：`biz = "SystemInd"` 及全部 `cmd`（`onChargeStateChanged`、`onBatteryChanged`、`onSysStateChanged`、`onAssistantOpen`、`onAssistantClose`、`onKeywordSpotting`、`onGuideOpen`、`onGuideClose`、`onViewChangedByName`、`onTouchEvent`、`onAttachmentTypeChanged`）与其 `data` 字段名 / 取值含义。
5. **应用（appId）分配**：系统应用 `0`、`recorder = 1002`，以及各场景应用 ID（多数取自 `VNConstant.View.*`）。ID 冲突或错配会导致报文路由错误。
6. **场景指令**：各 `ExtClient` 的 `cmd` 字符串（如 `setGalleryFile`、`updateNav`、`setTextMode`、`setPrompterFile`、`updateSttInfo` 等）、`biz` 字符串（如 `"navigation"`）及请求 `data` 结构 / 键名。
7. **页面名映射**：`FASystemRawClient` 中 `viewName ↔ View`（`home`/`transcribe`/`translate`/`navigation`/`prompter`/`music`/`gallery`/`ai`/`reader`/`recorder`）以及 `clearView` 的含义。
8. **文件目录约定**：`FAFileTypeDirs` 中的 `/data/prompter`、`/data/gallery`、`/data/reader`、`/data/i18n`、`/data/font`；设备端文件读写的 `dir` / `name` / `type` / `size` / `crc32` / `pkt` 等字段。
9. **错误码**：`FAErrorCodes` 的数值与设备端返回的 `code` 含义对应（尤其 `19`）。
10. **ACK / 超时行为**：可靠报文的业务 ACK 回复、`FABizSessionManager` 的超时与重试节奏（握手重试延迟 `200ms` / `3000ms`、链路超时 `2000ms`、业务超时 `5000ms`）需与设备端时序匹配。
11. **序号回绕**：序号在 `0xFFFF` 处回绕到 `1`，设备端需按同一规则处理。

---

## 相关文件

- 工程架构与分层：[architecture.md](./architecture.md)
- SDK 引入与初始化：[sdk-integration.md](./sdk-integration.md)
- 快速开始：[getting-started.md](./getting-started.md)
- 设备管理：[device-management.md](./device-management.md)
- 设备能力导航：[device-api.md](./device-api.md)
- 设备能力-H6：[device-api-h6.md](./device-api-h6.md)
- 模块构建脚本：[../floatair-device/build.gradle.kts](../../floatair-device/build.gradle.kts)
- 对外接口：[../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/api/FADeviceApiV3.java)
- 运行时核心：[../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6Runtime.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/FAH6Runtime.java)
- 业务协议：[../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizEnvelope.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/runtime/biz/FABizEnvelope.java)
- 系统能力：[../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java)
- 错误码：[../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java)
