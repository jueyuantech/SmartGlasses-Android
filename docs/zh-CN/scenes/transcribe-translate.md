[English](../../scenes/transcribe-translate.md) | **简体中文**

# 实时转写 / 实时翻译（Transcribe / Translate）

## 场景目标

本场景把眼镜端采集的实时语音在 App 侧完成识别（转写）或识别+翻译（翻译），并把原文、译文与显示参数下发到眼镜显示。设备侧关注点：

- 进入与退出远端视图：`VNConstant.View.TRANSCRIBE`、`VNConstant.View.TRANSLATE`、`VNConstant.View.HOME`。
- 下发文本：原文（`transcribe`）与译文（`translate`）。
- 下发显示参数：文本模式、翻译显示模式、音频来源指示、拾音方向、文本方向、字号与行/字间距。
- H6 额外：启动进度提示、设备引擎状态、触摸暂停/恢复。

页面跳转、列表与详情、退出确认、本地会话持久化、导出等与设备无关的逻辑见文末「实现参考」。

## 设备交互入口

设备交互分三层：

1. 页面层 `TranscribeActivity` / `TranslateActivity`：进入场景前调用 `DeviceManager.requestSetView(...)` 切换设备视图；退出时切回 `HOME` 再停止场景。
2. 场景服务 `SttSceneService`（前台服务）：设备交互的汇聚点。`EXTRA_FUNC` 取值 `Constants.STT_FUNC_TRANSCRIBE` / `Constants.STT_FUNC_TRANSLATE`，决定目标视图与下发通道。
3. 机型分流：`SttSceneService.isH6BoundDevice()`（`DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6`）决定走 H6 协议客户端还是 H3 的 `VNCommon`。

设备侧亦可主动进入场景：`DeviceManager.handleRemoteViewChanged(...)` 收到 `VNConstant.View.TRANSCRIBE` / `VNConstant.View.TRANSLATE` 时调用 `SttSceneController.startTranscribe(...)` / `startTranslate(...)`。

连接判定统一使用 `DeviceManager.getInstance().isDeviceConnected()`。目标视图由功能决定：翻译 → `VNConstant.View.TRANSLATE`，其余 → `VNConstant.View.TRANSCRIBE`。

整体时序（App ↔ 设备）：

```mermaid
sequenceDiagram
    participant Act as TranscribeActivity / TranslateActivity
    participant DM as DeviceManager
    participant Ctrl as SttSceneController
    participant Svc as SttSceneService
    participant Dev as 眼镜

    Act->>DM: requestSetView(TRANSCRIBE | TRANSLATE)
    DM->>Dev: 切换远端视图
    DM-->>Act: onSuccess
    Act->>Ctrl: startTranscribe / startTranslate(func, mode)
    Ctrl->>Svc: ACTION_START + EXTRA_FUNC / EXTRA_MODE
    Svc->>Svc: applyDeviceSttConfig(func)
    Svc->>Dev: 下发显示配置（H6 协议客户端 / H3 VNCommon）
    Note over Svc,Dev: 语音引擎回调 onAudioToTextResult
    Svc->>Dev: 下发文本 VNSttInfo
    Act->>DM: requestSetView(HOME)
    DM->>Dev: 切换远端视图
    Act->>Ctrl: stop()
    Ctrl->>Svc: ACTION_STOP
```

设置变更后重新下发配置：`SttSceneController.reapplyDeviceConfig(...)` → `SttSceneService.ACTION_REAPPLY_DEVICE_CONFIG` → `applyDeviceSttConfig(func)`。

## H6 对接

### 关键调用

H6 的转写/翻译为 `floatair-device` 模块的 App 协议客户端，由 `H6ClientProvider` 统一提供：

- 获取：`H6ClientProvider.getInstance().getTranscribeClient(TranscribeExtClient.Listener)` / `getTranslateClient(TranslateExtClient.Listener)`，在 `SttSceneService.getTranscribeExtClient()` / `getTranslateExtClient()` 内按需获取并缓存（`isRegistered()` 为真时复用）。
- 释放：`SttSceneService.releaseH6Clients()` → `H6ClientProvider.releaseTranscribeClient(...)` / `releaseTranslateClient(...)`（`onDestroy` 调用）。
- 回调：`TranscribeExtClient.Listener` / `TranslateExtClient.Listener` 的 `onPayload(FABizPayload)`，本场景内为空实现。

客户端标识：

| 客户端 | `APP_NAME` | `FloatairApp` 视图 |
| --- | --- | --- |
| [TranscribeExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranscribeExtClient.java) | `"transcribe"` | `VNConstant.View.TRANSCRIBE` |
| [TranslateExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranslateExtClient.java) | `"translate"` | `VNConstant.View.TRANSLATE` |

