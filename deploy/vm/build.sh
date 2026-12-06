#!/usr/bin/env bash
# Elumem: the Linux binaries, built in WSL (Ubuntu) from the Windows copy
# ======================================================================
# Copies the project to ~/elumem-build, turns CRLF into LF (hello.md and
# prompt.txt are embedded as text; a \r would reach the greeting and the
# prompt), and compiles two self-contained executables with the Bun of
# this WSL (no Bun on the server, no download):
#   out/elumem       the server   (Server.ts; every web/ file embedded)
#   out/elumem-cli   the admin's tools (Cli.ts: code, add, list, block…)
# Usage (from Windows):  wsl -d Ubuntu -e bash /mnt/c/Users/Paulo/projects/elumem/deploy/vm/build.sh
set -euo pipefail

SRC=/mnt/c/Users/Paulo/projects/elumem
DST=$HOME/elumem-build
BUN=$HOME/.bun/bin/bun

mkdir -p "$DST"
rsync -a --delete --exclude android --exclude node_modules --exclude .git --exclude out "$SRC"/ "$DST"/
find "$DST" -type f \( -name '*.ts' -o -name '*.md' -o -name '*.txt' -o -name '*.html' \
  -o -name '*.js' -o -name '*.css' -o -name '*.sh' -o -name '*.json' -o -name '*.svg' -o -name '*.swift' \) \
  -exec sed -i 's/\r$//' {} +

cd "$DST"
mkdir -p out
"$BUN" build --compile --target=bun-linux-x64 Server.ts --outfile out/elumem
"$BUN" build --compile --target=bun-linux-x64 Cli.ts --outfile out/elumem-cli
sha256sum out/elumem out/elumem-cli
ls -lh out
