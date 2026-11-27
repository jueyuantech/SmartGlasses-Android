[English](../../scenes/ota-case.md) | **简体中文**

# 场景：升级眼镜盒自身固件（眼镜盒自升级 self_ota）

## 概述

本场景描述**手机连接 H6 眼镜盒并把固件写入眼镜盒本体、由眼镜盒执行自升级（self_ota）**的升级方式，支持**一键全自动升级**（复用已就绪连接），服务于「升级眼镜盒」而非「升级眼镜」。

- **适用机型 / 固件前提**：H6 眼镜盒；手机与眼镜盒走 **BLE GATT** 连接。眼镜盒固件包可为 `zip`（自动解包出主 bin）或直接为 `.bin`。
- **说明**：本升级方式不走 VenusSDK 的 OTA 指令通道。
- **承载组件**：
  - 业务 Service：[`OtaForCaseService.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseService.java)
  - 状态存储：[`OtaForCaseStore.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseStore.java)
  - BLE 客户端（复用）：[`CaseBleGattClient.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
  - 调试页：[`OtaForCaseTestActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseTestActivity.java)
- **相关文档**：其余升级方式见 [手机直连眼镜升级眼镜固件](./ota-glasses-direct.md)、[经眼镜盒升级眼镜固件](./ota-glasses-via-case.md)；设备连接与 SDK 基础能力见 [设备能力-H6](../device-api-h6.md)。

## 与设备的联动

### 升级包如何传输

1. 固件来源（`resolveFirmwareSourceFile`）：优先使用 `EXTRA_FIRMWARE_PATH` 指定的本地文件；未指定时从 `assets` 取 `.zip`（缺省名 `ASSET_FILE_NAME = "h6_case_main_v1.01_3cde573_20260829_split_bin.zip"`），并拷贝到 `getFilesDir()/box_self_ota`。
2. 目标 bin 解析（`resolveTargetBin`）：若源文件本身是 `.bin` 直接用；若是 `.zip`，用 `ZipInputStream` 从包中取出目标 bin（`pickTargetBinName`）写到工作目录，取不到即失败。
3. Service 用 `cmd=upload / action=start / format=bin` 开启上传会话，按协商 MTU 分包（`buildPacket`）写入 BLE `DATA` 特征（write-no-response），每 `UPLOAD_ACK_EVERY = 8` 包等一次 ack，最后等 `upload complete`。
4. 上传完成后下发 `cmd=self_ota / action=start`，眼镜盒开始自升级；`self_ota` 事件回传进度（`start` / `progress`），终态为 `done` / `rebooting` / `failed`。

### 用到的能力 / 协议

- BLE 通信复用 [`CaseBleGattClient`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)（服务 / 命令 / 事件 / 数据四特征与「经眼镜盒升级眼镜固件」一致，见 [该文档](./ota-glasses-via-case.md)）。
- JSON 命令（经 `CMD` 写、`EVT` 通知回传）：
  - `cmd=status`：`action=version`（`box_fw_version` / `project_name` / `idf_version`）、`action=box`（电量/充电/状态）、`action=nand`。
  - `cmd=upload`：`action=query/start/pause/abort` 等。
  - `cmd=self_ota`：`action=start/status`，事件 `event=self_ota`（`state=start/progress/done|rebooting|failed`）。
- 版本判定（`checkFirmwareUpToDate`）：分别提取盒子当前 `box_fw_version` 与待上传固件名的**版本号核心**（如 `1.01-2`），二者相等即判定「已是最新」，阻止上传；任一端取不到版本号则不拦截。

### 电量与状态检查

- 连接后先查询 `status/version`、`status/box`、`self_ota/status`，其中 `self_ota/status` 的 `active` 用于判断**眼镜盒是否已有自升级在进行**——若为 true 则直接失败退出，等待其结束。
- 一键全自动会先做**版本核对**与**自升级占用检查**，二者通过才继续上传。

## 关键类与调用链

