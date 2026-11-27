**English** | [简体中文](../zh-CN/scenes/assistant.md)

# AI Voice Assistant (Assistant)

## Scene Goal

The app captures audio from the glasses and drives a single voice Q&A session: it sends recognized text, answer text, and system/hint text to the glasses for display, and responds to open/close/wake-word events and view switches initiated by the glasses. Device-side interaction involves only two kinds of data:

- Uplink audio: PCM captured by the glasses microphone, forwarded by the app to the Bailian cloud for recognition; not sent back to the device.
- Downlink text/subtitles: `VNSttInfo` (question, answer, system, hint), sent by the app to the glasses for display.
- Control commands: view switch, touch events, battery/brightness queries (triggered when a Q&A intent matches).

This document describes the interfaces and data flow between the app and the glasses; page navigation, UI state machine, session history, and persistence are unrelated to device interaction—see "Implementation Reference" at the end.

> The third-party service used by this scene is for demonstrating the integration process and its result only; developers may replace it with another service of the same kind.

## Device Interaction Entry Points

All device interaction is unified behind [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java); assistant-related capabilities are implemented by [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java).

Device-side assistant interaction has two forms, with different model support:

- **Full-screen AI (app `"ai"` / `View.AI`)**: supported on both H3 and H6. The glasses switch to the `View.AI` view, and the app sends text to that view.
- **Floating-window assistant**: supported only on H6. The app proactively opens the glasses floating window and sends text. Not supported on H3: `openAssistant` / `closeAssistant` / `updateAssistantSttInfo` and the `onAssistantOpen` / `onAssistantClose` callbacks all return `VNError.BIZ_UNSUPPORTED`; H3 also does not support KWS (`setKeywordSpottingEnabled` returns `BIZ_UNSUPPORTED`).

App calls the device (downlink):

| Capability | DeviceManager interface | Data passed | Model |
| --- | --- | --- | --- |
| Open assistant (floating window) | `requestOpenAssistant(VNCommonCallBack<Void>)` | `h6DeviceApi.system().openAssistant(...)` | H6 only |
| Close assistant (floating window) | `requestCloseAssistant(VNCommonCallBack<Void>)` | `h6DeviceApi.system().closeAssistant(...)` | H6 only |
| Update assistant text (floating window) | `requestUpdateAssistantSttInfo(VNSttInfo, VNCommonCallBack<Void>)` | `h6DeviceApi.system().updateAssistantSttInfo(...)` | H6 only |
| Switch remote view | `requestSetView(int, VNCommonCallBack<Void>)` | `VNConstant.View.AI` / `HOME` / `GALLERY` / `PROMPTER` / `TRANSLATE` | H3 / H6 |
| Send touch event | `requestSendTouchEvent(int)` | `VNConstant.TouchEvent.DOUBLE_TAP` | H3 / H6 |
| Query battery | `requestSystemStatus(VNCommonCallBack<VNSystemStatus>)` | `check_battery` command | H3 / H6 |
| Brightness | `requestSetBrightness(...)` / `requestSystemConfig(...)` / `requestSystemConfigRefresh()` | `set_brightness`, increase/decrease brightness commands | H3 / H6 |

Device callbacks into the assistant (uplink) are registered by [AssistantController.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java):

| Callback | Registration point | Handling | Model |
| --- | --- | --- | --- |
| `DeviceAssistantListener.onAssistantOpen()` | `DeviceManager.addDeviceAssistantListener(...)` | `AssistantController.onAssistantOpenFromDevice()` | H6 only |
| `DeviceAssistantListener.onAssistantClose()` | same as above | `AssistantController.onAssistantCloseFromDevice()` | H6 only |
| `DeviceAssistantListener.onKeywordSpotting()` | same as above | `AssistantController.onKeywordSpotting()` | H6 only |
| `DeviceStatusListener.onViewChanged(int)` | `DeviceManager` internal `handleRemoteViewChanged(...)` | `View.AI` → `onFullScreenAiEntered(false)`; `View.HOME` → `onFullScreenAiExited()` | H3 / H6 |

