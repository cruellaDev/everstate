#!/usr/bin/env bash
# Records which images Docker really runs or pulls, then compares them with the scanned inventory.
# Usage: image-use.sh start | check. A container created from a cached image is recorded too.
# The recorder sees the whole Docker daemon, so unrelated containers started meanwhile also fail the check.
# A record counts only if one unbroken event stream delivered both its start and its end marker (two empty,
# uniquely named volumes that are removed again). "start" returns once the first marker has arrived.
set -euo pipefail
cd "$(dirname "$0")/.."
directory="${IMAGE_USE_DIR:-build/image-use}"
record="$directory/images-used.txt"
fail() { echo "$1" >&2; cat "$directory/recorder.log" >&2 || true; exit 1; }
case "${1:-}" in
  start)
    mkdir -p "$directory"
    rm -f "$record" "$directory/recorder.log" "$directory/recorder.run"
    run="everstate-image-use-$(openssl rand -hex 8)"
    since="$(docker info --format '{{.SystemTime}}')"
    nohup bash scripts/image-use.sh record "$run" "$since" > "$record" 2> "$directory/recorder.log" < /dev/null &
    pid=$!
    docker volume create "$run-start" >/dev/null
    for _ in $(seq 1 150); do
      if [[ -s "$record" ]]; then echo "$run $pid" > "$directory/recorder.run"; exit 0; fi
      kill -0 "$pid" 2>/dev/null || break
      sleep 0.2
    done
    kill "$pid" 2>/dev/null || true
    docker volume rm "$run-start" >/dev/null
    fail 'Image recorder did not start'
    ;;
  record)
    run="$2"
    mkfifo "$directory/events"
    docker events --since "$3" --filter type=container --filter type=image --filter type=volume \
      --filter event=create --filter event=pull \
      --format '{{.Type}} {{.Action}} {{.Actor.ID}}{{if eq .Type "container"}} {{.Actor.Attributes.image}}{{end}}' > "$directory/events" &
    trap 'kill $! 2>/dev/null || true' EXIT
    exec 3< "$directory/events"
    rm "$directory/events"
    started=false
    while read -r type action id image <&3; do
      case "$type $action $id" in
        "volume create $run-start") started=true; echo start ;;
        "volume create $run-end") echo end; exit 0 ;;
        "volume "*) ;;
        "container "*)
          [[ "$started" == true ]] || continue
          used="$(docker inspect --format '{{.Image}}' "$id" 2>/dev/null < /dev/null)" || used=unknown
          echo "container $action $used $image" ;;
        *) if [[ "$started" == true ]]; then echo "$type $action $id"; fi ;;
      esac
    done
    echo 'Docker event stream ended early' >&2
    exit 1
    ;;
  check)
    [[ -f "$directory/recorder.run" ]] || fail 'Image recorder was not started'
    read -r run pid < "$directory/recorder.run"
    rm "$directory/recorder.run"
    trap 'docker volume rm "$run-start" "$run-end" >/dev/null' EXIT
    docker volume create "$run-end" >/dev/null
    for _ in $(seq 1 150); do
      kill -0 "$pid" 2>/dev/null || break
      sleep 0.2
    done
    if kill "$pid" 2>/dev/null; then fail 'Image recorder did not receive the end marker'; fi
    sort "$record" | uniq -c
    python3 scripts/image-inventory.py . --used "$record" || fail 'Image use check failed'
    ;;
  *) echo 'Usage: image-use.sh start|check' >&2; exit 2 ;;
esac
