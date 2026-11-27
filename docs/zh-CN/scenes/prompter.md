[English](../../scenes/prompter.md) | **简体中文**

# 提词器（Prompter）

提词器场景把文稿下发到智能眼镜，并按当前模式驱动远端提词页面的滚动与高亮：App 负责文稿上传、字号下发与滚动/高亮计算，眼镜端负责渲染文稿、移动可视窗口并高亮当前行。与设备交互无关的 App 内部页面与 UI 逻辑见文末「实现参考」。

## 场景目标

让 App 能够：

1. 把远端提词器视图切到前台（`VNConstant.View.PROMPTER`），退出时切回主页（`VNConstant.View.HOME`）。
2. 把本地文稿下发到眼镜端提词目录 `/jyt_d/apps/prompter`（远端不存在时先上传）。
3. 下发字号与行/字间距，并读取眼镜端实际排版参数用于本地测量。
4. 下发滚动定位指令（可视窗口偏移与上下遮罩），实现平滑滚动与高亮带。
5. 下发运行状态（暂停/运行）与已用计时秒数。
6. 接收眼镜端回传的排版参数、菜单选择、运行文稿变化与触控事件。

前置：设备已连接并完成握手（`VNCommon.isConnected()` / `VNCommon.isHandshakeReady()`）。

## 设备交互入口

所有设备能力统一经 [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) 门面进入，内部按机型分派到 [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) 或 [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java)（`IDeviceManagerImpl`）。

远端视图变化时，`DeviceManager.handleRemoteViewChanged(int)` 处理 `VNConstant.View.PROMPTER`：

- H6：`startService(PrompterProService, ACTION_REMOTE_VIEW_PROMPTER)`。
- H3/非 H6：`toPrompterAct()` 拉起提词页面。

提词器场景的入口代码：

- H6：[PrompterProService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/prompter/PrompterProService.java)，设备交互集中在其中，协议客户端为 [PrompterExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/prompter/PrompterExtClient.java)。
- H3：[PrompterActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/PrompterActivity.java)，设备交互直接调用 VNCommon（Venus SDK）。

## H6 对接

H6 侧提词器是一个独立的 `FloatairApp`：`PrompterExtClient.PROMPTER_APP = new FloatairApp(VNConstant.View.PROMPTER, "prompter")`。App 通过单例 [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) 获取并注册该客户端，业务指令以「biz + cmd」形式下发，回调通过 `PrompterExtClient.Listener` 与 `RequestCallback<T>` 返回。

### 关键调用

下发指令（`PrompterProService` 中持有 `PrompterExtClient`）：

| 设备动作 | 调用 | cmd |
| --- | --- | --- |
| 进入提词器视图 | `DeviceManager.getInstance().requestSetView(VNConstant.View.PROMPTER, cb)` | — |
| 退出回主页 | `DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, cb)` | — |
| 注册协议客户端 | `H6ClientProvider.getInstance().getPrompterClient(mPrompterAppCallback)`（内部 `register(listener)`） | — |
| 释放协议客户端 | `H6ClientProvider.getInstance().releasePrompterClient(client)` | — |
| 下发字号与间距 | `client.sendSetFontConfig(FontConfig, cb)` | `setFontConfig` |
| 下发文稿 | `client.sendSetPrompterFile(vnFile, cb)` | `setPrompterFile` |
| 定位可视窗口/滚动 | `client.sendSeekTo(new SeekToPayload(...), cb)` | `seekTo` |
| 运行状态 | `client.sendSetState(new SetStatePayload(state), null)` | `setState` |
| 计时秒数（不可靠包） | `client.sendSetTickUnreliable(new SetTickPayload(tickSec))` | `setTick` |
| 文件列表菜单 | `client.sendSetFileListMenu(ShowFileListMenuPayload, cb)` | `setFileListMenu` |
| 请求排版参数 | `client.requestGetTextLayout(cb)` | `getTextLayout` |
| 检查远端文稿是否存在 | `DeviceManager.getInstance().requestIsFileExist(file, VN_DIR, cb)` | — |
| 上传文稿分包 | `DeviceManager.getInstance().requestWriteFile(vnFile, cb)` | — |
| 上传进度显示 | `DeviceManager.getInstance().requestSetUploadProgressVisible(visible, cb)` | — |
| 保活 | `DeviceManager.getInstance().requestSendKeepAlive()` | — |
| 屏幕常亮 | `DeviceManager.getInstance().requestSetScreenOnScope(1, null)` | — |
| 触控监听注册/注销 | `DeviceManager.getInstance().addDeviceTouchListener/removeDeviceTouchListener(...)` | — |

