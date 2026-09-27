# Admin Gateway Observability Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Expose protected Gateway operational metrics through the Helix administrator overview without exposing Gateway URLs or secrets to the browser.

**Architecture:** QWeSDK Gateway adds an HMAC-protected operational summary backed by its existing SQLite run state. Helix Java calls that endpoint server-side with a short timeout, merges the result into the existing admin overview, and degrades only the Gateway service row when unavailable. The frontend renders the existing authenticated overview response and never calls Gateway directly.

**Tech Stack:** Python 3.11, SQLite, Celery Gateway, Java 21, Spring Boot, JDK `HttpClient`, Jackson, React, TypeScript, Jest, pytest.

## Global Constraints

- Keep `GET /health` unauthenticated for container healthchecks; protect only `GET /internal/v1/ops/summary` with HMAC.
- Count `queued`, `running`, and recent `failed` business runs from Gateway SQLite; do not claim Redis physical queue depth.
- Gateway failures must degrade the Gateway service row while preserving the Helix admin overview response.
- Do not return secrets, Redis addresses, SQLite paths, task IDs, user code, or internal RunSpec fields.
- Keep the existing `ADMIN_OVERVIEW_READ` permission and frontend-only Helix API boundary.

### Task 1: Implement Gateway Operational Summary

**Files:**
- Modify: `/Users/nan/git/QWeSDK/gateway/backtest_store.py`
- Modify: `/Users/nan/git/QWeSDK/gateway/gateway_service.py`
- Modify: `/Users/nan/git/QWeSDK/gateway/app.py`
- Test: `/Users/nan/git/QWeSDK/gateway/tests/test_backtest_store.py`
- Test: `/Users/nan/git/QWeSDK/gateway/tests/test_gateway_service.py`
- Test: `/Users/nan/git/QWeSDK/gateway/tests/test_app_api.py`

**Interfaces:**
- Produce `BacktestStore.get_operational_summary(now: datetime) -> dict[str, int]`.
- Produce `GatewayService.operational_summary(headers: dict[str, str], path: str) -> dict[str, Any]`.
- Expose `GET /internal/v1/ops/summary` with `X-Timestamp` and `X-Helix-Internal-Signature`.

- [x] Write tests for status aggregates, signed requests, rejected requests, and JSON response shape.
- [x] Run the focused Gateway tests during implementation and verify the endpoint and aggregate behavior.
- [x] Add parameterized SQLite aggregation and canonical HMAC verification for method/path/timestamp.
- [x] Register the route and return only the operational summary fields.
- [x] Run Gateway tests and compileall; `21 passed`.

### Task 2: Add Helix Java Gateway Operations Client

**Files:**
- Create: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/admin/GatewayOperationsClient.java`
- Create: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/admin/GatewayOperationsSummary.java`
- Test: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/admin/GatewayOperationsClientTest.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/resources/application.yml`

**Interfaces:**
- Consume `helix.execution.gateway.enabled`, `base-url`, `signing-secret`, and `ops-timeout-ms`.
- Produce `GatewayOperationsSummary fetch()` with status and nullable metrics.

- [x] Write client tests for valid JSON, HMAC headers, timeout/connection failure, non-2xx, and invalid JSON.
- [x] Run the focused Maven test during implementation and verify the client behavior.
- [x] Implement the client with a fixed path, short timeout, UTC timestamp, and constant-time-independent server verification.
- [x] Return controlled error categories without exposing the Gateway URL or secret.
- [x] Run focused Java tests and confirm they pass.

### Task 3: Merge Gateway Data Into the Admin Overview

**Files:**
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/admin/AdminOverview.java`
- Modify: `/Users/nan/git/Helix/backend/src/main/java/com/helix/quant/admin/AdminOverviewService.java`
- Modify: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/admin/AdminOverviewControllerTest.java`
- Add or modify: `/Users/nan/git/Helix/backend/src/test/java/com/helix/quant/admin/AdminOverviewServiceTest.java`

- [x] Extend `ServiceHealth` with nullable `queuedTasks`, `runningTasks`, and `failedTasksLast24h` fields.
- [x] Add tests proving `UP` mapping, `DISABLED` state, and local Gateway failure do not fail the whole overview.
- [x] Inject the client into `AdminOverviewService` and map controlled states to the existing service list.
- [x] Preserve the existing controller authentication and `ADMIN_OVERVIEW_READ` checks.
- [x] Run the admin Java tests and the full Maven suite; both pass.

### Task 4: Render Gateway Metrics in the Helix Admin Page

**Files:**
- Modify: `/Users/nan/git/Helix/frontend/src/pages/AdminOverview.js`
- Modify: `/Users/nan/git/Helix/frontend/src/pages/AdminOverview.test.js`
- Modify: `/Users/nan/git/Helix/frontend/src/generated/helix-api.d.ts`

- [x] Add frontend tests for Gateway metrics, null values, `UP`, `DOWN`, and `DISABLED` states.
- [x] Run the focused Jest test during implementation and verify the new assertions.
- [x] Add metric columns to the existing dependency table and render null as `--`.
- [x] Add neutral styling for `DISABLED` while preserving existing `UP`, `DOWN`, and `UNKNOWN` behavior.
- [x] Run focused Jest tests, the full frontend suite, typecheck, and build; `245 tests passed`.

### Task 5: Verify Deployment and Cross-Service Behavior

**Files:**
- Modify: `/Users/nan/git/QWeSDK/docker/docker-compose.runtime.yml`
- Modify: `/Users/nan/git/Helix/docs/superpowers/specs/2026-08-30-admin-gateway-observability-design.md`

- [x] Bind the local Gateway port to `127.0.0.1` when Helix Java runs on the host, and document private-network-only access for container deployments.
- [x] Run Gateway pytest, Java Maven tests, frontend tests, frontend build, compile checks, OpenAPI parsing, and `git diff --check`.
- [ ] Exercise admin overview with Gateway up and stopped; verify the browser requests only Helix API paths in a real deployment.
- [x] Record the unavailable real-container/browser integration check in the design document.
