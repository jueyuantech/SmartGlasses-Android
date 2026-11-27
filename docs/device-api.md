**English** | [简体中文](zh-CN/device-api.md)

# Device Capabilities (DeviceManager)

This document serves as a navigation page for device capabilities, describing the capabilities that `DeviceManager` exposes broken down by model.

- [Device Capabilities-H3](./device-api-h3.md) - Capabilities, limitations and constants supported by the H3 model
- [Device Capabilities-H6](./device-api-h6.md) - Capabilities, business protocol entry points and OTA-related capabilities supported by the H6 model

## Common conventions

- `DeviceManager` capability methods are named `requestXxx(...)`, meaning an asynchronous request + callback.
- Result callbacks uniformly use `VNCommonCallBack<T>`:
  - `onDelivered()` - the message has been sent to the link
  - `onSuccess(T data)` - the device returned a successful result
  - `onError(int code, String msg)` - the request failed
- Glasses-side capabilities are sent over the SDK's SPP link; case-related connections and OTA use BLE GATT.
- Model constants are defined in `Constants`:
  - `DEVICE_MODEL_UNKNOWN = -1`
  - `DEVICE_MODEL_H3 = 0`
  - `DEVICE_MODEL_H6 = 1`

## Related documents

- [Device Management](./device-management.md)
- [SDK Integration Guide](./sdk-integration.md)
- [floatair-device Device Protocol](./floatair-device.md)
- [OTA Direct to Glasses](./scenes/ota-glasses-direct.md)
- [OTA via Case](./scenes/ota-glasses-via-case.md)
- [OTA Case](./scenes/ota-case.md)
