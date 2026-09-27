# Helix R7-08 验收记录

更新时间：2026-08-15

## 1. 本轮范围

本轮沿用 R7-07 交接文档，完成已冻结通知 Web 契约的纵向切片：

- Java 新增 V024 `notifications` 表和索引，通知归属通过 `user_id` 外键约束。
- 新增认证用户通知分页 `GET /api/v1/notifications`，支持稳定 `cursor` 和 `pageSize`，只返回 `id/type/createdAt/read` 摘要。
- 新增 `POST /api/v1/notifications/{notificationId}/read`，标记已读保持幂等，非本人或不存在通知返回 404。
- Web 新增 `typedNotificationClient`，顶栏通知按钮改为真实 API 数据，覆盖加载、空、读取失败、重试、未读数和标记已读后的本地状态更新。
- 浏览器主流程新增注册后等待真实通知 GET、点击通知按钮并验证空状态，然后继续策略、回测、积分流水和退出登录。

通知产生、领域 Outbox 消费、SSE/推送渠道和通知内容编排不在本轮范围内，因此新注册用户看到空状态是预期行为。

## 2. 变更文件

- `backend/src/main/resources/db/migration/V024__notifications.sql`
- `backend/src/main/java/com/helix/quant/notification/`
- `backend/src/test/java/com/helix/quant/notification/`
- `frontend/src/services/typedHelixApi.ts`
- `frontend/src/services/typedHelixApi.test.js`
- `frontend/src/components/layouts/HelixWorkspaceLayout.js`
- `frontend/src/components/layouts/HelixWorkspaceLayout.test.js`
- `frontend/src/components/layouts/helixWorkspace.css`
- `frontend/e2e/workspace-flow.spec.js`

## 3. 测试证据

以下命令在本轮重新执行并通过：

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

- 前端 Jest：25 suites / 112 tests passed。
- Java：196 tests，0 failures，0 errors；使用 Temurin 24。
- Playwright Chromium：5 passed，包含真实 Java live/ready、公开认证、深层路由硬刷新和通知按钮空状态点击。
- OpenAPI 生成、TypeScript、Vite 构建和 `git diff --check` 通过。

## 4. 重启后集成证据

- Java API：`http://127.0.0.1:8082`，Vite：`http://127.0.0.1:3002`。
- `GET /health/live`：200；`GET /health/ready`：200。
- 重启日志确认 PostgreSQL schema 从 v023 迁移到 v024。
- 未认证 `GET /api/v1/notifications` 和标记已读请求均返回 401。
- 真实注册会话读取通知返回 200、空列表；不存在通知标记已读返回 404。
- 浏览器真实点击通知按钮后显示“暂无通知”，并继续完成策略、回测、积分流水和退出登录主链。

## 5. 保持开放范围

本轮没有声称完成通知生产、领域事件消费、SSE/实时推送、微信/App 渠道、真实 Gateway/Celery、R8 历史迁移切流或未进入 OpenAPI 的 legacy 页面。
