# Múltiplas instâncias — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Permitir que duas instâncias atendam e retomem as mesmas salas, pareamentos e streams com autoridade compartilhada e revogação efetiva.

**Architecture:** PostgreSQL existente guarda aggregates explícitos de sala, índices e leases de conexão. Transações/locks coordenam invariantes; polling curto entrega eventos e observa revogações, sem afinidade, memória compartilhada ou serviço adicional. Dois implementadores trabalham em áreas isoladas; a integração prova duas portas HTTP reais.

**Tech Stack:** Java 25, Spring Boot 4.2.0, PostgreSQL 18, JDBC, Jackson 3, JUnit/Testcontainers/Playwright existentes.

**Spec:** `docs/superpowers/specs/2026-12-01-multi-instancia-design.md`.

## Global Constraints

- Executar a decisão humana de suporte multi-instância; não introduzir serviço, biblioteca, chave, custo, configuração de infraestrutura ou push ativo.
- Preservar REST/cookies/ETag/precedência de erros e todos os testes existentes. Nenhum payload ou segredo de posse em logs, exceções, métricas ou `toString`.
- Cotas globais: 20 anônimas ativas, 40 registros anônimos e 40 de encontros; limite 10 encontros ocupados continua suave.
- Sala: 30 minutos de inatividade, lápide 5 minutos, contato visual 15 segundos, reserva privada cancela apenas depois de 60 segundos. GET não renova inatividade.
- Streams: máximo três por conta globalmente; tick 1 segundo, lease 5 segundos, mailbox 10 segundos, limpeza 5 segundos, heartbeat 25 segundos, duração absoluta 30 minutos. Fencing/acionamento de encerramento remoto saudável até 3 segundos; término físico depende do transporte, conforme spec.
- PostgreSQL é relógio e autoridade produtivos. Locks de negócio nunca atravessam rede; falha SQL/pool fecha stream sem autorização local substituta.
- Migrações reservadas: V56 salas, V57 streams. Não renumerar migrações históricas nem reduzir o denominador de testes.
- Todo código, worktree, clone, plano, relatório, captura, log e temporário de projeto fica dentro da raiz original. Usar `.claude/tmp/<execucao>` para `TMPDIR`/`java.io.tmpdir`; ferramentas, SDKs e caches globais normais permanecem externos.
- Implementação por GPT-6.1 Sol XHigh; revisão independente Astra High. Commit explícito Conventional em português e coautoria; nunca `git add -A` ou bypass de hooks/gates.
- Maven/Docker/browser/suíte completa local só na janela coordenada, um comando pesado por vez sob `.claude/locks/duora-pesado.lock` ancorado na raiz original e compartilhado por todos os worktrees/clones. Lock livre não libera janela. Preservar fontes/evidências antes de limpeza autorizada; não substituir RED/GREEN por inspeção estática e registrar execução adiada.

## Review Focus

1. Pool saturado e sequência completa do tick: primeira falha encerra streams, nenhuma transação de negócio herda timeout ou abre conexão interna adicional; T4 testa.
2. Snapshot parcialmente inválido ou versão futura: falha fechada sem vazar carga, sem escrever estado reconstruído incompleto; T1 testa.
3. Lápide após exclusão/expiração e replay idempotente antigo: resposta 410/404 correta, zero apelido/estado/convite/vínculo residual ativo e nenhum replay ressuscita sala; T2/T5 testam.
4. JVM pausada retoma callbacks antigos: lease vencido não renova, shutdown de A não toca B nem nova execução A; T4 testa.
5. Esperas concorrentes entre conta, registry, fila e eventos: ciclo/aceite/exclusão não travam em ordem inversa nem aceitam conta excluída; T2/T5 testam com barreiras determinísticas.

## Divisão e interfaces

Prefixo Java: `src/main/java/bipotheking/net/duora/`; testes usam `src/test/java/bipotheking/net/duora/`.

