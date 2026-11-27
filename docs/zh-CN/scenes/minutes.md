[English](../../scenes/minutes.md) | **简体中文**

# 会议记录（Minutes）

会议记录场景把「录制 → 转写 → 导出」串成一条链路。与设备侧的交互很轻：手机端负责录音保存、实时转写与导出，眼镜端（H6）只承担两件事——**切换远端「记录器」视图**、**显示录制状态与已录时长**。其余与设备交互无关的逻辑（页面跳转、本地播放、分享导出、列表管理等）见文末「实现参考」。

> 本场景**仅对 H6 开放**；H3 无任何设备交互路径，见 [H3 对接](#h3-对接)。

## 场景目标

- **录制**：以设备/手机侧采集的会议音频保存为 PCM 文件。
- **转写**：经共享语音引擎 `scene/speech` 实时转成文本。
- **状态与计时下发**：录制中把 `setState`（录制/空闲）与 `setTick`（已录秒数）下发到眼镜端，驱动眼镜端记录器页面显示。

设备侧可见的最终效果：眼镜切到记录器视图，进入录制状态，并每秒刷新已录时长。

## 设备交互入口

所有设备交互集中在 [MinutesService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java) 与 [MinutesActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesActivity.java)。

| 方向 | 接口 | 说明 |
| --- | --- | --- |
| App → 设备 | `DeviceManager.getInstance().requestSetView(MinutesConstants.REMOTE_VIEW_ID, cb)` | 切换眼镜到记录器视图（`REMOTE_VIEW_ID = 1002`） |
| App → 设备 | `DeviceManager.getInstance().requestSetView(VNConstant.View.HOME, cb)` | 退出时切回首页 |
| App → 设备 | `MinutesExtClient.sendSetState(int state, RequestCallback<Object> cb)` | 下发录制状态 |
| App → 设备 | `MinutesExtClient.sendSetTick(int tick, RequestCallback<Object> cb)` | 下发已录秒数 |
| 设备 → App | `MinutesExtClient.Listener#onPayload(FABizPayload payload)` | 远端业务载荷回调（当前为空实现） |

- 视图切换走 [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) 的 `requestSetView(viewId, callback)`；它按机型分发到对应 `IDeviceManagerImpl`。
- 状态与计时下发走 [MinutesExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/minutes/MinutesExtClient.java)：注册的 `FloatairApp` 为 `(APP_ID = 1002, APP_NAME = "recorder")`，命令常量 `CMD_SET_STATE = "setState"`、`CMD_SET_TICK = "setTick"`，业务通道 `biz` 为 `null`。
- `MinutesExtClient` 通过 `H6ClientProvider.getInstance().getMinutesClient(listener)` 获取、`H6ClientProvider.getInstance().releaseMinutesClient(client)` 释放。
- 会议音频由共享语音引擎采集（采集规格 `TwinCaptureSpec(VNTwin.AUDIO_MODE_CONFERENCE, ...)`），本场景不直接调用设备采集接口，只订阅共享语音引擎的音频帧与转写结果。

## H6 对接

### 关键调用

调用链（均在 [MinutesService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java) 内）：

1. 进入：`MinutesActivity.startSceneEntry()` → `DeviceManager.requestSetView(MinutesConstants.REMOTE_VIEW_ID, cb)` → 成功后 `startService(MinutesService.createStartIntent(this))`。
2. `MinutesService.startRecording()`：`recorder.start()` 开始录音写入文件 → `MinutesStore.onStarting(id)` → `enterRemoteRecorder(true)`。
3. `enterRemoteRecorder(openSpeechAfterSetView)`：
   - `getMinutesExtClient()` 即 `H6ClientProvider.getInstance().getMinutesClient(minutesClientListener)`；
   - 若 `RemoteViewCoordinator.getActiveRemoteViewId() == REMOTE_VIEW_ID`：置 `remoteRecorderViewEntered = true` → `sendRemoteRecordingState()` → 立即打开语音会话；
   - 否则 `DeviceManager.requestSetView(REMOTE_VIEW_ID, cb)` → 成功后置 `remoteRecorderViewEntered = true` → `sendRemoteRecordingState()` → 延迟 `OPEN_SPEECH_AFTER_SET_VIEW_DELAY_MS = 800L` 后打开语音会话。
4. `sendRemoteRecordingState()`：`client.sendSetState(REMOTE_STATE_RECORDING, cb)` → `onSuccess` 时 `restartRemoteTick()`。
5. `restartRemoteTick()`：`nextRemoteTickSeconds = REMOTE_TICK_START_SECONDS`，延迟 `1000ms` 执行 `remoteTickRunnable`。`remoteTickRunnable` 每次：`MinutesStore.onTick(id, tick)` → `client.sendSetTick(tick, cb)` → 再延迟 `1000ms` 自递归。
6. 退出 `exitRemoteRecorder(completion)`：`stopRemoteTick()` → `client.sendSetState(REMOTE_STATE_IDLE, cb)` → `onSuccess`/`onError` 均回调 `complete()` → `requestRemoteHome()` → `DeviceManager.requestSetView(VNConstant.View.HOME, cb)`。
7. 进入视图失败（`requestSetView` 的 `onError`）→ `rollbackRecordingAfterSetViewFailed()`：关闭语音会话、回滚记录、`onError(tips_remote_view_switch_failed)`。
8. `onDestroy()`：`stopRemoteTick()` + `releaseMinutesExtClient()`（`H6ClientProvider.releaseMinutesClient`）。

下发给眼镜端的数据：`setState` 为 `{"state": 1}`（录制）/ `{"state": 0}`（空闲）；`setTick` 为 `{"tick": N}`（N 从 `REMOTE_TICK_START_SECONDS = 1` 起递增，每秒下发一次）。

设备回调：`MinutesExtClient.Listener` 以 `minutesClientListener` 注册，但其 `onPayload(FABizPayload)` 为空实现，本场景**不消费任何远端业务载荷**。

### 交互时序

```mermaid
sequenceDiagram
    participant A as MinutesActivity
    participant S as MinutesService
    participant D as DeviceManager
    participant C as MinutesExtClient
    participant G as H6 眼镜

    A->>D: requestSetView(1002)
    D->>G: setView(1002)
    G-->>D: onSuccess
    D-->>A: onSuccess
    A->>S: startService(ACTION_START)
    S->>S: recorder.start() / onStarting(id)
    alt 当前远端视图已是 1002
        S->>C: sendSetState(1)
        C->>G: setState{state:1}
        G-->>C: onSuccess
        C-->>S: onSuccess
    else 当前远端视图不是 1002
        S->>D: requestSetView(1002)
        D->>G: setView(1002)
        G-->>D: onSuccess
        D-->>S: onSuccess
        S->>C: sendSetState(1)
        C->>G: setState{state:1}
        G-->>C: onSuccess
        C-->>S: onSuccess
        Note over S: 延迟 800ms 打开语音会话
    end
    S->>S: restartRemoteTick()（延迟 1000ms）
    loop 每 1000ms
        S->>C: sendSetTick(tick)
        C->>G: setTick{tick}
        G-->>C: onSuccess
    end
    Note over S,G: 用户停止录制
    S->>C: sendSetState(0)
    C->>G: setState{state:0}
    G-->>C: onSuccess
    C-->>S: onSuccess
    S->>D: requestSetView(HOME)
    D->>G: setView(HOME)
    G-->>D: onSuccess
    D-->>S: onSuccess
```

## H3 对接

### 关键调用

**无。** 会议记录场景在多个入口以机型判定拦截 H3，不会产生任何设备调用：

- `MinutesSpeechSpecFactory.isSupported()` 仅在 `DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` 时返回 `true`，否则为 `false`（见 [MinutesSpeechSpecFactory.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesSpeechSpecFactory.java)）。
- [MinutesActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesActivity.java) 的 `startRecording()`：`isSupported()` 为 `false` 时直接 `ToastUtil.toast(minutes_only_h6)` 并返回，不发起 `requestSetView`。
- [MinutesService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java) 的 `startRecording()`：`isSupported()` 为 `false` 时 `MinutesStore.onError(minutes_only_h6)` 并 `stopSelf()`。
- `MinutesService.shouldControlRemoteRecorder()` 要求 `isDeviceConnected() && isSupported()`，H3 下恒为 `false`，因此 `enterRemoteRecorder()`、`exitRemoteRecorder()` 中的 `requestSetView` 与 `MinutesExtClient` 调用都不会执行。
- `MinutesExtClient` 依赖 H6 运行时装配的 `FAAppTransport`：由 [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) 的 `onLinkConnected()` → `H6ClientProvider.installTransport(...)` 提供；[H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) 不安装该 transport，故 `getMinutesClient(...)` 在 H3 下拿不到客户端。

### 交互时序

无。H3 下不会进入任何会议记录设备交互；录音在打开语音会话、下发状态之前即被机型判定拦截。

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 场景支持 | 支持（`isSupported()` 为 `true`） | 不支持（提示 `minutes_only_h6` 并结束） |
| 远端视图 | `requestSetView(1002)` / `requestSetView(HOME)` | 无 |
| 业务协议客户端 | `MinutesExtClient`（app `1002` / `"recorder"`） | 无（H3 未装配 `FAAppTransport`，`getMinutesClient` 返回 `null`） |
| 录制状态下发 | `sendSetState`（`{"state":0/1}`） | 无 |
| 录制计时下发 | `sendSetTick`（`{"tick":N}`，每秒） | 无 |
| 音频采集 | 共享语音引擎 `TwinCaptureSpec(VNTwin.AUDIO_MODE_CONFERENCE, ...)` | 无（场景不启动） |

## 最小实现条件

要让本场景的设备交互跑通，最小条件为：

1. 设备已绑定且处于连接态：`DeviceManager.getInstance().isDeviceConnected()` 为 `true`。
2. 机型为 H6：`DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6`（`MinutesSpeechSpecFactory.isSupported()`）。
3. H6 连接建立时已装配 `FAAppTransport`（`H6ClientProvider.installTransport(...)`），据此 `getMinutesClient(...)` 取得 `MinutesExtClient`。
4. 进入远端记录器视图成功后才下发状态：`requestSetView(1002)` 成功后 `sendSetState(1)`；退出按 `sendSetState(0)` → `requestSetView(HOME)` 顺序收尾。
5. 计时从 `REMOTE_TICK_START_SECONDS = 1` 起、周期 `1000ms` 下发。

> 转写依赖网络（AZURE 引擎）与录音权限（`Manifest.permission.RECORD_AUDIO`），二者在进入前由 `MinutesActivity` 校验，但不属于设备交互，详见「实现参考」。

## 实现参考

> 以下为与设备交互无关的 App 内部实现，供参考。

| 类 | 角色 |
| --- | --- |
| [MinutesService.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesService.java) | 设备交互核心：`requestSetView` / `sendSetState` / `sendSetTick` 全部在此 |
| [MinutesActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesActivity.java) | 录音开关、机型判定与进入前的 `requestSetView(1002)` |
| [MinutesConstants.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesConstants.java) | `REMOTE_VIEW_ID = 1002`、`REMOTE_STATE_IDLE = 0`、`REMOTE_STATE_RECORDING = 1`、`REMOTE_TICK_START_SECONDS = 1` |
| [MinutesSpeechSpecFactory.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesSpeechSpecFactory.java) | `isSupported()` 机型门槛；`build()` 装配采集规格与转写节点 |
| [MinutesStore.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesStore.java) | 状态总线：`onStarting/onRecording/onTick/onIdle/onError`，与设备交互无关 |
| [MinutesRecorder.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/minutes/MinutesRecorder.java) | 音频保存与转写持久化 |
| [MinutesExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/minutes/MinutesExtClient.java) | H6 记录器协议客户端（`setState` / `setTick`） |
| [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) | `getMinutesClient` / `releaseMinutesClient` |
| [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | `requestSetView(viewId, cb)` 按机型分发 |
| [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) | 装配 `FAAppTransport`；连接时注册 `FloatairApp(1002, "recorder")` |
| [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) | H3 实现，不涉及记录器协议 |
| [RemoteViewCoordinator.java](../../../app/src/main/java/com/jueyuantech/glasses/scene/RemoteViewCoordinator.java) | 远端视图占用检测与切换（阻塞视图判定） |

其它与设备交互无关的细节（音频目录 `MinutesSessions`、PCM→WAV 转换、TXT 导出与分享、列表批量删除/重命名等）不在此展开。