```
OtaForCaseTestActivity（调试页：连接 / 查询 / 上传 / self_ota / 一键全自动）
        │  startForegroundService + Action（可带 address/name/path）
        ▼
OtaForCaseService（会话编排：连接 → 查询 → 版本核对 → bin 上传 → self_ota 启动 → 等终态）
        │  JSON 命令写入 / EVT 通知回调
        ▼
CaseBleGattClient（BLE GATT：CMD 写 / EVT 通知 / DATA 上传）
        │  写快照
        ▼
OtaForCaseStore（Snapshot + Listener，向页面广播）
```

- 页面 → Service：`ACTION_CONNECT` / `ACTION_DISCONNECT` / `ACTION_QUERY_STATUS` / `ACTION_UPLOAD_QUERY` / `ACTION_UPLOAD_START` / `ACTION_UPLOAD_PAUSE` / `ACTION_UPLOAD_STOP` / `ACTION_UPLOAD_RESUME_MEM` / `ACTION_UPLOAD_RESUME_QUERY` / `ACTION_SELF_OTA_STATUS` / `ACTION_SELF_OTA_START` / `ACTION_RUN_ALL`。
- Service → 页面：经 `OtaForCaseStore` 单例 + `Listener.onSnapshotChanged(Snapshot)` 广播（含 `stage` / `selfOtaState` / `selfOtaWritten` / `selfOtaTotal` / 上传进度 / `logsText`）。

## 关键流程

一键全自动（`ACTION_RUN_ALL` → `handleRunAll`）依次执行：

1. **准备**：解析固件源文件（`resolveFirmwareSourceFile`）→ `beginSession` 建会话。
2. **连接**：`connectAndAwaitReady` —— **优先复用已就绪的同设备 GATT 连接**（避免盒子的单连接冲突导致 CCCD 写入失败）；换设备或连接不可用时先关旧连接再新建。
3. **查询**：`queryVersionOnly` → `queryBoxOnly` → `querySelfOtaStatusOnly`；若 `self_ota` 已 active 则报错退出。
4. **版本核对**：`checkFirmwareUpToDate`，已是最新则报错退出（不重复升级）。
5. **上传 bin**：`resolveTargetBin` → `startBinUpload(size, false)`（`format=bin`）→ `uploadFile(bin, 0, 0)` → `waitForUploadComplete`。
6. **启动自升级**：`startSelfOta`（`cmd=self_ota / action=start`）→ `waitForSelfOtaTerminal`（终态 `done` / `rebooting` / `failed`）。
7. **收尾**：成功后 `setCompleted`（眼镜盒将重启）。

手动分步（调试页）除上述动作外，还提供上传暂停 / 恢复（内存 offset 续传 `ACTION_UPLOAD_RESUME_MEM`、查询续传 `ACTION_UPLOAD_RESUME_QUERY`）、上传停止、单查 self_ota 状态等。

失败与重试：`self_ota` 终态为 `failed` 或命令超时即 `setError`；进入「失败」再由用户重新触发（一键全自动可整体重跑）。

## 状态流转与指令分工

这条升级方式没有 `OtaByCaseActivity` 那样的页面状态机。开发时主要关注三组字段：

- `OtaForCaseStore.Snapshot.stage`：当前大阶段（`Preparing` / `Connecting` / `Connected` / `Completed` / `Error`）
- `uploadSubState`：上传子阶段（`starting` / `running` / `paused` / `resume-memory` / `resume-query` / `complete` / `stopped` / `error`）
- `selfOtaState`：盒端 `self_ota` 事件状态（`start` / `progress` / `done` / `rebooting` / `failed`）

