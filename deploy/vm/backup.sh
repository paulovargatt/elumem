#!/usr/bin/env bash
# Elumem: one backup to outside the VM (run by elumem-backup.service)
# ===================================================================
# Runs as the `elumem` user, once a day (elumem-backup.timer), with the
# server up:
#   1. a consistent copy of cloud.db (VACUUM INTO, by elumem-cli) into
#      /var/lib/elumem/backup/cloud.db: the live file is never copied;
#   2. everything under /var/lib/elumem (chats, memory, pages, profiles,
#      that copy) to a restic repository in a bucket of Elumem's own,
#      encrypted on this machine before it leaves (the API keys live in
#      cloud.db);
#   3. old snapshots thinned: 7 daily, 4 weekly, 6 monthly;
#   4. on Sundays, the repository itself checked.
# How it went is left in /var/lib/elumem/backup/last.json, which the
# admin page shows. The repository, its password and the bucket's keys
# come from /etc/elumem-backup.env (root, 600; see backup-install.sh).
set -euo pipefail

DATA=${UNII_DIR:-/var/lib/elumem}
CLI=${ELUMEM_CLI:-/opt/elumem/elumem-cli}
: "${RESTIC_REPOSITORY:?falta RESTIC_REPOSITORY em /etc/elumem-backup.env}"
: "${RESTIC_PASSWORD:?falta RESTIC_PASSWORD em /etc/elumem-backup.env}"

STEP=inicio
state() {
  printf '{"at":%s000,"ok":%s,"step":"%s"}\n' "$(date +%s)" "$1" "$STEP" > "$DATA/backup/last.json.new" \
    && mv -f "$DATA/backup/last.json.new" "$DATA/backup/last.json"
}
mkdir -p "$DATA/backup"
trap 'state false' ERR

STEP=banco
# the copies of cloud.db made by hand before an update are kept 30 days
# for a rollback, then go: they hold the rows of accounts deleted since
find "$DATA/backup" -maxdepth 1 -name 'cloud-antes-*' -mtime +30 -delete || echo "elumem-backup: cópias antigas do banco não apagadas" >&2
rm -f "$DATA/backup/cloud.db.new"
"$CLI" backup "$DATA/backup/cloud.db.new" > /dev/null
mv -f "$DATA/backup/cloud.db.new" "$DATA/backup/cloud.db"

# not copied: the live database and its journal (the copy above stands
# for them), the search index (it remakes itself from the chat), files
# caught half written, what the phone overheard on WhatsApp (heard.json:
# kept 3 days at most, as the app and the privacy page promise, so never
# in a copy that lives months) and the copies of cloud.db made by hand
# before an update (cloud-antes-*: they hold deleted accounts' rows)
STEP=envio
restic backup "$DATA" --tag elumem --host elumem --quiet \
  --exclude "$DATA/cloud.db" --exclude "$DATA/cloud.db-wal" --exclude "$DATA/cloud.db-shm" \
  --exclude 'recall.db*' --exclude '*.new' --exclude 'heard.json' --exclude "$DATA/backup/cloud-antes-*"

# pruned whole (--max-unused 0): what an expired snapshot alone held is
# really gone, not kept in a pack still half in use
STEP=limpeza
restic forget --tag elumem --host elumem --keep-daily 7 --keep-weekly 4 --keep-monthly 6 --prune --max-unused 0 --quiet

if [ "$(date +%u)" = 7 ]; then
  STEP=conferencia
  restic check --quiet
fi

STEP=feito
state true
echo "elumem-backup: feito"
