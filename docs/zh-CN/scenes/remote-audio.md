[English](../../scenes/remote-audio.md) | **简体中文**

# 从设备端获取音频

从设备端获取音频有两条路径，取决于机型：

- **H6**：通过 SDK 提供的接口从眼镜获取 PCM，即 `VNTwin` 双通道音频（注册监听 → `startAudio` → 逐帧回调 → `stopAudio`）。
- **H3**：把设备当作**标准蓝牙耳机**，音频经系统蓝牙耳机通道（SCO / HFP）获取，不使用 `VNTwin`。

正式场景的音频采集封装按机型在 `VNTwin` 与蓝牙 SCO 之间分流，接入方式参见 STT 相关场景（[转写 / 翻译](transcribe-translate.md)、[AI 语音助手](assistant.md)）。工程另提供 [RemoteAudioTestActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioTestActivity.java) 作为 H6 的测试页，可直接联调 `VNTwin` 双通道音频接口。

与设备交互的核心只有两点：**向设备下发音频请求**（模式 / 采集源）与**接收设备回传的 PCM 帧**。PCM 保存、回放等与设备交互无关，见文末「实现参考」。

> 联调宿主页面：[RemoteAudioTestActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioTestActivity.java)（`scene/audio`，H6 测试页），入口在设备配置页 `DeviceConfigActivity.toRemoteAudioTestAct()`。
> 设备能力门面：[DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)。

## 场景目标

- 从已连接的 H6 眼镜获取音频，一路或两路 PCM 数据流逐帧回调到 App。
- 支持选择音频处理模式（降噪 / 定向 / 全向 / 会议 / 旁路）与采集源，据此**开始 / 停止**从设备端获取音频。
- 获取到的 PCM 在手机侧保存为裸 PCM 文件，并可在手机本地回放（与设备无关，仅列入实现参考）。

## 设备交互入口

从设备端获取音频所需的设备前置条件（`RemoteAudioTestActivity.startRecording()`）：

| 校验 | 调用 |
| --- | --- |
| 是否已绑定设备 | `DeviceManager.getInstance().isBound()` |
| 链路是否已连接 | `DeviceManager.getInstance().isDeviceConnected()` |
| 取得设备对象 | `DeviceManager.getInstance().getBoundDevice()` → `BluetoothDevice` |
| 判定机型 | `DeviceManager.getInstance().getBoundDeviceModel()`（`Constants.DEVICE_MODEL_H6` / `DEVICE_MODEL_H3`） |

- 任一前置条件不满足即中止并提示。
- H6 的音频获取由 SDK 提供的 `VNTwin` 双通道音频接口完成；H3 不使用该接口，而是作为标准蓝牙耳机经系统蓝牙 SCO（HFP）采集，见下文「H3 对接」。
- 页面入口：`DeviceConfigActivity.toRemoteAudioTestAct()` → `RemoteAudioTestActivity`。

## H6 对接

H6 通过 SDK 提供的 `VNTwin`（双通道音频）从眼镜获取音频：注册监听 → 下发 `startAudio` → 逐帧回调 PCM → `stopAudio`。正式场景中该路径由 `TwinAudioCaptureProvider` / `TwinCaptureSpec` 封装（见 STT 相关场景）；`RemoteAudioTestActivity` 则是直接联调这套接口的 H6 测试页。

### 关键调用

| 目的 | 调用 |
| --- | --- |
| 注册 / 注销 PCM 监听 | `VNTwin.setAudioListener(VNTwinAudioListener)`（注销传 `null`） |
| 开始获取音频 | `VNTwin.startAudio(device, audioMode, uploadSource1, uploadSource2, forwardChannel)` |
| 停止获取音频 | `VNTwin.stopAudio()`（先判 `VNTwin.isAudioRunning()`） |
| 查询链路状态 | `VNTwin.isAudioRunning()` |

`VNTwinAudioListener` 回调：

| 回调 | 说明 |
| --- | --- |
| `onConnected()` | 双通道音频链路已连接 |
| `onPcmFrame(int channel, byte[] pcm)` | 收到某通道的 PCM 帧，`channel` 为 `0` / `1` |
| `onDisconnected()` | 链路断开（App 在录音中会自动停止） |
| `onError(int code, String message)` | 链路错误 |

下发参数由 `RemoteAudioTestActivity.resolveAudioRequest()` 解析为 `ResolvedAudioRequest`：

