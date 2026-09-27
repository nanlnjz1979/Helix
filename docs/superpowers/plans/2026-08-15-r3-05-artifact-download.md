# R3-05 Artifact Download Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Persist validated backtest artifact metadata and expose an ownership-checked, fail-closed download endpoint without connecting a real object-storage provider.

**Architecture:** Result callbacks carry artifact metadata into a dedicated `backtest_artifacts` table. A small `ArtifactStoragePort` separates authorization/metadata decisions from object access; production uses an unavailable adapter until S3/MinIO is configured, while tests use an explicit fixture adapter. The result query adds only controlled API download paths and never exposes object keys or permanent URLs.

**Tech Stack:** Java 21, Spring Boot 3, JdbcOperations, Flyway, PostgreSQL, React/TypeScript, OpenAPI, Jest, Maven, Playwright Chromium.

## Global Constraints

- Helix Java commands use `/Users/nan/git/Helix/scripts/helix-java21.sh`.
- Do not modify or revert unrelated existing worktree changes.
- Java never accesses Celery, Redis, Worker, or object storage directly.
- Do not return a download success response for an unavailable storage object.
- Every artifact is checked against the authenticated Run owner and lifecycle status.
- Manual edits use `apply_patch`; no `git reset --hard`, `git checkout --`, or cleanup commands.

### Task 1: Define Artifact Metadata and Persistence

**Files:**
- Create: `backend/src/main/resources/db/migration/V027__backtest_artifacts.sql`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestArtifact.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestArtifactStatus.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestArtifactRepository.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestArtifactRepository.java`
- Create: `backend/src/test/java/com/helix/quant/backtest/BacktestArtifactValidationTest.java`
- Create: `backend/src/test/java/com/helix/quant/backtest/JdbcBacktestArtifactRepositoryTest.java`

**Interfaces:**
- `BacktestArtifact` contains `artifactId`, `runId`, `ownerId`, `name`, `status`, `objectKey`, `format`, `contentType`, `sizeBytes`, `sha256`, `createdAt`, `expiresAt`, and `revokedAt`.
- `BacktestArtifactRepository.saveIfAbsent(BacktestArtifact artifact): boolean` is idempotent on `(run_id, name)`.
- `BacktestArtifactRepository.findByRunAndName(String runId, String name): Optional<BacktestArtifact>` and `findByRun(String runId): List<BacktestArtifact>` are read-only query methods.

- [ ] **Step 1: Write failing validation tests** for blank/unsafe names, path-like object keys, negative size, invalid SHA-256, unknown status, and a valid immutable artifact.
- [ ] **Step 2: Run `../scripts/helix-java21.sh mvn -q -Dtest=BacktestArtifactValidationTest test` and confirm the tests fail because the types/validator are absent.**
- [ ] **Step 3: Add the artifact status enum, value object validation, Flyway table, repository contract, and JDBC implementation.** Use a unique `(run_id, name)` constraint and never persist a public URL.
- [ ] **Step 4: Run the focused validation and repository tests and confirm they pass.**

### Task 2: Validate Result Artifacts and Expose Controlled Metadata

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResult.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResultChecksum.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResultService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestResultQueryController.java`
- Modify: `backend/src/test/java/com/helix/quant/backtest/BacktestResultServiceTest.java`
- Modify: `backend/src/test/java/com/helix/quant/backtest/BacktestResultQueryControllerTest.java`

**Interfaces:**
- `BacktestResult` gains `Map<String, Map<String, Object>> artifacts` and keeps an old-argument convenience constructor for existing test fixtures.
- `BacktestArtifactValidator.toArtifact(String runId, String ownerId, String name, Map<String,Object> raw, OffsetDateTime now): BacktestArtifact` rejects invalid metadata with `BacktestValidationException`.
- `BacktestResultService.accept` validates and idempotently stores artifact metadata before returning the existing acceptance response.
- `BacktestResultQueryController` returns artifact metadata with `downloadUrl` equal to `/api/v1/backtests/{runId}/artifacts/{name}` only for `available` entries; `objectKey` is never serialized.

