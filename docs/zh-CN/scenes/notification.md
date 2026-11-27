[English](../../scenes/notification.md) | **简体中文**

# 通知推送（Notification Push）

本文档说明本场景中 App 与远端设备的交互：把手机系统通知同步到眼镜显示，覆盖**新增 / 更新 / 移除**三类操作。App 侧不做内容加工，只把系统 `StatusBarNotification` 的摘要字段封装为 `VNNotificationInfo` 后下发，具体的弹出、刷新、撤下由设备端处理。

## 场景目标

- **新增**：手机产生通知 → 眼镜弹出对应通知。
- **移除**：手机通知被清除 → 眼镜撤下对应通知。
- **更新**：通过统一的 `DeviceManager.requestUpdateNotification` 下发；本场景的通知捕获链路不产生「更新」（说明见「设备交互入口」）。

## 设备交互入口

设备侧的唯一入口是 `DeviceManager` 的三个方法，均接收 `VNNotificationInfo` 与 `VNCommonCallBack<Void>`：

| 操作 | 入口方法 |
| --- | --- |
| 新增 | `DeviceManager.requestAddNotification(VNNotificationInfo, VNCommonCallBack<Void>)` |
| 更新 | `DeviceManager.requestUpdateNotification(VNNotificationInfo, VNCommonCallBack<Void>)` |
| 移除 | `DeviceManager.requestRemoveNotification(VNNotificationInfo, VNCommonCallBack<Void>)` |

`DeviceManager` 按 `getBoundDeviceModel()` 选路到具体实现（`getActiveDeviceManagerImpl()` / `ensureDeviceManagerImplByModel()`）：H6 → `H6DeviceManagerImpl`，其余 → `H3DeviceManagerImpl`。

三个方法在转发前都会执行 `DeviceManager.interceptForH6ScreenOff(...)`：当绑定机型为 H6、设备已连接、且设备处于息屏态（`VNConstant.SysState.SCREEN_OFF`）时，请求被直接拦截，并以本地错误码 `-10001`（`LOCAL_ERR_DEVICE_SCREEN_OFF`）回调 `onError`，不下发到设备。

手机通知的捕获由 `NotificationPushListenerService`（`NotificationListenerService` 子类，清单中声明 `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`）完成，它把捕获到的通知封装为 `VNNotificationInfo` 并调用上述入口：

- `onNotificationPosted(sbn)`：校验推送开关与白名单后，组装字段并调用 `requestAddNotification(info, null)`。
- `onNotificationRemoved(sbn)`：校验白名单后，仅以 `setId(sbn.getId())` 组装并调用 `requestRemoveNotification(info, null)`。

> 注意：捕获链路对「新增」与「更新」不做区分——每次 `onNotificationPosted` 都按「新增」下发；`requestUpdateNotification` 仅由 `NotificationPushConfigActivity` 的测试面板与 `SpeechSceneErrorHelper`（语音场景错误提示）调用，不由通知捕获链路调用。

`HomeService` 是常驻前台服务（`android:foregroundServiceType="connectedDevice"`），只用于维持设备连接的存活上下文：它通过 `DeviceManager.addDeviceServiceListener(...)` 监听连接状态以刷新前台通知，不参与通知内容的封装与转发。

被下发的 `VNNotificationInfo`，按本工程实际用法：

| 字段 | 含义 / 取值 | 捕获链路是否设置 |
| --- | --- | --- |
| `id` | 通知 ID，取 `sbn.getId()` | 是 |
| `title` | 标题，取 `Notification.EXTRA_TITLE` | 是 |
| `msg` | 正文，取 `Notification.EXTRA_TEXT` | 是 |
| `postTime` | 发布时间（秒），取 `sbn.getPostTime() / 1000` | 是 |
| `timeConfig` | `TimeConfig`，`time` 为 `yyyy-MM-dd HH:mm:ss` | 是 |
| `type` | 0=用户通知 / 1=系统通知 | 是（固定 0） |
| `duration` | 0=常驻等待关闭 / 3=自动关闭 | 是（固定 3） |
| `action` | 0=关闭 / 1=显示 / 2=更新 | 否 |
| `iconBytes` | H6 图标字节（`setIconBytes`） | H6 分支设置 |
| `iconBitmap` | 非 H6 图标 Base64（`setIconBitmap`） | 非 H6 分支设置 |

图标由 `AppUtil.getAppIcon(context, packageName)` 取得，再按机型编码（见下节与「H6 与 H3 差异」）。

## H6 对接

