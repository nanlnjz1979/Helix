# Test Agent Web Console Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a local web console that starts the existing Helix `.mjs` test suites and displays structured progress, logs, failures, and final reports in real time.

**Architecture:** Keep test execution in Node.js and expose a small local control server. The React/Vite frontend consumes run state and Server-Sent Events (SSE); existing `suites.json`, runner, acceptance flows, redaction, and report generation remain the source of truth.

**Tech Stack:** Node.js ESM, built-in `http`, React 18, React Router, existing Vite/Playwright setup, SSE.

## Global Constraints

- The web control server listens on localhost by default and never executes browser-provided arbitrary commands.
- Existing CLI entry points and `.mjs` acceptance flows remain usable.
- Passwords, tokens, cookies, private keys, and raw authorization headers are redacted before events reach the browser.
- The first web MVP supports one active run, cancellation, live progress, and report links.
- No automatic service startup or production database mutation is added in this MVP.

---

### Task 1: Structured Agent Events

**Files:**
- Modify: `tests/agent/helix-test-agent.mjs`
- Modify: `tests/runner/run-release-gate.mjs`
- Modify: `tests/agent/report-generator.mjs`
- Create: `tests/agent/event-bus.mjs`
- Test: `tests/agent/event-bus.test.mjs`

**Interfaces:**
- `createEventBus({ onEvent }) -> { emit, close }`
- `runReleaseGate({ ..., onEvent })`
- Event shape: `{ type, runId, timestamp, suiteId?, status?, message?, data? }`

- [ ] **Step 1: Write failing event bus tests**
- [ ] **Step 2: Run `node --test tests/agent/event-bus.test.mjs` and verify the missing module failure**
- [ ] **Step 3: Implement the minimal event bus with redaction and sequence numbers**
- [ ] **Step 4: Emit run, environment, suite, output, and completion events from the existing agent/runner**
- [ ] **Step 5: Preserve `events.jsonl` output and run focused tests**

### Task 2: Local Web Agent Server

**Files:**
- Create: `tests/web-agent-server.mjs`
- Create: `tests/web-agent-server.test.mjs`
- Modify: `tests/agent/process-env.mjs`
- Modify: `tests/README.md`

**Interfaces:**
- `POST /api/test-agent/runs` with `{ profile, only?, changedOnly?, diagnose? }`
- `GET /api/test-agent/runs/:runId`
- `GET /api/test-agent/runs/:runId/events`
- `POST /api/test-agent/runs/:runId/cancel`
- `GET /api/test-agent/runs/:runId/report/:file`

- [ ] **Step 1: Write failing HTTP tests for start, state, SSE, cancel, and unknown run**
- [ ] **Step 2: Run the focused test and verify failure**
- [ ] **Step 3: Implement one-run-at-a-time lifecycle management around the existing agent**
- [ ] **Step 4: Stream events to connected SSE clients and persist redacted state**
- [ ] **Step 5: Run focused server tests and verify cancellation does not report a false pass**

### Task 3: React Test Console

**Files:**
- Create: `frontend/src/pages/TestAgent.js`
- Create: `frontend/src/pages/TestAgent.css`
- Create: `frontend/src/pages/TestAgent.test.js`
- Modify: `frontend/src/App.js`

**Interfaces:**
- Page route: `/test-agent`
- Browser client calls the local server at `VITE_TEST_AGENT_BASE_URL` or `/api/test-agent`
- UI states: idle, starting, running, passed, failed, blocked, cancelled

- [ ] **Step 1: Write failing component tests for idle and event-driven running states**
- [ ] **Step 2: Run focused Jest tests and verify failure**
- [ ] **Step 3: Implement profile controls, start/cancel actions, progress timeline, live log, and summary**
- [ ] **Step 4: Add accessible status labels and responsive layout**
- [ ] **Step 5: Run focused frontend tests and typecheck**

### Task 4: End-to-End Web Verification

**Files:**
- Create: `frontend/e2e/test-agent-console.spec.js`
- Modify: `frontend/playwright.config.cjs`
- Modify: `tests/README.md`

- [ ] **Step 1: Start the local web agent server and frontend**
- [ ] **Step 2: Run the contract suite through the web console**
- [ ] **Step 3: Verify Playwright observes suite start, live output, pass status, and report path**
- [ ] **Step 4: Verify cancellation and blocked prerequisite states**
- [ ] **Step 5: Run the focused frontend and Agent regression suites**
