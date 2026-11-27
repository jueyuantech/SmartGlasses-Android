[English](../getting-started.md) | **简体中文**

# 快速开始

本文档说明如何在本机编译并运行 SmartGlasses-Android 示例工程。

仓库地址：`https://github.com/jueyuantech/SmartGlasses-Android`

## 1. 环境要求

| 项 | 版本 | 说明 |
| --- | --- | --- |
| Android Studio | Koala（2024.1）及以上 | 需支持 AGP 8.1 |
| JDK | 17 | AGP 8.1.0 要求 |
| Gradle | 8.11.1 | 由仓库 `gradle-wrapper` 自动下载，无需手动安装 |
| Android Gradle Plugin | 8.1.0 | 见根目录 [build.gradle.kts](../../build.gradle.kts) |
| Android SDK | `compileSdk = 34`、`targetSdk = 34` | `app` 模块 `minSdk = 26`，`floatair-device` 模块 `minSdk = 24` |

## 2. 获取代码

```bash
git clone https://github.com/jueyuantech/SmartGlasses-Android
cd SmartGlasses-Android
```

## 3. `local.properties` 配置

> **必读**：[app/build.gradle.kts](../../app/build.gradle.kts#L18-L20) 在 **Gradle 配置阶段**会无条件读取项目根目录的 `local.properties`。该文件若不存在，会直接抛出 `FileNotFoundException` 导致同步/构建失败；而仓库的 `.gitignore` 又忽略了它，因此**必须手动创建**。

在项目根目录新建 `local.properties`：

```properties
# 高德地图（导航 / 定位）
LOCAL_PROP_AMAP_KEY=

# 科大讯飞星火 4.0（语音识别）
LOCAL_PROP_SPARK40_APP_ID=
LOCAL_PROP_SPARK40_API_SECRET=
LOCAL_PROP_SPARK40_API_KEY=

# 阿里云百炼（AI 语音助手，可留空，留空时助手不可用）
LOCAL_PROP_BAILIAN_WORKSPACE_ID=
LOCAL_PROP_BAILIAN_APP_ID=
LOCAL_PROP_BAILIAN_API_KEY=

# 备案号（关于页展示）
LOCAL_PROP_ICP_NUMBER=
```

### 字段说明

| 字段 | 用途 | 申请方 | 缺失影响 |
| --- | --- | --- | --- |
| `LOCAL_PROP_AMAP_KEY` | 高德地图 key，注入 Manifest 的 `com.amap.api.v2.apikey` | [高德开放平台](https://lbs.amap.com/) | 导航/定位不可用 |
| `LOCAL_PROP_SPARK40_APP_ID` | 讯飞 APPID（需与下载的 SDK 一致） | [讯飞开放平台](https://www.xfyun.cn/) | 语音识别初始化失败（如 `10407`） |
| `LOCAL_PROP_SPARK40_API_SECRET` | 讯飞 API Secret | 讯飞开放平台 | 同上 |
| `LOCAL_PROP_SPARK40_API_KEY` | 讯飞 API Key | 讯飞开放平台 | 同上 |
| `LOCAL_PROP_BAILIAN_WORKSPACE_ID` | 阿里云百炼 workspace id | [阿里云百炼](https://bailian.console.aliyun.com/) | AI 助手不可用（可留空） |
| `LOCAL_PROP_BAILIAN_APP_ID` | 百炼应用 id | 阿里云百炼 | 同上 |
| `LOCAL_PROP_BAILIAN_API_KEY` | 百炼 API Key | 阿里云百炼 | 同上 |
| `LOCAL_PROP_ICP_NUMBER` | 备案号 | 自行备案 | 关于页展示为空 |

这些字段会被注入为 `BuildConfig.PROP_*`（见 [app/build.gradle.kts](../../app/build.gradle.kts#L46-L65)）。其中百炼三项在缺失时回退为空字符串，其余字段缺失时会被写为字面量 `"null"` 并在运行时表现为功能不可用。

> 上表中的第三方服务仅用于演示接入流程与实现效果，开发者可参照替换为其他同类服务。

## 4. 内置依赖（`app/libs`）

工程已随仓库提供以下本地依赖，无需另行下载：

```
app/libs/
├── VenusSDK_v2.0.1-master_a9213cc_release.aar   # 设备核心 SDK（必需）
├── SparkChain.aar                               # 讯飞星火链路
├── Msc.jar                                      # 讯飞语音
├── multimodal_dialog_sdk-1.0.6.5.aar            # 多模态对话
├── convsdk-release_v1.4.8.aar                   # 对话能力
├── AMap3DMap_*_AMapNavi_*_AMapSearch_*_AMapLocation_*.jar   # 高德地图
└── arm64-v8a/ armeabi-v7a/                      # 高德原生库
```

其中 `VenusSDK` 是设备接入的必需 SDK，被 `app` 与 `floatair-device` 共同引用，详见 [SDK 接入指南](sdk-integration.md)。

## 5. 编译与运行

- 使用 Android Studio：`Sync Project` 后直接运行 `app` 配置。
- 或使用命令行：

```bash
./gradlew :app:assembleDebug
```

产物 APK 命名规则为 `SmartGlasses-<versionName>-<branch>_<time>_<buildType>.apk`。

## 6. 权限说明

音频、蓝牙、定位等能力依赖以下权限（完整清单见 [AndroidManifest.xml](../../app/src/main/AndroidManifest.xml)）：

| 分类 | 权限 |
| --- | --- |
| 网络 | `INTERNET`、`ACCESS_NETWORK_STATE`、`CHANGE_NETWORK_STATE`、`ACCESS_WIFI_STATE`、`CHANGE_WIFI_STATE` |
| 蓝牙 | `BLUETOOTH`、`BLUETOOTH_ADMIN`、`BLUETOOTH_SCAN`、`BLUETOOTH_ADVERTISE`、`BLUETOOTH_CONNECT` |
| 定位 | `ACCESS_FINE_LOCATION`、`ACCESS_COARSE_LOCATION`、`ACCESS_BACKGROUND_LOCATION`、`ACCESS_LOCATION_EXTRA_COMMANDS`、`NEARBY_WIFI_DEVICES` |
| 音频 | `RECORD_AUDIO`、`MODIFY_AUDIO_SETTINGS` |
| 前台服务 | `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_CONNECTED_DEVICE`、`FOREGROUND_SERVICE_MICROPHONE` |
| 通知 | `POST_NOTIFICATIONS` |
| 其他 | `READ_PHONE_STATE`、`WAKE_LOCK`、`SYSTEM_ALERT_WINDOW`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`QUERY_ALL_PACKAGES`、`BROADCAST_STICKY` |

> Android 12 在不申请定位权限时必须为蓝牙权限声明 `android:usesPermissionFlags="neverForLocation"`，否则搜不到设备；`ACCESS_COARSE_LOCATION` 限定 `maxSdkVersion="30"`。

运行时权限通过 `permission/` 下的引导页申请，`HomeService` 以前台服务（`connectedDevice` 类型）维持连接。

## 7. 首次启动流程

1. `SplashActivity`（启动页，Manifest 中的 `LAUNCHER` 入口）。
2. 用户协议确认与权限引导。
3. 进入 `HomeActivity` 主界面，按功能进入各场景。

## 8. 遇到问题

构建或运行失败请先查看 [常见问题](faq.md)。
