# R5-04 Backtest Report Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为成功回测提供受归属保护、幂等的 HTML 报告生成与 Web 预览。

**Architecture:** Java application service 读取 PostgreSQL 已持久化结果，生成转义后的 HTML 并登记报告元数据；控制器统一执行身份和权限校验。React 结果页通过 `backtestClient` 请求报告并在 sandbox iframe 中预览。

**Tech Stack:** Java 21+/Spring Boot 3、PostgreSQL/Flyway、React、Ant Design、Jest。

## Global Constraints

- PostgreSQL 是业务主库；报告大对象未来必须迁移对象存储。
- 前端只调用 `/api/v1`，不读取 ownerId、QWeSDK 私有字段或内部地址。
- Run 状态、结果状态、归属和 `BACKTEST_READ` 权限由服务端最终裁决。

### Task 1: Report domain and persistence

**Files:** `backend/src/main/java/com/helix/quant/backtest/BacktestReport*.java`, `JdbcBacktestReportRepository.java`, `backend/src/main/resources/db/migration/V018__backtest_reports.sql`

- [x] Add failing service/repository tests for successful generation, idempotency and rejected non-success results.
- [x] Add report record/status/repository, V018 schema, and JDBC mapping.
- [x] Run `mvn -Dtest=BacktestReportServiceTest test` and require green.

### Task 2: Protected HTTP API

**Files:** `BacktestReportController.java`, `BacktestReportControllerTest.java`, `docs/current/api/openapi.yaml`

- [x] Cover POST, GET 202 and permission-denied tests.
- [x] Implement owner resolution, `BACKTEST_READ` enforcement and report responses.
- [x] Validate OpenAPI YAML and run Java full test suite.

### Task 3: Web report preview

**Files:** `frontend/src/services/helixApi.js`, `helixApi.test.js`, `BacktestResultSummary.js`, `BacktestResultSummary.test.js`

- [x] Add client tests for generate/get report and a click test for preview.
- [x] Add result-page action, loading/error/retry states and sandbox iframe.
- [x] Run frontend full tests and production build.

### Task 4: Integration acceptance

- [x] Start Java API on 8081 and verify `/health/live` 200 plus report endpoint permission 403 with a development header.
- [x] Run browser navigation and click checks against the live frontend; record that a successful report requires a seeded authorized succeeded Run.
- [x] Run `git diff --check` and report existing warnings separately from failures.
