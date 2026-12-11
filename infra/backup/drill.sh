#!/usr/bin/env bash
# Drill de restauração: restaura último snapshot Restic, sobe Postgres 18 isolado, valida manifesto e limpa.
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=infra/backup/lib.sh
source "${SCRIPT_DIR}/lib.sh"

RESTIC_REPOSITORY="${RESTIC_REPOSITORY:-/var/backups/duora/restic}"
RESTIC_REPOSITORY_EXTERNO="${RESTIC_REPOSITORY_EXTERNO:-}"
DUORA_IMAGENS_DIR="${DUORA_IMAGENS_DIR:-/var/lib/duora/imagens}"
DUORA_DRILL_IMAGEM_PG="${DUORA_DRILL_IMAGEM_PG:-postgres:18}"
DUORA_DRILL_IDADE_MAXIMA_HORAS="${DUORA_DRILL_IDADE_MAXIMA_HORAS:-8}"
DUORA_HEARTBEAT_URL="${DUORA_DRILL_HEARTBEAT_URL:-${DUORA_HEARTBEAT_URL:-}}"

REPOSITORIO_ALVO="local"
WORKDIR=""
PG_CONTAINER_ID=""
DRILL_OK=0
MOTIVO_FALHA="falha inesperada no drill"

uso() {
  echo "Uso: $0 [--repositorio local|externo]" >&2
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --repositorio)
      if [[ $# -lt 2 ]]; then
        uso
        exit 2
      fi
      REPOSITORIO_ALVO="$2"
      shift 2
      ;;
    -h|--help)
      uso
      exit 0
      ;;
    *)
      uso
      exit 2
      ;;
  esac
done

cleanup() {
  local status=$?
  if [[ -n "$PG_CONTAINER_ID" ]]; then
    docker rm -f -v "$PG_CONTAINER_ID" >/dev/null 2>&1 || true
  fi
  if [[ -n "$WORKDIR" && -d "$WORKDIR" ]]; then
    rm -rf "$WORKDIR"
  fi
  if [[ "$status" -ne 0 || "$DRILL_OK" -ne 1 ]]; then
    duora_ping_heartbeat "$DUORA_HEARTBEAT_URL" "/fail" "$MOTIVO_FALHA"
  fi
}
trap cleanup EXIT

aguardar_postgres() {
  local cid="$1"
  local tentativa=0
  while [[ "$tentativa" -lt 60 ]]; do
    # Por TCP: o servidor temporário da inicialização da imagem só atende por socket.
    if docker exec "$cid" pg_isready -h 127.0.0.1 -U duora -d duora >/dev/null 2>&1; then
      return 0
    fi
    tentativa=$((tentativa + 1))
    sleep 1
  done
  return 1
}

