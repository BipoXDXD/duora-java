# Etapa 6 — Núcleo de conexões e chat: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Entregar lista, perfil autorizado, conversa persistente, não lidas, desfazer/bloquear e denúncia, com recuperação entre instâncias e revogação efetiva.

**Architecture:** `conexao` conserva a autoridade do vínculo e dos dados novos, com domínio puro e adaptadores JPA. PostgreSQL serializa intenções concorrentes; eventos/idempotência guardam referências, e conteúdo exige consulta autorizada atual. JDBC de outros donos participa da mesma transação, sem migrar conta, perfil ou encontro.

**Tech Stack:** Java 25; Spring Boot 4.2.0; Spring Data JPA 4.2.0; Hibernate ORM 7.4.15.Final; Jakarta Persistence 3.2.0; PostgreSQL 18; Flyway; React/TypeScript e ferramentas existentes.

**Spec:** [desenho aprovado na conversa, Q1–Q8](../specs/2026-12-04-etapa-6-conexoes-chat-e-voz-design.md), [complemento JPA J1–J7](2026-12-04-etapa-6-adaptacao-jpa.md), [síntese](../../pesquisa/2026-12-04-jpa-adaptacao-duora.md), [matriz oficial](../../pesquisa/2026-12-04-jpa-fontes-oficiais.md), [ADR 0012](../../adr/0012-jpa-e-hibernate-em-modulos-novos.md), [multi-instância](../specs/2026-12-01-multi-instancia-design.md) e [ADR 0010](../../adr/0010-estado-compartilhado-de-salas-e-streams.md). Este plano substitui a execução literal das Tasks 1–3, 6–7 do [legado](2026-11-22-etapa-6-conexoes-chat.md); extensões e voz têm planos próprios posteriores.

## Global Constraints

- Documento de planejamento; implementação, bootstrap, testes e deploy não foram iniciados. Base observada: `main`, `cbe96ed73e250bff0f86cd3e8e37ad1b1b6180f0`. Preservar alterações locais na raiz original.
- Q1–Q8 permanecem. Minors independentes ficam em ciclo próprio; imagens, vídeo, grupos, painel administrativo e migração do legado ficam fora.
- Entidades/repositórios ORM somente em `..infra..`; DTOs fora do contexto. OSIV falso, `ddl-auto=validate`, Flyway exclusivo, um dono de escrita por tabela. Sem dependência nova por conveniência.
- UUID atribuído por `GeradorDeIds.novo()`, `Clock` injetado, `timestamptz`, enum textual. Contexto concreto/entidades não atravessam SSE, jobs ou virtual threads.
- Texto: 1–1000 code points; regra `chat-conexao`, 10 envios por `PT10S` por conta. Não lidas somente do receptor; nenhuma confirmação ao remetente.
- Depois do commit da revogação, nenhuma nova autorização de conteúdo; conteúdo previamente autorizado/em voo não pode ser recolhido. Desfeita: invisível, retenção de até 30 dias para denúncia. Exclusão remove mensagens do autor; evidência própria tem retenção separada.
- Reservas conciliadas: V100 mensagens, V101 leituras, V102 evidência textual/resolução; extensões V103 preferências e V104 claims; voz V105+. V70–V79 antigas não se aplicam sob V86. Nenhuma migration existe ainda.
- Execução futura: 2–4 implementadores `gpt-6.1-sol`/`xhigh`, no máximo três simultâneos com coordenador; áreas exclusivas e cópias internas à raiz conforme autorização local. Um autor por área; repasse antes de tocar arquivo compartilhado. Revisor diferente do autor.

## Review Focus

1. Objeto JPA antigo depois de revogação nativa não restaura vínculo: `alteracaoGerenciadaNaoReverteRevogacaoNativa`, N1.
2. `seq` menor pendente, rollback e 250 mensagens não causam perda: `enviosEsperamCommit`/`recupera250ComGaps`, N2/N6.
3. Retry/replay após revogação não resolve texto: `retryEReplayRevalidamAConexao`, N2.
4. Exclusão concorrente preserva suspensão/banimento e não deixa escritor tardio: `exclusaoPreservaCasEImpedeNovoEnvio`, N5.
5. Resposta HTTP tardia após invalidar conversa não restaura cache privado: `respostaTardiaNaoRestauraConversaRevogada`, N6.

