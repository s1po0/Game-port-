#!/usr/bin/env bash
# Start the upstream Modly FastAPI backend reachable from your phone (LAN).
# Usage:  ./scripts/run-modly-backend-lan.sh [path-to-modly-clone]
# Default clone location: ../modly  (clone https://github.com/lightningpixel/modly if missing)
set -euo pipefail

MODLY_DIR="${1:-$(cd "$(dirname "$0")/.." && pwd)/../modly}"
API_DIR="$MODLY_DIR/api"

if [ ! -d "$API_DIR" ]; then
  echo "Modly clone not found at $API_DIR"
  echo "Clone it first:  git clone https://github.com/lightningpixel/modly.git \"$MODLY_DIR\""
  exit 1
fi

cd "$API_DIR"
if [ ! -d .venv ]; then
  echo "Creating venv and installing backend requirements (one time)..."
  python3 -m venv .venv
  # shellcheck disable=SC1091
  source .venv/bin/activate
  pip install -r requirements.txt
else
  # shellcheck disable=SC1091
  source .venv/bin/activate
fi

echo
echo "Modly backend starting on 0.0.0.0:8765"
echo "On your phone (same Wi-Fi): Settings -> Backend base URL -> http://<THIS-PC-LAN-IP>:8765"
echo "LAN IP candidates:"
hostname -I 2>/dev/null || ipconfig getifaddr en0 2>/dev/null || true
echo
exec uvicorn main:app --host 0.0.0.0 --port 8765
