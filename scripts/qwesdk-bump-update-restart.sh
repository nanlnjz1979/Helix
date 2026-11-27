#!/bin/sh
# Unconditionally bump QWeSDK patch version, rebuild wheel, restart worker,
# then restart Helix frontend (3002) and API (8082). Gateway is left running.
set -eu

QWESDK_ROOT=${QWESDK_ROOT:-/Users/nan/git/QWeSDK}
HELIX_ROOT=${HELIX_ROOT:-/Users/nan/git/Helix}
PYTHON_BIN=${PYTHON_BIN:-"$QWESDK_ROOT/.venv/bin/python"}
FRONTEND_PORT=${FRONTEND_PORT:-3002}
API_PORT=${API_PORT:-8082}

# Gateway 与 Java API 必须使用同一把内部签名密钥。先确保本地密钥文件存在，
# 再在当前 shell 中加载并显式导出，避免 gateway-upgrade 从别的环境继承旧密钥。
"$HELIX_ROOT/scripts/helix-dev.sh" true
if [ -f "$HELIX_ROOT/.helix-dev.env" ]; then
  set -a
  . "$HELIX_ROOT/.helix-dev.env"
  set +a
fi
INTERNAL_SIGNING_SECRET=${HELIX_INTERNAL_SIGNING_SECRET:-change-me-in-local-only-internal-secret}
GATEWAY_SIGNING_SECRET=${HELIX_EXECUTION_GATEWAY_SIGNING_SECRET:-$INTERNAL_SIGNING_SECRET}
CALLBACK_SIGNING_SECRET=${HELIX_GATEWAY_CALLBACK_SECRET:-$INTERNAL_SIGNING_SECRET}
export HELIX_INTERNAL_SIGNING_SECRET="$INTERNAL_SIGNING_SECRET"
export HELIX_EXECUTION_GATEWAY_SIGNING_SECRET="$GATEWAY_SIGNING_SECRET"
export HELIX_GATEWAY_SECRET="$GATEWAY_SIGNING_SECRET"
export HELIX_GATEWAY_CALLBACK_SECRET="$CALLBACK_SIGNING_SECRET"

log() { printf '[qwesdk-bump] %s\n' "$*"; }

bump_version() {
  "$PYTHON_BIN" - "$QWESDK_ROOT/pyproject.toml" <<'PY'
from pathlib import Path
import re
import sys

path = Path(sys.argv[1])
text = path.read_text(encoding="utf-8")
match = re.search(r'(?m)^(version\s*=\s*")(\d+)\.(\d+)\.(\d+)("\s*)$', text)
if not match:
    raise SystemExit(f"version not found in {path}")
major, minor, patch = int(match.group(2)), int(match.group(3)), int(match.group(4))
new = f"{major}.{minor}.{patch + 1}"
path.write_text(
    text[: match.start()]
    + f'{match.group(1)}{new}{match.group(5)}'
    + text[match.end() :],
    encoding="utf-8",
)
print(new)
PY
}

sync_helix_runtime_version() {
  "$PYTHON_BIN" - "$HELIX_ROOT" "$1" <<'PY'
from pathlib import Path
import re
import sys

helix = Path(sys.argv[1])
version = sys.argv[2]
paths = [
    helix / "backend/src/main/java/com/helix/quant/backtest/QweSdkRuntimeVersion.java",
    helix / "backend/src/test/java/com/helix/quant/backtest/QweSdkRuntimeVersionTest.java",
]
for path in paths:
    text = path.read_text(encoding="utf-8")
    updated, count = re.subn(r'1\.0\.\d+', version, text, count=1)
    if count != 1:
        raise SystemExit(f"runtime SDK version not found in {path}")
    path.write_text(updated, encoding="utf-8")
print(version)
PY
}

