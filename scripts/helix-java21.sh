#!/usr/bin/env bash
set -euo pipefail

HELIX_JAVA_HOME="/Users/nan/Library/Java/JavaVirtualMachines/temurin-21/Contents/Home"

if [[ ! -x "$HELIX_JAVA_HOME/bin/java" ]]; then
  printf 'Helix Java 21 not found: %s\n' "$HELIX_JAVA_HOME" >&2
  exit 1
fi

export JAVA_HOME="$HELIX_JAVA_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

if [[ "$#" -eq 0 ]]; then
  exec "$JAVA_HOME/bin/java" -version
fi

exec "$@"