- **Frente salas (T1–T2):** `room/**`, `sala/AberturaDeEncontro.java`, `sala/CicloDePareamento.java`, `sala/EncontrosPrivados.java`, `sala/infra/SalaAoExcluirConta.java`, V56 e testes correspondentes. Dono da ordem registry antes da fila. Não muda eventos, conta ou configuração global.
- **Frente streams (T3–T4):** `eventos/**`, `conta/SessaoAtiva.java`, `conta/Sessoes.java`, resolução da conta na web, V57, configuração do pool e testes correspondentes. Não muda `room/**` nem `CicloDePareamento`.
- **Integração (T5–T6):** após integrar as duas frentes, conecta o batch de presença no ciclo, cria prova HTTP dupla, atualiza documentação/legal e resolve ajustes concretos dos gates. Não há duas pessoas editando o mesmo arquivo simultaneamente.
- Frentes partem da mesma base com este contrato. T1→T2 e T3→T4 são sequenciais dentro de cada frente; as frentes são independentes até T5. Revisões podem rejeitar uma entrega sem rejeitar a outra.

### Task 1: Aggregate de sala persistido e codec fechado

**Files:** criar `room/infra/SalasJdbc.java`, `room/infra/SnapshotSalaV1.java`, `room/infra/CodecDaSala.java`, `room/RepositorioDeSalas.java`, `db/migration/V56__salas_compartilhadas.sql`; modificar `room/Sala.java`, `room/SalasConfig.java`. Testes novos `room/infra/CodecDaSalaTest.java`, `room/infra/SalasJdbcTest.java`.

**Interfaces:** produz porta interna do aggregate e projeções para T2; `Sala` continua encapsulada na unidade de trabalho, nunca retorna ao controller. O adapter oferece guarda transacional de registry, leitura por ID/token/convite/conta, gravação atômica de aggregate+índices e descarte. A forma interna dos DTOs é do implementador, com todos os campos da spec e sem typing polimórfico. Fonte produtiva de tempo é SQL após a guarda, test adapter separado.

- [ ] Escrever `codecPreservaTodasAsFasesEReservas`: round-trip de aguardando par, montagem, abertura em todos os estados, sinal, confirmação, revelação e ajuste, com versão, contatos, ocupação, reserva e reivindicações distintos.
- [ ] Escrever `snapshotDesconhecidoOuInconsistenteFalhaSemCarga`: versão futura, IDs de cenário/peça/lugar inexistentes e projeção divergente são rejeitados; mensagem não contém apelido, convite ou JSON original.
- [ ] Escrever `doisAdaptersLeemMesmoAggregateSemMemoriaCompartilhada`: dois DataSources/transaction managers/repositórios distintos, mesmo PG; commit visível no outro, rollback invisível; constraints de token/conta/assento e limpeza cascade funcionam.
- [ ] Rodar RED: `./mvnw -B -q -Dtest=CodecDaSalaTest,SalasJdbcTest test` na janela autorizada, registrar falha de comportamento/ausência esperada.
- [ ] Implementar V56, DTOs/codec e adapter com quatro tabelas e metadata/índices da spec. Salvar apenas hash do token; preparar lápide sem reconstituir participantes fictícios. Não manter fallback produtivo em memória.
- [ ] Rodar GREEN do mesmo comando e regressões puras de `game`; inspecionar SQL/JSON para minimização. Commit `feat(room): persiste o estado compartilhado das salas` com arquivos explícitos.

### Task 2: Operações atômicas de sala e integração de encontros

**Files:** modificar `room/Salas.java`, `room/SalaController.java`, `room/PonteDeEncontros.java`, `room/Varredor.java`, `sala/AberturaDeEncontro.java`, `sala/CicloDePareamento.java`, `sala/EncontrosPrivados.java`, `sala/infra/SalaAoExcluirConta.java`; adaptar testes `room/**`, `sala/CicloDePareamentoTest.java`, `sala/infra/SalaAoExcluirContaTest.java` e `sala/ExclusaoConcorrenteDoConviteTest.java` onde estiverem. Criar `room/SalasCompartilhadasTest.java`.

