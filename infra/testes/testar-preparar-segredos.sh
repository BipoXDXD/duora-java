#!/usr/bin/env bash
# Testa infra/bin/preparar-segredos com ssh e cf falsos: nada sai desta máquina.
set -euo pipefail

RAIZ=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
PREPARAR="${RAIZ}/infra/bin/preparar-segredos"
TURN=(duora.turn.provedor duora.turn.cloudflare.chave-id duora.turn.cloudflare.token)
TURNSTILE=(duora.turnstile.chave-do-site duora.turnstile.segredo)

WORKDIR=$(mktemp -d "${TMPDIR:-/tmp}/duora-test-segredos.XXXXXX")
trap 'rm -rf "$WORKDIR"' EXIT

hex() { od -An -N"$1" -tx1 /dev/urandom | tr -d ' \n'; }

# Sorteados a cada rodada, para o gitleaks não confundir com segredo de verdade.
CHAVE_ID=$(hex 16)
CHAVE_TOKEN=$(hex 32)
SITE="0x4AAA$(hex 9)"
SEGREDO="0x4AAA$(hex 14)"
CONTA_A=$(hex 16)
CONTA_B=$(hex 16)
export CHAVE_ID CHAVE_TOKEN SITE SEGREDO CONTA_A CONTA_B

gerar_mocks() {
  MOCK_BIN="${WORKDIR}/bin"
  mkdir -p "$MOCK_BIN"

  cat > "${MOCK_BIN}/ssh" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "${CASO}/ssh.log"
[[ -z "${SSH_FORA:-}" ]] || exit 255
comando="${*: -1}"
comando="${comando//\/etc\/duora/${CASO}/vps/duora}"
export PATH="${CASO}/../bin-vps:${PATH}"
if [[ -n "${CTRL_C:-}" && "$comando" == *"..novo"* ]]; then
  kill -INT "$(cat "${CASO}/pid")"
  exit 130
fi
if [[ -n "${SSH_CORTA:-}" && "$comando" == *"..novo"* ]]; then
  head -c "$SSH_CORTA" | /bin/sh -c "$comando"
  exit
fi
/bin/sh -c "$comando" || exit
if [[ -n "${SSH_CAI_NO_FIM:-}" && "$comando" == *"..novo"* ]]; then exit 255; fi
EOF

  cat > "${MOCK_BIN}/cf" <<'EOF'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "${CASO}/cf.log"
[[ "${XDG_CONFIG_HOME:-}" == "${CASO}/tmp/"* ]] || { echo "cf usou a configuração do dono" >&2; exit 90; }
[[ "${CLOUDFLARE_AUTH_USE_KEYRING:-}" == false ]] || { echo "cf usaria as Chaves do dono" >&2; exit 91; }
[[ -z "${CLOUDFLARE_API_TOKEN:-}${DEBUG:-}" ]] || { echo "cf herdou o ambiente do dono" >&2; exit 92; }
[[ "$PWD" -ef "$XDG_CONFIG_HOME" ]] || { echo "cf rodou dentro do projeto" >&2; exit 93; }
case "$*" in
  "auth login --scopes "*)
    [[ -z "${LOGIN_NEGADO:-}" ]] || exit 1
    echo token-do-login > "${XDG_CONFIG_HOME}/login"
    ;;
  "auth logout") [[ -z "${LOGOUT_FALHA:-}" ]] || exit 1 ;;
  "accounts list"*)
    if [[ -n "${DUAS_CONTAS:-}" ]]; then
      printf '[{"id":"%s","name":"Primeira"},{"id":"%s","name":"Segunda"}]\n' "$CONTA_A" "$CONTA_B"
    else
      printf '[{"id":"%s","name":"Primeira"}]\n' "$CONTA_A"
    fi
    ;;
  "realtime turn keys create --name duora-producao")
    [[ -z "${CRIAR_FALHA:-}" ]] || exit 1
    if [[ -n "${CTRL_C_NA_CRIACAO:-}" ]]; then
      kill -INT "$(cat "${CASO}/pid")"
      exit 130
    fi
    echo "$CLOUDFLARE_ACCOUNT_ID" > "${CASO}/conta-usada"
    case "${CRIAR:-secret}" in
      secret) printf '{"uid":"%s","name":"duora-producao","secret":"%s"}\n' "$CHAVE_ID" "$CHAVE_TOKEN" ;;
      key) printf '{"uid":"%s","name":"duora-producao","key":"%s"}\n' "$CHAVE_ID" "$CHAVE_TOKEN" ;;
      mascarado) printf '{"uid":"%s","secret":"********"}\n' "$CHAVE_ID" ;;
      sem-campo) printf '{"uid":"%s"}\n' "$CHAVE_ID" ;;
    esac
    ;;
  "realtime turn keys list")
    [[ -z "${LISTA_FALHA:-}" ]] || exit 1
    [[ -z "${LISTA_VAZIA:-}" ]] || { echo '[]'; exit 0; }
    printf '[{"uid":"%s","name":"duora-producao"}]\n' "${CHAVE_NA_CONTA:-$CHAVE_ID}"
    ;;
  "realtime turn keys delete "*" --force") [[ -z "${APAGAR_FALHA:-}" ]] || exit 1 ;;
  "turnstile widgets list"*)
    [[ -z "${TURNSTILE_NEGADO:-}" ]] || exit 1
    printf '[{"sitekey":"0x4AAAoutro","name":"Duora antigo"},{"sitekey":"%s","name":"%s"}]\n' \
      "$SITE" "${WIDGET_NA_CONTA:-Duora}"
    ;;
  "turnstile widgets get $SITE")
    if [[ -n "${TURNSTILE_SEM_SEGREDO:-}" ]]; then
      printf '{"sitekey":"%s","name":"Duora"}\n' "$SITE"
    else
      printf '{"sitekey":"%s","name":"Duora","secret":"%s"}\n' "$SITE" "$SEGREDO"
    fi
    ;;
  *) echo "cf falso não conhece: $*" >&2; exit 99 ;;
