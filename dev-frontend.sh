#!/usr/bin/env bash
# Runs the Vite dev server on port 5173 (proxying /energytracker/api to the backend from ./dev-backend.sh).
# Open http://localhost:5173/energytracker/
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$repo_root/frontend"

if (echo >/dev/tcp/127.0.0.1/5173) 2>/dev/null; then
  echo "Port 5173 is already in use (frontend already running? ./stop-dev.sh stops it). Stop it, then run this again." >&2
  exit 1
fi
[ -d node_modules ] || npm install

echo "Frontend: http://localhost:5173/energytracker/"
exec npm run dev
