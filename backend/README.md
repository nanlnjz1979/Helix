# Helix Java API

Java API 当前提供健康检查、密码认证/会话轮换、当前用户查询、回测创建前的领域输入校验，以及 PostgreSQL/Flyway 基线。
回测仍停留在 `created` 状态，不接入真实用户回测执行链路。

## 环境变量

```text
HELIX_DB_URL=jdbc:postgresql://127.0.0.1:5432/helix
HELIX_DB_USERNAME=helix
HELIX_DB_PASSWORD=helix
HELIX_API_PORT=8080
HELIX_DEV_USER_HEADER_ENABLED=true
HELIX_AUTH_SIGNING_SECRET=至少32字符的随机服务端密钥
HELIX_AUTH_ACCESS_TTL_SECONDS=900
HELIX_AUTH_MFA_ENCRYPTION_KEY=Base64编码的32字节随机密钥
HELIX_ADMIN_BOOTSTRAP_ENABLED=false
HELIX_ADMIN_BOOTSTRAP_RESET=false
HELIX_ADMIN_BOOTSTRAP_RESET_NONCE=仅一次恢复使用的新随机值
HELIX_E2E_ADMIN_EMAIL=管理员邮箱
HELIX_E2E_ADMIN_PASSWORD=密码管理器生成的16位以上随机密码
```

## 启动

需要 Java 21 和 Maven。先启动隔离的 PostgreSQL，再执行：

```bash
./scripts/helix-dev.sh ./scripts/helix-java21.sh mvn spring-boot:run
```

`helix-dev.sh` 首次运行会在仓库根目录生成 `.helix-dev.env`（已 git 忽略），写入
`HELIX_AUTH_SIGNING_SECRET`、`HELIX_AUTH_MFA_ENCRYPTION_KEY`、`HELIX_INTERNAL_SIGNING_SECRET`
三个随机密钥，之后每次复用同一份再执行命令。

这三个变量**没有默认值**，缺失时应用启动即失败并指出缺的是哪一个。曾经留过 `change-me` 占位串，
它能通过 32 字符长度校验，漏配环境变量时就会用一个人人皆知的密钥签名，令牌可被伪造——所以删掉了。
`HELIX_AUTH_MFA_ENCRYPTION_KEY` 必须在后续重启时保持不变，否则已保存的 MFA 密文无法解密。

`HELIX_MAIL_PASSWORD`（QQ 邮箱授权码）同样没有默认值，开启邮件时需显式注入。首次管理员 bootstrap 还要求邮箱格式的账号和至少 16 位、排除常见词与账号信息的随机密码；固定默认密码不会通过校验。

`HELIX_ADMIN_BOOTSTRAP_ENABLED` 只控制管理员初始化/恢复流程，不是 MFA 开关。首次初始化时，服务从 `HELIX_E2E_ADMIN_EMAIL` 和 `HELIX_E2E_ADMIN_PASSWORD` 读取管理员凭据，密码以 BCrypt 哈希写入数据库，并要求首次登录改密。bootstrap guard 完成后，普通启动不会覆盖已有密码。

回测 Outbox 投递达到重试上限且 Gateway 未返回接收凭证时，服务会将 Run 标记为 `failed/submission_failed`，在同一事务中释放并发租约并通过积分账本退款。历史脏记录恢复默认关闭；仅在确认数据库筛选结果后临时设置 `HELIX_BACKTEST_SUBMISSION_RECOVERY_ENABLED=true`、`HELIX_BACKTEST_SUBMISSION_RECOVERY_CONFIRMATION=RECOVER_FAILED_SUBMISSIONS` 和可选的 `HELIX_BACKTEST_SUBMISSION_RECOVERY_MAX_RUNS`，成功启动一次后立即关闭恢复开关。不要直接修改余额、租约或 Run 状态。

邮箱验证和密码重置邮件通过 `HELIX_MAIL_ENABLED=true` 开启。QQ 邮箱 SMTP 使用 `HELIX_MAIL_HOST=smtp.qq.com`、`HELIX_MAIL_PORT=465`、完整邮箱地址和邮箱授权码；授权码只通过 `HELIX_MAIL_PASSWORD` 注入。`HELIX_PASSWORD_RESET_BASE_URL` 应配置为前端公网地址，例如 `http://127.0.0.1:3002`，不要配置为后端 API 地址。注册后用户必须先点击 `/verify-email` 链接才能登录。