---

## Contratos fechados e recursos

Caminhos Java abreviados abaixo partem de `src/main/java/bipotheking/net/duora/`; testes, de `src/test/java/bipotheking/net/duora/`. **CRIAR** não significa API existente. Fontes verificadas: `Conexoes`, `ConexaoJpaRepository`, `ExclusaoDeConta.efetuar`, `SalaAoExcluirConta`, `FilaJdbc.travarContasParaEncontro`, `Bloqueios`, `Denuncias`, `Decisoes`, `PrazoDeDecisao`, `AcessoAFotoPadrao`, `FotosController`, `Idempotencia.executar`, `Stream` e rotas do frontend.

### Ordem e transações

Recursos: **F** = trava atual de fotos; **A** = `sala.dominio.RepositorioDaFila.travarContasParaEncontro(Collection<ContaId>)`, advisory transacional atual ordenada pela **chave efetiva `UUID.hashCode()`**, com colisões deduplicadas; **R** = `AberturaDeEncontro.travarEstado()`, registry atual; **E** = linhas de encontro/decisão, fila/uso/histórico do dono; **C** = linhas de conexão em ordem UUID PostgreSQL sem sinal; **D** = mensagens/marcos/denúncia/evidência; **V** = eventos/outbox/fencing. Guardas duram até commit/rollback; rede só depois. Leituras preliminares localizam recursos, nunca autorizam o efeito.

| Entrada | Aquisição e releitura obrigatórias | Commit/rollback |
| --- | --- | --- |
| Enviar texto | Fora de TX: validar texto/impressão → `Idempotencia.executar`; no efeito já transacional: localizar par → A dos dois → C → reler conexão, bloqueios e contas ativas/sessão → taxa → D/`seq` → V → conclusão idempotente | Mensagem, referência de sucesso e evento atômicos; rollback libera efeito/reserva pelo contrato existente. Sem R: não entra em salas. |
| Retry de envio/convite | `executar` fora de TX; marcador respondido devolve somente referência → **nova consulta** com sessão e ACL atuais | Retry não reinvoca efeito confirmado nem devolve texto do marcador; 404 se revogada. |
| Desfazer | Localizar inclusive vínculo já desfeito → A dos dois → C → reler participação/estado → atualização condicional/versão → evento de domínio → V | Participante repetindo recebe 204, sem evento duplicado; terceiro recebe 404. Rollback conserva vínculo. |
| Bloquear, direto ou contextual | Resolver par preliminar → A dos dois → R **antes de gravar bloqueio/veto** → reler contexto/sessão → C ativa do par → bloqueio/veto e encerramento atual E → evento de domínio da conexão → V | Listener síncrono revoga na mesma TX; encerramento de encontro pode reutilizar R. Nunca adquirir A depois de R. Falha reverte todos os efeitos. |
| Denunciar conexão/mensagem | Resolver metadados preliminares → A dos dois → R → resolver novamente; para mensagem, C inclusive desfeita dentro de 30 dias → preparar snapshot D → registrar denúncia/snapshot/veto/efeitos atuais → V | Somente o outro autor; resposta contém ID da denúncia. Retenção não elimina fonte entre preparo e snapshot. Sem texto de conversa desfeita no HTTP. |
| Exclusão atual | F/fotos primeiro → gancho sala `-1000`: A **somente da conta excluída** → R → fila/histórico/cancelamento; encontro `-900`; conexão `-700`: travar **todas** C afetadas antes de eventos, revogar/incrementar versão; chat novo `-650`: apagar mensagens do autor → demais ganchos → eventos/fencing `200` → CAS final/limpeza da conta | Nunca buscar A dos parceiros depois de R. Todo produtor novo exige A dos dois antes de C, portanto espera a exclusão e relê a conta. Não antecipar `EXCLUIDA`; CAS rejeitado por suspensão/banimento reverte ganchos e mantém estado concorrente. |
| Sim mútuo/`Conexoes.criar` | Reserva idempotente → par preliminar → A dos dois → R → reler encontro/contas/bloqueios → E/decisão → C/inserção com unicidade ativa por par → veto/eventos | Atualizar `Decisoes.registrarResposta` antes de seu atual lock de encontro; `criar` não adquire A tardiamente. Janela concluída/veto não reabre vínculo revogado. |
| Prazo/decisão automática | `PrazoDeDecisao`: R → atual `travarEncontro` E → reler janela → veto/concluir; `registrarAutomatica` herda R dos caminhos de moderação; encerramentos já entram por R | Acrescentar R ao prazo evita E→veto contra moderação veto→E. Nenhum desses caminhos adquire A depois de R. |
| Privados/convites e ciclo | Preservar privados: reserva → A ordenadas → R → fila/uso/salas/histórico E → **C** → efeito/eventos. Ciclo: advisory própria → R → `travarLote`/fila → E → V, sem A tardia | Ponte de convite só nas extensões; usa guardas herdadas e revalida C antes do efeito. Não chamar fachada idempotente dentro de TX. |
| GET/ref/histórico/perfil/foto | TX curta `READ COMMITTED`, sessão atual e predicados SQL de participação/contas/bloqueios/conexão ativa no ponto de autorização; DTO materializado dentro da TX | Sem confiar em entidade antiga/cache para ACL. Autorização iniciada depois do commit da revogação nega; nenhuma TX atravessa escrita de resposta. |
| SSE/replay novo | Transporte atual valida conta/sessão/lease e envia **somente referências**; GET autorizado resolve conteúdo | Replay antigo após revogação pode reenviar IDs; não entrega texto/foto/segmentos. Nenhum hook genérico novo no `Stream`. |
| Retenção | Lotes independentes: C ordenadas → D; reler `desfeita_em < limite`; evidência: denúncia/evidência ordenadas, sem voltar para C/A/R | Até 1000 linhas principais por lote; rollback não publica/remova arquivo. Não chamar ganchos de conta. |

