#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_FILE="${HOME}/.config/romforge/daemon.pid"
LOG_FILE="${HOME}/.config/romforge/daemon.log"
TOKEN_FILE="${HOME}/.config/romforge/daemon.token"
PORT="${ROMFORGE_PORT:-8790}"

mkdir -p "$(dirname "$PID_FILE")"

case "${1:-status}" in
  start)
    if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
      echo "RomForge engine already running (pid $(cat "$PID_FILE")) on 127.0.0.1:${PORT}"
      exit 0
    fi
    PYTHONPATH="$SCRIPT_DIR" nohup setsid python3 -m romforge.server --host 127.0.0.1 --port "$PORT" < /dev/null > "$LOG_FILE" 2>&1 &
    NEW_PID=$!
    echo "$NEW_PID" > "$PID_FILE"
    for _ in $(seq 1 20); do
      if ! kill -0 "$NEW_PID" 2>/dev/null; then
        echo "RomForge engine failed to start:" >&2
        cat "$LOG_FILE" >&2 || true
        rm -f "$PID_FILE"
        exit 1
      fi
      if curl -fsS "http://127.0.0.1:${PORT}/api/health" >/dev/null 2>&1; then
        break
      fi
      sleep 0.1
    done
    echo "Started RomForge engine (pid $NEW_PID) on http://127.0.0.1:${PORT}"
    if [ -f "$TOKEN_FILE" ]; then
      echo "Token file: $TOKEN_FILE"
    fi
    ;;
  stop)
    if [ -f "$PID_FILE" ]; then
      PID="$(cat "$PID_FILE")"
      if kill -0 "$PID" 2>/dev/null; then
        kill "$PID" 2>/dev/null || true
        for _ in $(seq 1 40); do
          kill -0 "$PID" 2>/dev/null || break
          sleep 0.1
        done
        if kill -0 "$PID" 2>/dev/null; then
          kill -9 "$PID" 2>/dev/null || true
        fi
      fi
      rm -f "$PID_FILE"
      echo "Stopped RomForge engine (pid $PID)"
    else
      echo "RomForge engine is not running"
    fi
    ;;
  restart)
    "$0" stop
    "$0" start
    ;;
  token)
    if [ -f "$TOKEN_FILE" ]; then
      cat "$TOKEN_FILE"
    else
      echo "No token generated yet. Start engine first." >&2
      exit 1
    fi
    ;;
  status)
    if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
      echo "Running (pid $(cat "$PID_FILE")) on http://127.0.0.1:${PORT}"
      curl -fsS "http://127.0.0.1:${PORT}/api/health" || true
      echo ""
    else
      echo "Stopped"
      exit 1
    fi
    ;;
  *)
    echo "Usage: $0 {start|stop|restart|status|token}" >&2
    exit 2
    ;;
esac
