**English** | [简体中文](../zh-CN/scenes/prompter.md)

# Prompter

The prompter scene sends a script to the smart glasses and, per the current mode, drives scrolling and highlighting on the remote prompter page: the App handles script upload, font-size dispatch and scroll/highlight computation, while the glasses handle script rendering, moving the visible window and highlighting the current line. App-internal pages and UI logic unrelated to device interaction are covered in "Implementation reference" at the end.

## Scene goals

Let the App be able to:

1. Bring the remote prompter view to the foreground (`VNConstant.View.PROMPTER`), and switch back to the home page on exit (`VNConstant.View.HOME`).
2. Send the local script to the glasses-side prompter directory `/jyt_d/apps/prompter` (upload first if it does not exist remotely).
3. Send font size and row/letter spacing, and read back the glasses-side actual layout parameters for local measurement.
4. Send scroll positioning commands (visible-window offset and top/bottom masks) to achieve smooth scrolling and the highlight band.
5. Send the running state (paused/running) and elapsed seconds.
6. Receive layout parameters, menu selections, running-script changes and touch events sent back from the glasses.

Prerequisite: the device is connected and the handshake has completed (`VNCommon.isConnected()` / `VNCommon.isHandshakeReady()`).

## Device interaction entry points

All device capabilities go uniformly through the [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) facade, which internally dispatches by model to [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) or [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) (`IDeviceManagerImpl`).

When the remote view changes, `DeviceManager.handleRemoteViewChanged(int)` handles `VNConstant.View.PROMPTER`:

- H6: `startService(PrompterProService, ACTION_REMOTE_VIEW_PROMPTER)`.
- H3/non-H6: `toPrompterAct()` launches the prompter page.

Entry code for the prompter scene:

- H6: [PrompterProService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/prompter/PrompterProService.java), where device interaction is concentrated, with the protocol client being [PrompterExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/prompter/PrompterExtClient.java).
- H3: [PrompterActivity.java](../../app/src/main/java/com/jueyuantech/glasses/PrompterActivity.java), which calls VNCommon (Venus SDK) directly for device interaction.

## H6 integration

The H6-side prompter is a standalone `FloatairApp`: `PrompterExtClient.PROMPTER_APP = new FloatairApp(VNConstant.View.PROMPTER, "prompter")`. The App obtains and registers this client through the singleton [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java); business commands are dispatched in "biz + cmd" form, and callbacks are returned through `PrompterExtClient.Listener` and `RequestCallback<T>`.

### Key calls

Dispatch commands (`PrompterProService` holds a `PrompterExtClient`):

| Device action | Call | cmd |
| --- | --- | --- |
| Enter the prompter view | `DeviceManager.getInstance().requestSetView(VNConstant.View.PROMPTER, cb)` | — |
| Exit back to home | `DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, cb)` | — |
| Register the protocol client | `H6ClientProvider.getInstance().getPrompterClient(mPrompterAppCallback)` (internally `register(listener)`) | — |
| Release the protocol client | `H6ClientProvider.getInstance().releasePrompterClient(client)` | — |
| Send font size and spacing | `client.sendSetFontConfig(FontConfig, cb)` | `setFontConfig` |
| Send the script | `client.sendSetPrompterFile(vnFile, cb)` | `setPrompterFile` |
| Position the visible window/scroll | `client.sendSeekTo(new SeekToPayload(...), cb)` | `seekTo` |
| Running state | `client.sendSetState(new SetStatePayload(state), null)` | `setState` |
| Elapsed seconds (unreliable packet) | `client.sendSetTickUnreliable(new SetTickPayload(tickSec))` | `setTick` |
| File list menu | `client.sendSetFileListMenu(ShowFileListMenuPayload, cb)` | `setFileListMenu` |
| Request layout parameters | `client.requestGetTextLayout(cb)` | `getTextLayout` |
| Check whether the remote script exists | `DeviceManager.getInstance().requestIsFileExist(file, VN_DIR, cb)` | — |
| Upload the script in chunks | `DeviceManager.getInstance().requestWriteFile(vnFile, cb)` | — |
| Show upload progress | `DeviceManager.getInstance().requestSetUploadProgressVisible(visible, cb)` | — |
| Keep-alive | `DeviceManager.getInstance().requestSendKeepAlive()` | — |
| Keep the screen on | `DeviceManager.getInstance().requestSetScreenOnScope(1, null)` | — |
| Register/unregister the touch listener | `DeviceManager.getInstance().addDeviceTouchListener/removeDeviceTouchListener(...)` | — |

