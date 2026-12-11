# Backup a cada 6 horas e voz em produção: plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Duora com backup testado a cada 6 horas e voz ligada em produção sem expor o IP de ninguém.

**Architecture:** Quatro frentes com arquivos que não se cruzam, em dois PRs. O PR A leva os scripts de backup à VPS com timers do systemd. O PR B troca o provedor TURN por uma porta com três implementações, garante "só relay" no servidor e no navegador, mostra os estados da chamada e entrega os segredos por um diretório montado.

**Tech Stack:** Java 25, Spring Boot 4.2 (`RestClient`), React 19 + TypeScript + Vitest, bash, systemd, restic 0.16.4, PostgreSQL 18, Coturn 4.19.2 (só testes).

**Spec:** `docs/superpowers/specs/2026-12-11-backup-e-voz-em-producao-design.md`

## Global Constraints

- Código, nomes e textos em português, no estilo dos arquivos vizinhos. Nenhuma migration.
- Nenhum segredo em log, `toString`, argumento de processo, variável de ambiente do Coolify, Git ou saída de script.
- Nunca voltar para ligação direta quando `duora.turn.somente-relay=true`.
- `application-prod.properties`: nenhum placeholder com `:` (`ConfiguracaoDeProdTest`).
- Shell: `set -euo pipefail` e `shellcheck -S style` limpo. Restic **0.16.4**: sem opções mais novas.
- Comentário só quando explica um porquê que o código não mostra.
- TDD: cada teste é visto falhando antes do código. `springboot-tdd` (em `/Users/01bipo/.agents/skills/springboot-tdd/SKILL.md`) nas frentes 1 e 2; `vitest` (em `/Users/01bipo/.agents/skills/vitest/SKILL.md`) na frente 3.
- Um comando pesado por vez nesta máquina: antes de Maven com banco, Docker ou Playwright, `mkdir` em `/Users/01bipo/Documents/Projetos/Java/Duora/.claude/locks/duora-pesado.lock` (esperar se existir) e `rmdir` no fim, com `trap`.
- Só testes afetados. Nada de suíte completa local: a CI faz isso.
- Não commitar `CONTINUACAO.md`, `docs/HANDOFF/`, `.claude/`, `.agents/` nem `skills/`. Não fazer push: quem integra é a sessão principal.
- Nenhuma frente acessa a VPS, o Coolify ou o Cloudflare.

## Review Focus

1. Cadastro acontecendo durante o `pg_dump`: o teste de restauração não pode acusar divergência (Tarefa 1).
2. Rede do celular troca no meio da conversa: a chamada volta sozinha ou diz que caiu (Tarefa 8).
3. Aba aberta antes do deploy manda candidato `host`: o IP não chega ao outro (Tarefa 6).
4. Cloudflare responde 201 só com STUN: conta como fora do ar, não como conectado (Tarefa 5).
5. O comando único cai no meio, depois de criar a chave: rodar de novo termina o trabalho sem deixar arquivo pela metade (Tarefa 10).

## Frentes, branches e arquivos

| Frente | Branch (worktree em `.claude/worktrees/`) | Dona de | PR |
|---|---|---|---|
| 1. Backup | `ops-piloto-backup` (`ops-backup`) | `infra/backup/**`, `infra/testes/testar-backup-*.sh`, seção "Backup" de `infra/README.md`, job `backup` da CI | A |
| 2. Servidor da voz | `ops-voz-servidor` (`ops-voz-servidor`) | `src/main/java/**/voz/**`, `src/test/java/**/voz/**`, `e2e/VozTurnIT`, `e2e/VozPagina`, `application*.properties`, `ConfiguracaoDeProdTest`, `docs/api-voz.md`, ADR 0013 | B |
| 3. Tela da voz | `ops-voz-tela` (`ops-voz-tela`) | `frontend/src/voz/**` | B |
| 4. Infra e textos | `ops-voz-infra` (`ops-voz-infra`) | `infra/bin/**`, `infra/coturn/**`, `infra/testes/testar-{verificar-host,preparar-segredos}.sh`, `infra/README.md` (menos "Backup"), `README.md`, `.env.exemplo`, `legal/privacidade.md`, `ConteudoLegalTest` | B |

