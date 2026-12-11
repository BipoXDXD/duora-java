# Infraestrutura e Operação (meetduora.com)

A produção do Duora roda em VPS Ubuntu (`ssh stillon`) gerenciada pelo **Coolify** com PostgreSQL 18.7 e volume persistente de imagens. O áudio das chamadas de voz passa pelo Cloudflare.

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
- `backup.sh`: conta e exporta o banco na mesma transação (`pg_dump --snapshot`), gera `manifesto.json` (última versão de `flyway_schema_history`, contagens de `conta`, `encontro`, `conexao`, `denuncia` e SHA-256 de até 20 `.webp`) e envia dump, manifesto e `DUORA_IMAGENS_DIR` num snapshot só, com a tag `duora`. Se o dump falhar ou o diretório das imagens não existir, nada é enviado. Replica para `RESTIC_REPOSITORY_EXTERNO`, se definido. Retenção: tudo das últimas 48 h e 1 por dia até 30 dias (`--keep-within 48h --keep-within-daily 30d`), só nos snapshots do Duora.
- `drill.sh [--repositorio local|externo]`: restaura o último snapshot em diretório temporário, reprova se ele tiver mais de `DUORA_DRILL_IDADE_MAXIMA_HORAS` (padrão `8`), sobe um PostgreSQL 18 descartável sem rede e com limite de memória e CPU, executa `pg_restore --exit-on-error`, confere o manifesto e a integridade do repositório (`restic check --read-data-subset=5%`), emite JSON `{"ok":true,...}` e limpa tudo no `trap EXIT`.

Variáveis principais:
`DUORA_PG_CONTAINER`, `DUORA_PG_USER`, `DUORA_PG_DB`, `DUORA_IMAGENS_DIR`, `RESTIC_REPOSITORY`, `RESTIC_REPOSITORY_EXTERNO`, `RESTIC_PASSWORD` ou `RESTIC_PASSWORD_FILE`, `DUORA_DRILL_IMAGEM_PG`, `DUORA_DRILL_IDADE_MAXIMA_HORAS`, `DUORA_BACKUP_LOG` (`/var/log/duora-backup.log`), `DUORA_HEARTBEAT_URL`.

### Agenda e aviso na VPS

| Unidade | Quando (America/Sao_Paulo) | O que faz |
|---|---|---|
| `duora-backup.timer` | 02:10, 08:10, 14:10 e 20:10 | `executar.sh backup` |
| `duora-teste-restauracao.timer` | domingo, 04:30 | `executar.sh teste` |

Uma trava (`/run/lock/duora-backup.lock`) impede que os dois rodem juntos. Se um falhar, `duora-aviso-de-falha@.service` publica uma linha no Slack da VPS, com o token de `/etc/kvm8-watchdog/slack.env`.

O destino é o repositório do backup geral com o sufixo `-duora`. As chaves do B2 continuam só em `/etc/vps-backup/restic.env`; `/etc/duora/backup/backup.env` troca repositório, senha e cache, e `/etc/duora/backup/senha` guarda a senha. **Sem essa senha o backup não abre**: mantenha uma cópia fora da VPS.

O restic descarta o que passou de 30 dias e o bucket ainda guarda o descartado por 7 dias ("Keep prior versions for 7 days", regra do bucket inteiro no painel do Backblaze). Um dado apagado some das cópias em até 37 dias.

**Instalar ou atualizar**, a partir da raiz do repositório no Mac (rodar de novo não troca a senha):

```bash
COPYFILE_DISABLE=1 tar --no-xattrs -C infra -cf - backup | ssh stillon \
  'd=$(mktemp -d) && tar -xf - -C "$d" && sudo "$d/backup/instalar.sh"; s=$?; rm -rf "$d"; exit $s'
```

**Rodar à mão**, na VPS, como root:

```bash
systemctl start duora-backup.service            # espera terminar
systemctl start duora-teste-restauracao.service
journalctl -u duora-teste-restauracao.service -n 20 -o cat
systemctl start duora-aviso-de-falha@TESTE.service   # aviso de teste no Slack
systemctl list-timers 'duora-*'
```