`VN_DIR = "/jyt_d/apps/prompter"`；`FontConfig.setWeight(fontSizePxForLevel(level))`、`setWordSpace(DEFAULT_LETTER_SPACE_PX=0)`、`setRowSpace(DEFAULT_LINE_SPACE_PX=8)`。

设备回调与事件：

| 回调 | 触发来源 | 处理 |
| --- | --- | --- |
| `PrompterExtClient.Listener.onTextLayoutAck(GetTextLayoutAckParam)` | 设备推送 cmd `getTextLayout` | `handleTextLayoutAckPush(...)` → `applyTextLayoutAck(...)` 缓存排版参数，必要时重测滚动布局 |
| `PrompterExtClient.Listener.onMenuSelected(OnMenuSelectedPayload)` | 设备推送 cmd `onMenuSelected` / `onFileListMenuSelect` | `handleMenuSelectedPush(...)` → 按 `selectedItemId` 映射到本地文件并 `startPrompterFile(picked)` |
| `PrompterExtClient.Listener.onRunningDocChanged(String)` | 设备推送 cmd `onPrompterRunningDoc` | `setRunningDocPath(path)` |
| `DeviceManager.DeviceTouchListener.onTouchEvent(int)` | 设备触控 | 仅 `PrompterProUtils.getMode() == MODE_MANUAL` 且存在运行文稿时：`event == 6` → `seekPrevPage()`，`event == 7` → `seekNextPage()` |
| `PrompterExtClient.RequestCallback<T>`（`onDelivered` / `onSuccess` / `onError`） | 各请求的应答 | 由 `PrompterProService` 对应回调分支消费 |

`RequestCallback<T>` 的 `onSuccess(T data)` 用于承载 `getTextLayout` 的应答；`sendSetTickUnreliable` 与多数 `sendXxx(..., null)` 不挂回调，仅单向下发。

关键点：`GetTextLayoutAckParam`（`textSizePx` / `totalWidthPx` / `totalHeightPx` / `paddingHorizontalPx` / `paddingVerticalPx` / `letterSpacePx` / `lineSpacePx` / `breakAll`）是 App 计算滚动窗口的排版基准；`SeekToPayload`（`offset` / `length` / `topMaskHeight` / `bottomMaskHeight` / `duration`）是滚动与高亮带的唯一载体。

### 交互时序

```mermaid
sequenceDiagram
    participant App as App(PrompterProService)
    participant DM as DeviceManager
    participant PC as PrompterExtClient
    participant Dev as 眼镜端(prompter)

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
    alt 远端已存在
        DM-->>App: onSuccess
    else 远端缺失或检查失败
        DM-->>App: onError(code=14 / file not exist)
        loop 每包(UPLOAD_PKT_SIZE=1024)
            App->>DM: requestWriteFile(VNFile 分包含 PktBean)
            DM-->>App: onSuccess
        end
    end

    App->>PC: sendSetPrompterFile(vnFile)
    PC->>Dev: cmd setPrompterFile
    PC-->>App: onSuccess
    App->>PC: sendSeekTo(SeekToPayload)
    PC->>Dev: cmd seekTo

    Note over App,Dev: 提词进行中
    App->>PC: sendSetState(SetStatePayload)
    App->>PC: sendSetTickUnreliable(SetTickPayload)
    Dev-->>PC: cmd onMenuSelected / onPrompterRunningDoc / getTextLayout
    PC-->>App: onMenuSelected / onRunningDocChanged / onTextLayoutAck
    Dev->>DM: 触控事件(event 6/7)
    DM-->>App: onTouchEvent → seekPrevPage / seekNextPage

    App->>DM: requestSetView(VNConstant.View.HOME)
    App->>PC: (releasePrompterClient)
```

## H3 对接

H3 侧不经过 `PrompterExtClient`。设备通用能力仍走 `DeviceManager` 门面并转交 [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) 调用 VNCommon；提词器专用的文稿、字号与分页处理则由 [PrompterActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/PrompterActivity.java) 直接调用 VNCommon（Venus SDK）。

### 关键调用

设备通用能力（`DeviceManager` → `H3DeviceManagerImpl` → `VNCommon`）：

