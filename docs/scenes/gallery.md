**English** | [简体中文](../zh-CN/scenes/gallery.md)

# Gallery

> Host page: [GalleryActivity.java](../../app/src/main/java/com/jueyuantech/glasses/GalleryActivity.java) (extends `VenusAppBaseActivity`).
> Device capability facade: [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) (routes by model to `H6DeviceManagerImpl` / `H3DeviceManagerImpl`).

## Scene goals

This scene covers: **importing photos from the phone to display on the glasses, and managing on-device gallery files**. The concrete device interactions are:

1. List the **on-device gallery files** (`DeviceManager.requestFileList`) and merge them into a single list with the images in the local directory `getExternalFilesDir("VenusImage")`.
2. Select a photo and have the **glasses display** it (H6 goes through `GalleryExtClient.sendSetGalleryFile`, H3 goes through `VNCommon.setGalleryFile`).
3. **Write/send a local photo to the device** (H6 chunks via `requestWriteFile`, H3 via `IVNFileUploadTask`).
4. Manage on-device files: delete (`requestRemoveFile`), clear the gallery directory (`requestClearFolder`), query free space (`requestRomUsage`).
5. Switch the glasses view when entering/leaving the scene (`requestSetView`).

> This scene **does not do "download device photos to the phone"** (the source has no download action); remote files only show metadata.
> Logic unrelated to device interaction (gallery picker, thumbnails, list refresh, import compression, etc.) is covered in "Implementation reference" at the end.

## Device interaction entry points

All device operations go uniformly through the `DeviceManager` facade, which forwards them to the underlying implementation by model:

| Purpose | Facade method |
| --- | --- |
| List device files | `requestFileList(int fileType, cb)` / `requestFileList(String dir, cb)` |
| Query whether the device has a file | `requestIsFileExist(File, int, cb)` / `requestIsFileExist(File, String, cb)` |
| Write (upload) a file | `requestWriteFile(VNFile, cb)` |
| Delete a device file | `requestRemoveFile(VNFile, cb)` |
| Clear a device directory | `requestClearFolder(int, cb)` / `requestClearFolder(String, cb)` |
| Query free space | `requestRomUsage(cb)` |
| Show/hide upload progress (H6 only) | `requestSetUploadProgressVisible(visible, cb)` |
| Switch the glasses view | `requestSetView(viewId, cb)` |

Model check: `GalleryActivity.isH6BoundDevice()` = `DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6`.

**View linkage**

- App → device (enter/leave): `notifyVenusEnter()` → `requestSetView(VNConstant.View.GALLERY, ...)`; `notifyVenusExit()` → `requestSetView(VNConstant.View.HOME, null)`. These two callbacks are invoked by [VenusAppBaseActivity.java](../../app/src/main/java/com/jueyuantech/glasses/VenusAppBaseActivity.java) in `onResume` / `onDestroy`; **when entering from the glasses side, `setView` is not called again**.
- Device → App: when the glasses switch to the GALLERY view, `DeviceManager.handleRemoteViewChanged(VNConstant.View.GALLERY)` → `toGalleryAct()` launches `GalleryActivity` (the Intent carries `ENTER_FROM_VENUS=true`).

## H6 integration

H6's gallery has two parallel channels: **file read/write goes through the system file capability** (`DeviceManager` → `FASystemRawClient`, business `File`), while **"have the glasses display a photo" goes through the extension app channel** (`GalleryExtClient`, app `gallery`).

### Key calls

