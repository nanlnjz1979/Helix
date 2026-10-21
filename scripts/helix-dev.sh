#!/usr/bin/env bash
# 本地开发启动器：首次运行生成一份开发用密钥并写入 .helix-dev.env（已被 git 忽略），
# 之后每次复用同一份，再执行传入的命令。
#
# 为什么需要它：application.yml 不再给签名密钥和 MFA 密钥提供默认值——占位串能通过
# 长度校验，漏配环境变量时会用一个人人皆知的密钥签名。所以本地启动前必须有这三个变量。
#
#   ./scripts/helix-dev.sh ./scripts/helix-java21.sh mvn spring-boot:run
#
# MFA 加密密钥必须跨重启保持不变，否则已保存的 MFA 密文无法解密——脚本只在文件不存在时生成。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$ROOT/.helix-dev.env"

if [[ ! -f "$ENV_FILE" ]]; then
  umask 077
  {
    printf '# 本地开发密钥，由 scripts/helix-dev.sh 生成，不要提交、不要用于任何共享环境\n'
    printf 'HELIX_AUTH_SIGNING_SECRET=%s\n' "$(openssl rand -hex 32)"
    printf 'HELIX_AUTH_MFA_ENCRYPTION_KEY=%s\n' "$(openssl rand -base64 32)"
    printf 'HELIX_INTERNAL_SIGNING_SECRET=%s\n' "$(openssl rand -hex 32)"
  } > "$ENV_FILE"
  printf '已生成开发密钥：%s\n' "$ENV_FILE" >&2
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

exec "$@"