`ConexaoDesfeita(UUID conexaoId, ParDeContas par, Instant em)` será evento síncrono de domínio. Consumidores transacionais de recursos, inclusive voz futura, vêm antes de `AvisaConexaoDesfeita` (`@Order(1000)`); o aviso durável é igual nos três motivos. Exclusão trava todas as C antes de publicar qualquer uma. Voz acrescentará ocupação/chamada **depois de C**, sem readquirir A/R; desconexão de rede depois do commit.

### Interfaces entre entregas

**CRIAR no dono de conexão:**

- `Conexao Conexoes.exigirAtivaParaAtualizar(UUID id, ContaId participante)`, MANDATORY: exige A previamente obtidas, revalida ambos ativos/sem bloqueio e usa `Optional<Conexao> RepositorioDeConexoes.ativaPorIdParaAtualizar(UUID, ContaId)`. Não adquire contas/registry internamente.
- `boolean Conexoes.desfazerNaTransacao(UUID id, ContaId quem)`, MANDATORY, para bloqueio com guardas já obtidas. Conservar `Conexoes.desfazer(UUID,ContaId)` e `Conexoes.criar(ParDeContas,String)` públicos existentes, e `RepositorioDeConexoes.desfazerTodasDaConta(ContaId,Instant)` na porta usada diretamente pelo gancho.
- Na porta: `Optional<Conexao> porIdParticipada(UUID,ContaId)` inclusive desfeita; `Optional<Conexao> ativaEntreParaAtualizar(ParDeContas)`; `List<Conexao> ativasDaContaParaAtualizar(ContaId)` em ordem C. Bulk revoga com `versao=versao+1`, predicado ativo e conferência das linhas afetadas; flush antes, clear/releitura depois. `@Version` não incrementa SQL nativo automaticamente.
- Modelo `MensagemDaConexao` e tipos seguem J1, inclusive `CONVITE` histórico com encontro ausente. Porta de mensagens: `inserirTexto(UUID id,UUID conexaoId,ContaId autor,String texto,Instant criadaEm)` e `inserirConvite(UUID id,UUID conexaoId,ContaId autor,String encontroId,Instant criadaEm) -> MensagemDaConexao`; `porIdAutorizada(UUID id,UUID conexaoId,ContaId participante) -> Optional<MensagemDaConexao>`; `antes/depois(UUID conexaoId,ContaId participante,long seqExclusivo,int limite) -> List<MensagemDaConexao>`.
- `record ReferenciaDeMensagemDaConexao(UUID conexaoId, UUID mensagemId)`; `record MensagemDaConexaoVisao(UUID id,long seq,boolean minha,TipoDeMensagemDaConexao tipo,List<SegmentoVisao> segmentos,Optional<String> encontroId,Instant criadaEm)`. TEXTO tem segmentos e encontro vazio; CONVITE tem segmentos vazios e referência opcional, sem token de ingresso. A extensão consome exatamente esta forma.
- `ChatDaConexao.enviar(UUID,SessaoAtiva,String,@Nullable String chave) -> MensagemDaConexaoVisao`; `resolver(ReferenciaDeMensagemDaConexao,SessaoAtiva) -> MensagemDaConexaoVisao`. Refinam a fachada com `ContaId` de J3 para conferir sessão também depois do marcador. `executar(String,@Nullable String,String,Class<T>,Supplier<T>)` existente **proíbe TX chamadora** e já cria a TX do efeito; não criar wrapper transacional externo.
- JSON novo: `chat.conexao.mensagem {conexaoId,mensagemId,seq}` aos dois; `chat.conexao.lida {conexaoId,ate}` só à própria conta; `conexao.desfeita {conexaoId}` aos dois. Eventos/idempotência nunca contêm texto, segmentos, apelido ou URL nova de foto. Não alterar os contratos do chat de encontro por arrasto.
- Antes de bootstrap ou qualquer teste de N1–N6, executar o preflight de espaço/swap/pico descrito no gate final. Comandos RED/GREEN abaixo são futuros e usam PostgreSQL 18/Flyway/`validate`/`BancoDeTeste`; nenhuma suíte pode reinicializar o banco de outra. GREEN significa comando concluído sem falha/erro/skip, com as assertions indicadas aprovadas.

