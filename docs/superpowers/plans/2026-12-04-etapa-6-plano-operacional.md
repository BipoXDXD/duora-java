# Etapa 6 — Plano operacional coordenador: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Entregar conexões e chat persistente, extensões privadas e fundação de voz nos dois contextos, em percursos menores, preservando Q1–Q8.

**Architecture:** O núcleo fecha revogação, guardas e contratos compartilhados; extensões os consomem; voz vem na frente posterior. PostgreSQL coordena estado entre JVMs, JPA fica na infraestrutura dos donos novos e o JDBC legado participa das transações existentes. Os subplanos contêm arquivos, assinaturas, assertions e comandos; o índice coordena dependências/autoria.

**Tech Stack:** Java 25; Spring Boot 4.2.0; Spring Data JPA 4.2.0; Hibernate ORM 7.4.15.Final; Jakarta Persistence 3.2.0; PostgreSQL 18/Flyway; React/TypeScript, Vitest e Playwright existentes.

**Spec:** [desenho confirmado para planejamento, Q1–Q8](../specs/2026-12-04-etapa-6-conexoes-chat-e-voz-design.md); [contratos vigentes](2026-11-22-contratos-entre-etapas.md), [ADR 0012](../../adr/0012-jpa-e-hibernate-em-modulos-novos.md), [ADR 0010](../../adr/0010-estado-compartilhado-de-salas-e-streams.md) e [gates](../../gates-de-merge.md).

## Estado de execução e pausa solicitada

O usuário aprovou o plano integral e depois pediu pausa ao fechar o incremento em andamento, para continuar a coordenação no Claude ou Antigravity devido ao limite semanal. Não iniciar novas frentes durante essa pausa; conservar o escopo já aprovado para a retomada humana.

N1–N6 e E1–E5 estão implementados, com verificações focadas e revisão independente aprovadas. E5 foi integrado em `7af1db4a`: 14 casos entre JVMs e oito casos em cada Chromium/Firefox/WebKit. F3 (`3272e4be`) corrigiu a ordem da sessão/decisão e revalidação de replay; 48 testes funcionais e 23 de arquitetura aprovados em comandos separados, revisão aprovada. V5a foi antecipada: política de microfone e isolamento documental (`239201ce` + fix `dec261c3`, integrado `e733b4c0`); P2 de prefixos codificados resolvido e re-review aprovada, 45 testes router e qualidade aprovados; 48 Java anteriores permanecem com fontes iguais. V5a não é a mídia de V5.

V1 permanece separada na branch `codex/voz-a`, checkpoint `10eadc3c`, **PENDENTE**: spike local R5 aprovado em UDP/TCP, relay/energia e quatro recusas autenticadas; porém a fixture Compose de autenticação pelo adapter terminou a rodada final com 35/36 casos aprovados e uma falha em PREPARACAO. Não atribuir o PASS do spike ao adapter/aplicativo. V2–V8 não foram executadas, exceto a subentrega V5a.

As listas e declarações de ausência de execução abaixo registram a autoria original do planejamento. Acompanhamento local: `.superpowers/sdd/execucao-etapa6/ledger.md`; retomada humana nos arquivos locais CONTINUACAO.md e docs/HANDOFF/retomada-duora.md. A matriz integral do candidato atual, revisão final, CI/PR/merge e validação operacional continuam pendentes. Produção/TURN público e aparelho físico em 4G permanecem fora desta execução local.

## Global Constraints

- Planejamento documental; nesta tarefa não foram iniciados implementação, bootstrap, testes ou operação em produção. Base observada: `main`, `cbe96ed73e250bff0f86cd3e8e37ad1b1b6180f0`. A revisão do plano antecede implementação; o método SDD já escolhido permanece.
- “Não lidas pertencem somente ao receptor; não existe confirmação de leitura para a outra pessoa.” Histórico desfeito invisível aos dois; retenção até 30 dias para denúncia, depois expira. Exclusão remove mensagens do autor; evidência tem política própria.
- “Push opcional; silêncio das 22h às 8h, em `America/Sao_Paulo`.” Lembretes após 24h/48h, às 19h, um por pendência e pessoa/dia. “Ocultar e silenciar avisos são independentes.” Ativação operacional separada.
- Texto de 1–1000 code points, sem imagem; eventos/idempotência do novo chat guardam referências, conteúdo exige ACL atual. Revogação impede nova autorização depois do commit; não recolhe bytes previamente autorizados/em voo.
- Entidades/repositórios em `..infra..`, domínio puro/DTOs; OSIV falso, `ddl-auto=validate`, Flyway exclusivo e um escritor por tabela. Preservar legado, stack, assets, lockfiles e hooks/CAS final da conta.
- Minors independentes seguem ciclo próprio; imagens/vídeo/grupos/painel administrativo e migração geral do legado ficam fora. Sem novo serviço, instalação, gasto ou deploy automático.

## Review Focus

