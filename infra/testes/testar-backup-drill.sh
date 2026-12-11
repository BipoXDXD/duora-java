#!/usr/bin/env bash
# Testa infra/backup/{lib,backup,drill}.sh.
# Sempre valida sintaxe, erros de ambiente e o fluxo completo com mock de restic/docker; quando os
# dois existem de verdade, também executa backup + drill reais com lock pesado.
set -euo pipefail

RAIZ=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
BACKUP_SH="${RAIZ}/infra/backup/backup.sh"
DRILL_SH="${RAIZ}/infra/backup/drill.sh"
LIB_SH="${RAIZ}/infra/backup/lib.sh"
IMAGEM_PG="postgres:18-alpine"

WORKDIR=""
HTTP_PID=""
PG_REAL_CID=""
LOCK_ADQUIRIDO=""

cleanup() {
  if [[ -n "$PG_REAL_CID" ]]; then
    docker rm -f -v "$PG_REAL_CID" >/dev/null 2>&1 || true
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

criar_snapshot_em() {
  local repo="$1"
  local tag="$2"
  local quando="$3"
  printf '%s' "$quando" | RESTIC_REPOSITORY="$repo" restic backup --quiet --tag "$tag" \
    --time "$quando" --stdin --stdin-filename "${quando//[ :]/-}"
}

# Imprime "ha_horas|AAAA-MM-DD HH:MM:SS" na hora local, a mesma que o restic usa em --time.
datas_da_retencao() {
  python3 - <<'PY'
import datetime
agora = datetime.datetime.now().replace(microsecond=0)
casos = [(f"ha {h} h", agora - datetime.timedelta(hours=h)) for h in (0, 1, 13, 47)]
decimo = agora - datetime.timedelta(days=10)
casos += [("decimo dia cedo", decimo.replace(hour=10, minute=0)), ("decimo dia tarde", decimo.replace(hour=15, minute=0))]
casos += [(f"ha {d} dias", agora - datetime.timedelta(days=d)) for d in (29, 31)]
for nome, quando in casos:
    print(f"{nome}|{quando}")
PY
}

exigir_retencao_de_30_dias() {
  local repo="$1"
  shift
  local snapshots
  snapshots=$(RESTIC_REPOSITORY="$repo" restic snapshots --json)
  python3 - "$snapshots" "$@" <<'PY'
import json, sys
restantes = {s["paths"][0].lstrip("/") for s in json.loads(sys.argv[1]) if len(s["paths"]) == 1}
datas = dict(caso.split("|", 1) for caso in sys.argv[2:])
guardados = {nome for nome, quando in datas.items() if quando.translate(str.maketrans(" :", "--")) in restantes}
esperados = {"ha 0 h", "ha 1 h", "ha 13 h", "ha 47 h", "decimo dia tarde", "ha 29 dias", "outro projeto"}
assert guardados == esperados, f"retenção errada: sobrou {sorted(guardados - esperados)}, faltou {sorted(esperados - guardados)}"
PY
}

ids_dos_snapshots() {
  RESTIC_REPOSITORY="$1" restic snapshots --json --tag duora \
    | python3 -c 'import json, sys; print("\n".join(sorted(s["id"] for s in json.load(sys.stdin))))'
}

exigir_um_snapshot_novo() {
  local antes="$1"
  local depois="$2"
  local novos
  novos=$(comm -13 <(printf '%s\n' "$antes") <(printf '%s\n' "$depois") | grep -c . || true)
  if [[ "$novos" -ne 1 ]]; then
    echo "cada execução de backup.sh deveria criar um snapshot; criou ${novos}" >&2
    exit 1
  fi
}

consultar_pg_real() {
  docker exec -i "$PG_REAL_CID" psql -X -qAt -v ON_ERROR_STOP=1 -U duora -d duora -c "$1"
}

# /usr/local/sbin vem antes do pg_dump verdadeiro no PATH da imagem.
trocar_pg_dump() {
  docker exec -i "$PG_REAL_CID" sh -c \
    'mkdir -p /usr/local/sbin && cat > /usr/local/sbin/pg_dump && chmod 755 /usr/local/sbin/pg_dump' <<<"$1"
}

executar_real_com_escrita_concorrente() {
  local imagens_dir="$1"
  local backup_log="$2"
  local repo="${WORKDIR}/restic-concorrente"
  local pg_dump_real
  pg_dump_real=$(docker exec "$PG_REAL_CID" sh -c 'command -v pg_dump')

  export DUORA_PG_CONTAINER="$PG_REAL_CID" DUORA_PG_USER=duora DUORA_PG_DB=duora \
    DUORA_IMAGENS_DIR="$imagens_dir" DUORA_BACKUP_LOG="$backup_log" \
    DUORA_DRILL_IMAGEM_PG="$IMAGEM_PG" RESTIC_REPOSITORY="$repo"
  restic init >/dev/null

  if DUORA_IMAGENS_DIR="${WORKDIR}/nao-existe" "$BACKUP_SH" 2>/dev/null; then
    echo "backup.sh deveria falhar sem o diretório das imagens" >&2
    exit 1
  fi
  trocar_pg_dump $'#!/bin/sh\nprintf PGDMP\nexit 1'
  if "$BACKUP_SH" 2>/dev/null; then
    echo "backup.sh deveria falhar quando o pg_dump real morre no meio" >&2
    exit 1
  fi
  if [[ -n "$(ids_dos_snapshots "$repo")" ]]; then
    echo "backup.sh criou snapshot numa execução que falhou" >&2
    exit 1
  fi

  # A espera alarga a janela entre a contagem e o dump; sem ela o defeito só apareceria às vezes.
  trocar_pg_dump "#!/bin/sh
sleep 1
exec ${pg_dump_real} \"\$@\""
  docker exec -d "$PG_REAL_CID" sh -c \
    "echo 'INSERT INTO conta SELECT max(id) + 1 FROM conta \\watch 0.05' | psql -X -q -U duora -d duora"

  local contas_antes contas_depois antes rodada resultado
  contas_antes=$(consultar_pg_real "SELECT count(*) FROM conta")
  for rodada in 1 2 3; do
    antes=$(ids_dos_snapshots "$repo")
    "$BACKUP_SH"
    exigir_um_snapshot_novo "$antes" "$(ids_dos_snapshots "$repo")"
    if ! resultado=$("$DRILL_SH") || [[ "$resultado" != *'"ok":true'* ]]; then
      echo "drill.sh reprovou o backup ${rodada} feito durante escritas" >&2
      exit 1
    fi
  done
  contas_depois=$(consultar_pg_real "SELECT count(*) FROM conta")
  if [[ "$contas_depois" -le "$contas_antes" ]]; then
    echo "a escrita concorrente parou: o teste não provou nada" >&2
    exit 1
  fi
  unset "${!DUORA_@}" RESTIC_REPOSITORY
}

executar_real_restic_docker() {
  local hb_url="$1"
  local registro="$2"
  local backup_log="$3"
  local imagens_dir="${WORKDIR}/imagens-reais"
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
    "$IMAGEM_PG")

  local i=0
  while ! docker exec "$PG_REAL_CID" pg_isready -h 127.0.0.1 -U duora -d duora >/dev/null 2>&1; do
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
  local datas=()
  mapfile -t datas < <(datas_da_retencao)
  local repo caso
  for repo in "$repo_local" "$repo_ext"; do
    for caso in "${datas[@]}"; do
      criar_snapshot_em "$repo" duora "${caso#*|}"
    done
    criar_snapshot_em "$repo" outro-projeto "2020-01-01 00:00:00"
  done

  DUORA_PG_CONTAINER="$PG_REAL_CID" \
    DUORA_PG_USER="duora" \
    DUORA_PG_DB="duora" \
    DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" \
    RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
    DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$BACKUP_SH"
  for repo in "$repo_local" "$repo_ext"; do
    exigir_retencao_de_30_dias "$repo" "${datas[@]}" "outro projeto|2020-01-01 00:00:00"
  done

  grep -q '^GET /hb/bkp/start$' "$registro"
  grep -q '^GET /hb/bkp$' "$registro"
  grep -q ' ok flyway=142 conta=3 encontro=2 conexao=1 denuncia=0' "$backup_log"

  local drill_json
  drill_json=$(DUORA_IMAGENS_DIR="$imagens_dir" \
    DUORA_DRILL_IMAGEM_PG="$IMAGEM_PG" \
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

  executar_real_com_escrita_concorrente "$imagens_dir" "$backup_log"

  echo "testar-backup-drill.sh: backup + drill reais com restic e ${IMAGEM_PG} passaram"
}

envelhecer_manifesto() {
  python3 - "$1" "$2" <<'PY'
import datetime, json, pathlib, sys
quando = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=int(sys.argv[2]))
for arquivo in pathlib.Path(sys.argv[1]).glob("*/duora/manifesto.json"):
    manifesto = json.loads(arquivo.read_text())
    manifesto["gerado_em"] = quando.strftime("%Y-%m-%dT%H:%M:%SZ")
    arquivo.write_text(json.dumps(manifesto))
PY
}

