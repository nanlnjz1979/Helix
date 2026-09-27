# R7-22 Test Agent Browser Lifecycle Implementation Plan

> **For agentic workers:** Execute this plan task-by-task with tests and documentation checkpoints.

**Goal:** Make Test Agent Chromium acceptance self-contained by managing the local API and Vite services through Playwright readiness checks.

**Architecture:** The existing local Node Test Agent server exposes a non-sensitive health probe. Playwright starts or reuses that server and the frontend as two independent `webServer` entries; application routes and runtime startup remain unchanged.

**Tech Stack:** Node.js ESM HTTP server, Playwright, Vite, Node test runner.

## Global Constraints

- Keep Test Agent bound to localhost.
- Do not expose credentials, tokens, report paths or run state from `/health`.
- Do not add production service orchestration.
- Preserve existing Test Agent API and SSE behavior.

### Task 1: Readiness contract

**Files:**
- Modify: `tests/web-agent-server.mjs`
- Test: `tests/web-agent-server.test.mjs`

- [x] Add a failing test for `GET /health` returning `{ status: "UP" }`.
- [x] Implement the fixed readiness response.
- [x] Run the HTTP test file and verify all tests pass.

### Task 2: Playwright service lifecycle

**Files:**
- Modify: `frontend/playwright.config.cjs`
- Test: `frontend/playwright.config.test.cjs`

- [x] Add a failing configuration assertion for a reusable 3010 Test Agent service.
- [x] Configure readiness URL `http://127.0.0.1:3010/health` and retain the Vite service.
- [x] Run the configuration test and the focused Chromium suite.

### Task 3: Release evidence

**Files:**
- Create: `docs/current/Helix-R7-22验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

- [x] Record exact test counts, ports, Java version, browser results and skipped-fixture limits.
- [x] Mark R7-22 complete and state that real production gateway/worker integration remains out of scope.
- [x] Run `git diff --check` after documentation updates.
