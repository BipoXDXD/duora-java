#!/usr/bin/env bash
# Backup cifrado do PostgreSQL (pg_dump -Fc) e imagens com Restic + manifesto.json.
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=infra/backup/lib.sh
source "${SCRIPT_DIR}/lib.sh"

DUORA_PG_USER="${DUORA_PG_USER:-duora}"
DUORA_PG_DB="${DUORA_PG_DB:-duora}"
DUORA_IMAGENS_DIR="${DUORA_IMAGENS_DIR:-/var/lib/duora/imagens}"
RESTIC_REPOSITORY="${RESTIC_REPOSITORY:-/var/backups/duora/restic}"
RESTIC_REPOSITORY_EXTERNO="${RESTIC_REPOSITORY_EXTERNO:-}"
DUORA_BACKUP_LOG="${DUORA_BACKUP_LOG:-/var/log/duora-backup.log}"
DUORA_HEARTBEAT_URL="${DUORA_HEARTBEAT_URL:-}"
DUORA_MANIFESTO_MAX_IMAGENS="${DUORA_MANIFESTO_MAX_IMAGENS:-20}"

WORKDIR=""
BACKUP_CONCLUIDO=0
ULTIMO_ERRO="falha inesperada no backup"

cleanup() {
  local status=$?
  if [[ -n "$WORKDIR" && -d "$WORKDIR" ]]; then
    rm -rf "$WORKDIR"
  fi
  if [[ "$status" -ne 0 || "$BACKUP_CONCLUIDO" -ne 1 ]]; then
    duora_log "ERRO" "$ULTIMO_ERRO"
    duora_registrar_log_backup "$DUORA_BACKUP_LOG" "fail" "$ULTIMO_ERRO" || true
    duora_ping_heartbeat "$DUORA_HEARTBEAT_URL" "/fail" "$ULTIMO_ERRO"
  fi
}
trap cleanup EXIT

gerar_manifesto() {
  local resumo="$1"
  local arquivo_manifesto="$2"
  local flyway_versao qtd_conta qtd_encontro qtd_conexao qtd_denuncia
  IFS=';' read -r flyway_versao qtd_conta qtd_encontro qtd_conexao qtd_denuncia <<<"$resumo"

  local lista_imagens_tmp="${WORKDIR}/imagens.tsv"
  : > "$lista_imagens_tmp"
  local base_dir
  base_dir=$(cd "$DUORA_IMAGENS_DIR" && pwd)
  local contador=0
  local rel
  while IFS= read -r rel; do
    [[ -z "$rel" ]] && continue
    local limpo="${rel#./}"
    local digest
    digest=$(duora_sha256_arquivo "${base_dir}/${limpo}")
    printf '%s\t%s\n' "$limpo" "$digest" >> "$lista_imagens_tmp"
    contador=$((contador + 1))
    if [[ "$contador" -ge "$DUORA_MANIFESTO_MAX_IMAGENS" ]]; then
      break
    fi
  done < <(cd "$base_dir" && find . -type f -name '*.webp' | LC_ALL=C sort)

  python3 - "$arquivo_manifesto" "$flyway_versao" "$qtd_conta" "$qtd_encontro" "$qtd_conexao" "$qtd_denuncia" "$lista_imagens_tmp" <<'PY'
import datetime
import json
import sys

saida, flyway, conta, encontro, conexao, denuncia, imgs_tsv = sys.argv[1:8]
imagens = []
with open(imgs_tsv, "r", encoding="utf-8") as fh:
    for linha in fh:
        linha = linha.rstrip("\n")
        if not linha:
            continue
        caminho, sha256 = linha.split("\t", 1)
        imagens.append({"caminho": caminho, "sha256": sha256})

manifesto = {
    "gerado_em": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    "flyway_versao": flyway,
    "contagens": {
        "conta": int(conta),
        "encontro": int(encontro),
        "conexao": int(conexao),
        "denuncia": int(denuncia),
    },
    "imagens": imagens,
}

with open(saida, "w", encoding="utf-8") as fh:
    json.dump(manifesto, fh, ensure_ascii=False, separators=(",", ":"))
    fh.write("\n")
PY
}

