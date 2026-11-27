**English** | [简体中文](../zh-CN/scenes/minutes.md)

# Minutes

The minutes scene chains "record → transcribe → export" into a single link. The device-side interaction is light: the phone handles recording storage, real-time transcription and export, while the glasses (H6) only handle two things—**switching the remote "recorder" view** and **displaying the recording state and recorded duration**. All other logic unrelated to device interaction (page navigation, local playback, share/export, list management, etc.) is covered in "Implementation reference" at the end.

> This scene is **available only on H6**; H3 has no device interaction path, see [H3 integration](#h3-integration).

## Scene goals

- **Recording**: save the meeting audio captured on the device/phone side as a PCM file.
- **Transcription**: convert to text in real time via the shared speech engine `scene/speech`.
- **State and timing dispatch**: during recording, send `setState` (recording/idle) and `setTick` (recorded seconds) to the glasses to drive the glasses-side recorder page display.

Final effect visible on the device side: the glasses switch to the recorder view, enter the recording state, and refresh the recorded duration every second.

## Device interaction entry points

All device interaction is concentrated in [MinutesService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java) and [MinutesActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesActivity.java).

| Direction | Interface | Description |
| --- | --- | --- |
| App → device | `DeviceManager.getInstance().requestSetView(MinutesConstants.REMOTE_VIEW_ID, cb)` | Switch the glasses to the recorder view (`REMOTE_VIEW_ID = 1002`) |
| App → device | `DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, cb)` | Switch back to the home page on exit |
| App → device | `MinutesExtClient.sendSetState(int state, RequestCallback<Object> cb)` | Send the recording state |
| App → device | `MinutesExtClient.sendSetTick(int tick, RequestCallback<Object> cb)` | Send the recorded seconds |
| Device → App | `MinutesExtClient.Listener#onPayload(FABizPayload payload)` | Remote business payload callback (currently an empty implementation) |

- View switching goes through `requestSetView(viewId, callback)` of [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java); it dispatches to the corresponding `IDeviceManagerImpl` by model.
- State and timing dispatch go through [MinutesExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/minutes/MinutesExtClient.java): the registered `FloatairApp` is `(APP_ID = 1002, APP_NAME = "recorder")`, the command constants are `CMD_SET_STATE = "setState"`, `CMD_SET_TICK = "setTick"`, and the business channel `biz` is `null`.
- `MinutesExtClient` is obtained via `H6ClientProvider.getInstance().getMinutesClient(listener)` and released via `H6ClientProvider.getInstance().releaseMinutesClient(client)`.
- The meeting audio is captured by the shared speech engine (capture spec `TwinCaptureSpec(VNTwin.AUDIO_MODE_CONFERENCE, ...)`); this scene does not call the device capture interface directly, but only subscribes to the shared speech engine's audio frames and transcription results.

## H6 integration

### Key calls

Call chain (all within [MinutesService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java)):

1. Enter: `MinutesActivity.startSceneEntry()` → `DeviceManager.requestSetView(MinutesConstants.REMOTE_VIEW_ID, cb)` → on success `startService(MinutesService.createStartIntent(this))`.
2. `MinutesService.startRecording()`: `recorder.start()` begins recording and writing to a file → `MinutesStore.onStarting(id)` → `enterRemoteRecorder(true)`.
3. `enterRemoteRecorder(openSpeechAfterSetView)`:
   - `getMinutesExtClient()` is `H6ClientProvider.getInstance().getMinutesClient(minutesClientListener)`;
   - if `RemoteViewCoordinator.getActiveRemoteViewId() == REMOTE_VIEW_ID`: set `remoteRecorderViewEntered = true` → `sendRemoteRecordingState()` → open the speech session immediately;
   - otherwise `DeviceManager.requestSetView(REMOTE_VIEW_ID, cb)` → on success set `remoteRecorderViewEntered = true` → `sendRemoteRecordingState()` → open the speech session after a delay of `OPEN_SPEECH_AFTER_SET_VIEW_DELAY_MS = 800L`.
4. `sendRemoteRecordingState()`: `client.sendSetState(REMOTE_STATE_RECORDING, cb)` → on `onSuccess` call `restartRemoteTick()`.
5. `restartRemoteTick()`: `nextRemoteTickSeconds = REMOTE_TICK_START_SECONDS`, then execute `remoteTickRunnable` after a `1000ms` delay. `remoteTickRunnable` each time: `MinutesStore.onTick(id, tick)` → `client.sendSetTick(tick, cb)` → then recurse after another `1000ms` delay.
6. Exit `exitRemoteRecorder(completion)`: `stopRemoteTick()` → `client.sendSetState(REMOTE_STATE_IDLE, cb)` → both `onSuccess`/`onError` call back `complete()` → `requestRemoteHome()` → `DeviceManager.requestSetView(VNConstant.View.HOME, cb)`.
7. Failure to enter the view (`requestSetView`'s `onError`) → `rollbackRecordingAfterSetViewFailed()`: close the speech session, roll back the record, `onError(tips_remote_view_switch_failed)`.
8. `onDestroy()`: `stopRemoteTick()` + `releaseMinutesExtClient()` (`H6ClientProvider.releaseMinutesClient`).

Data dispatched to the glasses: `setState` is `{"state": 1}` (recording) / `{"state": 0}` (idle); `setTick` is `{"tick": N}` (N increments starting from `REMOTE_TICK_START_SECONDS = 1`, dispatched once per second).

Device callbacks: `MinutesExtClient.Listener` is registered with `minutesClientListener`, but its `onPayload(FABizPayload)` is an empty implementation, and this scene **consumes no remote business payload**.

### Interaction sequence

```mermaid
sequenceDiagram
    participant A as MinutesActivity
    participant S as MinutesService
    participant D as DeviceManager
    participant C as MinutesExtClient
    participant G as H6 glasses

    A->>D: requestSetView(1002)
    D->>G: setView(1002)
    G-->>D: onSuccess
    D-->>A: onSuccess
    A->>S: startService(ACTION_START)
    S->>S: recorder.start() / onStarting(id)
    alt Current remote view is already 1002
        S->>C: sendSetState(1)
        C->>G: setState{state:1}
        G-->>C: onSuccess
        C-->>S: onSuccess
    else Current remote view is not 1002
        S->>D: requestSetView(1002)
        D->>G: setView(1002)
        G-->>D: onSuccess
        D-->>S: onSuccess
        S->>C: sendSetState(1)
        C->>G: setState{state:1}
        G-->>C: onSuccess
        C-->>S: onSuccess
        Note over S: Open the speech session after an 800ms delay
    end
    S->>S: restartRemoteTick()(delay 1000ms)
    loop Every 1000ms
        S->>C: sendSetTick(tick)
        C->>G: setTick{tick}
        G-->>C: onSuccess
    end
    Note over S,G: User stops recording
    S->>C: sendSetState(0)
    C->>G: setState{state:0}
    G-->>C: onSuccess
    C-->>S: onSuccess
    S->>D: requestSetView(HOME)
    D->>G: setView(HOME)
    G-->>D: onSuccess
    D-->>S: onSuccess
```

## H3 integration

### Key calls

**None.** The minutes scene intercepts H3 by model check at multiple entry points and produces no device calls at all:

- `MinutesSpeechSpecFactory.isSupported()` returns `true` only when `DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6`, otherwise `false` (see [MinutesSpeechSpecFactory.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesSpeechSpecFactory.java)).
- `startRecording()` in [MinutesActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesActivity.java): when `isSupported()` is `false`, it directly `ToastUtil.toast(minutes_only_h6)` and returns, without issuing `requestSetView`.
- `startRecording()` in [MinutesService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java): when `isSupported()` is `false`, it calls `MinutesStore.onError(minutes_only_h6)` and `stopSelf()`.
- `MinutesService.shouldControlRemoteRecorder()` requires `isDeviceConnected() && isSupported()`, which is always `false` on H3, so the `requestSetView` and `MinutesExtClient` calls in `enterRemoteRecorder()` / `exitRemoteRecorder()` are never executed.
- `MinutesExtClient` depends on the `FAAppTransport` assembled by the H6 runtime: provided by [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)'s `onLinkConnected()` → `H6ClientProvider.installTransport(...)`; [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) does not install that transport, so `getMinutesClient(...)` cannot obtain a client on H3.

### Interaction sequence

None. On H3, no minutes device interaction is entered; recording is intercepted by the model check before the speech session is opened or the state is dispatched.

## H6 vs. H3 differences

| Dimension | H6 | H3 |
| --- | --- | --- |
| Scene support | Supported (`isSupported()` is `true`) | Unsupported (shows `minutes_only_h6` and ends) |
| Remote view | `requestSetView(1002)` / `requestSetView(HOME)` | None |
| Business protocol client | `MinutesExtClient` (app `1002` / `"recorder"`) | None (H3 has no `FAAppTransport` assembled, and `getMinutesClient` returns `null`) |
| Recording state dispatch | `sendSetState` (`{"state":0/1}`) | None |
| Recording timing dispatch | `sendSetTick` (`{"tick":N}`, every second) | None |
| Audio capture | Shared speech engine `TwinCaptureSpec(VNTwin.AUDIO_MODE_CONFERENCE, ...)` | None (the scene does not start) |

## Minimum implementation requirements

To get this scene's device interaction working, the minimum requirements are:

1. The device is bound and in the connected state: `DeviceManager.getInstance().isDeviceConnected()` is `true`.
2. The model is H6: `DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` (`MinutesSpeechSpecFactory.isSupported()`).
3. An `FAAppTransport` was assembled when the H6 connection was established (`H6ClientProvider.installTransport(...)`), on which `getMinutesClient(...)` obtains the `MinutesExtClient`.
4. Dispatch the state only after entering the remote recorder view successfully: after `requestSetView(1002)` succeeds, `sendSetState(1)`; on exit, finish in the order `sendSetState(0)` → `requestSetView(HOME)`.
5. Timing starts from `REMOTE_TICK_START_SECONDS = 1` and is dispatched with a `1000ms` period.

> Transcription depends on the network (AZURE engine) and the recording permission (`Manifest.permission.RECORD_AUDIO`); both are validated by `MinutesActivity` before entering, but are not part of device interaction, see "Implementation reference" for details.

## Implementation reference

> The following is App-internal implementation unrelated to device interaction, provided for reference.

| Class | Role |
| --- | --- |
| [MinutesService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java) | Device interaction core: `requestSetView` / `sendSetState` / `sendSetTick` are all here |
| [MinutesActivity.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesActivity.java) | Recording toggle, model check, and the pre-entry `requestSetView(1002)` |
| [MinutesConstants.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesConstants.java) | `REMOTE_VIEW_ID = 1002`, `REMOTE_STATE_IDLE = 0`, `REMOTE_STATE_RECORDING = 1`, `REMOTE_TICK_START_SECONDS = 1` |
| [MinutesSpeechSpecFactory.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesSpeechSpecFactory.java) | `isSupported()` model gate; `build()` assembles the capture spec and transcription node |
| [MinutesStore.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesStore.java) | State bus: `onStarting/onRecording/onTick/onIdle/onError`, unrelated to device interaction |
| [MinutesRecorder.java](../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesRecorder.java) | Audio storage and transcription persistence |
| [MinutesExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/minutes/MinutesExtClient.java) | H6 recorder protocol client (`setState` / `setTick`) |
| [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) | `getMinutesClient` / `releaseMinutesClient` |
| [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | `requestSetView(viewId, cb)` dispatches by model |
| [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) | Assembles `FAAppTransport`; registers `FloatairApp(1002, "recorder")` on connection |
| [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) | H3 implementation, does not involve the recorder protocol |
| [RemoteViewCoordinator.java](../../app/src/main/java/com/jueyuantech/glasses/scene/RemoteViewCoordinator.java) | Remote view occupancy detection and switching (blocking-view check) |

Other details unrelated to device interaction (audio directory `MinutesSessions`, PCM→WAV conversion, TXT export and sharing, list batch delete/rename, etc.) are not covered here.