free_port() {
  port=$1
  pids=$(lsof -nP -tiTCP:"$port" -sTCP:LISTEN 2>/dev/null || true)
  if [ -z "$pids" ]; then
    return 0
  fi
  log "stop listeners on $port: $pids"
  # shellcheck disable=SC2086
  kill -TERM $pids 2>/dev/null || true
  i=0
  while [ "$i" -lt 10 ]; do
    if ! lsof -nP -tiTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
      return 0
    fi
    i=$((i + 1))
    sleep 1
  done
  pids=$(lsof -nP -tiTCP:"$port" -sTCP:LISTEN 2>/dev/null || true)
  if [ -n "$pids" ]; then
    # shellcheck disable=SC2086
    kill -KILL $pids 2>/dev/null || true
  fi
}

wait_http() {
  url=$1
  expect=$2
  label=$3
  i=0
  while [ "$i" -lt 60 ]; do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$url" || true)
    if [ "$code" = "$expect" ]; then
      log "$label ready ($code)"
      return 0
    fi
    i=$((i + 1))
    sleep 1
  done
  log "$label not ready, last code=${code:-none}"
  return 1
}

cd "$QWESDK_ROOT"
NEW_VERSION=$(bump_version)
log "bumped version to $NEW_VERSION"
log "sync Helix RunSpec runtime version"
sync_helix_runtime_version "$NEW_VERSION"

log "rebuild and restart execution gateway"
(cd "$QWESDK_ROOT" && ./docker/deploy_qwesdk.sh gateway-upgrade)

log "build package"
PYTHON_BIN="$PYTHON_BIN" ./build_qwesdk_package.sh

log "restart qwesdk worker"
./docker/deploy_qwesdk.sh restart
sleep 2
docker logs qwesdk-worker --tail 30 2>&1 | sed -n '/候选包:/,/celery@.*ready/p' || true
installed=$(docker exec qwesdk-worker python -c 'from importlib import metadata; print(metadata.version("qwesdk"))' 2>/dev/null || echo unknown)
log "worker installed qwesdk=$installed"

log "stop helix frontend/api"
free_port "$FRONTEND_PORT"
free_port "$API_PORT"

API_LOG=${API_LOG:-/tmp/helix-api-$API_PORT.log}
FE_LOG=${FE_LOG:-/tmp/helix-frontend-$FRONTEND_PORT.log}

log "start helix api on $API_PORT"
# Detach into a new session so Cursor/shell exit cannot reap FE/API.
"$PYTHON_BIN" - "$HELIX_ROOT" "$API_PORT" "$API_LOG" "$QWESDK_ROOT" <<'PY'
import os, subprocess, sys
from pathlib import Path
helix, port, log_path, qwesdk = sys.argv[1:5]
backup_dir = Path.home() / "var" / "backups" / "helix"
backup_dir.mkdir(parents=True, exist_ok=True)
env = os.environ.copy()
subprocess.run(
    [str(Path(helix) / "scripts" / "helix-dev.sh"), "true"],
    cwd=helix, env=env, check=False,
)
dev_env = Path(helix) / ".helix-dev.env"
if dev_env.is_file():
    for line in dev_env.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        env.setdefault(key, value)
