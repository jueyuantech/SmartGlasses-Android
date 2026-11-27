**English** | [简体中文](../zh-CN/scenes/ota-case.md)

# Scene: Upgrading the Case's Own Firmware (Case Self-Upgrade self_ota)

## Overview

This scene describes the upgrade method where **the phone connects to an H6 case, writes the firmware into the case itself, and the case performs the self-upgrade (self_ota)**. It supports a **one-tap fully automatic upgrade** (reusing an already-ready connection) and is intended for "upgrading the case" rather than "upgrading the glasses".

- **Applicable model / firmware prerequisites**: H6 case; the phone connects to the case over **BLE GATT**. The case firmware package may be a `zip` (the main bin is unpacked automatically) or a `.bin` directly.
- **Note**: this upgrade method does not use the VenusSDK OTA command channel.
- **Components**:
  - Business service: [`OtaForCaseService.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseService.java)
  - State store: [`OtaForCaseStore.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseStore.java)
  - BLE client (reused): [`CaseBleGattClient.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
  - Debug page: [`OtaForCaseTestActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseTestActivity.java)
- **Related documentation**: for the other upgrade methods see [Upgrading glasses firmware over a direct phone-to-glasses connection](./ota-glasses-direct.md), [Upgrading glasses firmware via the case](./ota-glasses-via-case.md); for device connection and base SDK capabilities see [Device capabilities - H6](../device-api-h6.md).

## Interaction with the Device

### How the Upgrade Package Is Transferred

1. Firmware source (`resolveFirmwareSourceFile`): prefer the local file specified by `EXTRA_FIRMWARE_PATH`; if unspecified, take a `.zip` from `assets` (default name `ASSET_FILE_NAME = "h6_case_main_v1.01_3cde573_20260829_split_bin.zip"`) and copy it to `getFilesDir()/box_self_ota`.
2. Target bin resolution (`resolveTargetBin`): if the source file is itself a `.bin`, use it directly; if it is a `.zip`, use `ZipInputStream` to extract the target bin from the package (`pickTargetBinName`) and write it to the working directory; if it cannot be found, fail.
3. The service opens an upload session with `cmd=upload / action=start / format=bin`, splits packets by the negotiated MTU (`buildPacket`) and writes them to the BLE `DATA` characteristic (write-no-response), waits for one ack every `UPLOAD_ACK_EVERY = 8` packets, and finally waits for `upload complete`.
4. After the upload completes, send `cmd=self_ota / action=start` and the case begins its self-upgrade; the `self_ota` event reports progress (`start` / `progress`), with terminal states `done` / `rebooting` / `failed`.

### Capabilities / Protocols Used

- BLE communication reuses [`CaseBleGattClient`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java) (the four service / command / event / data characteristics are identical to those in "Upgrading glasses firmware via the case"; see [that document](./ota-glasses-via-case.md)).
- JSON commands (written via `CMD`, returned via `EVT` notifications):
  - `cmd=status`: `action=version` (`box_fw_version` / `project_name` / `idf_version`), `action=box` (battery/charging/status), `action=nand`.
  - `cmd=upload`: `action=query/start/pause/abort`, etc.
  - `cmd=self_ota`: `action=start/status`, event `event=self_ota` (`state=start/progress/done|rebooting|failed`).
- Version check (`checkFirmwareUpToDate`): extract the **version core** (e.g. `1.01-2`) from the case's current `box_fw_version` and from the name of the firmware to upload respectively; if the two are equal it is judged "already latest" and the upload is blocked; if the version cannot be extracted from either side, no interception occurs.

### Battery and Status Checks

- After connecting, first query `status/version`, `status/box`, and `self_ota/status`; the `active` field of `self_ota/status` indicates **whether a self-upgrade is already in progress on the case** — if true, fail and exit immediately and wait for it to finish.
- The one-tap fully automatic flow first performs a **version check** and a **self-upgrade occupancy check**, and only continues to upload if both pass.

## Key Classes and Call Chain

