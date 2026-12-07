#!/usr/bin/env bash
# Verifica saúde operacional do host VPS (disco, containers, certificados TLS e recência do backup).
set -euo pipefail

DUORA_DISCO_MAX="${DUORA_DISCO_MAX:-80}"
DUORA_DISCO_CAMINHOS="${DUORA_DISCO_CAMINHOS:-/ /var/lib/docker}"
DUORA_CONTAINERS="${DUORA_CONTAINERS:-}"
DUORA_ENDPOINTS_TLS="${DUORA_ENDPOINTS_TLS:-meetduora.com:443}"
DUORA_CERT_MIN_DIAS="${DUORA_CERT_MIN_DIAS:-14}"
DUORA_BACKUP_LOG="${DUORA_BACKUP_LOG:-/var/log/duora-backup.log}"
DUORA_BACKUP_MAX_HORAS="${DUORA_BACKUP_MAX_HORAS:-7}"
DUORA_HEARTBEAT_URL="${DUORA_HOST_HEARTBEAT_URL:-${DUORA_HEARTBEAT_URL:-}}"

FALHAS=()

registrar_falha() {
  FALHAS+=("$1")
}

ping_heartbeat() {
  local sufixo="${1:-}"
  local corpo="${2:-}"
  if [[ -z "$DUORA_HEARTBEAT_URL" ]]; then
    return 0
  fi
  local url="${DUORA_HEARTBEAT_URL%/}${sufixo}"
  if [[ -n "$corpo" ]]; then
    curl -fsS -m 10 --data-raw "$corpo" "$url" >/dev/null 2>&1 || true
  else
    curl -fsS -m 10 "$url" >/dev/null 2>&1 || true
  fi
}

verificar_disco() {
  local caminho uso
  for caminho in $DUORA_DISCO_CAMINHOS; do
    if ! uso=$(df -P "$caminho" 2>/dev/null | awk 'NR==2 {gsub(/%/, "", $5); print $5}'); then
      registrar_falha "disco: falha ao ler uso de ${caminho}"
      continue
    fi
    if [[ -z "$uso" || ! "$uso" =~ ^[0-9]+$ ]]; then
      registrar_falha "disco: leitura inválida para ${caminho}"
      continue
    fi
    if [[ "$uso" -gt "$DUORA_DISCO_MAX" ]]; then
      registrar_falha "disco: ${caminho} em ${uso}% (limite ${DUORA_DISCO_MAX}%)"
    fi
  done
}

verificar_containers() {
  local saida
  if ! saida=$(docker ps -a --format '{{.Names}}\t{{.State}}\t{{.Status}}' 2>/dev/null); then
    registrar_falha "containers: falha ao consultar docker"
    return
  fi

  if [[ -z "$saida" ]]; then
    registrar_falha "containers: nenhum container encontrado"
    return
  fi

  if [[ -n "$DUORA_CONTAINERS" ]]; then
    local esperado linha estado status_txt
    for esperado in $DUORA_CONTAINERS; do
      linha=$(printf '%s\n' "$saida" | awk -F '\t' -v alvo="$esperado" '$1 == alvo {print; exit}')
      if [[ -z "$linha" ]]; then
        registrar_falha "containers: ${esperado} ausente"
        continue
      fi
      estado=$(printf '%s\n' "$linha" | awk -F '\t' '{print $2}')
      status_txt=$(printf '%s\n' "$linha" | awk -F '\t' '{print $3}')
      if [[ "$estado" != "running" ]]; then
        registrar_falha "containers: ${esperado} em estado ${estado}"
      elif [[ "$status_txt" == *"unhealthy"* ]]; then
        registrar_falha "containers: ${esperado} não saudável (${status_txt})"
      fi
    done
  else
    local nome estado status_txt
    while IFS=$'\t' read -r nome estado status_txt; do
      [[ -z "$nome" ]] && continue
      if [[ "$estado" != "running" ]]; then
        registrar_falha "containers: ${nome} em estado ${estado}"
      elif [[ "$status_txt" == *"unhealthy"* ]]; then
        registrar_falha "containers: ${nome} não saudável (${status_txt})"
      fi
    done <<<"$saida"
  fi
}

