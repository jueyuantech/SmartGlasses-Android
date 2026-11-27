**English** | [简体中文](../zh-CN/scenes/transcribe-translate.md)

# Real-Time Transcription / Real-Time Translation (Transcribe / Translate)

## Scene Goal

This scene performs recognition (transcription), or recognition + translation (translation), of the real-time speech captured on the glasses, on the app side, and sends the original text, the translated text, and display parameters to the glasses for display. Device-side concerns:

- Entering and exiting the remote view: `VNConstant.View.TRANSCRIBE`, `VNConstant.View.TRANSLATE`, `VNConstant.View.HOME`.
- Sending text: the original text (`transcribe`) and the translated text (`translate`).
- Sending display parameters: text mode, translation display mode, audio source indicator, mic direction, text direction, font size, and row/word spacing.
- H6 extras: startup progress hint, device engine state, touch pause/resume.

Page navigation, list and detail, exit confirmation, local session persistence, export, and other device-independent logic are covered in "Implementation Reference" at the end.

## Device Interaction Entry Points

Device interaction has three layers:

1. Page layer `TranscribeActivity` / `TranslateActivity`: calls `DeviceManager.requestSetView(...)` to switch the device view before entering the scene; on exit, switches back to `HOME` and then stops the scene.
2. Scene service `SttSceneService` (a foreground service): the aggregation point for device interaction. `EXTRA_FUNC` takes `Constants.STT_FUNC_TRANSCRIBE` / `Constants.STT_FUNC_TRANSLATE`, determining the target view and send channel.
3. Per-model branching: `SttSceneService.isH6BoundDevice()` (`DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6`) decides whether to use the H6 protocol client or H3's `VNCommon`.

The device side can also enter the scene proactively: when `DeviceManager.handleRemoteViewChanged(...)` receives `VNConstant.View.TRANSCRIBE` / `VNConstant.View.TRANSLATE`, it calls `SttSceneController.startTranscribe(...)` / `startTranslate(...)`.

Connection checks uniformly use `DeviceManager.getInstance().isDeviceConnected()`. The target view is determined by the function: translation → `VNConstant.View.TRANSLATE`, otherwise → `VNConstant.View.TRANSCRIBE`.

Overall sequence (app ↔ device):

```mermaid
sequenceDiagram
    participant Act as TranscribeActivity / TranslateActivity
    participant DM as DeviceManager
    participant Ctrl as SttSceneController
    participant Svc as SttSceneService
    participant Dev as Glasses

    Act->>DM: requestSetView(TRANSCRIBE | TRANSLATE)
    DM->>Dev: switch remote view
    DM-->>Act: onSuccess
    Act->>Ctrl: startTranscribe / startTranslate(func, mode)
    Ctrl->>Svc: ACTION_START + EXTRA_FUNC / EXTRA_MODE
    Svc->>Svc: applyDeviceSttConfig(func)
    Svc->>Dev: send display config (H6 protocol client / H3 VNCommon)
    Note over Svc,Dev: speech engine callback onAudioToTextResult
    Svc->>Dev: send text VNSttInfo
    Act->>DM: requestSetView(HOME)
    DM->>Dev: switch remote view
    Act->>Ctrl: stop()
    Ctrl->>Svc: ACTION_STOP
```

Re-sending the config after a settings change: `SttSceneController.reapplyDeviceConfig(...)` → `SttSceneService.ACTION_REAPPLY_DEVICE_CONFIG` → `applyDeviceSttConfig(func)`.

## H6 Integration

### Key Calls

H6's transcription/translation uses the `floatair-device` module's app protocol clients, provided uniformly by `H6ClientProvider`:

- Acquire: `H6ClientProvider.getInstance().getTranscribeClient(TranscribeExtClient.Listener)` / `getTranslateClient(TranslateExtClient.Listener)`, fetched on demand and cached inside `SttSceneService.getTranscribeExtClient()` / `getTranslateExtClient()` (reused when `isRegistered()` is true).
- Release: `SttSceneService.releaseH6Clients()` → `H6ClientProvider.releaseTranscribeClient(...)` / `releaseTranslateClient(...)` (called from `onDestroy`).
- Callback: `onPayload(FABizPayload)` of `TranscribeExtClient.Listener` / `TranslateExtClient.Listener`, which is a no-op in this scene.

Client identifiers:

| Client | `APP_NAME` | `FloatairApp` view |
| --- | --- | --- |
| [TranscribeExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranscribeExtClient.java) | `"transcribe"` | `VNConstant.View.TRANSCRIBE` |
| [TranslateExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranslateExtClient.java) | `"translate"` | `VNConstant.View.TRANSLATE` |

