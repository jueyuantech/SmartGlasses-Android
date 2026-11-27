[English](../../scenes/custom-scene-development.md) | **简体中文**

# 自定义场景开发

## 概述

自定义场景指在**内置场景**（导航、提词器、相册、转写 / 翻译、会议记录、AI 助手等）之外，由第三方自行定义、需要与设备端固件联动的功能 / 应用。

- **与内置场景的区别**：内置场景的应用标识与 `biz` / `cmd` 协议由本工程与设备端固件预置；自定义场景需要 **App 端与设备端两侧就应用标识与业务协议达成一致**，否则报文无法解析或指令无响应。
- **适用范围**：需要在设备端渲染自定义视图、收发自定义业务报文，或注册独立应用条目的场景。纯手机侧功能不涉及本流程。
- **开发分工**：多数情况下 App 端负责注册应用、组装与下发业务报文；设备端负责解析报文并渲染 / 响应。

## H6 自定义场景开发

H6 固件端开放程度更高，固件端自定义场景开发文档入口：<https://github.com/jueyuantech/jy_app>（固件端开发文档）。**App 端**的自定义场景由 `floatair-device` 模块承载，围绕「应用注册 + 业务报文」展开。

### 关键调用

| 目的 | 调用 | 对应实现 |
| --- | --- | --- |
| 设备 API 门面 | `FADeviceApiV3` / `FADeviceApiV3Impl` | `H6DeviceManagerImpl` 持有 `h6DeviceApi` |
| 批量注册应用 | `FADeviceApiV3.start(Collection<FloatairApp>)` | `H6DeviceManagerImpl.onLinkConnected()` 中 `h6DeviceApi.start(appSpecs)` |
| 单个注册应用 | `FADeviceApiV3.registerApp(FloatairApp, FloatairAppCallback)` → `FloatairAppHandle` | `H6DeviceManagerImpl.registerH6App(...)` |
| 应用描述 | `new FloatairApp(int id, String name)` | 仅含 `id` 与 `name` 两个字段 |
| 运行时核心 | `FADeviceApiV3.runtime()` → `FAH6Runtime` | 状态机、握手、收发、应用注册表 `FAH6AppRegistry` |
| 扩展客户端入口 | `FADeviceApiV3.ext()` → `FAExtRawClient` | 产出 `FAExtAppClient` 或各场景 `XxxExtClient` |
| 应用级下发 | `FAExtAppClient.sendBizRequest(biz, cmd, data, callback)` / `sendBizPacketUnreliable(biz, cmd, data)` | 以自身 `appId` 发送 |
| 句柄级下发 | `FloatairAppHandle.sendBizRequest(biz, cmd, data, callback)` | 注册返回的句柄 |
| 业务报文结构 | `FABizEnvelope`（`id` + `payload{seq, type, biz, cmd, data}`，msgpack） | 报文类型见 `FABizConstants` |

### 开发步骤

1. **定义应用标识**：为自定义场景分配唯一的 `FloatairApp(id, name)`，并与设备端固件约定同名 / 同 ID 的应用。
2. **注册应用**：在 `H6DeviceManagerImpl.buildH6AppSpecs()` 中汇总应用列表（内置场景 + 自定义条目），链路连接后的 `onLinkConnected()` 里经 `h6DeviceApi.start(appSpecs)` 批量注册；也可用 `h6DeviceApi.registerApp(app, callback)` 注册单个应用（注册方式详见「应用注册与消息分发」）。
3. **等待业务通道就绪**：`FAH6Runtime` 状态推进到 `BIZ_READY` 后方可下发业务报文（`FADeviceApiV3.isBizReady()`）。
4. **封装场景客户端**：以 `FAExtAppClient` 为基座封装 `XxxExtClient`，或用 `FAExtRawClient.app(app)` 取得应用级客户端，组装并下发 `biz` / `cmd` / `data`。
5. **协议保持一致**：`biz` / `cmd` 字符串、`data` 字段名与取值含义须与固件端一致（见 [floatair-device 设备协议](../floatair-device.md)）。

### 交互时序

```mermaid
sequenceDiagram
    participant A as App(H6DeviceManagerImpl)
    participant R as FAH6Runtime
    participant X as FAExtAppClient / XxxExtClient
    participant V as 眼镜(H6)

    Note over A,V: 应用注册
    A->>R: start(appSpecs) / registerApp(new FloatairApp(id, name), callback)
    R->>R: FAH6AppRegistry.register(appId → RegisteredApp)

    Note over R,V: 业务握手
    R->>V: sendHandshake(SystemControl)
    V-->>R: ACK
    R->>R: 状态推进到 BIZ_READY

    Note over X,V: 自定义业务下发
    A->>X: new XxxExtClient(ext)
    X->>R: sendBizRequest(appId, biz, cmd, data, cb)
    R->>V: biz / cmd / data（msgpack 报文）
    V-->>R: ACK / NAK 或 biz 上报
    R-->>X: onSuccess / onError
```

