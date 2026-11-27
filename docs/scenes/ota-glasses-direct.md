**English** | [简体中文](../zh-CN/scenes/ota-glasses-direct.md)

# Scene: Upgrade Glasses Firmware via a Direct Phone-to-Glasses Connection (Direct OTA)

## Overview

This scene describes the complete flow in which **the phone establishes a direct link with the glasses (H6)**, pushes the full firmware package to the glasses, and triggers the upgrade.

- **Applicable model / firmware prerequisites**: H6 glasses, and **the glasses firmware must be 2.0+** to support direct phone upgrade; the accompanying integration SDK is **VenusSDK v2.0.1** (`VenusSDK_v2.0.1-master_a9213cc_release.aar`).
- **Hosting components**:
  - Foreground page: [`OtaForGlassesActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesActivity.java)
  - Business Service: [`OtaForGlassesService.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesService.java)
  - State store: [`OtaForGlassesStore.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesStore.java)
- **Related documents**: for other upgrade methods, see [Upgrade Glasses Firmware via the Case](./ota-glasses-via-case.md) and [Upgrade the Case's Own Firmware](./ota-case.md); for device connection and basic SDK capabilities, see [Device Capabilities - H6](../device-api-h6.md).

## Interaction with the Device

### How the Upgrade Package Is Transferred

1. Based on the firmware information sent by the server, the page obtains the "direct package": `LatestFwInfoV2.getDirectPackage()`, and downloads it to `getExternalFilesDir("VenusOTATemp")` via `HttpRequestV1.downloadFirmware(params, dir, callback)` (`params` is `id` + `type`).
2. The downloaded result is the **uncompressed original upgrade package**; the page does no processing and passes the path directly to `OtaForGlassesService` via `EXTRA_PACKAGE_PATH`.
3. The Service performs unified extraction and verification (`preparePackage` → `extractAndBuildPreparedPackage`):
   - Extract with `SevenZFile` into `getFilesDir()/ota/direct/prepare/<timestamp>/`;
   - Locate the three components in the extraction result: `payload.7z`, `payload.7z.sha256`, `payload.7z.sig`;
   - Read the expected value from `.sha256` and compute the actual SHA256 of the payload; **any mismatch means failure** (`ota_direct_sha_mismatch`).
4. The Service assembles payload + sha256 + sig into a full-package bundle, uploads it to the device over the **OTA data channel (OtaChan)**, and waits for the device to return `SEG_UPLOADED` (the device has completed CRC/MD5/extraction verification) as confirmation.

### SDK Capabilities / Protocols Used

- Link and data channel: `VNTwin` (`startOtaChan(device)` / `stopOtaChan()` / `getOtaChanState()` / `isOtaChanRunning()`), with the data-channel state callback `VNTwinOtaChanListener`.
- Upgrade command protocol: `SEG_PREPARE`, `START`, `REBOOT`, `QUERY` (device stages are expressed with `VNTwin.OTA_STAGE_*`, e.g. `OTA_STAGE_SEG_UPLOADED`); boot2-related items use `VNTwin.BOOT2_KIND_*`, `OtaBoot2Bundle`, `OtaPackageBundle`.
- Exception types: `OtaPrepareBusyException`, `OtaNoMemException`, `OtaProtocolException`, `OtaRelayTimeoutException`, `OtaLinkUnavailableException`, `OtaFileOpenBusyException`.
- State query: `DeviceManager` (`getBattery()`, `requestSystemStatus(...)` to obtain `VNSystemStatus`, `getDeviceConnectionStage()`, `isLinkHandshakeReady()`).

### Device `stage` Transitions

The diagram below reflects the actual handling in `OtaForGlassesService`: besides the mainline `stage` progression, it also depicts the key branches that change the next action.

```mermaid
flowchart TD
    Idle["OTA_STAGE_IDLE (0)\ndevice idle"] -->|App: upload full package| Upload["OTA_STAGE_SEG_UPLOAD (1)\nfull package uploading"]
    Upload -->|QUERY: poll-wait for device write/verify| Uploaded["OTA_STAGE_SEG_UPLOADED (2)\nfull package received"]
    Uploaded -->|App: START| Verifying["OTA_STAGE_SEG_VERIFYING (3)\ndevice verifying"]
    Verifying -->|QUERY: poll-wait for device progress| Upgrading["OTA_STAGE_SEG_UPGRADING (4)\ndevice flashing"]
    Upgrading -->|QUERY: poll-wait for device progress| LapPending["OTA_STAGE_LAP_BTH_PENDING (5)\nstage in progress"]
    LapPending -->|QUERY: poll-wait for device progress| RapDone["OTA_STAGE_RAP_BTH_DONE (6)\nstage in progress"]
    RapDone -->|QUERY: poll-wait for device progress| Backing["OTA_STAGE_SEG_BACKING_UP (7)\ndevice backing up"]
    Backing -->|QUERY: poll-wait for device progress| CompletePending["OTA_STAGE_COMPLETE_PENDING (8)\nawaiting completion confirmation"]
    CompletePending -->|QUERY: poll-wait for device completion| Complete["OTA_STAGE_COMPLETE (11)\nupgrade complete"]

    Uploaded -. START returns 0x09 .-> Boot2["BOOT2_REQUIRED (0x09)\nback to PREPARING"]
    Boot2 -->|App: boot2 session| Boot2Refresh["boot2 flashing + REBOOT + PREPARE refresh re-check"]
    Boot2Refresh -->|App: re-upload main package| Reupload["re-check passed\nre-upload main package"]
    Reupload -->|App: SEG_PREPARE/upload| Upload
    Boot2Refresh -. re-check failed .-> Boot2Fail["end this round\nboot2 not effective"]

    Upgrading -. specific model/package type .-> RapPending["OTA_STAGE_RAP_BTH_PENDING (12)\nawaiting REBOOT wrap-up"]
    RapPending -->|App: REBOOT| Reboot["send REBOOT\nawait link drop and reconnect"]
    Reboot -->|QUERY: poll-wait for post-reboot device execution| CompletePending

    Idle -. QUERY/START judged abnormal .-> AbortRetry["OTA_STAGE_ABORT_NEED_RETRY (10)\nneeds cleanup, re-transfer, or power-cycle restart"]
    Verifying -. execBytesDone 300s zero progress .-> Stalled["stalled branch\nexit exec window"]
    Upgrading -. execBytesDone 300s zero progress .-> Stalled
    Stalled -->|App: re-transfer file| RetryUpload["recommend re-transferring the file"]
```

| `stage` | Typical meaning | What drives progress to the next state | How `Service` handles it | Recommended handling |
| --- | --- | --- | --- | --- |
| `OTA_STAGE_IDLE (0)` | Device idle, no upgrade record to continue | **App initiates upload**; in special re-check scenarios it may also be classified as "no upgrade needed" | Allows starting the transfer; if it appears on the re-check path after `START=0x01` with `bundleLen=0` and `exec=0/0`, it is classified as "already the latest version" | Handle this combination as "no upgrade needed"; do not send `START` again |
| `OTA_STAGE_SEG_UPLOAD (1)` | Phone is transferring the full package to the device | **QUERY poll-wait for device write/verify** | In the post-upload window; on an upload anomaly it also sends one more `QUERY`; if the device already has the same package as `SEG_UPLOADED`, it continues as a successful upload | Keep polling; only after the post-upload window ends decide whether to re-transfer |
| `OTA_STAGE_SEG_UPLOADED (2)` | Device has received the full package but has not executed it yet | **App sends `START`** | This is the key node at which `START` may be sent; if after `START=0x01` the re-check is still `stage=2`, the Service automatically re-probes `START` once | In the same-package scenario, continue the upgrade; do not perform cleanup |
| `OTA_STAGE_SEG_VERIFYING (3)` | Device is verifying the full package | **QUERY poll-wait for device progress**; if stalled, fall back to App re-transfer | Continues normal polling; if `stage|exec|lastError` stays unchanged for **300s** in a row, it enters the stalled branch. When `exec=0` it first `ABORT`s to clear residual records; otherwise it exits the exec window as "stalled with on-site state preserved" | After prolonged zero progress, the page's retry entry should preferentially choose re-transferring the file |
| `OTA_STAGE_SEG_UPGRADING (4)` | Device is flashing | **QUERY poll-wait for device progress**; if it hits `stage=12`, the App sends `REBOOT` instead; if stalled, fall back to App re-transfer | Same as `stage=3`: normal polling; if zero progress for **300s** in a row, it hands back two options, "re-push the full package / stop the upgrade" | Do not judge a long idle period at `stage=4` as success |
| `OTA_STAGE_LAP_BTH_PENDING (5)` | Left-side stage in progress | **QUERY poll-wait for device progress** | Still a continuable stage on the execution chain; the Service keeps polling | Keep polling; do not re-transfer |
| `OTA_STAGE_RAP_BTH_DONE (6)` | Right-side bridging stage has reached its completion point | **QUERY poll-wait for device progress** | The Service still treats it as "in progress"; the execution amount at this stage may not grow for a long time, so do not directly judge it as failure | The page display should not mark this state as stuck |
| `OTA_STAGE_SEG_BACKING_UP (7)` | Device is backing up | **QUERY poll-wait for device progress** | Continues normal polling; if it hits the backup-leg self-healing window (`udataPending!=0 && udataPhase=2`), the stall threshold is relaxed from **300s** to **900s** | The stall threshold for the backup stage is higher than for `stage=3/4` |
| `OTA_STAGE_COMPLETE_PENDING (8)` | Device is waiting for the final completion confirmation | **QUERY poll-wait for device completion** | Completion cannot be judged from `stage=8` alone; the Service also verifies that `bundleLen` equals this session's main package and that `execBytesTotal>0` | The page copy should use "awaiting final confirmation" and not directly mark it as complete |
| `OTA_STAGE_ABORT_NEED_RETRY (10)` | Device requests a retry, carrying error-code classification info | First **QUERY / error-code classification**, then decide whether the **App sends `ABORT`** or the **App re-transfers** | If there is no progress for **288s** in a row, the Service automatically `ABORT`s to clear the record and confirms `Idle` twice; it also splits by `lastError` into three categories: "manual handling needed / clear record then re-transfer / auto `START` to continue flashing" | Read `otaFailureGuide` first; the common handling is cleanup followed by re-transfer |
| `OTA_STAGE_COMPLETE (11)` | Device has finished the upgrade | **App does the final wrap-up** (enter `FINALIZING`, clear the record again) | It still must pass the "main-package consistency check" to truly wrap up; after passing it enters `FINALIZING`, then sends one more `ABORT` to clear the record | Only when `stage=11` and the main package is consistent does the page mark it as finally complete |
| `OTA_STAGE_RAP_BTH_PENDING (12)` | Device is stopped at a wrap-up point that requires `REBOOT` | **App sends `REBOOT`**, then **QUERY poll-waits for post-reboot device execution** | The Service sends `REBOOT`, waits for link drop and reconnect, then enters the wrap-up window; for a mixed package this only means **phase1** is complete, so the progress must not be set to 100% directly | This state is not a failure state; the page should prompt "awaiting post-reboot execution" |

### Key Service Branching Rules

| Trigger condition | Actual `Service` action | How to interpret it during integration |
| --- | --- | --- |
| `START` returns `0x09 BOOT2_REQUIRED` | Does not perform a duplicate `START`. The flow returns to `PREPARING` and runs boot2 flashing, `REBOOT`, and a `PREPARE` refresh re-check in order; **after the re-check passes, re-upload the main package** | `BOOT2_REQUIRED` means the current main-package record cannot be reused directly; integration handling should follow "after boot2 is completed, re-transfer the main package" |
| `START` returns `0x01` | Waits **4s**, then `QUERY`s before branching: `stage=10` goes to error-code classification wrap-up, `stage=2` auto re-probes `START` once, `stage=12` switches to `REBOOT` wrap-up, and `Idle(0)+bundleLen=0+exec=0/0` is classified as "already the latest version" | `0x01` is not handled as a generic failure; you must first complete the second re-check, then decide to continue flashing, wrap up, or skip the upgrade |
| `stage=3/4` and `execBytesDone` unchanged for a long time | If `stage|exec|lastError` stays unchanged for **300s** in a row, the stall logic triggers; if `exec=0`, it first `ABORT`s to clear residual records and then moves to re-transfer on success; if there is already execution progress, it exits the exec window as "stalled with on-site state preserved" | In the current sample project, after 300s of zero progress it moves into the re-transfer logic; the page's retry entry should preferentially choose re-transferring the file |
| `stage=12` | First displays the wrap-up as phase1, then sends `REBOOT`; for a mixed package it keeps the current phase1 percentage and waits for the device to reboot before continuing phase2 | `stage=12` means "awaiting post-reboot execution" and is not a completion state |
| `stage=8/11` | The main package is considered complete only when `bundleLen` equals this session's uploaded main package and `execBytesTotal>0` or the execution amount is already full | `stage=8/11` cannot be directly equated with completion; it must be judged together with main-package consistency |

### What Commands the App Should Send on Zero Progress

The table below defines the App's follow-up commands under the **zero progress / long unchanged** branch.

| Trigger condition | What the Service does internally first | Next command the App should send | Notes |
| --- | --- | --- | --- |
| `stage=3/4` and `execBytesDone=0` unchanged for **300s** in a row | The Service first calls an internal `ABORT` to clear residual records on the device side and waits for two consecutive `Idle(0)` results; then it sets `FAILED` and writes `otaFailureGuide` (the dead session has been cleaned up) | **Re-transfer the file**: `ACTION_OTA_TRANSFER_EXTERNAL`, carrying `EXTRA_PACKAGE_PATH` | This branch indicates a leftover session from the previous round and that the device-side record has been cleared; at this point do not send `ACTION_OTA_START_DIRECT` |
| `stage=3/4` and `execBytesDone>0` unchanged for **300s** in a row | The Service does not forcibly destroy the on-site state; it only throws `OtaExecStalledException`, sets `FAILED`, and writes "stalled with on-site state preserved" guidance | **Prefer re-transferring the file**: `ACTION_OTA_TRANSFER_EXTERNAL`, carrying `EXTRA_PACKAGE_PATH` | When `otaFailureGuide` exists, the page button enters the re-transfer entry; this is the current sample project's default handling |
| `stage=10` with no progress for **288s** in a row, or classified as "clear record then re-transfer" | The Service automatically `ABORT`s to clear the record, sets `FAILED` after confirming a return to `Idle`, and writes `otaFailureGuide` | **Re-transfer the file**: `ACTION_OTA_TRANSFER_EXTERNAL`, carrying `EXTRA_PACKAGE_PATH` | The main handling for `stage=10` is re-transfer; the App does not need to send an extra `ABORT` |
| `START=0x01` and `QUERY` still shows `stage=2` after 4s | The Service automatically re-probes `START` once internally | **At this point the App does not need to send extra commands** | This branch is auto-continued by the Service, so the App does not need to send a second `START` |
| `stage=12` (`RAP_BTH_PENDING`) | The Service sends `REBOOT` internally, waits for link drop and reconnect, then enters the wrap-up window | **At this point the App does not need to send extra commands** | The page only needs to show "awaiting post-reboot execution" and does not enter the re-transfer path |
| `FAILED` **without** `otaFailureGuide`, with `otaUploadCompleted=true` | This is usually "upgrade unconfirmed", not "transfer must be redone" | **Only retry the upgrade**: `ACTION_OTA_START_DIRECT` | This is one of the few failure states in which `START` should be continued; the page button logic branches this way too |

### Battery and State Checks

Before the transfer/upgrade entry, a **dual battery check** is performed:

- **Glasses battery ≥ 70%** (`MIN_GLASSES_BATTERY_FOR_OTA = 70`); prefer the `DeviceManager.getBattery()` cache; when it reads unknown (`-1`), asynchronously refresh once via `requestSystemStatus`; a timeout of `BATTERY_READ_TIMEOUT_MS = 10_000L` is treated as a "read failure" and blocks the flow, **with no charging exemption**.
- **Phone battery ≥ 30%** (`MIN_PHONE_BATTERY_FOR_OTA = 30`), read via the `ACTION_BATTERY_CHANGED` broadcast.

## Silent Transfer

Silent transfer means: when the user has not actively entered the upgrade page, the App **completes the acquisition and transfer of the upgrade package in advance in the background** (download the full package → transfer it to the device and write it), so that the device side meets the "ready to upgrade" condition, thereby shortening the wait after the user formally taps "Upgrade". **It is disabled by default and is not part of the main flow.**

- **Disabled by default**: controlled by the switch `FirmwareUpdateNoticeManager.isSilentOtaEnabled()`, with the key name `fw_update_silent_ota_enabled` and the default value `false` (`MmkvUtil.decode(..., false)`). When it is not enabled, silent transfer is not entered and the foreground manual upgrade flow is unaffected.
- **Trigger path**: after the firmware-detection side (the 12h detection cadence of `FirmwareUpdateNoticeManager`) confirms a new version and the switch is on, it sends `ACTION_SILENT_PREPARE` to `OtaForGlassesService` (carrying `EXTRA_FW_INFO_JSON`); the Service re-checks the switch in `onStartCommand` and, if it is not enabled, ignores it directly and logs.
- **Silent execution**: `handleSilentPrepare` parses the firmware info → phone/glasses battery gating (phone ≥ `MIN_PHONE_BATTERY_FOR_OTA = 30`, glasses ≥ `MIN_GLASSES_BATTERY_FOR_OTA = 70`) → sets `DIRECT_PHASE_DOWNLOADING` to download the full package (wait timeout 5 minutes) → reuses the transfer logic to send the package to the device; fully silent, no prompt on error, logs only.
- **On completion**: if it lands on `DIRECT_PHASE_TRANSFER_DONE` / `ALREADY_LATEST`, after `verifyAndMarkSilentReady()` re-checks that "cloud latest == staged version" and passes, it sets "silent ready" (`OtaForGlassesStore.markSilentReady`); the home page then shows "new version ready, upgrade directly", and tapping "Upgrade now" skips the first two steps; if not completed, it resets the silent state and removes the foreground notification, leaving no residue.
- **Cancel**: `ACTION_SILENT_CANCEL` takes effect only when there is an in-flight silent task — it interrupts the download, `abortAndWaitIdle()` clears the device-side record, resets the silent state, and removes the foreground notification; **when silent is already ready (awaiting upgrade), cancel is ignored to protect the ready result**.
- **Applicable scenarios and cautions**:
  - Applies to scenarios where the user is not sensitive to "prefetching the upgrade package in the background" and wants a faster formal upgrade; weigh background traffic and battery consumption.
  - Silent is a cloud business path: on trigger it resets the local debug flag and clears this device's leftover unfinished records, avoiding interference with the "upgrade incomplete" recovery dialog.
  - When the criteria are not met (insufficient battery / no direct package / abnormal directory), it waits for the next detection on the 12h cadence; only "battery not yet reported"-type transient not-ready states use a short window (about 2 minutes) for retry.

## State Detection and Recovery After an Abnormal App Exit During OTA

To improve upgrade continuity, after the App exits abnormally during OTA (process killed / page exited / disconnected), on re-entry it **detects an unfinished session on the device side and guides continuation**.

- **Persistent marker**: when entering transfer/upgrade, the Service registers an "unfinished upgrade" (including the target version and package path) via `OtaForGlassesStore.markUpgradePending(sn)`; it is cleared on normal wrap-up or when the device is already idle (`clearUpgradePending` / `discardPendingUpgrade`).
- **Detection entry**: the home page sends `ACTION_PROBE_RESUME` when the link and login are ready and an unfinished record exists locally (`HomeActivity`, sent only once each time).
- **Service detection rules** (`handleProbeResume`, with strict criteria):
  - If this upgrade session is still in progress (`isDirectSessionActive()`), skip detection to avoid contending with the flow itself for the command channel.
  - If the link has not handshaken, wait until `DeviceConnectionStage.HANDSHAKE_READY`, with a timeout of `CONNECT_TIMEOUT_MS = 25_000L`.
  - Version consistency re-check: the cloud's latest direct version must match the registered target version, otherwise the unfinished record is cleared; when the cloud has no valid response, conservatively keep it and wait for the next detection.
  - When `QUERY` has no valid response frame (`tryQueryOtaOnce()` returns `null`), make no judgment and keep the record; when `QUERY` explicitly reports `OTA_STAGE_IDLE (0)`, the device is idle, so clear the local record.
  - **Transfer-type stages (`SEG_UPLOAD (1)` / `SEG_UPLOADED (2)`) do not pop up the "upgrade incomplete" dialog** — their meaning is "transfer complete, awaiting upgrade"; after an abnormal disconnect and reconnect, the App often falls back to this stage, and a dialog would confuse the user; at this point only keep the upgrade entry / red dot.
  - When an unfinished session is confirmed (execution-type stage), `store.setResumeDetected(pendingPackagePath)`; the home page then shows the "upgrade incomplete, continue?" dialog, and tapping "Continue" enters the firmware page via `OtaForGlassesActivity.buildResumeIntent(...)` with `EXTRA_RESUME_UPGRADE` to continue.
- **Page cooperation**: when entering from the recovery dialog (`mResumeEntry`), the page sends `ACTION_DETACH_NOTIFICATION` in `onResume` to remove the foreground notification left over from the silent stage; in the in-flight working state, the Service decides whether to keep the notification.
- **Static package path as a fallback source**: when silent is ready, the original package path has already been saved locally (`markSilentReady(sn, version, stagedPath)`); after a process restart, if the in-memory package path is lost, the upgrade is re-initiated based on this (`resolveBoot2RestartPackagePath` also falls back to referencing this path).

## Key Classes and Call Chain

```
OtaForGlassesActivity (foreground page / step bar / battery gating)
        │  startForegroundService + Action
        ▼
OtaForGlassesService (business state machine / extraction verification / upload / upgrade orchestration / polling)
        │  read/write snapshot (singleton, coalesced notifications)
        ▼
OtaForGlassesStore (Snapshot + Listener, broadcasts to the page)
```

- Foreground entry → Service: `ACTION_OTA_TRANSFER_EXTERNAL` (with `EXTRA_PACKAGE_PATH`; the local debug entry additionally carries `EXTRA_LOCAL_PACKAGE`) triggers "transfer"; `ACTION_OTA_START_DIRECT` triggers "upgrade"; `ACTION_REFRESH_STATUS` refreshes the runtime state; `ACTION_STOP_POLLING` stops exec-window polling; `ACTION_PROBE_RESUME` detects an unfinished session (initiated by the home page); `ACTION_DETACH_NOTIFICATION` removes the foreground notification (effective in non-in-flight stages).
- Silent transfer → Service: `ACTION_SILENT_PREPARE` (with `EXTRA_FW_INFO_JSON`) prefetches and transfers in the background; `ACTION_SILENT_CANCEL` cancels the in-flight silent task. Both require the silent switch to be on (`isSilentOtaEnabled()`, disabled by default).
- Service → page: via the `OtaForGlassesStore` singleton + `Listener.onSnapshotChanged(Snapshot)`; the page registers in `onResume` and unregisters in `onPause`, and renders according to `snapshot.directPhase`.

## Key Flows

1. **Download**: the page taps "Download" → `downloadFirmware()` → progress callbacks drive the UI; on completion it enters `TRANSFER_READY` (the full package exists locally, awaiting transfer).
2. **Transfer (including device preparation)**: tap "Start Transfer" → battery gating passes → `ACTION_OTA_TRANSFER_EXTERNAL`:
   - The Service first sets `DIRECT_PHASE_PREPARING`, running `ensureDirectUpgradeLink()`, `resolveDirectPackage()`, and the session pre-check;
   - It does not enter main-package transfer until the **boot2 pre-check / boot2 flashing** is complete;
   - Only after preparation is confirmed does it set `DIRECT_PHASE_TRANSFERRING` and upload the full package; after the device returns `SEG_UPLOADED` it sets `DIRECT_PHASE_TRANSFER_DONE`.
   - If the device returns `SEG_PREPARE SKIP` (it already holds the same full package) or the re-check is empty after `START` is rejected with `0x01` → it ends as "already the newer version" and sets `DIRECT_PHASE_ALREADY_LATEST` (**not handled as a failure, and `START` is not sent again**).
3. **Upgrade**: tap "Start Upgrade" → battery gating passes → `ACTION_OTA_START_DIRECT`:
   - Sets `DIRECT_PHASE_UPGRADING` and executes `START`; if it returns `0x09 BOOT2_REQUIRED`, it automatically performs boot2 pre-flashing and retries (meanwhile returning to `PREPARING` and showing "preparing");
   - After `START` succeeds, the Service **sends one `QUERY` every 2s** in the exec window to poll the stage (`stagePolling`);
   - On completion it does a `REBOOT` re-check and wrap-up, enters the transitional state `DIRECT_PHASE_FINALIZING` (clearing the device-side upgrade record and confirming the device returns to idle), and finally sets `DIRECT_PHASE_DONE`.
4. **Failure and retry**:
   - The Service sets failure to `DIRECT_PHASE_FAILED` and may write `otaFailureGuide` (e.g. `0x84 NO_MEM` guides a **power-cycle restart**; `stage=10` automatically clears the device-side record and then guides re-pushing the same package);
   - In the page's "failed" state the button can still be tapped to retry: if it carries handling guidance or the transfer is incomplete → retry from **transfer** (`ACTION_OTA_TRANSFER_EXTERNAL`); if the transfer is complete and only the upgrade is unconfirmed → only **retry the upgrade** (`ACTION_OTA_START_DIRECT`).
   - During the exec-window polling stage the page provides a "Stop Upgrade" entry (`ACTION_STOP_POLLING`); after stopping it wraps up as "upgrade unconfirmed" and can be retried.
5. **Progress callbacks**: the transfer/upgrade percentage is written to `snapshot.otaUploadProgress` (0–100) and refreshes the page's progress bar and step bar via the Store's coalesced notification (`NOTIFY_COALESCE_MS = 100L`).

### boot2 and Subsequent Main-Package Flow Handoff

When `START` returns `0x09 BOOT2_REQUIRED`, the device has already cleared the main-package record, so the Service always restarts as a "new full-package upgrade round" to avoid repeated operations caused by reusing an invalidated upload snapshot:

1. `runBoot2FullSession()` completes boot2 flashing + `REBOOT` + link reconnection and re-check (`START` returning `0x03 ALL_SKIP` is treated as an idempotent pass and does not count as failure).
2. `restartMainUpgradeAfterBoot2(preservedSilentReadyPath)`:
   - `resolveBoot2RestartPackagePath(...)` resolves a rebuildable original package path (priority: this session's input package → unfinished-record package → silent-ready saved path → silent-ready);
   - `markUpgradePending(restartPackagePath)` repoints the unfinished record to the rebuildable original package;
   - `resetMainPackageStateForBoot2Restart()` discards the old main-package runtime state (`clearPreparedPackage`, `cachedUploadedBundleBytes = -1`, `markPendingBundleBytes 0`);
   - Re-`prepare`s and **re-transfers the full package**, then sends `START` again.
3. Before upload there is also a `ensureBoot2ReadyBeforeUpload()` pre-check (entry read-only detection blocks blind PREPARE sends → PREPARE with no response frame / `READ_FAIL` aborts → `NOT_CHECKED` re-probes once → `VENDOR_DORA` chained boot2 flashing → re-PREPARE re-check after flashing); if it does not pass, it does not enter main-package transfer.

### Known Issues and Self-Healing (Integration-Related)

| Symptom | Fix implementation (source) | Integration impact |
| --- | --- | --- |
| Re-transfer stuck at "transferring 0%" | `closeStaleRemoteFileSession()`: when the process is swiped away from "recent tasks", leaving a half-open FILE session on the device side, it sends `VNTwin.closeRemoteFile(FILE_UPLOAD_SESSION_ID = 0)` again to clean up; if necessary, `restartOtaChanForCleanRetransmit()` cold-restarts the OTA data channel | No extra App intervention is needed before re-transfer; the Service self-heals; the integration side should not directly judge failure just because progress stays at 0% for a long time |
| Stuck at 100% | `restoreUploadedBundleBytesIfNeeded()` restores this session's uploaded main-package size from the persistent record (`registerUploadedBundleBytes` writes it locally), for `isMainPackageSettled` to judge completion | After 100%, completion is still judged by `stage` + main-package consistency together; progress equal to 100 is not treated as completion |
| Abnormal response frame misjudged as failure | `START`'s `-1` (no valid response frame) is handled the same as `0x01`, as "result unknown", entering a second re-check instead of directly judging failure | Neither `0x01` nor `-1` is a terminal failure; a re-check must be completed before deciding to continue flashing, wrap up, or re-transfer |
| Notification lingering | `detachForegroundNotification()` cancels both `FOREGROUND_ID = 10088` and `RESULT_NOTIFICATION_ID = 10089`; the success terminal state no longer posts a notification; `ACTION_DETACH_NOTIFICATION` only removes the notification in non-in-flight stages | The integrator does not need to clean up notifications itself; when entering the page from the recovery entry, the Service decides whether to keep the notification |
| Entry context lost | The transfer entry uses `EXTRA_LOCAL_PACKAGE` to mark a local debug package (`localMode`); the recovery entry uses `EXTRA_RESUME_UPGRADE` (`mResumeEntry`); the silent entry resets the local flag | When building the Intent, correctly include extras such as `EXTRA_PACKAGE_PATH` / `EXTRA_LOCAL_PACKAGE` / `EXTRA_FW_INFO_JSON` per entry to avoid context confusion |

## Key Parameters and Configuration

| Parameter | Value (source) | Notes |
| --- | --- | --- |
| Upgrade package download directory | `getExternalFilesDir("VenusOTATemp")` | The page downloads the original full package (`OtaForGlassesActivity`); `MyApplication` also pre-creates the `VenusOTA` external directory |
| Extraction working directory | `getFilesDir()/ota/direct/prepare/<timestamp>` | Service extraction and sha256 verification (`OtaForGlassesService`) |
| Full package composition | `payload.7z` / `payload.7z.sha256` / `payload.7z.sig` | Missing any one means failure |
| Glasses battery minimum | `MIN_GLASSES_BATTERY_FOR_OTA = 70` | Unit: % |
| Phone battery minimum | `MIN_PHONE_BATTERY_FOR_OTA = 30` | Unit: % |
| Battery refresh timeout | `BATTERY_READ_TIMEOUT_MS = 10_000L` | Async refresh when the glasses battery is unknown |
| Direct-flow phases | `DIRECT_PHASE_IDLE`(0) / `TRANSFERRING`(1) / `TRANSFER_DONE`(2) / `UPGRADING`(3) / `DONE`(4) / `FAILED`(5) / `ALREADY_LATEST`(6) / `FINALIZING`(7) / `PREPARING`(8) / `DOWNLOADING`(9) | `OtaForGlassesStore` constant |
| Session origin | `SESSION_ORIGIN_NONE`(0) / `STAGED`(1) / `FULL`(2) | `OtaForGlassesStore` constant |
| Polling interval | `STAGE_POLL_INTERVAL_MS = 2_000L` | One `QUERY` every 2s |
| Link/handshake timeout | `CONNECT_TIMEOUT_MS = 25_000L` | Maximum wait for `HANDSHAKE_READY` in recovery detection |
| Upload confirmation window | `UPLOAD_STAGE_WINDOW_MS = 150L * STAGE_POLL_INTERVAL_MS` | Wait for `SEG_UPLOADED`, about 300s |
| Execution window | `EXEC_WINDOW_MS = 1_380L * STAGE_POLL_INTERVAL_MS` | Wait for device flashing after START, about 2760s |
| Notification channel / foreground ID | `h6_direct_ota_channel` / `FOREGROUND_ID = 10088` | `foregroundServiceType="connectedDevice"` |
| Result notification channel / ID | `h6_direct_ota_result_channel` / `RESULT_NOTIFICATION_ID = 10089` | Failure-result notification; canceled together during terminal wrap-up |
| Silent switch | `KEY_SILENT_OTA_ENABLED = "fw_update_silent_ota_enabled"` (default `false`) | `FirmwareUpdateNoticeManager.isSilentOtaEnabled()` |

## Cautions and Limitations

- **The battery thresholds cannot be bypassed**: glasses < 70% or phone < 30% is always blocked; a glasses battery read failure (including timeout) is likewise blocked, with no charging exemption.
- **Do not exit the page during transfer/upgrade**: under `DIRECT_STATE_PREPARING / TRANSFERRING / UPGRADING / FINALIZING` the back key triggers a second confirmation; `FINALIZING` is the transitional state before "upgrade complete", and exiting may affect device-side record clearing.
- **The upgrade package is reused only within the same page session**: leaving the page may discard it (`clearPreparedPackage`), preventing a later entry (which may have detected a new version) from reusing the old package and skipping the download.
- **The OTA data channel must be explicitly released**: on entering a terminal state (complete / already newer / failed) the Service calls `releaseOtaChan()`; if the channel is not released, it blocks audio capture for subsequent voice-business flows.
- **Already the latest version does not count as failure**: when `SEG_PREPARE SKIP` / `START` rejected with `0x01` leaves no package to upgrade, the page presents it as "already the newer version" and does not offer repeated retries.
- **Right-ear data-area corruption soft prompt**: when the entry pre-check window finds a `rap_fs_mount` anomaly, the page prompts "corrupted, needs re-flashing" at most once per session.
- **Silent transfer is disabled by default**: `isSilentOtaEnabled()` defaults to `false`; when it is not enabled there is no background prefetch; integrators and testers must explicitly turn on this switch to verify silent transfer.
- **Abnormal-exit recovery depends on the persistent marker**: recovery detection is based on `OtaForGlassesStore.isUpgradePending(sn)`; it prompts to continue only when the cloud version matches and `QUERY` is not idle, and it does not show a dialog in transfer-type stages. If there is no local unfinished record, it neither detects nor shows a dialog.
- Direct upgrade is supported only on H6; H3 is not supported.
- This Service is a foreground service with `START_STICKY`; on destruction `markIdle` resets the flow stage, preventing the next entry from showing the previous terminal state.

## Related Files

- [`OtaForGlassesActivity.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesActivity.java)
- [`OtaForGlassesService.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesService.java)
- [`OtaForGlassesStore.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaForGlassesStore.java)
- [`OtaUploadResult.java`](../../app/src/main/java/com/jueyuantech/glasses/scene/ota/OtaUploadResult.java)
- [`LatestFwInfoV2.java`](../../app/src/main/java/com/jueyuantech/glasses/net/bean/v2/LatestFwInfoV2.java), [`LatestFwRspV2.java`](../../app/src/main/java/com/jueyuantech/glasses/net/bean/v2/LatestFwRspV2.java)
- [`FirmwareUpdateNoticeManager.java`](../../app/src/main/java/com/jueyuantech/glasses/FirmwareUpdateNoticeManager.java)
- [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) (`OtaForGlassesService`: `foregroundServiceType="connectedDevice"`)