### 关键调用

H6 侧经 `floatair-device` 业务协议下发，链路为：

```
DeviceManager.requestAddNotification / requestUpdateNotification / requestRemoveNotification
  └─ H6DeviceManagerImpl.addNotification / updateNotification / removeNotification
       └─ h6DeviceApi（FADeviceApiV3Impl）.system()  // FASystemRawClient
            └─ requestVoidPayload(appId = 0（SYSTEM_APP_ID）, biz = "Notification", cmd = ...)
```

`FASystemRawClient` 中三个方法分别使用命令字符串 `addNotification` / `updateNotification` / `removeNotification`，业务域固定为 `"Notification"`，`appId` 为系统应用 `0`。

下发前 `FASystemRawClient` 会对 `VNNotificationInfo` 做字段归一化（`normalizeNotification`），并按命令裁剪字段：

- `addNotification`：`id`、`type`、`appIdentifier`、`iconBitmap`（由 `iconBytes` 直接使用，或把 `iconBitmap` 的 Base64 解码为字节）、`duration`（缺省取 `DEFAULT_NOTIFICATION_DURATION`）、`title`、`msg`、`level`、`action`、`postTime`、`timeConfig`。
- `updateNotification`：`id`、`title`、`msg`、`level`、`action`、`postTime`、`timeConfig`。
- `removeNotification`：仅 `id`、`action`。

其中 `id` 经 `normalizeNotificationId` 归一化为非负整数（负数 id 与 `0x7FFFFFFF` 按位与），`add` / `update` / `remove` 使用同一映射，保证同一条通知能被正确更新与移除。

图标编码在 `NotificationPushListenerService` 中按机型分支完成：H6 使用 `VNUtils.encodeBmpBytesOTSU(icon, 32, 32, false)` 并 `setIconBytes(...)`。

### 交互时序

```mermaid
sequenceDiagram
    participant Sys as 系统通知
    participant LS as NotificationPushListenerService
    participant DM as DeviceManager
    participant H6 as H6DeviceManagerImpl
    participant FA as FASystemRawClient
    participant Dev as H6 眼镜

    Note over LS: 新增
    Sys->>LS: onNotificationPosted(sbn)
    LS->>LS: isPushEnable() 且 isPkgAllowed(pkg)
    LS->>LS: 组装 VNNotificationInfo
    LS->>LS: encodeBmpBytesOTSU(icon,32,32,false) -> setIconBytes
    LS->>DM: requestAddNotification(info, null)
    DM->>DM: interceptForH6ScreenOff
    DM->>H6: addNotification(info, callback)
    H6->>FA: system().addNotification(info, callback)
    FA->>Dev: biz=Notification, cmd=addNotification
    Dev-->>FA: ACK / NAK
    FA-->>H6: onSuccess / onError
    H6-->>DM: 回调透传（捕获链路传 null，不消费）

    Note over LS: 移除
    Sys->>LS: onNotificationRemoved(sbn)
    LS->>LS: isPkgAllowed(pkg)
    LS->>DM: requestRemoveNotification(仅 setId, null)
    DM->>H6: removeNotification(info, callback)
    H6->>FA: system().removeNotification(info, callback)
    FA->>Dev: biz=Notification, cmd=removeNotification
    Dev-->>FA: ACK / NAK
```

## H3 对接

### 关键调用

H3 侧直接调用 VenusSDK 的 `VNCommon`（SPP 链路），链路为：

```
DeviceManager.requestAddNotification / requestUpdateNotification / requestRemoveNotification
  └─ H3DeviceManagerImpl.addNotification / updateNotification / removeNotification
       └─ VNCommon.addNotification / updateNotification / removeNotification
```

图标编码同样在 `NotificationPushListenerService` 中完成：非 H6 使用 `VNUtils.encodeBmpBase64OTSU(icon, 32, 32, false)` 并 `setIconBitmap(...)`。

### 交互时序

