# Helix R7-07 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮沿用 R7-06 交接文档确定的下一阶段入口，完成已冻结 Web 契约中的积分流水纵向切片：

- Java 新增只读 `GET /api/v1/points/ledger`，按当前认证用户过滤账本，支持 `cursor` 和 `pageSize` 分页。
- 查询边界独立于积分 HOLD/SETTLE/RELEASE/REFUND 写入 Repository；不改变余额、积分规则或账本写入语义。
- 流水金额、可用变化和冻结变化按 OpenAPI 字符串字段返回，排序使用 `created_at DESC, id DESC` 稳定游标。
- Web typed client 新增 `typedEntitlementClient.getLedger()`；权益页展示流水、空状态和流水服务降级状态。
- 新增真实 Chromium 点击主流程：注册 -> 策略 -> 回测 -> 积分与权益 -> 退出登录。

## 2. 变更文件

- `backend/src/main/java/com/helix/quant/entitlement/PointsLedgerController.java`
- `backend/src/main/java/com/helix/quant/entitlement/PointsLedgerQueryService.java`
- `backend/src/main/java/com/helix/quant/entitlement/JdbcPointsLedgerQueryRepository.java`
- `backend/src/main/java/com/helix/quant/entitlement/PointsLedgerEntry.java`
- `backend/src/main/java/com/helix/quant/entitlement/PointsLedgerPage.java`
- `backend/src/main/java/com/helix/quant/entitlement/PointsLedgerQueryRepository.java`
- `backend/src/main/java/com/helix/quant/entitlement/PointsLedgerValidationException.java`
- `frontend/src/services/typedHelixApi.ts`
- `frontend/src/pages/Entitlements.js`、`Entitlements.css`
- `frontend/e2e/workspace-flow.spec.js`

## 3. 测试证据

以下命令均在本轮执行并通过：

```bash
npm --prefix frontend run generate:api
npm --prefix frontend run typecheck
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run build
JAVA_HOME=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home \
PATH=/Users/nan/Library/Java/JavaVirtualMachines/temurin-24/Contents/Home/bin:$PATH \
mvn -q -f backend test
git diff --check
HELIX_E2E_CHECK_BACKEND=true \
HELIX_E2E_BACKEND_URL=http://127.0.0.1:8082 \
npm --prefix frontend run test:e2e
```

结果：

- 前端 Jest：25 suites / 109 tests passed。
- Java：190 tests，0 failures，0 errors；使用 Temurin 24。
- Playwright Chromium：5 passed，包含公开认证、深层路由硬刷新、Java 健康检查和本轮用户主链。
- Vite build、TypeScript、OpenAPI 生成和 `git diff --check` 通过。

## 4. 重启后运行状态

- Java API：`http://127.0.0.1:8082`
- Vite：`http://127.0.0.1:3002`
- `GET /health/live`：200，`status=UP`
- `GET /health/ready`：200，`status=UP`
- `HEAD /`：200
- Playwright 真实注册账号并访问 `/api/v1/points/ledger`：200

## 5. 保持开放范围

本轮没有声称完成微信绑定、邮箱验证、找回密码、设备管理、小程序/App、真实 Gateway/Celery、多实例 Pub/Sub、R8 历史迁移切流或未进入 OpenAPI 的 legacy 页面。积分管理员写操作、余额规则和账本写入也不在本轮修改范围内。