```
OtaForCaseTestActivity (debug page: connect / query / upload / self_ota / one-tap fully automatic)
        │  startForegroundService + Action (may carry address/name/path)
        ▼
OtaForCaseService (session orchestration: connect → query → version check → bin upload → start self_ota → wait for terminal state)
        │  JSON command write / EVT notification callback
        ▼
CaseBleGattClient (BLE GATT: CMD write / EVT notification / DATA upload)
        │  write snapshot
        ▼
OtaForCaseStore (Snapshot + Listener, broadcasts to the page)
```

- Page → Service: `ACTION_CONNECT` / `ACTION_DISCONNECT` / `ACTION_QUERY_STATUS` / `ACTION_UPLOAD_QUERY` / `ACTION_UPLOAD_START` / `ACTION_UPLOAD_PAUSE` / `ACTION_UPLOAD_STOP` / `ACTION_UPLOAD_RESUME_MEM` / `ACTION_UPLOAD_RESUME_QUERY` / `ACTION_SELF_OTA_STATUS` / `ACTION_SELF_OTA_START` / `ACTION_RUN_ALL`.
- Service → Page: via the `OtaForCaseStore` singleton + `Listener.onSnapshotChanged(Snapshot)` broadcast (including `stage` / `selfOtaState` / `selfOtaWritten` / `selfOtaTotal` / upload progress / `logsText`).

## Key Flows

The one-tap fully automatic flow (`ACTION_RUN_ALL` → `handleRunAll`) runs the following in order:

