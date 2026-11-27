[English](../architecture.md) | **简体中文**

# 架构说明

本文档说明工程的模块划分、分层、初始化时序，以及 H3 / H6 两类设备的差异。

## 1. 分层总览

工程自下而上分为三层：

| 层 | 承载模块 | 说明 |
| --- | --- | --- |
| 底层设备 SDK | `VenusSDK`（`com.jueyuantech.venussdk`） | 眼镜侧 SPP 链路、握手、系统指令、显示、文件、通知等 |
| 设备层业务协议 | 模块 `:floatair-device`（`com.jytekai.floatair.device`） | 在 VenusSDK 之上封装与**设备端固件联动**的业务协议，**协议变更需两端同步**，详见 [floatair-device](floatair-device.md) |
| 示例 App | 模块 `:app`（`com.jueyuantech.glasses`） | `DeviceManager` 统一管理设备，`scene/*` 各场景调用设备能力 |

```
┌────────────────────────────────────────────────────────────┐
│ app：HomeActivity / HomeService / scene.* / amap / stt ...  │
│      └── DeviceManager（设备管理门面，单例）                  │
│            └── IDeviceManagerImpl                            │
│                 ├── H3DeviceManagerImpl                      │
│                 └── H6DeviceManagerImpl ── H6ClientProvider  │
├────────────────────────────────────────────────────────────┤
│ floatair-device：FADeviceApiV3 / FAExt*Client / biz 协议      │
├────────────────────────────────────────────────────────────┤
│ VenusSDK（aar）：SPP 链路 / 系统 / 显示 / 文件                 │
└────────────────────────────────────────────────────────────┘
```

## 2. 模块与包结构

### 2.1 `floatair-device`

```
com.jytekai.floatair.device
├── api/          FADeviceApiV3(+Impl)、FloatairApp、FloatairAppCallback、FloatairAppHandle、FloatairRequestCallback
├── core/         FASystemRawClient、FASystemIndListener、FAErrorCodes、FAFileTypeDirs
│   └── runtime/  FAH6Runtime、FAH6AppRegistry、FARuntimeState、FASdkBridge、FAVenusSdkBridge
│       └── biz/  FABizCodec、FABizEnvelope、FABizPayload、FABizConstants、FABizSessionManager/Callback
├── ext/          FAExtRawClient、FAExtAppClient、FAAppTransport
│   ├── assistant/ gallery/ minutes/ nav/ prompter/ translate/  各场景 ExtClient
└── log/          FALog
```

### 2.2 `app`

```
com.jueyuantech.glasses
├── MyApplication.java / HomeActivity.java / HomeService.java / SplashActivity.java / Scan2Activity.java
├── device/       DeviceManager、IDeviceManagerImpl、H3DeviceManagerImpl、H6DeviceManagerImpl、DeviceConnectionStage、H6ClientProvider
├── scene/        业务场景
│   ├── assistant/    AI 语音助手（Controller / SceneStore / Session）
│   ├── speech/       共享语音引擎（capture / process / config / session）
│   ├── sttcore/      转写/翻译核心场景
│   ├── minutes/      会议记录
│   ├── prompter/     提词器（Pro）
│   ├── ota/          固件升级（三套 Service / Activity）
│   ├── translate/ transcribe/   翻译 / 转写页面
│   └── audio/        从设备端获取音频测试
├── amap/         导航（含 roadnet / sync 子包：标准与增强同步）
├── stt/          语音识别工作线程（SttWorker / PrompterFollowWorker）
├── net/ db/ login/ permission/ util/ common/ adapter/ bean/ eng/   基础设施
└── ...
```

`com.jueyuantech.glasses.stt` **当前仍在使用**，不属于废弃目录。至少存在以下直接依赖入口：