## N1 — Revogação integrada e protocolo antes de novos escritores

**Files — MODIFICAR:** `conexao/{Conexoes,Decisoes,PrazoDeDecisao,ConexaoAoExcluirConta}.java`, `conexao/dominio/RepositorioDeConexoes.java`, `conexao/infra/{RepositorioDeConexoesJpa,ConexaoJpaRepository,ConexaoEntity}.java`, `moderacao/{Bloqueios,Denuncias}.java`. **CRIAR:** `conexao/{ConexaoDesfeita,AvisaConexaoDesfeita,EfeitosDoBloqueioNaConexao}.java`, `conexao/web/ConexoesController.java`; testes `conexao/infra/ConexaoConcorrenciaJpaTest.java`, `conexao/DesfazerEBloquearApiTest.java`.

**Interfaces:** consome A/R, `BloqueioRegistrado`, `CanalDeEventos.publicar(List<Envio>)`; produz guardas acima e `DELETE /api/conexoes/{id}` → 204/404 `CONEXAO_INEXISTENTE`.

- [ ] Escrever testes `alteracaoGerenciadaNaoReverteRevogacaoNativa`, `bulkIncrementaVersao`, `eventoDeBloqueioEDesfazerIgual`, `desfazerRepetido204SemNovoEvento` e `decisaoPrazoBloqueioEExclusaoNaoInvertemLocks`: duas conexões físicas/barreiras determinísticas; versão antiga falha, veto/janela não reabrem conexão, terceiro não recebe dados, rollback não deixa evento.
- [ ] RED: `./mvnw -B test -Dtest=ConexaoConcorrenciaJpaTest,DesfazerEBloquearApiTest`; exigir falha comportamental, não somente classe ausente. Inventariar a participação real JPA/JDBC em DataSource/TransactionManager comuns.
- [ ] Implementar a tabela de ordem, updates condicionais/versionados e listeners síncronos. Acrescentar R a `PrazoDeDecisao` antes do lock atual. Nenhum gancho altera antecipadamente estado da conta.
- [ ] GREEN: repetir comando; reler versões/estado/eventos fora das TX de teste. Registrar interleavings cobertos, sem alegar prova universal de ausência de deadlock.
- [ ] Revisar diff, registrar SHA/evidências e fazer checkpoint autorizado apenas da entrega.

## N2 — Texto durável, referências e retry autorizado

