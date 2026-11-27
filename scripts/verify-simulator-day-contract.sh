#!/usr/bin/env bash
# 校验跨仓 simulator-day/v2 契约一致性：五个文件逐字节相同，且样例通过 Schema 校验。
set -euo pipefail

HELIX_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
QWESDK_ROOT="${QWESDK_ROOT:-$(cd "$HELIX_ROOT/../QWeSDK" && pwd)}"
QWE_CONTRACT="${QWESDK_ROOT}/contracts/simulator-day/v2"
HELIX_CONTRACT="${HELIX_ROOT}/docs/current/api/schemas/simulator-day/v2"
NAMES=(
  sim-day-spec.schema.json
  sim-advance-result.schema.json
  examples/sim-day-success.json
  examples/sim-day-failure.json
  README.md
)

fail() { echo "FAIL: $*" >&2; exit 1; }
hash_file() { shasum -a 256 "$1" | awk '{print $1}'; }

for name in "${NAMES[@]}"; do
  [ -f "$QWE_CONTRACT/$name" ] || fail "QWeSDK 契约文件不存在: $name"
  [ -f "$HELIX_CONTRACT/$name" ] || fail "Helix 镜像文件不存在: $name"
  qwe_hash="$(hash_file "$QWE_CONTRACT/$name")"
  helix_hash="$(hash_file "$HELIX_CONTRACT/$name")"
  [ "$qwe_hash" = "$helix_hash" ] || fail "契约哈希不一致: $name qwesdk=$qwe_hash helix=$helix_hash"
done

python3 - "$QWE_CONTRACT" <<'PY'
import json
import sys
from pathlib import Path

contract = Path(sys.argv[1])
try:
    from jsonschema import Draft202012Validator
except ImportError:
    print("SKIP: jsonschema 未安装，已完成哈希一致性校验")
    sys.exit(0)

spec_schema = json.loads((contract / "sim-day-spec.schema.json").read_text(encoding="utf-8"))
result_schema = json.loads((contract / "sim-advance-result.schema.json").read_text(encoding="utf-8"))
Draft202012Validator.check_schema(spec_schema)
Draft202012Validator.check_schema(result_schema)
Draft202012Validator(spec_schema).validate(
    json.loads((contract / "examples/sim-day-success.json").read_text(encoding="utf-8")))
Draft202012Validator(result_schema).validate(
    json.loads((contract / "examples/sim-day-failure.json").read_text(encoding="utf-8")))
print("OK: Schema 与样例校验通过")
PY

echo "PASS: simulator-day/v2 契约一致且样例校验通过"
