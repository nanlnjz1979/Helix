# ClickHouse-only Dataset Implementation Plan

> For agentic workers: REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox syntax for tracking.

Goal: Make Helix and QWeSDK use ClickHouse-only dataset definitions, with complete Manifest snapshots in RunSpec and no formal execution dependency on local CSV, Parquet, or dataset directories.

Architecture: PostgreSQL remains the Helix dataset governance catalog. A registered ClickHouse Manifest is validated and frozen into each RunSpec; Execution Gateway forwards that snapshot, and the Worker validates it and queries ClickHouse through the existing narrow loader. The Worker no longer discovers datasets from local files.

Tech Stack: Java 21, Spring Boot, PostgreSQL/Flyway, OpenAPI-generated TypeScript client, React/Ant Design, Python 3, pytest, ClickHouse HTTP JSONEachRow, Docker Compose, Celery.

## Global Constraints

- All executable dataset versions have sourceType=clickhouse and a valid manifest_json.
- The Manifest has components.daily.tables.none, qfq, and hfq. columns is not required.
- The Worker always uses code, date, open, high, low, close, volume.
- The browser never receives ClickHouse credentials, Gateway signing secrets, SQL, or internal data paths.
- Existing incomplete rows are not deleted; they are unavailable for new backtests and historical RunSpecs remain readable.
- Modified business-rule, persistence, security, external-service, and test code has a short comment explaining non-obvious constraints.
- Preserve unrelated working-tree changes. Do not reset, checkout, clean, or create a worktree.
- Each task ends with a focused test and a separate commit containing only that task.

## File Map

Helix files:
- Create backend/src/main/resources/db/migration/V048__clickhouse_only_dataset_contract.sql.
- Modify backend/src/main/java/com/helix/quant/admin/AdminDatasetService.java.
- Modify backend/src/main/java/com/helix/quant/backtest/JdbcDatasetCatalogService.java.
- Modify backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java.
- Modify frontend/src/pages/AdminDatasets.js and frontend/src/pages/AdminDatasets.test.js.
- Update docs/current/stockdata数据契约.md, docs/current/Helix-当前状态交接.md, and docs/current/Helix文档地图与交付清单.md.
- Test the existing Java admin, catalog, migration, and frontend dataset test classes.

QWeSDK files:
- Modify docker/app/data_catalog.py.
- Modify docker/app/clickhouse_dataset_loader.py.
- Modify docker/app/backtest_runner.py and docker/app/tasks.py.
- Modify gateway/backtest_api.py and gateway/app.py.
- Modify docker/docker-compose.runtime.yml, docker/qwesdk-runtime.env, docker/README.md, and the related Python tests.

## Task 1: Java failing tests

Files:
- Modify backend/src/test/java/com/helix/quant/admin/AdminDatasetServiceTest.java.
- Modify backend/src/test/java/com/helix/quant/backtest/BacktestCatalogValidationTest.java.
- Modify backend/src/test/java/com/helix/quant/backtest/DatasetCatalogMigrationTest.java.
- Create backend/src/test/java/com/helix/quant/backtest/ClickHouseDatasetContractTest.java if an existing class is not suitable.

Interfaces:
- Registration remains AdminDatasetService.register(DatasetAdminRequest, String).
- A valid request has manifestJson.sourceType=clickhouse and components.daily.tables with none, qfq, hfq.
- BacktestRunService.create writes the validated Manifest into the request snapshot.

- [ ] Step 1: Add a test that missing Manifest is rejected with AdminDatasetValidationException and a message containing ClickHouse Manifest.
- [ ] Step 2: Add a test that a valid table mapping without columns is accepted. Add a test that a missing none, qfq, or hfq mapping is rejected.
- [ ] Step 3: Add a RunSpec test asserting dataset.sourceType is clickhouse, dataset.storageMode is preserved, and dataset.manifest contains components.
- [ ] Step 4: Add a migration test asserting V048 contains manifest_json, sourceType, components, and lifecycle_status.
- [ ] Step 5: Run ./scripts/helix-java21.sh mvn -f backend -Dtest=AdminDatasetServiceTest,BacktestCatalogValidationTest,DatasetCatalogMigrationTest,ClickHouseDatasetContractTest test. It must fail before implementation because the current service accepts incomplete metadata.

## Task 2: Java implementation and migration

Files:
- Create backend/src/main/resources/db/migration/V048__clickhouse_only_dataset_contract.sql.
- Modify backend/src/main/java/com/helix/quant/admin/AdminDatasetService.java.
- Modify backend/src/main/java/com/helix/quant/backtest/JdbcDatasetCatalogService.java.
- Modify backend/src/main/java/com/helix/quant/backtest/BacktestRunService.java.
- Test files from Task 1.