| Purpose | Call | Implementation |
| --- | --- | --- |
| List files | `DeviceManager.requestFileList(vnDir, cb)` | `H6DeviceManagerImpl.requestFileList(String, cb)` → `FASystemRawClient.getFileList(dir, cb)` (biz `File` / cmd `getFileList`) |
| Exists | `DeviceManager.requestIsFileExist(file, vnDir, cb)` | `isFileExist(File, String, cb)` (biz `File` / cmd `isFileExist`) |
| Write (upload) | `DeviceManager.requestWriteFile(vnFile, cb)` | `writeFile(vnFile, cb)` (biz `File` / cmd `writeFile`) |
| Delete | `DeviceManager.requestRemoveFile(vnFile, cb)` | `removeFile(vnFile, cb)` (biz `File` / cmd `removeFile`) |
| Clear directory | `DeviceManager.requestClearFolder(vnDir, cb)` | `clearFolder(String, cb)` (biz `File` / cmd `clearFolder`) |
| Free space | `DeviceManager.requestRomUsage(cb)` | `FASystemRawClient.getRomUsage(cb)` (biz `SystemStatus` / cmd `getRomUsage`) |
| Show/hide upload progress | `DeviceManager.requestSetUploadProgressVisible(visible, null)` | `setUploadProgressVisible(visible, cb)` (biz `SystemControl` / cmd `setUploadProgressVisible`) |
| Select a photo to view | `H6ClientProvider.getInstance().getGalleryClient(listener).sendSetGalleryFile(vnFile, cb)` | `GalleryExtClient` → app `gallery` (appId = `VNConstant.View.GALLERY`) / cmd `setGalleryFile` |
| Build a VNFile | `VNUtils.initVNFile(file, vnDir)` | The directory is taken from `vnDir` |

- The H6 gallery directory is the fixed string `vnDir = "/jyt_d/apps/gallery/images"` (a `GalleryActivity` constant).
- `H6ClientProvider` provides the shared client: `getGalleryClient(listener)` / `releaseGalleryClient(client)`; released in `onDestroy()`. `getGalleryClient` returns `null` when `transport == null` or registration fails.
- H6's `GalleryExtClient.Listener.onPayload` is an empty implementation in this scene, and **does not handle gallery business packets actively sent by the device**.

### Interaction sequence

```mermaid
sequenceDiagram
    participant U as User
    participant A as GalleryActivity
    participant D as DeviceManager
    participant G as GalleryExtClient
    participant V as Glasses(H6)

    Note over A,V: List on-device gallery files
    A->>D: requestFileList(vnDir)
    D->>V: biz File / cmd getFileList(dir)
    V-->>D: VNFile list
    D-->>A: onSuccess(list)

    Note over A,V: Upload a local photo to the device (chunked write)
    U->>A: Long press → Upload to device
    A->>D: requestSetUploadProgressVisible(1)
    loop Every UPLOAD_PKT_SIZE(1024) bytes
        A->>D: requestWriteFile(VNFile{dir=vnDir, PktBean{total,cur,crc32=CRC16-CCITT}})
        D->>V: biz File / cmd writeFile
        V-->>D: onSuccess
        D-->>A: onSuccess → dispatch the next chunk recursively
    end
    A->>D: requestSetUploadProgressVisible(0)
    alt Pending view selection
        A->>G: sendSetGalleryFile(vnFile)
        G->>V: biz gallery / cmd setGalleryFile
        V-->>G: onSuccess
        G-->>A: onSuccess
    end

    Note over A,V: Select a photo for the glasses to display
    U->>A: Tap an image
    A->>D: requestIsFileExist(localFile, vnDir)
    D->>V: biz File / cmd isFileExist
    alt Already exists on the device
        V-->>D: onSuccess
        D-->>A: onSuccess → sendSetGalleryFile
    else Missing on the device (code=14 or msg contains file not exist)
        V-->>D: onError
        D-->>A: onError → show the upload dialog
    end

    Note over A,V: Delete an on-device file
    U->>A: Long press → Remove from device
    A->>D: requestRemoveFile(vnFile)
    D->>V: biz File / cmd removeFile
    V-->>D: onSuccess
    D-->>A: onSuccess → refresh()
```

## H3 integration

H3 does not use the extension app channel; everything is routed through `DeviceManager` to `VNCommon` (VenusSDK): the file system capability uses `VNConstant.VNFile.Type.GALLERY` to specify the gallery type, and "have the glasses display a photo" directly uses `VNCommon.setGalleryFile`.

### Key calls

