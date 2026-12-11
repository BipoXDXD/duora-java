#!/usr/bin/env bash
# Testa infra/backup/{lib,backup,drill}.sh.
# Quando restic e docker existem, executa backup + drill reais com lock pesado;
# se restic faltar localmente, valida sintaxe, erros/env e fluxo completo com mock de restic/docker.
set -euo pipefail

RAIZ=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
BACKUP_SH="${RAIZ}/infra/backup/backup.sh"
DRILL_SH="${RAIZ}/infra/backup/drill.sh"
LIB_SH="${RAIZ}/infra/backup/lib.sh"

WORKDIR=""
HTTP_PID=""
PG_REAL_CID=""
LOCK_ADQUIRIDO=""

cleanup() {
  if [[ -n "$PG_REAL_CID" ]]; then
    docker rm -f "$PG_REAL_CID" >/dev/null 2>&1 || true
  fi
  if [[ -n "$HTTP_PID" ]]; then
    kill "$HTTP_PID" >/dev/null 2>&1 || true
    wait "$HTTP_PID" >/dev/null 2>&1 || true
  fi
  if [[ -n "$WORKDIR" && -d "$WORKDIR" ]]; then
    rm -rf "$WORKDIR"
  fi
  if [[ -n "$LOCK_ADQUIRIDO" && -d "$LOCK_ADQUIRIDO" ]]; then
    rmdir "$LOCK_ADQUIRIDO" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

adquirir_lock_pesado() {
  local candidatos=(
    "/Users/01bipo/Documents/Projetos/Java/Duora/.claude/locks/duora-pesado.lock"
    "${RAIZ}/.claude/locks/duora-pesado.lock"
  )
  local alvo="${DUORA_PESADO_LOCK:-}"
  if [[ -z "$alvo" ]]; then
    local c
    for c in "${candidatos[@]}"; do
      if [[ -d "$(dirname "$c")" ]]; then
        alvo="$c"
        break
      fi
    done
  fi
  if [[ -n "$alvo" ]]; then
    mkdir -p "$(dirname "$alvo")"
    while ! mkdir "$alvo" 2>/dev/null; do
      sleep 2
    done
    LOCK_ADQUIRIDO="$alvo"
  fi
}

iniciar_http_heartbeat() {
  local registro="$1"
  local porta_file="$2"
  python3 - "$registro" "$porta_file" <<'PY' &
import http.server
import sys

registro_path, porta_path = sys.argv[1:3]

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        with open(registro_path, "a", encoding="utf-8") as fh:
            fh.write(f"GET {self.path}\n")
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b"ok")

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length).decode("utf-8", errors="replace") if length > 0 else ""
        with open(registro_path, "a", encoding="utf-8") as fh:
            fh.write(f"POST {self.path} {body}\n")
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b"ok")

    def log_message(self, format, *args):
        return

srv = http.server.HTTPServer(("127.0.0.1", 0), Handler)
with open(porta_path, "w", encoding="utf-8") as fh:
    fh.write(str(srv.server_port))
srv.serve_forever()
PY
  HTTP_PID=$!
  local i=0
  while [[ ! -s "$porta_file" && "$i" -lt 30 ]]; do
    sleep 0.1
    i=$((i + 1))
  done
}

validar_sintaxe_e_erros_env() {
  local hb_url="$1"
  local registro="$2"
  local backup_log="$3"

  bash -n "$LIB_SH" "$BACKUP_SH" "$DRILL_SH"

  # Sem RESTIC_PASSWORD -> deve falhar e notificar /fail
  : > "$registro"
  if env -u RESTIC_PASSWORD -u RESTIC_PASSWORD_FILE -u RESTIC_PASSWORD_COMMAND \
    DUORA_BACKUP_LOG="$backup_log" DUORA_HEARTBEAT_URL="$hb_url" \
    "$BACKUP_SH" 2>/dev/null; then
    echo "backup.sh deveria falhar sem RESTIC_PASSWORD" >&2
    exit 1
  fi
  grep -q '^POST /hb/bkp/fail ' "$registro"

  : > "$registro"
  if env -u RESTIC_PASSWORD -u RESTIC_PASSWORD_FILE -u RESTIC_PASSWORD_COMMAND \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$DRILL_SH" 2>/dev/null; then
    echo "drill.sh deveria falhar sem RESTIC_PASSWORD" >&2
    exit 1
  fi
  grep -q '^POST /hb/bkp/fail ' "$registro"

  if RESTIC_PASSWORD="teste-senha-segura" "$DRILL_SH" --repositorio invalido 2>/dev/null; then
    echo "drill.sh aceitou --repositorio invalido" >&2
    exit 1
  fi
}