**Files — CRIAR:** V100 `src/main/resources/db/migration/V100__mensagem_conexao.sql`; `conexao/{ChatDaConexao,MensagemDaConexaoVisao,ReferenciaDeMensagemDaConexao}.java`; `conexao/dominio/{MensagemDaConexao,TipoDeMensagemDaConexao,RepositorioDeMensagensDaConexao}.java`; `conexao/infra/{MensagemConexaoEntity,RepositorioDeMensagensDaConexaoJpa}.java`; `conexao/web/ChatDaConexaoController.java`; testes `conexao/{ChatDaConexaoTransacaoTest,ChatDaConexaoApiTest}.java`, `conexao/infra/MapeamentoDaConexaoJpaTest.java`. **MODIFICAR:** `src/main/resources/application.yml` para a regra de taxa.

**Interfaces:** consome N1; produz envio 201 `POST /api/conexoes/{id}/mensagens {texto}` e resolução 200 `GET /api/conexoes/{id}/mensagens/{mensagemId}`. Idempotência: escopo inclui conta/conexão, impressão inclui texto normalizado; mesma chave/impressão retorna mesmo ID, impressão diferente preserva conflito existente.

- [ ] RED: `enviosEsperamCommit`, `rollbackDepoisDoFlushNaoDeixaSucesso`, `retryEReplayRevalidamAConexao`, `textoValidaCodePointsEControles`, `decimaPrimeiraRecebe429`: 1000 emojis aceitos/1001 recusados; vazio/bidi recusados; T2 não confirma sobre seq menor pendente; rollback deixa zero mensagem/evento/conclusão; retry confirmado uma linha; após revogação GET/retry 404 e SSE sem texto.
- [ ] Rodar `./mvnw -B test -Dtest=ChatDaConexaoTransacaoTest,ChatDaConexaoApiTest,MapeamentoDaConexaoJpaTest`; observar RED nas invariantes.
- [ ] Implementar J1/J3: V100 com PK UUID, identity `seq`, `conexao_id`/`autor` FKs RESTRICT, índice único `(conexao_id,seq)`, índice `autor`, FK `encontro_id ON DELETE SET NULL`; CHECK TEXTO texto 1–1000 code points/encontro nulo, CONVITE texto nulo/encontro nullable. Acrescentar índice parcial `conexao(desfeita_em,id) WHERE desfeita_em IS NOT NULL` para retenção. Criar convite exige encontro ativo na extensão; hidratar histórico não. Inserts JPA nativos parametrizados `RETURNING`, sem `save`/merge do grafo. C cobre atribuição de seq até commit; gaps são válidos.
- [ ] GREEN: repetir comando, provar mesmo TransactionManager/DataSource para mensagem JPA, evento e conclusão JDBC com falha após flush; conferir marcador/evento armazenados sem conteúdo. Exceções verificadas necessárias devem marcar rollback na chamada efetiva Spring.
- [ ] Registrar evidências e checkpoint da entrega.

## N3 — Lista, perfil/foto e histórico completo por cursor

**Files — CRIAR:** `conexao/{ConsultasDaConexao,ConexaoResumo,PerfilDaConexao}.java`, `conexao/infra/ConsultasDaConexaoJpa.java`; testes `conexao/ConexoesApiTest.java`, `conexao/infra/ConsultasDaConexaoJpaTest.java`. **MODIFICAR:** controllers de N1/N2, porta/adaptador de mensagens, `perfil/{AcessoAFotoPadrao}.java`, `perfil/web/FotosController.java`, testes existentes `perfil/AcessoAFotoApiTest.java`.

**Interfaces:** `ConsultasDaConexao.listar(ContaId,boolean ocultas) -> List<ConexaoResumo>`; `perfil(UUID,ContaId) -> Optional<PerfilDaConexao>`. Resumo: `(UUID id,String apelido,@Nullable String fotoUrl,int naoLidas,@Nullable Instant ultimaMensagemEm,@Nullable String ultimaMensagem,boolean oculta,boolean avisos,@Nullable String lembrete)`; defaults núcleo false/true/null. `record PerfilDaConexao(String apelido,int idade,Set<Intencao> intencao,String bio,@Nullable String fotoUrl,@Nullable String pronomes,@Nullable String orientacao,boolean verificado)` preserva opt-in de `Perfis.completo`; sem ContaId, célula, distância, gênero ou interesses.