```mermaid
flowchart TD
    Preparing["stage=Preparing\n固件源已解析"] -->|App: ACTION_CONNECT 或 ACTION_RUN_ALL| Connecting["stage=Connecting\n连接眼镜盒"]
    Connecting -->|QUERY/EVT: 等待 GATT ready| Connected["stage=Connected\n可查询/可上传"]
    Connected -->|App: ACTION_QUERY_STATUS| Querying["查询版本/盒电量/self_ota 占用"]
    Querying -->|QUERY: 等待返回| Ready["stage=Connected\n允许继续"]

    Ready -->|App: ACTION_UPLOAD_START| Uploading["uploadSubState=starting/running\n上传 bin"]
    Uploading -->|QUERY/EVT: upload ack/complete| Uploaded["uploadSubState=complete\nbin 已到盒端"]
    Uploaded -->|App: ACTION_SELF_OTA_START| SelfOta["selfOtaState=start/progress\n盒端自升级中"]
    SelfOta -->|EVT: done/rebooting| Completed["stage=Completed\n盒子将重启"]

    Uploading -. App: ACTION_UPLOAD_PAUSE .-> Paused["uploadSubState=paused\n本地暂停"]
    Paused -->|App: ACTION_UPLOAD_RESUME_MEM| Uploading
    Paused -->|App: ACTION_UPLOAD_RESUME_QUERY| Uploading
    Uploading -. App: ACTION_UPLOAD_STOP .-> Stopped["uploadSubState=stopped\n已发送 abort"]

    Querying -. self_ota already active / 已是最新 / 查询失败 .-> Failed["Error / 失败"]
    Uploading -. upload error .-> Failed
    SelfOta -. self_ota failed / timeout .-> Failed
```

| 观测点 | 典型含义 | 到下一状态靠什么推进 | App / Service 的实际动作 | 处理建议 |
| --- | --- | --- | --- | --- |
| `stage=Preparing` | 已解析固件源文件，必要时已从 zip 提取目标 bin | **App 发 `ACTION_CONNECT` 或 `ACTION_RUN_ALL`** | Service 建前台会话、准备工作目录与待升级文件 | 一键全自动与手动分步均从该阶段开始 |
| `stage=Connecting` | 正在连接眼镜盒 | **等待 GATT ready 事件** | Service 连接 BLE；若是同一设备且连接仍就绪，会直接复用旧连接 | 该升级方式支持连接复用 |
| `stage=Connected` | 已连接，允许查询状态或开始上传 | **App 发查询 / 上传 / self_ota 指令** | 页面或调试页可发 `ACTION_QUERY_STATUS`、`ACTION_UPLOAD_START`、`ACTION_SELF_OTA_START`、`ACTION_RUN_ALL` | 需结合 `uploadSubState` 与 `selfOtaState` 联合判定 |
| `ACTION_QUERY_STATUS` 对应的查询阶段 | 读取版本、盒电量、`self_ota` 是否已占用 | **等待查询返回** | Service 依次查 `status/version`、`status/box`、`self_ota/status` | 若 `selfOtaActive=true`，本轮直接退出 |
| `uploadSubState=starting / running` | 手机向眼镜盒上传 bin | **等待 upload ack / complete 事件**；暂停 / 停止 / 续传由 **App 发指令** | Service 分包写 `DATA`，每 8 包等一次 ack | 上传阶段不发送 `ACTION_SELF_OTA_START` |
| `uploadSubState=paused` | 上传被 App 本地暂停 | **App 发续传指令** | `ACTION_UPLOAD_PAUSE` 仅停止本地上传线程，不向盒端发送 pause 命令；盒端保留已收数据 | 该状态表示本地暂停，不表示盒端暂停 |
| `uploadSubState=complete` | 盒端已收到完整 bin | **App 发 `ACTION_SELF_OTA_START`**；或 `ACTION_RUN_ALL` 自动继续 | Service 记录“ready for self_ota start” | 上传完成后仍需显式启动自升级 |
| `selfOtaState=start / progress` | 盒端正在执行自升级 | **等待 `self_ota` 事件自动推进** | Service 持续接收 `written/total/target` 进度，直到 `done` / `rebooting` / `failed` | 自升级阶段不再操作上传相关 action |
| `selfOtaState=done / rebooting` | 盒端自升级完成，准备或正在重启 | **等待盒端自行重启** | Service 置 `Completed` 并提示盒子将重启 | `rebooting` 按成功终态处理 |
| `Error / 失败` | 查询失败、版本拦截、上传失败或 `self_ota failed` | **App 重新发正确的起始指令** | Service 无内建恢复流程，会保留错误日志与断点信息 | 重试通过显式操作触发，不依赖后台恢复逻辑 |

### 失败 / 卡点时 App 该发什么指令

