[English](../device-api.md) | **简体中文**

# 设备能力（DeviceManager）

本文档作为设备能力导航页，按机型拆分说明 `DeviceManager` 对外暴露的能力。

- [设备能力-H3](./device-api-h3.md) - H3 机型支持的能力、限制与常量
- [设备能力-H6](./device-api-h6.md) - H6 机型支持的能力、业务协议入口与 OTA 关联能力

## 共通约定

- `DeviceManager` 的能力方法以 `requestXxx(...)` 命名，表示异步请求 + 回调。
- 结果回调统一使用 `VNCommonCallBack<T>`：
  - `onDelivered()` - 报文已发送到链路
  - `onSuccess(T data)` - 设备返回成功结果
  - `onError(int code, String msg)` - 请求失败
- 眼镜侧能力通过 SDK 的 SPP 链路下发；眼镜盒相关连接与 OTA 使用 BLE GATT。
- 机型常量定义见 `Constants`：
  - `DEVICE_MODEL_UNKNOWN = -1`
  - `DEVICE_MODEL_H3 = 0`
  - `DEVICE_MODEL_H6 = 1`

## 相关文档

- [设备管理](./device-management.md)
- [SDK 接入指南](./sdk-integration.md)
- [floatair-device 设备协议](./floatair-device.md)
- [OTA 直连眼镜](./scenes/ota-glasses-direct.md)
- [OTA 经眼镜盒](./scenes/ota-glasses-via-case.md)
- [OTA 眼镜盒](./scenes/ota-case.md)
