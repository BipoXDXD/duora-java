#!/usr/bin/env bash
# Ponto de entrada dos timers: roda o backup ou o teste de restauração, um de cada vez.
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=infra/backup/lib.sh
source "${SCRIPT_DIR}/lib.sh"

TRAVA="${DUORA_BACKUP_TRAVA:-/run/lock/duora-backup.lock}"

case "${1:-}" in
  backup) script=backup.sh ;;
  teste) script=drill.sh ;;
  *)
    echo "Uso: $0 backup|teste" >&2
    exit 2
    ;;
esac

exec 9> "$TRAVA"
if ! flock -w 1800 9; then
  duora_log "ERRO" "outro backup ou teste de restauração ainda roda depois de 30 min"
  exit 1
fi
"${SCRIPT_DIR}/${script}"
