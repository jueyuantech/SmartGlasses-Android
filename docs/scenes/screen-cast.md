**English** | [简体中文](../zh-CN/scenes/screen-cast.md)

# Capturing the Device Screen

This scene covers: **the app captures a real-time screen stream from the glasses via the SDK (screen cast / screen mirroring) and renders it on the phone side in a system floating window**.

Interaction with the device involves only two things: **registering a screen listener** and **starting / stopping screen mirroring**. Floating-window layout, dragging, scaling, theme switching, frame rendering and so on are unrelated to device interaction; see "Implementation Reference" at the end.

> Host service: [HomeService.java](../../app/src/main/java/com/jueyuantech/glasses/HomeService.java) (foreground service, `foregroundServiceType="connectedDevice"`).
> Toggle entry: [HomeActivity.java](../../app/src/main/java/com/jueyuantech/glasses/HomeActivity.java) (home-screen screen-cast toggle).
> Device-capability facade: [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java).

## Scene Goals

- Capture a live screen stream from the connected glasses, deliver it to the app frame by frame, and render it in a system floating window.
- Enable / disable screen cast from the home screen; the toggle state is written back to the home-screen switch via a broadcast.
- The screen-cast floating window overlays the screen as a system floating window and supports dragging, scaling and light/dark theme switching.

## Device Interaction Entry Points

Preconditions required to enable screen cast (`HomeService.setVnTwinFloatingEnabled(true)`):

| Check | Call |
| --- | --- |
| Overlay permission | `HomeService.canDrawOverlays()` → `Settings.canDrawOverlays(this)` |
| Device bound | `DeviceManager.getInstance().isBound()` |
| Determine model | `DeviceManager.getInstance().getBoundDeviceModel()` must be `Constants.DEVICE_MODEL_H6` |
| Link connected | `DeviceManager.getInstance().isDeviceConnected()` |
| Obtain device object | `DeviceManager.getInstance().getBoundDevice()` → `BluetoothDevice` |

- If any precondition is not met, hide the floating window, broadcast the disabled state and return.
- **The screen link is driven by the VenusSDK `VNTwin` screen-mirroring interface**: register listener → start mirroring → per-frame callback → stop mirroring.
- **This capability is limited to H6**: `HomeActivity.isScreenCastModelWhitelisted()` requires the model to be H6 and the device info to satisfy `manufacturer = "JYTek"`, `model = "H6"`, `edition = "jytek"` or `"jyopen"`; otherwise the screen-cast entry is hidden entirely.

## H6 Integration

H6 captures the live screen from the glasses via VenusSDK `VNTwin`: register listener → send `startScreenMirror` → per-frame bitmap callback → `stopScreenMirror`.

### Key Calls

| Purpose | Call |
| --- | --- |
| Register / unregister screen listener | `VNTwin.setScreenMirrorListener(VNTwinScreenMirrorListener)` (pass `null` to unregister) |
| Start screen capture | `VNTwin.startScreenMirror(BluetoothDevice)` (check `VNTwin.isScreenMirrorRunning()` first) |
| Stop screen capture | `VNTwin.stopScreenMirror()` |
| Query mirroring state | `VNTwin.isScreenMirrorRunning()` |
| Query whether mirroring is ready | `VNTwin.isScreenMirrorReady()` |
| Request screen resync | `VNTwin.requestScreenMirrorResync()` |

`VNTwinScreenMirrorListener` callbacks:

| Callback | Description |
| --- | --- |
| `onConnected()` | Screen link connected |
| `onFrame(Bitmap bitmap, int width, int height, int bpp)` | Received a screen frame; the app renders it directly with `ImageView.setImageBitmap(bitmap)` |
| `onDisconnected()` | Screen link disconnected |
| `onError(int code, String message)` | Link error |

The screen parameters are fixed by the SDK: `VNTwin.SCREEN_MIRROR_WIDTH = 540`, `VNTwin.SCREEN_MIRROR_HEIGHT = 440`, `VNTwin.SCREEN_MIRROR_BPP = 8`; the `width / height / bpp` passed to the `onFrame` callback match these.

- Start flow (`HomeService.showVnTwinFloatingView()`): first call `setScreenMirrorListener(listener)`; if `isScreenMirrorRunning()` is `false`, take `DeviceManager.getBoundDevice()` and pass it to `startScreenMirror(dev)`.
- Stop flow (`HomeService.hideVnTwinFloatingView()`): `stopScreenMirror()` then `setScreenMirrorListener(null)`.
- Rendering is an app-side behavior: the frame bitmap is mapped from luminance to the green channel via `ColorMatrixColorFilter` before display.

### Interaction Sequence