- [ ] **Step 1: Add failing service tests** proving valid artifact metadata is persisted, invalid metadata rejects the entire callback, and duplicate result callbacks do not duplicate artifacts.
- [ ] **Step 2: Run the focused result tests and confirm the new assertions fail before production changes.**
- [ ] **Step 3: Add the artifact field, include it in canonical checksum calculation, validate/store artifacts during result acceptance, and merge sanitized metadata into owner result responses.**
- [ ] **Step 4: Run `../scripts/helix-java21.sh mvn -q -Dtest=BacktestResultServiceTest,BacktestResultQueryControllerTest test` and confirm green.**

### Task 3: Add Ownership-Checked Fail-Closed Download Boundary

**Files:**
- Create: `backend/src/main/java/com/helix/quant/backtest/ArtifactStoragePort.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/UnavailableArtifactStorage.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/BacktestArtifactController.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/SecurityConfiguration.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestExceptionHandler.java`
- Create: `backend/src/test/java/com/helix/quant/backtest/BacktestArtifactControllerTest.java`

**Interfaces:**
- `ArtifactStoragePort.read(BacktestArtifact artifact): Optional<ArtifactContent>` returns bytes, content type, and length only when the provider has the object.
- `UnavailableArtifactStorage.read(...)` always returns `Optional.empty()` and is the production default.
- `GET /api/v1/backtests/{runId}/artifacts/{name}` resolves the authenticated owner, verifies the Run and artifact, returns bytes only for `available` plus a provider hit, returns 410 for expired/revoked, 404 for unknown/unavailable artifacts, and never leaks object keys.

- [ ] **Step 1: Write failing controller tests** for owner success with a fixture storage, foreign owner denial, expired/revoked 410, missing object fail-closed, and path traversal rejection.
- [ ] **Step 2: Run `../scripts/helix-java21.sh mvn -q -Dtest=BacktestArtifactControllerTest test` and confirm the endpoint/port is absent or fails the assertions.**
- [ ] **Step 3: Implement the storage port, unavailable adapter, controller, and error mapping using the existing Bearer/dev-user ownership pattern.**
- [ ] **Step 4: Run focused controller/security tests and verify all paths pass.**

### Task 4: Add Typed Client and Result-Page Download State

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/pages/BacktestResultSummary.tsx`
- Modify: `frontend/src/pages/BacktestResultSummary.test.js`
- Modify: `frontend/src/generated/helix-api.d.ts` via `npm --prefix frontend run generate:api`

**Interfaces:**
- `typedBacktestClient.downloadArtifact(runId, name, devUserId?)` uses the generated artifact path and preserves 403/404/410 errors.
- Result artifact rows show a download button only when `status === 'available'` and `downloadUrl` is present; expired/revoked/unknown states remain visibly non-downloadable.

- [ ] **Step 1: Add failing Jest tests** for available download rendering, 410 expired rendering, and no button for unavailable metadata.
- [ ] **Step 2: Run the focused page/client tests and confirm the new assertions fail.**
- [ ] **Step 3: Update OpenAPI response headers/schema, regenerate types, add the typed client method, and implement the page action with an explicit error alert.**
- [ ] **Step 4: Run focused Jest and TypeScript checks.**

### Task 5: Run Full Gates, Restart Services, and Update Evidence

**Files:**
- Modify: `docs/current/Helix-R3-05验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Test: `frontend/e2e/*.spec.js`, `tests/runner/run-release-gate.mjs`

- [x] **Step 1: Run API generation, TypeScript, full Jest, Vite build, Java full tests, OpenAPI/contract tests, and `git diff --check`.**
- [x] **Step 2: Stop only the confirmed Helix listeners and restart Java 21 on 8082 and Vite on 3002 using persistent sessions.**
- [x] **Step 3: Verify live/ready/frontend root and unauthenticated artifact access.**
- [x] **Step 4: Run `HELIX_E2E_CHECK_BACKEND=true HELIX_E2E_BACKEND_URL=http://127.0.0.1:8082 npm --prefix frontend run test:e2e` and record the real Chromium count and click paths.**
- [x] **Step 5: Run the full release gate, update acceptance/handoff documents with schema version, PIDs, report path, and the explicit real-storage limitation.**