| Purpose | Call | Implementation |
| --- | --- | --- |
| List files | `DeviceManager.requestFileList(VNConstant.VNFile.Type.GALLERY, cb)` | `H3DeviceManagerImpl.requestFileList(int, cb)` → `VNCommon.getFileList(fileType, cb)` |
| Exists | `DeviceManager.requestIsFileExist(file, VNConstant.VNFile.Type.GALLERY, cb)` | `isFileExist(File, int, cb)` → `VNCommon.isFileExist(file, vnFileType, cb)` |
| Write (upload) | `VNCommon.createFileTransferTask()` → `task.init(localFile, VNConstant.VNFile.Type.GALLERY, listener)` → `task.start()` | Retry on failure with `task.retry()`; progress callback `VNFileUploadListener.onProgress(cur, total)` |
| Delete | `DeviceManager.requestRemoveFile(vnFile, cb)` | `removeFile(vnFile, cb)` → `VNCommon.removeFile(vnFile, cb)` |
| Clear directory | `DeviceManager.requestClearFolder(VNConstant.VNFile.Type.GALLERY, cb)` | `clearFolder(int, cb)` → `VNCommon.clearFolder(vnFileType, cb)` |
| Free space | `DeviceManager.requestRomUsage(cb)` | `getRomUsage(cb)` → `VNCommon.getRomUsage(cb)` |
| Select a photo to view | `VNCommon.setGalleryFile(vnFile, cb)` | Calls the SDK directly, bypassing `GalleryExtClient` |
| Build a VNFile | `VNUtils.initVNFile(file, VNConstant.VNFile.Type.GALLERY)` | The type is the gallery |

- H3 uploads directly with `IVNFileUploadTask` (created by `VNCommon.createFileTransferTask()`), handing the **local raw file + file type** to the SDK, which handles packetization/transfer; `GalleryActivity` only starts it, shows progress and retries.
- H3's `VNConstant.VNFile.Type.GALLERY` is mapped on the `floatair-device` side by [FAFileTypeDirs.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAFileTypeDirs.java) to the device directory `/data/gallery`.
- The progress show/hide method `setH6UploadProgressVisible(...)` has an `isH6BoundDevice()` guard internally, so calling it on H3 is a no-op, and H3 does not show upload progress on the glasses.

### Interaction sequence

```mermaid
sequenceDiagram
    participant U as User
    participant A as GalleryActivity
    participant D as DeviceManager
    participant S as VNCommon(VenusSDK)
    participant V as Glasses(H3)

    Note over A,V: List on-device gallery files
    A->>D: requestFileList(Type.GALLERY)
    D->>S: getFileList(fileType)
    S->>V: request file list
    V-->>S: VNFile list
    S-->>A: onSuccess(list)

    Note over A,V: Upload a local photo to the device
    U->>A: Upload to device
    A->>S: createFileTransferTask() returns IVNFileUploadTask
    A->>S: init(localFile, Type.GALLERY, VNFileUploadListener)
    A->>S: start()
    loop During transfer
        V-->>S: progress
        S-->>A: onProgress(cur,total)
    end
    V-->>S: done
    S-->>A: onComplete()
    alt Pending view selection
        A->>S: setGalleryFile(vnFile)
    end

    Note over A,V: Select a photo for the glasses to display
    U->>A: Tap an image
    A->>D: requestIsFileExist(localFile, Type.GALLERY)
    D->>S: isFileExist(file, vnFileType)
    alt Already exists on the device
        S-->>A: onSuccess → setGalleryFile
    else Missing on the device
        S-->>A: onError → show the upload dialog
    end

    Note over A,V: Delete / clear / free space
    A->>D: requestRemoveFile(vnFile) → VNCommon.removeFile
    A->>D: requestClearFolder(Type.GALLERY) → VNCommon.clearFolder
    A->>D: requestRomUsage → VNCommon.getRomUsage
```

## H6 vs. H3 differences

