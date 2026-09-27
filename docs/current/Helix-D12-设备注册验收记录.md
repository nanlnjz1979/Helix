# D-12 设备注册 API 切片验收记录

## 范围

本切片新增认证用户设备注册接口：`POST /api/v1/devices`。

- 设备按用户和 `installationId` 幂等更新，不重复创建同一安装实例。
- 支持 `IOS`、`ANDROID`、`MINI_PROGRAM`、`WEB` 四类平台。
- 推送 Token 只保存 SHA-256 摘要，不进入响应、日志或前端状态。
- 响应只返回设备 ID、平台、安装标识、版本、通知权限和时间字段。
- 未认证返回 401，非法平台或字段返回 422。

本切片不实现设备列表、设备撤销、MFA、密码找回、隐私导出或推送发送。

## 实现

- 新增 Flyway V028 `devices` 表、用户归属约束和 `(user_id, installation_id)` 唯一约束。
- 新增 Java `DeviceController`、`DeviceService`、JDBC Repository 和结构化校验错误。
- OpenAPI 增加 `RegisteredDevice` 响应及 401/422 错误响应。
- Web `typedAuthClient.registerDevice()` 接入生成的 API 契约。

## 验证

- Java 定向：迁移、服务、控制器共 6 个测试通过。
- 前端 typed client：30 个测试通过。
- OpenAPI 重新生成、TypeScript 类型检查和 `git diff --check` 通过。
- 服务重启后 live/ready/前端入口均返回 200；未认证设备注册实际返回 401。

## 安全边界

原始推送 Token 不持久化。当前实现只建立设备元数据和幂等注册边界，后续接入推送供应商时仍需独立的加密凭据管理、设备撤销和权限审计设计。