**Interfaces:** consumir T1; implementar todas as assinaturas públicas `Salas` da spec, sem retorno de `Sala/Assentado`. Acrescentar `void AberturaDeEncontro.travarEstado()` MANDATORY. As demais assinaturas públicas de `AberturaDeEncontro` e `OcupacaoDeEncontros` não mudam. T5 poderá chamar `CanalDeEventos.conectadas` no ciclo após T3, mas T2 preserva por enquanto a chamada singular existente.

- [ ] Escrever `alternarInstanciaPreservaTokenVersaoEJogo`, `reivindicarRotacionaTokenGlobalmente` e `reiniciarFacadePreservaReservaEConvite`: operar A/B alternados sem mapa comum, conferir estado público e SQL, token antigo inválido.
- [ ] Escrever `cotasEConviteSaoGlobais`: concorrência determinística de consumo único, conta única e 20/40/40; lápide descartada somente da mesma cota; preservar veto suave de dez sem prometê-lo duro.
- [ ] Escrever `rollbackDesfazSalaFilaHistoricoEConvite` e `exclusaoConcorrenteNaoRecriaSala`: ambos participantes da regressão vigente, aceite/criação/ciclo/exclusão com latches e locks observáveis; commit redige e rollback preserva. Não adquirir barrier de conta depois de linha de fila.
- [ ] Escrever `tempoGlobalEExpiracaoRedigemConteudo`: 15 s/30 min/5 min, fronteira privada exatamente 60 s e logo depois, GET sem renovar inatividade, dois varredores; lápide sem JSON/apelido/convite/conta, hash permite 410 e expiração 404.
- [ ] Rodar RED focado `./mvnw -B -q -Dtest=SalasCompartilhadasTest,ExclusaoConcorrenteDoConviteTest test`; registrar casos realmente executados.
- [ ] Refatorar facade/controller, ponte e hooks para uma transação SQL. Guardar registry antes da fila no ciclo; privados tomam barreiras de contas antes do registry. Remover compensações em memória de rollback; contador de pares continua afterCommit. Ordenar hook sala antes de eventos. Preservar housekeeping de recusas esperadas sem commit parcial de transação externa.
- [ ] Migrar testes de registry que construíam `Salas(Clock,Limites)` para porta/test fixture explícita ou PG, mantendo todas as assertions e casos. Nenhuma alternativa produtiva sem SQL para fazer teste passar.
- [ ] Rodar GREEN focado e `./mvnw -B -q verify` quando houver janela. Contar XML sem skips; produzir mapa de testes migrados. Commit `feat(room): coordena salas e encontros entre instâncias`. Revisão Astra T1–T2 antes de integração.

### Task 3: Sessão, leases globais e presença em lote

**Files:** criar `eventos/dominio/RepositorioDeStreams.java`, `eventos/infra/StreamsJdbc.java`, `db/migration/V57__streams_compartilhados.sql`; modificar `conta/SessaoAtiva.java`, `conta/Sessoes.java`, `conta/web/ContaAtualResolver.java`, `eventos/EntregaDeEventos.java`, `eventos/CanalDeEventos.java`, controller SSE existente, `eventos/web/StreamsSse.java` e testes correspondentes. Criar `eventos/infra/StreamsJdbcTest.java`, `eventos/web/StreamsCompartilhadosTest.java`.

**Interfaces:** `SessaoAtiva(UUID id, ContaId conta, EstadoConta estado, boolean renovada)`; `StreamsSse.abrir(SessaoAtiva sessao, OptionalLong ultimoId)`; `Set<ContaId> conectadas(Collection<ContaId> contas)` em Canal/Entrega, mantendo singular. Implementação faz SELECT composto em lote; fake `EntregaEspia` preserva comportamento. A porta interna trabalha com UUIDs/valores, jamais callbacks, emissores ou objetos Stream; nomes internos podem seguir a proposta de reconhecimento.

