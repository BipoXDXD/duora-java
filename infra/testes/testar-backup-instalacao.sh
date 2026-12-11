#!/usr/bin/env bash
# Testa infra/backup/{instalar,executar}.sh, avisar-falha.py e as unidades do systemd, sem tocar no
# sistema: tudo vai para um DUORA_RAIZ temporário, com restic e systemctl falsos.
set -euo pipefail

RAIZ_REPO=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
BACKUP_DIR="${RAIZ_REPO}/infra/backup"
CHAVE_FALSA="chave-b2-que-nao-pode-vazar"
TOKEN_FALSO="xoxb-token-que-nao-pode-vazar"

WORKDIR=$(mktemp -d "${TMPDIR:-/tmp}/duora-test-instalacao.XXXXXX")
SLACK_PID=""

cleanup() {
  if [[ -n "$SLACK_PID" ]]; then
    kill "$SLACK_PID" >/dev/null 2>&1 || true
    wait "$SLACK_PID" >/dev/null 2>&1 || true
  fi
  rm -rf "$WORKDIR"
}
trap cleanup EXIT

falhar() {
  echo "testar-backup-instalacao.sh: $*" >&2
  exit 1
}

criar_comandos_falsos() {
  local bin="$1"
  mkdir -p "$bin"
  cat > "${bin}/restic" <<'SH'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$MOCK_LOG"
printf '%s\n' "$RESTIC_REPOSITORY" >> "${MOCK_LOG}.repo"
[[ -n "$AWS_SECRET_ACCESS_KEY" && -s "$RESTIC_PASSWORD_FILE" ]]
case "$1" in
  cat)
    if [[ -n "${MOCK_RESTIC_ERRO:-}" ]]; then
      printf '%s\nIs there a repository at the following location?\n' "$MOCK_RESTIC_ERRO" >&2
      exit 1
    fi
    if [[ ! -e "$MOCK_REPO" ]]; then
      printf 'Fatal: unable to open config file: Stat: The specified key does not exist.\n' >&2
      printf 'Is there a repository at the following location?\n' >&2
      exit 1
    fi
    if ! cmp -s "$MOCK_REPO" "$RESTIC_PASSWORD_FILE"; then
      printf 'Fatal: wrong password or no key found\n' >&2
      exit 1
    fi
    ;;
  init)
    cp "$RESTIC_PASSWORD_FILE" "$MOCK_REPO"
    ;;
  unlock)
    [[ -z "${MOCK_RESTIC_ERRO:-}" ]]
    ;;
esac
SH
  cat > "${bin}/systemctl" <<'SH'