```mermaid
sequenceDiagram
    participant Sys as 系统通知
    participant LS as NotificationPushListenerService
    participant DM as DeviceManager
    participant H3 as H3DeviceManagerImpl
    participant VN as VNCommon
    participant Dev as H3 眼镜

    Note over LS: 新增
    Sys->>LS: onNotificationPosted(sbn)
    LS->>LS: isPushEnable() 且 isPkgAllowed(pkg)
    LS->>LS: 组装 VNNotificationInfo
    LS->>LS: encodeBmpBase64OTSU(icon,32,32,false) -> setIconBitmap
    LS->>DM: requestAddNotification(info, null)
    DM->>H3: addNotification(info, callback)
    H3->>VN: VNCommon.addNotification(info, callback)
    VN->>Dev: 下发新增通知
    Dev-->>VN: 结果
    VN-->>H3: onSuccess / onError

    Note over LS: 移除
    Sys->>LS: onNotificationRemoved(sbn)
    LS->>LS: isPkgAllowed(pkg)
    LS->>DM: requestRemoveNotification(仅 setId, null)
    DM->>H3: removeNotification(info, callback)
    H3->>VN: VNCommon.removeNotification(info, callback)
    VN->>Dev: 下发移除通知
    Dev-->>VN: 结果
```

## H6 与 H3 差异

两者**共用同一 `DeviceManager` 入口**（`requestAddNotification` / `requestUpdateNotification` / `requestRemoveNotification`），差异全部发生在 `DeviceManager` 之下：

| 维度 | H6 | H3 |
| --- | --- | --- |
| 实现类 | `H6DeviceManagerImpl` | `H3DeviceManagerImpl` |
| 底层通道 | `floatair-device` 业务协议（`FADeviceApiV3.system()` / `FASystemRawClient`），`biz = "Notification"` | VenusSDK `VNCommon`（SPP 链路） |
| 命令标识 | `addNotification` / `updateNotification` / `removeNotification` | 由 `VNCommon` 内部对应方法承载 |
| 图标承载 | `setIconBytes(VNUtils.encodeBmpBytesOTSU(icon, 32, 32, false))` | `setIconBitmap(VNUtils.encodeBmpBase64OTSU(icon, 32, 32, false))` |
| 息屏拦截 | 有：H6 已连接且息屏时被 `interceptForH6ScreenOff` 拦截，回调 `onError(-10001)` | 无 |
| 下发字段裁剪 | 由 `FASystemRawClient.normalizeNotification` 按 cmd 裁剪：`type` / `appIdentifier` / `iconBitmap` / `duration` 仅 `addNotification` 携带，`postTime` / `timeConfig` 三种命令均携带，`removeNotification` 仅 `id` / `action` | 直接传 `VNNotificationInfo`，无额外裁剪 |

## 最小实现条件

- **授予「通知使用权」**：`NotificationPushManager.isNotificationListenerEnabled()` 通过 `NotificationManagerCompat.getEnabledListenerPackages()` 判断本包是否在已授权列表中；未授权无法开启推送。
- **推送开关开启**：`NotificationPushManager.isPushEnable()`（读取 `MMKV_NOTIFICATION_PUSH_KEY`）为真，否则 `onNotificationPosted` 直接 return。
- **包名命中白名单**：`isPkgAllowed(packageName)` 为真，否则不转发。
- **设备已连接**：`DeviceManager` 已绑定设备且连接成功，否则调用会落到空实现/错误回调。
- **`POST_NOTIFICATIONS` 权限**：清单已声明；应用列表按「是否声明该权限」筛选（`NotificationPushManager.initPkgList()`）。

## 实现参考

以下属于 App 内与设备交互无关的上下文，仅为让链路可运行而保留。

- 捕获服务声明（[AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml)）：`NotificationPushListenerService`（`exported="true"`、`permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`、`intent-filter` 为 `android.service.notification.NotificationListenerService`）。
- 开关与白名单（[NotificationPushManager.java](../../../app/src/main/java/com/jueyuantech/glasses/NotificationPushManager.java)）：`init(context)` 在「未授权」或「开关关闭」时不加载数据；`setPushEnable(true)` 写入开关并 `wakeup()`（禁用再启用监听服务组件以触发重绑）；白名单与常用应用持久化在 MMKV。
- 监听断开重连：`NotificationPushListenerService.onListenerDisconnected()` 在 API ≥ N 时调用 `requestRebind(...)`。
- 配置与测试页（[NotificationPushConfigActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/NotificationPushConfigActivity.java)）：开关、应用选择、以及 `TestModeGate` 控制的测试面板（可分别调用 add/update/remove 三个入口，测试默认通知 ID 为 `1234`）。
- 常驻前台服务（[HomeService.java](../../../app/src/main/java/com/jueyuantech/glasses/HomeService.java)）：维持连接存活，监听连接状态刷新前台通知。
- 相关文件：
  - [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)
  - [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) · [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)
  - [NotificationPushListenerService.java](../../../app/src/main/java/com/jueyuantech/glasses/NotificationPushListenerService.java)
  - [FASystemRawClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java)
