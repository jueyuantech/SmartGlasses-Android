[English](../../scenes/ota-glasses-direct.md) | **简体中文**

# 场景：手机直连眼镜升级眼镜固件（直连 OTA）

## 概述

本场景描述**手机与眼镜（H6）直接建立链路**、由手机把整包固件推送到眼镜并触发升级的完整流程。

- **适用机型 / 固件前提**：H6 眼镜，且**眼镜固件需为 2.0+** 才支持手机直连升级；配套集成 SDK 为 **VenusSDK v2.0.1**（`VenusSDK_v2.0.1-master_a9213cc_release.aar`）。
- **承载组件**：
  - 前台页：[`OtaForGlassesActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesActivity.java)
  - 业务 Service：[`OtaForGlassesService.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesService.java)
  - 状态存储：[`OtaForGlassesStore.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesStore.java)
- **相关文档**：其余升级方式见 [经眼镜盒升级眼镜固件](./ota-glasses-via-case.md)、[升级眼镜盒自身固件](./ota-case.md)；设备连接与 SDK 基础能力见 [设备能力-H6](../device-api-h6.md)。

## 与设备的联动

### 升级包如何传输

1. 页面按服务端下发的固件信息取「直连包」：`LatestFwInfoV2.getDirectPackage()`，用 `HttpRequestV1.downloadFirmware(params, dir, callback)` 下载到 `getExternalFilesDir("VenusOTATemp")`（`params` 为 `id` + `type`）。
2. 下载得到的是**未解压的原始升级包**，页面不做任何处理，直接把路径经 `EXTRA_PACKAGE_PATH` 交给 `OtaForGlassesService`。
3. Service 侧统一解压与校验（`preparePackage` → `extractAndBuildPreparedPackage`）：
   - 用 `SevenZFile` 解压到 `getFilesDir()/ota/direct/prepare/<时间戳>/`；
   - 在解压结果中定位三个组成部分：`payload.7z`、`payload.7z.sha256`、`payload.7z.sig`；
   - 读取 `.sha256` 期望值并计算 payload 的实际 SHA256，**不一致即失败**（`ota_direct_sha_mismatch`）。
4. Service 把 payload + sha256 + sig 组成整包 bundle，经 **OTA 数据通道（OtaChan）** 上传给设备，并等待设备回 `SEG_UPLOADED`（设备已完成 CRC/MD5/解压校验）确认。

### 用到的 SDK 能力 / 协议

- 链路与数据通道：`VNTwin`（`startOtaChan(device)` / `stopOtaChan()` / `getOtaChanState()` / `isOtaChanRunning()`），数据通道状态回调 `VNTwinOtaChanListener`。
- 升级指令协议：`SEG_PREPARE`、`START`、`REBOOT`、`QUERY`（设备阶段用 `VNTwin.OTA_STAGE_*` 表达，如 `OTA_STAGE_SEG_UPLOADED`）；boot2 相关用 `VNTwin.BOOT2_KIND_*`、`OtaBoot2Bundle`、`OtaPackageBundle`。
- 异常类型：`OtaPrepareBusyException`、`OtaNoMemException`、`OtaProtocolException`、`OtaRelayTimeoutException`、`OtaLinkUnavailableException`、`OtaFileOpenBusyException`。
- 状态查询：`DeviceManager`（`getBattery()`、`requestSystemStatus(...)` 拿 `VNSystemStatus`、`getDeviceConnectionStage()`、`isLinkHandshakeReady()`）。

### 设备 `stage` 流转示意

下面这张图反映 `OtaForGlassesService` 的实际处理：除主线 `stage` 推进外，还画出了会改变下一步动作的关键分支。

```mermaid
flowchart TD
    Idle["OTA_STAGE_IDLE (0)\n设备空闲"] -->|App: 上传整包| Upload["OTA_STAGE_SEG_UPLOAD (1)\n整包上传中"]
    Upload -->|QUERY: 轮询等待设备写入/校验| Uploaded["OTA_STAGE_SEG_UPLOADED (2)\n整包已接收"]
    Uploaded -->|App: START| Verifying["OTA_STAGE_SEG_VERIFYING (3)\n设备校验中"]
    Verifying -->|QUERY: 轮询等待设备推进| Upgrading["OTA_STAGE_SEG_UPGRADING (4)\n设备烧录中"]
    Upgrading -->|QUERY: 轮询等待设备推进| LapPending["OTA_STAGE_LAP_BTH_PENDING (5)\n阶段推进中"]
    LapPending -->|QUERY: 轮询等待设备推进| RapDone["OTA_STAGE_RAP_BTH_DONE (6)\n阶段推进中"]
    RapDone -->|QUERY: 轮询等待设备推进| Backing["OTA_STAGE_SEG_BACKING_UP (7)\n设备备份中"]
    Backing -->|QUERY: 轮询等待设备推进| CompletePending["OTA_STAGE_COMPLETE_PENDING (8)\n等待完成确认"]
    CompletePending -->|QUERY: 轮询等待设备完成| Complete["OTA_STAGE_COMPLETE (11)\n升级完成"]

    Uploaded -. START 返回 0x09 .-> Boot2["BOOT2_REQUIRED (0x09)\n回到 PREPARING"]
    Boot2 -->|App: boot2 会话| Boot2Refresh["boot2 刷写 + REBOOT + PREPARE 刷新复核"]
    Boot2Refresh -->|App: 重新上传主包| Reupload["复核通过\n重新上传主包"]
    Reupload -->|App: SEG_PREPARE/上传| Upload
    Boot2Refresh -. 复核未过 .-> Boot2Fail["结束本轮\nboot2 未生效"]

    Upgrading -. 特定机型/包型 .-> RapPending["OTA_STAGE_RAP_BTH_PENDING (12)\n等待 REBOOT 收尾"]
    RapPending -->|App: REBOOT| Reboot["发送 REBOOT\n等待断链与重连"]
    Reboot -->|QUERY: 轮询等待设备重启后续执行| CompletePending

    Idle -. QUERY/START 判定异常 .-> AbortRetry["OTA_STAGE_ABORT_NEED_RETRY (10)\n需要清场、重传或断电重启"]
    Verifying -. execBytesDone 300s 零推进 .-> Stalled["停滞分支\n退出执行窗"]
    Upgrading -. execBytesDone 300s 零推进 .-> Stalled
    Stalled -->|App: 重传文件| RetryUpload["建议重传文件"]
```

| `stage` | 典型含义 | 到下一状态靠什么推进 | `Service` 的处理方式 | 处理建议 |
| --- | --- | --- | --- | --- |
| `OTA_STAGE_IDLE (0)` | 设备空闲，没有可继续的升级记录 | **App 发起上传**；特殊核对场景下也可能归类为“无需升级” | 允许开始传输；若出现在 `START=0x01` 后的核对路径，且 `bundleLen=0`、`exec=0/0`，会归类为“已是最新版本” | 该组合按“无需升级”处理，不再补发 `START` |
| `OTA_STAGE_SEG_UPLOAD (1)` | 手机正在向设备传整包 | **QUERY 轮询等待设备写入/校验** | 处于上传后窗；上传异常时还会补一次 `QUERY`，若设备已是同包 `SEG_UPLOADED`，会按上传成功继续处理 | 保持轮询，待上传后窗结束后再判定是否重传 |
| `OTA_STAGE_SEG_UPLOADED (2)` | 设备已经收到整包，但尚未执行 | **App 发送 `START`** | 这是允许发送 `START` 的关键节点；若 `START=0x01` 后核对仍是 `stage=2`，Service 会自动重探一次 `START` | 同包场景继续升级，不执行清场 |
| `OTA_STAGE_SEG_VERIFYING (3)` | 设备正在校验整包 | **QUERY 轮询等待设备推进**；若停滞则改走 App 重传 | 正常持续轮询；若 `stage|exec|lastError` 连续 **300s** 不变，则进入停滞分支。`exec=0` 时先 `ABORT` 清残留记录；否则按“保现场停滞”退出执行窗 | 长时间零推进时，页面重试入口应优先选择重传文件 |
| `OTA_STAGE_SEG_UPGRADING (4)` | 设备正在执行烧录 | **QUERY 轮询等待设备推进**；若命中 `stage=12` 则改由 App 发 `REBOOT`；若停滞则改走 App 重传 | 与 `stage=3` 相同：正常轮询；若连续 **300s** 零推进，则交还“重推整包 / 停止升级”两条出路 | 不应将 `stage=4` 的长时间静止判定为成功 |
| `OTA_STAGE_LAP_BTH_PENDING (5)` | 左侧阶段推进中 | **QUERY 轮询等待设备推进** | 仍属于执行链上的可继续阶段，Service 继续轮询 | 继续轮询，不执行重传 |
| `OTA_STAGE_RAP_BTH_DONE (6)` | 右侧桥接阶段已到达完成点 | **QUERY 轮询等待设备推进** | Service 仍按“执行中”处理；该阶段执行量可能长时间不增长，不直接按失败判 | 页面展示不应将该状态标记为卡死 |
| `OTA_STAGE_SEG_BACKING_UP (7)` | 设备正在备份 | **QUERY 轮询等待设备推进** | 正常继续轮询；若命中备份腿自愈窗（`udataPending!=0 && udataPhase=2`），停滞阈值会从 **300s** 放宽到 **900s** | 备份阶段的停滞判定阈值高于 `stage=3/4` |
| `OTA_STAGE_COMPLETE_PENDING (8)` | 设备等待最终完成确认 | **QUERY 轮询等待设备完成** | 不能仅依据 `stage=8` 判定完成；Service 还会核验 `bundleLen` 必须等于本次主包，且 `execBytesTotal>0` | 页面文案宜使用“等待最终确认”，不直接标记为完成 |
| `OTA_STAGE_ABORT_NEED_RETRY (10)` | 设备要求重试，并带错误码分类信息 | 先 **QUERY / 错误码分类**，再决定是否由 **App 发 `ABORT`** 或 **App 重传** | 若连续 **288s** 无进展，Service 自动 `ABORT` 清记录并确认两次 `Idle`；另外还会按 `lastError` 分成“需人工处理 / 清记录后重传 / 自动 START 续烧”三类 | 应先读取 `otaFailureGuide`；常见处置为清场后重传 |
| `OTA_STAGE_COMPLETE (11)` | 设备已完成升级 | **App 做最终收尾**（进入 `FINALIZING`，补清记录） | 仍需通过“主包一致性校验”才能真正收尾；通过后进入 `FINALIZING`，再补一次 `ABORT` 清记录 | 仅当 `stage=11` 且主包一致时，页面标记为最终完成 |
| `OTA_STAGE_RAP_BTH_PENDING (12)` | 设备停在必须 `REBOOT` 的收尾点 | **App 发送 `REBOOT`**，之后再 **QUERY 轮询等待设备重启后续执行** | Service 会发送 `REBOOT`、等待断链与重连，再进收尾窗；若是混装包，此时只表示 **phase1** 完成，进度不能直接置 100% | 该状态不属于失败态，页面应提示“等待重启后续执行” |

### Service 关键分流规则

| 触发条件 | `Service` 的实际动作 | 对接时怎么理解 |
| --- | --- | --- |
| `START` 返回 `0x09 BOOT2_REQUIRED` | 不执行重复 `START`。处理流程为回到 `PREPARING`，依次执行 boot2 刷写、`REBOOT`、`PREPARE` 刷新复核；**复核通过后重新上传主包** | `BOOT2_REQUIRED` 表示当前主包记录不可直接续用，对接处理应按“补 boot2 后重新传输主包”执行 |
| `START` 返回 `0x01` | 等 **4s** 后 `QUERY` 再分流：`stage=10` 走错误码分类收尾，`stage=2` 自动重探一次 `START`，`stage=12` 转 `REBOOT` 收尾，`Idle(0)+bundleLen=0+exec=0/0` 按“已是最新版本”归类 | `0x01` 不按通用失败处理；需先完成二次核对，再决定续烧、收尾或无需升级 |
| `stage=3/4` 且 `execBytesDone` 长时间不变 | `stage|exec|lastError` 持续 **300s** 不变即触发停滞逻辑；若 `exec=0`，先 `ABORT` 清残留记录，成功后转入重传；若已有执行进度，则按“保现场停滞”退出执行窗 | 当前示例工程中，300s 零推进后转入重传逻辑；页面重试入口应优先选择重传文件 |
| `stage=12` | 先按 phase1 收尾展示，再发送 `REBOOT`；如果是混装包，会保留当前 phase1 百分比，等待设备重启后继续 phase2 | `stage=12` 表示“等待重启后续执行”，不属于完成态 |
| `stage=8/11` | 只有 `bundleLen` 等于本次上传主包，且 `execBytesTotal>0` 或执行量已满格，才允许认定主包完成 | `stage=8/11` 不能直接等价为完成，需结合主包一致性共同判定 |

### 0 推进时 App 该发什么指令

下表用于定义 **0 推进 / 长时间不变** 分支下的 App 后续指令。

| 触发条件 | Service 内部先做什么 | App 下一步应发的指令 | 说明 |
| --- | --- | --- | --- |
| `stage=3/4`，且 `execBytesDone=0` 连续 **300s** 不变 | Service 先调用内部 `ABORT` 清设备侧残留记录，并等待连续两次 `Idle(0)`；随后置 `FAILED`，写入 `otaFailureGuide`（死会话已清场） | **重传文件**：`ACTION_OTA_TRANSFER_EXTERNAL`，并带 `EXTRA_PACKAGE_PATH` | 该分支表示上一轮会话残留，且设备侧记录已清除；此时不发送 `ACTION_OTA_START_DIRECT` |
| `stage=3/4`，且 `execBytesDone>0` 连续 **300s** 不变 | Service 不强行销毁现场，只是抛出 `OtaExecStalledException`，置 `FAILED`，写入“保现场停滞”指引 | **优先重传文件**：`ACTION_OTA_TRANSFER_EXTERNAL`，并带 `EXTRA_PACKAGE_PATH` | 页面按钮在存在 `otaFailureGuide` 时会进入重传入口；这是当前示例工程的默认处理 |
| `stage=10` 连续 **288s** 无进展，或被分类为“清记录后重传” | Service 自动 `ABORT` 清记录，确认回到 `Idle` 后置 `FAILED`，写入 `otaFailureGuide` | **重传文件**：`ACTION_OTA_TRANSFER_EXTERNAL`，并带 `EXTRA_PACKAGE_PATH` | `stage=10` 的主要处置为重传；App 无需额外补发 `ABORT` |
| `START=0x01`，4s 后 `QUERY` 仍为 `stage=2` | Service 会在内部自动再探一次 `START` | **此时 App 不需要额外发指令** | 该分支由 Service 自动续烧，App 无需补发第二次 `START` |
| `stage=12`（`RAP_BTH_PENDING`） | Service 内部发送 `REBOOT`，等待断链与重连，再进收尾窗 | **此时 App 不需要额外发指令** | 页面仅需展示“等待重启后续执行”，不进入重传路径 |
| `FAILED` 且**没有** `otaFailureGuide`，同时 `otaUploadCompleted=true` | 这通常是“升级未确认”，而不是“传输要重来” | **仅重试升级**：`ACTION_OTA_START_DIRECT` | 这是少数应该继续 `START` 的失败态；页面按钮逻辑也是按这个分流 |

### 电量与状态检查

传输 / 升级入口前做**双重电量核对**：

- **眼镜电量 ≥ 70%**（`MIN_GLASSES_BATTERY_FOR_OTA = 70`）；优先取 `DeviceManager.getBattery()` 缓存，读到未知（`-1`）时通过 `requestSystemStatus` 异步刷新一次，超时 `BATTERY_READ_TIMEOUT_MS = 10_000L` 按「读取失败」处理并阻断，**无充电豁免**。
- **手机电量 ≥ 30%**（`MIN_PHONE_BATTERY_FOR_OTA = 30`），通过 `ACTION_BATTERY_CHANGED` 广播读取。

## 静默传输说明

静默传输指：用户未主动进入升级页时，App 在后台**提前完成升级包的获取与传输**（下载整包 → 传到设备并写入），使设备侧具备「待升级」条件，从而缩短用户正式点「升级」后的等待时间。**它默认关闭，不属于主流程。**

- **默认关闭**：由开关 `FirmwareUpdateNoticeManager.isSilentOtaEnabled()` 控制，键名 `fw_update_silent_ota_enabled`，默认值 `false`（`MmkvUtil.decode(..., false)`）。未开启时不进入静默传输，前台手动升级流程不受影响。
- **触发路径**：固件检测侧（`FirmwareUpdateNoticeManager` 的 12h 检测节奏）确认有新版本且开关开启后，向 `OtaForGlassesService` 下发 `ACTION_SILENT_PREPARE`（携带 `EXTRA_FW_INFO_JSON`）；Service 在 `onStartCommand` 中二次判开关，未开启则直接忽略并记日志。
- **静默执行**：`handleSilentPrepare` 解析固件信息 → 手机 / 眼镜电量门控（手机 ≥ `MIN_PHONE_BATTERY_FOR_OTA = 30`、眼镜 ≥ `MIN_GLASSES_BATTERY_FOR_OTA = 70`）→ 置 `DIRECT_PHASE_DOWNLOADING` 下载整包（等待超时 5 分钟）→ 复用传输逻辑把包传到设备；全程静默，出错不弹提示，仅写日志。
- **完成后**：若落到 `DIRECT_PHASE_TRANSFER_DONE` / `ALREADY_LATEST`，经 `verifyAndMarkSilentReady()` 复核「云端最新 == 已暂存版本」通过后置「静默就绪」（`OtaForGlassesStore.markSilentReady`），首页据此弹「新版本已就绪、可直接升级」，用户点「去升级」可跳过前两步；未完成则复位静默态并撤销前台通知，不留残余。
- **取消**：`ACTION_SILENT_CANCEL` 仅在有在途静默任务时生效——打断下载、`abortAndWaitIdle()` 清设备侧记录、复位静默状态并撤销前台通知；**静默已就绪（待升级）时忽略取消，保护就绪结果**。
- **适用场景与注意事项**：
  - 适用于用户对「后台预取升级包」不敏感、希望正式升级更快的场景；需权衡后台流量与电量消耗。
  - 静默为云端业务路径：触发时复位本地调试标记，并清除该设备历史残留的未收尾记录，避免与「升级未完成」恢复框互相干扰。
  - 不达标（电量不足 / 无直连包 / 目录异常）时按 12h 节奏等下次检测；仅「电量尚未上报」这类瞬时未就绪走短窗口（约 2 分钟）重试。

## OTA 过程中 App 异常退出后的状态检测与恢复

为提升升级连续性，App 在 OTA 过程中异常退出（进程被杀 / 页面退出 / 断连）后，重新进入时会**探测设备侧未收尾会话并引导继续**。

- **持久化标记**：进入传输 / 升级时 Service 通过 `OtaForGlassesStore.markUpgradePending(sn)` 登记「未收尾升级」（含目标版本、包路径）；正常收尾或设备已空闲时清除（`clearUpgradePending` / `discardPendingUpgrade`）。
- **探测入口**：首页在链路与登录就绪、且本地存在未收尾记录时发送 `ACTION_PROBE_RESUME`（`HomeActivity`，每次仅发一次）。
- **Service 探测规则**（`handleProbeResume`，判据从严）：
  - 若本次升级会话仍在推进（`isDirectSessionActive()`），跳过探测，避免与流程自身争抢指令通道。
  - 链路未握手则等待至 `DeviceConnectionStage.HANDSHAKE_READY`，超时 `CONNECT_TIMEOUT_MS = 25_000L`。
  - 版本一致性核对：云端最新直连版本须与登记的目标版本一致，否则清除未收尾记录；云端无有效响应时保守保留、等下次探测。
  - `QUERY` 无有效回帧（`tryQueryOtaOnce()` 返回 `null`）时不作判定、保留记录；`QUERY` 明确回报 `OTA_STAGE_IDLE (0)` 说明设备已空闲，清除本地记录。
  - **传输类阶段（`SEG_UPLOAD (1)` / `SEG_UPLOADED (2)`）不弹「升级未完成」框**——其含义为「传输已完成、待升级」，App 异常断连重连后常回落到该阶段，弹框会让用户莫名；此时仅保留升级入口 / 红点。
  - 确认存在未收尾会话（执行类阶段）时 `store.setResumeDetected(pendingPackagePath)`，首页据此弹「升级未完成、是否继续」框，点「继续」经 `OtaForGlassesActivity.buildResumeIntent(...)` 带 `EXTRA_RESUME_UPGRADE` 进入固件页继续。
- **页面配合**：从恢复弹窗进入时（`mResumeEntry`），页面在 `onResume` 发 `ACTION_DETACH_NOTIFICATION` 撤掉静默阶段遗留的前台通知；在途干活态由 Service 判断保留通知。
- **静态包路径作为备用来源**：静默就绪时已把原始包路径保存到本地（`markSilentReady(sn, version, stagedPath)`），进程重启后内存态包路径丢失时据此重新发起升级（`resolveBoot2RestartPackagePath` 也会回退引用该路径）。

## 关键类与调用链

```
OtaForGlassesActivity（前台页 / 步骤条 / 电量门控）
        │  startForegroundService + Action
        ▼
OtaForGlassesService（业务状态机 / 解压校验 / 上传 / 升级编排 / 轮询）
        │  读写快照（单例，合并通知）
        ▼
OtaForGlassesStore（Snapshot + Listener，向页面广播）
```

- 前台入口 → Service：`ACTION_OTA_TRANSFER_EXTERNAL`（附 `EXTRA_PACKAGE_PATH`，本地调试入口另带 `EXTRA_LOCAL_PACKAGE`）触发「传输」；`ACTION_OTA_START_DIRECT` 触发「升级」；`ACTION_REFRESH_STATUS` 刷新运行态；`ACTION_STOP_POLLING` 停止执行窗轮询；`ACTION_PROBE_RESUME` 探测未收尾会话（首页发起）；`ACTION_DETACH_NOTIFICATION` 撤前台通知（非在途阶段生效）。
- 静默传输 → Service：`ACTION_SILENT_PREPARE`（附 `EXTRA_FW_INFO_JSON`）后台预取并传输；`ACTION_SILENT_CANCEL` 取消在途静默任务。二者均需静默开关开启（`isSilentOtaEnabled()`，默认关闭）。
- Service → 页面：经 `OtaForGlassesStore` 单例 + `Listener.onSnapshotChanged(Snapshot)`，页面在 `onResume` 注册、`onPause` 注销，并按 `snapshot.directPhase` 渲染。

## 关键流程

1. **下载**：页面点「下载」→ `downloadFirmware()` → 进度回调驱动 UI；下载完成后进入 `TRANSFER_READY`（本地已有整包、待传输）。
2. **传输（含设备准备）**：点「开始传输」→ 电量门控通过 → `ACTION_OTA_TRANSFER_EXTERNAL`：
   - Service 先置 `DIRECT_PHASE_PREPARING`，执行 `ensureDirectUpgradeLink()`、`resolveDirectPackage()`、会话前置核对；
   - **boot2 前置校验 / boot2 刷写**未完成前不进入主包传输；
   - 准备确证后才置 `DIRECT_PHASE_TRANSFERRING`，上传整包；设备回 `SEG_UPLOADED` 后置 `DIRECT_PHASE_TRANSFER_DONE`。
   - 若设备回 `SEG_PREPARE SKIP`（已持有相同整包）或 START 被拒 `0x01` 后核对为空 → 按「已是较新版本」结束，置 `DIRECT_PHASE_ALREADY_LATEST`（**不按失败处理，也不再发 START**）。
3. **升级**：点「开始升级」→ 电量门控通过 → `ACTION_OTA_START_DIRECT`：
   - 置 `DIRECT_PHASE_UPGRADING`，执行 `START`；若返回 `0x09 BOOT2_REQUIRED`，自动执行 boot2 前置刷写后重试（期间回到 `PREPARING` 呈现「准备中」）；
   - START 成功后由 Service 在执行窗**每 2s 发一次 `QUERY`** 轮询阶段（`stagePolling`）；
   - 完成后做 `REBOOT` 复核与收尾，进入过渡态 `DIRECT_PHASE_FINALIZING`（清除设备侧升级记录、确认设备回到空闲），最终置 `DIRECT_PHASE_DONE`。
4. **失败与重试**：
   - Service 把失败置为 `DIRECT_PHASE_FAILED`，并可写入 `otaFailureGuide`（如 `0x84 NO_MEM` 引导**断电重启**、`stage=10` 自动清空设备侧记录后引导同包重推）；
   - 页面「失败」态仍可点按钮重试：携带处置指引或传输未完成 → 从**传输**（`ACTION_OTA_TRANSFER_EXTERNAL`）重来；传输已完成仅升级未确认 → 仅**重试升级**（`ACTION_OTA_START_DIRECT`）。
   - 执行窗轮询阶段页面提供「停止升级」入口（`ACTION_STOP_POLLING`），停止后按「升级未确认」收尾，可重试。
5. **进度回调**：传输 / 升级百分比写入 `snapshot.otaUploadProgress`（0–100），经 Store 合并通知（`NOTIFY_COALESCE_MS = 100L`）刷新页面进度条与步进条。

### boot2 与后续主包流程衔接

`START` 返回 `0x09 BOOT2_REQUIRED` 时，设备已清掉主包记录，故 Service 一律按「新的整包升级轮次」重启，避免沿用已作废的上传快照造成重复操作：

1. `runBoot2FullSession()` 完成 boot2 刷写 + `REBOOT` + 链路重连与复核（`START` 回 `0x03 ALL_SKIP` 视为幂等通过，不算失败）。
2. `restartMainUpgradeAfterBoot2(preservedSilentReadyPath)`：
   - `resolveBoot2RestartPackagePath(...)` 解析可重建的原始包路径（优先本次输入包 → 未收尾记录包 → 静默就绪保存路径 → silent-ready）；
   - `markUpgradePending(restartPackagePath)` 把未收尾记录改指向可重建的原始包；
   - `resetMainPackageStateForBoot2Restart()` 丢弃旧的主包运行态（`clearPreparedPackage`、`cachedUploadedBundleBytes = -1`、`markPendingBundleBytes 0`）；
   - 重新 `prepare` 并**整包重传**，随后再发 `START`。
3. 上传前另有 `ensureBoot2ReadyBeforeUpload()` 前置校验（入口只读探测拦盲发 PREPARE → PREPARE 无回帧 / `READ_FAIL` 中止 → `NOT_CHECKED` 重探一次 → `VENDOR_DORA` 链式 boot2 刷写 → 刷写后重 PREPARE 复核），未通过不进入主包传输。

### 已知问题与自愈（与对接相关）

| 现象 | 修复实现（源码） | 对接影响 |
| --- | --- | --- |
| 重传卡在「传输中 0%」 | `closeStaleRemoteFileSession()`：进程被「最近任务」划掉导致设备侧残留半开 FILE 会话时，补发 `VNTwin.closeRemoteFile(FILE_UPLOAD_SESSION_ID = 0)` 清场；必要时 `restartOtaChanForCleanRetransmit()` 冷重启 OTA 数据通道 | 重传前无需 App 额外干预，Service 自愈；对接侧不要因进度长时间停在 0% 就直接判失败 |
| 卡在 100% | `restoreUploadedBundleBytesIfNeeded()` 从持久化记录恢复本次上传主包体积（`registerUploadedBundleBytes` 写入本地），供 `isMainPackageSettled` 判完成 | 100% 后仍以 `stage` + 主包一致性共同判定完成，不以进度等于 100 即视为完成 |
| 回帧异常误判失败 | `START` 的 `-1`（无有效回帧）与 `0x01` 同样按「结果未知」处理，进入二次核对，不直接判失败 | `0x01` / `-1` 均非终态失败，需完成核对再决定续烧、收尾或重传 |
| 通知栏残留 | `detachForegroundNotification()` 同时撤销 `FOREGROUND_ID = 10088` 与 `RESULT_NOTIFICATION_ID = 10089`；成功终态不再挂通知；`ACTION_DETACH_NOTIFICATION` 仅在非在途阶段撤通知 | 对接方无需自行清理通知；恢复入口进入页面由 Service 决定是否保留通知 |
| 入口上下文丢失 | 传输入口用 `EXTRA_LOCAL_PACKAGE` 标记本地调试包（`localMode`）；恢复入口用 `EXTRA_RESUME_UPGRADE`（`mResumeEntry`）；静默入口复位本地标记 | 构造 Intent 时按入口正确带 `EXTRA_PACKAGE_PATH` / `EXTRA_LOCAL_PACKAGE` / `EXTRA_FW_INFO_JSON` 等 extra，避免上下文错乱 |

## 关键参数与配置

| 参数项 | 值（源码） | 说明 |
| --- | --- | --- |
| 升级包下载目录 | `getExternalFilesDir("VenusOTATemp")` | 页面下载原始整包（`OtaForGlassesActivity`）；`MyApplication` 亦预建 `VenusOTA` 外部目录 |
| 解压工作目录 | `getFilesDir()/ota/direct/prepare/<时间戳>` | Service 解压与 sha256 校验（`OtaForGlassesService`） |
| 整包组成 | `payload.7z` / `payload.7z.sha256` / `payload.7z.sig` | 缺任一即失败 |
| 眼镜电量下限 | `MIN_GLASSES_BATTERY_FOR_OTA = 70` | 单位 % |
| 手机电量下限 | `MIN_PHONE_BATTERY_FOR_OTA = 30` | 单位 % |
| 电量刷新超时 | `BATTERY_READ_TIMEOUT_MS = 10_000L` | 眼镜电量未知时异步刷新 |
| 直连流程阶段 | `DIRECT_PHASE_IDLE`(0) / `TRANSFERRING`(1) / `TRANSFER_DONE`(2) / `UPGRADING`(3) / `DONE`(4) / `FAILED`(5) / `ALREADY_LATEST`(6) / `FINALIZING`(7) / `PREPARING`(8) / `DOWNLOADING`(9) | `OtaForGlassesStore` 常量 |
| 会话来源 | `SESSION_ORIGIN_NONE`(0) / `STAGED`(1) / `FULL`(2) | `OtaForGlassesStore` 常量 |
| 轮询节拍 | `STAGE_POLL_INTERVAL_MS = 2_000L` | 每 2s 一次 `QUERY` |
| 链路/握手超时 | `CONNECT_TIMEOUT_MS = 25_000L` | 恢复探测等 `HANDSHAKE_READY` 的最长等待 |
| 上传确认窗口 | `UPLOAD_STAGE_WINDOW_MS = 150L * STAGE_POLL_INTERVAL_MS` | 等 `SEG_UPLOADED`，约 300s |
| 执行窗口 | `EXEC_WINDOW_MS = 1_380L * STAGE_POLL_INTERVAL_MS` | START 后等设备烧录，约 2760s |
| 通知通道 / 前台 ID | `h6_direct_ota_channel` / `FOREGROUND_ID = 10088` | `foregroundServiceType="connectedDevice"` |
| 结果通知通道 / ID | `h6_direct_ota_result_channel` / `RESULT_NOTIFICATION_ID = 10089` | 失败结果通知；终态收尾时一并撤销 |
| 静默开关 | `KEY_SILENT_OTA_ENABLED = "fw_update_silent_ota_enabled"`（默认 `false`） | `FirmwareUpdateNoticeManager.isSilentOtaEnabled()` |

## 注意事项与限制

- **电量门槛不可绕过**：眼镜 < 70% 或手机 < 30% 一律拦截；眼镜电量读取失败（含超时）同样拦截，不做充电豁免。
- **传输 / 升级进行中勿退出页面**：`DIRECT_STATE_PREPARING / TRANSFERRING / UPGRADING / FINALIZING` 下返回键会二次确认；`FINALIZING` 是「升级完成」前的过渡态，退出可能影响设备侧记录清除。
- **升级包只在同一次页面会话内复用**：离开页面即可能丢弃（`clearPreparedPackage`），避免下次进入（可能已检测到新版本）沿用旧包跳过下载。
- **OTA 数据通道必须显式释放**：进入终态（完成 / 已是较新 / 失败）时 Service 调 `releaseOtaChan()`；该信道未释放会阻塞后续语音类业务的音频采集。
- **已是最新版本不算失败**：`SEG_PREPARE SKIP` / START 被 `0x01` 拒绝且无包可升时，页面按「已是较新版本」呈现，不提供重复重试。
- **右耳数据区损坏软提示**：入口预检窗发现 `rap_fs_mount` 异常时，页面每会话至多提示一次「损坏需重烧」。
- **静默传输默认关闭**：`isSilentOtaEnabled()` 默认 `false`，未开启时不会后台预取；对接与测试若需验证静默，须显式打开该开关。
- **异常退出恢复依赖持久化标记**：恢复探测以 `OtaForGlassesStore.isUpgradePending(sn)` 为准；比对云端版本一致 + `QUERY` 非空闲才提示继续，传输类阶段不弹框。若本地无未收尾记录则不探测、不弹框。
- 直连升级仅支持 H6，H3 不支持。
- 该 Service 为前台服务且 `START_STICKY`，销毁时 `markIdle` 会复位流程阶段，避免下次进入展示上一次终态。

## 相关文件

- [`OtaForGlassesActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesActivity.java)
- [`OtaForGlassesService.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesService.java)
- [`OtaForGlassesStore.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesStore.java)
- [`OtaUploadResult.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaUploadResult.java)
- [`LatestFwInfoV2.java`](../../../app/src/main/java/com/jueyuantech/glasses/net/bean/v2/LatestFwInfoV2.java)、[`LatestFwRspV2.java`](../../../app/src/main/java/com/jueyuantech/glasses/net/bean/v2/LatestFwRspV2.java)
- [`FirmwareUpdateNoticeManager.java`](../../../app/src/main/java/com/jueyuantech/glasses/FirmwareUpdateNoticeManager.java)
- [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml)（`OtaForGlassesService`：`foregroundServiceType="connectedDevice"`）