executar_com_mock() {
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
    printf 'run %s\n' "$*" >> "$MOCK_DOCKER_LOG"
    printf 'mock-pg-drill-123\n'
    ;;
  rm)
    printf 'rm %s\n' "$*" >> "$MOCK_DOCKER_LOG"
    ;;
  exec)
    [[ "$1" == "-i" ]] && shift
    cid="$1"
    shift
    cmd="$1"
    shift
    case "$cmd" in
      pg_isready)
        if [[ -n "${MOCK_PG_SO_SOCKET:-}" && " $* " == *" -h "* ]]; then
          exit 1
        fi
        if [[ -n "${MOCK_PG_SUBINDO:-}" && ! -e "$MOCK_PG_SUBINDO" ]]; then
          : > "$MOCK_PG_SUBINDO"
          exit 1
        fi
        ;;
      pg_restore)
        printf 'pg_restore\n' >> "$MOCK_DOCKER_LOG"
        cat >/dev/null
        exit 0
        ;;
      psql)
        if [[ " $* " == *" -c "* ]]; then
          printf '142;4;2;1;0\n'
          exit 0
        fi
        cat >/dev/null
        if [[ -n "${MOCK_PG_SUBINDO:-}" && ! -e "$MOCK_PG_SUBINDO" ]]; then
          printf 'FATAL:  the database system is starting up\n' >&2
          exit 2
        fi
        printf 'PGDMP_MOCK_DUMP_DATA\n'
        if [[ -n "${MOCK_PG_DUMP_FALHA:-}" ]]; then
          exit 3
        fi
        printf 'manifesto;142;4;2;1;0\n' >&2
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
    args=()
    while [[ $# -gt 0 ]]; do
      case "$1" in
        --quiet) shift ;;
        --tag) tag="$2"; shift 2 ;;
        -*) printf 'unknown flag: %s\n' "$1" >&2; exit 1 ;;
        *) args+=("$1"); shift ;;
      esac
    done
    mkdir -p "${dest}/${tag}"
    printf 'backup\n' >> "${dest}/backup.args"
    for p in "${args[@]}"; do
      if [[ -d "$p" ]]; then
        mkdir -p "${dest}/${tag}/${p#/}"
        cp -R "${p}/." "${dest}/${tag}/${p#/}/"
      elif [[ -f "$p" ]]; then
        cp "$p" "${dest}/${tag}/$(basename "$p")"
      fi
    done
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
  export MOCK_DOCKER_LOG="${WORKDIR}/mock-docker.log"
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
    if ! grep -q -- '--tag duora ' "$args_forget"; then
      echo "backup.sh deveria expirar só os snapshots do Duora" >&2
      exit 1
    fi
    if [[ "$(grep -c . "${args_forget%/*}/backup.args")" -ne 1 ]]; then
      echo "backup.sh deveria criar um snapshot por execução" >&2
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
  if [[ -e "${store_dir}/${key_falha}/duora/duora.dump" ]]; then
    echo "backup.sh gravou snapshot de um dump incompleto" >&2
    exit 1
  fi

  # Depois de um reinício da VPS, o timer atrasado dispara com o Postgres ainda subindo.
  if ! PATH="${mock_bin}:${PATH}" MOCK_PG_SUBINDO="${WORKDIR}/pg-subiu" \
    DUORA_PG_CONTAINER="mock-pg-prod" \
    DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="${WORKDIR}/repo-reinicio" \
    DUORA_BACKUP_LOG="$backup_log" \
    "$BACKUP_SH" 2>/dev/null; then
    echo "backup.sh deveria esperar o Postgres terminar de subir" >&2
    exit 1
  fi

  local repo_sem_imagens="${WORKDIR}/repo-sem-imagens"
  if PATH="${mock_bin}:${PATH}" \
    DUORA_PG_CONTAINER="mock-pg-prod" \
    DUORA_IMAGENS_DIR="${WORKDIR}/nao-existe" \
    RESTIC_REPOSITORY="$repo_sem_imagens" \
    DUORA_BACKUP_LOG="$backup_log" \
    "$BACKUP_SH" 2>/dev/null; then
    echo "backup.sh deveria falhar sem o diretório das imagens" >&2
    exit 1
  fi
  grep -q ' fail diretório das imagens ausente' "$backup_log"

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

  # O volume anônimo do Postgres descartável guarda uma cópia dos dados das pessoas.
  if ! grep -q '^rm .*-v' "$MOCK_DOCKER_LOG"; then
    echo "drill.sh deveria apagar o volume do Postgres descartável" >&2
    exit 1
  fi

  # Sem --rm, um reinício da VPS no meio do teste deixaria o contêiner e o volume no disco.
  if ! grep -q '^run .*--rm' "$MOCK_DOCKER_LOG"; then
    echo "drill.sh deveria subir o Postgres descartável com --rm" >&2
    exit 1
  fi

  envelhecer_manifesto "$store_dir" 7
  PATH="${mock_bin}:${PATH}" DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" "$DRILL_SH" >/dev/null
  envelhecer_manifesto "$store_dir" 9
  : > "$registro"
  if PATH="${mock_bin}:${PATH}" DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" DUORA_HEARTBEAT_URL="$hb_url" \
    "$DRILL_SH" 2> "${WORKDIR}/drill.err"; then
    echo "drill.sh deveria reprovar um backup de 9 horas atrás" >&2
    exit 1
  fi
  grep -q 'ERRO.*backup mais novo tem 9 h' "${WORKDIR}/drill.err"
  grep -q '^POST /hb/bkp/fail backup mais novo tem ' "$registro"
  envelhecer_manifesto "$store_dir" 0

  # O servidor temporário da inicialização da imagem só atende por socket.
  local sem_espera="${WORKDIR}/sem-espera"
  mkdir -p "$sem_espera"
  printf '#!/bin/sh\n' > "${sem_espera}/sleep"
  chmod +x "${sem_espera}/sleep"
  : > "$MOCK_DOCKER_LOG"
  if PATH="${sem_espera}:${mock_bin}:${PATH}" MOCK_PG_SO_SOCKET=1 \
    DUORA_IMAGENS_DIR="$imagens_dir" RESTIC_REPOSITORY="$repo_local" \
    "$DRILL_SH" 2>/dev/null; then
    echo "drill.sh deveria esperar o Postgres atender por TCP" >&2
    exit 1
  fi
  if grep -q '^pg_restore' "$MOCK_DOCKER_LOG"; then
    echo "drill.sh restaurou no servidor temporário da inicialização" >&2
    exit 1
  fi

  # Injeção de falha 1: dump vazio no snapshot -> drill deve falhar e enviar /fail
  local key_local
  key_local=$(python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest()[:12])' "$repo_local")
  : > "${store_dir}/${key_local}/duora/duora.dump"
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
  printf 'ADULTERADA' > "${store_dir}/${key_ext}/duora/${imagens_dir#/}/perfil/foto1.webp"
  if PATH="${mock_bin}:${PATH}" DUORA_IMAGENS_DIR="$imagens_dir" \
    RESTIC_REPOSITORY="$repo_local" RESTIC_REPOSITORY_EXTERNO="$repo_ext" \
    DUORA_HEARTBEAT_URL="$hb_url" "$DRILL_SH" --repositorio externo 2>/dev/null; then
    echo "drill.sh deveria falhar com sha256 divergente" >&2
    exit 1
  fi

  echo "testar-backup-drill.sh: sintaxe, validação de env, manifesto e mocks de backup/drill passaram"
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

  executar_com_mock "$hb_url" "$registro_http" "$backup_log"
  if command -v restic >/dev/null 2>&1 && command -v docker >/dev/null 2>&1; then
    executar_real_restic_docker "$hb_url" "$registro_http" "$backup_log"
  else
    echo "testar-backup-drill.sh: sem restic nesta máquina; a parte real ficou de fora"
  fi
  echo "testar-backup-drill.sh: todos os cenários passaram"
}

main "$@"
