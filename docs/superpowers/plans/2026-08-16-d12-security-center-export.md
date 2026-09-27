# D-12.1 Security Center and Privacy Export Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver the authenticated D-12 security center and a short-lived, one-time identity/security privacy export without exposing credential or secret material.

**Architecture:** Add owner-scoped session projection and export services beside the existing auth package. A JDBC privacy export repository stores an explicit JSON field whitelist with a one-time download lifecycle; the security controller exposes only projections. The Web page consumes the typed `/me/security`, session, device, MFA, and export contracts.

**Tech Stack:** Java 21, Spring Boot, PostgreSQL/Flyway, JDBC, Jackson, JUnit 5/Mockito/MockMvc, OpenAPI, openapi-typescript, React 18, CRA Jest, Playwright Chromium.

## Global Constraints

- Helix backend commands must use `./scripts/helix-java21.sh`.
- Backend remains on `8082`; frontend remains on `3002`.
- Do not modify global Java 11 configuration.
- Do not expose passwords, password hashes, access/refresh tokens, token hashes, MFA secrets, recovery codes, push token/hash, full IP, or strategy source code.
- All session, device, security and export reads are owner-scoped by the authenticated principal.
- Use tests before production behavior changes and preserve unrelated dirty worktree changes.

### Task 1: Session and Security Projections

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/auth/SessionRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/JdbcSessionRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/SessionService.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/SessionController.java`
- Create: `backend/src/main/java/com/helix/quant/auth/SessionSummary.java`
- Create: `backend/src/main/java/com/helix/quant/auth/SecurityOverview.java`
- Create: `backend/src/main/java/com/helix/quant/auth/SecurityController.java`
- Modify: `backend/src/main/java/com/helix/quant/auth/MfaService.java`
- Test: `backend/src/test/java/com/helix/quant/auth/SessionServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/auth/SessionControllerTest.java`
- Create: `backend/src/test/java/com/helix/quant/auth/SecurityControllerTest.java`

**Interfaces:**
- `SessionRepository.findActiveByUserId(String userId, OffsetDateTime now): List<SessionRecord>`
- `SessionService.list(String userId, String currentSessionId): List<SessionSummary>`
- `SessionService.revokeAll(String userId): void`
- `MfaService.status(String userId): MfaStatus`
- `SecurityController.get(Authentication): SecurityOverview`

- [x] Write failing service/controller tests for owner filtering, current-session marking, 204 full revoke and unauthenticated 401.
- [x] Run `./scripts/helix-java21.sh mvn -q -f backend -Dtest='SessionServiceTest,SessionControllerTest,SecurityControllerTest' test` and confirm red.
- [x] Implement active-session projection, bulk revoke endpoint, MFA status projection and aggregated security response with devices.
- [x] Run the focused tests until green.

### Task 2: One-Time Privacy Export Backend

**Files:**
- Create: `backend/src/main/resources/db/migration/V034__privacy_exports.sql`
- Create: `backend/src/main/java/com/helix/quant/auth/PrivacyExport.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PrivacyExportRepository.java`
- Create: `backend/src/main/java/com/helix/quant/auth/JdbcPrivacyExportRepository.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PrivacyExportService.java`
- Create: `backend/src/main/java/com/helix/quant/auth/PrivacyExportController.java`
- Test: `backend/src/test/java/com/helix/quant/auth/PrivacyExportServiceTest.java`
- Test: `backend/src/test/java/com/helix/quant/auth/PrivacyExportControllerTest.java`
- Test: `backend/src/test/java/com/helix/quant/auth/PrivacyExportMigrationTest.java`

**Interfaces:**
- `PrivacyExportService.request(String userId): PrivacyExportResponse`
- `PrivacyExportService.download(String userId, String exportId): PrivacyExportDownload`
- `PrivacyExportRepository.save(PrivacyExport export): PrivacyExport`
- `PrivacyExportRepository.consumeForDownload(String userId, String exportId, OffsetDateTime now): Optional<PrivacyExport>`

- [x] Write failing tests for field whitelist, owner mismatch, 15-minute expiry and one-time consume.
- [x] Run the focused export tests and verify the expected red state.
- [x] Implement V034, JDBC persistence, Jackson payload creation from safe account/session/device/MFA metadata, audit row, and JSON download response.
- [x] Run migration/service/controller tests until green.

### Task 3: OpenAPI and Typed Client

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/services/typedHelixApi.test.js`
- Regenerate: `frontend/src/generated/helix-api.d.ts`

- [x] Add security, sessions list/full revoke, MFA status and privacy export/download schemas and paths.
- [x] Add failing typed-client tests for exact paths, auth headers, 204 handling, JSON export and blob download.
- [x] Implement typed methods and regenerate OpenAPI types.
- [x] Run `CI=true npm --prefix frontend test -- --watchAll=false --runInBand src/services/typedHelixApi.test.js` and `npm --prefix frontend run typecheck`.

### Task 4: Security Center Web Page

**Files:**
- Create: `frontend/src/pages/SecurityCenter.js`
- Create: `frontend/src/pages/SecurityCenter.css`
- Create: `frontend/src/pages/SecurityCenter.test.js`
- Modify: `frontend/src/App.js`
- Modify: `frontend/src/components/layouts/HelixWorkspaceLayout.js`

- [x] Write failing page tests for security load, MFA setup/confirm, recovery-code display, session/device revoke, full logout and export download.
- [x] Implement `/security` with explicit loading, empty, error and retry states and confirmation dialogs for destructive actions.
- [x] Wire navigation and ensure no token/secret fields are rendered.
- [x] Run page tests, then the full frontend Jest suite, typecheck and Vite build.

### Task 5: Integrated Verification and Documentation

**Files:**
- Modify: `docs/current/Helix-D12-MFA验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`
- Modify: `docs/current/Helix原型实现矩阵.md`
- Create: `frontend/e2e/security-center.spec.js`

- [x] Run Java 21 full tests, frontend full tests, typecheck, OpenAPI generation, build and `git diff --check`.
- [x] Restart only `helix-backend` and `helix-frontend` on ports 8082/3002 using the Java 21 wrapper.
- [x] Run health checks and real Chromium browser clicks for security center, export download, session/device actions and unauthenticated API behavior.
- [x] Update acceptance records with exact counts, schema version, service status and explicit remaining non-goals.
- [x] Run `HELIX_E2E_EMAIL=... HELIX_E2E_PASSWORD=... npm --prefix frontend run test:e2e -- e2e/security-center-real.spec.js` with a valid temporary non-production account; the test remains skip-safe when credentials are absent.

## Completion Evidence

- Java 21 Maven full suite: 330 tests, 0 failures, 0 errors, 0 skipped.
- Frontend Jest full suite: 31 suites, 174 tests, 0 failures.
- OpenAPI generation, TypeScript typecheck, Vite build, and `git diff --check`: passed.
- Chromium real-backend flow: temporary registration/login, `/security`, security overview 200, privacy export 202 and JSON download, revoke-all 204, and login redirect; the full suite finished with 22 passed and 6 fixture-gated skips.
- Flyway migration: V034 privacy export table applied in the restarted local service.
