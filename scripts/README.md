# Helix Scripts

Keep the existing script paths stable: they are referenced by `AGENTS.md`, tests,
the design document, and local operations. This directory contains manual tools
and verification helpers, not only CI scripts.

## Development and Runtime

| File | Purpose | Notes |
|---|---|---|
| `helix-java21.sh` | Run Java/Maven commands with the Helix Java 21 installation. | Local machine path is currently fixed in the script. |
| `helix-dev.sh` | Load local development secrets from `.helix-dev.env`, creating them on first use. | Local development only; generated secrets must not be shared or committed. |
| `qwesdk-bump-update-restart.sh` | Bump the QWeSDK patch version, build/deploy it, and restart the worker, Helix API, and frontend. | High-impact manual operation: review the script and environment before running; it stops listeners on the configured API/frontend ports. |

## Database Helpers

| File | Purpose | Notes |
|---|---|---|
| `pg-via-docker.py` | Run PostgreSQL client commands inside Docker. | `pg/pg_dump`, `pg/pg_restore`, and `pg/psql` are symlinks to this helper and are used by backup configuration. |

## Contract Verification

| File | Purpose | Notes |
|---|---|---|
| `verify-simulator-day-contract.sh` | Compare the Helix and QWeSDK `simulator-day/v2` contract files and validate examples. | Requires the adjacent QWeSDK checkout unless `QWESDK_ROOT` is set. |
| `verify-trading-calendar-contract.sh` | Compare the Helix and stockdata trading-calendar schemas and validate examples. | Currently uses a fixed `/Users/nan/git/stockdata` checkout path. |

## Research Data Collection

| File | Purpose | Notes |
|---|---|---|
| `ashare_fear_greed.py` | Collect, display, and backfill the A-share fear/greed index. | Requires Python packages `akshare` and `pandas`; `data/fear_greed/history.csv` is its local history store. |

The history CSV is local research data, not disposable test output. Preserve it
when cleaning generated caches or logs.