exigir_retencao_so_do_duora() {
  local repo="$1"
  local rodadas="$2"
  local snapshots
  snapshots=$(RESTIC_REPOSITORY="$repo" restic snapshots --json)
  python3 - "$snapshots" "$rodadas" <<'PY'
import collections, json, sys
rodadas = int(sys.argv[2])
total = collections.Counter(s["tags"][0] for s in json.loads(sys.argv[1]))
assert total.pop("outro-projeto") == rodadas, "a retenção apagou snapshots de outro projeto"
assert set(total) == {"duora-db", "duora-arquivos"}, total
for tag, quantidade in total.items():
    assert quantidade < rodadas, f"snapshots de {tag} não expiram: {quantidade} de {rodadas}"
PY
}

executar_real_restic_docker() {
  local hb_url="$1"
  local registro="$2"
  local backup_log="$3"
  local imagens_dir="${WORKDIR}/imagens"
  local repo_local="${WORKDIR}/restic-local"
  local repo_ext="${WORKDIR}/restic-externo"

  adquirir_lock_pesado

  mkdir -p "${imagens_dir}/perfil" "$repo_local" "$repo_ext"
  printf 'RIFFWEBPDEMO1' > "${imagens_dir}/perfil/a.webp"
  printf 'RIFFWEBPDEMO2' > "${imagens_dir}/perfil/b.webp"

  PG_REAL_CID=$(docker run -d --network none \
    -e POSTGRES_USER=duora \
    -e POSTGRES_DB=duora \
    -e POSTGRES_HOST_AUTH_METHOD=trust \
    postgres:18)

  local i=0
  while ! docker exec "$PG_REAL_CID" pg_isready -U duora -d duora >/dev/null 2>&1; do
    i=$((i + 1))
    if [[ "$i" -ge 60 ]]; then
      echo "Postgres 18 de teste não ficou pronto" >&2
      exit 1
    fi
    sleep 1
  done

  docker exec -i "$PG_REAL_CID" psql -U duora -d duora -v ON_ERROR_STOP=1 <<'SQL'
CREATE TABLE flyway_schema_history (installed_rank int PRIMARY KEY, version varchar(50), success boolean);
INSERT INTO flyway_schema_history VALUES (1, '142', true);
CREATE TABLE conta (id int PRIMARY KEY);
INSERT INTO conta VALUES (1), (2), (3);
CREATE TABLE encontro (id int PRIMARY KEY);
INSERT INTO encontro VALUES (10), (20);
CREATE TABLE conexao (id int PRIMARY KEY);
INSERT INTO conexao VALUES (100);
CREATE TABLE denuncia (id int PRIMARY KEY);
SQL

  export RESTIC_PASSWORD="duora-teste-restic-senha"
  RESTIC_REPOSITORY="$repo_local" restic init >/dev/null
  RESTIC_REPOSITORY="$repo_ext" restic init >/dev/null

  : > "$registro"
  # O repositório pode ser compartilhado: snapshots alheios não entram na retenção do Duora.
  local rodadas=4
  local repo _copia
  for repo in "$repo_local" "$repo_ext"; do
    for ((_copia = 0; _copia < rodadas; _copia++)); do
      printf 'alheio' | RESTIC_REPOSITORY="$repo" restic backup --quiet --tag outro-projeto --stdin
    done
  done

  # O restic guarda o último de cada hora e também o mais antigo enquanto a cota não enche. Com
  # quatro backups seguidos, ao menos um do meio expira, mesmo que a hora vire no caminho.
  local _rodada
  for ((_rodada = 0; _rodada < rodadas; _rodada++)); do
    DUORA_PG_CONTAINER="$PG_REAL_CID" \
      DUORA_PG_USER="duora" \
      DUORA_PG_DB="duora" \
      DUORA_IMAGENS_DIR="$imagens_dir" \
      RESTIC_REPOSITORY="$repo_local" \
      RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
      DUORA_BACKUP_LOG="$backup_log" \
      DUORA_HEARTBEAT_URL="$hb_url" \
      "$BACKUP_SH"
  done
  exigir_retencao_so_do_duora "$repo_local" "$rodadas"
  exigir_retencao_so_do_duora "$repo_ext" "$rodadas"

  grep -q '^GET /hb/bkp/start$' "$registro"
  grep -q '^GET /hb/bkp$' "$registro"
  grep -q ' ok flyway=142 conta=3 encontro=2 conexao=1 denuncia=0' "$backup_log"

  local drill_json
  drill_json=$(DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_ext" \
    RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$DRILL_SH" --repositorio externo)

  python3 - "$drill_json" <<'PY'
import json, sys
d = json.loads(sys.argv[1])
assert d["ok"] is True, d
assert d["flyway"] == "142", d
assert d["contagens"] == {"conta": 3, "encontro": 2, "conexao": 1, "denuncia": 0}, d
assert d["imagens_verificadas"] == 2, d
PY

  if RESTIC_PASSWORD="senha-errada" RESTIC_REPOSITORY="$repo_local" \
    DUORA_HEARTBEAT_URL="$hb_url" "$DRILL_SH" 2>/dev/null; then
    echo "drill.sh deveria falhar com senha errada" >&2
    exit 1
  fi

  echo "testar-backup-drill.sh: backup + drill reais com restic e postgres:18 passaram"
}