Contrato fechado entre as frentes 2, 3 e 4:

- `POST /api/voz/chamadas/{id}/credenciais` → `{"iceServers":[{"urls":[…],"username":"…","credential":"…"}],"ttlSegundos":14400,"somenteRelay":true}`.
- Voz fora do ar: HTTP `503`, código `VOZ_FORA_DO_AR`, mensagem `A voz está fora do ar agora. Vocês podem continuar pelo chat.`, em `POST /api/voz/chamadas` e em `/credenciais`.
- Diretório `/run/segredos/` no contêiner (`/etc/duora/segredos` na VPS), um valor por arquivo: `duora.turn.provedor` (texto `cloudflare`), `duora.turn.cloudflare.chave-id`, `duora.turn.cloudflare.token`, `duora.turnstile.chave-do-site`, `duora.turnstile.segredo`.

---

# PR A: backup

### Tarefa 1: Um snapshot só, do mesmo instante

**Files:** Modify `infra/backup/backup.sh`, `infra/backup/drill.sh`, `infra/backup/lib.sh`; Test `infra/testes/testar-backup-drill.sh`

**Interfaces:**
- Produces: `duora_exportar_banco <container> <usuario> <banco> <arquivo_dump>` em `lib.sh`; grava o dump no arquivo e imprime `flyway;conta;encontro;conexao;denuncia` no stdout; sai diferente de 0 se qualquer parte falhar.
- Um `restic backup --tag duora` por execução, com `duora.dump`, `manifesto.json` e o diretório das imagens. Saem as tags `duora-db` e `duora-arquivos` (nada está instalado ainda).

- [ ] **Step 1: Teste que falha**, no bloco que roda com Postgres e restic reais: um laço insere linhas numa das tabelas contadas (criada com colunas mínimas pela própria fixture) a cada 50 ms enquanto `backup.sh` roda três vezes; depois de cada uma, `drill.sh` precisa sair com 0 e `"ok":true`. Para o defeito aparecer sempre, o teste põe na frente do `PATH` um `docker` que espera 1 s antes de repassar um comando com `pg_dump`. Outros casos: cada execução cria exatamente um snapshot; diretório de imagens ausente → `backup.sh` sai diferente de 0 e não cria snapshot; `drill.sh` com um `docker` falso em que `pg_isready` só responde por socket não segue para o `pg_restore`.
- [ ] **Step 2:** `infra/testes/testar-backup-drill.sh` → FALHA com `contagem divergente`. Sem restic no Mac, rodar num contêiner `ubuntu:24.04` com `restic` instalado e o socket do Docker, removido ao fim.
- [ ] **Step 3: Implementar** com um único `docker exec -i … psql -X -qAt -v ON_ERROR_STOP=1`: `BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY`, `pg_export_snapshot()` para `\gset`, contagens em uma linha com prefixo `manifesto;` para `/dev/stderr`, e `\!` com `pg_dump -Fc --snapshot=…` para o stdout. `\!` não respeita `ON_ERROR_STOP`: conferir `:SHELL_ERROR` e forçar erro. O manifesto sai desse resumo; a lista de imagens é montada logo antes do snapshot dos arquivos. No drill, `pg_isready -h 127.0.0.1` (o servidor temporário da inicialização não abre TCP) e `docker run --memory 512m --cpus 1`. Adaptar o mock de `docker`.
- [ ] **Step 4:** mesmo comando → `todos os cenários passaram`; o caso "pg_dump que morre no meio" continua verde.
- [ ] **Step 5:** commit `fix(backup): contar e exportar o banco no mesmo snapshot`.

### Tarefa 2: Retenção de 30 dias e manifesto velho

