[English](../../scenes/screen-cast.md) | **简体中文**

# 获取设备画面

本场景介绍：**App 通过 SDK 从眼镜获取实时画面（投屏 / 屏幕镜像），并在手机侧以系统浮窗渲染**。

与设备交互只包含两件事：**注册画面监听**与**开始 / 停止屏幕镜像**。浮窗布局、拖动、缩放、主题切换、帧渲染等与设备交互无关，见文末「实现参考」。

> 承载服务：[HomeService.java](../../../app/src/main/java/com/jueyuantech/glasses/HomeService.java)（前台服务，`foregroundServiceType="connectedDevice"`）。
> 开关入口：[HomeActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/HomeActivity.java)（主页投屏开关）。
> 设备能力门面：[DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)。

## 场景目标

- 从已连接的眼镜获取实时画面，逐帧回调到 App，在系统浮窗中渲染。
- 在主页开启 / 关闭投屏，开关状态经广播回写主页开关。
- 投屏浮窗以系统悬浮窗形式覆盖展示，支持拖动、缩放与深浅色切换。

## 设备交互入口

开启投屏所需的前置条件（`HomeService.setVnTwinFloatingEnabled(true)`）：

| 校验 | 调用 |
| --- | --- |
| 悬浮窗权限 | `HomeService.canDrawOverlays()` → `Settings.canDrawOverlays(this)` |
| 是否已绑定设备 | `DeviceManager.getInstance().isBound()` |
| 判定机型 | `DeviceManager.getInstance().getBoundDeviceModel()` 必须为 `Constants.DEVICE_MODEL_H6` |
| 链路是否已连接 | `DeviceManager.getInstance().isDeviceConnected()` |
| 取得设备对象 | `DeviceManager.getInstance().getBoundDevice()` → `BluetoothDevice` |

- 任一前置条件不满足即隐藏浮窗、广播关闭状态并返回。
- **画面链路由 VenusSDK 的 `VNTwin` 屏幕镜像接口驱动**：注册监听 → 开始镜像 → 逐帧回调 → 停止镜像。
- **该能力限定 H6**：`HomeActivity.isScreenCastModelWhitelisted()` 要求机型为 H6，且设备信息满足 `manufacturer = "JYTek"`、`model = "H6"`、`edition = "jytek"` 或 `"jyopen"`；否则投屏入口整体隐藏。

## H6 对接

H6 通过 VenusSDK 的 `VNTwin` 从眼镜获取实时画面：注册监听 → 下发 `startScreenMirror` → 逐帧回调位图 → `stopScreenMirror`。

### 关键调用

| 目的 | 调用 |
| --- | --- |
| 注册 / 注销画面监听 | `VNTwin.setScreenMirrorListener(VNTwinScreenMirrorListener)`（注销传 `null`） |
| 开始获取画面 | `VNTwin.startScreenMirror(BluetoothDevice)`（开始前先判 `VNTwin.isScreenMirrorRunning()`） |
| 停止获取画面 | `VNTwin.stopScreenMirror()` |
| 查询镜像状态 | `VNTwin.isScreenMirrorRunning()` |
| 查询镜像是否就绪 | `VNTwin.isScreenMirrorReady()` |
| 请求画面重同步 | `VNTwin.requestScreenMirrorResync()` |

`VNTwinScreenMirrorListener` 回调：

| 回调 | 说明 |
| --- | --- |
| `onConnected()` | 画面链路已连接 |
| `onFrame(Bitmap bitmap, int width, int height, int bpp)` | 收到一帧画面，App 侧直接 `ImageView.setImageBitmap(bitmap)` 渲染 |
| `onDisconnected()` | 画面链路断开 |
| `onError(int code, String message)` | 链路错误 |

画面参数由 SDK 固定：`VNTwin.SCREEN_MIRROR_WIDTH = 540`、`VNTwin.SCREEN_MIRROR_HEIGHT = 440`、`VNTwin.SCREEN_MIRROR_BPP = 8`；`onFrame` 回调的 `width / height / bpp` 与之一致。

- 开始流程（`HomeService.showVnTwinFloatingView()`）：先 `setScreenMirrorListener(listener)`，若 `isScreenMirrorRunning()` 为 `false`，则取 `DeviceManager.getBoundDevice()` 传入 `startScreenMirror(dev)`。
- 停止流程（`HomeService.hideVnTwinFloatingView()`）：`stopScreenMirror()` 后 `setScreenMirrorListener(null)`。
- 渲染为 App 侧行为：帧位图经 `ColorMatrixColorFilter` 做亮度到绿色通道映射后显示。

