# Etapa 5 (Núcleo Enxuto) + Certificação da Etapa 4 — Plano de Implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:subagent-driven-development` (recomendado) ou `superpowers:executing-plans` task a task. Steps usam checkboxes (`- [ ]`). Implementadores seguem `superpowers:test-driven-development` e fecham cada task com `superpowers:verification-before-completion`. Antes da Task 8, aplicar `domain-modeling` curto para `conexao/`.

**Goal:** certificar e (após confirmação) colocar a Etapa 4 (`7ac27805`) no ar em produção, e entregar a **Etapa 5 enxuta** em 2 PRs verticais limpos: encontro persistido com conta, tempo de 30 min, encerrar por acordo, sair unilateral, chat de texto com links seguros, envio de imagens mediante consentimento mútuo, denúncia/bloqueio básicos e decisão privada com conexão.

**Architecture:** reaproveita a base já revisada em `codex/etapa5-candidato-local` (`ebb67668`) sobre a `main` (`7ac27805`) e os testes de contrato preparados em `codex/etapa5-repositorio-testes` (`a3f30ff1`). O agregado `encontro/` persiste `estado` em `jsonb` (`V80`) com `UPDATE ... SET versao = versao + 1 WHERE id = ? AND versao = ?` (write-through) e convivência temporária com `V56` enquanto o fluxo anônimo legado protege os E2Es existentes. Chat (`V81`), imagens com consentimento (`V82`), decisão/conexão (`V83`–`V84`) e denúncia/bloqueio (`V85`–`V86`) ficam em tabelas e módulos próprios, reaproveitando `CanalDeEventos`, `Idempotencia`, `LimitesDeContaNova`, `ProcessadorDeImagem`, `ArmazemDeImagens`, `ModeracaoDeImagem` e `PoliticaDeRetencao` já presentes na `main`.

**Tech Stack:** Java 25 LTS, Spring Boot 4.2.0, `JdbcClient`, PostgreSQL 18 + Flyway, Bucket4j, libvips (`ProcessadorDeImagem`), ArchUnit, Testcontainers, React 19, TypeScript 6, Tailwind 4, Vite 8, Vitest, Playwright Java 1.65.1 + axe-core.

**Spec & Referências:**
- Spec de produto: `docs/superpowers/specs/2026-11-21-duora-social-design.md` (Etapa 5)
- Plano original completo (referência de contratos): `docs/superpowers/plans/2026-11-22-etapa-5-encontro.md`
- Contratos entre etapas: `docs/superpowers/plans/2026-11-22-contratos-entre-etapas.md`
- Plano anterior da 1ª fatia e transições: `.claude/continuacao-etapa5-20261201/plano-primeira-fatia.md` e `.superpowers/sdd/plano-primeira-fatia/backend/task4-transicoes/plano.md`

---

## Decisões de Brainstorming e Grill-Me