#!/usr/bin/env bash
printf 'systemctl %s\n' "$*" >> "$MOCK_LOG"
SH
  # O macOS não tem estes dois.
  command -v timeout >/dev/null 2>&1 || printf '#!/bin/sh\nshift\nexec "$@"\n' > "${bin}/timeout"
  command -v flock >/dev/null 2>&1 || printf '#!/bin/sh\n' > "${bin}/flock"
  command -v docker >/dev/null 2>&1 || printf '#!/bin/sh\n' > "${bin}/docker"
  chmod +x "$bin"/*
}

# Cada cenário tem a sua raiz, o seu registro de chamadas e o seu repositório falso.
preparar_cenario() {
  CENARIO="${WORKDIR}/$1"
  RAIZ="${CENARIO}/raiz"
  export MOCK_LOG="${CENARIO}/chamadas.log" MOCK_REPO="${CENARIO}/repo"
  mkdir -p "${RAIZ}/etc/vps-backup"
  : > "$MOCK_LOG"
  cat > "${RAIZ}/etc/vps-backup/restic.env" <<ENV
RESTIC_REPOSITORY=s3:https://s3.exemplo.com/balde/restic/
AWS_ACCESS_KEY_ID=id-falso
AWS_SECRET_ACCESS_KEY=${CHAVE_FALSA}
RESTIC_PASSWORD_FILE=/etc/vps-backup/senha-geral
RESTIC_CACHE_DIR=/var/cache/restic
ENV
}

instalar() {
  PATH="${WORKDIR}/bin:${PATH}" DUORA_RAIZ="$RAIZ" "${BACKUP_DIR}/instalar.sh" >> "${CENARIO}/saida" 2>&1
}

modo() {
  python3 -c 'import os, sys; print(oct(os.stat(sys.argv[1]).st_mode & 0o777)[2:])' "$1"
}

testar_instalacao() {
  preparar_cenario instala
  instalar || { cat "${CENARIO}/saida" >&2; falhar "instalar.sh falhou"; }

  local conf="${RAIZ}/etc/duora/backup"
  local arquivo
  for arquivo in backup.env senha; do
    [[ "$(modo "${conf}/${arquivo}")" == 600 ]] || falhar "${arquivo} deveria ter modo 0600"
  done
  [[ "$(modo "$conf")" == 700 ]] || falhar "o diretório de configuração deveria ter modo 0700"
  [[ "$(modo "${RAIZ}/var/cache/duora-restic")" == 700 ]] || falhar "o cache deveria ter modo 0700"
  for arquivo in backup.sh drill.sh executar.sh avisar-falha.py; do
    [[ -x "${RAIZ}/opt/duora/backup/${arquivo}" ]] || falhar "${arquivo} não foi instalado"
  done
  [[ -f "${RAIZ}/opt/duora/backup/lib.sh" ]] || falhar "lib.sh não foi instalado"
  for arquivo in duora-backup.{service,timer} duora-teste-restauracao.{service,timer} duora-aviso-de-falha@.service; do
    [[ -f "${RAIZ}/etc/systemd/system/${arquivo}" ]] || falhar "${arquivo} não foi instalada"
  done
  diff - "${conf}/backup.env" <<'ENV' || falhar "backup.env diferente do esperado"
RESTIC_REPOSITORY=s3:https://s3.exemplo.com/balde/restic-duora
RESTIC_PASSWORD_FILE=/etc/duora/backup/senha
RESTIC_CACHE_DIR=/var/cache/duora-restic
DUORA_PG_CONTAINER=zmskubp2tem2qbbdwzxgomdx
DUORA_PG_USER=postgres
DUORA_PG_DB=duora
DUORA_IMAGENS_DIR=/var/lib/docker/volumes/kdzrkasgghw5cnii0wudxwac-imagens/_data
DUORA_DRILL_IMAGEM_PG=postgres:18-alpine
ENV

  local senha
  senha=$(<"${conf}/senha")
  [[ "${#senha}" -ge 43 ]] || falhar "senha curta: ${#senha} caracteres"
  [[ "$(grep -c '^init' "$MOCK_LOG")" -eq 1 ]] || falhar "restic init deveria rodar uma vez"
  [[ "$(sort -u "${MOCK_LOG}.repo")" == s3:https://s3.exemplo.com/balde/restic-duora ]] \
    || falhar "o instalador tocou em outro repositório"
  grep -q '^systemctl enable duora-backup.timer duora-teste-restauracao.timer$' "$MOCK_LOG" \
    || falhar "os dois timers deveriam ser habilitados"

  instalar || falhar "a segunda execução falhou"
  [[ "$(<"${conf}/senha")" == "$senha" ]] || falhar "a segunda execução trocou a senha"
  [[ "$(grep -c '^init' "$MOCK_LOG")" -eq 1 ]] || falhar "a segunda execução recriou o repositório"
  local segredo
  for segredo in "$senha" "$CHAVE_FALSA"; do
    if grep -qF -- "$segredo" "${CENARIO}/saida" "$MOCK_LOG"; then
      falhar "segredo na saída ou nos argumentos"
    fi
  done
}

testar_recusas() {
  preparar_cenario sem-geral
  sed '/^RESTIC_REPOSITORY=/d' "${RAIZ}/etc/vps-backup/restic.env" > "${CENARIO}/env"
  mv "${CENARIO}/env" "${RAIZ}/etc/vps-backup/restic.env"
  if instalar; then falhar "deveria recusar sem RESTIC_REPOSITORY geral"; fi
  rm "${RAIZ}/etc/vps-backup/restic.env"
  if instalar; then falhar "deveria recusar sem o restic.env geral"; fi
  [[ -z "$(find "$RAIZ" -type f)" && ! -e "${RAIZ}/etc/duora" && ! -s "$MOCK_LOG" ]] \
    || falhar "criou algo sem o repositório geral"

  # O restic faz a mesma pergunta ("Is there a repository…?") para chave recusada e rede fora.
  preparar_cenario erro-de-rede
  if MOCK_RESTIC_ERRO="Fatal: unable to open config file: Stat: Access Denied." instalar; then
    falhar "deveria abortar quando não consegue ler o repositório"
  fi
  exigir_abortado_sem_senha

  preparar_cenario senha-perdida
  printf 'senha de antes' > "$MOCK_REPO"
  if instalar; then falhar "deveria abortar quando o repositório tem outra senha"; fi
  exigir_abortado_sem_senha
}

exigir_abortado_sem_senha() {
  if grep -q '^init\|^systemctl' "$MOCK_LOG"; then
    falhar "criou repositório ou ligou timer depois de um erro"
  fi
  [[ -z "$(find "${RAIZ}/etc/duora" -name 'senha*')" ]] || falhar "deixou uma senha que não abre nada"
}

testar_executar() {
  local dir="${WORKDIR}/executar"
  mkdir -p "$dir"
  cp "${BACKUP_DIR}/executar.sh" "${BACKUP_DIR}/lib.sh" "$dir/"
  local script
  for script in backup drill; do
    printf '#!/bin/sh\necho "%s inicio" >> "%s/ordem"\nsleep 1\necho "%s fim" >> "%s/ordem"\n' \
      "$script" "$dir" "$script" "$dir" > "${dir}/${script}.sh"
    chmod +x "${dir}/${script}.sh"
  done
  export DUORA_BACKUP_TRAVA="${dir}/trava"
  preparar_cenario executar-restic
  export RESTIC_REPOSITORY=repositorio-falso AWS_SECRET_ACCESS_KEY="$CHAVE_FALSA" RESTIC_PASSWORD_FILE="${BASH_SOURCE[0]}"

  if PATH="${WORKDIR}/bin:${PATH}" "${dir}/executar.sh" outra-coisa 2>/dev/null; then
    falhar "executar.sh aceitou uma ação desconhecida"
  fi
  PATH="${WORKDIR}/bin:${PATH}" "${dir}/executar.sh" teste &
  local primeiro=$!
  # Sem flock de verdade não há o que provar sobre a ordem.
  if [[ -x "${WORKDIR}/bin/flock" ]]; then
    wait "$primeiro"
  fi
  PATH="${WORKDIR}/bin:${PATH}" "${dir}/executar.sh" backup
  wait "$primeiro" || falhar "executar.sh teste falhou"
  local ordem
  ordem=$(paste -s -d, "${dir}/ordem")
  case "$ordem" in
    "drill inicio,drill fim,backup inicio,backup fim" | "backup inicio,backup fim,drill inicio,drill fim") ;;
    *) falhar "backup e teste rodaram juntos: ${ordem}" ;;
  esac

  [[ "$(grep -c '^unlock' "$MOCK_LOG")" -eq 2 ]] || falhar "cada execução deveria soltar as travas velhas do restic"
  if grep -q -- '--remove-all' "$MOCK_LOG"; then falhar "unlock não pode soltar trava em uso"; fi
  MOCK_RESTIC_ERRO="sem rede" PATH="${WORKDIR}/bin:${PATH}" "${dir}/executar.sh" backup 2>/dev/null \
    || falhar "uma falha no unlock não pode impedir o backup"
  unset RESTIC_REPOSITORY AWS_SECRET_ACCESS_KEY RESTIC_PASSWORD_FILE
}

iniciar_slack_falso() {
  python3 - "$1" "$2" <<'PY' &
import http.server, json, os, sys
porta, registro = sys.argv[1:3]

class Slack(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        corpo = self.rfile.read(int(self.headers["Content-Length"])).decode()
        with open(registro, "w", encoding="utf-8") as fh:
            json.dump({"autorizacao": self.headers["Authorization"], "corpo": json.loads(corpo)}, fh)
        aceito = self.path == "/aceita"
        self.send_response(200)
        self.end_headers()
        self.wfile.write(json.dumps({"ok": aceito} if aceito else {"ok": False, "error": "channel_not_found"}).encode())

    def log_message(self, *args):
        return

srv = http.server.HTTPServer(("127.0.0.1", 0), Slack)
with open(porta + ".tmp", "w", encoding="utf-8") as fh:
    fh.write(str(srv.server_port))
os.rename(porta + ".tmp", porta)
srv.serve_forever()
PY
  SLACK_PID=$!
  local i
  for ((i = 0; i < 50; i++)); do
    [[ -s "$1" ]] && return 0
    sleep 0.1
  done
  falhar "o Slack falso não subiu"
}

avisar() {
  SLACK_BOT_TOKEN="$TOKEN_FALSO" SLACK_CHANNEL=C0TESTE SLACK_API="$1" \
    python3 "${BACKUP_DIR}/avisar-falha.py" duora-backup.service > "${WORKDIR}/aviso.saida" 2>&1
}

testar_aviso() {
  local registro="${WORKDIR}/slack.json"
  iniciar_slack_falso "${WORKDIR}/slack.porta" "$registro"
  local url
  url="http://127.0.0.1:$(<"${WORKDIR}/slack.porta")"

  avisar "${url}/aceita" || falhar "avisar-falha.py falhou com o Slack aceitando"
  python3 - "$registro" "$TOKEN_FALSO" <<'PY'
import json, sys
pedido = json.load(open(sys.argv[1], encoding="utf-8"))
assert pedido["autorizacao"] == f"Bearer {sys.argv[2]}"
assert pedido["corpo"]["channel"] == "C0TESTE"
texto = pedido["corpo"]["text"]
assert "duora-backup.service" in texto and "journalctl -u duora-backup.service" in texto, texto
assert "\n" not in texto, texto
PY

  SLACK_BOT_TOKEN="$TOKEN_FALSO" SLACK_CHANNEL=C0TESTE SLACK_API="${url}/aceita" \
    python3 "${BACKUP_DIR}/avisar-falha.py" TESTE || falhar "o aviso de teste falhou"
  grep -q 'Nada falhou' "$registro" || falhar "o aviso de teste deveria dizer que nada falhou"

  if avisar "${url}/recusa"; then falhar "avisar-falha.py deveria sair com erro quando o Slack recusa"; fi
  grep -q 'channel_not_found' "${WORKDIR}/aviso.saida" || falhar "o motivo da recusa não apareceu"
  if grep -qF "$TOKEN_FALSO" "${WORKDIR}/aviso.saida"; then falhar "o token apareceu na saída"; fi
  if avisar "http://127.0.0.1:1/"; then falhar "avisar-falha.py deveria sair com erro sem rede"; fi
  if grep -qF "$TOKEN_FALSO" "${WORKDIR}/aviso.saida"; then falhar "o token apareceu na saída"; fi
}

# O verify confere se o executável de cada unidade existe, então as cópias apontam para a raiz falsa.
testar_unidades() {
  if ! command -v systemd-analyze >/dev/null 2>&1; then
    echo "testar-backup-instalacao.sh: sem systemd nesta máquina; as unidades não foram conferidas"
    return 0
  fi
  preparar_cenario unidades
  instalar
  local unidades="${CENARIO}/unidades"
  mkdir -p "$unidades"
  local unidade
  for unidade in "${RAIZ}"/etc/systemd/system/duora-*; do
    sed "s#=/opt/duora#=${RAIZ}/opt/duora#" "$unidade" > "${unidades}/${unidade##*/}"
  done
  local saida
  if ! saida=$(systemd-analyze verify --recursive-errors=no "$unidades"/duora-* 2>&1) || [[ "$saida" == *"$unidades"* ]]; then
    falhar "systemd-analyze verify: ${saida}"
  fi
  local agenda
  for agenda in "${RAIZ}"/etc/systemd/system/duora-*.timer; do
    systemd-analyze calendar "$(sed -n 's/^OnCalendar=//p' "$agenda")" >/dev/null || falhar "agenda inválida em ${agenda##*/}"
  done
}

criar_comandos_falsos "${WORKDIR}/bin"
testar_instalacao
testar_recusas
testar_executar
testar_aviso
testar_unidades
echo "testar-backup-instalacao.sh: todos os cenários passaram"
