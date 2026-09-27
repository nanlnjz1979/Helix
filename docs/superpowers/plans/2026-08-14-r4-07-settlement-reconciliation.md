# R4-07 Settlement and Reconciliation Implementation Plan

## Scope

Implement terminal points settlement for result callbacks and terminal failure events, expose owner-scoped billing status, and add regression coverage. Administrator batch grants, expiry jobs, concurrency quotas, and production reconciliation dashboards remain R6 scope.

## Tasks

- [x] Add V014 settlement schema, signed balance deltas, and immutable `points_settlements` record.
- [x] Extend the points ledger port and JDBC adapter with row-locked, idempotent SETTLE/RELEASE/REFUND operations.
- [x] Invoke settlement from result acceptance and terminal failure events without trusting client billing amounts.
- [x] Add owner-scoped billing endpoint and frontend result-page billing summary.
- [x] Add unit/API/frontend regression tests and update OpenAPI/current design docs.
- [x] Run full Java/Frontend tests, build, diff check, Flyway migration, health checks, and browser click regression.
