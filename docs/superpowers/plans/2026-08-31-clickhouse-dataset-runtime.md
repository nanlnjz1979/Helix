# ClickHouse Dataset Runtime Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upgrade the existing Helix dataset catalog and QWeSDK worker so a ready dataset version can describe immutable ClickHouse-backed components, validate its Manifest, and execute a compatible daily backtest.

**Architecture:** Helix stores and freezes the logical dataset ID, release version, Manifest hash, component metadata, coverage and quality flags. QWeSDK validates the complete inline Manifest from the RunSpec and reads approved ClickHouse objects through a small DataLoader; the formal execution path has no local CSV/Parquet loader or dataset directory. The first execution slice supports daily OHLCV and explicit adjustment modes, while current-state cross-section views are marked as not point-in-time reliable until dated snapshots exist.

**Tech Stack:** Java 21/Spring Boot/JDBC/Flyway, React/Ant Design/OpenAPI client, Python 3.11/pandas/ClickHouse HTTP, pytest and JUnit.

## Global Constraints

- Existing dataset catalog APIs and seven-field dataset summaries remain backward compatible.
- New migrations are append-only; do not edit or delete already-applied migrations.
- A published dataset release is immutable; corrections use a new release version.
- Worker queries only Manifest-approved ClickHouse database/table identifiers and never accepts user SQL, credentials, host or arbitrary paths.
- `coverageEnd` means the latest available complete date, not the end of a permanent one-year dataset.
- The RunSpec freezes the concrete dataset release, Manifest hash, adjustment mode, date range and warmup range.
- ClickHouse fixtures may mock HTTP responses, but no CSV/Parquet fixture may enter the formal Worker execution path.
- Do not expose credentials, internal ClickHouse addresses or raw SQL in API responses, logs, tests or documentation.

---

### Task 1: Extend the Helix dataset release contract

**Files:**
- Create: `backend/src/main/resources/db/migration/V046__dataset_manifest_components.sql`
- Modify: `backend/src/main/java/com/helix/quant/backtest/DatasetVersionRecord.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/DatasetVersionSummary.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/DatasetAdminRequest.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/AdminDatasetSummary.java`
- Modify: `backend/src/main/java/com/helix/quant/admin/JdbcAdminDatasetRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcDatasetCatalogService.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/DatasetCatalogMigrationTest.java`
- Test: `backend/src/test/java/com/helix/quant/admin/AdminDatasetServiceTest.java`

**Interfaces:**
- Add nullable JSONB metadata for `manifest_json`, `component_coverage_json`, `latest_complete_trading_date`, `common_backtest_end`, `point_in_time_json`, and `schema_version`.
- Keep the existing `id`, `version`, `manifestHash`, `adjustmentMode`, coverage and quality fields available to current callers.
- Registration validates canonical dataset/release identifiers and rejects a manifest whose declared hash does not match the supplied canonical JSON.

- [ ] Add migration assertions for the new columns and indexes without changing existing columns.
- [ ] Add failing service tests for valid manifest registration, hash mismatch, component coverage and release immutability.
- [ ] Implement JSON parsing/canonicalization with the existing Jackson `ObjectMapper`; store the original validated JSONB and only expose safe metadata.
- [ ] Map component-level coverage and point-in-time support into admin/public summaries.
- [ ] Run targeted Java tests and `git diff --check`.

### Task 2: Update dataset APIs and pages

**Files:**
- Modify: `docs/current/api/openapi.yaml`
- Modify: `frontend/src/generated/helix-api.d.ts`
- Modify: `frontend/src/services/typedHelixApi.ts`
- Modify: `frontend/src/pages/AdminDatasets.js`
- Modify: `frontend/src/pages/DataCenter.js`
- Test: `frontend/src/services/typedHelixApi.test.js`
- Test: `frontend/src/pages/AdminDatasets.test.js`
- Test: `frontend/src/pages/DataCenter.test.js`

**Interfaces:**
- Admin registration accepts `manifestJson`, `schemaVersion`, component coverage and point-in-time metadata; it never accepts raw data files.
- User and admin pages show release version, latest complete trading date, common backtest end, adjustment modes, component coverage and point-in-time status.
- Physical ClickHouse table names are not shown to ordinary users; admin responses use logical component names and controlled technical references.

- [ ] Add OpenAPI schemas and request/response examples for Manifest metadata.
- [ ] Update generated client types and typed methods without scattering URLs in React pages.
- [ ] Add form validation for canonical release naming and JSON/hash mismatch errors.
- [ ] Add page states for component coverage, unavailable point-in-time data and quality warnings.
- [ ] Run focused frontend tests, typecheck and production build.

### Task 3: Implement the QWeSDK ClickHouse dataset loader

**Files:**
- Create: `docker/app/clickhouse_dataset_loader.py`
- Modify: `docker/app/data_catalog.py`
- Modify: `docker/app/backtest_runner.py`
- Modify: `docker/app/worker_protocol.py`
- Modify: `docker/app/Dockerfile`
- Modify: `docker/docker-compose.runtime.yml`
- Create: `docker/app/test_clickhouse_dataset_loader.py`
- Modify: `docker/app/test_backtest_runner.py`