`VN_DIR = "/jyt_d/apps/prompter"`; `FontConfig.setWeight(fontSizePxForLevel(level))`, `setWordSpace(DEFAULT_LETTER_SPACE_PX=0)`, `setRowSpace(DEFAULT_LINE_SPACE_PX=8)`.

Device callbacks and events:

| Callback | Trigger | Handling |
| --- | --- | --- |
| `PrompterExtClient.Listener.onTextLayoutAck(GetTextLayoutAckParam)` | Device pushes cmd `getTextLayout` | `handleTextLayoutAckPush(...)` → `applyTextLayoutAck(...)` caches the layout parameters and re-measures the scroll layout if needed |
| `PrompterExtClient.Listener.onMenuSelected(OnMenuSelectedPayload)` | Device pushes cmd `onMenuSelected` / `onFileListMenuSelect` | `handleMenuSelectedPush(...)` → maps `selectedItemId` to a local file and `startPrompterFile(picked)` |
| `PrompterExtClient.Listener.onRunningDocChanged(String)` | Device pushes cmd `onPrompterRunningDoc` | `setRunningDocPath(path)` |
| `DeviceManager.DeviceTouchListener.onTouchEvent(int)` | Device touch | Only when `PrompterProUtils.getMode() == MODE_MANUAL` and a running script exists: `event == 6` → `seekPrevPage()`, `event == 7` → `seekNextPage()` |
| `PrompterExtClient.RequestCallback<T>` (`onDelivered` / `onSuccess` / `onError`) | Response to each request | Consumed by the corresponding callback branch in `PrompterProService` |

The `onSuccess(T data)` of `RequestCallback<T>` carries the response to `getTextLayout`; `sendSetTickUnreliable` and most `sendXxx(..., null)` calls attach no callback and are one-way dispatches only.

Key points: `GetTextLayoutAckParam` (`textSizePx` / `totalWidthPx` / `totalHeightPx` / `paddingHorizontalPx` / `paddingVerticalPx` / `letterSpacePx` / `lineSpacePx` / `breakAll`) is the layout baseline the App uses to compute the scroll window; `SeekToPayload` (`offset` / `length` / `topMaskHeight` / `bottomMaskHeight` / `duration`) is the sole carrier for scrolling and the highlight band.

### Interaction sequence

```mermaid
sequenceDiagram
    participant App as App(PrompterProService)
    participant DM as DeviceManager
    participant PC as PrompterExtClient
    participant Dev as Glasses(prompter)

    App->>DM: requestSetView(VNConstant.View.PROMPTER)
    DM-->>App: onSuccess
    App->>DM: requestSendKeepAlive()
    App->>DM: requestSetScreenOnScope(1)
    App->>PC: sendSetFileListMenu(ShowFileListMenuPayload)
    App->>PC: sendSetFontConfig(FontConfig)
    PC->>Dev: cmd setFontConfig
    PC-->>App: onSuccess
    App->>PC: requestGetTextLayout()
    PC->>Dev: cmd getTextLayout
    Dev-->>PC: GetTextLayoutAckParam
    PC-->>App: onSuccess / onTextLayoutAck

    App->>DM: requestIsFileExist(file, "/jyt_d/apps/prompter")
    alt Already exists remotely
        DM-->>App: onSuccess
    else Missing remotely or check failed
        DM-->>App: onError(code=14 / file not exist)
        loop Every packet(UPLOAD_PKT_SIZE=1024)
            App->>DM: requestWriteFile(VNFile chunk containing PktBean)
            DM-->>App: onSuccess
        end
    end

    App->>PC: sendSetPrompterFile(vnFile)
    PC->>Dev: cmd setPrompterFile
    PC-->>App: onSuccess
    App->>PC: sendSeekTo(SeekToPayload)
    PC->>Dev: cmd seekTo

    Note over App,Dev: Prompting in progress
    App->>PC: sendSetState(SetStatePayload)
    App->>PC: sendSetTickUnreliable(SetTickPayload)
    Dev-->>PC: cmd onMenuSelected / onPrompterRunningDoc / getTextLayout
    PC-->>App: onMenuSelected / onRunningDocChanged / onTextLayoutAck
    Dev->>DM: touch event(event 6/7)
    DM-->>App: onTouchEvent → seekPrevPage / seekNextPage

    App->>DM: requestSetView(VNConstant.View.HOME)
    App->>PC: (releasePrompterClient)
```

## H3 integration

The H3 side does not go through `PrompterExtClient`. General device capabilities still go through the `DeviceManager` facade and are forwarded to [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) to call VNCommon; the prompter-specific script, font size and pagination handling are done by [PrompterActivity.java](../../app/src/main/java/com/jueyuantech/glasses/PrompterActivity.java) calling VNCommon (Venus SDK) directly.