### 应用注册与消息分发

注册结果直接影响两件事：**设备端主动上报的业务报文能否分发给 App**，以及**能否按 `name` 反查 `appId`**。

- **注册时机**：默认清单在 `H6DeviceManagerImpl.buildH6AppSpecs()` 汇总，链路连通后 `onLinkConnected()` 经 `h6DeviceApi.start(appSpecs)` 批量登记到 `FAH6AppRegistry`（此时仅占位，`callback` 为 `null`）；自定义应用也可在链路连通后用 `h6DeviceApi.registerApp(app, callback)` 单独注册。
- **清单不上报固件**：批量注册只是 App 侧的本地登记，业务握手（`sendHandshake`）不携带应用清单，因此自定义应用的 `appId` / `name` 必须由 App 端与固件端**分别保持一致**。
- **设备主动上报**：设备端推来的业务报文按 `appId` 在注册表中查找后分发；**未注册的 `appId` 上报会被直接丢弃**（可靠包先回 ACK 再丢弃，固件侧不会重传），也不会触发任何 `FloatairAppCallback`。
- **请求—响应不受影响**：`sendBizRequest` 下发的可靠请求，其 ACK / NAK 应答按 `seq` 在会话层配对，不经过注册表，未注册也能拿到应答；但若场景依赖设备**后续主动推送**的数据（状态变化、分片上报等），则必须先注册。
- **补登记**：以 `FAExtAppClient` 封装的场景客户端在 `register(callback)` 时会以 `(id, name) + callback` 补登记；未列入默认清单的 `ai`、`nav` 即走此路径。

## H3 自定义场景

- **固件端**：H3 暂不支持固件端自定义开发，需**联系原厂进行定制开发**。
- **App 端注册入口**：H3 的自定义功能 / 场景注册入口位于 [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) 的 `connect(BluetoothDevice)` 流程中——在 `VNCommon.connect(device, VNConstant.DataPath.VER_2)` 之前，通过多次 `VNCommon.registerApp(...)` 完成应用注册。此处即 H3 自定义功能 / 场景的注册入口。
- H3 的设备交互统一经 VenusSDK 的 `VNCommon`（如 `setView`、`setGalleryFile` 等静态能力），**不存在** H6 的 `FADeviceApiV3` / `FAH6Runtime` / `ExtClient` 通道。

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 固件端自定义开发 | 支持，固件端为开放项目，见 <https://github.com/jueyuantech/jy_app> | 暂不支持，需联系原厂定制开发 |
| App 端承载模块 | `floatair-device`（应用注册 + 业务报文） | `H3DeviceManagerImpl.connect()` 中的 `VNCommon.registerApp(...)` |
| 应用注册方式 | `FADeviceApiV3.start(...)` / `registerApp(FloatairApp, callback)` | `VNCommon.registerApp(...)`（连接前批量注册） |
| 运行时 | `FAH6Runtime`（状态机 / 握手 / 会话） | 无独立运行时，直接使用 `VNCommon` |
| 业务下发 | `FAExtAppClient.sendBizRequest` / `sendBizPacketUnreliable` | 无扩展通道，走 `VNCommon` 静态方法 |
| 报文模型 | `FABizEnvelope`（msgpack） | 由 VenusSDK 组包 |
| 连接数据通道 | `VNConstant.DataPath.VER_3` | `VNConstant.DataPath.VER_2` |

## 注意事项

- **跨端联动**：应用（`appId`）分配、报文结构与字段名、`biz` / `cmd` 字符串、页面名映射、错误码等均与设备端固件强耦合，任一侧变更需两端同步。
- **协议一致性**：H6 业务报文经 msgpack 编解码，字段名即编码键；`data` 结构 / 键名须与固件端一致（详见 [floatair-device 设备协议](../floatair-device.md) 的「跨端修改注意事项」）。
- **应用注册冲突**：H6 同一 `appId` 重复注册且回调不一致时，`registerApp` 返回 `null`。
- **通道就绪前置**：H6 需业务通道进入 `BIZ_READY` 后才能正常下发；未就绪时下发的可靠请求会以超时（`BIZ_TIMEOUT`）等方式失败。
- **接入面一致**：无论自定义还是内置场景，App 侧统一经 `DeviceManager` 门面按机型路由，方能使同一业务在 H6 / H3 上分别落到各自通道。

## 相关文档链接

- [floatair-device 设备协议](../floatair-device.md)
- [设备管理](../device-management.md)
- [设备能力-H6](../device-api-h6.md)
- [设备能力-H3](../device-api-h3.md)
- [架构说明](../architecture.md)