executar_fallback_mock() {
  local hb_url="$1"
  local registro="$2"
  local backup_log="$3"
  local mock_bin="${WORKDIR}/bin"
  local store_dir="${WORKDIR}/mock-restic-store"
  local imagens_dir="${WORKDIR}/imagens"
  local repo_local="${WORKDIR}/repo-local"
  local repo_ext="${WORKDIR}/repo-ext"

  mkdir -p "$mock_bin" "$store_dir" "${imagens_dir}/perfil" "$repo_local" "$repo_ext"
  printf 'RIFFWEBPMOCK1' > "${imagens_dir}/perfil/foto1.webp"
  printf 'RIFFWEBPMOCK2' > "${imagens_dir}/perfil/foto2.webp"

  cat > "${mock_bin}/docker" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
sub="$1"
shift
case "$sub" in
  run)
    printf 'mock-pg-drill-123\n'
    ;;
  rm)
    exit 0
    ;;
  exec)
    [[ "$1" == "-i" ]] && shift
    cid="$1"
    shift
    cmd="$1"
    shift
    case "$cmd" in
      pg_isready)
        exit 0
        ;;
      pg_dump)
        printf 'PGDMP_MOCK_DUMP_DATA\n'
        if [[ -n "${MOCK_PG_DUMP_FALHA:-}" ]]; then
          exit 1
        fi
        ;;
      pg_restore)
        cat >/dev/null
        exit 0
        ;;
      psql)
        sql="${*: -1}"
        if [[ "$sql" == *"flyway_schema_history"* ]]; then
          printf '142\n'
        elif [[ "$sql" == *"FROM conta"* ]]; then
          printf '4\n'
        elif [[ "$sql" == *"FROM encontro"* ]]; then
          printf '2\n'
        elif [[ "$sql" == *"FROM conexao"* ]]; then
          printf '1\n'
        elif [[ "$sql" == *"FROM denuncia"* ]]; then
          printf '0\n'
        fi
        ;;
    esac
    ;;
esac
EOF

  # Imita a CLI do restic 0.16.4, a do Ubuntu 24.04 da VPS: recusa as flags que não conhece.
  cat > "${mock_bin}/restic" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
sub="$1"
shift
repo="${RESTIC_REPOSITORY:?}"
repo_key=$(python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest()[:12])' "$repo")
dest="${MOCK_RESTIC_STORE}/${repo_key}"
mkdir -p "$dest"

case "$sub" in
  backup)
    tag=""
    do_stdin=0
    stdin_name=""
    args=()
    while [[ $# -gt 0 ]]; do
      case "$1" in
        --quiet) shift ;;
        --tag) tag="$2"; shift 2 ;;
        --stdin) do_stdin=1; shift ;;
        --stdin-filename) stdin_name="$2"; shift 2 ;;
        -*) printf 'unknown flag: %s\n' "$1" >&2; exit 1 ;;
        *) args+=("$1"); shift ;;
      esac
    done
    mkdir -p "${dest}/${tag}"
    if [[ "$do_stdin" -eq 1 ]]; then
      cat > "${dest}/${tag}/${stdin_name}"
    else
      for p in "${args[@]}"; do
        if [[ -d "$p" ]]; then
          mkdir -p "${dest}/${tag}/${p#/}"
          cp -R "${p}/." "${dest}/${tag}/${p#/}/"
        elif [[ -f "$p" ]]; then
          cp "$p" "${dest}/${tag}/$(basename "$p")"
        fi
      done
    fi
    ;;
  forget)
    printf '%s\n' "$*" >> "${dest}/forget.args"
    ;;
  restore)
    tag=""
    target=""
    while [[ $# -gt 0 ]]; do
      case "$1" in
        latest|--quiet) shift ;;
        --tag) tag="$2"; shift 2 ;;
        --target) target="$2"; shift 2 ;;
        *) shift ;;
      esac
    done
    cp -R "${dest}/${tag}/." "$target/"
    printf 'restoring snapshot\n'
    ;;
  check)
    printf 'using temporary cache\n'
    ;;
