#!/usr/bin/env bash
# Elumem: turn the daily backup on, on the VM (run as root; idempotent)
# =====================================================================
# Expects backup.sh, elumem-backup.service and elumem-backup.timer in
# /tmp/elumem-upload (scp'd there), restic already on the machine
# (`apt-get install -y restic`: the one package this needs; this script
# installs nothing), and /etc/elumem-backup.env (root, 600) with:
#   RESTIC_REPOSITORY=s3:https://<conta>.r2.cloudflarestorage.com/<bucket>
#   RESTIC_PASSWORD=<a long random one, also kept OFF this machine>
#   AWS_ACCESS_KEY_ID=<the bucket's own token>
#   AWS_SECRET_ACCESS_KEY=<its secret>
# A bucket and a token of Elumem's own, never another service's. Send the
# file through ssh's stdin so no secret is ever on a command line:
#   ssh vm "sudo install -m 600 -o root -g root /dev/stdin /etc/elumem-backup.env" < elumem-backup.env
# Creates the repository if the bucket is empty, installs the units,
# starts the timer and makes the first backup now. Prints no secret.
# Touches nothing else on the machine.
set -euo pipefail

UP=/tmp/elumem-upload
ENV=/etc/elumem-backup.env

command -v restic > /dev/null || { echo "falta o restic: sudo apt-get install -y restic"; exit 1; }
[ -x /opt/elumem/elumem-cli ] || { echo "falta o Elumem em /opt/elumem (rode o install.sh antes)"; exit 1; }
[ -f "$ENV" ] || { echo "falta $ENV (veja o começo deste arquivo)"; exit 1; }
chown root:root "$ENV"
chmod 600 "$ENV"
for key in RESTIC_REPOSITORY RESTIC_PASSWORD AWS_ACCESS_KEY_ID AWS_SECRET_ACCESS_KEY; do
  grep -q "^$key=." "$ENV" || { echo "falta $key em $ENV"; exit 1; }
done
if grep -q '^RESTIC_REPOSITORY=.*trama' "$ENV"; then
  echo "o repositório aponta para algo da Trama: use um bucket só do Elumem"
  exit 1
fi

install -m 755 "$UP/backup.sh" /opt/elumem/backup.sh
install -m 644 "$UP/elumem-backup.service" /etc/systemd/system/elumem-backup.service
install -m 644 "$UP/elumem-backup.timer" /etc/systemd/system/elumem-backup.timer
rm -rf "$UP"
systemctl daemon-reload

# the repository, made once (as the unit's user and with its cache, so
# nothing in it ends up root's)
install -d -m 700 -o elumem -g elumem /var/cache/elumem-backup
restic_() {
  (set -a; . "$ENV"; set +a; export RESTIC_CACHE_DIR=/var/cache/elumem-backup HOME=/var/cache/elumem-backup
   exec runuser -u elumem --preserve-environment -- restic "$@")
}
if restic_ cat config > /dev/null 2>&1; then
  echo "repositório: já existe"
else
  restic_ init > /dev/null
  echo "repositório: criado"
fi

systemctl enable --now elumem-backup.timer > /dev/null 2>&1
echo "primeiro backup: rodando (pode levar alguns minutos)"
systemctl start elumem-backup.service && echo "primeiro backup: feito" || { echo "primeiro backup: FALHOU"; journalctl -u elumem-backup -n 20 --no-pager -o cat; exit 1; }
restic_ snapshots --compact | tail -n 4
systemctl list-timers elumem-backup.timer --no-pager | sed -n 1,2p