配置下发由 `SttSceneService.applyH6DeviceSttConfig(config)` 执行，转发到 `TranscribeExtClient`（转写）或 `TranslateExtClient`（翻译）：

| 方法 | CMD 常量（值） | 请求 key | 说明 |
| --- | --- | --- | --- |
| `sendSetTextMode(int)` | `CMD_SET_TEXT_MODE`（`"setTextMode"`） | `textMode` | 文本模式 |
| `sendSetTransMode(int)` | `CMD_SET_TRANS_MODE`（`"setTransMode"`） | `transMode` | 翻译显示模式（仅 `TranslateExtClient`） |
| `sendSetAudioSourceIndicator(int)` | `CMD_SET_AUDIO_SOURCE_INDICATOR`（`"setAudioSourceIndicator"`） | `audioSourceIndicator` | 音频来源指示 |
| `sendSetTextDirection(Object)` | `CMD_SET_TEXT_DIRECTION`（`"setTextDirection"`） | `textDirection` | 文本方向 |
| `sendSetFontConfig(int,int,int,cb)` | `CMD_SET_FONT_CONFIG`（`"setFontConfig"`） | `weight` / `rowSpace` / `wordSpace` | 字号与行/字间距 |
| `sendSetMicDirectional(int)` | `CMD_SET_MIC_DIRECTIONAL`（`"setMicDirectional"`） | `micDirectional` | 拾音方向（本场景调用被注释） |
| `sendSetState(int)` | `CMD_SET_STATE`（`"setState"`） | `state` | 设备引擎状态（受特性开关约束） |
| `sendUpdateSttInfo(Object)` | `CMD_UPDATE_STT_INFO`（`"updateSttInfo"`） | — | 下发文本，不可靠包 |

下发实现：`sendSetXxx` 经 `sendTypedCommand(...)` → `appClient.sendBizRequest(null, cmd, data, cb)`（带 `RequestCallback`）；`sendUpdateSttInfo(...)` → `appClient.sendBizPacketUnreliable(null, "updateSttInfo", sttInfo)`（不可靠包，无回执，见 [FAExtAppClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java)）。

设备引擎状态 `sendSetState(...)` 仅由 `SttSceneService.syncDeviceEngineState(...)` 发送，且前置条件为 `SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL == true`（当前为 `false`，因此未实际发送）；取值 `DEVICE_ENGINE_STATE_STOPPED=0` / `DEVICE_ENGINE_STATE_STARTED=1`。

启动进度（H6 专属）：`SttSceneService.showStartupProgress()` → `DeviceManager.requestShowProgress(STARTUP_PROGRESS_OPA=80, STARTUP_PROGRESS_TEXT="启动中", ...)`；`hideStartupProgress(...)` → `DeviceManager.requestDismissProgress(...)`（两者均先判定 `isH6BoundDevice()` 与 `isDeviceConnected()`）。

视图切换：页面与场景均通过 `DeviceManager.requestSetView(...)`，H6 由 `H6DeviceManagerImpl.requestSetView(...)` → `h6DeviceApi.system().setView(...)` 实现。

### 交互时序

```mermaid
sequenceDiagram
    participant Act as TranscribeActivity / TranslateActivity
    participant DM as DeviceManager
    participant Svc as SttSceneService
    participant HC as H6ClientProvider
    participant Cli as TranscribeExtClient / TranslateExtClient
    participant Dev as H6 眼镜

    Act->>DM: requestSetView(TRANSCRIBE | TRANSLATE)
    DM->>Dev: setView
    DM-->>Act: onSuccess
    Act->>Svc: startTranscribe / startTranslate(func, mode)
    Svc->>Svc: applyDeviceSttConfig(func)（H6 分支）
    Svc->>HC: getTranscribeClient(listener) / getTranslateClient(listener)
    HC-->>Svc: 已注册 client
    Svc->>Cli: sendSetTextMode / sendSetTransMode / sendSetAudioSourceIndicator / sendSetTextDirection / sendSetFontConfig
    Cli->>Dev: 业务请求（setTextMode / setTransMode / …）
    Svc->>DM: requestShowProgress(80, "启动中")
    DM->>Dev: showProgress
    Note over Svc,Dev: 引擎回调 onAudioToTextResult
    Svc->>Cli: sendUpdateSttInfo(VNSttInfo)
    Cli->>Dev: sendBizPacketUnreliable(updateSttInfo)
    Act->>DM: requestSetView(HOME)
    DM->>Dev: setView(HOME)
    Act->>Svc: stop()
    Svc->>HC: releaseTranscribeClient / releaseTranslateClient
```

## H3 对接

### 关键调用

H3 通过 `VNCommon` 静态方法下发（设备监听在 `H3DeviceManagerImpl.activate()` 中注册）。`SttSceneService` 直接调用 `VNCommon`，不经过 `H3DeviceManagerImpl` 的封装方法。