**Files:** Modify `infra/backup/backup.sh`, `infra/backup/drill.sh`, `infra/README.md` (seção Backup); Test `infra/testes/testar-backup-drill.sh`

**Interfaces:** Produces: variável `DUORA_DRILL_IDADE_MAXIMA_HORAS` (padrão `8`).

- [ ] **Step 1: Testes que falham.** (a) No restic real, criar snapshots com `--time` de agora, 1 h, 13 h, 47 h, duas no dia de 10 dias atrás, 29 dias e 31 dias; depois de `backup.sh`, restam os quatro primeiros, uma do décimo dia e a de 29 dias, e some a de 31. (b) Manifesto com `gerado_em` de 9 h atrás: `drill.sh` sai diferente de 0 e o motivo contém `backup mais novo tem`. (c) De 7 h atrás: passa.
- [ ] **Step 2:** rodar → FALHA em (a) e (b).
- [ ] **Step 3: Implementar:** `--keep-within 48h --keep-within-daily 30d` no lugar de `--keep-hourly/--keep-daily/--keep-weekly`, com `--tag duora --group-by host,tags --prune`; conferência da idade no Python do manifesto.
- [ ] **Step 4:** rodar → verde. **Step 5:** commit `feat(backup): guardar 30 dias e reprovar backup atrasado`.

### Tarefa 3: Timers, aviso e instalador

**Files:** Create `infra/backup/instalar.sh`, `infra/backup/executar.sh`, `infra/backup/avisar-falha.py`, `infra/backup/systemd/{duora-backup,duora-teste-restauracao}.{service,timer}`, `infra/backup/systemd/duora-aviso-de-falha@.service`, `infra/testes/testar-backup-instalacao.sh`; Modify `.github/workflows/ci.yml` (job `backup`), `infra/README.md` (seção Backup)

**Interfaces:**
- `executar.sh backup|teste`: pega `flock -w 1800 /run/lock/duora-backup.lock`, carrega as variáveis já postas pelo systemd e chama `backup.sh` ou `drill.sh`.
- `avisar-falha.py <unidade>`: lê `SLACK_BOT_TOKEN` e `SLACK_CHANNEL` do ambiente (a unidade usa `EnvironmentFile=/etc/kvm8-watchdog/slack.env` e `Environment=SLACK_CHANNEL=…`); `SLACK_API` troca a URL nos testes; sai com 1 se o Slack recusar.
- `instalar.sh`: `DUORA_RAIZ` (padrão vazio) prefixa todos os caminhos, para teste. Lê o repositório geral de `/etc/vps-backup/restic.env` e grava `/etc/duora/backup/backup.env` com `RESTIC_REPOSITORY=<geral>-duora`, `RESTIC_PASSWORD_FILE=/etc/duora/backup/senha`, `RESTIC_CACHE_DIR=/var/cache/duora-restic`, `DUORA_PG_CONTAINER=zmskubp2tem2qbbdwzxgomdx`, `DUORA_PG_USER=postgres`, `DUORA_PG_DB=duora`, `DUORA_IMAGENS_DIR=/var/lib/docker/volumes/kdzrkasgghw5cnii0wudxwac-imagens/_data`, `DUORA_DRILL_IMAGEM_PG=postgres:18-alpine`.

Valores das unidades: backup `OnCalendar=*-*-* 02,08,14,20:10:00 America/Sao_Paulo`; teste `OnCalendar=Sun *-*-* 04:30:00 America/Sao_Paulo`; `RandomizedDelaySec=120`; `Persistent=true` só no backup. Serviços `Type=oneshot`, `Slice=production.slice`, `Nice=10`, `IOSchedulingClass=idle`, `MemoryMax=512M`, `CPUQuota=100%`, `UMask=0077`, `ProtectSystem=strict`, `ProtectHome=true`, `PrivateTmp=true`, `NoNewPrivileges=true`, `ReadWritePaths=/var/log /var/cache/duora-restic /run/lock`, `TimeoutStartSec=45min`, `OnFailure=duora-aviso-de-falha@%n.service`, e `EnvironmentFile` na ordem `/etc/vps-backup/restic.env`, `/etc/duora/backup/backup.env` (o segundo vence).

