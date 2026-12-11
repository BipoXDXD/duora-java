#!/usr/bin/env bash
# Instala o backup do Duora na VPS: scripts, configuração, repositório restic e timers.
# Rodar de novo só atualiza; a senha do repositório nunca é trocada nem mostrada.
set -euo pipefail

ORIGEM=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# DUORA_RAIZ existe para o teste: prefixa todos os caminhos gravados.
RAIZ="${DUORA_RAIZ:-}"
ENV_GERAL="${RAIZ}/etc/vps-backup/restic.env"
DIR_CONF="${RAIZ}/etc/duora/backup"
DIR_SCRIPTS="${RAIZ}/opt/duora/backup"
DIR_UNIDADES="${RAIZ}/etc/systemd/system"
DIR_CACHE="${RAIZ}/var/cache/duora-restic"
SENHA="${DIR_CONF}/senha"
TIMERS=(duora-backup.timer duora-teste-restauracao.timer)
TEMPORARIO=""

trap 'if [[ -n "$TEMPORARIO" ]]; then rm -f "$TEMPORARIO"; fi' EXIT

falhar() {
  echo "instalar.sh: $*" >&2
  exit 1
}

conferir_requisitos() {
  if [[ -z "$RAIZ" && "$EUID" -ne 0 ]]; then
    falhar "rode como root"
  fi
  local comando
  for comando in docker flock openssl python3 restic systemctl timeout; do
    command -v "$comando" >/dev/null 2>&1 || falhar "comando ausente: ${comando}"
  done
  [[ -r "$ENV_GERAL" ]] || falhar "configuração do backup geral ausente: ${ENV_GERAL}"
}

# As chaves do B2 ficam só no arquivo do backup geral; aqui elas passam pelo ambiente.
carregar_backup_geral() {
  unset RESTIC_REPOSITORY
  set -a
  # shellcheck source=/dev/null
  source "$ENV_GERAL"
  set +a
  [[ -n "${RESTIC_REPOSITORY:-}" ]] || falhar "RESTIC_REPOSITORY ausente em ${ENV_GERAL}"
  REPOSITORIO="${RESTIC_REPOSITORY%/}-duora"
}

criar_diretorios() {
  umask 022
  mkdir -p "${DIR_CONF%/*}" "${DIR_SCRIPTS%/*}" "${DIR_CACHE%/*}" "$DIR_UNIDADES"
  install -d -m 0700 "$DIR_CONF" "$DIR_CACHE"
  install -d -m 0755 "$DIR_SCRIPTS"
  umask 077
}

# Decide por "cat config", sem tratar erro de rede ou de chave como repositório ausente: o restic
# imprime a mesma pergunta ("Is there a repository…?") nos três casos.
preparar_repositorio() {
  export RESTIC_REPOSITORY="$REPOSITORIO" RESTIC_CACHE_DIR="$DIR_CACHE" RESTIC_PASSWORD_FILE="$SENHA"
  if [[ ! -s "$SENHA" ]]; then
    TEMPORARIO=$(mktemp "${DIR_CONF}/senha.XXXXXX")
    openssl rand -base64 48 > "$TEMPORARIO"
    RESTIC_PASSWORD_FILE="$TEMPORARIO"
  fi

  local resposta
  if resposta=$(timeout 120 restic cat config 2>&1); then
    echo "Repositório já existe."
    return 0
  fi
  case "$resposta" in
    *"The specified key does not exist"* | *"/config: no such file or directory"*) ;;
    *)
      printf '%s\n' "$resposta" >&2
      falhar "não deu para ler o repositório; nada foi ligado"
      ;;
  esac

  # A senha fica no lugar antes do init: se ele cair no meio, a próxima execução usa a mesma.
  if [[ -n "$TEMPORARIO" ]]; then
    mv "$TEMPORARIO" "$SENHA"
    TEMPORARIO=""
    RESTIC_PASSWORD_FILE="$SENHA"
  fi
  timeout 300 restic init --quiet
  echo "Repositório criado."
}

gravar_configuracao() {
  TEMPORARIO=$(mktemp "${DIR_CONF}/backup.env.XXXXXX")
  cat > "$TEMPORARIO" <<ENV
RESTIC_REPOSITORY=${REPOSITORIO}
RESTIC_PASSWORD_FILE=/etc/duora/backup/senha
RESTIC_CACHE_DIR=/var/cache/duora-restic
DUORA_PG_CONTAINER=zmskubp2tem2qbbdwzxgomdx
DUORA_PG_USER=postgres
DUORA_PG_DB=duora
DUORA_IMAGENS_DIR=/var/lib/docker/volumes/kdzrkasgghw5cnii0wudxwac-imagens/_data
DUORA_DRILL_IMAGEM_PG=postgres:18-alpine
ENV
  mv "$TEMPORARIO" "${DIR_CONF}/backup.env"
  TEMPORARIO=""
}

copiar_arquivos() {
  install -m 0755 "${ORIGEM}"/{backup,drill,executar}.sh "${ORIGEM}/avisar-falha.py" "$DIR_SCRIPTS/"
  install -m 0644 "${ORIGEM}/lib.sh" "$DIR_SCRIPTS/"
  install -m 0644 "${ORIGEM}"/systemd/duora-*.{service,timer} "$DIR_UNIDADES/"
}

ligar_timers() {
  systemctl daemon-reload
  systemctl enable "${TIMERS[@]}"
  # O restart faz um timer já ativo adotar a agenda nova.
  systemctl restart "${TIMERS[@]}"
}

conferir_requisitos
carregar_backup_geral
criar_diretorios
preparar_repositorio
gravar_configuracao
copiar_arquivos
ligar_timers
echo "Backup instalado. Para rodar agora: systemctl start duora-backup.service"
