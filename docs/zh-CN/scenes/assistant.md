[English](../../scenes/assistant.md) | **简体中文**

# AI 语音助手（Assistant）

## 场景目标

App 采集眼镜端音频并驱动一次语音问答会话，把识别文本、回答文本与系统/提示文本下发到眼镜端显示，同时响应眼镜端发起的打开/关闭/唤醒词与视图切换。设备侧交互只包含两类数据：

- 上行音频：眼镜麦克风采集的 PCM，经 App 转发到百炼云端做识别，不下发回设备。
- 下行文本/字幕：`VNSttInfo`（问题、回答、系统、提示），由 App 下发到眼镜显示。
- 控制指令：视图切换、触摸事件、电量/亮度查询（问答意图命中时触发）。

本文描述 App 与眼镜之间的接口与数据流；页面跳转、UI 状态机、会话历史、持久化等与设备交互无关，见文末「实现参考」。

> 本场景依赖的第三方服务仅用于演示接入流程与实现效果，开发者可参照替换为其他同类服务。

## 设备交互入口

所有设备交互经 [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) 统一封装，助手相关能力由 [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) 实现。

设备侧助手交互有两种方式，机型支持范围不同：

- **全屏 AI（app `"ai"` / `View.AI`）**：H3、H6 均支持。眼镜切到 `View.AI` 视图，App 把文本下发到该视图。
- **悬浮窗助手**：仅 H6 支持。App 主动打开眼镜浮窗并下发文本。H3 不支持：`openAssistant` / `closeAssistant` / `updateAssistantSttInfo` 与 `onAssistantOpen` / `onAssistantClose` 回调均返回 `VNError.BIZ_UNSUPPORTED`，H3 同时不支持 KWS（`setKeywordSpottingEnabled` 返回 `BIZ_UNSUPPORTED`）。

App 调用设备（下行）：

| 能力 | DeviceManager 接口 | 传递数据 | 机型 |
| --- | --- | --- | --- |
| 打开助手（浮窗） | `requestOpenAssistant(VNCommonCallBack<Void>)` | `h6DeviceApi.system().openAssistant(...)` | 仅 H6 |
| 关闭助手（浮窗） | `requestCloseAssistant(VNCommonCallBack<Void>)` | `h6DeviceApi.system().closeAssistant(...)` | 仅 H6 |
| 更新助手文本（浮窗） | `requestUpdateAssistantSttInfo(VNSttInfo, VNCommonCallBack<Void>)` | `h6DeviceApi.system().updateAssistantSttInfo(...)` | 仅 H6 |
| 切换远端视图 | `requestSetView(int, VNCommonCallBack<Void>)` | `VNConstant.View.AI` / `HOME` / `GALLERY` / `PROMPTER` / `TRANSLATE` | H3 / H6 |
| 发送触摸事件 | `requestSendTouchEvent(int)` | `VNConstant.TouchEvent.DOUBLE_TAP` | H3 / H6 |
| 查询电量 | `requestSystemStatus(VNCommonCallBack<VNSystemStatus>)` | `check_battery` 指令 | H3 / H6 |
| 亮度 | `requestSetBrightness(...)` / `requestSystemConfig(...)` / `requestSystemConfigRefresh()` | `set_brightness`、增减亮度指令 | H3 / H6 |

设备回调进入助手（上行），由 [AssistantController.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java) 注册：

| 回调 | 注册点 | 处理 | 机型 |
| --- | --- | --- | --- |
| `DeviceAssistantListener.onAssistantOpen()` | `DeviceManager.addDeviceAssistantListener(...)` | `AssistantController.onAssistantOpenFromDevice()` | 仅 H6 |
| `DeviceAssistantListener.onAssistantClose()` | 同上 | `AssistantController.onAssistantCloseFromDevice()` | 仅 H6 |
| `DeviceAssistantListener.onKeywordSpotting()` | 同上 | `AssistantController.onKeywordSpotting()` | 仅 H6 |
| `DeviceStatusListener.onViewChanged(int)` | `DeviceManager` 内部 `handleRemoteViewChanged(...)` | `View.AI` → `onFullScreenAiEntered(false)`；`View.HOME` → `onFullScreenAiExited()` | H3 / H6 |