- [ ] Escrever `sessaoValidadaCarregaUuidSemExporToken`, `presencaCompartilhadaUsaUmaConsultaPorLote` e `limiteTresGlobalSubstituiMaisAntigos`: dois pools/transaction managers/registros independentes, cinco aberturas concorrentes distribuídas e máximo três leases válidos por ordem de reserva.
- [ ] Escrever `sessaoRemovidaOuContaSuspensaNaoAutorizaPresenca`: JOIN vigente em toda decisão; sessão inexistente nunca fica válida por lease local. Campo UUID não aparece em JSON público/eventos.
- [ ] Rodar RED: `./mvnw -B -q -Dtest=StreamsJdbcTest,StreamsCompartilhadosTest,SessoesTest test`.
- [ ] Implementar V57 com geração por conta, lease por instância/sessão e mailbox por UUID de conexão. `sessao_id` sem FK conforme ordem de locks da spec. Reserva serializa conta, valida estado e gera registro apenas por commit; callback local depois do commit e sem lock durante estado inicial/rede.
- [ ] Implementar batch de presença, wiring de SessaoAtiva no SSE e registro/shutdown local. Não editar ciclo nesta frente. Atualizar os testes/fakes afetados sem enfraquecer contratos antigos.
- [ ] Rodar GREEN do foco. Commit `feat(eventos): compartilha leases e presença dos streams` com arquivos explícitos.

### Task 4: Transporte remoto, fencing transacional e fail-closed

**Files:** modificar `eventos/web/Stream.java`, `eventos/web/StreamsSse.java`, `eventos/infra/StreamsJdbc.java`, `eventos/dominio/RepositorioDeEventos.java`, `eventos/infra/EventosJdbc.java`, `eventos/EventosAoEncerrarSessoes.java`, `eventos/EventosAoExcluirConta.java`, `conta/Sessoes.java`, `src/main/resources/application.properties`; ampliar testes T3 e criar `eventos/web/RevogacaoCompartilhadaTest.java`.

**Interfaces:** consulta interna `Map<ContaId,Long> maioresSeq(Collection<ContaId> contas)`; invalidar geração participa da transação existente de logout/exclusão. Tick renova/verifica em batch, acorda duráveis e retira mailbox atomicamente. Autorização de envelope verifica lease/instância/geração/sessão/conta/substituição. Timeouts próprios não contaminam tx externa; nenhum REQUIRES_NEW/segunda conexão dentro de fluxo já transacional.

- [ ] Escrever `duravelCruzaInstanciaSemWakeupLocal` (nome/id/payload/ordem/replay500), `efemeroVaiSomenteParaConexoesExistentes` (sem id/replay, TTL10 s, commits fora de ordem sem cursor global), consumo concorrente sem duplicação.
- [ ] Escrever `logoutERevogacaoRemotosFechamOciosoEBacklog`, `aberturaConcorrenteNaoSobreviveAoLogout` e `rollbackDaRevogacaoMantemSessaoEStream`: latches antes/depois de autorização e commit, ambos ordenamentos, envio já autorizado/em voo distinguido de nova autorização.
- [ ] Escrever `leaseVencidoNaoRessuscitaENovoNoNaoHerdaCallback`: morte sem cleanup, expiração SQL, reinício com UUID novo, shutdown A preserva B; remover sessão diretamente e confirmar perda de autorização sem depender de hooks.
- [ ] Escrever `falhaDePoolOuSqlFechaNaPrimeiraTentativa`: saturar pool, atrasar/abortar consulta, verificar tempo de fechamento, nenhum send depois de autorização negada e nenhum vazamento de timeout para negócio. Verificar orçamento da cadeia inteira e distância máxima entre verificações, latência saudável <=3 s e `writerBloqueadoNaoAtrasaFencing`: acionar encerramento sem esperar um Fim atrás do send; transporte físico lento não recebe promessa impossível.
- [ ] Rodar RED focado `./mvnw -B -q -Dtest=StreamsCompartilhadosTest,RevogacaoCompartilhadaTest,EventosAoExcluirContaTest test`.
- [ ] Implementar polling/batch, validação antes de cada envelope, heartbeat/duração preservados, geração e limpeza atômicas nos hooks. Ajustar aquisição Hikari500 ms e timeout próprio400 ms conforme orçamento; fechar imediatamente a primeira falha. Cleanup não autoriza nem ressuscita registros. Sem locks SQL/monitores durante send.
- [ ] Rodar GREEN focado e `./mvnw -B -q verify` quando autorizado, incluindo fluxos anteriores sob pool configurado. Inspecionar XML sem skips. Commit `feat(eventos): revoga e entrega streams entre instâncias`. Revisão Astra T3–T4 antes de integração.

