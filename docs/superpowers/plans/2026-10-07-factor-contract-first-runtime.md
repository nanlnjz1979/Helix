# 因子契约优先运行链路实施计划

> **For agentic workers:** Execute inline, one task at a time, with test-first checkpoints. Keep a completed/remaining implementation report after each task.

**Goal:** Establish one versioned contract boundary from immutable factor definitions through QWeSDK evaluation, portfolio simulation, generated factor strategy programs, and Helix result persistence.

**Architecture:** QWeSDK owns the canonical, language-neutral JSON Schema bundle under `contracts/factor-research/v1`; Python validation, Gateway submission, worker execution, evaluation, portfolio backtest, and factor-strategy declarations validate against that bundle. Helix remains the product/API and persistence owner, consumes the same versioned wire shapes, and keeps its public API schema synchronized with generated contract projections and cross-contract fixtures. New behavior must first extend the contract and capabilities, then add the required QWeSDK provider/operator implementation without changing stable caller interfaces.

**Tech Stack:** JSON Schema Draft 2020-12, Python 3.10+, pytest, Java 21/Spring Boot, PostgreSQL/Flyway, OpenAPI 3.0, React/TypeScript.

## Global Constraints

- Preserve all pre-existing uncommitted changes in Helix and QWeSDK.
- Factor expressions remain data-only allow-listed ASTs; no user SQL or arbitrary Python execution is introduced.
- QWeSDK remains the only owner of market-data reads and factor/backtest calculation semantics.
- Wire contracts use explicit semantic versions; unknown major versions fail closed, optional additions remain backward-compatible, and breaking changes require a new major version.
- Current index membership and current industry mapping must remain explicitly labeled as current snapshots when used for historical periods.
- Missing trading constraints (fees, slippage, suspension, ST, limit prices) must remain explicit unsupported capabilities and warnings.

## File Structure

- `QWeSDK/contracts/factor-research/v1/`: canonical schemas and golden request/result/strategy fixtures.
- `QWeSDK/m/contract/`: schema loading, version negotiation, request/result validation, and public contract types.
- `QWeSDK/m/worker/protocol.py`, `gateway/gateway_service.py`, `m/factor_research/`: adapt existing entry points and engines to the canonical validated contract.
- `QWeSDK/m/factor_strategy/`, `m/worker/stock_pool.py`, `m/worker/backtest.py`: validate generated factor strategy configuration and carry contract provenance into ordinary backtest execution.
- `Helix/docs/current/api/openapi.yaml`, `backend/src/main/java/com/helix/quant/factor/`: align definition/run/result DTOs and gateway/callback payloads with the wire contract.
- `Helix/frontend/src/pages/factorStrategyCode.js`, factor research tests and API types: keep generated strategy code and factor categories sourced from the contract metadata.
- `QWeSDK/tests/contract/` and `Helix/backend/src/test/java/com/helix/quant/factor/`: cross-language golden fixtures and compatibility checks.

## Tasks

### Task 1: Canonical v1 Factor Contract

- Define strict schemas for factor definition/version, expression AST, capability declaration, research request, evaluation result, portfolio request/result, generated factor-strategy configuration, and structured errors/warnings.
- Make shared fields explicit: `contractVersion`, `runId`, `requestId`, factor ID/version/hash, dataset/manifest hash, universe semantics, date range, adjustment, parameters, provenance, and result engine version.
- Add golden valid and invalid JSON fixtures covering evaluation, portfolio backtest, generated factor strategy, unsupported category/operator, and current-snapshot warnings.
- Document compatibility policy and distinguish product-facing Helix API DTOs from the internal QWeSDK execution contract.
- Test schema validity and fixture acceptance before any runtime behavior changes.

### Task 2: QWeSDK Contract Runtime and Entrypoints

- Add a small runtime schema registry that loads the bundled v1 schemas, rejects unknown major versions, returns normalized payloads, and emits stable error codes/paths.
- Replace duplicated top-level structural checks in `validate_factor_research_spec` with contract validation, retaining semantic checks for manifest authorization, expression dependencies, limits, and capabilities.
- Validate evaluation and portfolio result envelopes before Gateway persistence/callback; include contract version, factor definition hash/version, dataset provenance, and engine version.
- Validate factor strategy literals against the strategy schema before symbol resolution or worker execution; preserve existing script sandbox restrictions.
- Add tests proving Gateway and Worker reject malformed or unsupported versions before enqueue/compute and accept existing v1-compatible payloads.
- Compute the server-owned factor research timeout from the frozen universe size, trading-date span, factor count, lookback window, and analysis type; carry it as `timeoutPolicy` plus `limits.wallSeconds`, bounded to 300-3600 seconds. Gateway deadline expiry must revoke the Celery task and return `FACTOR_RESEARCH_TIMEOUT` through the v1 result error envelope.

### Task 3: Helix Contract Adapter

- Align factor definition, evaluation, and portfolio request snapshots with the canonical v1 field names and semantics.
- Validate outbound Gateway payloads and inbound callbacks/results at the adapter boundary; map contract error codes to stable Helix errors without exposing QWeSDK internals.
- Update OpenAPI, generated frontend types, and golden fixtures from the same contract release; add drift checks so generated copies cannot silently diverge.
- Keep PostgreSQL persistence and authorization internal to Helix; never place ClickHouse rows or database schema objects in wire payloads.

### Task 4: Contract-Mediated Factor Strategy Generation

- Make the factor-strategy configuration a typed contract object with universe, formula, direction, selection, rebalance, execution timing, sizing, and supported constraints.
- Generate the existing QWeSDK script wrapper from that validated configuration; include contract version and configuration hash in generated source metadata.
- Verify compile, protocol validation, symbol resolution, and normal `RunSpec` execution use the same configuration semantics and reject mismatches.
- Keep one source of selection/rebalance semantics in QWeSDK; frontend code generation only serializes contract data and wrapper template metadata.

### Task 5: Capability-Based Factor Growth and Categories

- Add a contract capability registry for fields, operators, frequencies, windows, data sources, categories, and supported evaluation/backtest modes.
- Preserve existing categories and expose category IDs/labels/counts from backend metadata rather than independent Java/Python/frontend enums.
- Add `industry`, `valuation`, and `market_regime` as declared but unavailable capabilities until their providers and point-in-time rules are implemented; UI must not imply they can run yet.
- Add tests that an unsupported capability is rejected with a machine-readable error and an implemented capability can run without changing the core request envelope.

### Task 6: Real Data Runs and End-to-End Verification

- Run representative price/volume factors through QWeSDK evaluation and portfolio backtest with deterministic fixtures, then against the configured ClickHouse dataset when available.
- Verify reproducibility metadata, no-lookahead timing, data coverage, warnings, persisted result recovery, and generated strategy program compilation/execution.
- Run focused QWeSDK and Helix tests, contract drift checks, frontend type/build checks, and report any ClickHouse/Gateway/runtime dependency that prevents a live run.