internal_secret = env.get("HELIX_INTERNAL_SIGNING_SECRET", "change-me-in-local-only-internal-secret")
gateway_secret = env.get("HELIX_EXECUTION_GATEWAY_SIGNING_SECRET") or internal_secret
callback_secret = env.get("HELIX_GATEWAY_CALLBACK_SECRET") or internal_secret
env.update({
    "HELIX_EXECUTION_GATEWAY_ENABLED": "true",
    "HELIX_EXECUTION_GATEWAY_URL": "http://127.0.0.1:8090",
    "HELIX_GATEWAY_CALLBACK_BASE_URL": "http://host.docker.internal:8082",
    "HELIX_GATEWAY_IMAGE": "helix-execution-gateway:0.1.0",
    "HELIX_GATEWAY_PORT": "8090",
    "HELIX_GATEWAY_SECRET": gateway_secret,
    "HELIX_EXECUTION_GATEWAY_SIGNING_SECRET": gateway_secret,
    "HELIX_INTERNAL_SIGNING_SECRET": internal_secret,
    "HELIX_GATEWAY_CALLBACK_SECRET": callback_secret,
    "HELIX_MAIL_ENABLED": env.get("HELIX_MAIL_ENABLED") or "false",
    # macOS /var/backups is root-only, and the Postgres client lives in Docker.
    "HELIX_BACKUP_DIR": str(backup_dir),
    "HELIX_BACKUP_PG_DUMP": str(Path(helix) / "scripts" / "pg" / "pg_dump"),
    "HELIX_BACKUP_PG_RESTORE": str(Path(helix) / "scripts" / "pg" / "pg_restore"),
    "HELIX_BACKUP_PSQL": str(Path(helix) / "scripts" / "pg" / "psql"),
    "QWESDK_CLICKHOUSE_PASSWORD": "123456",
    "QWESDK_CLICKHOUSE_URL": "http://host.docker.internal:8123",
    "QWESDK_CLICKHOUSE_USER": "default",
    "QWESDK_CONTAINER_NAME": "qwesdk-worker",
    "QWESDK_CPUS": "2.0",
    "QWESDK_IMAGE": "qwesdk:1.0.5",
    "QWESDK_INSTALL_TARGET": "/var/lib/qwesdk/python",
    "QWESDK_MEMORY_LIMIT": "1g",
    "QWESDK_PACKAGE_PATH": "../dist",
    "QWESDK_PIDS_LIMIT": "256",
    "QWESDK_TMPFS_SIZE": "1g",
    "QWESDK_ROOT": qwesdk,
})
log = open(log_path, "ab", buffering=0)
# Drop renamed Flyway files left in target/, then refresh resources.
from collections import defaultdict
mig = Path(helix) / "backend/target/classes/db/migration"
src = Path(helix) / "backend/src/main/resources/db/migration"
if mig.is_dir() and src.is_dir():
    keep = {p.name for p in src.glob("V*.sql")}
    for f in mig.glob("V*.sql"):
        if f.name not in keep:
            f.unlink(missing_ok=True)
subprocess.run(
    ["./scripts/helix-java21.sh", "mvn", "-f", "backend", "-q",
     "-DskipTests", "-Dmaven.test.skip=true", "process-resources"],
    cwd=helix, env=env, stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT,
    check=False,
)
proc = subprocess.Popen(
    ["./scripts/helix-java21.sh", "mvn", "-f", "backend", "-q",
     "-DskipTests", "-Dmaven.test.skip=true",
     "spring-boot:run",
     f"-Dspring-boot.run.arguments=--server.port={port} --spring.flyway.validate-on-migrate=false"],
    cwd=helix, env=env, stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT,
    start_new_session=True,
)
Path(f"/tmp/helix-api-{port}.pid").write_text(str(proc.pid))
print(proc.pid)
PY

log "start helix frontend on $FRONTEND_PORT"
"$PYTHON_BIN" - "$HELIX_ROOT/frontend" "$FRONTEND_PORT" "$FE_LOG" <<'PY'
import subprocess, sys
from pathlib import Path
frontend, port, log_path = sys.argv[1:4]
log = open(log_path, "ab", buffering=0)
proc = subprocess.Popen(
    ["npm", "start"],
    cwd=frontend, stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT,
    start_new_session=True,
)
Path(f"/tmp/helix-frontend-{port}.pid").write_text(str(proc.pid))
print(proc.pid)
PY

wait_http "http://127.0.0.1:${FRONTEND_PORT}/" 200 frontend
wait_http "http://127.0.0.1:${API_PORT}/actuator/health" 401 backend
curl -s -o /dev/null -w 'gateway %{http_code}\n' http://127.0.0.1:8090/health || true

log "done version=$NEW_VERSION worker=$installed frontend=http://127.0.0.1:${FRONTEND_PORT}/ backend=http://127.0.0.1:${API_PORT}/"
log "logs: $FE_LOG $API_LOG"