| 设备动作 | 调用链 |
| --- | --- |
| 进入提词器视图 | `DeviceManager.requestSetView(VNConstant.View.PROMPTER, cb)` → `H3DeviceManagerImpl.requestSetView` → `VNCommon.setView(...)` |
| 退出回主页 | `DeviceManager.requestSetView(VNConstant.View.HOME, cb)` → `VNCommon.setView(...)` |
| 文件存在检查 | `DeviceManager.requestIsFileExist(file, dir, cb)` → `VNCommon.isFileExist(file, dir, cb)` |
| 保活 | `DeviceManager.requestSendKeepAlive()` → `VNCommon.sendKeepAlive()` |
| 设备触控 | `H3DeviceManagerImpl.sendTouchEvent(event)` → `VNCommon.sendTouchEvent(event)` |

提词器专用指令（`PrompterActivity` 直接调用 VNCommon）：

| 设备动作 | 调用 |
| --- | --- |
| 下发上下文行数 | `VNCommon.setPrompterContextLine(contextLines, null)` |
| 下发字号与间距 | `VNCommon.setFontConfig(VNConstant.View.PROMPTER, fontConfig, null)` |
| 下发文稿 | `VNCommon.setPrompterFile(vnFile, cb)` |
| 设置当前页（高亮区间） | `VNCommon.setPrompterPage(vnPrompterPage, null)` |
| 下一页 / 上一页 | `VNCommon.setPrompterPageDown(null)` / `VNCommon.setPrompterPageUp(null)` |
| 注册页面回调 | `VNCommon.setPrompterListener(vnPrompterListener)` |
| 文件上传 | `VNCommon.createFileTransferTask()` → `VNFileUploadTask.init(...)` → `start()` / `start(1)` |

要点：

- `VNFile` 由 `VNUtils.initVNFile(file, VNConstant.VNFile.Type.PROMPTER)` 构造（H3 走 PROMPTER 类型；H6 才用 `initVNFile(file, vnDir)`）。
- 字号下发固定 `FontConfig.setRowSpace(8)`、`setWordSpace(1)`，字号取 `prompterConfig.getFontSize()`；上下文行数由 `prompterConfig.isShowContext()` 决定（1 或 0）。
- 分页由 App 侧组织：`setPrompterPage()` 构造 `VNPrompterPage`（`PreTextBean` / `CurTextBean` / `NextTextBean`，`setCurrent(1)`）下发。翻页由 App 调 `setPrompterPageUp` / `setPrompterPageDown` 触发。
- 文件上传：H3 且固件版本 `>= 13535` 时使用二进制上传 `start(1)`，否则 `start()`。

设备回调：

| 回调 | 处理 |
| --- | --- |
| `VNPrompterListener.onPageChanged(VNPrompterPage)` | 设备回传当前页 PreText/CurText/NextText 区间（含 `start`/`end` 字节索引），App 据此高亮当前行与上下文 |
| `VNPrompterListener.onLoadStart()` 等 | 页面加载进度/状态 |

### 交互时序

