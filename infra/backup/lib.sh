#!/usr/bin/env bash
# Funções comuns para backup cifrado Restic e drill de restauração do Duora.
# Nunca imprimir segredos ou dados pessoais em logs ou heartbeats.

duora_log() {
  local nivel="$1"
  shift
  printf '%s [%s] %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$nivel" "$*" >&2
}

duora_sha256_arquivo() {
  local arquivo="$1"
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$arquivo" | awk '{print $1}'
  elif command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$arquivo" | awk '{print $1}'
  else
    openssl dgst -sha256 -r "$arquivo" | awk '{print $1}'
  fi
}

duora_exigir_comando() {
  local cmd="$1"
  if ! command -v "$cmd" >/dev/null 2>&1; then
    duora_log "ERRO" "Comando obrigatório ausente: $cmd"
    return 1
  fi
}

duora_ping_heartbeat() {
  local base_url="${1:-}"
  local sufixo="${2:-}"
  local corpo="${3:-}"
  if [[ -z "$base_url" ]]; then
    return 0
  fi
  local url="${base_url%/}${sufixo}"
  if [[ -n "$corpo" ]]; then
    curl -fsS -m 10 --data-raw "$corpo" "$url" >/dev/null 2>&1 || \
      duora_log "AVISO" "Falha ao enviar heartbeat (${sufixo:-ok})"
  else
    curl -fsS -m 10 "$url" >/dev/null 2>&1 || \
      duora_log "AVISO" "Falha ao enviar heartbeat (${sufixo:-ok})"
  fi
}

duora_resolver_pg_container() {
  if [[ -n "${DUORA_PG_CONTAINER:-}" ]]; then
    printf '%s\n' "$DUORA_PG_CONTAINER"
    return 0
  fi
  local encontrado
  encontrado=$(docker ps --filter 'status=running' --format '{{.Names}}' \
    | grep -E 'postgres.*duora|duora.*postgres|postgresql' | head -n 1 || true)
  if [[ -z "$encontrado" ]]; then
    duora_log "ERRO" "DUORA_PG_CONTAINER não definido e nenhum container PostgreSQL em execução foi detectado"
    return 1
  fi
  printf '%s\n' "$encontrado"
}

duora_validar_credenciais_restic() {
  if [[ -z "${RESTIC_PASSWORD:-}" && -z "${RESTIC_PASSWORD_FILE:-}" && -z "${RESTIC_PASSWORD_COMMAND:-}" ]]; then
    duora_log "ERRO" "RESTIC_PASSWORD (ou equivalente) não definido"
    return 1
  fi
}

duora_aguardar_postgres() {
  local container="$1"
  local usuario="$2"
  local banco="$3"
  local tentativa
  for ((tentativa = 0; tentativa < 60; tentativa++)); do
    # Por TCP: o servidor temporário da inicialização da imagem só atende por socket.
    if docker exec "$container" pg_isready -h 127.0.0.1 -U "$usuario" -d "$banco" >/dev/null 2>&1; then
      return 0
    fi
    sleep 1
  done
  return 1
}

DUORA_SQL_RESUMO="SELECT concat_ws(';',
  coalesce((SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1), ''),
  (SELECT count(*) FROM conta),
  (SELECT count(*) FROM encontro),
  (SELECT count(*) FROM conexao),
  (SELECT count(*) FROM denuncia)) AS resumo"

# Imprime flyway;conta;encontro;conexao;denuncia.
duora_resumir_banco() {
  local container="$1"
  local usuario="$2"
  local banco="$3"
  docker exec -i "$container" psql -X -qAt -v ON_ERROR_STOP=1 -U "$usuario" -d "$banco" -c "$DUORA_SQL_RESUMO"
}

# Grava o dump em arquivo_dump e imprime o mesmo resumo de duora_resumir_banco. O pg_dump lê o
# snapshot exportado pela transação que contou: escrita no meio do backup não desencontra os dois.
duora_exportar_banco() {
  local container="$1"
  local usuario="$2"
  local banco="$3"
  local arquivo_dump="$4"
  local avisos="${arquivo_dump}.avisos"
  local status=0
  # O stdout é o dump, então o resumo sai pelo stderr, e só depois de tudo dar certo. O \! não
  # respeita ON_ERROR_STOP nem interpola variáveis: daí o \if e os \setenv.
  docker exec -i "$container" psql -X -qAt -v ON_ERROR_STOP=1 -U "$usuario" -d "$banco" \
    > "$arquivo_dump" 2> "$avisos" <<SQL || status=$?
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT pg_export_snapshot() AS snapshot \gset
${DUORA_SQL_RESUMO} \gset
\setenv PGUSER :USER
\setenv PGDATABASE :DBNAME
\setenv DUORA_SNAPSHOT :snapshot
\! pg_dump -Fc --snapshot="\$DUORA_SNAPSHOT"
\if :SHELL_ERROR
DO 'BEGIN RAISE EXCEPTION ''pg_dump falhou''; END';
\endif
COMMIT;
\warn manifesto;:resumo
SQL
  local resumo
  resumo=$(sed -n 's/^manifesto;//p' "$avisos")
  sed '/^manifesto;/d' "$avisos" >&2
  rm -f "$avisos"
  if [[ "$status" -ne 0 || -z "$resumo" ]]; then
    return 1
  fi
  printf '%s\n' "$resumo"
}

duora_json_escape() {
  python3 -c 'import json, sys; print(json.dumps(sys.stdin.read()))'
}

duora_registrar_log_backup() {
  local arquivo_log="$1"
  local estado="$2"
  local detalhe="$3"
  local dir_log
  dir_log=$(dirname "$arquivo_log")
  mkdir -p "$dir_log"
  printf '%s %s %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$estado" "$detalhe" >> "$arquivo_log"
}
