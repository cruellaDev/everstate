#!/usr/bin/env bash
# Removes test containers, with their anonymous volumes, left by a server test JVM that was killed.
# Usage: clean-test-containers.sh [--check]   --check removes nothing and fails if something is left.
# Only containers labelled by TestContainerLabels on this host whose JVM is gone are removed. Everything else,
# including anything whose owner cannot be established, is kept and reported. Never prunes.
set -euo pipefail
mode="${1:-clean}"
[[ "$mode" == clean || "$mode" == --check ]] || { echo 'Usage: clean-test-containers.sh [--check]' >&2; exit 2; }
# Without a working ps, every owner would look dead.
ps -p $$ >/dev/null || { echo 'ps is not usable; nothing was removed' >&2; exit 1; }
status=0
ids="$(docker ps -aq --no-trunc --filter label=dev.everstate.test.pid)"
for id in $ids; do
  name="${id:0:12}"
  if ! labels="$(docker inspect --format '{{index .Config.Labels "dev.everstate.test.pid"}} {{index .Config.Labels "dev.everstate.test.host"}} {{index .Config.Labels "org.testcontainers.sessionId"}}' "$id")"; then
    echo "FAILED $name: cannot inspect" >&2; status=1; continue
  fi
  read -r pid host session <<< "$labels" || true
  if [[ ! "$pid" =~ ^[1-9][0-9]*$ || -z "$host" || ! "$session" =~ ^[0-9a-f-]{36}$ ]]; then
    echo "keep $name: owner unknown" >&2; status=1; continue
  fi
  if [[ "$host" != "$(hostname)" ]]; then echo "keep $name: run $session belongs to host $host" >&2; continue; fi
  # A reused process ID also lands here: the container is kept, never removed by mistake.
  if ps -p "$pid" >/dev/null; then echo "keep $name: process $pid of run $session is alive"; continue; fi
  if [[ "$mode" == --check ]]; then echo "LEFT $name: run $session, process $pid is gone" >&2; status=1; continue; fi
  volumes="$(docker inspect --format '{{range .Mounts}}{{if eq .Type "volume"}}{{.Name}} {{end}}{{end}}' "$id")"
  if ! docker rm -fv "$id" >/dev/null; then echo "FAILED $name: cannot remove" >&2; status=1; continue; fi
  echo "removed $name of run $session"
  for volume in $volumes; do
    if docker volume inspect "$volume" >/dev/null 2>&1; then echo "LEFT volume $volume of $name" >&2; status=1; fi
  done
done
exit "$status"
