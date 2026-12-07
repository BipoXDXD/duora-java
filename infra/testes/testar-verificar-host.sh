#!/usr/bin/env bash
# Testa infra/host/verificar-host.sh e infra/bin/montar-coturn com mocks no PATH e servidor HTTP local.
set -euo pipefail

RAIZ=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
VERIFICAR="${RAIZ}/infra/host/verificar-host.sh"
MONTAR_COTURN="${RAIZ}/infra/bin/montar-coturn"

WORKDIR=""
HTTP_PID=""

cleanup() {
  if [[ -n "$HTTP_PID" ]]; then
    kill "$HTTP_PID" >/dev/null 2>&1 || true
    wait "$HTTP_PID" >/dev/null 2>&1 || true
  fi
  if [[ -n "$WORKDIR" && -d "$WORKDIR" ]]; then
    rm -rf "$WORKDIR"
  fi
}
trap cleanup EXIT

iniciar_servidor_http() {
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

gerar_mocks() {
  local mock_bin="$1"
  mkdir -p "$mock_bin"

  cat > "${mock_bin}/df" <<'EOF'
#!/usr/bin/env bash
uso="${MOCK_DF_USO:-42}"
echo "Filesystem 1024-blocks Used Available Capacity Mounted on"
echo "/dev/sda1 1000000 ${uso}0000 500000 ${uso}% ${@: -1}"
EOF

  cat > "${mock_bin}/docker" <<'EOF'
#!/usr/bin/env bash
if [[ "${MOCK_DOCKER_FALHA:-0}" == "1" ]]; then
  printf 'duora-app\texited\tExited (1) 2 minutes ago\n'
  printf 'duora-postgres\trunning\tUp 2 hours (healthy)\n'
elif [[ "${MOCK_DOCKER_UNHEALTHY:-0}" == "1" ]]; then
  printf 'duora-app\trunning\tUp 2 hours (unhealthy)\n'
  printf 'duora-postgres\trunning\tUp 2 hours (healthy)\n'
else
  printf 'duora-app\trunning\tUp 2 hours (healthy)\n'
  printf 'duora-postgres\trunning\tUp 2 hours (healthy)\n'
fi
EOF

  cat > "${mock_bin}/openssl" <<'EOF'
#!/usr/bin/env bash
if [[ "${1:-}" == "s_client" ]]; then
  echo "-----BEGIN CERTIFICATE-----"
  echo "-----END CERTIFICATE-----"
  exit 0
fi
if [[ "${1:-}" == "x509" ]]; then
  dias="${MOCK_CERT_DIAS:-60}"
  python3 - "$dias" <<'PY'
import datetime
import sys

dias = int(sys.argv[1])
alvo = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=dias, hours=2)
print("notAfter=" + alvo.strftime("%b %d %H:%M:%S %Y GMT"))
PY
  exit 0
fi
exec /usr/bin/openssl "$@"
EOF

  chmod +x "${mock_bin}/df" "${mock_bin}/docker" "${mock_bin}/openssl"
}