### Key calls

General device capabilities (`DeviceManager` → `H3DeviceManagerImpl` → `VNCommon`):

| Device action | Call chain |
| --- | --- |
| Enter the prompter view | `DeviceManager.requestSetView(VNConstant.View.PROMPTER, cb)` → `H3DeviceManagerImpl.requestSetView` → `VNCommon.setView(...)` |
| Exit back to home | `DeviceManager.requestSetView(VNConstant.View.HOME, cb)` → `VNCommon.setView(...)` |
| File existence check | `DeviceManager.requestIsFileExist(file, dir, cb)` → `VNCommon.isFileExist(file, dir, cb)` |
| Keep-alive | `DeviceManager.requestSendKeepAlive()` → `VNCommon.sendKeepAlive()` |
| Device touch | `H3DeviceManagerImpl.sendTouchEvent(event)` → `VNCommon.sendTouchEvent(event)` |

Prompter-specific commands (`PrompterActivity` calls VNCommon directly):

| Device action | Call |
| --- | --- |
| Send context line count | `VNCommon.setPrompterContextLine(contextLines, null)` |
| Send font size and spacing | `VNCommon.setFontConfig(VNConstant.View.PROMPTER, fontConfig, null)` |
| Send the script | `VNCommon.setPrompterFile(vnFile, cb)` |
| Set the current page (highlight range) | `VNCommon.setPrompterPage(vnPrompterPage, null)` |
| Next page / previous page | `VNCommon.setPrompterPageDown(null)` / `VNCommon.setPrompterPageUp(null)` |
| Register the page callback | `VNCommon.setPrompterListener(vnPrompterListener)` |
| File upload | `VNCommon.createFileTransferTask()` → `VNFileUploadTask.init(...)` → `start()` / `start(1)` |

Points to note:

- `VNFile` is built by `VNUtils.initVNFile(file, VNConstant.VNFile.Type.PROMPTER)` (H3 uses the PROMPTER type; only H6 uses `initVNFile(file, vnDir)`).
- Font dispatch is fixed to `FontConfig.setRowSpace(8)`, `setWordSpace(1)`, with the font size from `prompterConfig.getFontSize()`; the context line count is determined by `prompterConfig.isShowContext()` (1 or 0).
- Pagination is organized on the App side: `setPrompterPage()` builds a `VNPrompterPage` (`PreTextBean` / `CurTextBean` / `NextTextBean`, `setCurrent(1)`) and dispatches it. Page turning is triggered by the App calling `setPrompterPageUp` / `setPrompterPageDown`.
- File upload: on H3 with firmware `>= 13535`, binary upload `start(1)` is used, otherwise `start()`.

Device callbacks:

| Callback | Handling |
| --- | --- |
| `VNPrompterListener.onPageChanged(VNPrompterPage)` | The device returns the current page's PreText/CurText/NextText ranges (with `start`/`end` byte indices); the App highlights the current line and context accordingly |
| `VNPrompterListener.onLoadStart()` etc. | Page load progress/status |

### Interaction sequence

```mermaid
sequenceDiagram
    participant App as App(PrompterActivity)
    participant DM as DeviceManager(H3DeviceManagerImpl)
    participant VN as VNCommon
    participant Dev as Glasses

    App->>DM: requestSetView(VNConstant.View.PROMPTER)
    DM->>VN: setView(View.PROMPTER)
    VN-->>DM: callback
    DM-->>App: onSuccess

    App->>VN: setPrompterListener(VNPrompterListener)
    App->>VN: setPrompterContextLine(contextLines)
    App->>VN: setFontConfig(View.PROMPTER, FontConfig)
    App->>VN: setPrompterFile(VNFile)
    VN->>Dev: send script
    VN-->>App: onSuccess
    App->>VN: setPrompterPage(VNPrompterPage)
    VN->>Dev: set highlight range

    Dev-->>VN: onPageChanged(VNPrompterPage)
    VN-->>App: page change callback(PreText/CurText/NextText ranges)

    App->>VN: setPrompterPageDown() / setPrompterPageUp()
    App->>DM: requestSendKeepAlive()
    App->>DM: requestSetView(VNConstant.View.HOME)
```

## H6 vs. H3 differences