**Restaurar**, na VPS, como root. Restaure primeiro num banco novo, confira e só então troque o do app:

```bash
set -a; . /etc/vps-backup/restic.env; . /etc/duora/backup/backup.env; set +a
restic snapshots --tag duora
d=$(mktemp -d)
restic restore latest --tag duora --target "$d"    # ou o id de um snapshot
docker exec "$DUORA_PG_CONTAINER" createdb -U "$DUORA_PG_USER" duora_restaurado
find "$d" -name duora.dump -exec cat {} + | docker exec -i "$DUORA_PG_CONTAINER" \
  pg_restore --no-owner --no-acl --exit-on-error -U "$DUORA_PG_USER" -d duora_restaurado
```

As imagens ficam em `$d$DUORA_IMAGENS_DIR`. Apague `$d` no fim: ele contém dados pessoais.

Uma execução interrompida deixa uma trava no repositório. `executar.sh` solta as velhas sozinho; se `repository is already locked` aparecer ao rodar o restic à mão, use `restic unlock`.

**Voltar atrás**: `systemctl disable --now duora-backup.timer duora-teste-restauracao.timer`. As cópias e a senha ficam.

## Verificação do host (`verificar-host.sh`)

`infra/host/verificar-host.sh` verifica:
1. Uso de disco abaixo de `DUORA_DISCO_MAX` (padrão `80%`).
2. Containers em execução e saudáveis (`docker ps`).
3. Validade de certificados TLS (`DUORA_ENDPOINTS_TLS`, falha com `< 14` dias).
4. Último backup `ok` em `DUORA_BACKUP_LOG` com idade `< 7h`.

Em falha, sai com código `!= 0` e envia razão para `${DUORA_HEARTBEAT_URL}/fail`.

## Segredos de produção

O app lê `/run/segredos` (um valor por arquivo), que é o diretório `/etc/duora/segredos` da VPS montado pelo Coolify (Persistent Storage > Directories). O app só lê, pela permissão: `0750 root:10001`, arquivos `0640`.

Um comando prepara tudo, no Mac do dono:

```bash
infra/bin/preparar-segredos
```

Ele confere o acesso à VPS, pede o login no Cloudflare pelo navegador (CLI `cf` 1.1.0, só com `calls.write`, `challenge-widgets.read` e `account-settings.read`), cria a chave TURN `duora-producao`, lê o widget Turnstile "Duora" e grava:

| Arquivo | Conteúdo |
|---|---|
| `duora.turn.provedor` | `cloudflare` |
| `duora.turn.cloudflare.chave-id` e `duora.turn.cloudflare.token` | chave TURN |
| `duora.turnstile.chave-do-site` e `duora.turnstile.segredo` | widget Turnstile |

- Nenhum valor aparece na tela, em argumento de processo ou em arquivo no Mac. O login usa uma configuração temporária, encerrada e apagada no fim.
- Pode ser repetido: com a voz já pronta, não cria outra chave. Se a gravação falhar, apaga a chave criada.
- Os valores valem a partir do próximo reinício do app. Para desligar a voz, apague os três `duora.turn.*` e reinicie.
- `DUORA_SSH` (padrão `stillon`) e `DUORA_CF` (padrão `npx --yes cf@1.1.0`) trocam o servidor e a CLI.

## Voz (Cloudflare Realtime TURN)

Todo o áudio das chamadas passa pelo Cloudflare: a VPS não roda Coturn nem abre porta para voz. O app pede credenciais de curta duração com a chave TURN de `/run/segredos`; sem ela, sobe com a voz fora do ar. O Coturn de `compose.yaml` e `infra/coturn/turnserver.conf` é só para desenvolvimento e testes.

## Firewall (UFW)

Portas públicas exigidas:
- `22/tcp` (limitado) — administração SSH (`stillon`)
- `80/tcp`, `443/tcp`, `443/udp` — HTTP/HTTPS/HTTP3 (Coolify/Traefik)

> Portas publicadas diretamente pelo Docker contornam a cadeia `INPUT` do UFW; mantenha o PostgreSQL apenas na rede interna.