main() {
  WORKDIR=$(mktemp -d "${TMPDIR:-/tmp}/duora-test-host.XXXXXX")
  local mock_bin="${WORKDIR}/bin"
  local registro_http="${WORKDIR}/http.log"
  local porta_file="${WORKDIR}/http.port"
  local backup_log="${WORKDIR}/backup.log"

  gerar_mocks "$mock_bin"
  iniciar_servidor_http "$registro_http" "$porta_file"
  local porta
  porta=$(cat "$porta_file")
  local hb_url="http://127.0.0.1:${porta}/hb/host"

  local ts_recente ts_antigo
  ts_recente=$(python3 -c 'import datetime; print((datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=1)).strftime("%Y-%m-%dT%H:%M:%SZ"))')
  ts_antigo=$(python3 -c 'import datetime; print((datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=8)).strftime("%Y-%m-%dT%H:%M:%SZ"))')

  printf '%s ok flyway=142 conta=10\n' "$ts_recente" > "$backup_log"

  # 1. Tudo saudável -> exit 0 e ping de sucesso
  PATH="${mock_bin}:${PATH}" \
    DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" \
    "$VERIFICAR" >/dev/null
  grep -q '^GET /hb/host$' "$registro_http"

  # 2. Disco acima de 80% -> exit != 0 e ping /fail com razão "disco"
  : > "$registro_http"
  local stderr_disco="${WORKDIR}/disco.err"
  if PATH="${mock_bin}:${PATH}" MOCK_DF_USO=81 DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" "$VERIFICAR" 2>"$stderr_disco"; then
    echo "Esperava falha com disco em 81%" >&2
    exit 1
  fi
  grep -q 'disco' "$stderr_disco"
  grep -q '^POST /hb/host/fail .*disco' "$registro_http"

  # 3. Container parado -> exit != 0 e razão "containers"
  : > "$registro_http"
  local stderr_docker="${WORKDIR}/docker.err"
  if PATH="${mock_bin}:${PATH}" MOCK_DOCKER_FALHA=1 DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" "$VERIFICAR" 2>"$stderr_docker"; then
    echo "Esperava falha com container parado" >&2
    exit 1
  fi
  grep -q 'containers' "$stderr_docker"
  grep -q '^POST /hb/host/fail .*containers' "$registro_http"

  # 4. Container unhealthy -> exit != 0
  if PATH="${mock_bin}:${PATH}" MOCK_DOCKER_UNHEALTHY=1 DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" "$VERIFICAR" 2>/dev/null; then
    echo "Esperava falha com container unhealthy" >&2
    exit 1
  fi

  # 5. Certificado vencendo em menos de 14 dias -> exit != 0 e razão "certificado"
  : > "$registro_http"
  local stderr_cert="${WORKDIR}/cert.err"
  if PATH="${mock_bin}:${PATH}" MOCK_CERT_DIAS=10 DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" "$VERIFICAR" 2>"$stderr_cert"; then
    echo "Esperava falha com certificado vencendo em 10 dias" >&2
    exit 1
  fi
  grep -q 'certificado' "$stderr_cert"

  # 6. Backup com mais de 7 horas -> exit != 0 e razão "backup"
  printf '%s ok flyway=142 conta=10\n' "$ts_antigo" > "$backup_log"
  local stderr_bkp="${WORKDIR}/bkp.err"
  if PATH="${mock_bin}:${PATH}" DUORA_BACKUP_LOG="$backup_log" \
    DUORA_HEARTBEAT_URL="$hb_url" "$VERIFICAR" 2>"$stderr_bkp"; then
    echo "Esperava falha com backup antigo" >&2
    exit 1
  fi
  grep -q 'backup' "$stderr_bkp"

  # 7. montar-coturn gera arquivo 0600 endurecido e rejeita segredo curto
  local coturn_out="${WORKDIR}/turnserver.conf"
  local segredo_valido="segredo-coturn-muito-forte-com-mais-de-32-caracteres-123456"
  DUORA_DOMINIO="meetduora.com" DUORA_TURN_SEGREDO="$segredo_valido" \
    "$MONTAR_COTURN" --saida "$coturn_out" >/dev/null
  local modo
  modo=$(python3 -c 'import os, stat, sys; print(oct(stat.S_IMODE(os.stat(sys.argv[1]).st_mode)))' "$coturn_out")
  if [[ "$modo" != "0o600" ]]; then
    echo "Permissão esperada 0o600, obtida: $modo" >&2
    exit 1
  fi
  grep -q "realm=meetduora.com" "$coturn_out"
  grep -q "static-auth-secret=${segredo_valido}" "$coturn_out"
  grep -q "denied-peer-ip=100.64.0.0-100.127.255.255" "$coturn_out"

  if DUORA_DOMINIO="meetduora.com" DUORA_TURN_SEGREDO="curto" \
    "$MONTAR_COTURN" --saida "$coturn_out" 2>/dev/null; then
    echo "montar-coturn aceitou segredo menor que 32 caracteres" >&2
    exit 1
  fi

  echo "testar-verificar-host.sh: todos os cenários passaram"
}

main "$@"