| Dimension | H6 | H3 |
| --- | --- | --- |
| Model check | `getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` | Everything else goes through `H3DeviceManagerImpl` |
| Select a photo to view | `GalleryExtClient.sendSetGalleryFile` (app `gallery` / cmd `setGalleryFile`) | `VNCommon.setGalleryFile` |
| Gallery directory resolution | Fixed directory string `vnDir = "/jyt_d/apps/gallery/images"` | File type `VNConstant.VNFile.Type.GALLERY` (mapped at the bottom layer to `/data/gallery`) |
| File listing entry | `requestFileList(String dir, cb)` | `requestFileList(int fileType, cb)` |
| Upload implementation | Manually chunk by `UPLOAD_PKT_SIZE = 1024`, `requestWriteFile` per packet, each packet's `VNFile.PktBean` carrying a CRC16-CCITT checksum | `IVNFileUploadTask` (`init` / `start` / `retry`), packetized by the SDK |
| Upload progress display | `requestSetUploadProgressVisible(1)` before upload, `0` on finish; progress shown on the glasses | No such call (the guard makes it a no-op on H3) |
| Client lifecycle | Requires `H6ClientProvider.getGalleryClient` / `releaseGalleryClient` | None |
| Connection data path | `H6DeviceManagerImpl`: `VNCommon.connect(device, VNConstant.DataPath.VER_3)` | `H3DeviceManagerImpl`: `VNCommon.connect(device, VNConstant.DataPath.VER_2)` |
| Screen-off interception | `DeviceManager` intercepts write/delete/clear/progress operations on H6 when the screen is off | No interception |

## Minimum implementation requirements

- The device is bound and the link handshake has completed. On H6, `H6DeviceManagerImpl.onLinkConnected()` must have executed `H6ClientProvider.installTransport(...)` (installing the extension transport after runtime startup), otherwise `getGalleryClient` returns `null`.
- Determine the model: `DeviceManager.getInstance().getBoundDeviceModel()`; H3 is `Constants.DEVICE_MODEL_H3`.
- On H6, a registered `GalleryExtClient` (`isRegistered() == true`) is required before selecting a photo to view; it is released in the page's `onDestroy()`.
- On H3, `VNCommon` must be connected; `GalleryActivity` does not need to hold any H3 client object.
- The local import directory `getExternalFilesDir("VenusImage")` must be readable/writable; only `.jpg` is accepted for import.
- Every device operation must supply a `VNCommonCallBack` (`onDelivered` / `onSuccess` / `onError`); failure handling for view selection and upload relies on `onError`.
- Before uploading, local file preparation (selection or compression) must be completed; both H6 and H3 require the local file to exist, otherwise it prompts directly without issuing a request.

## Implementation reference

| File | Description |
| --- | --- |
| [GalleryActivity.java](../../app/src/main/java/com/jueyuantech/glasses/GalleryActivity.java) | Gallery scene page: list merging, view selection, chunked upload, delete/clear/free space, local import |
| [DeviceManager.java](../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | Device capability facade (file list/exists/write/delete/clear/free space/view/upload progress) |
| [H6DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) | H6 implementation, forwards to `FASystemRawClient` |
| [H3DeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) | H3 implementation, forwards to `VNCommon` |
| [IDeviceManagerImpl.java](../../app/src/main/java/com/jueyuantech/glasses/device/IDeviceManagerImpl.java) | Model implementation interface (defines file/view capabilities) |
| [H6ClientProvider.java](../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) | H6 extension client sharing and lifecycle management |
| [GalleryExtClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/gallery/GalleryExtClient.java) | H6 gallery extension app client (`setGalleryFile`) |
| [FAExtAppClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java) | Extension app client base class (register / send biz requests) |
| [FAAppTransport.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAAppTransport.java) | Extension app transport interface |
| [FASystemRawClient.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java) | H6 system business (cmd wrappers for biz such as `File` / `SystemStatus` / `SystemControl`) |
| [FAFileTypeDirs.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAFileTypeDirs.java) | File type to device directory mapping (`GALLERY` → `/data/gallery`) |
| [VenusAppBaseActivity.java](../../app/src/main/java/com/jueyuantech/glasses/VenusAppBaseActivity.java) | View enter/leave and `ENTER_FROM_VENUS` handling |
| [Constants.java](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | `DEVICE_MODEL_H3` / `DEVICE_MODEL_H6` |
