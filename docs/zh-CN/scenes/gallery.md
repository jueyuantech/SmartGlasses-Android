[English](../../scenes/gallery.md) | **简体中文**

# 相册（Gallery）

> 承载页面：[GalleryActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/GalleryActivity.java)（继承 `VenusAppBaseActivity`）。
> 设备能力门面：[DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java)（按机型路由到 `H6DeviceManagerImpl` / `H3DeviceManagerImpl`）。

## 场景目标

本场景介绍：**把手机上的照片导入眼镜显示，并管理设备侧相册文件**。围绕设备的具体交互有：

1. 列举**设备侧相册文件**（`DeviceManager.requestFileList`），与本地目录 `getExternalFilesDir("VenusImage")` 的图片合并成一张列表。
2. 选定某张照片，让**眼镜显示**（H6 走 `GalleryExtClient.sendSetGalleryFile`，H3 走 `VNCommon.setGalleryFile`）。
3. 把本地照片**写入/下发到设备**（H6 分片 `requestWriteFile`，H3 `IVNFileUploadTask`）。
4. 管理设备侧文件：删除（`requestRemoveFile`）、清空相册目录（`requestClearFolder`）、查询剩余空间（`requestRomUsage`）。
5. 进入 / 退出场景时切换眼镜视图（`requestSetView`）。

> 本场景**不做「把设备照片下载到手机」**（源码无下载动作），远端文件仅展示元信息。
> 与设备交互无关的逻辑（相册选择器、缩略图、列表刷新、导入压缩等）见文末「实现参考」。

## 设备交互入口

所有设备操作统一经 `DeviceManager` 门面，由它按机型转发到底层实现：

| 目的 | 门面方法 |
| --- | --- |
| 列举设备文件 | `requestFileList(int fileType, cb)` / `requestFileList(String dir, cb)` |
| 查询设备是否存在某文件 | `requestIsFileExist(File, int, cb)` / `requestIsFileExist(File, String, cb)` |
| 写入文件（上传） | `requestWriteFile(VNFile, cb)` |
| 删除设备文件 | `requestRemoveFile(VNFile, cb)` |
| 清空设备目录 | `requestClearFolder(int, cb)` / `requestClearFolder(String, cb)` |
| 查询剩余空间 | `requestRomUsage(cb)` |
| 上传进度显隐（仅 H6） | `requestSetUploadProgressVisible(visible, cb)` |
| 切换眼镜视图 | `requestSetView(viewId, cb)` |

机型判定：`GalleryActivity.isH6BoundDevice()` = `DeviceManager.getInstance().getBoundDeviceModel() == Constants.DEVICE_MODEL_H6`。

**视图联动**

- App → 设备（进入 / 退出）：`notifyVenusEnter()` → `requestSetView(VNConstant.View.GALLERY, ...)`；`notifyVenusExit()` → `requestSetView(VNConstant.View.HOME, null)`。这两个回调由 [VenusAppBaseActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/VenusAppBaseActivity.java) 在 `onResume` / `onDestroy` 调用；**从眼镜侧进入时不再重复 `setView`**。
- 设备 → App：眼镜切到 GALLERY 视图时，`DeviceManager.handleRemoteViewChanged(VNConstant.View.GALLERY)` → `toGalleryAct()` 启动 `GalleryActivity`（Intent 携带 `ENTER_FROM_VENUS=true`）。

## H6 对接

H6 的相册有两条并行通道：**文件读写走系统文件能力**（`DeviceManager` → `FASystemRawClient`，业务 `File`），**「让眼镜显示某张照片」走扩展应用通道**（`GalleryExtClient`，业务应用 `gallery`）。

### 关键调用