Config sending is performed by `SttSceneService.applyH6DeviceSttConfig(config)`, forwarded to `TranscribeExtClient` (transcription) or `TranslateExtClient` (translation):

| Method | CMD constant (value) | Request key | Description |
| --- | --- | --- | --- |
| `sendSetTextMode(int)` | `CMD_SET_TEXT_MODE` (`"setTextMode"`) | `textMode` | Text mode |
| `sendSetTransMode(int)` | `CMD_SET_TRANS_MODE` (`"setTransMode"`) | `transMode` | Translation display mode (`TranslateExtClient` only) |
| `sendSetAudioSourceIndicator(int)` | `CMD_SET_AUDIO_SOURCE_INDICATOR` (`"setAudioSourceIndicator"`) | `audioSourceIndicator` | Audio source indicator |
| `sendSetTextDirection(Object)` | `CMD_SET_TEXT_DIRECTION` (`"setTextDirection"`) | `textDirection` | Text direction |
| `sendSetFontConfig(int,int,int,cb)` | `CMD_SET_FONT_CONFIG` (`"setFontConfig"`) | `weight` / `rowSpace` / `wordSpace` | Font size and row/word spacing |
| `sendSetMicDirectional(int)` | `CMD_SET_MIC_DIRECTIONAL` (`"setMicDirectional"`) | `micDirectional` | Mic direction (the call is commented out in this scene) |
| `sendSetState(int)` | `CMD_SET_STATE` (`"setState"`) | `state` | Device engine state (gated by a feature flag) |
| `sendUpdateSttInfo(Object)` | `CMD_UPDATE_STT_INFO` (`"updateSttInfo"`) | — | Sends text, unreliable packet |

Send implementation: `sendSetXxx` goes through `sendTypedCommand(...)` → `appClient.sendBizRequest(null, cmd, data, cb)` (with a `RequestCallback`); `sendUpdateSttInfo(...)` → `appClient.sendBizPacketUnreliable(null, "updateSttInfo", sttInfo)` (unreliable packet, no acknowledgment; see [FAExtAppClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java)).

The device engine state `sendSetState(...)` is sent only by `SttSceneService.syncDeviceEngineState(...)`, and only when `SttSceneFeatures.ENABLE_PAUSE_RESUME_CONTROL == true` (currently `false`, so it is not actually sent); the values are `DEVICE_ENGINE_STATE_STOPPED=0` / `DEVICE_ENGINE_STATE_STARTED=1`.

Startup progress (H6 only): `SttSceneService.showStartupProgress()` → `DeviceManager.requestShowProgress(STARTUP_PROGRESS_OPA=80, STARTUP_PROGRESS_TEXT="启动中", ...)`; `hideStartupProgress(...)` → `DeviceManager.requestDismissProgress(...)` (both first check `isH6BoundDevice()` and `isDeviceConnected()`).

View switching: both the page and the scene use `DeviceManager.requestSetView(...)`; on H6 it is implemented by `H6DeviceManagerImpl.requestSetView(...)` → `h6DeviceApi.system().setView(...)`.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant Act as TranscribeActivity / TranslateActivity
    participant DM as DeviceManager
    participant Svc as SttSceneService
    participant HC as H6ClientProvider
    participant Cli as TranscribeExtClient / TranslateExtClient
    participant Dev as H6 glasses

    Act->>DM: requestSetView(TRANSCRIBE | TRANSLATE)
    DM->>Dev: setView
    DM-->>Act: onSuccess
    Act->>Svc: startTranscribe / startTranslate(func, mode)
    Svc->>Svc: applyDeviceSttConfig(func) (H6 branch)
    Svc->>HC: getTranscribeClient(listener) / getTranslateClient(listener)
    HC-->>Svc: registered client
    Svc->>Cli: sendSetTextMode / sendSetTransMode / sendSetAudioSourceIndicator / sendSetTextDirection / sendSetFontConfig
    Cli->>Dev: business request (setTextMode / setTransMode / …)
    Svc->>DM: requestShowProgress(80, "启动中")
    DM->>Dev: showProgress
    Note over Svc,Dev: engine callback onAudioToTextResult
    Svc->>Cli: sendUpdateSttInfo(VNSttInfo)
    Cli->>Dev: sendBizPacketUnreliable(updateSttInfo)
    Act->>DM: requestSetView(HOME)
    DM->>Dev: setView(HOME)
    Act->>Svc: stop()
    Svc->>HC: releaseTranscribeClient / releaseTranslateClient
