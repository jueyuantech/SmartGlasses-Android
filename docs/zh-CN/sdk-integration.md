[English](../sdk-integration.md) | **简体中文**

# SDK 接入指南

本文是设备 SDK 接入的**总入口**：既说明如何把 SDK 集成进工程，也结构化呈现 SDK 的组成、能力与调用入口，并按主题链接到各专题文档。

## 1. 文档定位与阅读顺序

本文定位为「接入总览入口」，覆盖范围：

- 如何集成：引入 aar / 模块、flatDir、权限、混淆（第 3 节）；
- 如何初始化与建立连接主链路（第 4 节）；
- SDK 能力与专题文档导航（第 5 节）；
- H6 / H3 调用入口差异（第 6 节）；
- 示例调用入口索引与依赖清单（第 7、8 节）。

建议阅读顺序：

| 顺序 | 文档 | 用途 |
| --- | --- | --- |
| 1 | [快速开始](getting-started.md) | 环境要求、`local.properties`、编译运行 |
| 2 | 本文第 2、3 节 | SDK 组成与集成步骤 |
| 3 | 本文第 4 节 → [设备管理](device-management.md) | 初始化与连接、绑定、重连 |
| 4 | [设备能力-H6](device-api-h6.md) → [设备能力-H3](device-api-h3.md) | 按机型调用设备能力 |

若仅需阅读示例、不打算自行接入，可直接跳到 [架构说明](architecture.md)。

## 2. SDK 组成与分层

工程自上而下分为三层：

| 层 | 承载模块 | 包名 | 职责 |
| --- | --- | --- | --- |
| 示例 App | 模块 `:app` | `com.jueyuantech.glasses` | `DeviceManager` 统一门面，`scene/*` 各场景调用设备能力 |
| 设备层业务协议 | 模块 `:floatair-device` | `com.jytekai.floatair.device` | 在 VenusSDK 之上封装与设备端固件联动的业务协议（msgpack 报文）；协议变更需两端同步 |
| 底层设备 SDK | aar `VenusSDK` | `com.jueyuantech.venussdk` | 眼镜侧 SPP 链路、握手、系统指令、显示、文件、通知 |

```
┌────────────────────────────────────────────────────────┐
│ app：HomeActivity / HomeService / scene.* / amap / stt  │
│      └── DeviceManager（门面，单例）                       │
├────────────────────────────────────────────────────────┤
│ floatair-device：FADeviceApiV3 / FAExt*Client / biz 协议  │
├────────────────────────────────────────────────────────┤
│ VenusSDK（aar）：SPP 链路 / 系统 / 显示 / 文件            │
└────────────────────────────────────────────────────────┘
```

约定：**眼镜侧业务链路走 SPP；只有眼镜盒相关连接与 OTA 使用 BLE**。

- 分层细节与包结构见 [架构说明](architecture.md)；
- `:floatair-device` 的协议结构、对外接口与错误码见 [floatair-device 设备协议](floatair-device.md)。

## 3. 如何集成

### 3.1 引入 VenusSDK（本地 aar）

`VenusSDK` 以本地 aar 形式随仓库放在 `app/libs/`，实际文件名为 `VenusSDK_v2.0.1-master_a9213cc_release.aar`。

- `:app` 以 `implementation` 引入（运行期由宿主提供实现）：

  ```kotlin
  implementation(files("libs/VenusSDK_v2.0.1-master_a9213cc_release.aar"))
  ```

- `:floatair-device` 以 `compileOnly` 引入（仅编译期引用）：

  ```kotlin
  compileOnly(files("../app/libs/VenusSDK_v2.0.1-master_a9213cc_release.aar"))
  ```

> 由于 `:floatair-device` 仅 `compileOnly` 引用 VenusSDK，宿主 App 必须自行 `implementation` 引入同一 aar，否则运行期会因缺少类而失败。

