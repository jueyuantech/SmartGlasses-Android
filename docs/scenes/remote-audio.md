**English** | [简体中文](../zh-CN/scenes/remote-audio.md)

# Capturing Audio from the Device

There are two paths for capturing audio from the device, depending on the model:

- **H6**: capture PCM from the glasses through the SDK-provided interface, i.e. `VNTwin` dual-channel audio (register listener → `startAudio` → per-frame callback → `stopAudio`).
- **H3**: treat the device as a **standard Bluetooth headset**; audio is captured over the system Bluetooth headset channel (SCO / HFP) and does not use `VNTwin`.

In production scenes the audio-capture wrapper branches between `VNTwin` and Bluetooth SCO by model; see the STT-related scenes ([Transcription / Translation](transcribe-translate.md), [AI Voice Assistant](assistant.md)) for how to integrate. The project also provides [RemoteAudioTestActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioTestActivity.java) as the H6 test page, which lets you exercise the `VNTwin` dual-channel audio interface directly.

Interaction with the device boils down to two things: **sending an audio request to the device** (mode / capture source) and **receiving the PCM frames the device returns**. Saving and playing back PCM are unrelated to device interaction; see "Implementation Reference" at the end.

> Integration host page: [RemoteAudioTestActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioTestActivity.java) (`scene/audio`, H6 test page), entered from the device-config page `DeviceConfigActivity.toRemoteAudioTestAct()`.
> Device-capability facade: [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java).

## Scene Goals

- Capture audio from a connected H6 glasses, with one or two PCM streams delivered to the app frame by frame.
- Let the user choose an audio-processing mode (noise reduction / directional / omnidirectional / conference / bypass) and a capture source, then **start / stop** capturing audio from the device accordingly.
- Save the captured PCM on the phone as a raw PCM file and play it back locally on the phone (unrelated to the device; listed under Implementation Reference only).

## Device Interaction Entry Points

Device preconditions required to capture audio (`RemoteAudioTestActivity.startRecording()`):

| Check | Call |
| --- | --- |
| Device bound | `DeviceManager.getInstance().isBound()` |
| Link connected | `DeviceManager.getInstance().isDeviceConnected()` |
| Obtain device object | `DeviceManager.getInstance().getBoundDevice()` → `BluetoothDevice` |
| Determine model | `DeviceManager.getInstance().getBoundDeviceModel()` (`Constants.DEVICE_MODEL_H6` / `DEVICE_MODEL_H3`) |

- If any precondition is not met, abort and show a prompt.
- Audio capture on H6 is done via the SDK-provided `VNTwin` dual-channel audio interface; H3 does not use that interface and instead captures as a standard Bluetooth headset over system Bluetooth SCO (HFP). See "H3 Integration" below.
- Page entry: `DeviceConfigActivity.toRemoteAudioTestAct()` → `RemoteAudioTestActivity`.

## H6 Integration

H6 captures audio from the glasses via the SDK-provided `VNTwin` (dual-channel audio): register listener → send `startAudio` → per-frame PCM callback → `stopAudio`. In production scenes this path is wrapped by `TwinAudioCaptureProvider` / `TwinCaptureSpec` (see the STT-related scenes); `RemoteAudioTestActivity` is the H6 test page that exercises this interface directly.

### Key Calls

| Purpose | Call |
| --- | --- |
| Register / unregister PCM listener | `VNTwin.setAudioListener(VNTwinAudioListener)` (pass `null` to unregister) |
| Start audio capture | `VNTwin.startAudio(device, audioMode, uploadSource1, uploadSource2, forwardChannel)` |
| Stop audio capture | `VNTwin.stopAudio()` (check `VNTwin.isAudioRunning()` first) |
| Query link state | `VNTwin.isAudioRunning()` |

`VNTwinAudioListener` callbacks:

| Callback | Description |
| --- | --- |
| `onConnected()` | Dual-channel audio link connected |
| `onPcmFrame(int channel, byte[] pcm)` | Received a PCM frame for a channel; `channel` is `0` / `1` |
| `onDisconnected()` | Link disconnected (the app stops automatically while recording) |
| `onError(int code, String message)` | Link error |

The sent parameters are resolved into a `ResolvedAudioRequest` by `RemoteAudioTestActivity.resolveAudioRequest()`:

- `audioMode`: `VNTwin.AUDIO_MODE_NOISE_REDUCTION` / `AUDIO_MODE_DIRECTIONAL` / `AUDIO_MODE_OMNIDIRECTIONAL` / `AUDIO_MODE_CONFERENCE` / `AUDIO_MODE_BYPASS`;
- `uploadSource1` / `uploadSource2`: mapped from the capture source via `mapRecordSourceToUploadSource()` to `VNTwin.AUDIO_UPLOAD_SOURCE_NONE` / `CUSTOM_A` / `CUSTOM_B` / `HFP` / `A2DP`;
- `forwardChannel`: resolved by `RemoteAudioRules.resolveForwardChannel(audioMode, callForwardSource)` (value 0 / 1).
- SDK constant values: `AUDIO_MODE_NOISE_REDUCTION=0`, `AUDIO_MODE_DIRECTIONAL=1`, `AUDIO_MODE_OMNIDIRECTIONAL=2`, `AUDIO_MODE_CONFERENCE=3`, `AUDIO_MODE_BYPASS=4`; `AUDIO_UPLOAD_SOURCE_NONE=0`, `AUDIO_UPLOAD_SOURCE_CUSTOM_A=1`, `AUDIO_UPLOAD_SOURCE_CUSTOM_B=2`, `AUDIO_UPLOAD_SOURCE_HFP=3`, `AUDIO_UPLOAD_SOURCE_A2DP=4`.

Model-selection rule: when the model is `DEVICE_MODEL_H6`, choose `VNTwin` dual-channel audio (`SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`, implementation class `TwinAudioCaptureProvider`, which internally calls `VNTwin.setAudioListener` / `VNTwin.startAudio` / `VNTwin.stopAudio`); non-H6 models use system Bluetooth SCO.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant U as User
    participant A as RemoteAudioTestActivity
    participant D as DeviceManager
    participant T as VNTwin(VenusSDK)
    participant G as Glasses(H6)

    Note over A,G: Register PCM listener
    A->>T: setAudioListener(VNTwinAudioListener)

    Note over A,G: Start audio capture
    U->>A: Tap "Start"
    A->>D: isBound() / isDeviceConnected() / getBoundDevice()
    D-->>A: BluetoothDevice
    A->>A: resolveAudioRequest() yields audioMode / uploadSource1 / uploadSource2 / forwardChannel
    A->>T: startAudio(device, audioMode, uploadSource1, uploadSource2, forwardChannel)
    T->>G: establish dual-channel audio link
    G-->>T: link ready
    T-->>A: onConnected()
    loop each PCM frame
        G-->>T: PCM frame
        T-->>A: onPcmFrame(channel, pcm)
    end

    Note over A,G: Stop audio capture
    U->>A: Tap "Stop"
    A->>T: isAudioRunning() → stopAudio()
    A->>T: setAudioListener(null)
```

## H3 Integration

H3 does not go through the SDK's `VNTwin` interface; instead it treats the device as a **standard Bluetooth headset**: the app uses the system Bluetooth headset channel (SCO / HFP), and after opening SCO it captures PCM from the device-side microphone with `AudioRecord`. This path is implemented in the shared voice link, and the corresponding capture implementations are:

- [Transcription / Translation](transcribe-translate.md): `SttSceneSpecFactory.getResolvedCaptureSource()` resolves the capture source by model and returns `SPEECH_CAPTURE_SOURCE_SCO` for non-H6.
- [AI Voice Assistant](assistant.md): `AssistantAudioCaptureBridge.createCaptureProvider(model)` creates the capture implementation by model and uses `ScoCaptureProvider` for non-H6.

### Key Calls

| Purpose | Call |
| --- | --- |
| Model fallback | `SttSceneSpecFactory.getResolvedCaptureSource()`: when non-H6 selects `SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`, force-return `SPEECH_CAPTURE_SOURCE_SCO` |
| Choose capture implementation | `AssistantAudioCaptureBridge.createCaptureProvider(model)`: non-H6 → `new ScoCaptureProvider(context)` |
| Open SCO | `AudioManager.startBluetoothSco()` + `AudioManager.setBluetoothScoOn(true)` (`ScoCaptureProvider.onBeforeStart()`) |
| Capture audio | `AudioRecord(MediaRecorder.AudioSource.MIC, 16000, CHANNEL_IN_MONO, ENCODING_PCM_16BIT)`, looping `read()` in `BaseAudioRecordCaptureProvider` |
| Audio-frame callback | `CaptureCallback.onAudioFrame(channelId, frame)` |
| Close SCO | `AudioManager.stopBluetoothSco()` + `AudioManager.setBluetoothScoOn(false)` (`ScoCaptureProvider.onAfterStop()`) |

### Interaction Sequence

```mermaid
sequenceDiagram
    participant A as AssistantAudioCaptureBridge
    participant P as ScoCaptureProvider
    participant M as AudioManager
    participant R as AudioRecord
    participant G as Glasses(H3)

    Note over A,G: Model check
    A->>A: getBoundDeviceModel() != DEVICE_MODEL_H6 → ScoCaptureProvider

    Note over A,G: Start audio capture
    A->>P: start(callback)
    P->>M: startBluetoothSco()
    P->>M: setBluetoothScoOn(true)
    M->>G: establish Bluetooth SCO(HFP) audio path
    P->>R: new AudioRecord(MIC, 16000, MONO, 16BIT)
    P->>R: startRecording()
    loop capture thread
        R-->>P: read(buffer) yields PCM
        P-->>A: onAudioFrame(channelId, frame)
    end

    Note over A,G: Stop audio capture
    A->>P: stop()
    P->>R: stop() / release()
    P->>M: stopBluetoothSco()
    P->>M: setBluetoothScoOn(false)
