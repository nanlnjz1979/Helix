# R3-05 Artifact 校验与授权下载设计

## 目标

为回测结果建立可审计的 artifact 元数据、checksum 校验和按 Run 归属的下载边界。当前切片不接入真实 S3/MinIO，不生成永久对象 URL，也不把不存在的对象伪装为可下载。

## 方案

- 新增 `artifacts` 表，使用 `(run_id, name)` 唯一约束保存 owner、object key、状态、内容类型、长度、SHA-256、过期时间和撤销时间。
- `BacktestResult` 接收结果中的 artifact 元数据；只有名称、状态、key、长度和 `sha256:<64 hex>` 格式均有效的条目才进入持久化。
- 新增 `ArtifactStoragePort`。下载 Controller 先做认证、Run 归属和 artifact 状态校验，再调用端口读取内容；端口未配置或对象缺失时 fail-closed。
- `available` artifact 在存在对象时通过受控响应返回；`expired`/`revoked` 返回 410，其他不可下载状态返回 404 或 409，不泄露对象存储地址。
- 结果响应仅返回 `/api/v1/backtests/{runId}/artifacts/{name}` 形式的短期 API 路径。

## 错误与安全

- artifact 只能通过结果回调所属 Run 写入，回调仍受现有内部签名、schema 和 payload checksum 保护。
- 下载主体来自 Bearer 认证，开发身份请求头只在显式本地开关下生效。
- 不接受路径穿越、空名称、未知状态、负长度、非法 checksum 或永久 URL。
- 不存在真实存储对象时不返回 302、不返回文件内容、不降低权限检查。

## 测试

- Java：artifact 元数据格式/校验、重复回调幂等、Repository、下载归属、状态和存储缺失失败路径。
- OpenAPI/type generation：下载响应和 403/404/410 契约保持一致。
- 前端：available artifact 显示受控下载入口；缺失、expired、revoked 和未知状态不显示伪造成功按钮。
- 重启后执行 Java/前端全量门禁、健康检查和真实 Chromium 7 项点击验收；真实对象存储链路明确标为未覆盖。

## 非目标

- S3/MinIO SDK、预签名 URL、对象上传/promote、孤儿对象清理、下载审计和生产 TLS。
- 修改结果摘要、积分、Run 状态机或真实 Gateway/Celery 调度语义。