- [ ] **Step 1: Teste que falha** em `testar-backup-instalacao.sh`, com `restic` e `systemctl` falsos no `PATH` e `DUORA_RAIZ` temporário: instala; `backup.env` e `senha` têm modo `0600`; senha com 43 caracteres ou mais; `restic init` chamado uma vez; os dois timers habilitados; segunda execução não muda a senha nem chama `init`; a saída das duas não contém a senha nem as chaves falsas; repositório geral ausente → sai diferente de 0 sem criar nada. `avisar-falha.py` contra um servidor HTTP local: o corpo contém `duora-backup.service` e `journalctl -u duora-backup.service`; resposta `{"ok":false}` → sai com 1 e não imprime o token.
- [ ] **Step 2:** rodar → FALHA por arquivo inexistente.
- [ ] **Step 3: Implementar.** "Repositório já existe" é decidido por `restic cat config`: só `init` quando a resposta é de repositório ausente; outro erro (rede, chave) aborta.
- [ ] **Step 4:** `infra/testes/testar-backup-instalacao.sh` e `shellcheck -S style` → verdes; `systemd-analyze verify` das unidades num contêiner `ubuntu:24.04`. Incluir o teste novo e o `verify` no job `backup`.
- [ ] **Step 5:** documentar em `infra/README.md` como instalar, rodar à mão, restaurar e voltar atrás; commit `feat(backup): instalar backup de 6 em 6 horas e teste semanal`.

---

# PR B: voz

### Tarefa 4: Provedor de TURN configurável

**Files:** Modify `voz/ConfiguracaoTurn.java`, `voz/IceServers.java`, `voz/CoturnRestAdapter.java`, `voz/CodigoVoz.java`, `application.properties`, `application-prod.properties`; Test `voz/ConfiguracaoTurnTest.java` (novo), `CoturnRestAdapterTest`, `CoturnTest`, `ConfiguracaoDeProdTest`

**Interfaces, Produces:**
```java
public record ConfiguracaoTurn(
    @DefaultValue("nenhum") Provedor provedor, boolean somenteRelay,
    @DefaultValue List<String> urls, @Nullable String segredo, @Nullable Cloudflare cloudflare) {
  public enum Provedor { NENHUM, COTURN, CLOUDFLARE }
  public record Cloudflare(@Nullable String chaveId, @Nullable String token) {}
  public boolean vozDisponivel(); // !somenteRelay || provedor != NENHUM
}
// CodigoVoz.VOZ_FORA_DO_AR(TipoDeErro.INDISPONIVEL, "Voz fora do ar", <mensagem do contrato>)
```
`CredenciaisTurn.gerar(UUID, UUID, Instant)` não muda. O bean da porta é escolhido pelo provedor; `NENHUM` devolve `new IceServers(List.of(), "", "", 600)`.

- [ ] **Step 1: Testes que falham:** `coturnSemSegredoDe32CaracteresNaoSobe`, `cloudflareSemChaveOuTokenNaoSobe` (cada um ausente e em branco), `diagnosticoNaoMostraSegredoNemToken`, `vozDisponivelSoSemExigirRelayOuComProvedor` (as 6 combinações), e em `ConfiguracaoDeProdTest`: `producaoExigeRelay` (`duora.turn.somente-relay=true`) e `segredosMontadosVencemOAmbiente`, que sobe um contexto mínimo com o perfil `prod`, um diretório temporário com `duora.turnstile.segredo` e a variável antiga, e espera o valor do arquivo; com o diretório ausente ou vazio, vale a variável.
- [ ] **Step 2:** `./mvnw -q test -Dtest='ConfiguracaoTurnTest,ConfiguracaoDeProdTest,CoturnRestAdapterTest'` → FALHA.
- [ ] **Step 3: Implementar.** Dev: `duora.turn.provedor=${DUORA_TURN_PROVEDOR:nenhum}`. Prod: `spring.config.import=optional:configtree:/run/segredos/` e `duora.turn.somente-relay=true`. Nada mais lê `duora.turn.habilitado`.
- [ ] **Step 4:** verde. **Step 5:** commit `refactor(voz): escolher o provedor de TURN por configuração`.