### Task 5: Prova integrada com duas aplicações e pareamento remoto

**Files:** modificar `sala/CicloDePareamento.java` e teste para batch; criar `src/test/java/bipotheking/net/duora/multiinstancia/DuasInstanciasTest.java` e fixture `AplicacoesDeTeste.java`; modificar `src/test/java/bipotheking/net/duora/perfil/ExclusaoApagaTudoDoPerfilTest.java` para declarar ownership das novas tabelas. Ajustes de integração somente onde evidência revelar necessidade.

**Interfaces:** consumir T2 `travarEstado` e T3 `conectadas`; ciclo obtém um Set de contas conectadas por lote e mantém semântica de ausências. Fixture cria dois contextos Spring/portas HTTP, pools/registries/UUIDs/schedulers separados, mesmo PG. Não compartilhar memória de negócio, nem usar chamadas só ao mesmo service para simular dois nós.

- [ ] Escrever `salaAnonimaEJogoAlternamDuasPortas` e `convitePrivadoEParRetomamAposReinicio`: cookies transferidos conscientemente entre portas, todas as fases/composição/sinal/ajuste e ETag, reivindicação/rotação; parar/recriar contexto A preserva estado em B.
- [ ] Escrever `streamEmACausaPareamentoEmB`: SSE real em A, ciclo B observa batch global, abre par uma vez, usuário reivindica em nó alternado; a ausência local não devolve par válido.
- [ ] Escrever `logoutEmAFechaStreamHttpEmB` (ocioso e evento concorrente, prazo3 s), `limiteGlobalEShutdownPreservamOutroNo` e `exclusaoRedigeSalaRemotaSemRessuscitarReplay`. Ler bytes/eventos e SQL; não apenas spy.
- [ ] Rodar RED no `./mvnw -B -q -Dtest=DuasInstanciasTest test` autorizado. Corrigir integração mínima, nunca enfraquecer os testes das frentes. Se ambos passarem logo, registrar prova nova sem fabricar RED.
- [ ] Declarar `sala_conta_ativa`, `stream_conta` e `stream_sse` como tabelas dos respectivos módulos em `DE_OUTROS_MODULOS` do teste de perfil, após confirmar guards que criam e apagam suas linhas na exclusão. Preservar o caso e todas as assertions das tabelas de perfil; mapear a cobertura própria das três novas tabelas e da mailbox. Não converter a guarda em filtro genérico por prefixo.
- [ ] Rodar GREEN, registrar grafo/portas/instâncias e comando com resultados sem dados pessoais/segredos. Commit `test: comprova salas e streams em duas instâncias`. Revisão Astra independente do resultado integrado.

### Task 6: Documentação honesta e gates do candidato completo

**Files:** `README.md`, `docs/adr/0002-sse-e-post-para-tempo-real.md`, novo `docs/adr/0010-estado-compartilhado-de-salas-e-streams.md`, `src/main/resources/legal/privacidade.md`, `docs/gates-de-merge.md` se necessário; CI/pom somente para correções demonstradas. Handoff/ledger/pacote de veto ficam locais e fora do commit.