- `audioMode`：`VNTwin.AUDIO_MODE_NOISE_REDUCTION` / `AUDIO_MODE_DIRECTIONAL` / `AUDIO_MODE_OMNIDIRECTIONAL` / `AUDIO_MODE_CONFERENCE` / `AUDIO_MODE_BYPASS`；
- `uploadSource1` / `uploadSource2`：由采集源经 `mapRecordSourceToUploadSource()` 映射为 `VNTwin.AUDIO_UPLOAD_SOURCE_NONE` / `CUSTOM_A` / `CUSTOM_B` / `HFP` / `A2DP`；
- `forwardChannel`：由 `RemoteAudioRules.resolveForwardChannel(audioMode, callForwardSource)` 解析（取值 0 / 1）。
- SDK 常量取值：`AUDIO_MODE_NOISE_REDUCTION=0`、`AUDIO_MODE_DIRECTIONAL=1`、`AUDIO_MODE_OMNIDIRECTIONAL=2`、`AUDIO_MODE_CONFERENCE=3`、`AUDIO_MODE_BYPASS=4`；`AUDIO_UPLOAD_SOURCE_NONE=0`、`AUDIO_UPLOAD_SOURCE_CUSTOM_A=1`、`AUDIO_UPLOAD_SOURCE_CUSTOM_B=2`、`AUDIO_UPLOAD_SOURCE_HFP=3`、`AUDIO_UPLOAD_SOURCE_A2DP=4`。

机型判定规则：机型为 `DEVICE_MODEL_H6` 时选择 `VNTwin` 双通道音频（`SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`，实现类 `TwinAudioCaptureProvider`，内部调用 `VNTwin.setAudioListener` / `VNTwin.startAudio` / `VNTwin.stopAudio`）；非 H6 机型选择系统蓝牙 SCO。

### 交互时序

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as RemoteAudioTestActivity
    participant D as DeviceManager
    participant T as VNTwin(VenusSDK)
    participant G as 眼镜(H6)

    Note over A,G: 注册 PCM 监听
    A->>T: setAudioListener(VNTwinAudioListener)

    Note over A,G: 开始获取音频
    U->>A: 点击「开始」
    A->>D: isBound() / isDeviceConnected() / getBoundDevice()
    D-->>A: BluetoothDevice
    A->>A: resolveAudioRequest() 得到 audioMode / uploadSource1 / uploadSource2 / forwardChannel
    A->>T: startAudio(device, audioMode, uploadSource1, uploadSource2, forwardChannel)
    T->>G: 建立双通道音频链路
    G-->>T: 链路就绪
    T-->>A: onConnected()
    loop 每帧 PCM
        G-->>T: PCM 帧
        T-->>A: onPcmFrame(channel, pcm)
    end

    Note over A,G: 停止获取音频
    U->>A: 点击「停止」
    A->>T: isAudioRunning() → stopAudio()
    A->>T: setAudioListener(null)
```

## H3 对接

H3 不经过 SDK 的 `VNTwin` 接口，而是把设备当作**标准蓝牙耳机**：App 走系统蓝牙耳机通道（SCO / HFP），打开 SCO 后用 `AudioRecord` 从设备侧麦克风采集 PCM。该路径在共享语音链路中实现，对应的采集实现：

- [转写 / 翻译](transcribe-translate.md)：`SttSceneSpecFactory.getResolvedCaptureSource()` 按机型解析采集源，非 H6 返回 `SPEECH_CAPTURE_SOURCE_SCO`。
- [AI 语音助手](assistant.md)：`AssistantAudioCaptureBridge.createCaptureProvider(model)` 按机型创建采集实现，非 H6 使用 `ScoCaptureProvider`。

### 关键调用

| 目的 | 调用 |
| --- | --- |
| 机型回退 | `SttSceneSpecFactory.getResolvedCaptureSource()`：非 H6 且选到 `SPEECH_CAPTURE_SOURCE_TWIN_AUDIO` 时，强制返回 `SPEECH_CAPTURE_SOURCE_SCO` |
| 选择采集实现 | `AssistantAudioCaptureBridge.createCaptureProvider(model)`：非 H6 → `new ScoCaptureProvider(context)` |
| 打开 SCO | `AudioManager.startBluetoothSco()` + `AudioManager.setBluetoothScoOn(true)`（`ScoCaptureProvider.onBeforeStart()`） |
| 采集音频 | `AudioRecord(MediaRecorder.AudioSource.MIC, 16000, CHANNEL_IN_MONO, ENCODING_PCM_16BIT)`，在 `BaseAudioRecordCaptureProvider` 中循环 `read()` |
| 音频帧回调 | `CaptureCallback.onAudioFrame(channelId, frame)` |
| 关闭 SCO | `AudioManager.stopBluetoothSco()` + `AudioManager.setBluetoothScoOn(false)`（`ScoCaptureProvider.onAfterStop()`） |

### 交互时序

```mermaid
sequenceDiagram
    participant A as AssistantAudioCaptureBridge
    participant P as ScoCaptureProvider
    participant M as AudioManager
    participant R as AudioRecord
    participant G as 眼镜(H3)

    Note over A,G: 机型判定
    A->>A: getBoundDeviceModel() != DEVICE_MODEL_H6 → ScoCaptureProvider

    Note over A,G: 开始获取音频
    A->>P: start(callback)
    P->>M: startBluetoothSco()
    P->>M: setBluetoothScoOn(true)
    M->>G: 建立蓝牙 SCO(HFP) 音频通路
    P->>R: new AudioRecord(MIC, 16000, MONO, 16BIT)
    P->>R: startRecording()
    loop 采集线程
        R-->>P: read(buffer) 得到 PCM
        P-->>A: onAudioFrame(channelId, frame)
    end

    Note over A,G: 停止获取音频
    A->>P: stop()
    P->>R: stop() / release()
    P->>M: stopBluetoothSco()
    P->>M: setBluetoothScoOn(false)