esac
EOF

  local jq_real
  jq_real=$(command -v jq)
  cat > "${MOCK_BIN}/jq" <<EOF
#!/usr/bin/env bash
printf '%s\n' "\$*" >> "\${CASO}/jq.log"
exec "${jq_real}" "\$@"
EOF
  printf '#!/bin/sh\nexit 0\n' > "${MOCK_BIN}/sleep"

  # Só no lado "servidor": root de mentira e mv que falha quando o teste pede.
  local bin_vps="${WORKDIR}/bin-vps"
  mkdir -p "$bin_vps"
  cat > "${bin_vps}/id" <<'EOF'
#!/bin/sh
echo "${UID_NA_VPS:-0}"
EOF
  cat > "${bin_vps}/chown" <<'EOF'
#!/bin/sh
printf '%s\n' "$*" >> "${CASO}/chown.log"
EOF
  cat > "${bin_vps}/mv" <<'EOF'
#!/usr/bin/env bash
destino="${*: -1}"
if [[ "$(basename "$destino")" == "${MV_FALHA_EM:-}" ]]; then
  echo x >> "${CASO}/mv-falhas"
  [[ "$(wc -l < "${CASO}/mv-falhas")" -gt "${MV_FALHA_VEZES:-99}" ]] || exit 1
fi
basename "$destino" >> "${CASO}/mv.log"
exec /bin/mv "$@"
EOF
  chmod +x "${MOCK_BIN}"/* "${bin_vps}"/*
}

erro() {
  echo "FALHOU [${NOME_DO_CASO}]: $*" >&2
  sed 's/^/  saída: /' "${CASO}/saida" >&2 || true
  exit 1
}

novo_caso() {
  NOME_DO_CASO="$1"
  CASO="${WORKDIR}/caso-$((${NUMERO:-0} + 1))"
  NUMERO=$((${NUMERO:-0} + 1))
  SEGREDOS="${CASO}/vps/duora/segredos"
  mkdir -p "${CASO}/tmp" "${CASO}/vps"
  touch "${CASO}/cf.log" "${CASO}/ssh.log" "${CASO}/jq.log"
  export CASO
}

# rodar <código esperado> [VAR=valor...]; /bin/bash é o 3.2 do Mac do dono.
rodar() {
  local esperado="$1" codigo=0
  shift
  # shellcheck disable=SC2016 # quem expande é o bash de dentro, com o próprio PID.
  env PATH="${MOCK_BIN}:${PATH}" TMPDIR="${CASO}/tmp" DUORA_CF="${MOCK_BIN}/cf" \
    CLOUDFLARE_API_TOKEN=do-dono DEBUG=1 "$@" \
    /bin/bash -c 'echo $$ > "${CASO}/pid"; exec /bin/bash "$0"' "$PREPARAR" > "${CASO}/saida" 2>&1 < "${ENTRADA:-/dev/null}" || codigo=$?
  [[ "$codigo" -eq "$esperado" ]] || erro "saiu com ${codigo}, esperava ${esperado}"
  conferir_sigilo
}

conferir_sigilo() {
  local valor
  for valor in "$CHAVE_TOKEN" "$SEGREDO"; do
    if grep -qF -e "$valor" "${CASO}/saida" "${CASO}/cf.log" "${CASO}/ssh.log" "${CASO}/jq.log"; then
      erro "um segredo apareceu na saída ou em argumento de processo"
    fi
  done
  # A API do Cloudflare recebe os dois identificadores no endereço; fora dela, nem eles aparecem.
  for valor in "$CHAVE_ID" "$SITE"; do
    if grep -qF -e "$valor" "${CASO}/saida" "${CASO}/ssh.log" "${CASO}/jq.log"; then
      erro "um identificador apareceu na saída ou em argumento do ssh"
    fi
  done
  [[ -z "$(ls -A "${CASO}/tmp")" ]] || erro "sobrou arquivo temporário no Mac"
  if [[ -d "$SEGREDOS" && -n "$(find "$SEGREDOS" -name '..*')" ]]; then
    erro "sobrou arquivo temporário no servidor"
  fi
}

modo() { stat -c %a "$1" 2>/dev/null || stat -f %Lp "$1"; }

conferir_arquivo() {
  [[ -f "${SEGREDOS}/$1" ]] || erro "faltou gravar $1"
  [[ "$(cat "${SEGREDOS}/$1")" == "$2" ]] || erro "$1 tem o valor errado"
  [[ "$(modo "${SEGREDOS}/$1")" == 640 ]] || erro "$1 não está 0640"
}

conferir_turn() {
  conferir_arquivo duora.turn.provedor cloudflare
  conferir_arquivo duora.turn.cloudflare.chave-id "$CHAVE_ID"
  conferir_arquivo duora.turn.cloudflare.token "$CHAVE_TOKEN"
}

conferir_turnstile() {
  conferir_arquivo duora.turnstile.chave-do-site "$SITE"
  conferir_arquivo duora.turnstile.segredo "$SEGREDO"
}

conferir_ausentes() {
  local nome
  for nome in "$@"; do
    [[ ! -e "${SEGREDOS}/${nome}" ]] || erro "${nome} não deveria existir"
  done
}

diz() { grep -qF -e "$1" "${CASO}/saida" || erro "a saída não diz: $1"; }
cf_chamou() { grep -qF -e "$1" "${CASO}/cf.log" || erro "o cf não recebeu: $1"; }
cf_nao_chamou() { ! grep -qF -e "$1" "${CASO}/cf.log" || erro "o cf não deveria receber: $1"; }

gravar_na_vps() {
  mkdir -p "$SEGREDOS"
  printf %s "$2" > "${SEGREDOS}/$1"
  chmod 0640 "${SEGREDOS}/$1"
}

turn_ja_gravado() {
  gravar_na_vps duora.turn.provedor cloudflare
  gravar_na_vps duora.turn.cloudflare.chave-id "$CHAVE_ID"
  gravar_na_vps duora.turn.cloudflare.token "$CHAVE_TOKEN"
}

main() {
  gerar_mocks

  novo_caso "grava os cinco arquivos"
  rodar 0
  conferir_turn
  conferir_turnstile
  [[ "$(modo "$SEGREDOS")" == 750 ]] || erro "o diretório não está 0750"
  [[ "$(grep -c '^root:10001 ' "${CASO}/chown.log")" -ge 6 ]] || erro "faltou dono root:10001"
  [[ "$(grep '^duora\.turn\.' "${CASO}/mv.log" | tail -1)" == duora.turn.provedor ]] ||
    erro "o provedor não foi o último do TURN"
  cf_chamou "auth login --scopes calls.write challenge-widgets.read account-settings.read"
  [[ "$(tail -1 "${CASO}/cf.log")" == "auth logout" ]] || erro "não saiu da conta no fim"
  diz "Tudo pronto"

  novo_caso "aceita o campo key no lugar de secret"
  rodar 0 CRIAR=key
  conferir_turn

  novo_caso "servidor fora do ar: nem chama o cf"
  rodar 1 SSH_FORA=1
  [[ ! -s "${CASO}/cf.log" ]] || erro "chamou o cf sem ter servidor"
  diz "Nada foi criado"

  novo_caso "sem ser root: nem chama o cf"
  rodar 1 UID_NA_VPS=1000
  [[ ! -s "${CASO}/cf.log" ]] || erro "chamou o cf sem ter root"

  novo_caso "login negado: nada gravado"
  rodar 1 LOGIN_NEGADO=1
  conferir_ausentes "${TURN[@]}" "${TURNSTILE[@]}"
  cf_nao_chamou "keys create"

  novo_caso "TURN já gravado: não cria outra chave"
  turn_ja_gravado
  rodar 0
  cf_nao_chamou "keys create"
  conferir_turn
  conferir_turnstile

  novo_caso "TURN já gravado e lista indisponível: não cria outra chave"
  turn_ja_gravado
  rodar 0 LISTA_FALHA=1
  cf_nao_chamou "keys create"

  novo_caso "chave gravada não existe mais na conta: cria outra"
  turn_ja_gravado
  gravar_na_vps duora.turn.cloudflare.chave-id "$(hex 16)"
  rodar 0
  cf_chamou "keys create"
  conferir_turn

  novo_caso "chave gravada e nenhuma chave na conta: cria outra"
  turn_ja_gravado
  rodar 0 LISTA_VAZIA=1
  cf_chamou "keys create"

  novo_caso "TURN pela metade: termina o trabalho"
  gravar_na_vps duora.turn.cloudflare.chave-id "$(hex 16)"
  rodar 0
  conferir_turn

  novo_caso "gravação falha duas vezes e passa na terceira"
  rodar 0 MV_FALHA_EM=duora.turn.provedor MV_FALHA_VEZES=2
  conferir_turn
  cf_nao_chamou "keys delete"

  novo_caso "gravação falha de vez: apaga a chave criada"
  rodar 1 MV_FALHA_EM=duora.turn.provedor
  [[ "$(wc -l < "${CASO}/mv-falhas")" -eq 3 ]] || erro "não tentou 3 vezes"
  conferir_ausentes "${TURN[@]}"
  cf_chamou "realtime turn keys delete ${CHAVE_ID} --force"
  [[ "$(tail -1 "${CASO}/cf.log")" == "auth logout" ]] || erro "não saiu da conta no fim"
  diz "Apaguei a chave"

  novo_caso "gravação falha e a chave não pode ser apagada"
  rodar 1 MV_FALHA_EM=duora.turn.provedor APAGAR_FALHA=1
  diz "duora-producao"
  diz "apague"

  novo_caso "conexão cortada no meio do envio: nada pela metade"
  rodar 1 SSH_CORTA=70
  conferir_ausentes "${TURN[@]}"
  cf_chamou "keys delete"

  novo_caso "gravou, mas a conexão caiu no fim: rodar de novo conserta"
  rodar 1 SSH_CAI_NO_FIM=1
  cf_chamou "keys delete"
  : > "${CASO}/cf.log"
  rodar 0 CHAVE_NA_CONTA="$(hex 16)"
  cf_chamou "keys create"
  conferir_turn

  local resposta
  for resposta in mascarado sem-campo; do
    novo_caso "resposta da criação ${resposta}: não grava lixo"
    rodar 1 CRIAR="$resposta"
    conferir_ausentes "${TURN[@]}"
    cf_chamou "realtime turn keys delete ${CHAVE_ID} --force"
  done

  novo_caso "criação recusada"
  rodar 1 CRIAR_FALHA=1
  conferir_ausentes "${TURN[@]}"
  cf_nao_chamou "keys delete"

  novo_caso "Ctrl+C depois de criar a chave: apaga a chave e sai da conta"
  rodar 130 CTRL_C=1
  conferir_ausentes "${TURN[@]}"
  cf_chamou "realtime turn keys delete ${CHAVE_ID} --force"
  [[ "$(tail -1 "${CASO}/cf.log")" == "auth logout" ]] || erro "não saiu da conta no fim"

  novo_caso "Ctrl+C durante a criação: manda conferir no painel"
  rodar 130 CTRL_C_NA_CRIACAO=1
  conferir_ausentes "${TURN[@]}"
  cf_nao_chamou "keys delete"
  diz "Se \"duora-producao\" aparecer em Realtime"

  novo_caso "Turnstile negado: grava o TURN e termina bem"
  rodar 0 TURNSTILE_NEGADO=1
  conferir_turn
  conferir_ausentes "${TURNSTILE[@]}"
  diz "Turnstile: não foi possível"

  novo_caso "widget com outro nome"
  rodar 0 WIDGET_NA_CONTA="Duora testes"
  conferir_ausentes "${TURNSTILE[@]}"
  diz "Turnstile: não foi possível"

  novo_caso "Turnstile sem segredo: não grava só a chave do site"
  rodar 0 TURNSTILE_SEM_SEGREDO=1
  conferir_ausentes "${TURNSTILE[@]}"
  diz "Turnstile: não foi possível"

  local nome
  for nome in "${TURNSTILE[@]}"; do
    novo_caso "falha ao gravar ${nome}: nenhum dos dois fica"
    rodar 0 MV_FALHA_EM="$nome"
    conferir_turn
    conferir_ausentes "${TURNSTILE[@]}"
    cf_nao_chamou "keys delete"
    diz "Turnstile: não foi possível"
  done

  novo_caso "mais de uma conta: pergunta qual"
  echo 2 > "${CASO}/resposta"
  ENTRADA="${CASO}/resposta" rodar 0 DUAS_CONTAS=1
  [[ "$(cat "${CASO}/conta-usada")" == "$CONTA_B" ]] || erro "usou a conta errada"
  diz "Segunda"

  novo_caso "mais de uma conta e resposta inválida"
  echo 3 > "${CASO}/resposta"
  ENTRADA="${CASO}/resposta" rodar 1 DUAS_CONTAS=1
  cf_nao_chamou "keys create"

  novo_caso "logout falha: avisa"
  rodar 0 LOGOUT_FALHA=1
  conferir_turn
  diz "Não consegui sair"

  echo "testar-preparar-segredos.sh: todos os cenários passaram"
}

main "$@"