enviar_para_repo() {
  local repo="$1"

  # Um snapshot só para dump, manifesto e imagens: o teste de restauração nunca junta partes de
  # execuções diferentes.
  ULTIMO_ERRO="falha ao enviar o snapshot"
  duora_log "INFO" "Enviando banco, manifesto e imagens"
  RESTIC_REPOSITORY="$repo" restic backup \
    --quiet \
    --tag duora \
    "${WORKDIR}/duora.dump" "${WORKDIR}/manifesto.json" "$DUORA_IMAGENS_DIR"

  # O manifesto fica num diretório temporário novo a cada execução; agrupando por caminho (o padrão
  # do restic), cada snapshot seria um grupo próprio e nunca expiraria. O filtro por tag protege os
  # snapshots de outros projetos, se o repositório for compartilhado.
  ULTIMO_ERRO="falha na retenção/prune do repositório"
  duora_log "INFO" "Aplicando política de retenção"
  RESTIC_REPOSITORY="$repo" restic forget \
    --quiet \
    --prune \
    --tag duora \
    --group-by host,tags \
    --keep-within 48h \
    --keep-within-daily 30d
}

main() {
  duora_exigir_comando docker
  duora_exigir_comando restic
  duora_exigir_comando python3
  duora_validar_credenciais_restic

  duora_ping_heartbeat "$DUORA_HEARTBEAT_URL" "/start"

  WORKDIR=$(mktemp -d "${TMPDIR:-/tmp}/duora-backup.XXXXXX")
  chmod 700 "$WORKDIR"

  ULTIMO_ERRO="container PostgreSQL não encontrado"
  local pg_container
  pg_container=$(duora_resolver_pg_container)

  if [[ ! -d "$DUORA_IMAGENS_DIR" ]]; then
    ULTIMO_ERRO="diretório das imagens ausente: ${DUORA_IMAGENS_DIR}"
    exit 1
  fi

  ULTIMO_ERRO="PostgreSQL não respondeu"
  duora_aguardar_postgres "$pg_container" "$DUORA_PG_USER" "$DUORA_PG_DB"

  # Dump em arquivo antes do restic: num pipe, um pg_dump interrompido ainda viraria snapshot.
  ULTIMO_ERRO="falha ao exportar o banco"
  duora_log "INFO" "Exportando o banco"
  local resumo
  resumo=$(duora_exportar_banco "$pg_container" "$DUORA_PG_USER" "$DUORA_PG_DB" "${WORKDIR}/duora.dump")

  ULTIMO_ERRO="falha ao gerar o manifesto"
  gerar_manifesto "$resumo" "${WORKDIR}/manifesto.json"

  enviar_para_repo "$RESTIC_REPOSITORY"
  if [[ -n "$RESTIC_REPOSITORY_EXTERNO" ]]; then
    duora_log "INFO" "Replicando backup para repositório externo"
    enviar_para_repo "$RESTIC_REPOSITORY_EXTERNO"
  fi

  local flyway_v c_conta c_encontro c_conexao c_denuncia
  IFS=';' read -r flyway_v c_conta c_encontro c_conexao c_denuncia <<<"$resumo"

  BACKUP_CONCLUIDO=1
  duora_registrar_log_backup "$DUORA_BACKUP_LOG" "ok" \
    "flyway=${flyway_v} conta=${c_conta} encontro=${c_encontro} conexao=${c_conexao} denuncia=${c_denuncia}"
  duora_ping_heartbeat "$DUORA_HEARTBEAT_URL" ""
  duora_log "INFO" "Backup concluído com sucesso (flyway=${flyway_v})"
}

main "$@"
