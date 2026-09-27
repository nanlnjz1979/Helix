# R5-05 Backtest Quality Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为回测结果提供受归属和权限保护的数据质量告警报告及前端查看交互。

**Architecture:** Java Service 从已持久化的 `BacktestResult.warnings` 和 Run 快照规范化告警 DTO；Controller 负责身份和 `BACKTEST_READ`；React 结果页通过 API Client 查询并展示质量状态。

**Tech Stack:** Java 21+/Spring Boot 3、React、Ant Design、Jest、Spring MockMvc。

## Global Constraints

- PostgreSQL 是业务主库；本切片不新增表，复用结果 JSON。
- 前端只调用 `/api/v1`，不读取 ownerId、QWeSDK 私有字段或内部地址。
- Run 归属、权限和结果状态由服务端裁决；质量告警不能改变 Run 终态。

### Task 1: Quality DTO and service

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestQualityAlert.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestQualityReport.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestQualityService.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestQualityServiceTest.java`

**Interfaces:**
- Consumes: `BacktestRunRepository.findByIdForOwner`, `BacktestResultRepository.findByRunId`.
- Produces: `Optional<BacktestQualityReport> getForOwner(String runId, String ownerId)`.

- [x] Write tests for empty warnings, warning/blocking normalization, complex fields, unavailable result, and ownership.
- [x] Run `mvn -Dtest=BacktestQualityServiceTest test` and verify the new tests fail because the service is absent.
- [x] Implement immutable records and deterministic normalization with no raw warning map passthrough.
- [x] Run the focused test again and require green.

### Task 2: Protected API and contract

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestQualityController.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestQualityControllerTest.java`
- Modify: `docs/current/api/openapi.yaml`

**Interfaces:**
- Consumes: `BacktestQualityService.getForOwner`.
- Produces: `GET /api/v1/backtests/{runId}/quality` with 200/202/403 responses.

- [x] Write MockMvc tests for 200, 202 and permission denial.
- [x] Run focused controller tests and verify failure before implementation.
- [x] Implement identity resolution matching existing result/report controllers.
- [x] Add schemas and response definitions to OpenAPI.
- [x] Run focused tests and YAML parse validation.

### Task 3: Web quality interaction

**Files:**
- Modify: `frontend/src/services/helixApi.js`
- Modify: `frontend/src/services/helixApi.test.js`
- Modify: `frontend/src/pages/BacktestResultSummary.js`
- Modify: `frontend/src/pages/BacktestResultSummary.test.js`

**Interfaces:**
- Consumes: `backtestClient.getQuality(runId, developmentUserId)`.
- Produces: quality summary, alert detail and retry UI on the result page.

- [x] Add client request test and page tests for warning/blocking/202/error states.
- [x] Run focused tests and verify red before implementation.
- [x] Implement API client and page card/table with explicit loading and retry states.
- [x] Run focused tests and then the full frontend test suite/build.

### Task 4: Integration acceptance

- [x] Confirm the existing frontend (3001) and Java process (8081) are listening; direct restart is constrained by the local sandbox and existing processes were preserved.
- [ ] Verify health, permission-denied API, result quality 202/200 with seeded data. Blocked: current PostgreSQL connection is unavailable and no authorized succeeded Run is seeded.
- [x] Use the in-app browser to navigate through the backtest and comparison pages, click same-ID validation and backend retry paths, and capture visible states. Result-page quality click is blocked by missing authorized Run.
- [x] Run Java/full frontend tests, build, `git diff --check`, and report real database limitations separately.