`DeviceManager` 构造时已 `addDeviceAssistantListener(defaultDeviceAssistantListener)`，默认监听器把上述回调转发给 `AssistantController` 单例；其中助手类回调（浮窗、唤醒词）仅在 H6 触发，视图回调在 H3 / H6 均触发。

设备端助手有两种形式：

- 全屏 AI：眼镜切到 `View.AI` 视图，App 进入 `fullScreenAiActive`；退出由眼镜切回 `View.HOME` 触发。H3、H6 均支持。
- 浮窗助手：App 主动 `requestOpenAssistant` 打开眼镜浮窗；浮窗未就绪时文本先入队，`onSuccess` 回执后统一下发。仅 H6 支持。

## 文本下发通道（按机型分流）

[AssistantController.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java) `sendAssistantSttInfo(...)` 在 `fullScreenAiActive == true` 时按机型选择全屏 AI 通道，否则走浮窗通道：

| 通道 | H6 | H3 |
| --- | --- | --- |
| 全屏 AI（`View.AI`） | `AssistantExtClient.sendUpdateSttInfo(...)`（app `"ai"`，biz `"updateSttInfo"`） | `VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null)` |
| 浮窗助手 | `h6DeviceApi.system().updateAssistantSttInfo(...)` | 不支持（`BIZ_UNSUPPORTED`） |

## H6 对接

### 关键调用

- 打开/关闭助手：`DeviceManager.requestOpenAssistant(...)` / `requestCloseAssistant(...)` → [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) → `h6DeviceApi.system().openAssistant(...)` / `closeAssistant(...)`。
- 浮窗文本下发：[AssistantController.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java) `sendAssistantSttInfo(...)` 在 `fullScreenAiActive == false` 时调用 `DeviceManager.requestUpdateAssistantSttInfo(sttInfo, null)` → `h6DeviceApi.system().updateAssistantSttInfo(...)`。
- 全屏 AI 文本下发：`sendAssistantSttInfo(...)` 在 `fullScreenAiActive == true` 时走 [AssistantExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/assistant/AssistantExtClient.java)：
  - 客户端自身注册为 `FloatairApp(VNConstant.View.AI, "ai")`。
  - 方法 `sendUpdateSttInfo(Object sttInfo)`，业务命令 `CMD_UPDATE_STT_INFO = "updateSttInfo"`。
  - 由 `H6ClientProvider.getInstance().getAiClient(listener)` 获取（见 [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)），结束时 `releaseAiClient(...)`。`AssistantController` 用的 `aiClientListener` 为空实现：该 app 通道只下发、不接收 payload。
- 音频采集：[AssistantAudioCaptureBridge.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java) 在 H6 下创建 `TwinAudioCaptureProvider`，调用 `VNTwin.startAudio(device, AUDIO_MODE_CONFERENCE, AUDIO_UPLOAD_SOURCE_CUSTOM_A, AUDIO_UPLOAD_SOURCE_NONE, 0)`，经 `VNTwinAudioListener.onPcmFrame(channel, pcm)` 回帧，仅透传 `ch0`；停止时 `VNTwin.stopAudio()`。

### 交互时序