忘记管理员密码时，临时同时设置 `HELIX_ADMIN_BOOTSTRAP_RESET=true` 和一个新的 `HELIX_ADMIN_BOOTSTRAP_RESET_NONCE`。恢复会保留原用户 ID 和审计历史，更新配置的邮箱/密码，撤销全部旧会话，并再次要求首次登录改密。相同 nonce 重启不会重复恢复；完成后立即关闭 `RESET` 并移除邮箱、密码和 nonce 变量。不要把真实密码、MFA 密钥或 nonce 写进 `application.yml`、源码或日志。

密码登录若返回 `202` 和 `status=password_change_required`，使用返回的 `challengeId` 调用 `POST /api/v1/auth/password/change`，提交新密码；成功后才获得正常会话，已启用 MFA 的账号会继续进入 MFA challenge。

健康检查：

```bash
curl http://localhost:8080/health/live
curl http://localhost:8080/health/ready
```

`/health/live` 只表示进程存活；`/health/ready` 会执行 `SELECT 1`，数据库不可用时返回 HTTP 503。Flyway 只向前迁移，业务数据导入不放在 Flyway 文件中。

## R2-03 认证接口

```bash
curl -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"secret-123"}'

curl -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"secret-123"}'
```

登录/注册响应中的 access token 只用于 `Authorization: Bearer`，refresh token 只能提交到 `/api/v1/auth/refresh`，不要写入日志、URL 或代码仓库。`GET /api/v1/me` 需要 access token。

## R2-01/R2-02/R2-03-02 回测生命周期开发入口

R2-01 已提供最小回测创建和归属查询；R2-02 在写入前校验已发布策略版本、参数 Schema、数据集版本、manifest、复权、质量状态和日期覆盖范围：

```bash
curl -X POST http://localhost:8080/api/v1/backtests \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: local-run-001' \
  -H 'X-Helix-User-Id: local-user-1' \
  -d '{"strategyVersionId":"sv-1","parameters":{"shortWindow":5,"longWindow":20},"dataset":{"id":"cn-stock-daily","version":"2026-08-11","manifestHash":"sha256:manifest","adjustmentMode":"前复权"},"dateRange":{"start":"2024-01-01","end":"2024-12-31"},"initialCapital":100000,"benchmark":"000300.SH"}'
```

该接口只落库 `created` 状态和不可变请求快照，不扣积分、不调用 Gateway/Celery、不执行 QWeSDK。快照同时保存服务端目录中的策略版本号、模板版本、代码 hash、参数 Schema、数据 manifest、覆盖范围和质量状态。正式联调使用 Bearer access token；`X-Helix-User-Id` 仅在 `HELIX_DEV_USER_HEADER_ENABLED=true` 时作为本地兼容入口，服务端优先采用认证主体，预发布和生产必须设置为 `false`。

## 前端联调

Vite 开发服务器通过 `frontend/vite.config.js` 代理请求（CRA 回退仍保留在 `frontend/src/setupProxy.js`）：

- `/health/*` 和 `/api/v1/*` -> `${VITE_HELIX_JAVA_API_TARGET:-${HELIX_JAVA_API_TARGET:-http://127.0.0.1:8082}}`
启动前端时可覆盖 Java API 地址：

```bash
VITE_HELIX_JAVA_API_TARGET=http://127.0.0.1:8082 npm start
```

健康检查客户端使用 `/health/*`，业务客户端使用版本化的 `/api/v1/*`，两者不能混用。

## VS Code 启动

打开 Helix 项目后，在“运行和调试”面板选择：

- `Helix 前端`：启动 React 开发服务器 `http://127.0.0.1:3001`
- `Helix 后端（Java）`：启动 Spring Boot API `http://127.0.0.1:8080`

配置文件位于 `.vscode/launch.json`。Java 启动项使用本地 PostgreSQL：数据库 `helix`、用户 `helix`、密码 `helix`、端口 `5432`，并启用 Flyway 迁移。