```

## H6 vs. H3 Differences

| Aspect | H6 | H3 (non-H6) |
| --- | --- | --- |
| Model check | `getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` | All other models |
| Link type | VenusSDK `VNTwin` dual-channel audio | System Bluetooth SCO (HFP) |
| Start audio capture | `VNTwin.startAudio(device, audioMode, uploadSource1, uploadSource2, forwardChannel)` | `AudioManager.startBluetoothSco()` + `setBluetoothScoOn(true)`, then capture via `AudioRecord.startRecording()` |
| PCM callback | `VNTwinAudioListener.onPcmFrame(channel, pcm)`, `channel` is 0 / 1 for the two paths | `CaptureCallback.onAudioFrame(channelId, frame)`, single path |
| Stop | `VNTwin.stopAudio()` | `AudioRecord.stop()` / `release()` + `AudioManager.stopBluetoothSco()` |
| Capture implementation class | `TwinAudioCaptureProvider` / `TwinCaptureSpec` | `ScoCaptureProvider` (extends `BaseAudioRecordCaptureProvider`) |
| Capture backend selection | `SttSceneSpecFactory` returns `SPEECH_CAPTURE_SOURCE_TWIN_AUDIO`; `AssistantAudioCaptureBridge` builds `TwinAudioCaptureProvider` | Non-H6 selecting TWIN falls back to `SPEECH_CAPTURE_SOURCE_SCO`, building `ScoCaptureProvider` |
| Audio format | 16000 Hz / 16-bit / mono | 16000 Hz / 16-bit / mono |

## Minimum Requirements

- The device is bound (`isBound()`) and the link is connected (`isDeviceConnected()`); before starting, obtain the `BluetoothDevice` returned by `getBoundDevice()`.
- Permissions: `RECORD_AUDIO` (runtime grant), `MODIFY_AUDIO_SETTINGS`, and Bluetooth-connection permissions (`BLUETOOTH_CONNECT` etc.); see [AndroidManifest.xml](../../app/src/main/AndroidManifest.xml).
  - On H3, `BaseAudioRecordCaptureProvider.start()` explicitly checks `RECORD_AUDIO` and calls back an error directly if it is not granted.
- H6: pass the connected `BluetoothDevice` to `VNTwin.startAudio(...)`; call `setAudioListener` to register before use, and on completion call `stopAudio()` and `setAudioListener(null)` to unregister.
- H3: system Bluetooth SCO (HFP) is available; the flow is open SCO → capture with `AudioRecord` → close SCO.
- The audio format is uniformly 16000 Hz / 16-bit / mono.
- When the page / session is destroyed, stop audio capture and unregister the listener (`RemoteAudioTestActivity.onDestroy()`: `stopRecordingInternal(...)` + `VNTwin.setAudioListener(null)`).

## Implementation Reference

| File | Description |
| --- | --- |
| [RemoteAudioTestActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioTestActivity.java) | H6 test page: device precondition checks, `VNTwin` send / callbacks, PCM saving, local playback |
| [RemoteAudioRules.java](../../app/src/main/java/com/jueyuantech/glasses/scene/audio/RemoteAudioRules.java) | Pure logic such as capture-source constants, mode allowlist, and `forwardChannel` resolution |
| [DeviceConfigActivity.java](../../app/src/main/java/com/jueyuantech/glasses/DeviceConfigActivity.java) | Test-page entry (`toRemoteAudioTestAct()`) |
| [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | Device-capability facade (bound / connection state, device object, model) |
| [SttSceneSpecFactory.java](../../app/src/main/java/com/jueyuantech/glasses/scene/sttcore/SttSceneSpecFactory.java) | Model check and fallback (H6 → TWIN, non-H6 → SCO) |
| [AssistantAudioCaptureBridge.java](../../app/src/main/java/com/jueyuantech/glasses/scene/assistant/AssistantAudioCaptureBridge.java) | Creates the capture implementation by model (H6 → `TwinAudioCaptureProvider`, otherwise `ScoCaptureProvider`) |
| [TwinAudioCaptureProvider.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/TwinAudioCaptureProvider.java) | H6's `VNTwin` capture wrapper |
| [TwinCaptureSpec.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/TwinCaptureSpec.java) | H6 dual-channel capture parameters (mode / upload source / forward source) |
| [ScoCaptureProvider.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/ScoCaptureProvider.java) | H3's SCO capture implementation |
| [BaseAudioRecordCaptureProvider.java](../../app/src/main/java/com/jueyuantech/glasses/scene/speech/capture/BaseAudioRecordCaptureProvider.java) | `AudioRecord` capture base class (16000 / mono / 16-bit) |
| [Constants.java](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | `DEVICE_MODEL_H3` / `DEVICE_MODEL_H6`, `SPEECH_CAPTURE_SOURCE_*` |
