# Helix R3-07 Execution Gateway 本地契约 Harness 验收记录

更新时间：2026-08-16

## 目标

在不依赖真实 Gateway、Celery、Broker、云凭据或外部账号的前提下，验证 R3-02 Java HTTP 出口与 Outbox 发布器的下游契约、签名边界、幂等行为和故障恢复。

## 实现

- 新增 `tests/execution-gateway-harness.mjs`，只绑定 `127.0.0.1`，默认端口 `3011`，提供 `/health` 和 `POST /v1/backtests/{runId}`。
- Harness 校验 RunSpec `schemaVersion`、路径/body `runId`、`X-Timestamp`、`X-Payload-SHA256`、现有 Java 兼容的 HMAC body 签名和幂等键。
- 相同幂等键和相同 payload 返回稳定关联结果；冲突复用返回 409；`HELIX_GATEWAY_HARNESS_FAIL_FIRST` 支持一次性 503 故障注入。
- 新增 Java 真实 Node 子进程集成测试，覆盖成功关联、Outbox retry、同一幂等键重试后 queued/published。
- 新增 `tests/run-execution-gateway-harness.sh`，不改变生产 `HELIX_EXECUTION_GATEWAY_ENABLED=false` 默认值。
- 设计与计划：[R3-07 design](/Users/nan/git/Helix/docs/superpowers/specs/2026-08-16-r3-07-execution-gateway-harness-design.md)、[R3-07 plan](/Users/nan/git/Helix/docs/superpowers/plans/2026-08-16-r3-07-execution-gateway-harness.md)。

## 测试证据

| 检查项 | 结果 |
|---|---|
| Harness Node 聚焦测试 | `6 passed / 0 failed` |
| Java Harness 真实进程聚焦测试 | `2 tests / 0 failures / 0 errors` |
| Node 全量测试 | `89 passed / 0 failed` |
| Java 21 全量测试 | `351 tests / 0 failures / 0 errors / 0 skipped` |
| 前端 Jest | `32 suites / 180 tests passed` |
| OpenAPI 重新生成 | 通过 |
| TypeScript typecheck | 通过 |
| Vite production build | 通过 |
| Playwright 配置契约 | `1 passed / 0 failed` |
| 静态敏感信息扫描 | 通过 |
| `git diff --check` | 通过 |
| unified quick release gate | `8 passed / 0 failed / 0 skipped` |
| 完整 Chromium | `22 passed / 8 skipped / 0 failed` |

完整 Chromium 共运行 30 个用例。8 个跳过项均为没有显式 fixture 时的受控跳过：管理员成功操作 7 项，以及独立真实安全中心账号 1 项；没有伪造管理员成功或真实账号结果。其余后端健康、认证、工作区主链、通知、密码找回、深层路由、Test Agent 控制台和视觉原型点击均执行并通过。

## 重启与集成验证

- `helix-backend` screen：`25920.helix-backend`；Java Temurin `21.0.12`，Java PID `25940`，端口 `8082`。
- `helix-frontend` screen：`25596.helix-frontend`；Vite Node PID `25612`，端口 `3002`。
- `GET http://127.0.0.1:8082/health/live`：HTTP `200`。
- `GET http://127.0.0.1:8082/health/ready`：HTTP `200`。
- `GET http://127.0.0.1:3002/`：HTTP `200`。
- Chromium 使用真实浏览器点击验证前端路由、错误/重试状态、认证重定向和主工作区链路；浏览器不直接访问内部 Gateway Harness。

## 范围边界

本轮完成的是本地契约 Harness，不是生产执行器。真实 Gateway/Celery、Celery Broker、Worker 事件回调、多实例 Pub/Sub、真实对象存储、SMTP/provider、移动端和 R8 历史迁移切流仍需外部环境或后续阶段。

## 结论

R3-07 本地契约验证和回归门禁完成；生产 Gateway 开关保持默认关闭，未引入真实凭据，前后端服务已重启并保持在 8082/3002 运行。