### Tarefa 5: Credenciais do Cloudflare fora da transação

**Files:** Create `voz/infra/CredenciaisCloudflare.java`; Modify `voz/Chamadas.java`, `voz/web/CredenciaisController.java`, `docs/api-voz.md`; Test `voz/infra/CredenciaisCloudflareTest.java` (novo), `voz/VozApiTest.java`, `voz/VozSomenteRelayApiTest.java` (novo)

**Interfaces:** Consumes: Tarefa 4. Produces: `CredenciaisCloudflare implements CredenciaisTurn`, com fábrica `comTimeouts(RestClient.Builder, ConfiguracaoTurn.Cloudflare)` (3 s/5 s) no molde de `TurnstileVerificacao`; o JSON do contrato com `somenteRelay`.

- [ ] **Step 1: Testes que falham.** Com `MockRestServiceServer`: `pedeCredencialDe4HorasComOToken` (URL do spec, `Authorization: Bearer`, corpo `{"ttl":14400}`); `guardaSoServidoresTurnComCredencial` (resposta real com item só STUN e item com 6 URLs → 6 URLs `turn:`/`turns:`, usuário e credencial); `semServidorTurnEhFalha`, `respostaInvalidaEhFalha`, `erro401EhFalha`, `erro500EhFalha`, `tempoEsgotadoEhFalha` → todos `VOZ_FORA_DO_AR`; `logNaoMostraTokenNemCredencial`. Na API, com `somente-relay=true` e provedor `nenhum`: `abrirDevolve503SemAvisarAOutraPessoa` (nenhuma chamada gravada, nenhum evento publicado). Com um provedor falso: `credencialSaiForaDaTransacao` (durante `gerar`, `TransactionSynchronizationManager.isActualTransactionActive()` é falso) e `respostaDizSomenteRelay`. Em `VozApiTest`, `somenteRelay` é `false`.
- [ ] **Step 2:** `./mvnw -q test -Dtest='CredenciaisCloudflareTest,VozApiTest,VozSomenteRelayApiTest'` → FALHA.
- [ ] **Step 3: Implementar.** Em `credenciais`, a transação autoriza, consome a cota e devolve `repositorio.agora()`; `gerar` vem depois. `abrirRegistrando` confere `vozDisponivel()` antes de tudo.
- [ ] **Step 4:** verde. **Step 5:** commit `feat(voz): emitir credenciais TURN pelo Cloudflare`.

### Tarefa 6: Sinalização sem IP

**Files:** Create `voz/dominio/SinalSemEndereco.java`; Modify `voz/Chamadas.java`, ADR 0013 (emenda), `docs/api-voz.md`; Test `voz/dominio/SinalSemEnderecoTest.java` (novo), `voz/VozSomenteRelayApiTest.java`, `e2e/VozTurnIT.java`, `e2e/VozPagina.java`

**Interfaces, Produces:** `static Optional<SinalDeVoz> SinalSemEndereco.limpar(SinalDeVoz sinal)`; vazio = não publicar.