- [ ] Confrontar README, ADR 0002/0010 e privacidade com o candidato integrado: snapshot, participantes/reservas/contas, convite reapresentável em claro e tokens de assento em hash; lápide com todos os metadados de V56, sem alegação de anonimização irreversível. Distinguir validade e remoção de sala, presença, lease, mailbox e geração persistente.
- [ ] Explicar que `P1D` de idempotência/eventos é elegibilidade da coleta diária às 03:30 em `America/Sao_Paulo`, não expiração lógica do replay: `Idempotencia` não consulta idade, e encerramento/exclusão não limpam a cópia do convite ou UUID do escopo. Eventos do outro destinatário podem conservar encontro/cenário. Não prometer eliminação física de todas as cópias/backups/WAL.
- [ ] Descrever serialização dos até 80 registros: 40 por categoria já na base Etapa 4; aumento real ante o total de 40 da main Etapa 3, não ganho desta persistência. Informar SQL habitual de sete comandos por ciclo mais cleanup de até sete a cada 5s e custo adicional por operação/envelope, pool e timeouts sem alegar benchmark. Prazo de 3s é contrato de fencing/acionamento saudável a provar, sem prazo físico para bytes já autorizados/bufferizados/em voo.
- [ ] Conferir a política pelo critério de `ConteudoLegalTest`: teto de 1300 palavras, conteúdo obrigatório e versão da data local efetiva; não alterar teste ou omitir informação para caber. Contagem documental não equivale à suíte legal executada.
- [ ] Conferir instruções portáveis de raiz original, temporários e lock único em README/gates. Todo helper/evidência local fica na raiz; usar `TMPDIR`/`java.io.tmpdir` internos por comando quando pertinente, sem configurar ferramentas globalmente.
- [ ] Documentar primeira transição de aplicação antiga sem protocolo para versão compartilhada; prova de dois nós novos não prova continuidade da memória antiga. Revisão final confronta rollout efetivo sem alterar infraestrutura autonomamente. Conferir data local da política no candidato real, sem data de merge presumida.
- [ ] Conferir que toda assertion/caso anterior continua descoberto ou tem migração explícita com equivalência; manter opt-in externos históricos e visual agora obrigatório. Corrigir bootstrap CI somente com causa demonstrada, sem alterar baseline/tolerância nem bypass.
- [ ] Após troca de branch ou fontes de migração, preservar fontes/evidências e limpar artefatos antes da prova (`./mvnw -B clean verify` ou `clean` no foco equivalente); não atribuir XML/classes residuais ao candidato. Executar `./mvnw -B -q verify`; scripts Android e checker JUnit; `./mvnw -B -q -Pvisual verify` com referências históricas; E2E Chromium, Firefox e WebKit conforme comandos em `docs/gates-de-merge.md`, serialmente na janela local. Front/lint/build devem constar na execução efetiva, nenhum `skipTests`/`skipUnitTests`/`spotless.check.skip`.
- [ ] Contar todos os XML, incluindo visual 2 capturas+22 comparações, e inspecionar diferenças se houver. Zero erro/falha/skip, sem fabricar baseline do HEAD ou relaxar tolerância. Preservar artefatos reais de macOS e Ubuntu.
- [ ] Fazer revisão final Astra vinculada ao HEAD/base atuais, cobrindo novo escopo, integração, todas as pendências e denominação dos gates. Corrigir achados com regressão e repetir apenas gates afetados antes de fechar candidato.
- [ ] Atualizar PR4 único e draft até as condições completas, push etapa-4 autorizado, aguardar CI final e inspecionar XML/checks. Atualizar pacote de veto e handoff com evidências, limites e rulings. Merge main já autorizado somente com revisão e TODOS gates obrigatórios verdes; registrar SHA do merge e pipeline normal sem deploy manual adicional.

## Auto-revisão do plano

Spec coberta: persistência/codec T1; transações/cotas/expiração/exclusão T2; sessão/limite/presença T3; revogação/transporte/falhas T4; dois nós e interação real T5; retenção/transição/gates T6. Os cinco focos de revisão têm testes nomeados. Contratos entre frentes ficam em Salas/AberturaDeEncontro e CanalDeEventos/SessaoAtiva; detalhes internos não atravessam ownership. Nenhuma execução anterior é promovida a prova do novo HEAD por herança.
