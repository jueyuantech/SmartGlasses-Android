[English](./README.md) | **简体中文**

# SmartGlasses-Android

一个面向开发者的智能眼镜 Android 接入示例工程，演示如何通过 SDK 完成**设备接入**、**设备管理**，以及**导航 / 翻译 / 转写 / 会议记录 / 提词器 / AI 语音助手**等应用场景与眼镜的联动。

> 仓库地址：`https://github.com/jueyuantech/SmartGlasses-Android`
>
> 本仓库是教学与对接示例，不是正式上架应用。部分能力依赖第三方云服务（高德、讯飞、阿里云百炼等），需自行申请密钥后运行，详见[快速开始](docs/zh-CN/getting-started.md)。第三方服务仅用于演示接入流程与实现效果，开发者可参照替换为其他同类服务。

## 功能特性

| 场景 | 说明 | 文档 |
| --- | --- | --- |
| 设备管理 | 搜索绑定、连接与自动重连、设备信息、设备配置、状态变化 | [设备管理](docs/zh-CN/device-management.md) |
| AI 语音助手 | 语音 / 文本输入，连续对话，支持 `push2talk` 与 `tap2talk` | [AI 语音助手](docs/zh-CN/scenes/assistant.md) |
| 导航 | 基于高德地图，支持标准导航与增强小地图 | [导航](docs/zh-CN/scenes/navigation.md) |
| 实时转写 | 将语音实时转成文字并同步到眼镜显示 | [转写 / 翻译](docs/zh-CN/scenes/transcribe-translate.md) |
| 实时翻译 | 双向翻译，支持原文/译文显示模式 | [转写 / 翻译](docs/zh-CN/scenes/transcribe-translate.md) |
| 会议记录 | 录制 + 转写 + 分享导出 | [会议记录](docs/zh-CN/scenes/minutes.md) |
| 提词器 | 起始位置、字号/速度/高亮行动态调节，平滑滚动 | [提词器](docs/zh-CN/scenes/prompter.md) |
| 相册 | 将手机上的照片导入到眼镜显示，并管理设备侧相册文件 | [相册](docs/zh-CN/scenes/gallery.md) |
| 通知推送 | 将手机通知同步到眼镜显示 | [通知推送](docs/zh-CN/scenes/notification.md) |
| 获取设备画面 | 从设备端获取实时画面（投屏 / 屏幕镜像） | [获取设备画面](docs/zh-CN/scenes/screen-cast.md) |
| 从设备端获取音频 | 从设备端获取 PCM 音频 | [从设备端获取音频](docs/zh-CN/scenes/remote-audio.md) |
| 直连升级眼镜固件 | 手机直连眼镜升级眼镜固件 | [直连升级](docs/zh-CN/scenes/ota-glasses-direct.md) |
| 经眼镜盒升级眼镜固件 | 由眼镜盒中转升级眼镜固件 | [经眼镜盒升级](docs/zh-CN/scenes/ota-glasses-via-case.md) |
| 升级眼镜盒固件 | 升级眼镜盒自身固件 | [升级眼镜盒](docs/zh-CN/scenes/ota-case.md) |

## 环境要求

- Android Studio（建议 Koala 及以上）
- JDK 17
- Android SDK：`compileSdk = 34`、`targetSdk = 34`、`minSdk = 26`
- Gradle 由仓库附带 wrapper 提供，无需单独安装

## 快速开始

```bash
git clone https://github.com/jueyuantech/SmartGlasses-Android
cd SmartGlasses-Android
```

1. 用 Android Studio 打开工程。
2. 在**项目根目录**创建 `local.properties`（仓库已忽略该文件），填入各服务密钥。**缺少该文件会直接导致 Gradle 配置阶段失败**，字段清单见[快速开始](docs/zh-CN/getting-started.md)。
3. 同步 Gradle 后运行 `app` 模块。

完整步骤、密钥申请与权限说明见 [快速开始](docs/zh-CN/getting-started.md)。

## 项目结构