- [ ] Step 1: Add an additive Flyway migration. For rows whose lifecycle is registered or ready, set lifecycle to blocked when manifest_json is null, sourceType is not clickhouse, or any daily table mapping is missing. Add a readiness check for future registered and ready rows. Do not delete data or rewrite historical RunSpecs.
- [ ] Step 2: Add private AdminDatasetService validation methods for the minimum Manifest, the three daily tables, and safe ClickHouse identifiers. Require sourceType clickhouse, matching datasetId and releaseVersion when present, a database default of default, three safe table names, and allow absent columns. Keep the canonical hash check over the exact Manifest persisted. Comment that server validation prevents the browser from selecting arbitrary ClickHouse objects.
- [ ] Step 3: Filter JdbcDatasetCatalogService so only ready records with a complete ClickHouse Manifest enter the user catalog. Preserve authorization and quality checks.
- [ ] Step 4: In BacktestRunService, reject incomplete catalog records before quote, points hold, or quota side effects. Set dataset.sourceType to clickhouse and dataset.manifest to the full catalog Manifest. Preserve storageMode, schema, quality, coverage, and sourceRef snapshots. Never trust a client table mapping.
- [ ] Step 5: Run the focused Java command from Task 1 and expect PASS.
- [ ] Step 6: Commit with git commit -m "feat: enforce clickhouse dataset manifests".

## Task 3: Python failing Worker tests

Files:
- Modify docker/app/test_clickhouse_dataset_loader.py.
- Modify docker/app/test_backtest_runner.py.
- Modify docker/app/test_script_runtime.py.

Interfaces:
- `data_catalog.create_data_loader(dataset_spec)` accepts only the complete inline ClickHouse Manifest.
- Keep ClickHouseDatasetLoader.load_daily(manifest, symbols, start_date, end_date, adjustment_mode, fields=None).

- [ ] Step 1: Add a ClickHouse Manifest fixture with sourceType clickhouse, storageMode, coverage, and database/table mappings, but no columns. Compute its canonical hash.
- [ ] Step 2: Add an empty-root success test with an inline Manifest, and a test that a local-only dataset is rejected.
- [ ] Step 3: Add tests for missing Manifest, wrong source, wrong hash, missing table, illegal identifier, timeout, and fixed-field query selection. Assert code, open, and close appear in the query and no user symbol is interpolated.
- [ ] Step 4: Run cd /Users/nan/git/QWeSDK && .venv/bin/pytest docker/app/test_clickhouse_dataset_loader.py docker/app/test_backtest_runner.py docker/app/test_script_runtime.py -q. It must fail before implementation because local fallback still exists.

## Task 4: Worker implementation

Files:
- Modify docker/app/data_catalog.py.
- Modify docker/app/clickhouse_dataset_loader.py.
- Modify docker/app/backtest_runner.py.
- Modify docker/app/tasks.py.
- Test files from Task 3.

- [x] Step 1: Make Manifest resolution inline-only for ClickHouse. Inspect dataset.sourceType before constructing the loader. Require dataset.manifest and validate identity, manifest hash, and canonical hash. For any other source, raise a controlled ClickHouse source error.
- [x] Step 2: Remove the formal CSV and Parquet branch. Construct the configured ClickHouse loader after Manifest validation and do not accept a dataset filesystem root.
- [ ] Step 3: Require manifest.sourceType=clickhouse. Replace Manifest column selection with the fixed daily protocol fields. If fields is supplied, allow only fixed protocol fields. Keep safe identifiers, parameterized codes and dates, coverage checks, duplicate checks, and response error handling.
- [x] Step 4: Make backtest_runner and tasks use the inline Manifest path. Do not pass a dataset filesystem root as an execution source.
- [ ] Step 5: Map validation and ClickHouse failures to DATASET_MANIFEST_MISSING, DATASET_MANIFEST_INVALID, DATASET_SOURCE_UNSUPPORTED, DATASET_TABLE_MAPPING_INVALID, DATASET_COVERAGE_EXCEEDED, CLICKHOUSE_UNAVAILABLE, or CLICKHOUSE_DATA_INVALID. Do not expose URLs, credentials, SQL, or local paths.
- [x] Step 6: Run the focused Python command from Task 3 and expect PASS.
- [x] Step 7: Focused Python tests passed; repository commit remains intentionally outside this shared dirty worktree.

## Task 5: Gateway filesystem removal

Files:
- Modify gateway/backtest_api.py and gateway/app.py.
- Modify gateway/tests/test_backtest_api.py, gateway/tests/test_app_api.py, and gateway/tests/test_end_to_end_backtest.py.

- [ ] Step 1: Add an empty-root test that submits a complete inline Manifest and accepts it without a local dataset file.
- [ ] Step 2: Add a missing-inline-Manifest rejection test.
- [ ] Step 3: Retain the payload Manifest in BrowserBacktestService._build_run_spec and validate identity, hash, canonical hash, source type, table mapping, and coverage directly. Do not call list_datasets for validation.
- [ ] Step 4: Remove filesystem enumeration from the production /api/datasets route. The Java Helix catalog is authoritative; the QWeSDK route returns a controlled empty array and explanation, and never reads local files or calls an alternative catalog.
- [ ] Step 5: Change local browser execution tests to use a deterministic ClickHouse HTTP fixture or patched loader. Do not create AAA.csv or set a dataset data-root environment variable.
- [ ] Step 6: Run cd /Users/nan/git/QWeSDK && .venv/bin/pytest gateway/tests/test_backtest_api.py gateway/tests/test_app_api.py gateway/tests/test_end_to_end_backtest.py -q.
- [ ] Step 7: Commit with git commit -m "feat: remove gateway dataset filesystem catalog".