```mermaid
sequenceDiagram
    participant App as App(PrompterActivity)
    participant DM as DeviceManager(H3DeviceManagerImpl)
    participant VN as VNCommon
    participant Dev as 眼镜端

    App->>DM: requestSetView(VNConstant.View.PROMPTER)
    DM->>VN: setView(View.PROMPTER)
    VN-->>DM: 回调
    DM-->>App: onSuccess

    App->>VN: setPrompterListener(VNPrompterListener)
    App->>VN: setPrompterContextLine(contextLines)
    App->>VN: setFontConfig(View.PROMPTER, FontConfig)
    App->>VN: setPrompterFile(VNFile)
    VN->>Dev: 下发文稿
    VN-->>App: onSuccess
    App->>VN: setPrompterPage(VNPrompterPage)
    VN->>Dev: 设置高亮区间

    Dev-->>VN: onPageChanged(VNPrompterPage)
    VN-->>App: 页面变化回调(PreText/CurText/NextText 区间)

    App->>VN: setPrompterPageDown() / setPrompterPageUp()
    App->>DM: requestSendKeepAlive()
    App->>DM: requestSetView(VNConstant.View.HOME)
```

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 协议客户端 | `PrompterExtClient`（`FloatairApp` "prompter"，biz + cmd） | `VNCommon`（Venus SDK 接口） |
| 客户端获取 | `H6ClientProvider.getInstance().getPrompterClient(listener)` | 直接静态调用 `VNCommon` |
| 场景入口 | `PrompterProService`（`ACTION_REMOTE_VIEW_PROMPTER`） | `PrompterActivity` |
| 文稿下发 | `sendSetPrompterFile(vnFile)`，`VNUtils.initVNFile(file, dir)` | `VNCommon.setPrompterFile(vnFile)`，`initVNFile(file, VNFile.Type.PROMPTER)` |
| 字号下发 | `sendSetFontConfig`（`wordSpace=0`、`rowSpace=8`） | `VNCommon.setFontConfig(View.PROMPTER, ...)`（`wordSpace=1`、`rowSpace=8`） |
| 排版来源 | 设备回传 `GetTextLayoutAckParam`，App 据此测量 | App 侧自行组织分页，无排版回传 |
| 滚动/翻页 | `sendSeekTo(offset, length, topMask, bottomMask, duration)`，由 App 计算窗口与遮罩 | `setPrompterPage` / `setPrompterPageUp` / `setPrompterPageDown` |
| 页面回调 | `Listener.onMenuSelected` / `onTextLayoutAck` / `onRunningDocChanged` | `VNPrompterListener.onPageChanged` |
| 运行状态/计时 | `sendSetState` + `sendSetTickUnreliable` | 无对应下发 |
| 文件列表菜单 | `sendSetFileListMenu` | 无对应下发 |
| 屏幕常亮 | `requestSetScreenOnScope` 支持 | `H3DeviceManagerImpl` 明确不支持（返回 `BIZ_UNSUPPORTED`） |
| 文件上传 | `requestWriteFile` 逐包（`UPLOAD_PKT_SIZE=1024`，单包带 `PktBean`） | `VNCommon.createFileTransferTask()`；固件 `>= 13535` 走二进制上传 |
| 触控翻页 | `DeviceTouchListener.onTouchEvent`：`event 6`/`7` → 上一页/下一页（仅 `MODE_MANUAL`） | 具备 `sendTouchEvent` 能力，提词翻页由页面按滑动/按键处理 |

## 最小实现条件

要完成提词器场景的设备对接，只需以下最小条件：

1. 设备连接并握手完成（`VNCommon.isConnected()` / `isHandshakeReady()`）。
2. 远端提词目录为 `/jyt_d/apps/prompter`，文稿需先落到该目录：
   - H6：`DeviceManager.requestIsFileExist(file, VN_DIR, cb)` 判定，缺失/失败时 `DeviceManager.requestWriteFile(vnFile, cb)` 逐包上传（`code == 14` 或消息含 `file not exist` 视为缺失，同一文件自动重试上限 3 次）。
   - H3：`VNCommon.createFileTransferTask()` 完成上传后 `VNCommon.setPrompterFile(...)`。
3. H6 需先 `H6ClientProvider.getInstance().getPrompterClient(listener)` 注册 prompter App，退出时 `releasePrompterClient(client)`。
4. 进入前 `requestSetView(VNConstant.View.PROMPTER)`，退出 `requestSetView(VNConstant.View.HOME)`，保证远端视图一致。
5. H6 提词期间需周期 `requestSendKeepAlive()`（间隔 `KEEP_ALIVE_INTERVAL_MS=15_000L`）并 `requestSetScreenOnScope(1)` 保持亮屏。
6. 文稿大小上限：`PrompterActivity.FILE_SIZE_MAX = 1024 * 30`（30KB）；H6 导入上限 `IMPORT_FILE_SIZE_LIMIT_BYTES = 30 * 1024`。

## 实现参考

H6：

- [PrompterExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/prompter/PrompterExtClient.java)
- [PrompterProService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/prompter/PrompterProService.java)
- [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java)
- [PrompterProUtils.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/prompter/PrompterProUtils.java)

H3：

- [PrompterActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/PrompterActivity.java)
- [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java)

公共：

- [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)（`requestSetView` / `requestIsFileExist` / `requestWriteFile` / `requestSendKeepAlive` / `requestSetScreenOnScope` / `addDeviceTouchListener` / `DeviceTouchListener`）
- [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java)
- `VNConstant.View.PROMPTER` / `VNConstant.View.HOME`
- [RemoteViewCoordinator.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/RemoteViewCoordinator.java)（远端阻塞视图互斥）
