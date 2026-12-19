#!/usr/bin/env bash
# Runs the backend (dev profile, plain HTTP) in the foreground on port 8080 - see also start-dev.sh, which runs
# both servers in the background. Swagger UI: http://localhost:8080/swagger-ui.html, H2 console: /h2-console.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$repo_root"
port=8080

if (echo >"/dev/tcp/127.0.0.1/$port") 2>/dev/null; then
  echo "Port $port is already in use (an older backend still running? ./stop-dev.sh stops it). Stop it, then run this again." >&2
  exit 1
fi
echo "Backend on http://localhost:$port"
exec ./mvnw spring-boot:run