`DeviceManager` calls `addDeviceAssistantListener(defaultDeviceAssistantListener)` in its constructor; the default listener forwards the above callbacks to the `AssistantController` singleton. Assistant-related callbacks (floating window, wake word) fire only on H6, while the view callback fires on both H3 and H6.

The device-side assistant has two forms:

- Full-screen AI: the glasses switch to the `View.AI` view and the app enters `fullScreenAiActive`; exit is triggered by the glasses switching back to `View.HOME`. Supported on both H3 and H6.
- Floating-window assistant: the app proactively calls `requestOpenAssistant` to open the glasses floating window; while the floating window is not ready, text is queued and sent in one batch after the `onSuccess` acknowledgment. Supported only on H6.

## Text Send Channel (routed by model)

[AssistantController.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java) `sendAssistantSttInfo(...)` selects the full-screen AI channel by model when `fullScreenAiActive == true`; otherwise it uses the floating-window channel:

| Channel | H6 | H3 |
| --- | --- | --- |
| Full-screen AI (`View.AI`) | `AssistantExtClient.sendUpdateSttInfo(...)` (app `"ai"`, biz `"updateSttInfo"`) | `VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null)` |
| Floating-window assistant | `h6DeviceApi.system().updateAssistantSttInfo(...)` | not supported (`BIZ_UNSUPPORTED`) |

## H6 Integration

### Key Calls

- Open/close assistant: `DeviceManager.requestOpenAssistant(...)` / `requestCloseAssistant(...)` → [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) → `h6DeviceApi.system().openAssistant(...)` / `closeAssistant(...)`.
- Floating-window text send: [AssistantController.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java) `sendAssistantSttInfo(...)` calls `DeviceManager.requestUpdateAssistantSttInfo(sttInfo, null)` when `fullScreenAiActive == false` → `h6DeviceApi.system().updateAssistantSttInfo(...)`.
- Full-screen AI text send: `sendAssistantSttInfo(...)` goes through [AssistantExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/assistant/AssistantExtClient.java) when `fullScreenAiActive == true`:
  - The client registers itself as `FloatairApp(VNConstant.View.AI, "ai")`.
  - Method `sendUpdateSttInfo(Object sttInfo)`, business command `CMD_UPDATE_STT_INFO = "updateSttInfo"`.
  - Obtained via `H6ClientProvider.getInstance().getAiClient(listener)` (see [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)); call `releaseAiClient(...)` when done. The `aiClientListener` used by `AssistantController` is a no-op: this app channel only sends and does not receive payloads.
- Audio capture: [AssistantAudioCaptureBridge.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java) creates `TwinAudioCaptureProvider` on H6 and calls `VNTwin.startAudio(device, AUDIO_MODE_CONFERENCE, AUDIO_UPLOAD_SOURCE_CUSTOM_A, AUDIO_UPLOAD_SOURCE_NONE, 0)`; frames arrive via `VNTwinAudioListener.onPcmFrame(channel, pcm)` and only `ch0` is forwarded. Call `VNTwin.stopAudio()` to stop.

### Interaction Sequence

