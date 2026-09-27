# R7-11 Typed Template Clone Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move the reachable Web template clone flow onto the generated OpenAPI typed client.

**Architecture:** Keep the existing `typedTemplateClient` boundary as the only supported request path for template list, detail, and clone. Replace legacy response assumptions in `StrategyClone` with generated fields and isolate optional category loading from the primary template workflow.

**Tech Stack:** React, Ant Design, Jest Testing Library, openapi-fetch, generated OpenAPI declarations, Playwright Chromium, Spring Boot Java API already implemented by R7-06.

## Global Constraints

- Keep the existing workspace and fixed service ports: backend `8082`, frontend `3002`.
- Preserve Bearer authentication and owner/permission behavior; never send owner fields from the browser.
- Do not add a migration, delete template behavior, category API migration, object-storage behavior, or new dependencies.
- Use `apply_patch` for edits and preserve unrelated existing uncommitted changes.
- Use Temurin 24 for Java commands.

---

### Task 1: Typed template clone client contract and page tests

**Files:**
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Create: `frontend/src/pages/StrategyClone.test.js`

**Interfaces:**
- `typedTemplateClient.list({ q, pageSize })` returns `PageTemplate`.
- `typedTemplateClient.get(templateId)` returns `Template`.
- `typedTemplateClient.clone(templateId)` returns `Strategy`.

- [ ] **Step 1: Add typed client assertions** for template list query, detail path, clone path, Bearer header, and generated response handling.
- [ ] **Step 2: Add page tests** for template rows, selecting a row and loading details, empty state, list retry, and clone success navigation.
- [ ] **Step 3: Run the focused tests** and verify the new page tests fail before implementation.

### Task 2: Migrate StrategyClone to typed OpenAPI requests

**Files:**
- Modify: `frontend/src/pages/StrategyClone.js`

**Interfaces:**
- The page owns `query`, selected template ID/detail, generated strategy name, loading/error state, and retry callbacks.
- Category tree loading remains optional and cannot replace or block typed template requests.

- [ ] **Step 1: Replace template list/detail/clone imports and calls** with `typedTemplateClient` while preserving the existing route and primary controls.
- [ ] **Step 2: Normalize generated template fields** (`id`, `name`, `description`, `riskLevel`) and remove `_id` assumptions from selection and clone.
- [ ] **Step 3: Add independent list/detail/clone error states** with visible retry actions and preserve selection on clone failure.
- [ ] **Step 4: Run the focused typed client and StrategyClone tests** and verify all pass.

### Task 3: Browser and regression acceptance

**Files:**
- Modify: `frontend/e2e/workspace-flow.spec.js`
- Modify: `frontend/e2e/deep-route-auth.spec.js`
- Create: `docs/current/Helix-R7-11验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/current/Helix前端API与状态映射.md`

- [ ] **Step 1: Add a browser click path** from the authenticated strategy workspace into `/strategy/clone`, assert the typed template list request and empty/error-safe state, and return to `/my-strategies`.
- [ ] **Step 2: Run OpenAPI generation, typecheck, full Jest, Vite build, Java full tests, and `git diff --check`.**
- [ ] **Step 3: Restart only confirmed Helix listeners on 8082 and 3002**, then check live, ready, frontend root, and unauthenticated API behavior.
- [ ] **Step 4: Run all Chromium E2E with `HELIX_E2E_CHECK_BACKEND=true` and record exact counts, PIDs, and warnings.
- [ ] **Step 5: Update the acceptance and handoff documents**, explicitly retaining unimplemented category management, artifact download, real Gateway/Celery, and R8 scope.