| 目的 | 调用 | 对应实现 |
| --- | --- | --- |
| 列举文件 | `DeviceManager.requestFileList(vnDir, cb)` | `H6DeviceManagerImpl.requestFileList(String, cb)` → `FASystemRawClient.getFileList(dir, cb)`（biz `File` / cmd `getFileList`） |
| 是否存在 | `DeviceManager.requestIsFileExist(file, vnDir, cb)` | `isFileExist(File, String, cb)`（biz `File` / cmd `isFileExist`） |
| 写入（上传） | `DeviceManager.requestWriteFile(vnFile, cb)` | `writeFile(vnFile, cb)`（biz `File` / cmd `writeFile`） |
| 删除 | `DeviceManager.requestRemoveFile(vnFile, cb)` | `removeFile(vnFile, cb)`（biz `File` / cmd `removeFile`） |
| 清空目录 | `DeviceManager.requestClearFolder(vnDir, cb)` | `clearFolder(String, cb)`（biz `File` / cmd `clearFolder`） |
| 剩余空间 | `DeviceManager.requestRomUsage(cb)` | `FASystemRawClient.getRomUsage(cb)`（biz `SystemStatus` / cmd `getRomUsage`） |
| 上传进度显隐 | `DeviceManager.requestSetUploadProgressVisible(visible, null)` | `setUploadProgressVisible(visible, cb)`（biz `SystemControl` / cmd `setUploadProgressVisible`） |
| 选看照片 | `H6ClientProvider.getInstance().getGalleryClient(listener).sendSetGalleryFile(vnFile, cb)` | `GalleryExtClient` → 业务应用 `gallery`（appId = `VNConstant.View.GALLERY`）/ cmd `setGalleryFile` |
| 构造 VNFile | `VNUtils.initVNFile(file, vnDir)` | 目录取自 `vnDir` |

- H6 相册目录为固定字符串 `vnDir = "/jyt_d/apps/gallery/images"`（`GalleryActivity` 常量）。
- `H6ClientProvider` 提供共享客户端：`getGalleryClient(listener)` / `releaseGalleryClient(client)`；`onDestroy()` 释放。`getGalleryClient` 在 `transport == null` 或注册失败时返回 `null`。
- H6 的 `GalleryExtClient.Listener.onPayload` 在本场景为空实现，**不处理设备主动下发的 gallery 业务包**。

### 交互时序

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as GalleryActivity
    participant D as DeviceManager
    participant G as GalleryExtClient
    participant V as 眼镜(H6)

    Note over A,V: 列举设备侧相册文件
    A->>D: requestFileList(vnDir)
    D->>V: biz File / cmd getFileList(dir)
    V-->>D: VNFile 列表
    D-->>A: onSuccess(列表)

    Note over A,V: 上传本地照片到设备（分片写入）
    U->>A: 长按 → 上传到设备
    A->>D: requestSetUploadProgressVisible(1)
    loop 每 UPLOAD_PKT_SIZE(1024) 字节
        A->>D: requestWriteFile(VNFile{dir=vnDir, PktBean{total,cur,crc32=CRC16-CCITT}})
        D->>V: biz File / cmd writeFile
        V-->>D: onSuccess
        D-->>A: onSuccess → 递归下发下一分片
    end
    A->>D: requestSetUploadProgressVisible(0)
    alt 处于待选看
        A->>G: sendSetGalleryFile(vnFile)
        G->>V: biz gallery / cmd setGalleryFile
        V-->>G: onSuccess
        G-->>A: onSuccess
    end

    Note over A,V: 选定照片让眼镜显示
    U->>A: 点击图片
    A->>D: requestIsFileExist(localFile, vnDir)
    D->>V: biz File / cmd isFileExist
    alt 设备已存在
        V-->>D: onSuccess
        D-->>A: onSuccess → sendSetGalleryFile
    else 设备缺失(code=14 或 msg 含 file not exist)
        V-->>D: onError
        D-->>A: onError → 弹出上传对话框
    end

    Note over A,V: 删除设备侧文件
    U->>A: 长按 → 从设备移除
    A->>D: requestRemoveFile(vnFile)
    D->>V: biz File / cmd removeFile
    V-->>D: onSuccess
    D-->>A: onSuccess → refresh()