配置下发由 `SttSceneService.applyH3DeviceSttConfig(config)` 执行：

| 调用 | 参数 | 说明 |
| --- | --- | --- |
| `VNCommon.setTextMode(view, textMode, null)` | `VNConstant.SttConfig.TextMode.*` | 文本模式 |
| `VNCommon.setTransMode(view, transShowMode, null)` | 翻译显示模式 | 仅翻译 |
| `VNCommon.setAudioSourceIndicator(view, audioSourceIndicator, null)` | `VNConstant.SttConfig.AudioSource.*` | 音频来源指示 |
| `VNCommon.setMicDirectional(view, micDirectional, null)` | `VNConstant.SttConfig.MicDirectional.*` | 拾音方向 |
| `VNCommon.setTextDirection(view, textDirection, null)` | `TextDirection` bean | 文本方向 |
| `VNCommon.setFontConfig(view, fontConfig, null)` | `FontConfig{weight, rowSpace, wordSpace}` | 字号与行/字间距 |

文本下发由 `SttSceneService.pushH3ResultToDevice(payload)` 执行：

- `VNCommon.updateSttInfo(payload.venusView, payload.sttInfo, null)`。

提示类文本同样走 `VNCommon.updateSttInfo(...)`：启动失败 `pushStartupFailureToDevice()`（`MsgType.SYS` + `transcribe="失败"`）、聆听提示 `pushListeningHintToDevice()`（`MsgType.HINT`）。

H3 不发设备引擎状态、不显示启动进度（`showStartupProgress()` / `syncDeviceEngineState(...)` 均在非 H6 或特性关闭时提前返回）。视图切换同样经 `DeviceManager.requestSetView(...)`，H3 由 `H3DeviceManagerImpl.requestSetView(...)` → `VNCommon.setView(viewId, callback)` 实现。

### 交互时序

```mermaid
sequenceDiagram
    participant Act as TranscribeActivity / TranslateActivity
    participant DM as DeviceManager
    participant Svc as SttSceneService
    participant VN as VNCommon
    participant Dev as H3 眼镜

    Act->>DM: requestSetView(TRANSCRIBE | TRANSLATE)
    DM->>VN: setView
    VN->>Dev: setView
    VN-->>DM: onSuccess
    DM-->>Act: onSuccess
    Act->>Svc: startTranscribe / startTranslate(func, mode)
    Svc->>Svc: applyDeviceSttConfig(func)（H3 分支）
    Svc->>VN: setTextMode / setTransMode / setAudioSourceIndicator / setMicDirectional / setTextDirection / setFontConfig
    VN->>Dev: 逐项下发
    Note over Svc,Dev: 引擎回调 onAudioToTextResult
    Svc->>VN: updateSttInfo(view, VNSttInfo, null)
    VN->>Dev: updateSttInfo
    Act->>DM: requestSetView(HOME)
    DM->>VN: setView(HOME)
    Act->>Svc: stop()
```

## H6 与 H3 差异

| 维度 | H3 | H6 |
| --- | --- | --- |
| 下发通道 | `VNCommon` 静态方法，`SttSceneService` 直接调用 | `H6ClientProvider` 提供 `TranscribeExtClient` / `TranslateExtClient`，先获取再下发 |
| 视图切换实现 | `H3DeviceManagerImpl.requestSetView` → `VNCommon.setView` | `H6DeviceManagerImpl.requestSetView` → `h6DeviceApi.system().setView` |
| 文本下发 | `VNCommon.updateSttInfo(view, sttInfo, null)` | `sendUpdateSttInfo(sttInfo)` → `sendBizPacketUnreliable`（不可靠包） |
| 显式配置下发 | 逐项 `VNCommon.setXxx` | 逐项 `client.sendSetXxx`，依赖 `transport` 已安装且客户端已注册，否则返回 `null` 并跳过 |
| 翻译显示模式 | `VNCommon.setTransMode` | `TranslateExtClient.sendSetTransMode` |
| 拾音方向 | `VNCommon.setMicDirectional` 生效 | `sendSetMicDirectional` 调用被注释，不发送 |
| 设备引擎状态 | 不下发 | `sendSetState`，且需 `ENABLE_PAUSE_RESUME_CONTROL == true`（当前 `false`，未发送） |
| 启动进度提示 | 不显示 | `requestShowProgress` / `requestDismissProgress` |
| 触摸暂停/恢复 | 无 | `DeviceManager.addDeviceTouchListener`（同样受 `ENABLE_PAUSE_RESUME_CONTROL` 约束） |

共同点：