```

## H3 Integration

### Key Calls

H3 sends via `VNCommon` static methods (device listeners are registered in `H3DeviceManagerImpl.activate()`). `SttSceneService` calls `VNCommon` directly, without going through the wrapper methods of `H3DeviceManagerImpl`.

Config sending is performed by `SttSceneService.applyH3DeviceSttConfig(config)`:

| Call | Parameter | Description |
| --- | --- | --- |
| `VNCommon.setTextMode(view, textMode, null)` | `VNConstant.SttConfig.TextMode.*` | Text mode |
| `VNCommon.setTransMode(view, transShowMode, null)` | Translation display mode | Translation only |
| `VNCommon.setAudioSourceIndicator(view, audioSourceIndicator, null)` | `VNConstant.SttConfig.AudioSource.*` | Audio source indicator |
| `VNCommon.setMicDirectional(view, micDirectional, null)` | `VNConstant.SttConfig.MicDirectional.*` | Mic direction |
| `VNCommon.setTextDirection(view, textDirection, null)` | `TextDirection` bean | Text direction |
| `VNCommon.setFontConfig(view, fontConfig, null)` | `FontConfig{weight, rowSpace, wordSpace}` | Font size and row/word spacing |

Text sending is performed by `SttSceneService.pushH3ResultToDevice(payload)`:

- `VNCommon.updateSttInfo(payload.venusView, payload.sttInfo, null)`.

Hint text likewise goes through `VNCommon.updateSttInfo(...)`: startup failure `pushStartupFailureToDevice()` (`MsgType.SYS` + `transcribe="失败"`), listening hint `pushListeningHintToDevice()` (`MsgType.HINT`).

H3 does not send the device engine state or show startup progress (`showStartupProgress()` / `syncDeviceEngineState(...)` both return early on non-H6 or when the feature is off). View switching also goes through `DeviceManager.requestSetView(...)`; on H3 it is implemented by `H3DeviceManagerImpl.requestSetView(...)` → `VNCommon.setView(viewId, callback)`.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant Act as TranscribeActivity / TranslateActivity
    participant DM as DeviceManager
    participant Svc as SttSceneService
    participant VN as VNCommon
    participant Dev as H3 glasses

    Act->>DM: requestSetView(TRANSCRIBE | TRANSLATE)
    DM->>VN: setView
    VN->>Dev: setView
    VN-->>DM: onSuccess
    DM-->>Act: onSuccess
    Act->>Svc: startTranscribe / startTranslate(func, mode)
    Svc->>Svc: applyDeviceSttConfig(func) (H3 branch)
    Svc->>VN: setTextMode / setTransMode / setAudioSourceIndicator / setMicDirectional / setTextDirection / setFontConfig
    VN->>Dev: send item by item
    Note over Svc,Dev: engine callback onAudioToTextResult
    Svc->>VN: updateSttInfo(view, VNSttInfo, null)
    VN->>Dev: updateSttInfo
    Act->>DM: requestSetView(HOME)
    DM->>VN: setView(HOME)
    Act->>Svc: stop()
```

## H6 vs. H3 Differences

| Dimension | H3 | H6 |
| --- | --- | --- |
| Send channel | `VNCommon` static methods, called directly by `SttSceneService` | `H6ClientProvider` provides `TranscribeExtClient` / `TranslateExtClient`; acquire first, then send |
| View switch implementation | `H3DeviceManagerImpl.requestSetView` → `VNCommon.setView` | `H6DeviceManagerImpl.requestSetView` → `h6DeviceApi.system().setView` |
| Text send | `VNCommon.updateSttInfo(view, sttInfo, null)` | `sendUpdateSttInfo(sttInfo)` → `sendBizPacketUnreliable` (unreliable packet) |
| Explicit config send | `VNCommon.setXxx` item by item | `client.sendSetXxx` item by item; requires the `transport` to be installed and the client to be registered, otherwise it returns `null` and is skipped |
| Translation display mode | `VNCommon.setTransMode` | `TranslateExtClient.sendSetTransMode` |
| Mic direction | `VNCommon.setMicDirectional` works | `sendSetMicDirectional` is commented out and not sent |
| Device engine state | Not sent | `sendSetState`, and requires `ENABLE_PAUSE_RESUME_CONTROL == true` (currently `false`, not sent) |
| Startup progress hint | Not shown | `requestShowProgress` / `requestDismissProgress` |
| Touch pause/resume | None | `DeviceManager.addDeviceTouchListener` (also gated by `ENABLE_PAUSE_RESUME_CONTROL`) |

Common points:

- Text content and fields are identical: `VNSttInfo` is sent, `msgId` for the first block is `"stt_" + channelId + "_" + timestamp`, `area = VNConstant.SttInfo.Area.RIGHT`, `msgType = VNConstant.SttInfo.MsgType.STT`, `actionType` is `NEW` for the first block and `UPDATE` afterwards, `isFinal` is `1/0`, `transcribe` / `translate` hold the original and translated text respectively, and `createdAt = Utils.getTimezoneOffsetTimestampSeconds()`.
- Both decide whether to send via `maybePushResultToDevice(result)`: it is sent when the device is connected and the result channel equals `resolveForwardResultChannelId()`; after the first block finishes, `activeDeviceMsgId` is cleared.
- Neither sends `setLanguageHint` / `sendSetLanguageHint` (although `LanguageHint` is constructed in the config, neither path sends it).

## Minimum Implementation Requirements

- The device is connected: `DeviceManager.getInstance().isDeviceConnected()` is true.
- The bound model is known: `getBoundDeviceModel()` returns `Constants.DEVICE_MODEL_H3` or `Constants.DEVICE_MODEL_H6`.
- H6: `H6DeviceManagerImpl.onLinkConnected()` has run `H6ClientProvider.getInstance().installTransport(h6DeviceApi.ext())`, and `buildH6AppSpecs()` has registered the `transcribe` / `translate` apps; `getTranscribeClient(...)` / `getTranslateClient(...)` return non-null.
- Entry order: call `SttSceneController.startTranscribe(...)` / `startTranslate(...)` inside the success callback of `DeviceManager.requestSetView(TRANSCRIBE | TRANSLATE)`; on exit, call `requestSetView(HOME)` first, then `SttSceneController.stop(...)`.
- Permission: `Manifest.permission.RECORD_AUDIO` must be granted on first entry.
- Text mode: `Constants.MMKV_TEXT_MODE_KEY` (`TEXT_MODE_CURRENT_ONLY=0` / `TEXT_MODE_CURRENT_AND_HISTORICAL=1`) maps to `VNConstant.SttConfig.TextMode.*`.
- Translation display mode: `Constants.MMKV_TRANS_SHOW_MODE_KEY` (`TRANS_SHOW_MODE_TRANSLATION_ONLY=0` / `ORIGINAL_AND_TRANSLATION=1` / `ORIGINAL_ONLY=2`), sent only for translation.
- Font size: `Constants.MMKV_STT_GLASSES_FONT_LEVEL_KEY` (0..4) yields a pixel value via `Constants.clampSttGlassesFontLevel(...)` and `Constants.sttGlassesFontSizePxForLevel(...)`; `rowSpacePx = Constants.STT_GLASSES_ROW_SPACE_PX` (8), `wordSpacePx = Constants.STT_GLASSES_WORD_SPACE_PX` (0).
- Audio source indicator: when the capture source is `Constants.SPEECH_CAPTURE_SOURCE_PHONE` it is `VNConstant.SttConfig.AudioSource.PHONE`, otherwise `GLASSES`; H6 forces `SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`.

## Implementation Reference

App-internal implementation beyond device interaction (page state machine, timing, list / detail, exit confirmation, local persistence):

| Category | File |
| --- | --- |
| Page | [TranscribeActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/transcribe/TranscribeActivity.java), [TranslateActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/translate/TranslateActivity.java) |
| Session list/detail | `TranscribeSessionListActivity` / `TranscribeSessionDetailActivity` / `TranslateSessionListActivity` / `TranslateSessionDetailActivity` (same directory) |
| Scene orchestration | [SttSceneController.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneController.java), [SttSceneService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneService.java), [SttSceneSpecFactory.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneSpecFactory.java) |
| State dispatch | [SttSceneStore.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneStore.java), [SttSceneSnapshot.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneSnapshot.java), [SttSceneUpdate.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneUpdate.java), [SttSceneMessage.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneMessage.java) |
| Values/features | [SttSceneValues.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneValues.java), [SttSceneFeatures.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneFeatures.java) |
| Settings panel | [SttSettingsFragment.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSettingsFragment.java) |
| Speech engine | [Speech.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/Speech.java) (`scene/speech/**`: capture, recognition, session) |
| Config resolution | [SpeechConfigFacade.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/config/SpeechConfigFacade.java), [SpeechSelectionStore.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/config/store/SpeechSelectionStore.java) |
| Constants | [Constants.java](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) |
| H6 protocol clients | [TranscribeExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranscribeExtClient.java), [TranslateExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/translate/TranslateExtClient.java), [FAExtAppClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java) |
| Device management | [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java), [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java), [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java), [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) |

Related docs: [Architecture](../architecture.md), [floatair-device device protocol](../floatair-device.md), [Device management](../device-management.md).