1. Estado gerenciado anterior à revogação: não ressuscita vínculo — `alteracaoGerenciadaNaoReverteRevogacaoNativa`, N1; exclusão preserva CAS, N5.
2. Sequência menor pendente, rollback e recuperação de 250 itens: nenhum confirmado perdido — `enviosEsperamCommit`/`recupera250ComGaps`, N2/N6.
3. Timeout/replay depois da revogação: referência não revela texto — `retryEReplayRevalidamAConexao`, N2; cache tardio invalidado, N6.
4. Abas/processadores concorrentes: preferências independentes e cota/claim persistentes — `ocultarEAlterarAvisosPreservamColunasIndependentes`, E1; `claimVencidoPodeSerRetomado`, E3; `reinicioNaoRelembraMesmaPendencia`, E4.
5. Voz revogada/cliente substituído: sinal negado e tracks fechadas — `revogarContraSinalNaoAutorizaAposCommit`, V3; `donoSubstituidoFechaTracks`, V5; consentimento sem upload automático, V6/V7.

---

## Fontes executáveis e reservas

1. [Núcleo N1–N6](2026-12-04-etapa-6-nucleo-operacional.md): protocolo global, texto, consultas, leitura, segurança e percurso.
2. [Extensões E1–E5](2026-12-04-etapa-6-extensoes-operacional.md): preferências, convite, push opcional e lembretes.
3. [Fundação e integração de voz V1–V8](2026-12-04-fundacao-voz-operacional.md): frente posterior ao núcleo/extensões.

O [complemento JPA J1–J7](2026-12-04-etapa-6-adaptacao-jpa.md), o [legado da Etapa 6](2026-11-22-etapa-6-conexoes-chat.md) e o antigo plano da Etapa 7 são registros de estudo/históricos. Não executar sequências, APIs ou faixas divergentes. Contratos transversais prevalecem.

Reserva documental, **sem migrations aplicadas**: V100 mensagens (já com tipo/convite/FK `SET NULL`); V101 leituras; V102 evidência textual e `denuncia.resolvida_em`; V103 preferências; V104 claims/cadências/lembretes; V105 chamadas; V106 ocupação/clientIds/cotas; V107 clipes. V108–V119 livres; V70–V79 histórica fechada, sem out-of-order abaixo de V86.

N2 define o DTO único `MensagemDaConexaoVisao`, SSE `{conexaoId,mensagemId,seq}` e retry por referência; E2 consome sem repetir ALTER de V100. Guardas/releituras seguem N1. Voz fixa lease 30s/heartbeat 10s/negociação, cliente em RAM e sinais dirigidos sem replay.

## Matriz de entregas e autoria

N/E: A = domínio/APIs; B = frontend/UX; C = jobs/segurança/integração. Voz usa a divisão do próprio plano: Voz-A = TURN/metadados; Voz-B = autorização/REST; Voz-C = mídia/buffer/evidência após repasse. São papéis por frente, sem exigir autores adicionais simultâneos.

| Tarefa | Depende de | Dono | Critério de aceite adicional aos gates |
| --- | --- | --- | --- |
| N1 Revogação e ordem global | Base vigente | A | Versão antiga rejeitada; rollback/locks/CAS preservados. |
| N2 Texto, referência e retry | N1 | A | Mensagem/evento/marcador atômicos; ACL no retry; Unicode/taxa. |
| N3 Lista, perfil/foto, cursor | N2 | A | Lista sem N+1; 250 itens; foto revogada negada. |
| N4 Leitura do receptor | N2/N3 | A | Marco monotônico por conversa; evento só à própria pessoa. |
| N5 Denúncia/exclusão/retenção | N1/N2 | C | Snapshot restrito; exclusão/CAS; 30 dias e lotes corretos. |
| N6 Percurso e integração | N1–N5 | B; C nos ITs | Recarga, cache tardio, teclado e duas JVMs/reinício. |
| E1 Preferências | Núcleo integrado | A; B na UI | Defaults, colunas independentes e ocultas fora do principal. |
| E2 Próximo encontro | E1/N2/N1 | A; B na UI | Convite/ingresso único; rollback/cotas; histórico com FK nula. |
| E3 Push de mensagem | E1/N2 | C | Claim recuperável; cadência; reautorização antes da rede. |
| E4 Lembrete | E2/E3 | C; B na UI | 24h/48h, 19h, pendência estável e quota diária atômica. |
| E5 Jornada integrada | E1–E4 | B; C nos ITs | Abas, navegação local, mobile/axe e duas JVMs. |
| V1 TURN local/spike | Núcleo/extensões integrados | Voz-A | Relay real/energia; credencial inválida/vencida recusada. |
| V2 Estado/ocupações/cotas | V1; N1 | Voz-A | Exclusividade entre JVMs, hora PG, lease/negociação e cotas. |
| V3 Autorizar/revogar | V2/N1 | Voz-B | Cortes transacionais, sessão/exclusão e rollback. |
| V4 REST/sinal/push | V3/E3 | Voz-B | Cliente/negociação/contexto filtrados antes do envio. |
| V5 WebRTC/interface | V4 | Voz-C | Captura voluntária, autoplay/recusa e tracks liberadas. |
| V6 Buffer/consentimento | V5 | Voz-C | 60s em RAM; WAV recebido; zero upload sem consentimento. |
| V7 Evidência restrita | V6/N5 | Voz-C após repasse | Janela/limites/admin; retenção comum após resolução. |
| V8 Integração/relay/Android | V1–V7 | Coordenador | Três motores, relay/áudio e Android local; sem certificar 4G. |

