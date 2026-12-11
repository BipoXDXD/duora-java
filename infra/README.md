# Infraestrutura e Operação (meetduora.com)

A produção do Duora roda em VPS Ubuntu (`ssh stillon`) gerenciada pelo **Coolify** com PostgreSQL 18.7 e volume persistente de imagens, mais **Coturn** público para chamadas de voz WebRTC.

## Arquitetura no Coolify (`meetduora.com`)

- **Aplicação (`duora-java`)**: imagem construída pelo `Dockerfile` (`SPRING_PROFILES_ACTIVE=prod`, usuário não-root `10001`, `libvips >= 8.15`, `/dados/imagens`). Saúde pública em `GET /api/saude`; `management.endpoints.web.exposure.include=health` com `show-details=never`.
- **Banco de dados**: container PostgreSQL 18.7 na rede interna do Coolify (sem porta publicada externamente).
- **Proxy e TLS**: Coolify/Traefik na borda (`80/tcp`, `443/tcp`, `443/udp`) encaminhando cabeçalhos `X-Forwarded-*` (`server.forward-headers-strategy=native`). O app manda HSTS (`max-age=31536000`, só no próprio host) quando o `X-Forwarded-Proto` é `https`.

### IP real do visitante

O Cloudflare fica na frente do Traefik, então o `X-Forwarded-For` só traz a borda do Cloudflare. O app lê o visitante de `CF-Connecting-IP` (`server.tomcat.remoteip.remote-ip-header`), usado nos limites por IP (IPv6 agrupado por /64) e em `registro_acesso`.

**Pré-requisito:** a rota do app no Traefik só pode aceitar os [IPs do Cloudflare](https://www.cloudflare.com/ips/) (middleware `ipallowlist` por label, só neste app). Sem isso, quem acessa a origem direto forja o cabeçalho e escolhe o próprio IP. Contêineres na mesma rede Docker do app também são aceitos como proxy, então mantenha nela só o que for confiável. Aplique a allowlist **antes** do deploy e revise a lista quando o Cloudflare mudar as faixas.

A porta do visitante vem de `X-Visitor-Port` (`duora.origem.cabecalho-da-porta`). Quem preenche o cabeçalho é uma Transform Rule do Cloudflare na zona `meetduora.com` (`http.host eq "meetduora.com"`, operação `set`, valor `to_string(cf.edge.client_port)`), que também sobrescreve o que o visitante mandar. Sem a regra, `registro_acesso.porta` fica `0` (desconhecida).

## Backup cifrado (Restic) e Drill

Scripts em `infra/backup/`:
- `backup.sh`: gera `manifesto.json` (última versão aplicada em `flyway_schema_history`, contagens de `conta`, `encontro`, `conexao`, `denuncia` e SHA-256 de até 20 `.webp`), grava o `pg_dump -Fc` num diretório temporário `0700` e o envia com `restic backup --stdin --stdin-filename duora.dump` (compatível com o restic 0.16.4 do Ubuntu 24.04), salva `DUORA_IMAGENS_DIR` + `manifesto.json`, replica para `RESTIC_REPOSITORY_EXTERNO` se definido e aplica retenção só das tags do Duora `--group-by host,tags --keep-hourly 8 --keep-daily 14 --keep-weekly 8`.
- `drill.sh [--repositorio local|externo]`: restaura o último snapshot em diretório temporário, sobe `postgres:18` descartável com `--network none`, executa `pg_restore --exit-on-error`, confere `manifesto.json` e integridade (`restic check --read-data-subset=5%`), emite JSON `{"ok":true,...}` e limpa tudo no `trap EXIT`.

Variáveis principais:
`DUORA_PG_CONTAINER`, `DUORA_PG_USER`, `DUORA_PG_DB`, `DUORA_IMAGENS_DIR`, `RESTIC_REPOSITORY`, `RESTIC_REPOSITORY_EXTERNO`, `RESTIC_PASSWORD`, `DUORA_BACKUP_LOG` (`/var/log/duora-backup.log`), `DUORA_HEARTBEAT_URL`.

## Verificação do host (`verificar-host.sh`)

`infra/host/verificar-host.sh` verifica:
1. Uso de disco abaixo de `DUORA_DISCO_MAX` (padrão `80%`).
2. Containers em execução e saudáveis (`docker ps`).
3. Validade de certificados TLS (`DUORA_ENDPOINTS_TLS`, falha com `< 14` dias).
4. Último backup `ok` em `DUORA_BACKUP_LOG` com idade `< 7h`.

Em falha, sai com código `!= 0` e envia razão para `${DUORA_HEARTBEAT_URL}/fail`.

## TURN público (Coturn)

- Modelo endurecido: `infra/coturn/turnserver.prod.conf.modelo` (`3478`, `5349` TLS, `use-auth-secret`, quotas `12/300`, bloqueio de todas as faixas privadas/loopback/link-local/CGNAT e IPv6 privadas).
- Geração segura (`0600`):
  ```bash
  DUORA_DOMINIO=meetduora.com DUORA_TURN_SEGREDO="$(openssl rand -hex 32)" \
    infra/bin/montar-coturn --saida /opt/duora/coturn/turnserver.conf
  ```
- O segredo compartilhado é entregue ao app via configtree (`DUORA_TURN_SEGREDOS_DIR`, arquivo `duora.turn.segredo`), nunca em argumentos de linha de comando.

## Firewall (UFW)

Portas públicas exigidas:
- `22/tcp` (limitado) — administração SSH (`stillon`)
- `80/tcp`, `443/tcp`, `443/udp` — HTTP/HTTPS/HTTP3 (Coolify/Traefik)
- `3478/tcp`, `3478/udp`, `5349/tcp` — Coturn STUN/TURN/TURNS
- `49160:49359/udp` — portas de relay WebRTC do Coturn

> Portas publicadas diretamente pelo Docker contornam a cadeia `INPUT` do UFW; mantenha o PostgreSQL apenas na rede interna e o Coturn em rede host filtrado pelo UFW.