- [ ] RED: `listaSemNMaisUm` com 1/20/100 conexões, `incluiConexaoSemMensagens`, `historico250ComGaps`, `perfilAlheio404`, `fotoNitidaRevogada404`: um SQL de dados/lista e um/página; zero serialização lazy; IDs das páginas exatamente esperados; nítida private,no-store; URL guardada não dá acesso depois do desfazer/bloqueio.
- [ ] Rodar `./mvnw -B test -Dtest=ConexoesApiTest,ConsultasDaConexaoJpaTest,AcessoAFotoApiTest`; confirmar RED.
- [ ] Implementar GET `/api/conexoes`, `/api/conexoes/{id}/perfil` e `GET .../mensagens`: sem cursor, últimas 30; `antes>0` decrescente, limite 1–50/default30; `depois>=0` crescente/default100; ambos juntos 400 `CORPO_INVALIDO`. Native DTO/lista com conta/perfil/foto aprovada, LATERAL última mensagem e agregado sem multiplicar cardinalidade; snippet até 80 code points; convite rótulo fixo “Convite para um encontro”. Ordem último seq DESC NULLS LAST, criada_em DESC, UUID sem sinal. `ocultas=true` vazio antes da extensão. P4 libera nítida apenas por conexão ativa/contas ativas/sem bloqueio, depois da regra de bloqueio existente; própria foto preservada. `FotosController` define explicitamente `private, no-store` para nítida.
- [ ] GREEN: repetir comando; guardar contagem SQL/linhas/colunas e `EXPLAIN (ANALYZE,BUFFERS)` sintético de lista/histórico/contadores. Sem offset, COUNT total, EAGER ou coleção de histórico na conexão.
- [ ] Registrar evidências e checkpoint.

## N4 — Marcos de leitura e contadores só do receptor

**Files — CRIAR:** `src/main/resources/db/migration/V101__leitura_conexao.sql`, `conexao/dominio/RepositorioDeLeiturasDaConexao.java`, `conexao/infra/{LeituraConexaoEntity,LeituraConexaoId,RepositorioDeLeiturasDaConexaoJpa}.java`; teste `conexao/LeituraDaConexaoApiTest.java`. **MODIFICAR:** `ChatDaConexao`, controller e consulta DTO de N2/N3; `conexao/CodigoConexao.java` para **novo** `MENSAGEM_INVALIDA` 422.

**Interfaces:** `boolean avancar(UUID conexaoId,ContaId conta,long ate,Instant agora)`; `POST /api/conexoes/{id}/lidas {ate}` → 204, sem resposta de leitura ao remetente.

- [ ] RED: `avancos20E10TerminavamEm20`, `seqAlheio422SemAlterar`, `naoLidasIgnoraMensagensProprias`, `soAbasDoReceptorRecebemEvento`; reinício conserva marco/contagem.
- [ ] Rodar `./mvnw -B test -Dtest=LeituraDaConexaoApiTest`; observar RED.
- [ ] Implementar A→C→marco→evento. V101: PK `(conexao_id,conta_id)`, FKs RESTRICT, `ultima_lida_seq>=0`, instante e `versao bigint default 0`. Upsert `greatest` condicionado a seq existente **nesta** conversa e participante vigente; incrementar versão/publicar só se avançou. Não criar FK para a mensagem, pois apagar autor pode deixar gap legítimo no marco. Contagem: autor diferente de quem consulta e seq maior que seu marco.
- [ ] GREEN: repetir comando, conferir versão/linhas afetadas e destinatários por conexão independente; atualizações distintas não regridem o marco.
- [ ] Registrar evidências e checkpoint.

## N5 — Denúncia, exclusão e retenções independentes

**Files — CRIAR:** `src/main/resources/db/migration/V102__evidencia_textual_de_denuncia.sql`; `conexao/{ContextoDeDenunciaConexao,ContextoDeDenunciaMensagemConexao,ChatDaConexaoAoExcluirConta,RetencaoDeConversaDesfeita}.java`, `conexao/infra/LimpezaDeConversaJpa.java`; `moderacao/{EvidenciasDeMensagemConexao,SnapshotDeMensagem}.java`, `moderacao/infra/{EvidenciaMensagemConexaoEntity,EvidenciasDeMensagemConexaoJpa,RetencaoDeEvidenciasDeDenuncia}.java`; testes `conexao/RetencaoDeConversaTest.java`, `moderacao/EvidenciaDeMensagemConexaoTest.java`. **MODIFICAR:** `Denuncias`, `moderacao/infra/{DenunciaEntity,DenunciaJpaRepository,RepositorioDeDenunciasJpa}.java`, `moderacao/dominio/RepositorioDeDenuncias.java`, ganchos/porta de mensagens de N1/N2 e `src/main/resources/legal/privacidade.md`.