- `MyApplication.initApp()` 初始化 `SttWorker` 与 `PrompterFollowWorker`
- `DBWorker` 订阅 `SttWorker`
- 旧版 `PrompterActivity` 仍使用 `PrompterFollowWorker`
- `DeviceManager` 在设备断连时会停止 `PrompterFollowWorker`

## 3. 初始化时序

入口为 [MyApplication](../../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)，`UserManager`、`SttWorker`、`PrompterFollowWorker`、`DBWorker` 等在各场景使用前完成初始化：

```
MyApplication.onCreate()
  ├─ AutoSize 适配策略（大屏 >= 600dp 取消等比缩放）
  ├─ MMKV.initialize()
  ├─ applyNightMode()
  ├─ AssistantController.init() / AssistantSceneStore.init()
  └─ if (已同意协议) initApp()
        ├─ initExternalFilesDir()                 // VenusImage / VenusOTA / VenusFTP / VenusMock
        ├─ VNSDK.init(context, VNOptions)
        ├─ DeviceManager.init(context)
        ├─ UserManager.init() / SttWorker.init() / PrompterFollowWorker.init() / DBWorker.init()
        ├─ NotificationPushManager.init()
        └─ startForegroundService(HomeService)
```

初始化细节与依赖引入见 [SDK 接入指南](sdk-integration.md)。

## 4. 设备管理抽象

- `DeviceManager`：对外门面（单例），App 各场景统一通过它操作设备。
- `IDeviceManagerImpl`：设备管理实现接口，按机型分为：
  - `H3DeviceManagerImpl`（`DEVICE_MODEL_H3 = 0`）
  - `H6DeviceManagerImpl`（`DEVICE_MODEL_H6 = 1`，配合 `H6ClientProvider` 提供 H6 应用内业务协议客户端）
- `DeviceConnectionStage`：连接阶段状态。
- 机型常量定义于 [Constants](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java#L141-L144)：`DEVICE_MODEL_UNKNOWN = -1` / `H3 = 0` / `H6 = 1`，默认 H6。

绑定、连接、重连、监听器详见 [设备管理](device-management.md)；能力请求详见 [设备能力-H3](device-api-h3.md) 与 [设备能力-H6](device-api-h6.md)。

## 5. 场景层

各场景在 `app` 侧表现为「Activity/Service + Store/Controller」，在 `floatair-device` 侧对应一个 `ext/*ExtClient`：

| 场景 | app 侧 | 协议侧 |
| --- | --- | --- |
| AI 语音助手 | `scene/assistant`、`scene/sttcore` | `ext/assistant/AssistantExtClient` |
| 导航 | `amap`、`amap/sync` | `ext/nav/NavExtClient` |
| 提词器 | `scene/prompter` | `ext/prompter/PrompterExtClient` |
| 转写 / 翻译 | `scene/transcribe`、`scene/translate`、`scene/speech` | `ext/translate/TranscribeExtClient`、`TranslateExtClient` |
| 会议记录 | `scene/minutes` | `ext/minutes/MinutesExtClient` |
| 相册 | `GalleryActivity` | `ext/gallery/GalleryExtClient` |

各场景细节见 `docs/scenes/` 下的对应文档。

## 6. H3 与 H6 差异

| 维度 | H3 | H6 |
| --- | --- | --- |
| 机型常量 | `DEVICE_MODEL_H3 = 0` | `DEVICE_MODEL_H6 = 1` |
| 管理实现 | `H3DeviceManagerImpl` | `H6DeviceManagerImpl` + `H6ClientProvider` |
| 应用内业务协议 | 无 | 支持（`floatair-device` 的 biz 协议，msgpack） |
| 固件升级 | 直连升级眼镜 | 直连升级眼镜（固件 2.0+）/ 经眼镜盒升级眼镜 / 升级眼镜盒自身 |
| 其他 | — | 支持应用内常亮、磁吸配件状态上报 |

未识别设备型号时 `DEVICE_MODEL_UNKNOWN = -1`。运行时按实际连接到的设备选择对应实现。