- 文本内容、字段一致：下发 `VNSttInfo`，`msgId` 首块为 `"stt_" + channelId + "_" + 时间戳`，`area = VNConstant.SttInfo.Area.RIGHT`，`msgType = VNConstant.SttInfo.MsgType.STT`，`actionType` 首块 `NEW`、后续 `UPDATE`，`isFinal` 取 `1/0`，`transcribe` / `translate` 分别填原文与译文，`createdAt = Utils.getTimezoneOffsetTimestampSeconds()`。
- 均由 `maybePushResultToDevice(result)` 决定是否下发：设备已连接，且结果通道等于 `resolveForwardResultChannelId()` 时下发；首块结束后 `activeDeviceMsgId` 清空。
- 均未下发 `setLanguageHint` / `sendSetLanguageHint`（配置中虽构造 `LanguageHint`，但两条路径都不发送）。

## 最小实现条件

- 设备已连接：`DeviceManager.getInstance().isDeviceConnected()` 为真。
- 已绑定机型已知：`getBoundDeviceModel()` 返回 `Constants.DEVICE_MODEL_H3` 或 `Constants.DEVICE_MODEL_H6`。
- H6：`H6DeviceManagerImpl.onLinkConnected()` 已执行 `H6ClientProvider.getInstance().installTransport(h6DeviceApi.ext())`，且 `buildH6AppSpecs()` 注册了 `transcribe` / `translate` app；`getTranscribeClient(...)` / `getTranslateClient(...)` 返回非空。
- 进入顺序：`DeviceManager.requestSetView(TRANSCRIBE | TRANSLATE)` 成功后回调内再调用 `SttSceneController.startTranscribe(...)` / `startTranslate(...)`；退出时先 `requestSetView(HOME)` 再 `SttSceneController.stop(...)`。
- 权限：首次进入需授予 `Manifest.permission.RECORD_AUDIO`。
- 文本模式：`Constants.MMKV_TEXT_MODE_KEY`（`TEXT_MODE_CURRENT_ONLY=0` / `TEXT_MODE_CURRENT_AND_HISTORICAL=1`）映射为 `VNConstant.SttConfig.TextMode.*`。
- 翻译显示模式：`Constants.MMKV_TRANS_SHOW_MODE_KEY`（`TRANS_SHOW_MODE_TRANSLATION_ONLY=0` / `ORIGINAL_AND_TRANSLATION=1` / `ORIGINAL_ONLY=2`），仅翻译下发。
- 字号：`Constants.MMKV_STT_GLASSES_FONT_LEVEL_KEY`（0..4）经 `Constants.clampSttGlassesFontLevel(...)` 与 `Constants.sttGlassesFontSizePxForLevel(...)` 得到像素值；`rowSpacePx = Constants.STT_GLASSES_ROW_SPACE_PX`（8），`wordSpacePx = Constants.STT_GLASSES_WORD_SPACE_PX`（0）。
- 音频来源指示：采集源为 `Constants.SPEECH_CAPTURE_SOURCE_PHONE` 时 `VNConstant.SttConfig.AudioSource.PHONE`，否则 `GLASSES`；H6 强制 `SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`。

## 实现参考

设备交互之外的 App 内部实现（页面状态机、计时、列表 / 详情、退出确认、本地持久化）：

| 类别 | 文件 |
| --- | --- |
| 页面 | [TranscribeActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/transcribe/TranscribeActivity.java)、[TranslateActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/translate/TranslateActivity.java) |
| 会话列表/详情 | `TranscribeSessionListActivity` / `TranscribeSessionDetailActivity` / `TranslateSessionListActivity` / `TranslateSessionDetailActivity`（同目录） |
| 场景编排 | [SttSceneController.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneController.java)、[SttSceneService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneService.java)、[SttSceneSpecFactory.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneSpecFactory.java) |
| 状态分发 | [SttSceneStore.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneStore.java)、[SttSceneSnapshot.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneSnapshot.java)、[SttSceneUpdate.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneUpdate.java)、[SttSceneMessage.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneMessage.java) |
| 取值/特性 | [SttSceneValues.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneValues.java)、[SttSceneFeatures.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneFeatures.java) |
| 设置面板 | [SttSettingsFragment.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSettingsFragment.java) |
| 语音引擎 | [Speech.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/Speech.java)（`scene/speech/**`：采集、识别、会话） |
| 配置解析 | [SpeechConfigFacade.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/config/SpeechConfigFacade.java)、[SpeechSelectionStore.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/config/store/SpeechSelectionStore.java) |
| 常量 | [Constants.java](../../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) |
| H6 协议客户端 | [TranscribeExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranscribeExtClient.java)、[TranslateExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranslateExtClient.java)、[FAExtAppClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java) |
| 设备管理 | [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)、[H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)、[H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)、[H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) |

相关文档：[架构说明](../architecture.md)、[floatair-device 设备协议](../floatair-device.md)、[设备管理](../device-management.md)。
