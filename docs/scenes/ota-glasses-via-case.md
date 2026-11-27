**English** | [简体中文](../zh-CN/scenes/ota-glasses-via-case.md)

# Scene: Upgrading Glasses Firmware via the Case (Case OTA)

## Overview

This scene describes the flow where **the phone connects to an H6 case** and pushes the whole firmware package (`zip`) to the case, and the case distributes the firmware to the left and right per-leg glasses and performs the upgrade leg by leg.

- **Applicable model / firmware prerequisites**: H6 glasses + H6 case; the phone connects to the case over **BLE GATT**.
- **Note**: this upgrade method does not use the VenusSDK OTA command channel.
- **Components**:
  - Foreground page: [`OtaByCaseActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseActivity.java)
  - Business service: [`OtaByCaseService.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseService.java)
  - BLE client: [`CaseBleGattClient.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
  - State store: [`CaseOtaStore.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseOtaStore.java)
  - Debug page: [`OtaByCaseTestActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseTestActivity.java)
- **Related documentation**: for the other upgrade methods see [Upgrading glasses firmware over a direct phone-to-glasses connection](./ota-glasses-direct.md), [Upgrading the case's own firmware](./ota-case.md); for device connection and base SDK capabilities see [Device capabilities - H6](../device-api-h6.md).

## Interaction with the Device

### How the Upgrade Package Is Transferred

1. The page takes the "via-case package" according to the firmware info sent down from the server: `LatestFwInfoV2.getByCasePackage()`, and downloads it with `HttpRequestV1.downloadFirmware(...)` to `getExternalFilesDir("VenusOTATemp")`.
2. The page uses `ACTION_CONNECT` to have the Service connect to the case with `CaseBleGattClient`; it then hands the local package path to the Service via `EXTRA_FIRMWARE_PATH`.
3. The Service opens an upload session with `cmd=upload / action=start / format=zip`, then splits the firmware by the negotiated MTU (`buildPacket`) and writes it to the `DATA` characteristic (**write-no-response** to improve throughput), waits for one device `upload ack` (containing the `received` offset) every `UPLOAD_ACK_EVERY = 8` packets, and finally waits for `upload complete`.
4. After the case receives the zip it unpacks it itself (the `zip_prepare` event, with `state` going from waiting to `done`); the phone then sends `cmd=ota / action=enter` to the left and right legs respectively, and the case performs the per-leg upgrade, with the `ota_progress` event reporting progress back.

### Capabilities / Protocols Used

This upgrade method **does not use the VenusSDK OTA command channel**; instead the phone communicates directly with the case over BLE, using a custom GATT service and a JSON command protocol. `CaseBleGattClient` defines:

| Item | UUID |
| --- | --- |
| Service | `55a60000-1ba3-cd8f-f34b-1af777568d10` |
| Command characteristic `CMD` | `55a60001-1ba3-cd8f-f34b-1af777568d10` |
| Event characteristic `EVT` | `55a60002-1ba3-cd8f-f34b-1af777568d10` |
| Data characteristic `DATA` | `55a60003-1ba3-cd8f-f34b-1af777568d10` |
| Notification descriptor `CCCD` | `00002902-0000-1000-8000-00805f9b34fb` |

- The command format is JSON, written via `CMD` and returned via `EVT` notifications; the `EVT` on the `case_event` side uses **streaming JSON object splitting** (`appendAndExtractJsonObjects`) to handle fragmentation.
- Packet headers: `DESIRED_MTU = 517`, `BLE_ATT_HEADER_SIZE = 3`, upload packet header `UPLOAD_PACKET_HEADER_SIZE = 12`; the single-packet payload is derived by `getRecommendedUploadPayloadSize()`.
- Main commands: `cmd=status` (`action=version/box/nand/left/right/left_bt_addr/right_bt_addr`), `cmd=upload` (`action=query/start/start+resume/pause/resume/stop/abort`), `cmd=ota` (`action=enter/exit`, `leg=0/1`).
- When scanning for the case, the page filters advertisements by the above **service UUID** (`isCaseAdvertised`).

### Battery and Status Checks

- **Case battery ≥ 30%** (`MIN_CASE_BATTERY_LEVEL_FOR_OTA = 30`), **phone battery ≥ 30%** (`MIN_PHONE_BATTERY_LEVEL_FOR_OTA = 30`).
- After connecting, first pull the case status with `ACTION_QUERY_ALL`; when the case battery is below the threshold, the page actively polls `ACTION_QUERY_BOX` every `BATTERY_LOW_POLL_INTERVAL_MS = 30_000L`, and once the threshold is reached it returns to the upgradeable state.
- A battery check is performed before upload / before the upgrade starts (`H6_STATE_CHECK_BATTERY_BEFORE_UPLOAD`, `H6_STATE_CHECK_BATTERY_BEFORE_OTA`), with a timeout of `H6_BATTERY_CHECK_TIMEOUT_MS = 10_000L`.
- Before the formal upgrade, a **left/right leg communication check** is performed (`H6_STATE_CHECK_LEG_COMM`, timeout `H6_LEG_COMM_CHECK_TIMEOUT_MS = 10_000L`), requiring both legs' `bt_address` to be ready.

## Key Classes and Call Chain

```
OtaByCaseActivity (foreground page / 4-step stepper / scan-and-connect / battery and leg-communication gating)
        │  startForegroundService + Action (may carry address/name/path)
        ▼
OtaByCaseService (session orchestration / upload / zip_prepare / per-leg ota enter and progress)
        │  JSON command write / EVT notification callback
        ▼
CaseBleGattClient (BLE GATT: CMD write / EVT notification / DATA upload)
        │  write snapshot
        ▼
CaseOtaStore (Snapshot + Listener, broadcasts to the page)
```

- Page → Service: `ACTION_CONNECT` / `ACTION_QUERY_ALL` / `ACTION_QUERY_BOX` / `ACTION_QUERY_NAND` / `ACTION_QUERY_LEFT|RIGHT(_BT_ADDR)` / `ACTION_UPLOAD_START` / `ACTION_UPLOAD_START_RESUME` / `ACTION_UPLOAD_PAUSE|RESUME|STOP` / `ACTION_OTA_ENTER_LEFT|RIGHT` / `ACTION_OTA_EXIT_LEFT|RIGHT` / `ACTION_DISCONNECT`.
- Service → Page: via the `CaseOtaStore` singleton + `Listener.onSnapshotChanged(Snapshot)` broadcast; the phone-side page is a 4-step stepper (download / connect to case / transfer / write).

## Key Flows

1. **Prepare**: tap "Start upgrade" → verify the local package → prompt ready → check Bluetooth permissions and toggle → BLE scan (filtered by service UUID) → select and connect to the case (`ACTION_CONNECT`).
2. **Read status**: after a successful connection, `ACTION_QUERY_ALL` → case battery, version, NAND, left/right leg status; you may proceed only when the battery is sufficient.
3. **Transfer (skip-upload decision)**: tap "Next" → first `ACTION_QUERY_NAND` to query the `name/size` of the firmware zip already in the case's NAND:
   - If it **matches the local package in both name and size** (`matchZipWithSnapshot`) → a "Skip upload" dialog pops up:
     - Choose **Skip**: `ACTION_UPLOAD_START_RESUME` (goes through the resume/already-ready branch and waits for verification), with the progress hint "Waiting for verification";
     - Choose **Re-upload**: `ACTION_UPLOAD_START` uploads normally.
   - If it does not match or the query times out (`H6_NAND_QUERY_TIMEOUT_MS = 30_000L`) → go directly to a normal upload.
   - During the upload the page shows the "Do not exit during transfer" hint (`mOtaKeepHintTv`).
4. **Case verification**: after the upload completes, wait for `zip_prepare` to reach `done` (`ZIP_PREPARE_TIMEOUT_MS = 120_000L`); on failure, fall back to `READY_UPLOAD` so a re-upload is possible.
5. **Per-leg upgrade**: once the left/right leg communication check passes, starting with `ACTION_OTA_ENTER_LEFT`, send `ota enter` per leg; the `ota_progress` event drives the left/right leg progress and the total progress (`legTotalProgress`); when both legs are done, wrap up as complete (`ACTION_DISCONNECT`, and clear the new-version notice).
6. **Failure and retry**: the failed state offers "Retry formal upgrade" — first `ACTION_OTA_EXIT_LEFT/RIGHT` to exit both legs, then restart after a delay of `H6_RETRY_DELAY_MS = 1200L`; you can also "Re-select case" to rebuild the session.
7. **Progress callbacks**: the upload progress (including rate/remaining time) and leg progress are written into `CaseOtaStore.Snapshot` (`uploadProgress` / `legLeftProgress` / `legRightProgress` / `legTotalProgress`), with coalesced notification `NOTIFY_COALESCE_MS = 120L`.

## State Transitions and Command Responsibilities

The diagram below is drawn from the `H6_STATE_*` states of `OtaByCaseActivity` combined with the actions of `OtaByCaseService`, to distinguish the two kinds of advance:

- **Advanced by commands sent by the App**
- **Advanced by query results or device events**

```mermaid
flowchart TD
    Idle["H6_STATE_IDLE (0)\npackage ready, not started"] -->|App: ACTION_CONNECT| Connecting["H6_STATE_CONNECTING (1)\nconnecting to case"]
    Connecting -->|QUERY/EVT: wait for GATT ready| WaitBox["H6_STATE_WAIT_BOX_INFO (2)\nwaiting for case info"]
    WaitBox -->|QUERY: ACTION_QUERY_ALL / ACTION_QUERY_BOX| ReadyUpload["H6_STATE_READY_UPLOAD (3)\nready to transfer"]
    ReadyUpload -->|App: ACTION_QUERY_NAND| QueryNand["H6_STATE_QUERY_NAND_BEFORE_UPLOAD (15)\ndecide whether to skip upload"]
    QueryNand -->|App: ACTION_UPLOAD_START| Uploading["H6_STATE_UPLOADING (4)\nuploading zip"]
    QueryNand -->|App: ACTION_UPLOAD_START_RESUME| WaitZip["H6_STATE_WAIT_ZIP_PREPARE (5)\nwaiting for zip_prepare"]
    Uploading -->|EVT: upload complete| WaitZip
    WaitZip -->|EVT: zip_prepare done| ReadyOta["H6_STATE_READY_OTA (6)\nready to start formal upgrade"]
    ReadyOta -->|App: battery check + leg communication check| CheckLeg["H6_STATE_CHECK_BATTERY_BEFORE_OTA (11)\n/ H6_STATE_CHECK_LEG_COMM (12)"]
    CheckLeg -->|App: ACTION_OTA_ENTER_LEFT| Left["H6_STATE_OTA_RUNNING_LEFT (13)\nleft leg upgrading"]
    Left -->|App: ACTION_OTA_ENTER_RIGHT| Right["H6_STATE_OTA_RUNNING_RIGHT (14)\nright leg upgrading"]
    Right -->|EVT: right leg done| Done["H6_STATE_COMPLETED (9)\ncompleted"]

    WaitZip -. EVT: zip_prepare failed / timeout .-> ReadyUpload
    Uploading -. App: ACTION_UPLOAD_PAUSE / ACTION_UPLOAD_RESUME / ACTION_UPLOAD_STOP .-> Uploading
    Left -. EVT/error .-> Failed["H6_STATE_OTA_FAILED (8)\nformal upgrade failed"]
    Right -. EVT/error .-> Failed
    Failed -->|App: ACTION_OTA_EXIT_LEFT + ACTION_OTA_EXIT_RIGHT\nrestart after delay| CheckLeg
```

| Page state | Typical meaning | What advances to the next state | Actual App / Service actions | Suggested handling |
| --- | --- | --- | --- | --- |
| `H6_STATE_IDLE (0)` | Local package ready, has not started connecting to the case | **App sends `ACTION_CONNECT`** | The page enters the scan / case-selection flow; the Service creates the foreground session | Start of the flow; no upload command is sent in this stage |
| `H6_STATE_CONNECTING (1)` | Connecting to the case | **Wait for the GATT ready event** | The Service connects over BLE; after receiving `onReady` it enters the connected state | This stage only waits for the connection result and does not send queries concurrently |
| `H6_STATE_WAIT_BOX_INFO (2)` | Connected, waiting for case status, battery, version | **App sends a query** + **wait for the response** | The page sends `ACTION_QUERY_ALL` / `ACTION_QUERY_BOX`; when the battery is low it keeps querying the battery every 30s | When the case battery is insufficient it stays in this stage polling |
| `H6_STATE_READY_UPLOAD (3)` | Ready to transfer the zip | **App sends `ACTION_QUERY_NAND` / `ACTION_UPLOAD_START`** | First makes the NAND decision; if the same package matches, skip-upload may apply, otherwise a normal upload | The upload strategy is chosen in this stage |
| `H6_STATE_QUERY_NAND_BEFORE_UPLOAD (15)` | Deciding whether the case already has the same zip | **Wait for the query result**, then the **App continues to send upload-related actions** | On a same-package hit a "Skip upload" dialog pops up; if the user chooses skip it sends `ACTION_UPLOAD_START_RESUME`, otherwise it sends `ACTION_UPLOAD_START` | This stage only completes the NAND decision and does not automatically start the formal upgrade |
| `H6_STATE_UPLOADING (4)` | The phone is uploading the zip to the case | **Wait for the upload ack / complete events**; pause / stop are driven by **App-issued commands** | The Service writes `DATA` in packets; `ACTION_UPLOAD_PAUSE`, `ACTION_UPLOAD_RESUME`, `ACTION_UPLOAD_STOP` can be sent | Upload anomalies should be judged together with `uploadSubState` |
| `H6_STATE_WAIT_ZIP_PREPARE (5)` | The upload has finished, waiting for the case to unpack and verify | **Wait for the `zip_prepare` event to advance automatically** | The Service waits for `zip_prepare state=done`; if `failed` or timed out, the page falls back to `READY_UPLOAD` | No `ota enter` is sent in this stage |
| `H6_STATE_READY_OTA (6)` | The zip is ready and the formal upgrade can start | **App sends the check and OTA-enter commands** | The page first re-checks the battery and the left/right leg communication, then prepares to send `ACTION_OTA_ENTER_LEFT` | After passing the checks it enters the formal upgrade |
| `H6_STATE_CHECK_BATTERY_BEFORE_OTA (11)` / `H6_STATE_CHECK_LEG_COMM (12)` | Gating checks before the formal upgrade | **Wait for the query results**; once passed, the **App sends `ACTION_OTA_ENTER_LEFT`** | The page actively queries the case battery and the left/right legs' `bt_address`; once passed it starts the left-leg upgrade | This stage is the last gate before the formal upgrade |
| `H6_STATE_OTA_RUNNING_LEFT (13)` | Left leg upgrading | **Wait for `ota_progress` to advance automatically**; when done the **App sends `ACTION_OTA_ENTER_RIGHT`** | The page first observes the left leg reaching a terminal state, then switches to the right leg and issues `ACTION_OTA_ENTER_RIGHT` | No right-leg upgrade command is sent before the left leg completes |
| `H6_STATE_OTA_RUNNING_RIGHT (14)` | Right leg upgrading | **Wait for `ota_progress` to advance automatically** | After both legs are done, the page sends `ACTION_OTA_EXIT_LEFT/RIGHT` to wrap up and enters the completed state | The right leg is the last leg executed |
| `H6_STATE_OTA_FAILED (8)` | Failure during the formal upgrade phase | **App sends exit and then retries** | After tapping "Retry formal upgrade", the page first sends `ACTION_OTA_EXIT_LEFT`, `ACTION_OTA_EXIT_RIGHT`, then after a `1200ms` delay performs the checks again and restarts from the left leg | In this stage the App explicitly initiates the exit and retry; it does not rely on background recovery logic |
| `H6_STATE_COMPLETED (9)` | Glasses upgrade via the case complete | **App performs the disconnect wrap-up** | The page sends `ACTION_DISCONNECT` and clears the new-version notice | This is the completion of the glasses upgrade, not a case self-upgrade |

### Which Commands the App Should Send on Failure / Stuck Points

| Stuck point / failure condition | What the Service / page does internally first | Command the App should send next | Notes |
| --- | --- | --- | --- |
| A zip with the same name and size already exists in NAND, and the user chooses "Skip upload" | First reads the case-side zip info via `ACTION_QUERY_NAND`, then pops up a confirmation dialog | `ACTION_UPLOAD_START_RESUME` | This branch is not a resumable transfer; the device side already has the complete zip, so afterwards it only waits for `zip_prepare` |
| `zip_prepare` fails or the `ZIP_PREPARE_TIMEOUT_MS=120000` timeout elapses | The Service sets an error and the page falls back from `WAIT_ZIP_PREPARE (5)` to `READY_UPLOAD (3)` | **Re-upload**: `ACTION_UPLOAD_START` | The case-side zip is not ready yet, so the formal upgrade cannot start |
| The user wants to pause during the upload | The Service only sets `uploadPausedFlag=true` and waits for the current upload thread to stop at a checkpoint | `ACTION_UPLOAD_PAUSE` | After pausing, the case retains the data it has received |
| The upload is paused and the user wants to continue the current session | The Service reads the in-memory `uploadNextOffset/uploadNextSeq` and continues sending packets | `ACTION_UPLOAD_RESUME` | Applies to the case where the BLE connection is still up and the user paused voluntarily |
| The user wants to abandon the current upload session | The Service sends `upload abort` to clean up on the case | `ACTION_UPLOAD_STOP` | To continue after stopping, usually re-run `ACTION_UPLOAD_START` |
| The formal upgrade fails (`H6_STATE_OTA_FAILED (8)`) | The page first makes both legs exit OTA, then after a `1200ms` delay restarts the formal upgrade flow | `ACTION_OTA_EXIT_LEFT` + `ACTION_OTA_EXIT_RIGHT`, then go through the left leg's `ACTION_OTA_ENTER_LEFT` again | This path is the retry implementation of the current sample project |

## Key Parameters and Configuration

| Parameter | Value (source) | Notes |
| --- | --- | --- |
| Upgrade package download directory | `getExternalFilesDir("VenusOTATemp")` | The page downloads the zip (`OtaByCaseActivity`) |
| Case battery lower bound | `MIN_CASE_BATTERY_LEVEL_FOR_OTA = 30` | Unit: % |
| Phone battery lower bound | `MIN_PHONE_BATTERY_LEVEL_FOR_OTA = 30` | Unit: % |
| Low-battery poll interval | `BATTERY_LOW_POLL_INTERVAL_MS = 30_000L` | When the case battery is insufficient |
| Scan timeout | `SCAN_TIMEOUT_MS = 10_000L` | BLE scan for the case |
| NAND query timeout | `H6_NAND_QUERY_TIMEOUT_MS = 30_000L` | Skip-upload decision |
| Connect / write / response timeouts | `CONNECT_TIMEOUT_MS=15_000L` / `WRITE_TIMEOUT_MS=8_000L` / `RESPONSE_TIMEOUT_MS=10_000L` | Service side |
| zip verification timeout | `ZIP_PREPARE_TIMEOUT_MS = 120_000L` | Wait for the case to unpack |
| Total upgrade timeout | `OTA_TIMEOUT_MS = 20 * 60_000L` | Per-leg upgrade |
| Upload ack granularity | `UPLOAD_ACK_EVERY = 8` | One ack every 8 packets |
| Notification channel / foreground ID | `ota_by_case_channel` / `FOREGROUND_ID = 10086` | `foregroundServiceType="connectedDevice"` |

## Notes and Limitations

- **Do not exit the page during transfer**: the keep-alive hint is shown under `H6_STATE_UPLOADING`; the back key in a non-idle / non-completed state triggers a second confirmation (`shouldInterceptExit()`); exiting will `stop` the service and disconnect the case. When the upload is aborted, the Service does its best to send `upload / abort`.
- **"Skip upload" is available only when both match**: the `firmware_zip_name` and `firmware_zip_size` of the zip already in the case's NAND must exactly match the local package; otherwise it always uploads normally, to avoid using the wrong package.
- **Automatic polling on low battery**: when the case battery is below the threshold the page stays at "Waiting for case info" and actively queries every 30s; once charged enough it releases automatically; leaving the page stops the polling.
- **Left/right leg communication pre-check**: before the formal upgrade both legs' `bt_address` must be reported; missing either one fails and can be retried.
- **Retry cost**: a retry first sends `ota / exit` to both legs and then starts over; this is a normal protective path.
- Bluetooth-related permissions and Bluetooth enabled are required; the scan filters by service UUID, so devices that do not expose this service will not appear in the list.

## Related Files

- [`OtaByCaseActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseActivity.java)
- [`OtaByCaseService.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseService.java)
- [`CaseBleGattClient.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
- [`CaseOtaStore.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseOtaStore.java)
- [`OtaByCaseTestActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaByCaseTestActivity.java)
- [`LatestFwInfoV2.java`](../../app/src/main/java/com/jueyuantech/glasses/net/bean/v2/LatestFwInfoV2.java)
- [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) (`OtaByCaseService`: `foregroundServiceType="connectedDevice"`)