```

## H6 与 H3 差异

| 维度 | H6 | H3（非 H6） |
| --- | --- | --- |
| 机型判定 | `getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` | 其余机型 |
| 链路类型 | VenusSDK `VNTwin` 双通道音频 | 系统蓝牙 SCO（HFP） |
| 开始获取音频 | `VNTwin.startAudio(device, audioMode, uploadSource1, uploadSource2, forwardChannel)` | `AudioManager.startBluetoothSco()` + `setBluetoothScoOn(true)`，再由 `AudioRecord.startRecording()` 采集 |
| PCM 回调 | `VNTwinAudioListener.onPcmFrame(channel, pcm)`，`channel` 为 0 / 1 两路 | `CaptureCallback.onAudioFrame(channelId, frame)`，单路 |
| 停止 | `VNTwin.stopAudio()` | `AudioRecord.stop()` / `release()` + `AudioManager.stopBluetoothSco()` |
| 采集实现类 | `TwinAudioCaptureProvider` / `TwinCaptureSpec` | `ScoCaptureProvider`（继承 `BaseAudioRecordCaptureProvider`） |
| 采集后端选择 | `SttSceneSpecFactory` 返回 `SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`；`AssistantAudioCaptureBridge` 建 `TwinAudioCaptureProvider` | 非 H6 选到 TWIN 回退 `SPEECH_CAPTURE_SOURCE_SCO`，建 `ScoCaptureProvider` |
| 音频格式 | 16000 Hz / 16-bit / 单声道 | 16000 Hz / 16-bit / 单声道 |

## 最小实现条件

- 设备已绑定（`isBound()`）且链路已连接（`isDeviceConnected()`）；开始前需取得 `getBoundDevice()` 返回的 `BluetoothDevice`。
- 权限：`RECORD_AUDIO`（运行时授权）、`MODIFY_AUDIO_SETTINGS`，以及蓝牙连接相关权限（`BLUETOOTH_CONNECT` 等），见 [AndroidManifest.xml](../../../app/src/main/AndroidManifest.xml)。
  - H3 的 `BaseAudioRecordCaptureProvider.start()` 会显式校验 `RECORD_AUDIO`，未授权直接回调错误。
- H6：将已连接的 `BluetoothDevice` 传给 `VNTwin.startAudio(...)`；使用前先 `setAudioListener` 注册，结束时 `stopAudio()` 并 `setAudioListener(null)` 注销。
- H3：系统蓝牙 SCO（HFP）可用；流程为开 SCO → `AudioRecord` 采集 → 关 SCO。
- 音频格式统一为 16000 Hz / 16-bit / 单声道。
- 页面 / 会话销毁时需停止获取音频并注销监听（`RemoteAudioTestActivity.onDestroy()`：`stopRecordingInternal(...)` + `VNTwin.setAudioListener(null)`）。

## 实现参考

| 文件 | 说明 |
| --- | --- |
| [RemoteAudioTestActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioTestActivity.java) | H6 测试页：设备前置校验、`VNTwin` 下发 / 回调、PCM 保存、本地回放 |
| [RemoteAudioRules.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioRules.java) | 采集源常量、模式白名单、`forwardChannel` 解析等纯逻辑 |
| [DeviceConfigActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/DeviceConfigActivity.java) | 测试页入口（`toRemoteAudioTestAct()`） |
| [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | 设备能力门面（绑定 / 连接状态、设备对象、机型） |
| [SttSceneSpecFactory.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneSpecFactory.java) | 机型判定与回退（H6 → TWIN，非 H6 → SCO） |
| [AssistantAudioCaptureBridge.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java) | 按机型创建采集实现（H6 → `TwinAudioCaptureProvider`，否则 `ScoCaptureProvider`） |
| [TwinAudioCaptureProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/TwinAudioCaptureProvider.java) | H6 的 `VNTwin` 采集封装 |
| [TwinCaptureSpec.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/TwinCaptureSpec.java) | H6 双通道采集参数（模式 / 上传源 / 转发源） |
| [ScoCaptureProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/ScoCaptureProvider.java) | H3 的 SCO 采集实现 |
| [BaseAudioRecordCaptureProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/BaseAudioRecordCaptureProvider.java) | `AudioRecord` 采集基类（16000 / 单声道 / 16-bit） |
| [Constants.java](../../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | `DEVICE_MODEL_H3` / `DEVICE_MODEL_H6`、`SPEECH_CAPTURE_SOURCE_*` |