| Dimension | H6 | H3 |
| --- | --- | --- |
| Protocol client | `PrompterExtClient` (`FloatairApp` "prompter", biz + cmd) | `VNCommon` (Venus SDK interface) |
| Client acquisition | `H6ClientProvider.getInstance().getPrompterClient(listener)` | Direct static calls to `VNCommon` |
| Scene entry | `PrompterProService` (`ACTION_REMOTE_VIEW_PROMPTER`) | `PrompterActivity` |
| Script dispatch | `sendSetPrompterFile(vnFile)`, `VNUtils.initVNFile(file, dir)` | `VNCommon.setPrompterFile(vnFile)`, `initVNFile(file, VNFile.Type.PROMPTER)` |
| Font dispatch | `sendSetFontConfig` (`wordSpace=0`, `rowSpace=8`) | `VNCommon.setFontConfig(View.PROMPTER, ...)` (`wordSpace=1`, `rowSpace=8`) |
| Layout source | Device returns `GetTextLayoutAckParam`; the App measures accordingly | The App organizes pagination on its own, with no layout return |
| Scroll/page turn | `sendSeekTo(offset, length, topMask, bottomMask, duration)`, with the App computing the window and masks | `setPrompterPage` / `setPrompterPageUp` / `setPrompterPageDown` |
| Page callbacks | `Listener.onMenuSelected` / `onTextLayoutAck` / `onRunningDocChanged` | `VNPrompterListener.onPageChanged` |
| Running state/timing | `sendSetState` + `sendSetTickUnreliable` | No corresponding dispatch |
| File list menu | `sendSetFileListMenu` | No corresponding dispatch |
| Screen always on | Supported via `requestSetScreenOnScope` | Explicitly unsupported by `H3DeviceManagerImpl` (returns `BIZ_UNSUPPORTED`) |
| File upload | `requestWriteFile` per packet (`UPLOAD_PKT_SIZE=1024`, each packet carrying a `PktBean`) | `VNCommon.createFileTransferTask()`; firmware `>= 13535` uses binary upload |
| Touch page turn | `DeviceTouchListener.onTouchEvent`: `event 6`/`7` → previous/next page (only in `MODE_MANUAL`) | Has the `sendTouchEvent` capability; page turning is handled by the page via swipe/key |

## Minimum implementation requirements

To complete the device integration for the prompter scene, only the following minimum requirements are needed:

1. The device is connected and the handshake has completed (`VNCommon.isConnected()` / `isHandshakeReady()`).
2. The remote prompter directory is `/jyt_d/apps/prompter`, and the script must first land in that directory:
   - H6: determined by `DeviceManager.requestIsFileExist(file, VN_DIR, cb)`; on missing/failure, upload packet by packet with `DeviceManager.requestWriteFile(vnFile, cb)` (`code == 14` or a message containing `file not exist` is treated as missing; automatic retries for the same file are capped at 3).
   - H3: after `VNCommon.createFileTransferTask()` completes the upload, `VNCommon.setPrompterFile(...)`.
3. On H6, first register the prompter App via `H6ClientProvider.getInstance().getPrompterClient(listener)`, and `releasePrompterClient(client)` on exit.
4. Call `requestSetView(VNConstant.View.PROMPTER)` before entering and `requestSetView(VNConstant.View.HOME)` on exit to keep the remote view consistent.
5. During H6 prompting, call `requestSendKeepAlive()` periodically (`KEEP_ALIVE_INTERVAL_MS=15_000L`) and `requestSetScreenOnScope(1)` to keep the screen on.
6. Script size limit: `PrompterActivity.FILE_SIZE_MAX = 1024 * 30` (30KB); H6 import limit `IMPORT_FILE_SIZE_LIMIT_BYTES = 30 * 1024`.

## Implementation reference

H6:

- [PrompterExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/prompter/PrompterExtClient.java)
- [PrompterProService.java](../../app/src/main/java/com/jueyuantech/glasses/scene/prompter/PrompterProService.java)
- [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)
- [PrompterProUtils.java](../../app/src/main/java/com/jueyuantech/glasses/scene/prompter/PrompterProUtils.java)

H3:

- [PrompterActivity.java](../../app/src/main/java/com/jueyuantech/glasses/PrompterActivity.java)
- [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java)

Common:

- [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) (`requestSetView` / `requestIsFileExist` / `requestWriteFile` / `requestSendKeepAlive` / `requestSetScreenOnScope` / `addDeviceTouchListener` / `DeviceTouchListener`)
- [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)
- `VNConstant.View.PROMPTER` / `VNConstant.View.HOME`
- [RemoteViewCoordinator.java](../../app/src/main/java/com/jueyuantech/glasses/scene/RemoteViewCoordinator.java) (mutual exclusion for blocking remote views)