## Ondas, arquivos e capacidade

- [ ] **Preparação:** após revisão do plano, confirmar Git/head/base/WIP e capacidade; preservar cinco pastas históricas `.claude` e manifestar alterações antes de criar área isolada. Novas worktrees, se necessárias, ficam dentro da raiz original, uma por autor; nenhuma foi criada agora.
- [ ] **Núcleo:** A fecha N1 antes de novos escritores; segue N2→N3→N4. B desenvolve área frontend de N6 pelos contratos publicados; C prepara N5 isolado e integra depois de N2. ITs finais aguardam N1–N5.
- [ ] **Extensões:** A assume backend E1→E2; B assume somente arquivos frontend correspondentes; C desenvolve E3→E4 após os contratos/dependências. E5 integra as áreas concluídas.
- [ ] **Voz:** depois de núcleo/extensões, Voz-A fecha V1/V2; Voz-B segue V3/V4; Voz-C prepara V5/V6 contra contratos e integra após V4, depois V7. Coordenador executa V8 numa área distinta; revisão independente continua obrigatória.
- [ ] **Revisão:** entre incrementos e no conjunto, revisor diferente dos autores examina contratos, regressões e segurança; resolver achados antes de validar o head/base finais.

Serão 2–4 implementadores `gpt-6.1-sol`/`xhigh`, com funções distintas. Quatro vagas incluem coordenador: até três subautores ativos; um quarto subautor exige outra onda. O revisor ocupa vaga liberada e não conta como implementador.

Arquivos compartilhados têm um escritor por vez: A publica DTOs/portas/controllers de N1–N4; C recebe somente alterações necessárias a N5 e depois devolve. B detém `frontend/src/api/conexoes.ts`, `useConversa`, telas e rotas; C detém ITs de integração. N6 fecha routers/SPA antes de extensões; E2 devolve serviços de sala/encontro antes de voz. C recebe infraestrutura de push/SW de E3 e repassa o SW a B para revisão/testes, sem edição simultânea. Voz-B recebe eventos/sessão/push após E5; Voz-C recebe diálogo/buffer/moderação e retenção após N5/V4. Cada migration tem seu autor; coordenador recebe arquivos globais/workflows/ADR por repasse e integra em série.

## Gates, evidências e encerramento

- [ ] Antes de bootstrap/gate, medir volume/bytes livres/swap e estimar pico+folga: `livre - pico - folga > 140.000.000.000`. Uma suíte pesada local por vez, janela coordenada e `.claude/locks/duora-pesado.lock` na raiz, inclusive entre worktrees; preservar consumidores alheios.
- [ ] RED/GREEN de cada tarefa usa PostgreSQL 18/Flyway/`validate`, commit/releitura/rollback reais quando cabíveis. Portas/bancos/caches/artefatos isolados; duas JVMs compartilham o PostgreSQL intencionalmente, sem outra suíte reinicializando seu schema.
- [ ] Executar integralmente os [gates vigentes](../../gates-de-merge.md): `verify`, frontend, visual/duas capturas/22 referências, E2E Chromium/Firefox/WebKit, axe, imagem e scripts Android. Conferir relatórios sem falhas/erros/skips. Nenhuma alteração de baseline, limiar ou hook para esconder regressão.
- [ ] Provas de voz/TURN local complementam os gates; produção/4G, fornecedores reais opt-in, gastos e ativação de push continuam separados, com estado e autorização próprios.
- [ ] Registrar PR/head/base/revisor/comandos/resultados/CI e eventual merge SHA. Se head/base mudar, revalidar revisão e integração; respeitar proteções sem bypass. Nenhum commit atual foi testado por este planejamento.
- [ ] Salvar evidências e cumprir `TASK_CLEANUP.md` global: limpar só gerados exclusivos reconstruíveis liberados; reter fontes, Git, WIP, assets, bancos e evidências. Recurso em uso fica com dono e condição de liberação. Esta autoria documental não gerou dependências/builds/worktrees; documentos ficam com o coordenador para revisão.

## Autoavaliação e handoff

Cobertura: Q1/Q3 N1–N6; Q2 ciclo próprio; Q4 V1–V8 posterior; Q5 N4/N6; Q6 N1/N5/V7; Q7 E3/E4/V4; Q8 E1/E5. Conferidos: 19 tarefas, contratos/tipos/eventos/reservas, passos delegados aos subplanos, cinco classes com testes e proporção sem duplicar implementação. Revisão independente dos documentos não equivale à revisão humana do plano. Nenhum gate de runtime executado; produção/4G não certificadas.