1. **Prepare**: resolve the firmware source file (`resolveFirmwareSourceFile`) → `beginSession` to create a session.
2. **Connect**: `connectAndAwaitReady` — **prefer reusing an already-ready GATT connection to the same device** (to avoid CCCD write failures caused by the case's single-connection conflict); when switching devices or when the connection is unavailable, close the old connection first and create a new one.
3. **Query**: `queryVersionOnly` → `queryBoxOnly` → `querySelfOtaStatusOnly`; if `self_ota` is already active, error out and exit.
4. **Version check**: `checkFirmwareUpToDate`; if already latest, error out and exit (no duplicate upgrade).
5. **Upload bin**: `resolveTargetBin` → `startBinUpload(size, false)` (`format=bin`) → `uploadFile(bin, 0, 0)` → `waitForUploadComplete`.
6. **Start self-upgrade**: `startSelfOta` (`cmd=self_ota / action=start`) → `waitForSelfOtaTerminal` (terminal states `done` / `rebooting` / `failed`).
7. **Wrap up**: on success, `setCompleted` (the case will reboot).

In addition to the actions above, the manual step-by-step flow (debug page) also provides upload pause / resume (in-memory offset resume `ACTION_UPLOAD_RESUME_MEM`, query-based resume `ACTION_UPLOAD_RESUME_QUERY`), upload stop, a standalone self_ota status query, and so on.

Failure and retry: when the `self_ota` terminal state is `failed` or a command times out, `setError` is called; once in the "failed" state the user triggers it again (the one-tap fully automatic flow can be re-run in full).

## State Transitions and Command Responsibilities

This upgrade method has no page state machine like `OtaByCaseActivity`. During development, focus mainly on three groups of fields:

- `OtaForCaseStore.Snapshot.stage`: the current major stage (`Preparing` / `Connecting` / `Connected` / `Completed` / `Error`)
- `uploadSubState`: the upload sub-stage (`starting` / `running` / `paused` / `resume-memory` / `resume-query` / `complete` / `stopped` / `error`)
- `selfOtaState`: the case-side `self_ota` event state (`start` / `progress` / `done` / `rebooting` / `failed`)

```mermaid
flowchart TD
    Preparing["stage=Preparing\nfirmware source resolved"] -->|App: ACTION_CONNECT or ACTION_RUN_ALL| Connecting["stage=Connecting\nconnecting to case"]
    Connecting -->|QUERY/EVT: wait for GATT ready| Connected["stage=Connected\nquery/upload allowed"]
    Connected -->|App: ACTION_QUERY_STATUS| Querying["query version / case battery / self_ota occupancy"]
    Querying -->|QUERY: wait for response| Ready["stage=Connected\nproceed allowed"]

    Ready -->|App: ACTION_UPLOAD_START| Uploading["uploadSubState=starting/running\nuploading bin"]
    Uploading -->|QUERY/EVT: upload ack/complete| Uploaded["uploadSubState=complete\nbin received by case"]
    Uploaded -->|App: ACTION_SELF_OTA_START| SelfOta["selfOtaState=start/progress\ncase self-upgrading"]
    SelfOta -->|EVT: done/rebooting| Completed["stage=Completed\ncase will reboot"]

    Uploading -. App: ACTION_UPLOAD_PAUSE .-> Paused["uploadSubState=paused\nlocally paused"]
    Paused -->|App: ACTION_UPLOAD_RESUME_MEM| Uploading
    Paused -->|App: ACTION_UPLOAD_RESUME_QUERY| Uploading
    Uploading -. App: ACTION_UPLOAD_STOP .-> Stopped["uploadSubState=stopped\nabort sent"]

    Querying -. self_ota already active / already latest / query failed .-> Failed["Error / failed"]
    Uploading -. upload error .-> Failed
    SelfOta -. self_ota failed / timeout .-> Failed
```

| Observation point | Typical meaning | What advances to the next state | Actual App / Service actions | Suggested handling |
| --- | --- | --- | --- | --- |
| `stage=Preparing` | Firmware source file resolved; target bin extracted from the zip if needed | **App sends `ACTION_CONNECT` or `ACTION_RUN_ALL`** | Service creates the foreground session and prepares the working directory and the file to upgrade | Both the one-tap fully automatic and manual step-by-step flows start from this stage |
| `stage=Connecting` | Connecting to the case | **Wait for the GATT ready event** | Service connects over BLE; if it is the same device and the connection is still ready, it directly reuses the old connection | This upgrade method supports connection reuse |
| `stage=Connected` | Connected; querying status or starting an upload is allowed | **App sends query / upload / self_ota commands** | The page or debug page can send `ACTION_QUERY_STATUS`, `ACTION_UPLOAD_START`, `ACTION_SELF_OTA_START`, `ACTION_RUN_ALL` | Judge together with `uploadSubState` and `selfOtaState` |
| Query phase corresponding to `ACTION_QUERY_STATUS` | Read the version, case battery, and whether `self_ota` is occupied | **Wait for the query response** | Service queries `status/version`, `status/box`, `self_ota/status` in order | If `selfOtaActive=true`, exit this round immediately |
| `uploadSubState=starting / running` | The phone is uploading the bin to the case | **Wait for the upload ack / complete events**; pause / stop / resume are driven by **App-issued commands** | Service writes `DATA` in packets and waits for one ack every 8 packets | Do not send `ACTION_SELF_OTA_START` during the upload phase |
| `uploadSubState=paused` | The upload has been locally paused by the app | **App sends a resume command** | `ACTION_UPLOAD_PAUSE` only stops the local upload thread and does not send a pause command to the case; the case retains the data it has received | This state means a local pause, not a case-side pause |
| `uploadSubState=complete` | The case has received the complete bin | **App sends `ACTION_SELF_OTA_START`**; or `ACTION_RUN_ALL` continues automatically | Service records "ready for self_ota start" | Self-upgrade still needs to be explicitly started after the upload completes |
| `selfOtaState=start / progress` | The case is performing its self-upgrade | **Wait for `self_ota` events to advance automatically** | Service keeps receiving `written/total/target` progress until `done` / `rebooting` / `failed` | Do not operate upload-related actions during the self-upgrade phase |
| `selfOtaState=done / rebooting` | Case self-upgrade complete; preparing to reboot or rebooting | **Wait for the case to reboot on its own** | Service sets `Completed` and prompts that the case will reboot | Treat `rebooting` as a successful terminal state |
| `Error / failed` | Query failed, version blocked, upload failed, or `self_ota failed` | **App re-sends the correct starting command** | Service has no built-in recovery flow; it retains error logs and checkpoint info | Retry is triggered by explicit actions and does not rely on background recovery logic |

### Which Commands the App Should Send on Failure / Stuck Points

| Stuck point / failure condition | What the Service / page does internally first | Command the App should send next | Notes |
| --- | --- | --- | --- |
| After `ACTION_UPLOAD_PAUSE`, BLE is not disconnected and a valid local checkpoint exists | Service only saves `uploadNextOffset/uploadNextSeq` and exits the current upload thread | `ACTION_UPLOAD_RESUME_MEM` | This branch applies to a voluntary pause within the same connection |
| After an upload is interrupted, resumption must follow the case-side state | Service first calls `upload query(format=bin)` to read the case-side `next_offset`, then reopens the upload with `resume=true` | `ACTION_UPLOAD_RESUME_QUERY` | This branch applies to disconnect-reconnect scenarios or ones that do not use a local checkpoint |
| `upload query` returns `next_offset=0` | Service errors out directly, indicating the case has no reusable received data | `ACTION_UPLOAD_START` | Upload from the beginning in this case |
| The user abandons the current upload session | Service sends `upload abort` to the case to clean up the current upload state | `ACTION_UPLOAD_STOP` | To continue after stopping, usually re-run `ACTION_UPLOAD_START` |
| `uploadSubState=complete`, but the case-side self-upgrade has not started | Service only stays at "ready for self_ota start" | `ACTION_SELF_OTA_START` | A completed upload does not mean the upgrade has started; the self-upgrade still needs an explicit trigger |
| `self_ota failed`, or the `SELF_OTA_TIMEOUT_MS=15min` timeout elapses | Service sets an error and ends this round | Usually restart from `ACTION_RUN_ALL` or `ACTION_UPLOAD_START` | The current implementation provides no "self_ota resume in place" command |
| `ACTION_QUERY_STATUS` finds `selfOtaActive=true` | Service errors out and exits immediately to avoid preempting an existing self-upgrade on the case | **The App should not send any further upload / self_ota commands at this point** | Wait for the case's existing self-upgrade to finish before starting the next round |

## Key Parameters and Configuration

| Parameter | Value (source) | Notes |
| --- | --- | --- |
| Default firmware asset name | `ASSET_FILE_NAME = "h6_case_main_v1.01_3cde573_20260829_split_bin.zip"` | Under `assets` |
| Working directory | `getFilesDir()/box_self_ota` | Asset copy / bin extraction |
| Upload format | `format=bin` | Different from the `zip` used by the via-case glasses upgrade |
| Upload ack granularity | `UPLOAD_ACK_EVERY = 8` | One ack every 8 packets |
| Connect / write / response timeouts | `CONNECT_TIMEOUT_MS=15_000L` / `WRITE_TIMEOUT_MS=8_000L` / `RESPONSE_TIMEOUT_MS=10_000L` | Service side |
| Self-upgrade timeout | `SELF_OTA_TIMEOUT_MS = 15 * 60_000L` | Wait for the `self_ota` terminal state |
| Notification channel / foreground ID | `box_self_ota_channel` / `FOREGROUND_ID = 10087` | `foregroundServiceType="connectedDevice"` |

## Notes and Limitations

- **The one-tap fully automatic flow reuses a ready connection**: when the same device's connection is ready it is reused directly, avoiding the case's single-connection conflict; switching devices closes the old connection first and then creates a new one.
- **Duplicate-upgrade interception**: when the case's current version and the version core of the firmware to upload are the same, it is judged "already latest" and the upload is blocked outright, avoiding pointless re-flashing.
- **Self-upgrade occupancy check**: when `self_ota` is already active, this round fails and exits immediately; wait for the case-side self-upgrade to finish.
- **Do not interrupt during upload / self-upgrade**: the upload is a long BLE session, and pause / stop sends `upload / abort`; during the self-upgrade the case reboots (terminal state `rebooting`), and a connection drop in this phase is expected.
- **Firmware format restriction**: only `.zip` (the target bin must be locatable inside the package) or `.bin` is supported; other formats error out directly.
- Requires Bluetooth-related permissions and Bluetooth enabled; scanning / connecting is identified by the case's BLE service characteristics.

## Related Files

- [`OtaForCaseService.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseService.java)
- [`OtaForCaseStore.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseStore.java)
- [`OtaForCaseTestActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForCaseTestActivity.java)
- [`CaseBleGattClient.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/CaseBleGattClient.java)
- [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) (`OtaForCaseService`: `foregroundServiceType="connectedDevice"`)