```mermaid
sequenceDiagram
    autonumber
    participant Dev as 眼镜(H6)
    participant DM as DeviceManager
    participant AC as AssistantController
    participant AI as AssistantExtClient
    participant BL as BailianAssistantSession
    participant Cloud as 百炼云端

    Note over Dev,AC: 触发（唤醒词 / 设备打开 / 浮窗）
    Dev->>DM: onKeywordSpotting() / onAssistantOpen()
    DM->>AC: onKeywordSpotting() / onAssistantOpenFromDevice()
    AC->>DM: requestOpenAssistant(cb)
    DM->>Dev: h6DeviceApi.system().openAssistant()
    DM-->>AC: cb.onSuccess → floatingAssistantReady = true

    Note over AC,Cloud: 采集与识别
    AC->>BL: startSpeech()
    BL->>Dev: VNTwin.startAudio(...)
    Dev-->>BL: onPcmFrame(ch0)（仅 ch0 透传）
    BL->>Cloud: sendAudioData(pcm)
    Cloud-->>BL: onAsrText(text, finished)
    BL-->>AC: onAsrText(text, finished)

    Note over AC,Dev: 问题文本下发
    AC->>AC: sendAssistantSttInfo(RIGHT, NEW|UPDATE, STT)
    alt 全屏 AI（fullScreenAiActive）
        AC->>AI: sendUpdateSttInfo(sttInfo)
        AI->>Dev: biz "updateSttInfo"
    else 浮窗助手
        AC->>DM: requestUpdateAssistantSttInfo(sttInfo)
        DM->>Dev: h6DeviceApi.system().updateAssistantSttInfo()
    end

    Note over AC,Dev: 回答文本下发
    Cloud-->>BL: onAnswerText(text, finished)
    BL-->>AC: onAnswerText(text, finished)
    AC->>AC: sendAssistantSttInfo(LEFT, NEW|UPDATE, STT)
    AC->>AI: sendUpdateSttInfo(sttInfo)（全屏 AI）
    AC->>DM: requestUpdateAssistantSttInfo(sttInfo)（浮窗）
    AI-->>Dev: biz "updateSttInfo"
    DM-->>Dev: h6DeviceApi.system().updateAssistantSttInfo()

    Note over Dev,AC: 退出
    Dev->>DM: onAssistantClose() / onViewChanged(View.HOME)
    DM->>AC: onAssistantCloseFromDevice() / onFullScreenAiExited()
    AC->>DM: requestCloseAssistant(null)（浮窗）
    AC->>AI: releaseAiClient()（全屏 AI）
```

## H3 对接

- 全屏 AI 文本：`sendAssistantSttInfo(...)` 在 `fullScreenAiActive == true` 且非 H6 时直接 `VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null)`。
- 进入方式：H3 不支持浮窗助手与唤醒（`onAssistantOpen()` / `onKeywordSpotting()` 不触发），进入助手依赖眼镜切换到 `View.AI` 视图（`onViewChanged` → `onFullScreenAiEntered`）。
- 悬浮窗助手不支持：`requestOpenAssistant` / `requestCloseAssistant` / `requestUpdateAssistantSttInfo`（对应 `VNCommon.openAssistant` / `closeAssistant` / `updateAssistantSttInfo`）在 H3 返回 `VNError.BIZ_UNSUPPORTED`；KWS 同样不支持。
- 音频采集：[AssistantAudioCaptureBridge.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java) 在非 H6 下创建 `ScoCaptureProvider`，`onBeforeStart()` 调 `AudioManager.startBluetoothSco()` + `setBluetoothScoOn(true)`，`MediaRecorder.AudioSource.MIC` 采集，停止时 `stopBluetoothSco()`。

### 交互时序

```mermaid
sequenceDiagram
    autonumber
    participant Dev as 眼镜(H3)
    participant DM as DeviceManager
    participant AC as AssistantController
    participant BL as BailianAssistantSession
    participant VN as VNCommon
    participant Cloud as 百炼云端

    Note over Dev,AC: 进入全屏 AI
    Dev->>DM: onViewChanged(View.AI)
    DM->>AC: onFullScreenAiEntered(false)
    Note over AC: fullScreenAiActive = true

    Note over AC,Cloud: 采集与识别
    AC->>BL: startSpeech()
    BL->>Dev: SCO（startBluetoothSco + MIC）
    Dev-->>BL: PCM 帧
    BL->>Cloud: sendAudioData(pcm)
    Cloud-->>BL: onAsrText(text, finished)
    BL-->>AC: onAsrText(text, finished)

    Note over AC,Dev: 文本/字幕下发
    AC->>VN: updateSttInfo(View.AI, sttInfo)（问题 Area.RIGHT）
    VN->>Dev: 文本
    Cloud-->>AC: onAnswerText(text, finished)
    AC->>VN: updateSttInfo(View.AI, sttInfo)（回答 Area.LEFT）
    VN->>Dev: 文本

    Note over Dev,AC: 退出全屏 AI
    Dev->>DM: onViewChanged(View.HOME)
    DM->>AC: onFullScreenAiExited()
```

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 触发入口 | 唤醒词、设备打开、浮窗打开、`View.AI` | 仅 `View.AI`（`onAssistantOpen()` / `onKeywordSpotting()` 不触发） |
| 全屏 AI 文本通道 | `AssistantExtClient.sendUpdateSttInfo()`（app `"ai"`，biz `"updateSttInfo"`） | `VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null)` |
| 浮窗助手 | 支持：`openAssistant` / `closeAssistant` / `updateAssistantSttInfo` | 不支持（上述接口与 `onAssistantOpen` / `onAssistantClose`、KWS 均返回 `BIZ_UNSUPPORTED`） |
| 文本客户端获取 | `H6ClientProvider.getInstance().getAiClient(listener)` / `releaseAiClient(...)` | 无（直接静态调用 `VNCommon`） |
| 音频采集 | `TwinAudioCaptureProvider`：`VNTwin.startAudio(...)`，仅 `ch0` | `ScoCaptureProvider`：`startBluetoothSco()` + `MediaRecorder.AudioSource.MIC` |
| 百炼内部 AEC | `ASSISTANT_BAILIAN_INTERNAL_AEC_H6_ENABLED = false` | `ASSISTANT_BAILIAN_INTERNAL_AEC_H3_ENABLED = true` |

