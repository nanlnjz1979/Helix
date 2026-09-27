# D-12.1 安全中心与隐私导出设计

## 目标

在已完成 MFA、设备撤销和密码找回的基础上，交付普通用户可用的安全中心：查看自己的安全状态、活跃会话和设备，撤销会话或退出全部设备，并申请一个短期有效的隐私数据导出包。

## 范围

- `GET /api/v1/me/security` 返回本人 MFA、当前会话、活跃会话和设备的安全摘要。
- `GET /api/v1/sessions` 返回本人仍有效的 refresh session 元数据；不返回 refresh token hash。
- `DELETE /api/v1/sessions` 撤销本人全部 refresh sessions，保留当前短时 access token 的自然过期语义。
- `POST /api/v1/privacy/export` 生成一次性、15 分钟有效的导出包。
- `GET /api/v1/privacy/export/{exportId}` 只允许本人下载未过期且未消费的导出包，下载后立即消费。
- Web `/security` 页面提供 MFA 状态/操作、会话撤销、设备撤销和导出下载。
- OpenAPI、generated types、typed client、Java/前端/Chromium 测试和验收文档同步。

## 导出边界

导出包采用显式 `scope=identity_security_metadata_v1`，包含：

- 账号 ID、邮箱、账号状态、注册时间；
- 会话 ID、当前标记、创建时间、过期时间；
- 设备 ID、平台、安装标识、应用版本、通知权限和时间字段；
- MFA 是否启用和启用时间，不包含任何 MFA secret 或恢复码。

导出包绝不包含密码、密码哈希、access/refresh token、token hash、MFA secret、恢复码、推送 token/hash、完整 IP、私有策略源码或内部基础设施字段。策略源码、回测结果和对象存储二进制产物不属于本首版导出范围；这些内容继续通过各自的授权下载接口获取。

## 数据与安全设计

- 新增 Flyway `V034__privacy_exports.sql`，保存 export ID、user ID、scope、JSON payload、过期时间、消费时间和创建时间。
- 导出 payload 在服务端通过明确字段白名单生成，不接受客户端字段选择；数据库查询按 `user_id/owner_id` 绑定当前主体。
- 下载查询同时校验 owner、未过期和未消费，并使用条件更新消费，避免同一导出包重复下载。
- 导出申请写入现有 `audit_logs`，只记录操作者、导出 ID 和 scope，不写入导出内容。
- 安全中心只显示后端已有字段。当前数据库没有 IP 粗略位置和登录活动表，因此页面显示“不可用”而不伪造位置或活动。

## 前端交互

- `/security` 进入后并行读取安全摘要和设备列表，分别处理加载、空、错误和重试。
- MFA 未启用时可发起 setup、填写 6 位验证码确认；成功后仅在确认结果弹窗展示一次恢复码。
- MFA 已启用时可输入当前验证码或恢复码关闭 MFA；关闭后刷新安全摘要并提示需要重新登录其他设备。
- 会话可逐条撤销；“退出全部设备”需要二次确认，成功后清理本地 token 并回到 `/login`。
- 导出按钮请求导出元数据，再以 blob 下载 JSON；下载失败保留页面状态并提供重试。

## 错误处理

- 未认证统一返回现有 401；越权资源不得通过错误信息泄露存在性。
- 导出不存在、非本人、过期或已消费统一返回 404/410 的结构化错误，不返回 payload。
- 导出存储或 JSON 序列化失败返回 500，审计只记录失败动作，不暴露 SQL 或内部异常。
- MFA 错误沿用现有 `MFA_CODE_INVALID`、`MFA_NOT_ENABLED` 和 `MFA_ALREADY_ENABLED` 契约。

## 测试验收

- Java：迁移、导出字段白名单、owner/expiry/one-time download、会话列表/全撤销、controller status contract。
- 前端：typed client 路径和响应、页面加载/错误/重试、MFA confirmation、会话撤销、导出 blob 下载和退出全部设备。
- 集成：Java 21 全量、前端 Jest/typecheck/build/OpenAPI、真实前后端重启、普通账号浏览器点击安全中心、会话撤销和导出下载。

## 非目标

本切片不实现邮箱验证、邮箱变更、短信 OTP、WebAuthn、账号注销冷静期、真实异步对象存储导出和管理员代重置 MFA。