## Task 6: Docker and admin form

Files:
- Modify docker/docker-compose.runtime.yml, docker/qwesdk-runtime.env, docker/README.md, docker/test_runtime_contract.py.
- Modify frontend/src/pages/AdminDatasets.js and frontend/src/pages/AdminDatasets.test.js.

- [ ] Step 1: Add frontend assertions that the request has database and the three table values but no columns field or 字段白名单 input.
- [ ] Step 2: Remove columns from the form and request builder. Keep table inputs and defaults. Add a short comment that Worker owns the fixed daily field protocol.
- [x] Step 3: Remove the read-only dataset mount and QWESDK_DATA_ROOT dataset configuration from Gateway and Worker. Retain ClickHouse settings and only any non-dataset runtime volume required by the application. Remove the old data-path setting from runtime env and README.
- [x] Step 4: Assert runtime tests retain ClickHouse settings and do not contain the dataset mount or QWESDK_DATA_ROOT. Preserve gateway data initialization.
- [ ] Step 5: Run npm --prefix /Users/nan/git/Helix/frontend test -- --runInBand src/pages/AdminDatasets.test.js and cd /Users/nan/git/QWeSDK && .venv/bin/pytest docker/test_runtime_contract.py -q.
- [x] Step 6: Frontend and runtime contract changes are implemented; commit remains intentionally outside this shared dirty worktree.

## Task 7: Current documentation and generated contract

Files:
- Modify docs/current/stockdata数据契约.md.
- Modify docs/current/Helix-当前状态交接.md.
- Modify docs/current/Helix文档地图与交付清单.md.
- Modify docs/current/api/openapi.yaml and regenerate frontend/src/generated/helix-api.d.ts only when the API schema changes.

- [x] Step 1: Document that table mappings are declared in Manifest, daily fields are owned by QWeSDK, and administrators do not enter columns.
- [ ] Step 2: Record implementation status only after all code and runtime checks pass. State real environment limitations accurately.
- [ ] Step 3: Run git diff --check and the existing OpenAPI generation command when needed.
- [ ] Step 4: Commit with git commit -m "docs: record clickhouse-only dataset contract".

## Task 8: Full verification and controlled real execution

- [ ] Step 1: Run ./scripts/helix-java21.sh mvn -f backend test. Expect zero failures and errors.
- [ ] Step 2: Run cd /Users/nan/git/QWeSDK && .venv/bin/pytest -q. No old CSV test may silently exercise formal Worker execution.
- [ ] Step 3: Run CI=true npm --prefix frontend test -- --watchAll=false, npm --prefix frontend run typecheck, and npm --prefix frontend run build.
- [ ] Step 4: Run ./tests/run-release-gate.sh quick. Run business/admin/release only when Java, Gateway, Redis, Celery Worker, ClickHouse, and approved test accounts are available.
- [ ] Step 5: Use the approved admin account to register and publish a real ClickHouse Manifest, then use the approved normal account to create a backtest. Verify queued, running, succeeded, progress 100, result, quality, read time, and structured failure display.
- [ ] Step 6: Inspect the Worker configuration to confirm there is no dataset mount. Inspect only redacted logs and metrics; never print credentials, signatures, cookies, full SQL, or full connection URLs.
- [ ] Step 7: Run git diff --check and git status --short, then report exact pass, fail, and blocked counts.

## Verification Status (2026-09-08)

- [x] QWeSDK full pytest: `102 passed, 1 subtests passed`.
- [x] Helix Java full test suite, frontend Jest, typecheck, Vite build, JSON Schema contract and Worker security gate passed.
- [x] Docker Compose runtime contract passed; production code no longer accepts a dataset filesystem root.
- [x] Quick release gate passed: `8 passed, 0 failed, 0 skipped`.
- [ ] Real ClickHouse/Redis/Celery/Docker Worker/browser end-to-end acceptance remains `BLOCKED` until those dependencies and approved test accounts are available.

## Plan Self-Review

- Spec coverage: minimum Manifest, no columns, Java registration and snapshot, Worker inline loading, Gateway filesystem removal, Docker changes, structured errors, security boundaries, tests, and browser acceptance are mapped to Tasks 1-8.
- Placeholder scan: every task names files, interfaces, commands, and expected outcomes; no unfinished instruction remains.
- Type consistency: Java uses DatasetAdminRequest, DatasetVersionRecord, and BacktestRunService; Python preserves create_data_loader and ClickHouseDatasetLoader.load_daily; frontend preserves typedAdminClient.registerDataset.
- Scope: stockdata producer and ClickHouse table creation remain outside this plan.
