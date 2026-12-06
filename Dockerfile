# Elumem
# ======
# The server in one container: Bun on Debian (Disk.ts flushes with GNU
# coreutils' `sync -f`), the source as is (Bun runs TypeScript; web/app.js
# is committed, so no build step), the data in /data (UNII_DIR: cloud.db,
# the lock socket, users/<id>), which must be a local disk, not NFS. The
# server listens on 127.0.0.1:8788 only, so the proxy shares this
# container's network (docker-compose.yml). One process: no `workers`.

# the exact tag; Debian, not Alpine, for coreutils
FROM oven/bun:1.4.5-debian

WORKDIR /app
COPY . .

ENV UNII_DIR=/data
RUN mkdir -p /data && chown -R bun:bun /data /app
USER bun

EXPOSE 8788

# /api/app answers signed out, with no DB write
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s CMD bun -e "fetch('http://127.0.0.1:8788/api/app').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"

CMD ["bun", "Server.ts", "8788"]
