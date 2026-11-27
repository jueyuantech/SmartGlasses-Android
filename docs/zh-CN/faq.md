[English](../faq.md) | **简体中文**

# 常见问题

本文档汇总接入过程中常见的问题与排查方向。若问题与设备连接相关，另见 [设备管理](device-management.md)；与能力调用相关，另见 [设备能力-H3](device-api-h3.md) 与 [设备能力-H6](device-api-h6.md)。

## 构建与环境

### 同步 / 构建报 `FileNotFoundException: local.properties`

**原因**：[app/build.gradle.kts](../../app/build.gradle.kts#L18-L20) 在配置阶段无条件读取根目录 `local.properties`，而 `.gitignore` 忽略了该文件。

**解决**：在项目根目录创建 `local.properties` 并填入所需字段，见[快速开始](getting-started.md#3-localproperties-配置)。

### `jcenter()` 已停用告警

[settings.gradle.kts](../../settings.gradle.kts#L6) 与依赖仓库中仍保留了 `jcenter()`，Gradle 会提示仓库即将关闭。若依赖均可从 `mavenCentral` / 阿里云镜像解析，可移除该行。

### `compileSdk = 34` 的 AGP 告警

工程使用 AGP 8.1.0，其在 `compileSdk = 34` 下会提示未测试。已在 [gradle.properties](../../gradle.properties#L26-L27) 中通过 `android.suppressUnsupportedCompileSdk=34` 抑制。

### APK 文件名包含 `unknown`

APK 命名由脚本拼接 git 信息（分支/提交）。未在 git 仓库中构建时会显示 `unknown`，不影响功能。

## 权限与连接

### 扫描不到设备（Android 12+）

蓝牙扫描权限必须声明 `android:usesPermissionFlags="neverForLocation"`，否则系统会强制要求定位权限且扫描不到设备；Android 12 以下扫描依赖定位权限。参见 [AndroidManifest.xml](../../app/src/main/AndroidManifest.xml#L14-L28) 与[快速开始](getting-started.md#6-权限说明)。

### 已连接但下发指令无响应

H6 设备连接分**链路连接**与**业务就绪**两段，只有进入 `BIZ_READY` 后才允许下发业务指令。若设备重启导致指令通道短暂无响应，协议层带有退避重试。详见 [设备管理](device-management.md)。

### 应用退到后台后连接中断

连接由前台服务 `HomeService`（`foregroundServiceType="connectedDevice"`）维持，并配合 WakeLock。确认未被系统省电策略限制，必要时引导用户关闭电池优化。

## 语音与 AI 助手

### 讯飞语音报 `10407`

`appid` 必须与所下载的讯飞 SDK 一致，否则初始化失败。该 appid 来自 `BuildConfig.PROP_SPARK40_APP_ID`（即 `local.properties` 的 `LOCAL_PROP_SPARK40_APP_ID`）。

### AI 助手不可用

AI 助手依赖阿里云百炼，需正确配置 `LOCAL_PROP_BAILIAN_*` 三项；留空时助手功能不可用（其余功能不受影响）。

### 如何自定义唤醒词

唤醒词不支持通过 SDK 配置，需联系厂商定制；语音唤醒能力由 H6 支持，App 侧仅通过 `requestSetKeywordSpottingEnabled` 控制开关，见 [设备能力-H6](device-api-h6.md)。

### 导航不可用 / 地图空白

需有效的 `LOCAL_PROP_AMAP_KEY`，并授予定位相关权限；增强小地图还依赖设备端固件支持。

## 设备能力

### 某些指令返回 `2004`（`BIZ_UNSUPPORTED`）

H3 与 H6 的能力集不同。调用前请按机型判断，完整清单见 [设备能力-H3](device-api-h3.md) 与 [设备能力-H6](device-api-h6.md)。

### 调用后回调 `-10001`

H6 在**屏幕关闭**状态下会本地拦截写操作并回调该错误码，属于预期行为，需先点亮/唤醒设备屏幕。

### 设备型号为 `UNKNOWN(-1)`

机型需在 UI 上手动选择（H3 / H6），代码中不存在自动判定规则；未选择时可能为 `DEVICE_MODEL_UNKNOWN`。参见 [Constants](../../app/src/main/java/com/jueyuantech/glasses/common/Constants.java#L141-L144)。

## 固件升级（OTA）

- 直连升级眼镜固件需 **H6 固件 2.0+**，且升级前进行电量检测：**眼镜 ≥ 70%**、**手机 ≥ 30%**。
- 经眼镜盒升级过程中请**勿退出页面**；支持跳过已就绪的升级包上传。
- 升级方式的详细流程见 [OTA 直连眼镜](scenes/ota-glasses-direct.md)、[OTA 经眼镜盒](scenes/ota-glasses-via-case.md)、[OTA 眼镜盒](scenes/ota-case.md)。

## 其它

### 开启混淆后连接/业务崩溃或字段为 null

`floatair-device` 的 `FABizEnvelope` / `FABizPayload` / `FloatairApp` 等需经 Jackson/msgpack 反射序列化，示例工程默认关闭混淆（`isMinifyEnabled = false`）因而未暴露。开启混淆时需补充 keep 规则（含各 `*ExtClient` 的静态内部类）。参见 [floatair-device](floatair-device.md)。

### 回调中更新 UI 崩溃（`CalledFromWrongThreadException`）

业务应答回调可能不在主线程触发，涉及 UI 的操作请自行切回主线程。

### 错误码速查

来自 [FAErrorCodes.java](../../floatair-device/src/main/java/com/jytekai/floatair/device/core/FAErrorCodes.java)：

| 码 | 常量 | 含义 |
| --- | --- | --- |
| 1001 | `LINK_TIMEOUT` | 链路超时 |
| 1002 | `LINK_SEND_FAILED` | 链路发送失败 |
| 2001 | `BIZ_TIMEOUT` | 业务响应超时 |
| 2002 | `BIZ_RESPONSE_ERROR` | 业务响应错误 |
| 2003 | `BIZ_UNKNOWN_ERROR` | 未知业务错误 |
| 2004 | `BIZ_UNSUPPORTED` | 当前机型不支持 |
| 2005 | `BIZ_NOT_READY` | 业务未就绪 |
| 19 | `BIZ_GUIDE_STEP_MISMATCH` | 引导步骤不匹配 |
| -10001 | — | H6 屏幕关闭时写操作被本地拦截 |
