#!/usr/bin/env bash
# Records which images Docker really runs or pulls, then compares them with the scanned inventory.
# Usage: image-use.sh start | check. A container created from a cached image is recorded too.
# The recorder sees the whole Docker daemon, so unrelated containers started meanwhile also fail the check.
set -euo pipefail
cd "$(dirname "$0")/.."
directory="${IMAGE_USE_DIR:-build/image-use}"
case "${1:-}" in
  start)
    mkdir -p "$directory"
    docker version >/dev/null
    nohup docker events --since "$(date +%s)" --filter type=container --filter type=image \
      --filter event=create --filter event=pull \
      --format '{{.Type}} {{.Action}} {{if eq .Type "container"}}{{.Actor.Attributes.image}}{{else}}{{.Actor.ID}}{{end}}' \
      > "$directory/images-used.txt" 2> "$directory/recorder.log" < /dev/null &
    echo $! > "$directory/recorder.pid"
    ;;
  check)
    pid="$(cat "$directory/recorder.pid")"
    kill "$pid" || { echo 'Image recorder stopped early; its record is incomplete' >&2; cat "$directory/recorder.log" >&2; exit 1; }
    rm "$directory/recorder.pid"
    sort "$directory/images-used.txt" | uniq -c
    python3 scripts/image-inventory.py . --used "$directory/images-used.txt"
    ;;
  *) echo 'Usage: image-use.sh start|check' >&2; exit 2 ;;
esac