- [ ] **Step 1: Testes que falham** (`@ParameterizedTest`): candidatos `host` IPv4, IPv6 e `.local`, `srflx` e `prflx` → vazio; `relay` com `raddr 203.0.113.7 rport 50000` → `raddr 0.0.0.0 rport 0`, com o endereço do relay intacto; `relay` com `raddr` IPv6 → idem; candidato `null` e string vazia → passam; maiúsculas em `TYP HOST` → vazio; texto que não se parece com candidato → vazio. SDP com `host`, `srflx` e `relay` → só a linha `relay` limpa, `c=` e `a=rtcp:` com `0.0.0.0`, demais linhas e quebras `\r\n` idênticas, resultado aceito por `SinalDeVoz.Descricao`. Propriedade geral: nenhum dos IPs de participante da fixture aparece em nenhuma saída. Na API: candidato `host` com `somente-relay` → mesmo status de sucesso e nada publicado.
- [ ] **Step 2:** `./mvnw -q test -Dtest='SinalSemEnderecoTest,VozSomenteRelayApiTest'` → FALHA.
- [ ] **Step 3: Implementar** com lista do que pode passar (`relay`), nunca lista do que é barrado. Aplicar em `sinalizar` só com `somente-relay`; a cota continua sendo consumida.
- [ ] **Step 4: Ponta a ponta:** `VozTurnIT` com `duora.turn.provedor=coturn`, `duora.turn.somente-relay=true` e `sondas(false, false)`; guarda os eventos `voz.sinal` recebidos e afirma que todo candidato é `relay` com `raddr 0.0.0.0`. Passa só depois de integrar a frente 3: rodar na integração.
- [ ] **Step 5:** commit `feat(voz): nunca repassar o IP de quem está na chamada`.

### Tarefa 7: Navegador só por relay

**Files:** Modify `frontend/src/voz/{tipos,api,ConexaoDeVoz}.ts`; Test `ConexaoDeVoz.test.ts`, `api.test.ts` (novo)

**Interfaces, Produces:** `CredenciaisTurn { iceServers: ServidorIce[]; ttlSegundos: number; somenteRelay: boolean }`.

- [ ] **Step 1: Testes que falham:** `somenteRelayVaiParaOPeerConnection` (`criarPeerConnection` recebe `{ iceServers, iceTransportPolicy: "relay" }`); `semExigenciaUsaOPadrao` (`"all"`); `credencialSemSomenteRelayEhInvalida` (`analisarCredenciaisTurn` → `null`); `somenteRelaySemServidorNaoAbreConexao` (rejeita e `criarPeerConnection` não é chamado).
- [ ] **Step 2:** `cd frontend && npx vitest run src/voz` → FALHA. **Step 3:** implementar. **Step 4:** verde. **Step 5:** commit `feat(voz): usar só o relay quando o servidor mandar`.

### Tarefa 8: Queda, reconexão e fora do ar

**Files:** Modify `frontend/src/voz/useChamadaDeVoz.ts`; Test `useChamadaDeVoz.test.ts`

**Interfaces, Produces:**
```ts
export type SituacaoDaVoz = "conectando" | "conectada" | "reconectando" | "indisponivel" | "falhou";
export type FimDaChamada = "encerrada" | "nao-atendida";
// em EstadoChamadaDeVoz, no lugar de `conectando` e `conectada`:
situacao: SituacaoDaVoz | null;
fim: FimDaChamada | null;
export const TEXTO_VOZ_FORA_DO_AR = "A voz está fora do ar agora. Vocês podem continuar pelo chat.";
export const TEXTO_VOZ_VOLTOU = "A voz voltou. Ligue o microfone de novo para falar.";
```
- [ ] **Step 1: Testes que falham:** `quedaDeCincoSegundosReconecta` (`disconnected` por 5 s); `quedaDepoisDeConectadaReconecta` (`connected` → `failed` → `retomarChamada` chamada, `situacao` `reconectando`, depois `conectada`); `oscilacaoMostraReconectandoSemFecharTransporte` (`disconnected` → `connected`, a conexão não é fechada); `iniciaNoMaximoTresRetomadasPorQueda`; `responderARetomadaDoOutroNaoGastaNemZera`; `conexaoEstavelPor10sZeraAConta`; `educadoEsperaMais3sEDesisteSeOOutroRetomar`; `doisLadosCaindoJuntosPassamDeNoMaximoSeteCredenciais` (dois hooks ligados por um servidor falso); `voltaComMicrofoneDesligadoEAvisa` (só se estava ligado; `getUserMedia` não é chamado de novo); `foraDoArNaoTentaDeNovoSozinho` (credenciais com 503 → uma requisição, `indisponivel`); `limiteDeCredenciaisNaoTentaDeNovoSozinho` (429 → `falhou` com a mensagem do servidor); `abrirForaDoArMostraOTexto`; `fimRemotoMostraEncerrada`; `recusadaEExpiradaSaoNaoAtendida`; `corteLocalNaoDeixaFim`; `novaChamadaETrocaDeContextoLimpamOFim`. Os sete testes existentes seguem verdes, com `conectando`/`conectada` trocados por `situacao` e `timeoutLimitaQuatroTentativasTotais` mantido (1 início e 3 retomadas).
- [ ] **Step 2:** `npx vitest run src/voz/useChamadaDeVoz.test.ts` → FALHA. **Step 3:** implementar; a conta de retomadas iniciadas é por queda e vive num `ref`, separada do número da negociação. **Step 4:** verde. **Step 5:** commit `fix(voz): perceber a queda da chamada e reconectar`.