esac
EOF

  chmod +x "${mock_bin}/docker" "${mock_bin}/restic"

  export MOCK_RESTIC_STORE="$store_dir"
  export RESTIC_PASSWORD="duora-mock-restic-senha"

  : > "$registro"
  PATH="${mock_bin}:${PATH}" \
    DUORA_PG_CONTAINER="mock-pg-prod" \
    DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" \
    RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
    DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$BACKUP_SH"

  grep -q '^GET /hb/bkp/start$' "$registro"
  grep -q '^GET /hb/bkp$' "$registro"
  grep -q ' ok flyway=142 conta=4 encontro=2 conexao=1 denuncia=0' "$backup_log"

  # O manifesto muda de caminho a cada execução: sem agrupar só por host e tag, cada snapshot vira
  # um grupo próprio e nunca expira.
  local args_forget
  for args_forget in "$store_dir"/*/forget.args; do
    if ! grep -q -- '--group-by host,tags' "$args_forget"; then
      echo "backup.sh deveria agrupar a retenção por host e tags" >&2
      exit 1
    fi
    if ! grep -q -- '--tag duora-db --tag duora-arquivos' "$args_forget"; then
      echo "backup.sh deveria expirar só os snapshots do Duora" >&2
      exit 1
    fi
  done

  # pg_dump que morre no meio não pode virar snapshot
  local repo_falha="${WORKDIR}/repo-falha"
  if PATH="${mock_bin}:${PATH}" MOCK_PG_DUMP_FALHA=1 \
    DUORA_PG_CONTAINER="mock-pg-prod" \
    DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_falha" \
    DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$BACKUP_SH" 2>/dev/null; then
    echo "backup.sh deveria falhar quando o pg_dump falha" >&2
    exit 1
  fi
  local key_falha
  key_falha=$(python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest()[:12])' "$repo_falha")
  if [[ -e "${store_dir}/${key_falha}/duora-db/duora.dump" ]]; then
    echo "backup.sh gravou snapshot de um dump incompleto" >&2
    exit 1
  fi

  local drill_json
  drill_json=$(PATH="${mock_bin}:${PATH}" \
    DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" \
    RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$DRILL_SH" --repositorio externo)

  python3 - "$drill_json" <<'PY'
import json, sys
d = json.loads(sys.argv[1])
assert d["ok"] is True, d
assert d["repositorio"] == "externo", d
assert d["flyway"] == "142", d
assert d["contagens"] == {"conta": 4, "encontro": 2, "conexao": 1, "denuncia": 0}, d
assert d["imagens_verificadas"] == 2, d
PY

  # Injeção de falha 1: dump vazio no snapshot -> drill deve falhar e enviar /fail
  local key_local
  key_local=$(python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest()[:12])' "$repo_local")
  : > "${store_dir}/${key_local}/duora-db/duora.dump"
  : > "$registro"
  if PATH="${mock_bin}:${PATH}" DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" DUORA_HEARTBEAT_URL="$hb_url" \
    "$DRILL_SH" 2>/dev/null; then
    echo "drill.sh deveria falhar com duora.dump vazio" >&2
    exit 1
  fi
  grep -q '^POST /hb/bkp/fail ' "$registro"

  # Injeção de falha 2: imagem adulterada no snapshot externo -> drill deve falhar
  local key_ext
  key_ext=$(python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest()[:12])' "$repo_ext")
  printf 'ADULTERADA' > "${store_dir}/${key_ext}/duora-arquivos/${imagens_dir#/}/perfil/foto1.webp"
  if PATH="${mock_bin}:${PATH}" DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
    DUORA_HEARTBEAT_URL="$hb_url" "$DRILL_SH" --repositorio externo 2>/dev/null; then
    echo "drill.sh deveria falhar com sha256 divergente" >&2
    exit 1
  fi

  echo "testar-backup-drill.sh: [fallback sem restic] sintaxe, validação de env, manifesto e mocks de backup/drill passaram"
}

main() {
  WORKDIR=$(mktemp -d "${TMPDIR:-/tmp}/duora-test-backup.XXXXXX")
  local registro_http="${WORKDIR}/http.log"
  local porta_file="${WORKDIR}/http.port"
  local backup_log="${WORKDIR}/backup.log"

  iniciar_http_heartbeat "$registro_http" "$porta_file"
  local porta
  porta=$(cat "$porta_file")
  local hb_url="http://127.0.0.1:${porta}/hb/bkp"

  validar_sintaxe_e_erros_env "$hb_url" "$registro_http" "$backup_log"

  if command -v restic >/dev/null 2>&1 && command -v docker >/dev/null 2>&1; then
    executar_real_restic_docker "$hb_url" "$registro_http" "$backup_log"
  else
    executar_fallback_mock "$hb_url" "$registro_http" "$backup_log"
  fi
}

main "$@"