共同点：全屏 AI（`View.AI`）通道与音频采集在两种机型上都可用；会话引擎、识别/TTS 相同（`ASSISTANT_CAPTURE_BACKEND = CAPTURE_BACKEND_GLASSES`，即眼镜采集；文本下发均为 `VNSttInfo`）。

## 最小实现条件

- 设备已绑定且已连接，`DeviceManager.getBoundDeviceModel()` 返回 `Constants.DEVICE_MODEL_H6` 或 `Constants.DEVICE_MODEL_H3`（浮窗助手需 H6；全屏 AI H3 / H6 均可）。
- 助手与设备通道已初始化：`AssistantController.init(...)`、`AssistantSceneStore.init(...)`、`DeviceManager.init(...)`（见 [MyApplication.java](../../../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)）。
- H6 浮窗：`requestOpenAssistant` 成功回执（`onSuccess`）后 `floatingAssistantReady = true` 才下发文本；未就绪时文本入队（上限 50，超出丢弃最旧），就绪后延迟 200ms 统一 `flush`。
- H6 全屏 AI：文本经 `H6ClientProvider.getAiClient(...)` 注册成功（`AssistantExtClient` app `"ai"` + `View.AI`）后才能下发。
- 百炼凭据：`BuildConfig.PROP_BAILIAN_API_KEY` / `PROP_BAILIAN_WORKSPACE_ID` / `PROP_BAILIAN_APP_ID` 均非空，否则会话不可用。
- 音频采集后端为眼镜采集：`ASSISTANT_CAPTURE_BACKEND == CAPTURE_BACKEND_GLASSES`。

## 实现参考

设备与协议：

- [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)：统一设备接口、`DeviceAssistantListener` 注册、`handleRemoteViewChanged` 视图分流。
- [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) / [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java)：`openAssistant` / `closeAssistant` / `updateAssistantSttInfo` 的机型实现（H3 转调 `VNCommon`，返回 `BIZ_UNSUPPORTED`）。
- [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) / [AssistantExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/assistant/AssistantExtClient.java)：H6 全屏 AI 文本通道（app `"ai"`，biz `"updateSttInfo"`）。

场景运行时：

- [AssistantController.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java)：入口路由、`sendAssistantSttInfo` 文本出口、指令执行、机型分流、`fullScreenAiActive` / `floatingAssistantReady` 状态。
- [BailianAssistantSession.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/BailianAssistantSession.java)：百炼会话、音频上行、ASR/回答回调、TTS；采集后端与 AEC 常量。
- [AssistantAudioCaptureBridge.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java)：按机型选择采集后端。
- [TwinAudioCaptureProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/TwinAudioCaptureProvider.java) / [ScoCaptureProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/ScoCaptureProvider.java)：H6 / H3 采集实现。
- [AssistantSceneStore.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantSceneStore.java) / [AssistantSessionRecorder.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantSessionRecorder.java)：会话历史与持久化（与设备交互无关）。

说明：本场景音频识别由百炼云端完成，不使用 `app/src/main/java/com/jueyuantech/glasses/stt/` 下的本地转写引擎；该包服务于独立的转写/翻译场景。