```mermaid
sequenceDiagram
    autonumber
    participant Dev as Glasses (H6)
    participant DM as DeviceManager
    participant AC as AssistantController
    participant AI as AssistantExtClient
    participant BL as BailianAssistantSession
    participant Cloud as Bailian cloud

    Note over Dev,AC: Trigger (wake word / device open / floating window)
    Dev->>DM: onKeywordSpotting() / onAssistantOpen()
    DM->>AC: onKeywordSpotting() / onAssistantOpenFromDevice()
    AC->>DM: requestOpenAssistant(cb)
    DM->>Dev: h6DeviceApi.system().openAssistant()
    DM-->>AC: cb.onSuccess → floatingAssistantReady = true

    Note over AC,Cloud: Capture and recognition
    AC->>BL: startSpeech()
    BL->>Dev: VNTwin.startAudio(...)
    Dev-->>BL: onPcmFrame(ch0) (only ch0 forwarded)
    BL->>Cloud: sendAudioData(pcm)
    Cloud-->>BL: onAsrText(text, finished)
    BL-->>AC: onAsrText(text, finished)

    Note over AC,Dev: Send question text
    AC->>AC: sendAssistantSttInfo(RIGHT, NEW|UPDATE, STT)
    alt Full-screen AI (fullScreenAiActive)
        AC->>AI: sendUpdateSttInfo(sttInfo)
        AI->>Dev: biz "updateSttInfo"
    else Floating-window assistant
        AC->>DM: requestUpdateAssistantSttInfo(sttInfo)
        DM->>Dev: h6DeviceApi.system().updateAssistantSttInfo()
    end

    Note over AC,Dev: Send answer text
    Cloud-->>BL: onAnswerText(text, finished)
    BL-->>AC: onAnswerText(text, finished)
    AC->>AC: sendAssistantSttInfo(LEFT, NEW|UPDATE, STT)
    AC->>AI: sendUpdateSttInfo(sttInfo) (full-screen AI)
    AC->>DM: requestUpdateAssistantSttInfo(sttInfo) (floating window)
    AI-->>Dev: biz "updateSttInfo"
    DM-->>Dev: h6DeviceApi.system().updateAssistantSttInfo()

    Note over Dev,AC: Exit
    Dev->>DM: onAssistantClose() / onViewChanged(View.HOME)
    DM->>AC: onAssistantCloseFromDevice() / onFullScreenAiExited()
    AC->>DM: requestCloseAssistant(null) (floating window)
    AC->>AI: releaseAiClient() (full-screen AI)
```

## H3 Integration

- Full-screen AI text: when `fullScreenAiActive == true` and the model is not H6, `sendAssistantSttInfo(...)` directly calls `VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null)`.
- Entry: H3 does not support the floating-window assistant or wake word (`onAssistantOpen()` / `onKeywordSpotting()` do not fire); entering the assistant relies on the glasses switching to the `View.AI` view (`onViewChanged` → `onFullScreenAiEntered`).
- Floating-window assistant not supported: `requestOpenAssistant` / `requestCloseAssistant` / `requestUpdateAssistantSttInfo` (mapping to `VNCommon.openAssistant` / `closeAssistant` / `updateAssistantSttInfo`) return `VNError.BIZ_UNSUPPORTED` on H3; KWS is likewise not supported.
- Audio capture: [AssistantAudioCaptureBridge.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java) creates `ScoCaptureProvider` on non-H6 models; `onBeforeStart()` calls `AudioManager.startBluetoothSco()` + `setBluetoothScoOn(true)`, capture uses `MediaRecorder.AudioSource.MIC`, and `stopBluetoothSco()` is called on stop.

### Interaction Sequence

```mermaid
sequenceDiagram
    autonumber
    participant Dev as Glasses (H3)
    participant DM as DeviceManager
    participant AC as AssistantController
    participant BL as BailianAssistantSession
    participant VN as VNCommon
    participant Cloud as Bailian cloud

    Note over Dev,AC: Enter full-screen AI
    Dev->>DM: onViewChanged(View.AI)
    DM->>AC: onFullScreenAiEntered(false)
    Note over AC: fullScreenAiActive = true

    Note over AC,Cloud: Capture and recognition
    AC->>BL: startSpeech()
    BL->>Dev: SCO (startBluetoothSco + MIC)
    Dev-->>BL: PCM frames
    BL->>Cloud: sendAudioData(pcm)
    Cloud-->>BL: onAsrText(text, finished)
    BL-->>AC: onAsrText(text, finished)

    Note over AC,Dev: Send text/subtitles
    AC->>VN: updateSttInfo(View.AI, sttInfo) (question Area.RIGHT)
    VN->>Dev: text
    Cloud-->>AC: onAnswerText(text, finished)
    AC->>VN: updateSttInfo(View.AI, sttInfo) (answer Area.LEFT)
    VN->>Dev: text

    Note over Dev,AC: Exit full-screen AI
    Dev->>DM: onViewChanged(View.HOME)
    DM->>AC: onFullScreenAiExited()
```

## H6 vs. H3 Differences