### 交互时序

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as HomeActivity
    participant S as HomeService
    participant D as DeviceManager
    participant T as VNTwin(VenusSDK)
    participant G as 眼镜(H6)

    Note over U,G: 开启投屏
    U->>A: 点击「投屏」开关
    A->>A: canDrawOverlays() 校验；未授权 → 引导授权
    A->>S: startService(ACTION_SCREEN_CAST_FLOATING_SHOW)
    S->>D: isBound() / getBoundDeviceModel() / isDeviceConnected() / getBoundDevice()
    D-->>S: BluetoothDevice
    S->>T: setScreenMirrorListener(listener)
    S->>T: isScreenMirrorRunning() → startScreenMirror(device)
    T->>G: 建立屏幕镜像链路
    G-->>T: 链路就绪
    T-->>S: onConnected()
    loop 每帧画面
        G-->>T: 画面帧
        T-->>S: onFrame(bitmap, width, height, bpp)
        S->>S: ImageView.setImageBitmap(bitmap)
    end
    S->>A: 广播 ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED(true)

    Note over U,G: 关闭投屏
    U->>A: 点击「投屏」开关（或浮窗关闭按钮）
    A->>S: startService(ACTION_SCREEN_CAST_FLOATING_HIDE)
    S->>T: stopScreenMirror()
    S->>T: setScreenMirrorListener(null)
    S->>A: 广播 ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED(false)
```

## H3 对接

本场景仅 H6 支持，H3 不具备屏幕镜像能力，主页不显示投屏入口。

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 是否支持 | 支持 | 不支持 |
| 机型判定 | `getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` | `HomeService` 直接拦截 |
| 入口可见性 | 白名单命中时显示 | `isScreenCastModelWhitelisted()` 返回 `false`，入口隐藏 |
| 链路类型 | VenusSDK `VNTwin` 屏幕镜像 | 无 |
| 开始获取画面 | `VNTwin.startScreenMirror(device)` | 无 |
| 画面回调 | `VNTwinScreenMirrorListener.onFrame(bitmap, w, h, bpp)` | 无 |
| 停止 | `VNTwin.stopScreenMirror()` + `setScreenMirrorListener(null)` | 无 |

## 最小实现条件

- 设备已绑定（`isBound()`）且链路已连接（`isDeviceConnected()`）；机型为 H6 且设备信息命中白名单。
- 权限：`SYSTEM_ALERT_WINDOW`（悬浮窗权限，运行时经 `Settings.canDrawOverlays()` 校验；未授权由 `HomeActivity` 引导跳转 `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`）。
- 前台服务：`HomeService`，声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE`，并保持前台通知常驻。
- 开始前需取得 `getBoundDevice()` 返回的 `BluetoothDevice`，并先 `setScreenMirrorListener(...)` 注册；结束时 `stopScreenMirror()` 并置空监听。
- 生命周期：`HomeService.onDestroy()` 停止镜像并注销监听；设备断开时（`DeviceManager` 回调 `onStateChanged` → `updateView()` 判定 `!isDeviceConnected()`）隐藏浮窗并停止镜像。
- 开关门控：`ScreenCastGate.isEnabled()` 读取 `Constants.MMKV_SCREEN_CAST_ENABLED_KEY`（默认 `SCREEN_CAST_ENABLED_DEFAULT`）；命中时，点击主页设备条目会自动开启投屏。开关变化经 `Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED` 广播回写主页开关。

## 实现参考

| 文件 | 说明 |
| --- | --- |
| [HomeService.java](../../../app/src/main/java/com/jueyuantech/glasses/HomeService.java) | 前台服务：投屏开关处理、前置校验、`VNTwin` 镜像下发 / 回调、浮窗渲染 |
| [HomeActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/HomeActivity.java) | 主页投屏开关、白名单判定、悬浮窗授权引导、状态广播接收 |
| [ScreenCastGate.java](../../../app/src/main/java/com/jueyuantech/glasses/common/ScreenCastGate.java) | 投屏开关门控（读取 / 写入 `MMKV_SCREEN_CAST_ENABLED_KEY`） |
| [Constants.java](../../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | `DEVICE_MODEL_H6`、`MMKV_SCREEN_CAST_ENABLED_KEY`、`ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED`、`EXTRA_SCREEN_CAST_FLOATING_ENABLED` |
| [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | 设备能力门面（绑定 / 连接状态、设备对象、机型） |

关键常量与持久化键：

| 名称 | 值 / 说明 |
| --- | --- |
| `HomeService.ACTION_SCREEN_CAST_FLOATING_SHOW` | `com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_SHOW`（开启投屏） |
| `HomeService.ACTION_SCREEN_CAST_FLOATING_HIDE` | `com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_HIDE`（关闭投屏） |
| `Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED` | `com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED`（状态回写广播） |
| `Constants.EXTRA_SCREEN_CAST_FLOATING_ENABLED` | `"enabled"`（广播状态附加值） |
| `Constants.MMKV_SCREEN_CAST_ENABLED_KEY` | `"screenCastEnabled"`（MMKV key） |
| `Constants.SCREEN_CAST_ENABLED_DEFAULT` | `false`（默认值） |

## 相关文档链接

- [设备管理](../device-management.md)
- [floatair-device 设备协议](../floatair-device.md)
- [设备能力-H6](../device-api-h6.md)
- [架构说明](../architecture.md)
