# Helix D-12.4 管理员代重置 MFA 验收记录

状态：实现完成，最终门禁通过
日期：2026-08-16

## 实现范围

- 新增 `POST /api/v1/admin/users/{userId}/mfa-reset`，要求 `ADMIN_MFA_RESET`。
- 新增 Flyway `V035__admin_mfa_reset.sql`，将权限加入 ADMIN role 和当前 ADMIN policy。
- 管理员操作清除目标用户 MFA 绑定与恢复码，撤销目标用户活跃 refresh sessions，并写入 `ADMIN_USER_MFA_RESET` 审计。
- 返回只包含 `{accepted:true}`，不返回密码、token、secret、恢复码、推送凭据或临时验证码。
- `/admin/users` 增加“重置 MFA”按钮、理由确认和成功刷新；真实管理员浏览器用例仅在显式 fixture 存在时执行。

## 测试证据

以下结果在最终重启和门禁执行后回填：

| 检查项 | 结果 |
|---|---|
| Java 21 D-12.4 定向测试 | 通过 |
| Java 21 全量测试 | `349 tests / 0 failures / 0 errors / 0 skipped` |
| 前端 D-12.4 定向测试 | 通过 |
| 前端 Jest 全量 | `32 suites / 180 tests passed` |
| OpenAPI 生成与 TypeScript | 通过 |
| Vite build | 通过 |
| Node acceptance | `3/3` 通过 |
| 重启后 HTTP live/ready/frontend | `8082/3002` 均 HTTP `200` |
| Chromium 普通用户 403 | 显式 fixture 缺失时跳过 |
| Chromium 管理员点击 `202` | 显式 fixture 缺失时跳过 |
| release/full gate | 通过；本轮完整 Chromium `20 passed / 10 skipped / 0 failed` |

## 安全边界

没有显式账号 fixture 时不声称管理员成功。真实 SMTP、真实云对象、真实 Gateway/Celery 和移动端仍不属于本切片。