```
SmartGlasses-Android/
├── app/                 示例 App（com.jueyuantech.glasses）
│   └── src/main/
│       ├── java/com/jueyuantech/glasses/
│       │   ├── device/        设备管理（DeviceManager 及各机型实现）
│       │   ├── scene/         业务场景（assistant / minutes / prompter / ota / speech / sttcore / audio ...）
│       │   ├── amap/          导航
│       │   ├── stt/           语音识别工作线程
│       │   ├── login/ net/ db/ permission/ util/ common/   基础设施
│       │   └── MyApplication.java  HomeActivity.java  HomeService.java
│       └── libs/              第三方 aar/jar（含 VenusSDK）
└── floatair-device/     设备层业务协议封装库（com.jytekai.floatair.device）
```

## 架构总览

工程自下而上分为三层：

1. **底层 SDK** —— `VenusSDK`（`com.jueyuantech.venussdk`），负责 SPP 链路、握手、系统指令、显示、文件、通知等。
2. **设备层业务协议（`:floatair-device`）** —— 在 VenusSDK 之上封装与设备端联动的业务协议（`FADeviceApiV3` / 扩展客户端），**协议变更需与设备端固件同步修改**。详见 [floatair-device 说明](docs/zh-CN/floatair-device.md)。
3. **示例 App（`:app`）** —— `DeviceManager` 统一管理设备，`scene/*` 各场景调用设备能力。

详细的模块分层、初始化时序与 H3/H6 差异见 [架构说明](docs/zh-CN/architecture.md)。

## 文档导航

**基础**

- [快速开始](docs/zh-CN/getting-started.md) —— 环境、`local.properties`、编译运行、权限
- [架构说明](docs/zh-CN/architecture.md) —— 模块分层、初始化时序、H3/H6 差异
- [SDK 接入指南](docs/zh-CN/sdk-integration.md) —— 依赖引入、初始化、握手
- [floatair-device 设备协议](docs/zh-CN/floatair-device.md) —— 设备层业务协议与跨端约定

**设备**

- [设备管理](docs/zh-CN/device-management.md) —— 搜索绑定、连接与重连、设备信息、设备配置、状态变化
- [设备能力-H3](docs/zh-CN/device-api-h3.md) —— H3 设备能力清单
- [设备能力-H6](docs/zh-CN/device-api-h6.md) —— H6 设备能力清单与业务协议入口

**场景设备交互**（各场景下 App 与设备如何交互，H6 / H3 分别怎么对接）

- [AI 语音助手](docs/zh-CN/scenes/assistant.md)
- [导航](docs/zh-CN/scenes/navigation.md)
- [提词器](docs/zh-CN/scenes/prompter.md)
- [转写 / 翻译](docs/zh-CN/scenes/transcribe-translate.md)
- [会议记录](docs/zh-CN/scenes/minutes.md)
- [相册](docs/zh-CN/scenes/gallery.md)
- [通知推送](docs/zh-CN/scenes/notification.md)
- [获取设备画面](docs/zh-CN/scenes/screen-cast.md)
- [从设备端获取音频](docs/zh-CN/scenes/remote-audio.md)
- [自定义场景开发](docs/zh-CN/scenes/custom-scene-development.md)

**固件升级 (OTA)**（与设备强相关交互）

- [直连眼镜升级](docs/zh-CN/scenes/ota-glasses-direct.md)
- [经眼镜盒升级眼镜](docs/zh-CN/scenes/ota-glasses-via-case.md)
- [升级眼镜盒自身](docs/zh-CN/scenes/ota-case.md)

**其它**

- [常见问题](docs/zh-CN/faq.md)

## 第三方服务

工程集成了以下第三方能力，相关密钥需自行申请。这些服务仅用于演示接入流程与实现效果，开发者可参照替换为其他同类服务。

- **高德地图**：导航、定位（`LOCAL_PROP_AMAP_KEY`）
- **科大讯飞**：语音识别 / 星火大模型（`LOCAL_PROP_SPARK40_*`）
- **阿里云百炼**：AI 助手对话（`LOCAL_PROP_BAILIAN_*`）
- **微软 Azure 语音**：语音转文字（内置 SDK）

## 开源协议

本项目基于 [MIT](LICENSE) 协议开源。