```

## H3 对接

H3 不走扩展应用通道，全部经 `DeviceManager` 路由到 `VNCommon`（VenusSDK）：文件系统能力用 `VNConstant.VNFile.Type.GALLERY` 指定相册类型，「让眼镜显示某张照片」直接用 `VNCommon.setGalleryFile`。

### 关键调用

| 目的 | 调用 | 对应实现 |
| --- | --- | --- |
| 列举文件 | `DeviceManager.requestFileList(VNConstant.VNFile.Type.GALLERY, cb)` | `H3DeviceManagerImpl.requestFileList(int, cb)` → `VNCommon.getFileList(fileType, cb)` |
| 是否存在 | `DeviceManager.requestIsFileExist(file, VNConstant.VNFile.Type.GALLERY, cb)` | `isFileExist(File, int, cb)` → `VNCommon.isFileExist(file, vnFileType, cb)` |
| 写入（上传） | `VNCommon.createFileTransferTask()` → `task.init(localFile, VNConstant.VNFile.Type.GALLERY, listener)` → `task.start()` | 失败重试 `task.retry()`；进度回调 `VNFileUploadListener.onProgress(cur, total)` |
| 删除 | `DeviceManager.requestRemoveFile(vnFile, cb)` | `removeFile(vnFile, cb)` → `VNCommon.removeFile(vnFile, cb)` |
| 清空目录 | `DeviceManager.requestClearFolder(VNConstant.VNFile.Type.GALLERY, cb)` | `clearFolder(int, cb)` → `VNCommon.clearFolder(vnFileType, cb)` |
| 剩余空间 | `DeviceManager.requestRomUsage(cb)` | `getRomUsage(cb)` → `VNCommon.getRomUsage(cb)` |
| 选看照片 | `VNCommon.setGalleryFile(vnFile, cb)` | 直接调用 SDK，不经过 `GalleryExtClient` |
| 构造 VNFile | `VNUtils.initVNFile(file, VNConstant.VNFile.Type.GALLERY)` | 类型即相册 |

- H3 上传直接用 `IVNFileUploadTask`（由 `VNCommon.createFileTransferTask()` 创建），把**本地原始文件 + 文件类型**交给 SDK，由 SDK 负责组包/传输；`GalleryActivity` 只负责开始、显示进度与重试。
- H3 的 `VNConstant.VNFile.Type.GALLERY` 在 `floatair-device` 侧由 [FAFileTypeDirs.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAFileTypeDirs.java) 映射为设备目录 `/data/gallery`。
- 进度显隐方法 `setH6UploadProgressVisible(...)` 内部有 `isH6BoundDevice()` 守卫，H3 调用时为空操作，故 H3 不在眼镜端显示上传进度。

### 交互时序

```mermaid
sequenceDiagram
    participant U as 用户
    participant A as GalleryActivity
    participant D as DeviceManager
    participant S as VNCommon(VenusSDK)
    participant V as 眼镜(H3)

    Note over A,V: 列举设备侧相册文件
    A->>D: requestFileList(Type.GALLERY)
    D->>S: getFileList(fileType)
    S->>V: 请求文件列表
    V-->>S: VNFile 列表
    S-->>A: onSuccess(列表)

    Note over A,V: 上传本地照片到设备
    U->>A: 上传到设备
    A->>S: createFileTransferTask() 得到 IVNFileUploadTask
    A->>S: init(localFile, Type.GALLERY, VNFileUploadListener)
    A->>S: start()
    loop 传输过程中
        V-->>S: 进度
        S-->>A: onProgress(cur,total)
    end
    V-->>S: 完成
    S-->>A: onComplete()
    alt 处于待选看
        A->>S: setGalleryFile(vnFile)
    end

    Note over A,V: 选定照片让眼镜显示
    U->>A: 点击图片
    A->>D: requestIsFileExist(localFile, Type.GALLERY)
    D->>S: isFileExist(file, vnFileType)
    alt 设备已存在
        S-->>A: onSuccess → setGalleryFile
    else 设备缺失
        S-->>A: onError → 弹出上传对话框
    end

    Note over A,V: 删除 / 清空 / 剩余空间
    A->>D: requestRemoveFile(vnFile) → VNCommon.removeFile
    A->>D: requestClearFolder(Type.GALLERY) → VNCommon.clearFolder
    A->>D: requestRomUsage → VNCommon.getRomUsage