```mermaid
sequenceDiagram
    participant U as User
    participant A as HomeActivity
    participant S as HomeService
    participant D as DeviceManager
    participant T as VNTwin(VenusSDK)
    participant G as Glasses(H6)

    Note over U,G: Enable screen cast
    U->>A: Tap the "Screen cast" toggle
    A->>A: canDrawOverlays() check; if not granted → prompt for permission
    A->>S: startService(ACTION_SCREEN_CAST_FLOATING_SHOW)
    S->>D: isBound() / getBoundDeviceModel() / isDeviceConnected() / getBoundDevice()
    D-->>S: BluetoothDevice
    S->>T: setScreenMirrorListener(listener)
    S->>T: isScreenMirrorRunning() → startScreenMirror(device)
    T->>G: establish screen-mirroring link
    G-->>T: link ready
    T-->>S: onConnected()
    loop each screen frame
        G-->>T: screen frame
        T-->>S: onFrame(bitmap, width, height, bpp)
        S->>S: ImageView.setImageBitmap(bitmap)
    end
    S->>A: broadcast ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED(true)

    Note over U,G: Disable screen cast
    U->>A: Tap the "Screen cast" toggle (or the floating window's close button)
    A->>S: startService(ACTION_SCREEN_CAST_FLOATING_HIDE)
    S->>T: stopScreenMirror()
    S->>T: setScreenMirrorListener(null)
    S->>A: broadcast ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED(false)
```

## H3 Integration

This scene is supported only on H6; H3 has no screen-mirroring capability and the home screen does not show the screen-cast entry.

## H6 vs. H3 Differences

| Aspect | H6 | H3 |
| --- | --- | --- |
| Supported | Yes | No |
| Model check | `getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` | `HomeService` blocks it directly |
| Entry visibility | Shown when the whitelist matches | `isScreenCastModelWhitelisted()` returns `false`; entry hidden |
| Link type | VenusSDK `VNTwin` screen mirroring | None |
| Start screen capture | `VNTwin.startScreenMirror(device)` | None |
| Screen callback | `VNTwinScreenMirrorListener.onFrame(bitmap, w, h, bpp)` | None |
| Stop | `VNTwin.stopScreenMirror()` + `setScreenMirrorListener(null)` | None |

## Minimum Requirements

- The device is bound (`isBound()`) and the link is connected (`isDeviceConnected()`); the model is H6 and the device info matches the whitelist.
- Permission: `SYSTEM_ALERT_WINDOW` (overlay permission, checked at runtime via `Settings.canDrawOverlays()`; when not granted, `HomeActivity` routes the user to `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`).
- Foreground service: `HomeService`, declaring `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, and keeping the foreground notification persistent.
- Before starting, obtain the `BluetoothDevice` returned by `getBoundDevice()` and call `setScreenMirrorListener(...)` to register first; on completion, call `stopScreenMirror()` and clear the listener.
- Lifecycle: `HomeService.onDestroy()` stops mirroring and unregisters the listener; when the device disconnects (`DeviceManager` callback `onStateChanged` → `updateView()` detects `!isDeviceConnected()`), hide the floating window and stop mirroring.
- Toggle gating: `ScreenCastGate.isEnabled()` reads `Constants.MMKV_SCREEN_CAST_ENABLED_KEY` (default `SCREEN_CAST_ENABLED_DEFAULT`); when it matches, tapping the home-screen device entry automatically enables screen cast. Toggle changes are written back to the home-screen switch via the `Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED` broadcast.

## Implementation Reference

| File | Description |
| --- | --- |
| [HomeService.java](../../app/src/main/java/com/jueyuantech/glasses/HomeService.java) | Foreground service: screen-cast toggle handling, precondition checks, `VNTwin` mirroring send / callbacks, floating-window rendering |
| [HomeActivity.java](../../app/src/main/java/com/jueyuantech/glasses/HomeActivity.java) | Home-screen screen-cast toggle, whitelist check, overlay-permission guidance, state-broadcast receiver |
| [ScreenCastGate.java](../../app/src/main/java/com/jueyuantech/glasses/common/ScreenCastGate.java) | Screen-cast toggle gate (reads / writes `MMKV_SCREEN_CAST_ENABLED_KEY`) |
| [Constants.java](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | `DEVICE_MODEL_H6`, `MMKV_SCREEN_CAST_ENABLED_KEY`, `ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED`, `EXTRA_SCREEN_CAST_FLOATING_ENABLED` |
| [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | Device-capability facade (bound / connection state, device object, model) |

Key constants and persisted keys:

| Name | Value / Description |
| --- | --- |
| `HomeService.ACTION_SCREEN_CAST_FLOATING_SHOW` | `com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_SHOW` (enable screen cast) |
| `HomeService.ACTION_SCREEN_CAST_FLOATING_HIDE` | `com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_HIDE` (disable screen cast) |
| `Constants.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED` | `com.jueyuantech.glasses.ACTION_SCREEN_CAST_FLOATING_STATE_CHANGED` (state write-back broadcast) |
| `Constants.EXTRA_SCREEN_CAST_FLOATING_ENABLED` | `"enabled"` (broadcast state extra) |
| `Constants.MMKV_SCREEN_CAST_ENABLED_KEY` | `"screenCastEnabled"` (MMKV key) |
| `Constants.SCREEN_CAST_ENABLED_DEFAULT` | `false` (default value) |

## Related Documentation Links

- [Device Management](../device-management.md)
- [floatair-device Device Protocol](../floatair-device.md)
- [Device Capabilities - H6](../device-api-h6.md)
- [Architecture](../architecture.md)