来源：[app/build.gradle.kts](../../app/build.gradle.kts#L175)、[floatair-device/build.gradle.kts](../../floatair-device/build.gradle.kts#L42)。

### 3.2 引入 :floatair-device 及其依赖

```kotlin
implementation(project(":floatair-device"))
```

该模块对外提供的依赖（需宿主同步满足），以 [floatair-device/build.gradle.kts](../../floatair-device/build.gradle.kts#L30-L42) 为准：

| 依赖 | 版本 |
| --- | --- |
| `org.msgpack:msgpack-core` | `0.9.7` |
| `org.msgpack:jackson-dataformat-msgpack` | `0.9.7` |
| `com.fasterxml.jackson.core:jackson-databind` | `2.15.2` |
| `com.google.code.gson:gson` | `2.9.0` |

### 3.3 flatDir 配置

仓库根目录 [settings.gradle.kts](../../settings.gradle.kts#L11-L29) 在 `pluginManagement` 与 `dependencyResolutionManagement` 中均声明了 `flatDir`，用于解析本地 aar / jar：

```kotlin
flatDir { dirs("app/libs") }
```

### 3.4 权限声明

与 SDK 相关、需在 [AndroidManifest.xml](../../app/src/main/AndroidManifest.xml) 中声明的权限：

| 分类 | 权限 | 说明 |
| --- | --- | --- |
| 蓝牙 | `BLUETOOTH`、`BLUETOOTH_ADMIN` | 经典蓝牙（SPP 链路） |
| 蓝牙 | `BLUETOOTH_SCAN`、`BLUETOOTH_ADVERTISE`、`BLUETOOTH_CONNECT` | Android 12+ 蓝牙扫描 / 连接；`BLUETOOTH_SCAN` 声明 `usesPermissionFlags="neverForLocation"` |
| 定位 | `ACCESS_FINE_LOCATION` | 蓝牙扫描（Android 6–11 必需）；Android 12 以下官方建议申请 |
| 定位 | `ACCESS_COARSE_LOCATION` | 限定 `maxSdkVersion="30"` |
| 附近设备 | `NEARBY_WIFI_DEVICES` | 附近 WiFi 设备发现；声明 `usesPermissionFlags="neverForLocation"` |
| 前台服务 | `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE` | 连接态前台服务 `HomeService` |
| 保活 | `WAKE_LOCK` | 连接期保活 WakeLock |
| 音频 | `RECORD_AUDIO`、`MODIFY_AUDIO_SETTINGS` | 设备端音频采集与播放 |
| 通知 | `POST_NOTIFICATIONS` | 通知推送场景 |

> Android 12 在不申请定位权限时，蓝牙权限必须声明 `android:usesPermissionFlags="neverForLocation"`，否则搜不到设备；`ACCESS_COARSE_LOCATION` 需限定 `maxSdkVersion="30"`。

### 3.5 混淆配置

工程当前**未内置 VenusSDK / `:floatair-device` 的专属 keep 规则**：

- [app/proguard-rules.pro](../../app/proguard-rules.pro) 仅包含第三方（如友盟）相关 keep 规则；
- [floatair-device/proguard-rules.pro](../../floatair-device/proguard-rules.pro) 为模板空文件，经 `consumerProguardFiles` 对外提供；
- `:app` 的 release 构建 `isMinifyEnabled = false`，未开启代码压缩。

若在自身工程开启混淆，需自行补充 SDK 相关类的 keep 规则。

## 4. SDK 初始化与连接主链路

初始化集中在 `MyApplication`，时序见 [MyApplication.java](../../app/src/main/java/com/jueyuantech/glasses/MyApplication.java#L134-L164)：

```
MyApplication.onCreate()
  ├─ AutoSize 适配策略 / MMKV 初始化
  ├─ applyNightMode()
  ├─ AssistantController.init() / AssistantSceneStore.init()
  └─ if (已同意协议) initApp()
        ├─ initExternalFilesDir()                 // VenusImage / VenusOTA / VenusFTP / VenusMock
        ├─ VNSDK.init(context, VNOptions)         // 底层 SDK 初始化
        ├─ DeviceManager.init(context)            // 设备管理门面
        ├─ UserManager.init() / SttWorker.init() / PrompterFollowWorker.init() / DBWorker.init()
        ├─ NotificationPushManager.init()
        └─ startForegroundService(HomeService)    // 连接态常驻前台服务
```

### 4.1 底层 SDK：VNSDK.init

```java
VNOptions options = new VNOptions();
options.setHeartbeatEnabled(heartbeat == HEARTBEAT_ENABLED);   // 可配置心跳
VNSDK.init(mContext, options);
```

### 4.2 设备管理门面：DeviceManager.init

```java
DeviceManager.init(mContext);   // 幂等，须早于任何 getInstance() 调用
```

### 4.3 连接与握手

绑定 / 解绑、连接与自动重连、连接阶段状态机、状态监听器等由 `DeviceManager` 统一封装，详见 [设备管理](device-management.md)。能力请求详见 [设备能力-H6](device-api-h6.md) 与 [设备能力-H3](device-api-h3.md)。

## 5. 支持能力总览

设备能力导航入口见 [设备能力导航](device-api.md)。各专题文档链接与一句话说明如下：

### 5.1 基础能力

| 专题 | 说明 |
| --- | --- |
| [设备管理](device-management.md) | `DeviceManager` 门面：绑定 / 连接 / 自动重连、连接阶段、监听器、保活与前台服务 |
| [设备能力-H6](device-api-h6.md) | H6 机型能力：设备信息、视图、显示、系统配置、交互、AI 助手、动作与唤醒、通知、文件、设备控制、H6 业务协议入口 |
| [设备能力-H3](device-api-h3.md) | H3 机型实际支持的能力集 |
| [floatair-device 设备协议](floatair-device.md) | 设备层业务协议：报文结构、msgpack 编解码、会话管理、扩展客户端与错误码 |

> H6 与 H3 的能力集不同：H3 不支持的请求会以 `FAErrorCodes.BIZ_UNSUPPORTED`（`2004`）回调失败。差异以各自文档为准。

### 5.2 场景设备交互

| 场景 | 说明 |
| --- | --- |
| [AI 语音助手](scenes/assistant.md) | 采集眼镜端音频驱动语音问答，下发识别 / 回答 / 系统文本到眼镜显示（全屏 AI 通道 H3 / H6 均可，悬浮窗助手仅 H6） |
| [导航](scenes/navigation.md) | 基于高德导航，把导航信息同步到眼镜显示 |
| [提词器](scenes/prompter.md) | 下发文稿、字号与排版，驱动眼镜端提词页面滚动与高亮 |
| [转写 / 翻译](scenes/transcribe-translate.md) | 眼镜端实时语音在 App 侧识别 / 翻译，原文与译文下发显示 |
| [会议记录](scenes/minutes.md) | 录制 → 转写 → 导出链路；眼镜端仅切换记录器视图并显示录制状态（仅 H6） |
| [相册](scenes/gallery.md) | 手机照片导入眼镜显示，并管理设备侧相册文件 |
| [通知推送](scenes/notification.md) | 把手机系统通知同步到眼镜显示（新增 / 更新 / 移除） |
| [获取设备画面](scenes/screen-cast.md) | 从设备端获取实时画面（投屏 / 屏幕镜像），App 侧渲染（仅 H6） |
| [从设备端获取音频](scenes/remote-audio.md) | 从眼镜获取 PCM 音频流 |
| [自定义场景开发](scenes/custom-scene-development.md) | H6 固件端开源、APP 端通过扩展客户端注册自定义场景；H3 暂不支持固件端开发 |

### 5.3 OTA

| 升级方式 | 说明 |
| --- | --- |
| [OTA 直连眼镜](scenes/ota-glasses-direct.md) | 手机与眼镜（H6）直连，推送整包固件并触发升级（眼镜固件 2.0+） |
| [OTA 经眼镜盒](scenes/ota-glasses-via-case.md) | 手机经 H6 眼镜盒分发固件，由眼镜盒逐腿升级眼镜（BLE GATT） |
| [OTA 眼镜盒](scenes/ota-case.md) | 手机连接 H6 眼镜盒，把固件写入眼镜盒本体执行自升级（BLE GATT） |

## 6. H6 / H3 调用入口差异

两台机型均由 `DeviceManager` 统一对外，`requestXxx(...)` 系列方法对上层一致；差异体现在下方实现路径。

### H6（`H6DeviceManagerImpl`）

- 底层调用 `FADeviceApiV3`（来自 `:floatair-device`）：
  - 通用系统能力经 `FADeviceApiV3.system()`（`FASystemRawClient`）下发；
  - 业务场景能力经 `FADeviceApiV3.ext()`（`FAExtRawClient`）产出的各 `ExtClient` 下发；
- `DeviceManager` 另暴露 H6 业务协议入口：`registerH6App(...)`、`sendH6BizRequest(...)`、`addH6BizPayloadListener(...)` / `removeH6BizPayloadListener(...)`；
- H6 具备链路连接与业务就绪两段状态（含 `HANDSHAKE_READY`），业务就绪后方可下发业务指令。

各场景 `ExtClient`：`AssistantExtClient`、`GalleryExtClient`、`MinutesExtClient`、`NavExtClient`、`PrompterExtClient`、`TranscribeExtClient`、`TranslateExtClient`。

### H3（`H3DeviceManagerImpl`）

- 底层直接调用 `VNCommon`；
- `DeviceManager.requestXxx(...)` → `H3DeviceManagerImpl` → `VNCommon`；
- 无应用内业务协议入口；握手就绪即业务就绪（无独立 `HANDSHAKE_READY`）。

机型选择：`Constants.DEVICE_MODEL_UNKNOWN = -1` / `DEVICE_MODEL_H3 = 0` / `DEVICE_MODEL_H6 = 1`，默认 H6。

## 7. 示例调用入口索引

按类别列出 `:app` 内关键入口（绝对路径见括号内源码文件）：

| 类别 | 入口 |
| --- | --- |
| 初始化 | `MyApplication`（[源码](../../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)） |
| 设备门面 | `device/DeviceManager`、`device/H6DeviceManagerImpl`、`device/H3DeviceManagerImpl`、`device/H6ClientProvider` |
| 搜索 / 绑定 | `Scan2Activity`（[源码](../../app/src/main/java/com/jueyuantech/glasses/Scan2Activity.java)） |
| 连接保持 | `HomeService`（前台服务，[源码](../../app/src/main/java/com/jueyuantech/glasses/HomeService.java)） |
| AI 语音助手 | `scene/assistant/AssistantActivity` |
| 导航 | `amap/NaviActivity` |
| 提词器 | `scene/prompter/PrompterProActivity` 等 |
| 转写 / 翻译 | `scene/transcribe/TranscribeActivity`、`scene/translate/TranslateActivity` |
| 会议记录 | `scene/minutes/MinutesActivity` |
| 相册 | `GalleryActivity` |
| 通知推送 | `NotificationPushListenerService`、`NotificationPushConfigActivity` |
| 从设备端获取音频 | `scene/audio/RemoteAudioTestActivity` |
| OTA | `scene/ota/OtaForGlassesService`、`OtaByCaseService`、`OtaForCaseService` |

各场景的调用链、回调与数据流见第 5 节对应场景文档。

## 8. 依赖清单

`:app` 中与设备 / `floatair-device` 相关的依赖（完整清单见 [app/build.gradle.kts](../../app/build.gradle.kts#L120-L177)）：

| 依赖 | 版本 / 形式 | 用途 |
| --- | --- | --- |
| `VenusSDK` aar | `libs/VenusSDK_v2.0.1-master_a9213cc_release.aar` | 底层设备 SDK（必需） |
| `:floatair-device` | `project` | 设备层业务协议 |
| `org.msgpack:msgpack-core` | `0.9.7` | 业务协议编解码 |
| `org.msgpack:jackson-dataformat-msgpack` | `0.9.7` | 业务协议编解码 |
| `com.fasterxml.jackson.core:jackson-databind` | `2.15.2` | JSON 序列化 |
| `com.google.code.gson:gson` | `2.9.0` | JSON 序列化 |

`:floatair-device` 模块依赖见 [floatair-device/build.gradle.kts](../../floatair-device/build.gradle.kts#L30-L42)，关键项见 3.2 节。

构建或运行问题请先查看 [常见问题](faq.md)。
