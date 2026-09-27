# R3-06 S3-Compatible Artifact Storage Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an optional AWS S3/MinIO artifact read provider with bounded, checksum-verified bytes while preserving the R3-05 fail-closed default.

**Architecture:** Keep authorization in `BacktestArtifactController` and object access behind `ArtifactStoragePort`. A Spring configuration creates `S3ArtifactStorage` only for complete enabled configuration and otherwise supplies `UnavailableArtifactStorage`; the provider validates size and SHA-256 before returning `ArtifactContent`.

**Tech Stack:** Java 21, Spring Boot 3, AWS SDK v2 S3, Java HttpServer fixture, JUnit 5, Maven, PostgreSQL, React/Vite, Playwright Chromium.

## Global Constraints

- Helix Java commands use `/Users/nan/git/Helix/scripts/helix-java21.sh`.
- `helix.artifact-storage.enabled` defaults to `false`.
- Java never accesses Celery, Redis, Worker, or upload APIs directly.
- Missing objects, size/checksum mismatch, SDK errors, and oversized objects fail closed as unavailable.
- Manual edits use `apply_patch`; do not revert unrelated worktree changes.

### Task 1: Add Provider Contract Tests

**Files:**
- Create: `backend/src/test/java/com/helix/quant/backtest/S3ArtifactStorageTest.java`
- Create: `backend/src/test/java/com/helix/quant/backtest/ArtifactStorageConfigurationTest.java`

- [x] **Step 1: Write failing tests** for valid local S3-compatible bytes, missing object, size mismatch, checksum mismatch, max-size rejection, default unavailable behavior, and complete configuration creation.
- [x] **Step 2: Run the focused tests** with `../scripts/helix-java21.sh mvn -q -Dtest=S3ArtifactStorageTest,ArtifactStorageConfigurationTest test`; confirmed the expected missing-provider/compiler failure before implementation.

### Task 2: Implement S3-Compatible Read Boundary

**Files:**
- Modify: `backend/pom.xml`
- Create: `backend/src/main/java/com/helix/quant/backtest/ArtifactStorageProperties.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/S3ArtifactStorage.java`
- Create: `backend/src/main/java/com/helix/quant/backtest/ArtifactStorageConfiguration.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/UnavailableArtifactStorage.java`
- Modify: `backend/src/main/resources/application.yml`

- [x] **Step 1: Add AWS SDK v2 S3 dependency** and bind the exact `helix.artifact-storage` properties from the design.
- [x] **Step 2: Implement bounded `getObject` reading** with path-style endpoint support, content type mapping, max-byte enforcement, SHA-256 verification and `Optional.empty()` for provider/validation failures.
- [x] **Step 3: Implement conditional Spring beans** so a complete enabled configuration creates one S3 provider and the default path creates the unavailable provider.
- [x] **Step 4: Run focused provider/configuration tests** and verify all paths pass (8/8).

### Task 3: Run Full Gates and Integration Evidence

**Files:**
- Modify: `docs/current/Helix-R3-06验收记录.md`
- Modify: `docs/current/Helix-当前状态交接.md`
- Modify: `docs/current/Helix重构迭代开发计划.md`
- Modify: `docs/current/Helix文档地图与交付清单.md`

- [x] **Step 1: Run Java full tests, frontend full tests, typecheck, build, API generation, contract checks and `git diff --check`.**
- [x] **Step 2: Restart only Helix listeners with Java 21 backend on 8082 and Vite frontend on 3002.**
- [x] **Step 3: Verify live/ready/frontend root and unauthenticated artifact rejection.**
- [x] **Step 4: Run real-backend Playwright Chromium tests and the full release gate.**
- [x] **Step 5: Record schema, PIDs, gate report and the explicit limitation that no external S3/MinIO object was used.**
