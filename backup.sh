#!/usr/bin/env bash
# Backs up the Energy Tracker H2 database to ~/docker-backup/energytracker and deletes daily backups older than 14 days.
#
# H2 only gives a consistent file once the database is closed, so this STOPS the app, copies the file and starts it
# again: expect up to a minute or so of downtime, and anyone logged in gets a new session. Run it at a quiet time:
#   45 3 * * * $HOME/energytracker/backup.sh >> $HOME/docker-backup/energytracker/backup.log 2>&1
#
# Restore (replace <dump> and, if needed, the service and file name):
#   docker compose stop app
#   gunzip -c <dump> | docker compose run --rm -T --no-deps --entrypoint sh app -c 'cat > /data/energytracker-prod.mv.db'
#   docker compose start app
set -euo pipefail
umask 077

cd "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
dest="$HOME/docker-backup/energytracker"
mkdir -p "$dest"
stamp=$(date +%Y%m%d-%H%M%S)

# the app this script has stopped and still has to start again, also if something fails
stopped=""
copy=""
cleanup() {
  [ -z "$stopped" ] || docker compose start "$stopped"
  [ -z "$copy" ] || rm -f "$copy"
}
trap cleanup EXIT

backup() {
  local service=$1 db=$2 running
  copy="$dest/daily-$db-$stamp.mv.db"

  running=$(docker compose ps --status running --services)
  if grep -qx "$service" <<< "$running"; then
    stopped=$service
    docker compose stop -t 60 "$service"
  fi
  docker compose cp "$service:/data/$db.mv.db" "$copy"
  chmod 600 "$copy"   # docker cp keeps the mode from the container, ignoring umask
  if [ -n "$stopped" ]; then
    docker compose start "$stopped"
    stopped=""
  fi

  # an H2 database file starts with "H:2"
  [ "$(head -c 3 "$copy")" = "H:2" ] || { echo "not an H2 database: $db" >&2; exit 1; }
  gzip "$copy"
  gzip -t "$copy.gz"
  echo "wrote $copy.gz"
  copy=""
  find "$dest" -name "daily-$db-*.mv.db.gz" -mtime +14 -delete
}

backup app energytracker-prod
# the second instance, for as long as docker-compose.yml has it
if docker compose config --services | grep -qx app2; then
  backup app2 energytracker2-prod
fi