**Interfaces:** `porIdParaDenunciaParaAtualizar(UUID mensagemId,ContaId participante,Instant limite) -> Optional<MensagemDaConexao>` locks C e permite ativa ou desfeita depois do limite, nunca própria mensagem. `SnapshotDeMensagem preparar(ContaId,UUID mensagemId,Instant agora)` e `void vincular(UUID denunciaId,SnapshotDeMensagem)`; preparar ocorre depois de A/R, **antes** do insert da denúncia. Snapshot: IDs da conexão/mensagem, seq, tipo, texto ou encontroId e criadaEm; denunciado já pertence à denúncia, sem duplicar perfil/identidade.

- [ ] RED: `denunciaDoOutroPersisteSnapshot`, `propriaMensagem404`, `desfeitaPermiteDenunciaSemExporHistorico`, `excluirAutorPreservaSomenteEvidenciaRestrita`, `exclusaoPreservaCasEImpedeNovoEnvio`, `bulkNaoRessuscitaConteudo`, `retencao29e30DiasELote1001`. Suspensão/banimento concorrentes vencem CAS e rollback restaura efeitos dos ganchos; nenhuma mensagem/evento de envio tardio confirma após exclusão.
- [ ] Rodar `./mvnw -B test -Dtest=RetencaoDeConversaTest,EvidenciaDeMensagemConexaoTest`; confirmar RED com commits reais/barreiras.
- [ ] Implementar V102: evidência PK/FK `denuncia_id` RESTRICT, snapshot imutável sem FK para mensagem/autor/conexão, tipos/checks equivalentes à mensagem; novo campo nullable `denuncia.resolvida_em`, índice parcial de resolvidas. Dono JPA `moderacao`; `vincular` insert-on-conflict sem sobrescrever evidência, somente denúncia pendente, na TX da denúncia. A porta **nova** `RepositorioDeDenuncias.resolver(UUID id,SituacaoDenuncia situacao,long versaoEsperada,Instant em) -> boolean` aceita CONFIRMADA/DESCARTADA, grava situação/resolvida_em/versao juntas. Sem endpoint administrativo nesta entrega; não inventar datas para resoluções legadas desconhecidas.
- [ ] Implementar limpeza J6: `int apagarDaConta(ContaId)` no gancho `-650`; `int apagarExpiradas(Instant limite,int tamanhoDoLote)` e `PoliticaDeRetencao` `conversa-desfeita/P30D`, referência desfeita_em. Evidência: política `evidencias-de-denuncia/P30D`, referência resolvida_em, limpa snapshot; pendente não expira por idade da mensagem. Lotes ≤1000, comparação estrita, flush/clear no dono, sem `CascadeType.ALL`. Inventário: chat/texto, eventos e idempotência somente refs, outbox futura sem texto, evidência restrita, cache UI. Atualizar política publicada e testes legais afetados; não prometer eliminação instantânea de backups/WAL.
- [ ] GREEN: repetir testes, inclusive conta excluída, rollback integral e contagens principais/dependentes; evidência não tem rota pública. Registrar evidências e checkpoint.

## N6 — Percurso frontend, recuperação e integração final

**Files — CRIAR:** `frontend/src/api/conexoes.ts`; `frontend/src/conexao/{ConexoesTela,ConversaTela,PerfilDaConexaoTela}.tsx`, `frontend/src/conexao/useConversa.ts`, `frontend/src/conexao/{ConexoesTela,ConversaTela,PerfilDaConexaoTela,useConversa}.test.tsx`; `src/test/java/bipotheking/net/duora/e2e/ConexoesIT.java`; `src/test/java/bipotheking/net/duora/conexao/ConexoesEntreInstanciasTest.java`. **MODIFICAR:** `frontend/src/rotas/rotas.tsx`, `frontend/src/rotas/caminhosDaCasca.ts`, `frontend/src/telas/encontrar/Encontrar.tsx`, `frontend/src/conexao/DecisaoTela.tsx`, `web/RotasDoSpa.java` e testes de rotas/acessibilidade afetados.