```

## H6 与 H3 差异

| 维度 | H6 | H3 |
| --- | --- | --- |
| 机型判定 | `getBoundDeviceModel() == Constants.DEVICE_MODEL_H6` | 其余走 `H3DeviceManagerImpl` |
| 选看照片 | `GalleryExtClient.sendSetGalleryFile`（业务应用 `gallery` / cmd `setGalleryFile`） | `VNCommon.setGalleryFile` |
| 相册目录定位 | 固定目录字符串 `vnDir = "/jyt_d/apps/gallery/images"` | 文件类型 `VNConstant.VNFile.Type.GALLERY`（底层映射 `/data/gallery`） |
| 文件列举入口 | `requestFileList(String dir, cb)` | `requestFileList(int fileType, cb)` |
| 上传实现 | 手动按 `UPLOAD_PKT_SIZE = 1024` 分片，逐包 `requestWriteFile`，每包 `VNFile.PktBean` 携带 CRC16-CCITT 校验 | `IVNFileUploadTask`（`init` / `start` / `retry`），由 SDK 组包 |
| 上传进度展示 | 上传前 `requestSetUploadProgressVisible(1)`，结束置 `0`，眼镜端显示进度 | 无该调用（守卫使 H3 为空操作） |
| 客户端生命周期 | 需 `H6ClientProvider.getGalleryClient` / `releaseGalleryClient` | 无 |
| 连接数据通道 | `H6DeviceManagerImpl`：`VNCommon.connect(device, VNConstant.DataPath.VER_3)` | `H3DeviceManagerImpl`：`VNCommon.connect(device, VNConstant.DataPath.VER_2)` |
| 屏灭拦截 | `DeviceManager` 在 H6 屏灭时拦截写文件 / 删除 / 清空 / 进度等操作 | 不拦截 |

## 最小实现条件

- 设备已绑定且链路握手完成。H6 需 `H6DeviceManagerImpl.onLinkConnected()` 已执行 `H6ClientProvider.installTransport(...)`（运行时启动后安装扩展传输层），否则 `getGalleryClient` 返回 `null`。
- 判定机型：`DeviceManager.getInstance().getBoundDeviceModel()`；H3 为 `Constants.DEVICE_MODEL_H3`。
- H6 选看照片前需拿到已注册的 `GalleryExtClient`（`isRegistered() == true`），页面 `onDestroy()` 释放。
- H3 需 `VNCommon` 已连接；`GalleryActivity` 不需要持有任何 H3 客户端对象。
- 本地导入目录 `getExternalFilesDir("VenusImage")` 必须可读写；导入仅接受 `.jpg`。
- 每次设备操作都要提供 `VNCommonCallBack`（`onDelivered` / `onSuccess` / `onError`）；选看与上传的失败处理依赖 `onError`。
- 上传前必须先完成本地文件准备（选取或压缩），H6/H3 都要求本地文件存在，否则直接提示不发起请求。

## 实现参考

| 文件 | 说明 |
| --- | --- |
| [GalleryActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/GalleryActivity.java) | 相册场景页：列表合并、选看、分片上传、删除 / 清空 / 剩余空间、本地导入 |
| [DeviceManager.java](../../../app/src/main/java/com/jueyuantech/glasses/device/DeviceManager.java) | 设备能力门面（文件列表 / 存在 / 写入 / 删除 / 清空 / 剩余空间 / 视图 / 上传进度） |
| [H6DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6DeviceManagerImpl.java) | H6 实现，转发到 `FASystemRawClient` |
| [H3DeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H3DeviceManagerImpl.java) | H3 实现，转发到 `VNCommon` |
| [IDeviceManagerImpl.java](../../../app/src/main/java/com/jueyuantech/glasses/device/IDeviceManagerImpl.java) | 机型实现接口（定义文件 / 视图等能力） |
| [H6ClientProvider.java](../../../app/src/main/java/com/jueyuantech/glasses/device/H6ClientProvider.java) | H6 扩展客户端共享与生命周期管理 |
| [GalleryExtClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/gallery/GalleryExtClient.java) | H6 相册扩展应用客户端（`setGalleryFile`） |
| [FAExtAppClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAExtAppClient.java) | 扩展应用客户端基类（注册 / 发送 biz 请求） |
| [FAAppTransport.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/ext/FAAppTransport.java) | 扩展应用传输接口 |
| [FASystemRawClient.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FASystemRawClient.java) | H6 系统业务（`File` / `SystemStatus` / `SystemControl` 等 biz 的 cmd 封装） |
| [FAFileTypeDirs.java](../../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAFileTypeDirs.java) | 文件类型到设备目录映射（`GALLERY` → `/data/gallery`） |
| [VenusAppBaseActivity.java](../../../app/src/main/java/com/jueyuantech/glasses/VenusAppBaseActivity.java) | 视图进入 / 退出与 `ENTER_FROM_VENUS` 处理 |
| [Constants.java](../../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java) | `DEVICE_MODEL_H3` / `DEVICE_MODEL_H6` |
