#!/usr/bin/env python3
"""Run pg_dump, pg_restore, or psql from the local Postgres image.

This Mac has Postgres only inside Docker, and /var/backups is not writable.
Symlinks named pg_dump, pg_restore, and psql point here. Host loopback is
rewritten to host.docker.internal, and absolute dump paths are bind-mounted
so files land on the host.
"""

import os
import shutil
import subprocess
import sys
from pathlib import Path

HOSTS = {"127.0.0.1", "localhost", "::1"}
IMAGE = os.environ.get("HELIX_PG_CLIENT_IMAGE", "postgres:latest")


def main() -> int:
    tool = Path(sys.argv[0]).name
    args = sys.argv[1:]
    if tool == "pg-via-docker.py":
        if not args:
            print("usage: pg-via-docker.py pg_dump|pg_restore|psql [args...]", file=sys.stderr)
            return 2
        tool, args = args[0], args[1:]

    docker = shutil.which("docker")
    if not docker:
        print("docker not found", file=sys.stderr)
        return 127

    rewritten, mounts = rewrite(args)
    command = [
        docker, "run", "--rm",
        "--user", f"{os.getuid()}:{os.getgid()}",
        "-e", "PGPASSWORD",
        "--entrypoint", tool,
    ]
    for source in mounts:
        command.extend(["-v", f"{source}:{source}"])
    command.append(IMAGE)
    command.extend(rewritten)
    completed = subprocess.run(command)
    return completed.returncode


def rewrite(args: list[str]) -> tuple[list[str], list[str]]:
    out: list[str] = []
    mounts: list[str] = []
    index = 0
    while index < len(args):
        arg = args[index]
        if arg in {"-h", "--host"} and index + 1 < len(args):
            host = args[index + 1]
            if host in HOSTS:
                host = "host.docker.internal"
            out.extend([arg, host])
            index += 2
            continue
        if arg in {"-f", "--file"} and index + 1 < len(args):
            remember(mounts, args[index + 1])
            out.extend([arg, args[index + 1]])
            index += 2
            continue
        if arg.startswith("/") and (Path(arg).exists() or arg.endswith(".dump")):
            remember(mounts, arg)
        out.append(arg)
        index += 1
    return out, mounts


def remember(mounts: list[str], path: str) -> None:
    parent = str(Path(path).parent)
    if parent not in mounts:
        mounts.append(parent)


if __name__ == "__main__":
    raise SystemExit(main())