**Interfaces:** URLs `/conexoes`, `/conexoes/:id`, `/conexoes/:id/perfil`; entrada em Encontrar/resultado do sim. Consome DTOs/eventos acima, `useEvento<T>`, `useAoReconectar` e cliente HTTP existentes. Reutilizar `MensagemComLinks`, `AvisoDeSaida`, `AcoesDeSeguranca` e moldura/tokens; sem redesenho gratuito.

- [ ] RED: `recupera250ComGaps` (100+100+50 e fim vazio), `eventoNaoAvancaCursorConfirmado`, `timeoutReutilizaChave`, `respostaTardiaNaoRestauraConversaRevogada`, `marcoSoDoMaiorItemVisivel`, `recarregarUrlDaConversaFunciona`. SSE duplicado/intercalado não duplica IDs nem pula conteúdo; sequência não precisa ser consecutiva.
- [ ] Rodar `./node/node ./node_modules/vitest/vitest.mjs run src/conexao/useConversa.test.tsx src/conexao/ConversaTela.test.tsx` na pasta `frontend`; RED nas assertions. Se runtime ainda inexistente, fazer bootstrap **somente** após preflight abaixo, pela rotina atual do projeto.
- [ ] Implementar TanStack Query/cursor keyset. Espelhar `/conexoes` e `/conexoes/{id}`/`perfil` em caminhos/prefixos SPA, incluindo recarga direta e cache correto. Inicializar janela histórica com GET, inverter para exibição crescente; recuperar desde último cursor confirmado, serializando páginas até vazio, deduplicar ID e só avançar após incorporar cada página autorizada. Evento é gatilho de recuperação, não autoridade do cursor. Uma chave por intenção, preservada no retry; nova mensagem, chave nova. `IntersectionObserver` marca maior seq visível. 404/desfeita: abortar pedidos, incrementar geração para descartar respostas tardias, remover cache de mensagem/perfil/foto, mostrar “Esta conexão não está mais disponível.” Sem revelar bloqueio. Snapshot de denúncia não chega à UI.
- [ ] GREEN: repetir Vitest e `./mvnw -B test -Dtest=ConexoesEntreInstanciasTest`; duas JVMs/portas próprias e mesmo PostgreSQL provam envio, rollback, retry, revogação, exclusão, marcos e reinício. Não usar duas suítes que reinicializam `public` ao mesmo tempo. Revisar JSON exato, foco/teclado/erro/links e URLs diretas.
- [ ] Gate final, no mesmo head/base revisados: preflight real de volume/livre/swap; estimativa de pico+folga em bytes e `livre-pico-folga > 140.000.000.000`; uma suíte pesada local por vez. Rodar `./mvnw -B verify`, `./mvnw -B -Pvisual verify` (captura Chromium e 22 referências históricas), `./mvnw -B -Pe2e verify -Dnavegador=chromium`, depois firefox e webkit; axe nas jornadas; `docker build -t duora-java:ci .`, `scripts/ci/checar-imagem.sh duora-java:ci`; `frontend/node/node --test 'scripts/android/*.test.mjs'` na raiz. Auditar XML com `scripts/ci/conferir-relatorios-junit.py`: zero skips/falhas/erros. Não atualizar baseline para esconder regressão.
- [ ] Revisão independente de contratos/segurança/regressões; resolver achados, registrar head/base/revisor/comandos/CI e eventual merge SHA conforme autorização. Encerrar com limpeza seletiva de gerados reconstruíveis segundo `TASK_CLEANUP.md` global; preservar código, evidências e recursos ainda usados, com dono/condição de liberação. Nenhum deploy/push operacional é decorrência automática deste plano.

## Conferência documental e handoff

- [x] Cobertura: núcleo Q1/Q3/Q5/Q6; Q2 preservado; Q4 e Q7–Q8 encaminhados aos planos próprios, sem antecipar execução.
- [x] Passos: entregas N1–N6 têm contrato, RED/GREEN e resultado verificável; assinatura sem implementação existente está marcada como nova.
- [x] Tipos: DTO de mensagem, referências, guardas, reservas e nomes de arquivos conciliados com os autores de extensões/voz.
- [x] Review Focus: os cinco riscos possuem teste indicado na entrega proprietária.
- [x] Proporção: detalhes J1–J7 referidos sem copiar corpos de implementação. Não foram executados gates de runtime nesta autoria; nenhum gerado reconstruível foi criado ou removido.