**Interfaces:**
- `load_dataset(dataset_spec, *, start_date, end_date, symbols)` resolves only the validated inline ClickHouse Manifest.
- `ClickHouseDatasetLoader.load_daily(symbols, start_date, end_date, fields, adjustment_mode)` returns the same per-symbol pandas frames consumed by the existing indicator preparation.
- A local `manifest.json` or dataset directory is not a supported Worker data source.

- [ ] Write failing tests for identifier validation, Manifest hash mismatch, adjustment-mode mapping, date coverage rejection and parameterized symbol/date queries.
- [ ] Add the ClickHouse HTTP client dependency/configuration using environment variables supplied only to the Worker.
- [ ] Implement allowlisted component/table resolution from Manifest; reject views or tables not declared by the Manifest.
- [ ] Normalize ClickHouse `DateTime` to timezone-aware/consistent trading dates and validate required OHLCV columns.
- [ ] Add `QWESDK_CLICKHOUSE_URL`, `QWESDK_CLICKHOUSE_USER`, `QWESDK_CLICKHOUSE_PASSWORD` runtime configuration without printing values.
- [x] Run QWeSDK loader and runner tests against mocked HTTP responses.

### Task 4: Add the complete `main(runtime)` execution entry point

**Files:**
- Modify: `docker/app/worker_protocol.py`
- Modify: `docker/app/backtest_runner.py`
- Modify: `docker/app/tasks.py`
- Modify: `example_usage_v2.py`
- Create: `docker/app/test_script_runtime.py`
- Modify: `docker/app/test_backtest_runner.py`

**Interfaces:**
- New entry point: `strategyEntryPoint=qwesdk_script_v1` and user code must define `main(runtime)`.
- Runtime exposes frozen `dataset`, `data_loader`, `start_date`, `end_date`, `warmup_start_date`, `before_start_days`, `adjustment_mode` and the approved QWeSDK module facade.
- `main(runtime)` returns a `TraderV2`; the Worker owns `engine.run()` and result normalization.
- Existing `qwesdk_callback_v1` remains supported for current templates and fixtures.

- [ ] Add failing tests for entry-point validation, runtime fields, returned engine validation and rejection of direct unsafe connection settings.
- [ ] Implement the runtime facade and script module loader in the sandbox process boundary.
- [ ] Use the runtime date range for extraction warmup and the frozen RunSpec date range for actual trading.
- [ ] Update `example_usage_v2.py` to accept runtime-provided dates/dataset while preserving its strategy behavior.
- [ ] Preserve standard summary/series/trades/runtime result output and include dataset release metadata.
- [ ] Run the complete QWeSDK unit suite and compile the example.

### Task 5: Align Helix RunSpec validation and documentation

**Files:**
- Modify: `backend/src/main/java/com/helix/quant/backtest/JdbcBacktestCatalogRepository.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java`
- Modify: `backend/src/main/java/com/helix/quant/backtest/CreateBacktestRequest.java`
- Modify: `Helix/docs/current/stockdata数据契约.md`
- Modify: `Helix/docs/current/QWe执行协议.md`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestCatalogValidationTest.java`
- Test: `backend/src/test/java/com/helix/quant/backtest/BacktestRunServiceTest.java`

**Interfaces:**
- Backtest creation accepts an existing dataset ID/version and validates `ready`, Manifest hash, adjustment mode, component coverage and date range.
- `ROLLING_1Y` is resolved to concrete dates before persistence; the resolved dates and warmup start are stored in the RunSpec.
- Documentation replaces the production CSV-only statement with the ClickHouse release/DataLoader contract while retaining CSV as a test fixture.

- [ ] Add failing tests for unsupported release, hash mismatch, date beyond the actual component/common coverage, and invalid adjustment mode.
- [ ] Implement server-side validation and snapshot fields without changing historical RunSpec records.
- [ ] Ensure current-state `stock_data_vv` and membership views are marked `pointInTime=false` and cannot silently pass as strict historical data.
- [ ] Update protocol examples for `qwesdk_script_v1`, ClickHouse source reference and result runtime metadata.
- [ ] Run backend focused tests and OpenAPI validation.

### Task 6: End-to-end verification

**Files:**
- Create: `QWeSDK/docker/test_clickhouse_runtime_contract.py`
- Create: `Helix/frontend/e2e/dataset-clickhouse-backtest.spec.js`
- Modify: `Helix/docs/current/Helix-当前状态交接.md`

- [ ] Register a sanitized local ClickHouse release Manifest referencing the actual daily table and factor-based adjustment source.
- [ ] Verify the dataset page shows component coverage and the latest complete trading date.
- [ ] Create a near-one-year RunSpec and verify the worker rejects an end date after `2026-08-06` for the current daily source.
- [ ] Run a small symbol-pool backtest through Gateway and verify the result page receives the frozen dataset release and Manifest hash.
- [ ] Stop ClickHouse and verify the task fails with a controlled data-service error rather than succeeding with empty data.
- [ ] Run Java tests, frontend tests/build, QWeSDK pytest, `git diff --check`, and record environment-dependent blockers honestly.
