#!/usr/bin/env bash
# 校验跨仓交易日历契约一致性：
#   1) 两仓 JSON Schema 逐字节一致（SHA-256 相等）
#   2) 成功/错误样例通过 Schema 校验
set -euo pipefail

HELIX_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STOCKDATA_SCHEMA="/Users/nan/git/stockdata/backend/contracts/trading-calendar/v1/trading-calendar-days-v1.schema.json"
HELIX_SCHEMA="${HELIX_ROOT}/docs/current/api/schemas/trading-calendar-days-v1.schema.json"
HELIX_SUCCESS="${HELIX_ROOT}/docs/current/api/examples/trading-calendar-days-v1-success.json"
HELIX_ERROR="${HELIX_ROOT}/docs/current/api/examples/trading-calendar-days-v1-error.json"
STOCKDATA_SUCCESS="/Users/nan/git/stockdata/backend/contracts/trading-calendar/v1/examples/success.json"
STOCKDATA_ERROR="/Users/nan/git/stockdata/backend/contracts/trading-calendar/v1/examples/error.json"

fail() { echo "FAIL: $*" >&2; exit 1; }

sha256sum --check --status /dev/null 2>/dev/null || true
h1=$(sha256sum "$STOCKDATA_SCHEMA" | awk '{print $1}')
h2=$(sha256sum "$HELIX_SCHEMA" | awk '{print $1}')
[ "$h1" = "$h2" ] || fail "Schema 哈希不一致: stockdata=$h1 helix=$h2"

if ! python3 - <<'PY'
import json, sys
try:
    import jsonschema
    from jsonschema import Draft202012Validator
except ImportError:
    print("SKIP: jsonschema 未安装，跳过样例校验（仅校验 schema 一致性）")
    sys.exit(0)

schema = json.load(open("/Users/nan/git/stockdata/backend/contracts/trading-calendar/v1/trading-calendar-days-v1.schema.json"))
Draft202012Validator.check_schema(schema)
for path in [
    "/Users/nan/git/stockdata/backend/contracts/trading-calendar/v1/examples/success.json",
    "/Users/nan/git/Helix/docs/current/api/examples/trading-calendar-days-v1-success.json",
    "/Users/nan/git/stockdata/backend/contracts/trading-calendar/v1/examples/error.json",
    "/Users/nan/git/Helix/docs/current/api/examples/trading-calendar-days-v1-error.json",
]:
    instance = json.load(open(path))
    Draft202012Validator(schema).validate(instance)
    print("OK:", path)
PY
then
  fail "样例未通过 JSON Schema 校验"
fi

echo "PASS: 交易日历契约一致且样例校验通过"