### Tarefa 9: Estados no painel

**Files:** Create `frontend/src/voz/EstadoDaVoz.tsx`, `EstadoDaVoz.test.tsx`; Modify `PainelDeVoz.tsx`; Test `PainelDeVoz.test.tsx`

**Interfaces:** Consumes: Tarefa 8. Produces: `EstadoDaVoz({ situacao, fim }: { situacao: SituacaoDaVoz | null; fim: FimDaChamada | null }): ReactElement | null`.

- [ ] **Step 1:** ler `frontend-design:frontend-design`, `impeccable` e `ui-ux-pro-max` e os três links do Mobbin no spec. Visual atual mantido: só a linha de estado é nova.
- [ ] **Step 2: Testes que falham:** um por linha da tabela do spec, com o texto exato, dentro de um único `role="status"`; `pontoEhDecorativo` (`aria-hidden`); `ligarMicrofoneInativoSemConexao` (`aria-disabled` e nenhum pedido ao clicar); `tentarDeNovoEEncerrarEmForaDoArEFalha`; `fimOfereceLigarDeNovo`; `umaSoRegiaoAnunciaCadaMudanca` (nenhum texto duplicado).
- [ ] **Step 3:** `npx vitest run src/voz` → FALHA. **Step 4:** implementar com os tokens existentes; animação do ponto só sem `prefers-reduced-motion`. **Step 5:** `npx vitest run src/voz src/conexao src/encontro && npx tsc -b && npx eslint src/voz && npx prettier --check src/voz` → verdes. **Step 6:** commit `feat(voz): mostrar o estado da chamada`.

### Tarefa 10: Comando único dos segredos

**Files:** Create `infra/bin/preparar-segredos`, `infra/testes/testar-preparar-segredos.sh`; Modify `infra/README.md`, `.github/workflows/ci.yml` (passo no job que roda `testar-verificar-host.sh`; se nenhum roda, no job Segurança)

**Interfaces, Produces:** `infra/bin/preparar-segredos`, sem argumentos; `DUORA_SSH` (padrão `stillon`), `DUORA_CF` (padrão `npx --yes cf@1.1.0`). Os nomes de arquivo são os do contrato.