idade_do_manifesto_em_minutos() {
  python3 - "$1" <<'PY'
import datetime
import json
import sys

with open(sys.argv[1], "r", encoding="utf-8") as fh:
    gerado_em = json.load(fh)["gerado_em"]
quando = datetime.datetime.strptime(gerado_em, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc)
print(int((datetime.datetime.now(datetime.timezone.utc) - quando).total_seconds() // 60))
PY
}

main() {
  local inicio_seg
  inicio_seg=$(date +%s)

  duora_exigir_comando docker
  duora_exigir_comando restic
  duora_exigir_comando python3
  duora_validar_credenciais_restic

  local repo_url
  case "$REPOSITORIO_ALVO" in
    local)
      repo_url="$RESTIC_REPOSITORY"
      ;;
    externo)
      if [[ -z "$RESTIC_REPOSITORY_EXTERNO" ]]; then
        MOTIVO_FALHA="RESTIC_REPOSITORY_EXTERNO não definido"
        duora_log "ERRO" "$MOTIVO_FALHA"
        exit 1
      fi
      repo_url="$RESTIC_REPOSITORY_EXTERNO"
      ;;
    *)
      MOTIVO_FALHA="repositório inválido: $REPOSITORIO_ALVO"
      duora_log "ERRO" "$MOTIVO_FALHA"
      exit 2
      ;;
  esac

  duora_ping_heartbeat "$DUORA_HEARTBEAT_URL" "/start"

  WORKDIR=$(mktemp -d "${TMPDIR:-/tmp}/duora-drill.XXXXXX")
  chmod 700 "$WORKDIR"
  local restaurado="${WORKDIR}/restaurado"
  mkdir -p "$restaurado"

  # O stdout é só o JSON do resultado; o restic 0.16 escreve nele mesmo com --quiet.
  MOTIVO_FALHA="falha ao restaurar o snapshot"
  RESTIC_REPOSITORY="$repo_url" restic restore latest --quiet --tag duora --target "$restaurado" >&2

  local dump_file
  dump_file=$(find "$restaurado" -type f -name 'duora.dump' | head -n 1 || true)
  if [[ -z "$dump_file" || ! -s "$dump_file" ]]; then
    MOTIVO_FALHA="duora.dump ausente ou vazio no snapshot"
    duora_log "ERRO" "$MOTIVO_FALHA"
    exit 1
  fi

  local manifesto_file
  manifesto_file=$(find "$restaurado" -type f -name 'manifesto.json' | head -n 1 || true)
  if [[ -z "$manifesto_file" || ! -s "$manifesto_file" ]]; then
    MOTIVO_FALHA="manifesto.json ausente no snapshot"
    duora_log "ERRO" "$MOTIVO_FALHA"
    exit 1
  fi

  # Um timer de backup parado não falha sozinho: é a idade da última cópia que o denuncia.
  MOTIVO_FALHA="manifesto.json sem data válida"
  local idade_min
  idade_min=$(idade_do_manifesto_em_minutos "$manifesto_file")
  if [[ "$idade_min" -gt $((DUORA_DRILL_IDADE_MAXIMA_HORAS * 60)) ]]; then
    MOTIVO_FALHA="backup mais novo tem $((idade_min / 60)) h (máximo ${DUORA_DRILL_IDADE_MAXIMA_HORAS} h)"
    duora_log "ERRO" "$MOTIVO_FALHA"
    exit 1
  fi

  MOTIVO_FALHA="falha ao subir container Postgres descartável"
  PG_CONTAINER_ID=$(docker run -d --network none --memory 512m --cpus 1 \
    -e POSTGRES_USER=duora \
    -e POSTGRES_DB=duora \
    -e POSTGRES_HOST_AUTH_METHOD=trust \
    "$DUORA_DRILL_IMAGEM_PG")

  if ! aguardar_postgres "$PG_CONTAINER_ID"; then
    MOTIVO_FALHA="Postgres descartável não ficou pronto"
    duora_log "ERRO" "$MOTIVO_FALHA"
    exit 1
  fi

  MOTIVO_FALHA="falha no pg_restore"
  docker exec -i "$PG_CONTAINER_ID" pg_restore \
    --no-owner --no-acl --exit-on-error -U duora -d duora < "$dump_file"

  MOTIVO_FALHA="falha ao consultar banco restaurado"
  local resumo atual_flyway atual_conta atual_encontro atual_conexao atual_denuncia
  resumo=$(duora_resumir_banco "$PG_CONTAINER_ID" duora duora)
  IFS=';' read -r atual_flyway atual_conta atual_encontro atual_conexao atual_denuncia <<<"$resumo"

  MOTIVO_FALHA="divergência entre manifesto.json e dados restaurados"
  local imagens_verificadas
  imagens_verificadas=$(python3 - "$manifesto_file" "$restaurado" "$DUORA_IMAGENS_DIR" \
    "$atual_flyway" "$atual_conta" "$atual_encontro" "$atual_conexao" "$atual_denuncia" <<'PY'
import hashlib
import json
import os
import sys

(
    manifesto_path,
    restaurado,
    imagens_dir,
    atual_flyway,
    atual_conta,
    atual_encontro,
    atual_conexao,
    atual_denuncia,
) = sys.argv[1:9]

with open(manifesto_path, "r", encoding="utf-8") as fh:
    manifesto = json.load(fh)

if str(manifesto.get("flyway_versao", "")) != atual_flyway:
    raise SystemExit(f"flyway divergente: esperado={manifesto.get('flyway_versao')} atual={atual_flyway}")

esperado = manifesto.get("contagens", {})
atuais = {
    "conta": int(atual_conta),
    "encontro": int(atual_encontro),
    "conexao": int(atual_conexao),
    "denuncia": int(atual_denuncia),
}
for tabela, valor in atuais.items():
    if int(esperado.get(tabela, -1)) != valor:
        raise SystemExit(f"contagem divergente em {tabela}: esperado={esperado.get(tabela)} atual={valor}")

base_imagens = os.path.join(restaurado, imagens_dir.lstrip("/"))
verificadas = 0
for item in manifesto.get("imagens", []):
    rel = item["caminho"]
    sha_esperado = item["sha256"]
    candidato = os.path.join(base_imagens, rel)
    if not os.path.isfile(candidato):
        # Fallback caso o caminho restaurado tenha sido normalizado pelo SO/restic
        achado = None
        for raiz, _, arquivos in os.walk(restaurado):
            pos = os.path.join(raiz, rel)
            if os.path.isfile(pos):
                achado = pos
                break
        if achado is None:
            raise SystemExit(f"imagem ausente na restauração: {rel}")
        candidato = achado
    h = hashlib.sha256()
    with open(candidato, "rb") as img_fh:
        for bloco in iter(lambda: img_fh.read(65536), b""):
            h.update(bloco)
    if h.hexdigest() != sha_esperado:
        raise SystemExit(f"sha256 divergente em {rel}")
    verificadas += 1

print(verificadas)
PY
)

  MOTIVO_FALHA="falha no restic check"
  RESTIC_REPOSITORY="$repo_url" restic check --quiet --read-data-subset=5% >&2

  local fim_seg duracao
  fim_seg=$(date +%s)
  duracao=$((fim_seg - inicio_seg))

  DRILL_OK=1
  duora_ping_heartbeat "$DUORA_HEARTBEAT_URL" ""

  python3 - "$REPOSITORIO_ALVO" "$duracao" "$atual_flyway" \
    "$atual_conta" "$atual_encontro" "$atual_conexao" "$atual_denuncia" "$imagens_verificadas" <<'PY'
import json
import sys

repo, duracao, flyway, conta, encontro, conexao, denuncia, imgs = sys.argv[1:9]
print(json.dumps({
    "ok": True,
    "repositorio": repo,
    "duracao_seg": int(duracao),
    "flyway": flyway,
    "contagens": {
        "conta": int(conta),
        "encontro": int(encontro),
        "conexao": int(conexao),
        "denuncia": int(denuncia),
    },
    "imagens_verificadas": int(imgs),
}, ensure_ascii=False, separators=(",", ":")))
PY
}

main "$@"