verificar_certificados() {
  local endpoint host porta fim_txt dias_restantes
  for endpoint in $DUORA_ENDPOINTS_TLS; do
    if [[ "$endpoint" == *:* ]]; then
      host="${endpoint%%:*}"
      porta="${endpoint##*:}"
    else
      host="$endpoint"
      porta="443"
    fi

    if ! fim_txt=$(openssl s_client -servername "$host" -connect "${host}:${porta}" </dev/null 2>/dev/null \
      | openssl x509 -noout -enddate 2>/dev/null); then
      registrar_falha "certificado: falha ao consultar ${host}:${porta}"
      continue
    fi

    local data_fim="${fim_txt#notAfter=}"
    if [[ -z "$data_fim" || "$data_fim" == "$fim_txt" ]]; then
      registrar_falha "certificado: data ausente para ${host}:${porta}"
      continue
    fi

    if ! dias_restantes=$(python3 - "$data_fim" <<'PY'
import datetime
import email.utils
import sys

raw = sys.argv[1].strip()
dt = None
for fmt in ("%b %d %H:%M:%S %Y %Z", "%b %d %H:%M:%S %Y GMT"):
    try:
        dt = datetime.datetime.strptime(raw, fmt).replace(tzinfo=datetime.timezone.utc)
        break
    except ValueError:
        pass
if dt is None:
    dt = email.utils.parsedate_to_datetime(raw)
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=datetime.timezone.utc)
agora = datetime.datetime.now(datetime.timezone.utc)
print(int((dt - agora).total_seconds() // 86400))
PY
    ); then
      registrar_falha "certificado: não foi possível interpretar validade de ${host}:${porta}"
      continue
    fi

    if [[ "$dias_restantes" -lt "$DUORA_CERT_MIN_DIAS" ]]; then
      registrar_falha "certificado: ${host}:${porta} vence em ${dias_restantes} dias (mínimo ${DUORA_CERT_MIN_DIAS})"
    fi
  done
}

verificar_backup() {
  if [[ ! -f "$DUORA_BACKUP_LOG" ]]; then
    registrar_falha "backup: log ausente (${DUORA_BACKUP_LOG})"
    return
  fi

  local ultima_linha
  ultima_linha=$(grep -E '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z[[:space:]]+ok([[:space:]]|$)' "$DUORA_BACKUP_LOG" \
    | tail -n 1 || true)

  if [[ -z "$ultima_linha" ]]; then
    registrar_falha "backup: nenhum registro ok em ${DUORA_BACKUP_LOG}"
    return
  fi

  local ts idade_seg max_seg
  ts="${ultima_linha%%[[:space:]]*}"
  max_seg=$((DUORA_BACKUP_MAX_HORAS * 3600))

  if ! idade_seg=$(python3 - "$ts" <<'PY'
import datetime
import sys

ts = sys.argv[1].strip()
dt = datetime.datetime.strptime(ts, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc)
agora = datetime.datetime.now(datetime.timezone.utc)
print(int((agora - dt).total_seconds()))
PY
  ); then
    registrar_falha "backup: timestamp inválido (${ts})"
    return
  fi

  if [[ "$idade_seg" -ge "$max_seg" || "$idade_seg" -lt 0 ]]; then
    local horas=$((idade_seg / 3600))
    registrar_falha "backup: último ok há ${horas}h (máximo < ${DUORA_BACKUP_MAX_HORAS}h)"
  fi
}

main() {
  verificar_disco
  verificar_containers
  verificar_certificados
  verificar_backup

  if [[ ${#FALHAS[@]} -gt 0 ]]; then
    local resumo
    resumo=$(printf '%s; ' "${FALHAS[@]}")
    resumo="${resumo%; }"
    printf 'FALHA: %s\n' "$resumo" >&2
    ping_heartbeat "/fail" "$resumo"
    exit 1
  fi

  ping_heartbeat ""
  printf 'OK: disco, containers, certificados e backup dentro dos limites\n'
}

main "$@"