- [ ] **Step 1: Teste que falha**, com `ssh` e `cf` falsos (o `ssh` falso executa o comando remoto num diretório temporário): grava os cinco arquivos com modo `0640`; `duora.turn.provedor` contém `cloudflare` e é o último do TURN a ser gravado; nenhuma saída nem argumento registrado pelos falsos contém os valores; SSH fora do ar → `cf` nem é chamado; chave TURN já gravada → não cria outra; gravação falha depois de criar a chave → tenta 3 vezes e, se não der, apaga a chave criada e diz isso; Turnstile negado → grava o TURN, sai com 0 e imprime `Turnstile: não foi possível`; chave do site e segredo são gravados juntos ou não são.
- [ ] **Step 2:** rodar → FALHA. **Step 3: Implementar.** Login: `cf auth login --scopes` com `calls.write`, `challenge-widgets.read` e a leitura da conta; `cf auth logout` no fim, por `trap`. Conferir os nomes reais com `npx cf@1.1.0 auth scopes --all`, `npx cf@1.1.0 realtime turn keys --help` e `npx cf@1.1.0 turnstile --help` (não precisam de login). Arquivo temporário com prefixo `..`, que o `configtree` ignora, e `mv` no fim. **Step 4:** verde e `shellcheck` limpo. **Step 5:** commit `feat(infra): preparar os segredos de produção com um comando`.

### Tarefa 11: Textos legais e fim do Coturn de produção

**Files:** Modify `src/main/resources/legal/privacidade.md`, `ConteudoLegalTest.java`, `infra/README.md`, `README.md`, `.env.exemplo`, `infra/testes/testar-verificar-host.sh`; Delete `infra/coturn/turnserver.prod.conf.modelo`, `infra/bin/montar-coturn`

- [ ] **Step 1: Teste que falha:** `privacidadeTrazOObrigatorio` passa a exigir `Backblaze`, `Cópias de segurança`, `cerca de 30 dias`, `cerca de 6 meses`, `a outra pessoa não vê seu IP`, `sem gravar`.
- [ ] **Step 2:** `./mvnw -q test -Dtest=ConteudoLegalTest` → FALHA.
- [ ] **Step 3:** textos: linha da tabela `| Cópias de segurança cifradas | cerca de 30 dias nas cópias do Duora; cerca de 6 meses na cópia geral do servidor |`; a frase "Sem garantia de apagamento imediato em backups ou WAL." vira "O que você apaga sai das cópias de segurança nesses prazos."; em Fornecedores, Cloudflare ganha "Retransmite o áudio das chamadas de voz, cifrado e sem gravar; assim, a outra pessoa não vê seu IP." e entra "**Backblaze:** guarda cópias de segurança cifradas, nos Estados Unidos.". `versao` = data do merge do PR B. Apagar o Coturn de produção, o caso 7 de `testar-verificar-host.sh` e as portas do README; `.env.exemplo` usa `DUORA_TURN_PROVEDOR=nenhum`.
- [ ] **Step 4:** `ConteudoLegalTest` e `infra/testes/testar-verificar-host.sh` → verdes; `git grep -nE 'montar-coturn|prod.conf.modelo|DUORA_TURN_HABILITADO|turn.habilitado'` só encontra documentos históricos. **Step 5:** commit `docs(legal): informar o relay da voz e os prazos dos backups`.

---

# Integração e entrega (sessão principal)

- [ ] **PR A:** revisar a frente 1; `/code-review`, `/security-review`, `/postgresql-code-review` e `/postgresql-optimization` (consultas do manifesto), `/design-skills:design-critique` (não há tela: registrar que não se aplica); abrir o PR com auto-merge.
- [ ] **PR B:** criar `ops-piloto-voz` da `main` atual e trazer as três branches; `VozTurnIT`, `VozIT` e `ClipeDeVozIT` no Chromium; as três revisões, com `design-critique` sobre capturas dos oito estados em 375 px e 1280 px; abrir o PR **sem** auto-merge até os passos de produção 3, 4 e 5 estarem feitos.
- [ ] **Produção, com o ok do dono:** passos 1 a 6 do spec, nessa ordem. Depois do passo 4, conferir que o app enxerga `/run/segredos` (só nomes, nunca valores).
- [ ] **Prova final:** `systemctl list-timers`, log do backup e JSON do teste reais; chamada entre duas contas com candidatos `relay` nos dois lados; site 200 e sem `WARN`/`ERROR` novo.
