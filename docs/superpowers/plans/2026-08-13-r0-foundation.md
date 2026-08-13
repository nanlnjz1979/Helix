# R0 Foundation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Establish a runnable Java/PostgreSQL API baseline and a frontend API health client without changing the legacy Node/Mongo runtime.

**Architecture:** Spring Boot 3 modular-monolith skeleton owns health and database readiness. Flyway manages forward-only PostgreSQL migrations. The existing React app consumes a single configurable API client and renders connection state; no business rule or legacy route is removed.

**Tech Stack:** Java 21, Spring Boot 3, Maven, PostgreSQL, Flyway, React 18, CRA/Jest, Axios.

## Global Constraints

- Java API is the business entry point and must not execute Python or access Docker Socket.
- PostgreSQL is the target business database; Redis remains external and is not created by the Java service.
- API URLs come from `VITE_API_BASE_URL` or a documented development fallback; pages must not hard-code ports.
- Existing Node/Mongo files and routes remain untouched in this slice.
- Every behavior change has a failing test before implementation.

### Task 1: Java service baseline

**Files:**
- Create: `backend-java/pom.xml`
- Create: `backend-java/src/main/java/com/helix/quant/HelixApplication.java`
- Create: `backend-java/src/main/java/com/helix/quant/system/HealthController.java`
- Create: `backend-java/src/main/resources/application.yml`
- Create: `backend-java/src/main/resources/application-test.yml`
- Create: `backend-java/src/test/java/com/helix/quant/system/HealthControllerTest.java`

**Interfaces:**
- Produces `GET /health/live` with `{status:"UP",checkedAt,version}`.
- Produces `GET /health/ready` with the same payload when PostgreSQL is reachable and HTTP 503 with the common error shape when it is not.

Steps:

1. Write MockMvc tests for live, ready success, and ready dependency failure.
2. Run the focused Maven test and verify it fails because the project/classes do not exist.
3. Add the Spring Boot project and minimal controller implementation.
4. Run the focused test and then the full Maven test.
5. Commit the Java baseline.

### Task 2: Flyway and local configuration

**Files:**
- Create: `backend-java/src/main/resources/db/migration/V001__baseline.sql`
- Modify: `backend-java/src/main/resources/application.yml`
- Create: `backend-java/README.md`

**Interfaces:**
- Uses `HELIX_DB_URL`, `HELIX_DB_USERNAME`, `HELIX_DB_PASSWORD`.
- Runs `SELECT 1` readiness through the configured datasource.

Steps:

1. Add a migration validation test/command requirement to the README.
2. Run the migration validation command against an isolated PostgreSQL instance when available.
3. Add the forward-only baseline migration and documented startup order.
4. Run Maven tests and `git diff --check`.
5. Commit the database baseline.

### Task 3: Frontend API baseline

**Files:**
- Create: `frontend/src/services/helixApi.js`
- Create: `frontend/src/components/system/ApiStatus.js`
- Create: `frontend/src/components/system/ApiStatus.test.js`
- Modify: `frontend/src/App.js`

**Interfaces:**
- `helixApi.getLive()` requests `${VITE_API_BASE_URL}/health/live`.
- `ApiStatus` renders loading, connected, and unavailable states without exposing internal errors.

Steps:

1. Write React tests for loading, connected, and unavailable states using a controlled client.
2. Run the focused Jest test and verify it fails because the component/client do not exist.
3. Implement the client and mount the status component in the existing app shell without changing legacy routes.
4. Run the focused test and frontend build.
5. Commit the frontend baseline.

### Task 4: Cross-module verification

**Files:**
- Modify: `docs/current/Helix重构迭代开发计划.md` only if observed commands or paths differ.

Steps:

1. Run Java tests, frontend tests, frontend build, YAML/JSON contract parsing, and `git diff --check`.
2. Record unavailable prerequisites explicitly, especially Java 21 or PostgreSQL.
3. Review the diff for legacy route or business-model changes.
4. Commit only verified R0 changes.

