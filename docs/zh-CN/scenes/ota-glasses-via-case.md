[English](../../scenes/ota-glasses-via-case.md) | **简体中文**

# 场景：经眼镜盒升级眼镜固件（眼镜盒 OTA）

## 概述

本场景描述**手机连接 H6 眼镜盒（Case）**，把整包固件（`zip`）推送到眼镜盒，由眼镜盒把固件分发给左右腿眼镜并逐腿执行升级的流程。

- **适用机型 / 固件前提**：H6 眼镜 + H6 眼镜盒；手机与眼镜盒走 **BLE GATT** 连接。
- **说明**：本升级方式不走 VenusSDK 的 OTA 指令通道。
- **承载组件**：
  - 前台页：[`OtaByCaseActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseActivity.java)
  - 业务 Service：[`OtaByCaseService.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseService.java)
  - BLE 客户端：[`CaseBleGattClient.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
  - 状态存储：[`CaseOtaStore.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseOtaStore.java)
  - 调试页：[`OtaByCaseTestActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseTestActivity.java)
- **相关文档**：其余升级方式见 [手机直连眼镜升级眼镜固件](./ota-glasses-direct.md)、[升级眼镜盒自身固件](./ota-case.md)；设备连接与 SDK 基础能力见 [设备能力-H6](../device-api-h6.md)。

## 与设备的联动

### 升级包如何传输

1. 页面按服务端下发的固件信息取「经眼镜盒包」：`LatestFwInfoV2.getByCasePackage()`，用 `HttpRequestV1.downloadFirmware(...)` 下载到 `getExternalFilesDir("VenusOTATemp")`。
2. 页面通过 `ACTION_CONNECT` 让 Service 用 `CaseBleGattClient` 连接眼镜盒；再把本地包路径经 `EXTRA_FIRMWARE_PATH` 交给 Service。
3. Service 用 `cmd=upload / action=start / format=zip` 开启上传会话，随后把固件按协商 MTU 分包（`buildPacket`）写到 `DATA` 特征（**write-no-response** 提升吞吐），每 `UPLOAD_ACK_EVERY = 8` 包等一次设备 `upload ack`（含 `received` 偏移），最后等 `upload complete`。
4. 眼镜盒收到 zip 后自行解包（`zip_prepare` 事件，`state` 由等待到 `done`），随后手机对左右腿分别下发 `cmd=ota / action=enter`，由眼镜盒执行逐腿升级，`ota_progress` 事件回传进度。

### 用到的 SDK 能力 / 协议

本升级方式**不走 VenusSDK 的 OTA 指令通道**，而是手机直接与眼镜盒 BLE 通信，使用自定义 GATT 服务与 JSON 命令协议。`CaseBleGattClient` 定义：

| 项 | UUID |
| --- | --- |
| 服务 | `55a60000-1ba3-cd8f-f34b-1af777568d10` |
| 命令特征 `CMD` | `55a60001-1ba3-cd8f-f34b-1af777568d10` |
| 事件特征 `EVT` | `55a60002-1ba3-cd8f-f34b-1af777568d10` |
| 数据特征 `DATA` | `55a60003-1ba3-cd8f-f34b-1af777568d10` |
| 通知描述符 `CCCD` | `00002902-0000-1000-8000-00805f9b34fb` |

- 命令格式为 JSON，经 `CMD` 写入、经 `EVT` 通知回传；`case_event` 侧的 `EVT` 采用**流式 JSON 对象拆分**（`appendAndExtractJsonObjects`）以处理分片。
- 报文头：`DESIRED_MTU = 517`，`BLE_ATT_HEADER_SIZE = 3`，上传包头 `UPLOAD_PACKET_HEADER_SIZE = 12`；单包有效载荷由 `getRecommendedUploadPayloadSize()` 推导。
- 主要命令：`cmd=status`（`action=version/box/nand/left/right/left_bt_addr/right_bt_addr`）、`cmd=upload`（`action=query/start/start+resume/pause/resume/stop/abort`）、`cmd=ota`（`action=enter/exit`，`leg=0/1`）。
- 页面扫描眼镜盒时按上述**服务 UUID 过滤广播**（`isCaseAdvertised`）。

### 电量与状态检查

- **眼镜盒电量 ≥ 30%**（`MIN_CASE_BATTERY_LEVEL_FOR_OTA = 30`）、**手机电量 ≥ 30%**（`MIN_PHONE_BATTERY_LEVEL_FOR_OTA = 30`）。
- 连接后先 `ACTION_QUERY_ALL` 拉取眼镜盒状态；眼镜盒电量低于阈值时，页面每 `BATTERY_LOW_POLL_INTERVAL_MS = 30_000L` 主动 `ACTION_QUERY_BOX` 轮询，达到阈值后恢复到可升级状态。
- 上传前 / 开始升级前各做一次电量核对（`H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD`、`H6_STATE_CHECK_BATTERY_BEFORE_OTA`），超时 `H6_BATTERY_CHECK_TIMEOUT_MS = 10_000L`。
- 正式升级前做**左右腿通信检查**（`H6_STATE_CHECK_LEG_COMM`，超时 `H6_LEG_COMM_CHECK_TIMEOUT_MS = 10_000L`），需左右腿 `bt_address` 均就绪。

## 关键类与调用链

```
OtaByCaseActivity（前台页 / 4 步步骤条 / 扫描连接 / 电量与腿通信门控）
        │  startForegroundService + Action（可带 address/name/path）
        ▼
OtaByCaseService（会话编排 / 上传 / zip_prepare / 逐腿 ota enter 与进度）
        │  JSON 命令写入 / EVT 通知回调
        ▼
CaseBleGattClient（BLE GATT：CMD 写 / EVT 通知 / DATA 上传）
        │  写快照
        ▼
CaseOtaStore（Snapshot + Listener，向页面广播）
```

- 页面 → Service：`ACTION_CONNECT` / `ACTION_QUERY_ALL` / `ACTION_QUERY_BOX` / `ACTION_QUERY_NAND` / `ACTION_QUERY_LEFT|RIGHT(_BT_ADDR)` / `ACTION_UPLOAD_START` / `ACTION_UPLOAD_START_RESUME` / `ACTION_UPLOAD_PAUSE|RESUME|STOP` / `ACTION_OTA_ENTER_LEFT|RIGHT` / `ACTION_OTA_EXIT_LEFT|RIGHT` / `ACTION_DISCONNECT`。
- Service → 页面：经 `CaseOtaStore` 单例 + `Listener.onSnapshotChanged(Snapshot)` 广播；手机侧页面为 4 步步骤条（下载 / 连接眼镜盒 / 传输 / 写入）。

## 关键流程

1. **准备**：点击「开始升级」→ 校验本地包 → 提示准备 → 蓝牙权限与开关检查 → BLE 扫描（按服务 UUID 过滤）→ 选择并连接眼镜盒（`ACTION_CONNECT`）。
2. **读取状态**：连接成功后 `ACTION_QUERY_ALL` → 眼镜盒电量、版本、NAND、左右腿状态；电量达标方可继续。
3. **传输（跳过上传判断）**：点「下一步」→ 先 `ACTION_QUERY_NAND` 查询眼镜盒 NAND 中已有固件 zip 的 `name/size`：
   - 与本地包**名称与大小均一致**（`matchZipWithSnapshot`）→ 弹出「跳过上传」对话框：
     - 选择**跳过**：`ACTION_UPLOAD_START_RESUME`（走续传/已就绪分支，等待校验），进度提示「等待校验」；
     - 选择**重新上传**：`ACTION_UPLOAD_START` 正常上传。
   - 不匹配或查询超时（`H6_NAND_QUERY_TIMEOUT_MS = 30_000L`）→ 直接进入正常上传。
   - 上传中页面显示「传输过程中请勿退出」提示（`mOtaKeepHintTv`）。
4. **眼镜盒校验**：上传完成后等 `zip_prepare` 到 `done`（`ZIP_PREPARE_TIMEOUT_MS = 120_000L`）；失败按 `READY_UPLOAD` 回退可重传。
5. **逐腿升级**：左右腿通信检查通过后，`ACTION_OTA_ENTER_LEFT` 起，按腿 `ota enter`；`ota_progress` 事件驱动左右腿进度与总进度（`legTotalProgress`）；两腿均完成后按完成收尾（`ACTION_DISCONNECT`，并清除新版本提示）。
6. **失败与重试**：失败态提供「重试正式升级」——先 `ACTION_OTA_EXIT_LEFT/RIGHT` 退出双腿，延迟 `H6_RETRY_DELAY_MS = 1200L` 后重新开始；亦可「重新选择眼镜盒」重建会话。
7. **进度回调**：上传进度（含速率/剩余时间）与腿进度写入 `CaseOtaStore.Snapshot`（`uploadProgress` / `legLeftProgress` / `legRightProgress` / `legTotalProgress`），合并通知 `NOTIFY_COALESCE_MS = 120L`。

## 状态流转与指令分工

下图按 `OtaByCaseActivity` 的 `H6_STATE_*` 与 `OtaByCaseService` 的 action 组合绘制，用于区分两类推进方式：

- **App 发送指令推进**
- **查询结果或设备事件推进**

```mermaid
flowchart TD
    Idle["H6_STATE_IDLE (0)\n包已就绪，待开始"] -->|App: ACTION_CONNECT| Connecting["H6_STATE_CONNECTING (1)\n连接眼镜盒"]
    Connecting -->|QUERY/EVT: 等待 GATT ready| WaitBox["H6_STATE_WAIT_BOX_INFO (2)\n等待盒子信息"]
    WaitBox -->|QUERY: ACTION_QUERY_ALL / ACTION_QUERY_BOX| ReadyUpload["H6_STATE_READY_UPLOAD (3)\n可传输"]
    ReadyUpload -->|App: ACTION_QUERY_NAND| QueryNand["H6_STATE_QUERY_NAND_BEFORE_UPLOAD (15)\n判断是否跳过上传"]
    QueryNand -->|App: ACTION_UPLOAD_START| Uploading["H6_STATE_UPLOADING (4)\n上传 zip"]
    QueryNand -->|App: ACTION_UPLOAD_START_RESUME| WaitZip["H6_STATE_WAIT_ZIP_PREPARE (5)\n等待 zip_prepare"]
    Uploading -->|EVT: upload complete| WaitZip
    WaitZip -->|EVT: zip_prepare done| ReadyOta["H6_STATE_READY_OTA (6)\n可开始正式升级"]
    ReadyOta -->|App: 电量检查 + 腿通信检查| CheckLeg["H6_STATE_CHECK_BATTERY_BEFORE_OTA (11)\n/ H6_STATE_CHECK_LEG_COMM (12)"]
    CheckLeg -->|App: ACTION_OTA_ENTER_LEFT| Left["H6_STATE_OTA_RUNNING_LEFT (13)\n左腿升级中"]
    Left -->|App: ACTION_OTA_ENTER_RIGHT| Right["H6_STATE_OTA_RUNNING_RIGHT (14)\n右腿升级中"]
    Right -->|EVT: 右腿完成| Done["H6_STATE_COMPLETED (9)\n完成"]

    WaitZip -. EVT: zip_prepare failed / timeout .-> ReadyUpload
    Uploading -. App: ACTION_UPLOAD_PAUSE / ACTION_UPLOAD_RESUME / ACTION_UPLOAD_STOP .-> Uploading
    Left -. EVT/错误 .-> Failed["H6_STATE_OTA_FAILED (8)\n正式升级失败"]
    Right -. EVT/错误 .-> Failed
    Failed -->|App: ACTION_OTA_EXIT_LEFT + ACTION_OTA_EXIT_RIGHT\n延迟后重新开始| CheckLeg
```

| 页面状态 | 典型含义 | 到下一状态靠什么推进 | App / Service 的实际动作 | 处理建议 |
| --- | --- | --- | --- | --- |
| `H6_STATE_IDLE (0)` | 本地包已就绪，还没开始连接眼镜盒 | **App 发 `ACTION_CONNECT`** | 页面进入扫描 / 选盒流程，Service 建前台会话 | 流程起点；本阶段不发送上传指令 |
| `H6_STATE_CONNECTING (1)` | 正在连接眼镜盒 | **等待 GATT ready 事件** | Service 连接 BLE，收到 `onReady` 后进入已连接态 | 本阶段仅等待连接结果，不并发发送查询 |
| `H6_STATE_WAIT_BOX_INFO (2)` | 已连接，等待盒子状态、电量、版本 | **App 发查询** + **等待返回** | 页面会发 `ACTION_QUERY_ALL` / `ACTION_QUERY_BOX`；低电量时每 30s 继续查电量 | 眼镜盒电量不足时停留在该阶段执行轮询 |
| `H6_STATE_READY_UPLOAD (3)` | 可传输 zip | **App 发 `ACTION_QUERY_NAND` / `ACTION_UPLOAD_START`** | 先做 NAND 判断；匹配同包时可走跳过上传，否则正常上传 | 该阶段完成上传策略选择 |
| `H6_STATE_QUERY_NAND_BEFORE_UPLOAD (15)` | 正在判断盒端是否已有同包 zip | **等待查询结果**，再由 **App 继续发上传相关 action** | 查询命中同包时弹“跳过上传”对话框；用户选跳过发 `ACTION_UPLOAD_START_RESUME`，否则发 `ACTION_UPLOAD_START` | 本阶段仅完成 NAND 判定，不自动启动正式升级 |
| `H6_STATE_UPLOADING (4)` | 手机向眼镜盒上传 zip | **等待 upload ack / complete 事件**；暂停 / 停止由 **App 发指令** | Service 分包发 `DATA`；可发 `ACTION_UPLOAD_PAUSE`、`ACTION_UPLOAD_RESUME`、`ACTION_UPLOAD_STOP` | 上传异常应结合 `uploadSubState` 判定 |
| `H6_STATE_WAIT_ZIP_PREPARE (5)` | 上传已结束，等待眼镜盒解包校验 | **等待 `zip_prepare` 事件自动推进** | Service 等 `zip_prepare state=done`；若 `failed` 或超时，页面回退到 `READY_UPLOAD` | 本阶段不发送 `ota enter` |
| `H6_STATE_READY_OTA (6)` | zip 已准备好，可开始正式升级 | **App 发检查与 OTA 进入指令** | 页面先做电量复检与左右腿通信检查，随后准备发 `ACTION_OTA_ENTER_LEFT` | 通过检查后进入正式升级 |
| `H6_STATE_CHECK_BATTERY_BEFORE_OTA (11)` / `H6_STATE_CHECK_LEG_COMM (12)` | 正式升级前的门控检查 | **等待查询结果**；通过后由 **App 发 `ACTION_OTA_ENTER_LEFT`** | 页面主动查询盒电量、左右腿 `bt_address`；通过后启动左腿升级 | 该阶段是正式升级前的最后门控 |
| `H6_STATE_OTA_RUNNING_LEFT (13)` | 左腿升级中 | **等待 `ota_progress` 自动推进**；完成后由 **App 发 `ACTION_OTA_ENTER_RIGHT`** | 页面先观察左腿达到终态，再切到右腿并发起 `ACTION_OTA_ENTER_RIGHT` | 左腿未完成前不发送右腿升级指令 |
| `H6_STATE_OTA_RUNNING_RIGHT (14)` | 右腿升级中 | **等待 `ota_progress` 自动推进** | 两腿都完成后，页面发 `ACTION_OTA_EXIT_LEFT/RIGHT` 做收尾，并进入完成态 | 右腿是最后一个执行腿 |
| `H6_STATE_OTA_FAILED (8)` | 正式升级阶段失败 | **App 发退出再重试** | 页面点击“重试正式升级”后，会先发 `ACTION_OTA_EXIT_LEFT`、`ACTION_OTA_EXIT_RIGHT`，延迟 `1200ms` 后重新做检查并再次从左腿开始 | 该阶段由 App 显式发起退出与重试，不依赖后台恢复逻辑 |
| `H6_STATE_COMPLETED (9)` | 经眼镜盒升级眼镜完成 | **App 做断开收尾** | 页面发 `ACTION_DISCONNECT` 并清除新版本提示 | 这是眼镜升级完成，不是眼镜盒自升级 |

### 失败 / 卡点时 App 该发什么指令

| 卡点 / 失败条件 | Service / 页面内部先做什么 | App 下一步应发的指令 | 说明 |
| --- | --- | --- | --- |
| NAND 中已有同名同大小 zip，用户选择“跳过上传” | 先通过 `ACTION_QUERY_NAND` 读取盒端 zip 信息，再弹确认框 | `ACTION_UPLOAD_START_RESUME` | 该分支不属于断点续传；设备侧已具备完整 zip，后续仅等待 `zip_prepare` |
| `zip_prepare` 失败或 `ZIP_PREPARE_TIMEOUT_MS=120000` 超时 | Service 置错，页面从 `WAIT_ZIP_PREPARE (5)` 回退到 `READY_UPLOAD (3)` | **重新上传**：`ACTION_UPLOAD_START` | 盒端 zip 尚未就绪，不能进入正式升级 |
| 上传过程中用户想暂停 | Service 只标记 `uploadPausedFlag=true`，等待当前上传线程停到断点 | `ACTION_UPLOAD_PAUSE` | 暂停后盒端保留已收数据 |
| 上传已经暂停，想继续当前会话 | Service 读取内存中的 `uploadNextOffset/uploadNextSeq` 继续发包 | `ACTION_UPLOAD_RESUME` | 适用于 BLE 连接仍在、由用户主动暂停的场景 |
| 上传要放弃当前会话 | Service 发送 `upload abort` 做盒端清理 | `ACTION_UPLOAD_STOP` | 停止后如需继续，通常重新执行 `ACTION_UPLOAD_START` |
| 正式升级失败（`H6_STATE_OTA_FAILED (8)`） | 页面先让双腿退出 OTA，再延迟 `1200ms` 重启正式升级流程 | `ACTION_OTA_EXIT_LEFT` + `ACTION_OTA_EXIT_RIGHT`，随后重新走左腿 `ACTION_OTA_ENTER_LEFT` | 该路径是当前示例工程的重试实现 |

## 关键参数与配置

| 参数项 | 值（源码） | 说明 |
| --- | --- | --- |
| 升级包下载目录 | `getExternalFilesDir("VenusOTATemp")` | 页面下载 zip（`OtaByCaseActivity`） |
| 眼镜盒电量下限 | `MIN_CASE_BATTERY_LEVEL_FOR_OTA = 30` | 单位 % |
| 手机电量下限 | `MIN_PHONE_BATTERY_LEVEL_FOR_OTA = 30` | 单位 % |
| 电量低轮询间隔 | `BATTERY_LOW_POLL_INTERVAL_MS = 30_000L` | 眼镜盒电量不足时 |
| 扫描超时 | `SCAN_TIMEOUT_MS = 10_000L` | BLE 扫描眼镜盒 |
| NAND 查询超时 | `H6_NAND_QUERY_TIMEOUT_MS = 30_000L` | 跳过上传判断 |
| 连接/写/响应超时 | `CONNECT_TIMEOUT_MS=15_000L` / `WRITE_TIMEOUT_MS=8_000L` / `RESPONSE_TIMEOUT_MS=10_000L` | Service 侧 |
| zip 校验超时 | `ZIP_PREPARE_TIMEOUT_MS = 120_000L` | 等眼镜盒解包 |
| 升级总超时 | `OTA_TIMEOUT_MS = 20 * 60_000L` | 逐腿升级 |
| 上传应答粒度 | `UPLOAD_ACK_EVERY = 8` | 每 8 包一次 ack |
| 通知通道 / 前台 ID | `ota_by_case_channel` / `FOREGROUND_ID = 10086` | `foregroundServiceType="connectedDevice"` |

## 注意事项与限制

- **传输过程中请勿退出页面**：`H6_STATE_UPLOADING` 下显示保持提示；非空闲 / 非完成态返回键会二次确认（`shouldInterceptExit()`）；退出会 `stop` 服务并断开眼镜盒连接。上传被中止时 Service 会尽力下发 `upload / abort`。
- **「跳过上传」仅在两处一致时可用**：眼镜盒 NAND 中已有 zip 的 `firmware_zip_name` 与 `firmware_zip_size` 必须与本地包完全一致，否则一律正常上传，避免用错包。
- **电量不足自动轮询**：眼镜盒电量低于阈值时页面停留在「等待眼镜盒信息」，每 30s 主动查询，充够后自动放行；离开页面会停止轮询。
- **左右腿通信预检**：正式升级前要求左右腿 `bt_address` 均上报，缺一即失败并可重试。
- **重试成本**：重试会先对双腿发 `ota / exit` 再重来，属正常保护路径。
- 需蓝牙相关权限与蓝牙开启；扫描按服务 UUID 过滤，非该服务的设备不会出现在列表中。

## 相关文件

- [`OtaByCaseActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseActivity.java)
- [`OtaByCaseService.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseService.java)
- [`CaseBleGattClient.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
- [`CaseOtaStore.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseOtaStore.java)
- [`OtaByCaseTestActivity.java`](../../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseTestActivity.java)
- [`LatestFwInfoV2.java`](../../../app/src/main/java/com/jueyuantech/glasses/net/bean/v2/LatestFwInfoV2.java)
- [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml)（`OtaByCaseService`：`foregroundServiceType="connectedDevice"`）