### Abordagens avaliadas
1. **Abordagem A (Escolhida) — 2 PRs enxutos (Fundação #5A + Comunicação/Segurança/Decisão #5B), cortando de 18 para 8 tasks:** entrega primeiro a fundação persistida e o ciclo de vida completo do encontro (validando `V80`, transições e P3 em produção/CI rápido), e em seguida entrega chat, imagens com consentimento mútuo, moderação básica e decisão privada.
2. **Abordagem B (Descartada) — 1 PR monolítico com todas as 8 tasks:** mistura migração de persistência (`V80`), `AcessoAFotoPadrao`, chat, upload de imagens, moderação e decisão num único diff difícil de revisar e de isolar regressões no CI.
3. **Abordagem C (Descartada) — Plano antigo de 18 tasks:** inclui dependência inexistente (`voz/` da Etapa 7 ainda não está na `main`) e sobrecarga de paridade (ONNX/Falconsai, quebra-gelos, cartão-postal, feedback, ações rápidas) fora do objetivo enxuto definido pelo dono.

### Decisões travadas pelo dono
- **Escopo enxuto (8 tasks):** entra o núcleo jogável e seguro — incluindo **envio de imagens mediante aceitação explícita dos dois** — sem nova fase dedicada de design visual (reaproveita tokens/estilos/tela existentes no modo Operate).
- **Trade-off explícito (imagens sem ONNX nesta onda):** imagens no encontro exigem aceite dos dois após aviso explícito, chegam **borradas** (toque para ver), passam pelo `ProcessadorDeImagem` (WebP q88, sem EXIF/GPS, máx 5 MB), podem ser desligadas por qualquer um a qualquer momento e denunciadas/ocultadas na hora; o ponto de extensão `ModeracaoDeImagem` (hoje `SemModeracaoDeImagem`) permanece conectado para plugar a triagem automática ONNX/Falconsai na onda posterior de moderação/paridade.
- **Regras de domínio mantidas:** P1 (chat/imagens visíveis só durante o encontro, retidos 30 dias só para denúncia), P2 (quem denuncia/bloqueia tem resposta `NAO` automática sem passar pela tela de decisão), P3 (foto borrada do perfil só para par em encontro ativo ou encerrado ≤ 24 h; bloqueio ⇒ `NENHUM`), P4 (encontro privado sem convidado grava só o criador em `participante_encontro`), D1 (decisão com `SIM`, `NAO` e `OUTRO_ENCONTRO`; recusa invisível).
- **Fora deste plano (Onda futura pós-Etapa 5 Enxuta):** módulo de voz e clipe de voz 60 s (Etapa 7), triagem NSFW ONNX/Falconsai + fluxo regulatório completo de abuso infantil (ECA art. 27), ações rápidas dentro da cena, alertas de contato/link/PIX/"Isso te incomodou?", quebra-gelos, cartão-postal e feedback pós-encontro.

## Global Constraints

- Raiz exclusiva: `/Users/01bipo/Documents/Projetos/Java/Duora` (worktrees, logs e temporários somente internos; manter os 105 worktrees atuais intactos).
- Base Git: `main` em `7ac27805` (PR #4 mesclado, CI pós-merge 6/6 verde, 0 PRs abertos).
- Migrações reservadas: **V80–V86** (`V80` encontro, `V81` mensagem, `V82` imagem, `V83` decisão, `V84` conexão, `V85` bloqueio, `V86` denúncia), respeitando `spring.flyway.out-of-order=false` (atual topo na `main` é `V58`).
- `encontro.dominio` e `conexao.dominio` 100% puros (sem Spring, JDBC nem Jackson — garantido por ArchUnit).
- `-Xlint:all -Werror`, Spotless (google-java-format), ESLint + Prettier sem avisos, TypeScript estrito sem `any`, textos em pt-BR, voz ativa e gênero neutro.
- **Mac 16 GB RAM:** rodar **1 comando pesado por vez** localmente (foco DB/HTTP e `./mvnw -q verify` em série); matriz completa de **6 jobs** (verify, imagem, visual e E2E em Chromium/Firefox/WebKit) roda em paralelo no GitHub Actions (CI) antes de cada merge.
- **Gate obrigatório de merge (PR #5A e PR #5B):** revisão independente + 100% dos testes passando sem `skip` + todos os checks do CI verdes.
- **Produção:** nenhuma alteração ou deploy no Coolify sem confirmação explícita do dono.

## Review Focus

1. **Recusa invisível (Foco 1):** `POST /api/encontros/{id}/decisao` retorna status e corpo idênticos byte a byte para `SIM`, `NAO` e `OUTRO_ENCONTRO`; `GET` nunca expõe a resposta do outro; quem disse `SIM` e não virou conexão não recebe nenhum evento.
2. **Reinício no meio do encontro (Foco 2):** ao reiniciar o contexto sobre o mesmo PostgreSQL, o encontro aberto volta com peças, versão e tempo restante; o vencido durante a parada encerra com `TEMPO_ESGOTADO`; `GET` não incrementa `versao`.
3. **Concorrência otimista (Foco 3):** duas ações simultâneas na mesma versão resultam em `409 VERSAO_OBSOLETA` com `Visao` relida e nenhuma perda silenciosa; falha de banco retorna `503 INDISPONIVEL` sem mutar o retrato em memória.
4. **Links seguros e idempotência (Foco 4 e 5):** `javascript:`, `data:`, `https://banco.com@golpe.example`, IDN cirílico (punycode) e URL > 2048 chars são neutralizados; reenvio com mesma `Idempotency-Key` grava uma única mensagem/pedido/decisão.
5. **Consentimento, EXIF e limpeza de imagens:** sem aceite dos dois ⇒ `409 IMAGENS_DESLIGADAS`; qualquer um desliga na hora; arquivo salvo sem EXIF/GPS; falha no commit apaga arquivo em disco no `afterCompletion`; bloqueio ou fora da janela 24 h corta acesso P3 à foto borrada.
6. **Segurança e encerramento opaco:** quem fica (em saída, denúncia, bloqueio ou suspensão) vê apenas `"O encontro terminou."` (`TERMINOU`), nunca o motivo real; conta de terceiro nunca lê nem muta encontro alheio mesmo com cookie antigo.

---

## Fase 0: Produção Etapa 4 (Diagnóstico concluído → Deploy sob confirmação)

**Diagnóstico somente leitura já comprovado:**
- `https://meetduora.com/actuator/health` ⇒ `200 UP`; `/entrar` ⇒ `last-modified: Sat, 28 Nov 2026 15:43:45 GMT`; `/encontrar` ⇒ `404 RECURSO_INEXISTENTE`.
- No Coolify (`painel.meetduora.com`), o app real que serve `https://meetduora.com` é **`Duora (Java) staging`** (`kdzrkasgghw5cnii0wudxwac`, env `staging`, status `Running`, Dockerfile `/Dockerfile`, repo `BipoXDXD/duora-java`, branch `main`, commit `HEAD`).
- O histórico de deploys dele só tem deploys **`Manual`**, sendo o último **`a2cbbbb`** (Etapa 3, em `2026-11-28 15:46:44 UTC`). O PR #4 (`7ac27805`) nunca foi implantado nele porque o webhook/auto-deploy estava desligado (tanto nele quanto no app antigo parado `1fffsyyqkvjvcsocvpmyhdm3`).

- [ ] **Passo 0.1 (AUTORIZADO):** acionar `Redeploy` em `kdzrkasgghw5cnii0wudxwac` no Coolify para colocar `main` (`7ac27805`, Etapa 4) em produção.
- [ ] **Passo 0.2:** validar pós-deploy (somente leitura): `GET https://meetduora.com/actuator/health` = `200 UP`, `GET https://meetduora.com/encontrar` = `200` (index.html com data atual), e logs de boot limpos sem erro de Flyway (`V54`–`V58`).
- [ ] **Passo 0.3 (opcional, sob confirmação):** validar comportamento do SSE `/api/eventos` no Traefik (> 60 s) e decidir limpeza dos labels/webhook do app antigo `1fffsyyqkvjvcsocvpmyhdm3` e renomeação cosmética de `kdzrkasgghw5cnii0wudxwac`.

---

## PR #5A — Fundação do Encontro (Tasks 1–4)

### Task 1: Consolidar base local da Etapa 5 sobre `main` (`7ac27805`)

**Files:**
- Branch de trabalho: `etapa-5a-fundacao` em worktree interno `.claude/worktrees/etapa-5a-fundacao` a partir de `main` (`7ac27805`)
- Incorporar commits de `codex/etapa5-candidato-local` (`ebb67668`) e os arquivos de contrato/teste de `codex/etapa5-repositorio-testes` (`a3f30ff1`: `RepositorioDeEncontros.java`, `EncontroGravado.java`, `ConflitoDePersistencia.java`, `RepositorioDeEncontrosJdbc.java`, `RepositorioDeEncontrosJdbcTest.java`, `FechamentoDeRecursos*.java`, `NoDePersistenciaDeTeste.java`, `v80-previsto.sql`)

**Interfaces:**
- Consome: `main` (`7ac27805`), `ebb67668`, `a3f30ff1`.
- Produz: árvore única compilável sobre `7ac27805` com 1ª fatia autenticada (`/encontro`, `/api/encontro`), compatibilidade temporária de `/` e `/api/sala*`, `RetratoJson`, consultas puras de `RegrasDoEncontro` e testes RED preparados da `V80`.

- [ ] **Step 1:** criar worktree limpo `.claude/worktrees/etapa-5a-fundacao` em `7ac27805`, integrar `ebb67668` e copiar seletivamente os 9 arquivos da `Task 3.2` de `a3f30ff1` sem regredir `ebb67668`.
- [ ] **Step 2:** rodar checagem focada em série (1 pesado por vez): `./mvnw -q test -Dtest=EncontroAutenticadoApiTest,RegrasTest,RegrasDoEncontroTest,RetratoJsonTest,FechamentoDeRecursosTest` e Vitest no front (`pnpm test`).
  - Expected: 0 falhas/erros/skips nos testes consolidados de `ebb67668`; `RepositorioDeEncontrosJdbcTest` ainda em RED esperado (stub).
- [ ] **Step 3:** commit limpo `chore(encontro): consolida base local da etapa 5 e plano enxuto sobre a main`.

---

### Task 2: Persistência `V80__encontro.sql`, `RepositorioDeEncontrosJdbc` e `CarregadorDeEncontros`

**Files:**
- Create: `src/main/resources/db/migration/V80__encontro.sql`
- Create: `src/main/java/bipotheking/net/duora/encontro/CarregadorDeEncontros.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/persistencia/RepositorioDeEncontrosJdbc.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/Encontro.java`, `Encontros.java`
- Test: `src/test/java/bipotheking/net/duora/encontro/persistencia/RepositorioDeEncontrosJdbcTest.java`, `src/test/java/bipotheking/net/duora/encontro/ReinicioDoEncontroTest.java`

**Interfaces:**
- Consome: `RepositorioDeEncontros`, `RetratoJson`, `RetratoGravado`, `ConflitoDePersistencia`, `BancoDeTeste`.
- Produz:
  - `V80`: tabelas `encontro(id uuid PK, origem text check ('PUBLICO','PRIVADO'), cenario_id text, convite_resumo text unique, versao bigint, estado jsonb, aberto_em timestamptz, termina_em timestamptz, encerrado_em timestamptz, motivo text)` + índice parcial `encontro_termino_aberto (termina_em) where encerrado_em is null`; `participante_encontro(encontro_id uuid FK encontro, conta_id uuid FK conta, assento char(1) check ('A','B'), ativo boolean, PK (encontro_id, conta_id), unique (encontro_id, assento))` + índice único parcial `um_encontro_ativo_por_conta (conta_id) where ativo` (P4: privado sem convidado grava só o criador).
  - `RepositorioDeEncontrosJdbc`: implementação real com `JdbcClient` (`inserir`, `salvar` via `UPDATE ... SET versao = versao + 1 ... WHERE id = ? AND versao = ?`, 0 linhas ⇒ `ConflitoDePersistencia`; `entrar` tratando violação do índice parcial ⇒ `409 JA_EM_ENCONTRO`; `sairTodos` setando `ativo = false`; `abertos()`).
  - `Encontro`: write-through antes de publicar o novo `Retrato`; consulta/presença não gravam; falha de banco ⇒ `503 INDISPONIVEL` preservando o retrato; `ConflitoDePersistencia` ⇒ relê e responde `409 VERSAO_OBSOLETA`.
  - `CarregadorDeEncontros` (`ApplicationRunner`): recarrega encontros abertos no boot e encerra os vencidos com `TEMPO_ESGOTADO`.

- [ ] **Step 1:** rodar `RepositorioDeEncontrosJdbcTest` (RED real contra PostgreSQL 18 via Testcontainers) e escrever `ReinicioDoEncontroTest` (`encontroVoltaComPecasVersaoETempo`, `encontroVencidoDuranteAParadaVaiADecisao`, `consultaNaoGrava`) + `EncontroAutenticadoApiTest.falhaDoBancoNaoMudaOEstado`.
- [ ] **Step 2:** criar `V80__encontro.sql`, implementar `RepositorioDeEncontrosJdbc`, ligar write-through em `Encontro`/`Encontros` (mantendo o legado anônimo funcional em paralelo) e criar `CarregadorDeEncontros`.
- [ ] **Step 3:** validar `EXPLAIN` das queries novas e rodar:
  `./mvnw -q test -Dtest=RepositorioDeEncontrosJdbcTest,ReinicioDoEncontroTest,EncontroAutenticadoApiTest,CicloDePareamentoTest,DuasInstanciasTest,ExclusaoApagaTudoDoPerfilTest`
  - Expected: 100% PASS, 0 skips.
- [ ] **Step 4:** commit `feat(encontro): persiste encontro em jsonb com versao otimista e recarga no boot`.

---

### Task 3: Transições puras de fase, duração 30 min, encerrar por acordo e sair unilateral

**Files:**
- Create: `src/main/java/bipotheking/net/duora/encontro/dominio/{DecisaoDoEncontro,RecusaDoEncontro,EncontroEncerrado}.java` (e `RetratoDoEncontro` ou integração em `Retrato` conforme `task4-transicoes/plano.md`)
- Create: `src/main/java/bipotheking/net/duora/encontro/{RelogioDosEncontros,MetricasDoEncontro}.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/dominio/{FaseDoEncontro,MotivoEncerramento,RegrasDoEncontro}.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/persistencia/RetratoJson.java`, `src/main/java/bipotheking/net/duora/encontro/{Encontro,Visao,EncontroController}.java`
- Create: `frontend/src/encontro/{PedidoDeEncerrar,SairDoEncontro}.tsx` + testes `*.test.tsx`
- Modify: `frontend/src/App.tsx`, `frontend/src/api/cliente.ts`
- Test: `src/test/java/bipotheking/net/duora/encontro/dominio/RegrasDoEncontroTest.java`, `src/test/java/bipotheking/net/duora/encontro/EncerramentoApiTest.java`

**Interfaces:**
- Consome: `FaseDoEncontro`, `LimitesDoEncontro`, `RepositorioDeEncontros`, `CanalDeEventos`, `Idempotencia`, `VetosDePar`.
- Produz:
  - `RegrasDoEncontro`: `registrarPresenca`, `pedirEncerramento`, `responderPedido`, `sair`, `vencer` (30 min encontro, 5 min aviso final, 30 min convite sem convidado, 60 s pedido de encerrar, 60 s ausência após pareamento ⇒ `CANCELADO`). `MotivoEncerramento.paraQuemFicou()` expõe só `TEMPO_ESGOTADO` e `ACORDO`; `SAIU`/`DENUNCIA`/`BLOQUEIO`/`SUSPENSAO` viram `TERMINOU`.
  - `EncontroEncerrado(String encontroId, ParDeContas par, MotivoEncerramento motivo, Optional<ContaId> quem, Instant em)` publicado via `ApplicationEventPublisher` dentro da transação (ouvinte transacional em `pareamento` veta par em `SAIU`; `MetricasDoEncontro` pós-commit; pronto para ouvintes da Task 8 e da futura Etapa 7 `voz`).
  - Rotas: `POST /api/encontro/encerrar` (com `Idempotency-Key`), `POST /api/encontro/encerrar/resposta` `{ "aceito": bool }`, `POST /api/encontro/sair` (`204` idempotente). Fora da fase ⇒ `409 ACAO_DE_ENCONTRO_INVALIDA`.
  - Eventos duráveis: `encontro.estado`, `encontro.aviso` (`{ "restanteSegundos": 300 }` uma única vez), `encontro.encerrado` (`{ "encontroId", "motivo", "decisao" }`).
  - `RelogioDosEncontros` (`@Scheduled` a cada 5 s com `Clock`).
  - Front: `PedidoDeEncerrar` ("{apelido} quer encerrar o encontro agora." com "Encerrar" e "Continuar") e `SairDoEncontro` ("Sair agora? Você vai direto para a sua decisão."), mantendo `Cronometro` só nos 5 min finais.

- [ ] **Step 1:** escrever testes RED de domínio (`RegrasDoEncontroTest`) e API (`EncerramentoApiTest`).
- [ ] **Step 2:** implementar domínio puro + codec de fase nativa em `RetratoJson` (compatível com formato 1) + `Encontro`/`EncontroController`/`RelogioDosEncontros`/`MetricasDoEncontro`.
- [ ] **Step 3:** implementar e testar `PedidoDeEncerrar.tsx` e `SairDoEncontro.tsx` no Vitest (`pnpm test`, `pnpm lint`, `pnpm build`).
- [ ] **Step 4:** rodar `./mvnw -q test -Dtest=RegrasDoEncontroTest,EncerramentoApiTest,EncontroAutenticadoApiTest,ArquiteturaTest` → 100% PASS.
- [ ] **Step 5:** commit `feat(encontro): fases seladas, duracao de 30 min, encerrar por acordo e sair unilateral`.

---

### Task 4: Regra P3 de foto borrada no servidor, ADR e Gate do PR #5A

**Files:**
- Create: `docs/adr/0011-encontro-em-jsonb-com-write-through.md`
- Modify: `src/main/java/bipotheking/net/duora/perfil/AcessoAFotoPadrao.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/Encontros.java` (consulta `compartilhamEncontroAtivoOuRecente(ContaId a, ContaId b, Duration janela24h)`)
- Test: testes de acesso à foto em `src/test/java/bipotheking/net/duora/perfil/` (`estranhoNaoVeFotoBorrada`, `parDoEncontroVeABorrada`, `parEncerradoHaAte24hVeABorrada`, `parEncerradoHaMaisDe24hNaoVe`)

**Interfaces:**
- Consome: `participante_encontro` + `encontro.encerrado_em` (`V80`), `ConsultaDeContas`.
- Produz: `AcessoAFotoPadrao` aplicando P3 (titular ⇒ `NITIDA`; par de encontro ativo ou encerrado ≤ 24 h ⇒ `BORRADA`; demais ⇒ `NENHUM`), e `Visao` devolvendo `parceiro.fotoBorradaUrl` ou `null` (silhueta) de forma coerente com P3.

- [ ] **Step 1:** escrever testes RED de P3 no módulo `perfil/` e ajustar testes antigos que pressupunham qualquer conta autenticada vendo foto borrada.
- [ ] **Step 2:** implementar a consulta em `Encontros`/repositório e atualizar `AcessoAFotoPadrao` + escrever `docs/adr/0011-encontro-em-jsonb-com-write-through.md`.
- [ ] **Step 3:** rodar gate local em série (1 pesado por vez): `./mvnw -q verify` (Java + frontend + ArchUnit + Spotless + tamanho JS inicial).
  - Expected: exit 0, 0 falhas, 0 erros, 0 skips.
- [ ] **Step 4:** commit `feat(perfil): restringe foto borrada ao par do encontro ativo ou encerrado em 24h` + `docs(adr): registra persistencia do encontro em jsonb`.
- [ ] **Step 5 (Gate PR #5A):** revisão independente do diff completo → push da branch `etapa-5a-fundacao` → abrir PR #5A → aguardar **6/6 jobs verdes no CI** (verify, imagem, visual 2+22, E2E Chromium/Firefox/WebKit sem skip) → merge na `main`.

---

## PR #5B — Comunicação, Segurança e Decisão (Tasks 5–8)

*(Parte da `main` já com o PR #5A mesclado, em worktree limpo `.claude/worktrees/etapa-5b-comunicacao-decisao`.)*

### Task 5: Chat do encontro com links seguros

**Files:**
- Create: `src/main/resources/db/migration/V81__mensagem_encontro.sql`
- Create: `src/main/java/bipotheking/net/duora/web/texto/{Links,Segmento,TextoDeUsuario}.java`
- Create: `src/main/java/bipotheking/net/duora/encontro/{ChatDoEncontro,MensagemVisao,SegmentoVisao,ChatDoEncontroController,RetencaoDoChatDoEncontro}.java`
- Create: `frontend/src/encontro/{ChatDoEncontro,MensagemComLinks,AvisoDeSaida}.tsx` + `*.test.tsx`
- Test: `web/texto/{LinksTest,TextoDeUsuarioTest}.java`, `encontro/{ChatDoEncontroApiTest,RetencaoDoChatDoEncontroTest}.java`

**Interfaces:**
- Consome: `Encontro`/`Encontros` (PR #5A), `CanalDeEventos`, `Idempotencia`, `LimiteDeTaxa` (`chat-encontro`: 5/`PT10S`), `LimitesDeContaNova.consumir(autor, MENSAGEM)`, `PoliticaDeRetencao`.
- Produz:
  - `V81`: `mensagem_encontro(id uuid PK, seq bigint identity unique, encontro_id uuid FK cascade, autor uuid FK, tipo ('TEXTO','IMAGEM'), texto 1..500, imagem_id uuid, criada_em timestamptz)` + índice `(encontro_id, seq)`.
  - `TextoDeUsuario.validar(String, int)` (strip, 1..500 code points, bloqueia controles e bidi ⇒ `422 TEXTO_INVALIDO`) e `Links.segmentar(String)` (só `http`/`https`, sem userinfo, ≤ 2048 chars, `IDN.toASCII` em minúsculas, sem preview server-side).
  - Rotas: `POST /api/encontro/mensagens` (com `Idempotency-Key` ⇒ `201`), `GET /api/encontro/mensagens?depois=<seq>` (até 100). Fora de `EmAndamento` ⇒ `409 ENCONTRO_SEM_CHAT`. Evento durável `chat.encontro.mensagem`.
  - `RetencaoDoChatDoEncontro`: `P30D` após `encontro.encerrado_em`, lotes de 1000.
  - Front: `MensagemComLinks` (domínio em `<strong>`), `AvisoDeSaida` (`role="dialog"`, `rel="noopener noreferrer nofollow ugc"`, `target="_blank"`), `Idempotency-Key` estável por tentativa e deduplicação em `aoReconectar`.

- [ ] **Step 1:** escrever testes RED (`LinksTest`, `TextoDeUsuarioTest`, `ChatDoEncontroApiTest`, `RetencaoDoChatDoEncontroTest`, Vitest).
- [ ] **Step 2:** criar `V81__mensagem_encontro.sql`, implementar backend e frontend.
- [ ] **Step 3:** rodar testes focados Java + Vitest → 100% PASS.
- [ ] **Step 4:** commit `feat(encontro): adiciona chat de texto com links seguros e retencao de 30 dias`.

---

### Task 6: Envio de imagens com consentimento mútuo dos dois

**Files:**
- Create: `src/main/resources/db/migration/V82__imagem_encontro.sql`
- Create: `src/main/java/bipotheking/net/duora/encontro/{ImagensDoEncontro,ImagensDoEncontroController,ImagemVisao,RetencaoDasImagensDoEncontro}.java`
- Modify: `src/main/java/bipotheking/net/duora/encontro/dominio/Retrato*.java`, `RetratoJson.java`, `Encontro.java`, `Visao.java`, `MensagemVisao.java`
- Create: `frontend/src/encontro/{ImagensDoEncontro,AvisoDeImagens,ImagemBorrada}.tsx` + `*.test.tsx`
- Test: `encontro/{ImagensDoEncontroApiTest,RetencaoDasImagensDoEncontroTest}.java`

**Interfaces:**
- Consome: `ProcessadorDeImagem` (WebP q88, sem EXIF/GPS, maior lado 1600 px + borrada; 413/415/422), `ArmazemDeImagens` (categoria `"encontro"`), `ModeracaoDeImagem` (seam já existente na `main`, hoje `SemModeracaoDeImagem`), `LimiteDeTaxa` (`imagem-encontro`: 5/`PT10M`), `LimitesDeContaNova.consumir(autor, IMAGEM)`.
- Produz:
  - `V82`: `imagem_encontro(id uuid PK, encontro_id uuid FK cascade, autor uuid FK, largura int, altura int, criada_em timestamptz)`, `imagem_oculta(imagem_id uuid FK cascade, conta_id uuid FK, PK)`, FK `mensagem_encontro.imagem_id → imagem_encontro(id)`.
  - `Visao.imagens` = `{ "voce", "parceiro", "habilitadas" }`.
  - Rotas: `POST /api/encontro/imagens/consentimento` `{ "aceito": bool }` ⇒ `200 Visao`; `POST /api/encontro/imagens` multipart ⇒ `201 MensagemVisao` (exige `habilitadas`, senão `409 IMAGENS_DESLIGADAS`; falha no commit ⇒ apaga arquivo no `afterCompletion`); `GET /api/encontro/imagens/{id}/{borrada|nitida}` (`image/webp`, `Cache-Control: private, no-store`, `nosniff`; só participante em `EmAndamento` e não oculta ⇒ senão `404`).
  - `RetencaoDasImagensDoEncontro`: `P30D` após encerramento, removendo linhas e arquivos pós-commit.
  - Front: `AvisoDeImagens` (texto fixo + checkbox "Entendi as regras"), "Desligar imagens" sempre visível quando ligadas, `ImagemBorrada` com "Ver imagem" e "Denunciar imagem".

- [ ] **Step 1:** escrever testes RED (`ImagensDoEncontroApiTest`, `RetencaoDasImagensDoEncontroTest`, Vitest).
- [ ] **Step 2:** criar `V82__imagem_encontro.sql`, implementar backend e frontend.
- [ ] **Step 3:** rodar testes focados Java + Vitest → 100% PASS.
- [ ] **Step 4:** commit `feat(encontro): imagens com consentimento mutuo, borradas e retencao de 30 dias`.

---

### Task 7: Denúncia e bloqueio básicos

**Files:**
- Create: `src/main/resources/db/migration/V85__bloqueio.sql`, `V86__denuncia.sql`
- Create: `src/main/java/bipotheking/net/duora/conta/SuspensaoDeContas.java` + implementação mínima JDBC (`estado = 'SUSPENSA'` + `Sessoes.revogarTodas`)
- Create: `src/main/java/bipotheking/net/duora/moderacao/{Bloqueios,Denuncias,NovaDenuncia,MotivoDenuncia,ContextoDenuncia,TipoDeContextoDenuncia,ResolvedorDeContexto,ContextoResolvido,BloqueioRegistrado,DenunciaRegistrada,ModeracaoController,CodigoModeracao}.java`
- Create: `src/main/java/bipotheking/net/duora/conexao/RegistroDeDecisaoAutomatica.java`
- Create: `src/main/java/bipotheking/net/duora/encontro/{EfeitosDaModeracaoNoEncontro,ContextosDeDenunciaDoEncontro}.java`
- Modify: `src/main/java/bipotheking/net/duora/perfil/AcessoAFotoPadrao.java` (bloqueio em qualquer sentido ⇒ `NENHUM`)
- Create: `frontend/src/moderacao/{AcoesDeSeguranca,DenunciarDialogo,BloquearDialogo}.tsx` + teste
- Test: `moderacao/{DenunciaApiTest,BloqueioApiTest}.java`

**Interfaces:**
- Consome: `Encontro.encerrarPor`, `VetosDePar`, `Sessoes.revogarTodas`, `imagem_oculta`, `LimiteDeTaxa` (`denuncia`: 10/`PT1H`).
- Produz:
  - `V85` (`bloqueio`, `quem <> alvo`, índice em `alvo`) e `V86` (`denuncia`, motivos `PARECE_MENOR|IMAGEM_SENSIVEL|ASSEDIO|SPAM_OU_GOLPE|OUTRO`, unique `(denunciante, contexto_tipo, contexto_ref)`).
  - Rotas: `POST /api/denuncias` ⇒ `201 { "registrada": true, "id" }`; `POST /api/bloqueios` ⇒ `204`. Denunciado sempre resolvido no servidor (`ResolvedorDeContexto` para `ENCONTRO`, `MENSAGEM_ENCONTRO`, `IMAGEM_ENCONTRO`).
  - Na mesma transação: grava, veta par, chama `RegistroDeDecisaoAutomatica` (P2), oculta imagem denunciada, suspende imediatamente se `PARECE_MENOR`, encerra encontro com `DENUNCIA`/`BLOQUEIO`/`SUSPENSAO` (outro vê só `TERMINOU`).
  - Front: `AcoesDeSeguranca` ("Sair", "Denunciar", "Bloquear") sempre visíveis no topo.

- [ ] **Step 1:** escrever testes RED (`DenunciaApiTest`, `BloqueioApiTest`, Vitest).
- [ ] **Step 2:** criar `V85`/`V86`, `SuspensaoDeContas`, `moderacao/`, listeners e UI `AcoesDeSeguranca`.
- [ ] **Step 3:** rodar testes focados Java + Vitest → 100% PASS.
- [ ] **Step 4:** commit `feat(moderacao): denuncia e bloqueio basicos com efeito imediato no encontro`.

---

### Task 8: Decisão privada, Conexão, Tela montada, Exclusão de conta e E2E completo (Gate PR #5B)

**Files:**
- Create: `src/main/resources/db/migration/V83__decisao_encontro.sql`, `V84__conexao.sql`
- Create: `src/main/java/bipotheking/net/duora/conexao/dominio/{Resposta,DesfechoDaDecisao,RegrasDeDecisao}.java`
- Create: `src/main/java/bipotheking/net/duora/conexao/{Decisoes,DecisaoController,PrazoDeDecisao,Conexoes,Conexao,AbreDecisaoAoEncerrar,ConexaoAoExcluirConta,CodigoConexao}.java`
- Create: `src/main/java/bipotheking/net/duora/encontro/EncontroAoExcluirConta.java`
- Create: `frontend/src/conexao/DecisaoTela.tsx`, `frontend/src/encontro/{TelaDoEncontro,CabecalhoDoEncontro,useEncontro}.tsx|ts` + testes
- Modify: roteador (`/encontro`, `/encontros/:id/decisao`), `.claude/handoff/_mapa.md`
- Test: `conexao/dominio/RegrasDeDecisaoTest.java`, `conexao/DecisaoApiTest.java`, `encontro/EncontroAoExcluirContaTest.java`, `e2e/{JornadaDoEncontroIT,RecusaInvisivelIT,SaidaEModeracaoIT,ImagensDoEncontroIT,EncontroPagina}.java`, `e2e/AxeIT.java`

**Interfaces:**
- Consome: `EncontroEncerrado`, `RegistroDeDecisaoAutomatica`, `VetosDePar`, `CanalDeEventos`, `Idempotencia`, `AoExcluirConta`, `ArmazemDeImagens`.
- Produz:
  - `V83` (`decisao_encontro`) e `V84` (`conexao` com `conta_menor < conta_maior` e índice único parcial `uma_conexao_ativa_por_par where desfeita_em is null`).
  - `RegrasDeDecisao`: `SIM`+`SIM` ⇒ `CONEXAO`; qualquer `NAO` ⇒ `VETO`; ausente ⇒ `PENDENTE`; resto ⇒ `REENCONTRO_LIBERADO`.
  - `POST /api/encontros/{id}/decisao` (`Idempotency-Key`) ⇒ sempre `200 { "registrada": true }` (byte a byte idêntico, Foco 1); `GET /api/encontros/{id}/decisao` nunca expõe resposta do outro; `PrazoDeDecisao` (24 h ⇒ `NAO` automático + veto `SEM_DECISAO`).
  - `useEncontro()`: `Visao` pelo SSE `encontro.estado` com fallback automático para polling ETag após 10 s desconectado; `CabecalhoDoEncontro` com foto borrada/silhueta, `Cronometro` e `AcoesDeSeguranca`; layout responsivo (≤ 640 px aba "Conversa" ao lado de "Cenário").
  - `EncontroAoExcluirConta` e `ConexaoAoExcluirConta` apagando/encerrando tudo sem órfãos.

- [ ] **Step 1:** escrever testes RED (`RegrasDeDecisaoTest`, `DecisaoApiTest` incluindo `respostaIdenticaParaSimNaoEOutro` e `simSimultaneoCriaUmaConexaoSo`, `EncontroAoExcluirContaTest`, Vitest `DecisaoTela`/`TelaDoEncontro`/`useEncontro`).
- [ ] **Step 2:** criar `V83`/`V84`, implementar `conexao/`, `EncontroAoExcluirConta`, `DecisaoTela`, `TelaDoEncontro` e `useEncontro`.
- [ ] **Step 3:** escrever ITs E2E (`JornadaDoEncontroIT`, `RecusaInvisivelIT`, `SaidaEModeracaoIT`, `ImagensDoEncontroIT`, casos Axe) e atualizar `.claude/handoff/_mapa.md`.
- [ ] **Step 4:** rodar gate local em série (1 pesado por vez): `./mvnw -q verify` + `./mvnw -q -Pe2e verify -Dit.test=JornadaDoEncontroIT,RecusaInvisivelIT,SaidaEModeracaoIT,ImagensDoEncontroIT` (Chromium).
  - Expected: exit 0, 0 falhas, 0 skips.
- [ ] **Step 5 (Gate PR #5B):** revisão independente completa → push da branch `etapa-5b-comunicacao-decisao` → abrir PR #5B → **6/6 jobs verdes no CI** (incluindo 3 navegadores + visual 2+22 + imagem) → merge na `main`.


---

## Nota de Execução e Divisão PR #5A vs. PR #5B (Atualizado em 2026-12-02)

- **PR #5A (Tasks 1–4, concluído nesta branch em `JdbcClient`):** V80 em JSONB + write-through ([ADR 0011](../../adr/0011-encontro-em-jsonb-com-write-through.md)), ciclo de vida de 30 min / aviso final / presença 60 s / encerramento por acordo / veto automático de saída e regra de visibilidade P3 (`RelacaoParaFoto` + `Visao.Parceiro.fotoBorradaUrl`).
- **PR #5B (Tasks 5–8 em diante, próximo PR após merge do PR #5A):** implementação dos módulos novos isolados (`chat`, `moderacao`, `conexao`) já adotando **Spring Data JPA + Hibernate** com os guardrails da [ADR 0012](../../adr/0012-jpa-e-hibernate-em-modulos-novos.md) (`open-in-view=false`, `ddl-auto=validate`, Flyway como autoridade, entidades restritas a `..infra..` + guarda ArchUnit).