| Dimension | H6 | H3 |
| --- | --- | --- |
| Trigger entry | Wake word, device open, floating-window open, `View.AI` | `View.AI` only (`onAssistantOpen()` / `onKeywordSpotting()` do not fire) |
| Full-screen AI text channel | `AssistantExtClient.sendUpdateSttInfo()` (app `"ai"`, biz `"updateSttInfo"`) | `VNCommon.updateSttInfo(VNConstant.View.AI, sttInfo, null)` |
| Floating-window assistant | Supported: `openAssistant` / `closeAssistant` / `updateAssistantSttInfo` | Not supported (the above interfaces plus `onAssistantOpen` / `onAssistantClose` and KWS all return `BIZ_UNSUPPORTED`) |
| Text client acquisition | `H6ClientProvider.getInstance().getAiClient(listener)` / `releaseAiClient(...)` | None (calls `VNCommon` statically) |
| Audio capture | `TwinAudioCaptureProvider`: `VNTwin.startAudio(...)`, `ch0` only | `ScoCaptureProvider`: `startBluetoothSco()` + `MediaRecorder.AudioSource.MIC` |
| Bailian internal AEC | `ASSISTANT_BAILIAN_INTERNAL_AEC_H6_ENABLED = false` | `ASSISTANT_BAILIAN_INTERNAL_AEC_H3_ENABLED = true` |

Common points: the full-screen AI (`View.AI`) channel and audio capture are available on both models; the session engine and recognition/TTS are identical (`ASSISTANT_CAPTURE_BACKEND = CAPTURE_BACKEND_GLASSES`, i.e. capture on the glasses; text send is always `VNSttInfo`).

## Minimum Implementation Requirements

- The device is bound and connected, and `DeviceManager.getBoundDeviceModel()` returns `Constants.DEVICE_MODEL_H6` or `Constants.DEVICE_MODEL_H3` (floating-window assistant requires H6; full-screen AI works on both H3 and H6).
- The assistant and device channels are initialized: `AssistantController.init(...)`, `AssistantSceneStore.init(...)`, `DeviceManager.init(...)` (see [MyApplication.java](../../app/src/main/java/com/jueyuantech/glasses/MyApplication.java)).
- H6 floating window: text is sent only after `requestOpenAssistant` returns a success acknowledgment (`onSuccess`) and `floatingAssistantReady = true`; while not ready, text is queued (cap 50; the oldest is dropped when exceeded) and flushed in one batch 200ms after ready.
- H6 full-screen AI: text can be sent only after successful registration via `H6ClientProvider.getAiClient(...)` (`AssistantExtClient` app `"ai"` + `View.AI`).
- Bailian credentials: `BuildConfig.PROP_BAILIAN_API_KEY` / `PROP_BAILIAN_WORKSPACE_ID` / `PROP_BAILIAN_APP_ID` must all be non-empty, otherwise the session is unavailable.
- The audio capture backend is glasses capture: `ASSISTANT_CAPTURE_BACKEND == CAPTURE_BACKEND_GLASSES`.

## Implementation Reference

Device and protocol:

- [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java): unified device interface, `DeviceAssistantListener` registration, `handleRemoteViewChanged` view routing.
- [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) / [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java): per-model implementations of `openAssistant` / `closeAssistant` / `updateAssistantSttInfo` (H3 delegates to `VNCommon` and returns `BIZ_UNSUPPORTED`).
- [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) / [AssistantExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/assistant/AssistantExtClient.java): H6 full-screen AI text channel (app `"ai"`, biz `"updateSttInfo"`).

Scene runtime:

- [AssistantController.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantController.java): entry routing, `sendAssistantSttInfo` text output, command execution, model routing, `fullScreenAiActive` / `floatingAssistantReady` state.
- [BailianAssistantSession.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/BailianAssistantSession.java): Bailian session, audio uplink, ASR/answer callbacks, TTS; capture backend and AEC constants.
- [AssistantAudioCaptureBridge.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java): selects the capture backend by model.
- [TwinAudioCaptureProvider.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/TwinAudioCaptureProvider.java) / [ScoCaptureProvider.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/ScoCaptureProvider.java): H6 / H3 capture implementations.
- [AssistantSceneStore.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantSceneStore.java) / [AssistantSessionRecorder.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantSessionRecorder.java): session history and persistence (unrelated to device interaction).

Note: audio recognition in this scene is performed by the Bailian cloud and does not use the local transcription engine under `app/src/main/java/com/jueyuantech/glasses/stt/`; that package serves the standalone transcription/translation scene.
