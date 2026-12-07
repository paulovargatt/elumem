#!/usr/bin/env bash
# Elumem: install or update on the VM (run as root; idempotent)
# =============================================================
# Expects elumem, elumem-cli and elumem.service in /tmp/elumem-upload
# (scp'd there). Creates the `elumem` system user, puts the binaries in
# /opt/elumem (the previous ones, and the unit, kept as *.prev for a
# rollback), writes
# /etc/elumem.env only if missing (no secrets in it: the API keys go in
# through the admin page), installs the unit and (re)starts it.
# Touches nothing else on the machine: no firewall port, no other service.
# Usage: bash install.sh <https://public.host>
set -euo pipefail

SITE=${1:?uso: install.sh https://elumem.seudominio}
UP=/tmp/elumem-upload

id elumem >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin elumem

install -d -m 755 /opt/elumem
for f in elumem elumem-cli; do
  [ -f /opt/elumem/$f ] && cp -p /opt/elumem/$f /opt/elumem/$f.prev
  install -m 755 "$UP/$f" /opt/elumem/$f
done

if [ ! -f /etc/elumem.env ]; then
  umask 077
  cat > /etc/elumem.env <<EOF
UNII_SITE=$SITE
UNII_ADMIN=paulo
UNII_IP_HEADER=cf-connecting-ip
EOF
  chmod 600 /etc/elumem.env
fi
# settings a later version needs, added to an env file kept from before
# (on a line of their own, if an editor left the last one unended)
[ -n "$(tail -c1 /etc/elumem.env)" ] && echo >> /etc/elumem.env
grep -q '^UNII_IP_HEADER=' /etc/elumem.env || echo 'UNII_IP_HEADER=cf-connecting-ip' >> /etc/elumem.env

# the admin's tools as the service's user, with its settings
cat > /usr/local/bin/elumem-cli <<'EOF'
#!/bin/sh
# Elumem's admin tools (code, add, list, block, unblock, backup) on the live db
[ "$(id -u)" = 0 ] || exec sudo "$0" "$@"
set -a; . /etc/elumem.env; set +a
export UNII_DIR=/var/lib/elumem
cd /var/lib/elumem && exec runuser -u elumem -- /opt/elumem/elumem-cli "$@"
EOF
chmod 755 /usr/local/bin/elumem-cli

[ -f /etc/systemd/system/elumem.service ] && cp -p /etc/systemd/system/elumem.service /etc/systemd/system/elumem.service.prev
install -m 644 "$UP/elumem.service" /etc/systemd/system/elumem.service
systemctl daemon-reload
systemctl enable elumem >/dev/null 2>&1
systemctl restart elumem
rm -rf "$UP"

sleep 3
systemctl is-active elumem
curl -fsS -o /dev/null -w 'api/app: %{http_code}\n' http://127.0.0.1:8788/api/app
journalctl -u elumem -n 20 --no-pager -o cat | grep -E 'código|error|Error' || true