| 卡点 / 失败条件 | Service / 页面内部先做什么 | App 下一步应发的指令 | 说明 |
| --- | --- | --- | --- |
| `ACTION_UPLOAD_PAUSE` 后，BLE 未断开且本地有有效断点 | Service 仅保存 `uploadNextOffset/uploadNextSeq` 并退出当前上传线程 | `ACTION_UPLOAD_RESUME_MEM` | 该分支适用于同一次连接内的主动暂停 |
| 上传中断后需要以盒端状态为准续传 | Service 先 `upload query(format=bin)` 读取盒端 `next_offset`，再带 `resume=true` 重开上传 | `ACTION_UPLOAD_RESUME_QUERY` | 该分支适用于断连重连或不采用本地断点的场景 |
| `upload query` 返回 `next_offset=0` | Service 会直接报错，说明盒端没有可复用的已收数据 | `ACTION_UPLOAD_START` | 此时从头开始上传 |
| 用户放弃当前上传会话 | Service 发送 `upload abort` 给盒端清理当前上传状态 | `ACTION_UPLOAD_STOP` | 停止后如需继续，通常重新执行 `ACTION_UPLOAD_START` |
| `uploadSubState=complete`，但还没开始盒端自升级 | Service 只会停在“ready for self_ota start” | `ACTION_SELF_OTA_START` | 上传完成不等于升级开始，自升级仍需显式触发 |
| `self_ota failed` 或 `SELF_OTA_TIMEOUT_MS=15min` 超时 | Service 置错并结束本轮 | 通常从 `ACTION_RUN_ALL` 或 `ACTION_UPLOAD_START` 重新开始 | 当前实现不提供“self_ota 就地继续”指令 |
| `ACTION_QUERY_STATUS` 发现 `selfOtaActive=true` | Service 直接报错退出，避免抢占盒端已有自升级 | **此时 App 不应再发上传 / self_ota 指令** | 需等待盒端已有自升级结束后再开始下一轮 |

## 关键参数与配置

| 参数项 | 值（源码） | 说明 |
| --- | --- | --- |
| 缺省固件资源名 | `ASSET_FILE_NAME = "h6_case_main_v1.01_3cde573_20260829_split_bin.zip"` | `assets` 下 |
| 工作目录 | `getFilesDir()/box_self_ota` | 资源拷贝 / 解包 bin |
| 上传格式 | `format=bin` | 与经眼镜盒升级的 `zip` 不同 |
| 上传应答粒度 | `UPLOAD_ACK_EVERY = 8` | 每 8 包一次 ack |
| 连接/写/响应超时 | `CONNECT_TIMEOUT_MS=15_000L` / `WRITE_TIMEOUT_MS=8_000L` / `RESPONSE_TIMEOUT_MS=10_000L` | Service 侧 |
| 自升级超时 | `SELF_OTA_TIMEOUT_MS = 15 * 60_000L` | 等 `self_ota` 终态 |
| 通知通道 / 前台 ID | `box_self_ota_channel` / `FOREGROUND_ID = 10087` | `foregroundServiceType="connectedDevice"` |

## 注意事项与限制

- **一键全自动复用已就绪连接**：同设备连接就绪时直接复用，避免眼镜盒单连接冲突；换设备会先关旧连接再新建。
- **重复升级拦截**：盒子当前版本与待上传固件版本核心一致时判定「已是最新」，直接阻止上传，避免无谓重刷。
- **自升级占用检查**：`self_ota` 已 active 时本次直接失败退出，需等待盒端自升级结束。
- **上传 / 自升级期间勿中断**：上传为 BLE 长会话，暂停 / 停止会下发 `upload / abort`；自升级过程中眼镜盒会重启（终态 `rebooting`），此阶段连接可能断开属预期。
- **固件格式限制**：仅支持 `.zip`（需能在包内定位目标 bin）或 `.bin`，其它格式直接报错。
- 需蓝牙相关权限与蓝牙开启；扫描 / 连接按眼镜盒 BLE 服务特征识别。

## 相关文件

- [`OtaForCaseService.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseService.java)
- [`OtaForCaseStore.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseStore.java)
- [`OtaForCaseTestActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseTestActivity.java)
- [`CaseBleGattClient.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
- [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml)（`OtaForCaseService`：`foregroundServiceType="connectedDevice"`）
