# D-12 设备列表与撤销 API 切片验收记录

## 范围

本切片在设备注册基础上新增认证用户的设备查询和撤销能力：

- `GET /api/v1/devices` 只返回当前用户仍处于活跃状态的设备。
- `DELETE /api/v1/devices/{deviceId}` 只允许撤销当前用户设备。
- 他人设备返回 403，不存在设备返回 404，成功撤销返回 204。
- 已撤销设备不会再次出现在设备列表中；设备推送 Token 仍不进入响应。

## 实现

- `DeviceRepository` 增加活跃设备查询、归属查询和撤销写入。
- `DeviceService` 增加用户归属校验、活跃过滤和结构化 404 映射。
- `DeviceController` 增加 GET/DELETE 路由，未认证统一返回 401。
- OpenAPI、生成 TypeScript 类型和 Web `typedAuthClient` 增加 `listDevices()`、`revokeDevice()`。

## 验证

- Java `Device*Test`：13/13 通过。
- 前端 `typedHelixApi.test.js`：32/32 通过。
- OpenAPI 生成、TypeScript 检查和 `git diff --check` 通过。
- 真实后端链路：注册用户 201、注册设备 201、列表 200、撤销 204、撤销后列表 200 且活跃设备数为 0。
- 服务重启后 live/ready/前端入口均返回 200；未认证设备列表返回 401。

## 未包含

MFA、密码找回、隐私导出、推送发送和完整安全中心页面仍属于后续切片。
