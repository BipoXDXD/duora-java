# Etapa 6 — Complemento de persistência JPA: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Precedência operacional (2026-12-04):** registro de estudo JPA, preservado para consulta. O [índice](2026-12-04-etapa-6-plano-operacional.md) e os planos de [núcleo](2026-12-04-etapa-6-nucleo-operacional.md), [extensões](2026-12-04-etapa-6-extensoes-operacional.md) e [voz](2026-12-04-fundacao-voz-operacional.md), subordinados aos [contratos vigentes](2026-11-22-contratos-entre-etapas.md), são a fonte executável após revisão. Não executar J1–J7 isoladamente. APIs, DTOs, faixas e números propostos abaixo são históricos quando divergirem: V102 é evidência textual, V103 preferências, V104 claims; DTO/eventos e guardas finais estão no núcleo. O corpo do estudo não autoriza SQL, código ou gates.

**Goal:** Ajustar a persistência das Tasks 1–9 do plano legado à ADR 0012 e aos requisitos de concorrência, recuperação e privacidade da Etapa 6.

**Architecture:** Os novos dados de conexão usam adaptadores JPA/Hibernate em `conexao.infra`, domínio puro e DTOs explícitos. PostgreSQL coordena operações entre JVMs; serviços de aplicação delimitam a transação que reúne autorização, alteração, referência idempotente e intenção durável. O legado `JdbcClient`, incluindo os donos das tabelas de eventos e outbox, participa pela integração transacional existente, sem dupla escrita da mesma tabela.

**Tech Stack:** Java 25, Spring Boot 4.2.0, Spring Framework 7.1.0, Spring Data JPA 4.2.0, Hibernate ORM 7.4.15.Final, Jakarta Persistence 3.2.0, PostgreSQL 18 e Flyway; ferramentas de teste e frontend existentes.

**Spec:** [desenho da Etapa 6](../specs/2026-12-04-etapa-6-conexoes-chat-e-voz-design.md), [ADR 0012](../../adr/0012-jpa-e-hibernate-em-modulos-novos.md) e [síntese da adaptação](../../pesquisa/2026-12-04-jpa-adaptacao-duora.md). Este complemento modifica as decisões de persistência do [plano legado](2026-11-22-etapa-6-conexoes-chat.md); não o substitui por um plano operacional completo do produto ou da voz.

## Global Constraints

- **Estado: registro de estudo; planejamento operacional escrito, aguardando revisão antes da implementação. Não executar estas subtarefas históricas isoladamente.** Q1–Q8 são decisões aceitas; propostas técnicas, inclusive as deste complemento, não ganham aprovação automática pela leitura do livro.
- Raiz exclusiva: a raiz original deste repositório. Base documental observada: `main`, `cbe96ed73e250bff0f86cd3e8e37ad1b1b6180f0`. Não houve implementação, criação de worktree, bootstrap ou execução de teste nesta adaptação.
- Entidades, anotações ORM e repositórios Spring Data permanecem em `..infra..`; domínio sem ORM e controllers com DTOs. `spring.jpa.open-in-view=false`, `spring.jpa.hibernate.ddl-auto=validate`; Flyway é a única autoridade de schema.
- Um dono de escrita por tabela. SQL nativo, upsert, `RETURNING` e locks podem ser usados **pelo adaptador JPA dono**; isso não autoriza um segundo escritor `JdbcClient` da mesma tabela. Não migrar módulos consolidados.
- Preservar UUIDs atribuídos por `nucleo.GeradorDeIds.novo()` e `Clock` injetado; instantes em `timestamptz`. Não usar ordinal de enum, horário ou índice de coleção como sequência de chat.
- Mensagem: 1–1000 code points; sem imagens. Leitura somente do receptor, monotônica e da própria conversa; sem confirmação ao remetente. Recuperação crescente até esgotar todas as páginas; cem é tamanho de página, não teto.
- Após commit da revogação, nenhuma nova autorização revela conteúdo. Histórico desfeito invisível aos dois, retido por até 30 dias para denúncia; exclusão de conta remove suas mensagens e cópias acessíveis. Evidência de denúncia tem política própria.
- Push opcional: silêncio das 22h às 8h em `America/Sao_Paulo`; cadência de mensagem de dez minutos por conexão/destino. Lembretes após 24h/48h, às 19h, no máximo um por pendência e um por pessoa/dia. Ocultar e avisos são independentes. Ativação operacional fica separada.
- Nenhuma JVM é autoridade para autorização, exclusividade, quotas, cadência ou claims. Contexto de persistência é por transação; não compartilhar entidades/`EntityManager` entre threads, SSE ou jobs. Virtual threads não ampliam o pool de conexões.
- A última migration real é V86 (`conexao`). A reserva operacional vigente é V100 mensagens, V101 leituras, V102 evidência textual/resolução, V103 preferências, V104 claims/cadências/lembretes, V105 chamadas, V106 ocupação/cotas e V107 clipes; V108–V119 livres. Números diferentes no corpo são histórico de estudo; nunca aplicar V70–V79 sob o head atual.
- Voz vem depois do núcleo, em plano próprio da fundação ausente da Etapa 7. Este documento não implementa TURN, mídia, buffer de denúncia, prova 4G ou metadados de chamada por antecipação.
- Sem novas dependências por imitação do livro: não adicionar Querydsl, Envers, MongoDB/OGM, Spring Data REST, DAO genérico, contexto `EXTENDED`, cache de segundo nível ou OSIV.

## Review Focus

1. **Contexto gerenciado anterior à revogação nativa:** uma gravação tardia não pode restaurar a conexão; teste `ConexaoConcorrenciaJpaTest.alteracaoGerenciadaNaoReverteRevogacaoNativa`, subtarefa J2.
2. **Número menor ainda sem commit e evento maior já observado:** recuperação não perde mensagem nem avança sobre lacuna; testes `ChatDaConexaoTransacaoTest.enviosDaMesmaConversaEsperamOCommit` e `ConsultasDaConexaoJpaTest.recuperaDuzentasECinquentaSemLacunas`, J3/J4.
3. **Timeout após commit ou replay após revogação:** uma intenção produz uma mensagem e nenhum texto é resolvido com acesso revogado; teste `ChatDaConexaoTransacaoTest.retryEReplayRevalidamAConexao`, J3.
4. **Dois processadores e reinício entre claim e efeito:** quotas e lembretes não duplicam a intenção lógica; teste `CoordenacaoDeAvisosJpaTest.duasInstanciasDisputamAMesmaPendencia`, J5/J7.
5. **Bulk com objetos carregados e várias cópias do conteúdo:** exclusão/expiração não perdem pendências nem deixam texto acessível por outra rota; teste `RetencaoDeConversaJpaTest.bulkNaoRessuscitaConteudoNemDescartaPendencias`, J6.

---

## Alcance e dependências de revisão

Os nomes marcados **CRIAR** designam arquivos/testes futuros; não são capacidades existentes. Caminhos Java abaixo são relativos a `src/main/java/bipotheking/net/duora/`; testes são relativos a `src/test/java/bipotheking/net/duora/`, salvo prefixo explícito. Esta convenção evita confundir os antigos caminhos abreviados com o layout real.

| Tasks legadas | Ajuste neste complemento | Limite restante |
| --- | --- | --- |
| 1, 2 | J1/J3/J4: mapeamentos, consultas DTO, sequência e transação | Rotas, UX e foto continuam na entrega funcional do núcleo |
| 3 | J2/J6: protocolo de revogação, retenção e exclusão | Conciliar todos os escritores/locks antes de implementar caminhos atingidos |
| 4 | J5/J7: requisitos futuros de metadados/concorrência | Fundação de voz inexistente; plano posterior próprio |
| 5 | J3/J5: outbox atômica, cadência/claim no PostgreSQL | Não ativar push operacional |
| 6 | J3/J4: DTO, cursor, paginação e deduplicação consumidos pelo front | Implementação de telas permanece no plano funcional |
| 7 | J7: commit real, processos distintos, reinício e gates | E2E/visual/voz não são substituídos por testes de repositório |
| 8, 9 | J5: preferências, convites e lembretes compartilhados | Integrar ao dono de encontro sem transferir sua persistência |

**Conciliação operacional documentada:** a tabela completa `entrada → recursos adquiridos → ordem → releitura → commit/rollback` está no [núcleo, N1](2026-12-04-etapa-6-nucleo-operacional.md#ordem-e-transações), incluindo privados, ciclo, exclusão, idempotência e novos escritores. Extensões/voz consomem essa ordem. O bloqueio antigo de definição foi resolvido no planejamento; revisão do plano e provas de implementação continuam obrigatórias. Nenhum checkbox deste estudo autoriza execução.

Conservar os contratos atuais: privados fazem reserva idempotente → barreiras de contas ordenadas → registry → fila/uso/salas/histórico → eventos; exclusão faz fotos → gancho sala com barreira da conta → registry → fila/histórico/redação → dependências adicionais → eventos/fencing → CAS final da conta. **Não marcar a conta excluída antes dos ganchos.** Não adquirir barreira de outro participante depois do registry. Para caminhos que já tocam salas/convites, a conexão entra depois das guardas anteriores e antes dos eventos. Chat isolado não deve adquirir registry se não entrar em salas depois. A tabela precisa provar que nenhum caminho inverso foi introduzido, incluindo locks manuais, e definir como a exclusão impede novo escritor sem bloquear tardiamente todos os parceiros.

### J1: Schema e modelos de infraestrutura compatíveis com a stack atual

**Modifica:** Tasks legadas 1, 2, 8 e 9.

**Files:**
- **CRIAR:** `src/main/resources/db/migration/V100__mensagem_conexao.sql`, `V101__leitura_conexao.sql`, `V102__preferencia_e_convite_na_conversa.sql` (no mesmo diretório; números sujeitos à conciliação acima).
- **CRIAR:** `conexao/infra/MensagemConexaoEntity.java`, `LeituraConexaoEntity.java`, `LeituraConexaoId.java`, `PreferenciaConversaEntity.java`, `PreferenciaConversaId.java`.
- **CRIAR:** `conexao/dominio/MensagemDaConexao.java`, `TipoDeMensagemDaConexao.java`, `RepositorioDeMensagensDaConexao.java`, `RepositorioDeLeiturasDaConexao.java`, `RepositorioDePreferenciasDeConversa.java`.
- **CRIAR teste:** `conexao/infra/MapeamentoDaConexaoJpaTest.java`.
- **MODIFICAR somente se a guarda exigir:** `src/test/java/bipotheking/net/duora/arquitetura/RegrasDeArquitetura.java`. O `DuoraApplication.java` já escaneia `conexao.infra`; não ampliar `@EntityScan` para `voz.infra` antes de esse módulo existir.

**Interfaces:**
- Consome: `UUID GeradorDeIds.novo()`, `Instant Clock.instant()`, migrations até V86, `ContaId` e a conexão existente. Não mapear `conta`/`perfil`/`encontro` como novas entidades para navegar referências.
- Produz: `enum TipoDeMensagemDaConexao { TEXTO, CONVITE }` e `record MensagemDaConexao(UUID id, UUID conexaoId, ContaId autor, long seq, TipoDeMensagemDaConexao tipo, Optional<String> texto, Optional<String> encontroId, Instant criadaEm)`. `TEXTO` exige texto e ausência de encontro. **Criar** `CONVITE` exige encontro ativo, referência presente e ausência de texto, verificados na unidade transacional de J5; **reconstituir** `CONVITE` histórico admite `encontroId=Optional.empty()` após remoção do encontro. A referência histórica nunca autoriza aceite sem contexto vigente.
- Produz schema: `mensagem_conexao` com UUID atribuído, `seq bigint generated always as identity`, FK de conexão/autor, `criada_em timestamptz`, discriminador textual e CHECKs condicionais; índice único `(conexao_id, seq)` e índice de paginação correspondente. A FK `encontro_id references encontro(id) on delete set null` preserva o convite histórico. CHECKs exigem texto válido e encontro nulo para `TEXTO`; `CONVITE` exige texto nulo e permite encontro presente ou nulo. A condição de criação com encontro ativo pertence ao comando autorizado, não a uma constraint que impediria o `SET NULL` posterior. Remover/expirar encontro não apaga a mensagem nem altera a retenção Q6. Unicidade global de `seq` não cria ordem global de commit nem elimina a serialização por conversa.
- Produz schema: `leitura_conexao` PK `(conexao_id, conta_id)`, marco `bigint` e instante; `preferencia_conversa` mesma PK, `oculta_em`, `avisos default true` e `lembrete_em`. Ambas têm `versao bigint not null default 0` para o protocolo gerenciado/nativo de J5. FKs, índices e regras de exclusão são explícitos nas migrations; não há cascade de filho para conta/conexão.
- Produz política de inserção: novas entidades com ID atribuído usam `EntityManager.persist` explicitamente; comando nativo de mensagem usa `INSERT ... RETURNING` pelo mesmo adaptador dono (J3). Não usar `save` como upsert. Se um caso exigir `merge`, justificar o caso destacado e usar a instância retornada; não mesclar grafo da API.

- [ ] **Passo 1 — RED:** escrever `mapeiaUuidInstantesEnumsEAusencias`, `textoContaCodePoints`, `conviteHistoricoAdmiteEncontroRemovido` e `insercaoNovaNaoConsultaExistenciaNemMesclaGrafo`. Asserts: UUID preservado; round-trip do instante na precisão PostgreSQL; enum textual; `TEXTO` com 1000 code points, incluindo emoji suplementar, aceito, 1001 rejeitado; `TEXTO` sem texto/com encontro e `CONVITE` com texto rejeitados pela constraint. Criar convite sem encontro ativo falha no comando de J5; hidratar um convite já existente após `ON DELETE SET NULL` funciona com `Optional.empty()`, preservando ID, `seq` e histórico autorizado. Uma inserção lógica não faz `SELECT` de existência por detecção indevida de entidade nova; PK composta rejeita duplicata real.
- [ ] **Passo 2 — verificar RED:** `./mvnw -B test -Dtest=MapeamentoDaConexaoJpaTest`. Esperado: falha comportamental nas assertions após compilar a fixture; ausência de tipo/tabela só comprova a preparação incompleta, não o RED do contrato.
- [ ] **Passo 3 — implementar:** criar schema/modelos acima com classes não finais e construtor protegido sem argumentos; acesso por campo e IDs imutáveis. `Instant`, UUID e enum textual usam mapeamento nativo; texto não ganha `@Lob`. Chaves compostas têm igualdade estável. Não criar coleção de todo o histórico na conexão ou `CascadeType.ALL` genérico. `@Version Long` nos estados mutáveis gerenciados quando houver disputa; leitura/upsert atômico têm protocolo próprio em J5.
- [ ] **Passo 4 — GREEN:** repetir o comando; esperar todas as assertions aprovadas em PostgreSQL 18/Flyway/`validate`. Guardar SQL estrutural sem texto privado e metadados das constraints; executar a guarda arquitetural no gate completo. Caso seja proposto `JpaRepository.save`, acrescentar prova de sua detecção de novo com UUID preenchido e versão, antes de adotá-lo.
- [ ] **Passo 5 — checkpoint futuro:** revisar apenas esta entrega e registrar diff/evidência no SHA executado; eventual commit segue a autorização da sessão e o processo local. Nenhum commit é realizado por este documento.

### J2: Protocolo único de concorrência da conexão antes de novos escritores

**Modifica:** Tasks legadas 2, 3 e 8; precede a integração dos respectivos escritores.

**Files:**
- **MODIFICAR:** `conexao/dominio/RepositorioDeConexoes.java`, `conexao/infra/RepositorioDeConexoesJpa.java`, `ConexaoJpaRepository.java`, `ConexaoEntity.java`; `conexao/Conexoes.java`, `ConexaoAoExcluirConta.java` somente para integrar o protocolo revisto.
- **CRIAR teste:** `conexao/infra/ConexaoConcorrenciaJpaTest.java`.
- **MODIFICAR na futura conciliação documental:** `docs/superpowers/plans/2026-11-22-contratos-entre-etapas.md` e o plano operacional do núcleo, antes da execução dos fluxos atingidos.

**Interfaces:**
- Consome: `boolean RepositorioDeConexoes.desfazer(UUID id, ContaId quem, Instant agora)` e `int desfazerTodasDaConta(ContaId conta, Instant agora)`, preservando assinaturas públicas e significado das linhas afetadas.
- Produz: `Optional<Conexao> ativaPorIdParaAtualizar(UUID id, ContaId participante)` na porta, implementada com lock da linha vigente e releitura autorizada; exige transação já ativa e mantém o lock até commit/rollback. Retorna domínio, nunca a entidade gerenciada.
- Produz protocolo proposto: envios e revogações relevantes disputam a mesma linha de conexão. Bulk/native que altera `conexao` incrementa `versao`; escritores gerenciados verificam a versão. Revogar já revogada retorna zero sem novo evento; não criar um escritor paralelo da tabela.

- [ ] **Passo 1 — inventariar:** registrar no plano operacional a tabela de caminhos/locks exigida acima, incluindo SQL nativo, ganchos de exclusão, `Conexoes.criar`, eventos e ingresso por convite. Revisão deve aceitar a integração antes de alterar esses caminhos. Preservar `ExclusaoDeConta` e seu CAS final.
- [ ] **Passo 2 — RED:** criar `alteracaoGerenciadaNaoReverteRevogacaoNativa`: T1 carrega `ConexaoEntity` versão X em contexto próprio; T2 desfaz por caminho nativo e confirma; T1 tenta alteração gerenciada baseada em X. Assert: conflito otimista/rollback da tentativa antiga e `desfeita_em` preservada, versão maior que X. Acrescentar `bulkDeExclusaoIncrementaVersao`, `desfazerRepetidoNaoPublicaDeNovo` e `exclusaoEEnvioNaoInvertemLocks`; barreiras controlam a ordem, sem sleeps como prova.
- [ ] **Passo 3 — verificar RED:** `./mvnw -B test -Dtest=ConexaoConcorrenciaJpaTest`. A inspeção atual encontrou `desfazer`/`desfazerTodasDaConta` atualizando `desfeita_em` sem incrementar/testar `versao`; isso é motivo da prova, **não defeito reproduzido**. Esperar a falha correspondente antes da correção, ou registrar se a reprodução mostra proteção efetiva por outro caminho.
- [ ] **Passo 4 — implementar:** unificar predicados, incremento de versão, ordem de locks e contagem afetada no dono JPA. Bulk faz flush das pendências antes da limpeza e invalida/recarrega estado atingido; não confiar em `flushAutomatically`/`clearAutomatically` como checagem de versão. Retry, quando previsto, encerra a tentativa e repete a unidade inteira com contexto novo e mesma intenção idempotente.
- [ ] **Passo 5 — GREEN:** repetir o comando; exigir conflitos esperados tratados, ausência de revogação perdida e ausência de ciclo de locks nos interleavings testados. Guardar SQL parametrizado, versão antes/depois e linhas afetadas; não afirmar ausência universal de deadlocks a partir desses cenários.

### J3: Mensagem, sequência, idempotência e evento numa unidade de negócio

**Modifica:** Tasks legadas 2, 3, 5 e contrato consumido pela Task 6.

**Files:**
- **CRIAR:** `conexao/ChatDaConexao.java`, `MensagemDaConexaoVisao.java`, `ReferenciaDeMensagemDaConexao.java`, `conexao/infra/RepositorioDeMensagensDaConexaoJpa.java`, `conexao/web/ChatDaConexaoController.java`.
- **CRIAR teste:** `conexao/ChatDaConexaoTransacaoTest.java`; `conexao/ChatDaConexaoApiTest.java` permanece entrega funcional futura, com os casos do plano legado.
- **INTEGRAR sem transferir a escrita:** `eventos/CanalDeEventos.java`, `web/Idempotencia.java`, `notificacao/Outbox.java` e respectivos adaptadores JDBC existentes. Alterações concretas na resolução de referências do transporte dependem do plano operacional; este complemento não inventa uma API genérica de SSE.

**Interfaces:**
- Consome: `ativaPorIdParaAtualizar` (J2), `Outbox.registrar(String tipo, String titular, T carga)`, `CanalDeEventos.publicar(List<Envio> envios)` e `Idempotencia.executar(String escopo, @Nullable String chave, String impressao, Class<T> tipo, Supplier<T> efeito)`. O wrapper atual de idempotência é chamado **fora** da transação do efeito; reserva/liberação têm ciclo próprio. Não colocar `executar` dentro de um método transacional nem reescrever esse contrato global.
- Produz: `MensagemDaConexao RepositorioDeMensagensDaConexao.inserirTexto(UUID id, UUID conexaoId, ContaId autor, String texto, Instant criadaEm)` e `Optional<MensagemDaConexao> porIdAutorizada(UUID id, UUID conexaoId, ContaId participante)`; a inserção usa SQL nativo JPA parametrizado com `RETURNING` de `seq` e valores gerados, após o lock da conversa.
- Produz: `MensagemDaConexaoVisao ChatDaConexao.enviar(UUID conexaoId, ContaId autor, String texto, @Nullable String chave)` como orquestração externa; efeito interno transacional usa `REQUIRED`/template existente e o mesmo datasource/gerenciador de JPA/JDBC. `record ReferenciaDeMensagemDaConexao(UUID conexaoId, UUID mensagemId)` é o valor idempotente e referência durável proposta, sem texto; resolver a visão sempre verifica ACL atual, inclusive repetição.
- Produz DTO de texto: `record MensagemDaConexaoVisao(UUID id, long seq, boolean minha, List<SegmentoVisao> segmentos, Instant criadaEm)`, usando `texto.SegmentoVisao` existente; a extensão de convite da Task 8 preserva a separação de entidade e visão. Envelope externo mantém `chat.conexao.mensagem`; armazenamento interno de referência não é um novo contrato de JSON público.

- [ ] **Passo 1 — RED:** criar `enviosDaMesmaConversaEsperamOCommit` com T1 pausada após obter `seq`, T2 em outra transação tentando enviar e T3 consultando. Assert: T2 não confirma sobre T1 pendente; após commit existem ambas em ordem, e após rollback de T1 há somente a mensagem confirmada de T2. Gaps de sequência causados por rollback são permitidos; perder mensagem confirmada não é.
- [ ] **Passo 2 — RED:** criar `rollbackDepoisDoFlushNaoDeixaSucesso` e `retryEReplayRevalidamAConexao`. Asserts em conexão independente: falha depois do flush reverte mensagem, conclusão idempotente de sucesso, evento e outbox; retry após commit retorna o mesmo ID e uma linha de mensagem; revogar antes do retry/replay impede resolver texto, mesmo com reserva já respondida. A reserva técnica sem sucesso não é contabilizada como efeito confirmado. Cobrir rollback exigido para checked exception no ponto efetivo de chamada Spring.
- [ ] **Passo 3 — verificar RED:** `./mvnw -B test -Dtest=ChatDaConexaoTransacaoTest`; esperar falhas das invariantes acima, sem transação de teste envolvendo todo o caso.
- [ ] **Passo 4 — implementar:** adquirir guardas na ordem revisada, autorizar estado atual, persistir mensagem/seq, referência idempotente, eventos e outbox no mesmo efeito transacional. O lock da conversa cobre a atribuição de `seq` até commit. Não publicar sucesso no flush, em callback ORM ou em `REQUIRES_NEW`. Componentes JDBC de outras tabelas participam da mesma conexão transacional quando a integração o suporta; comprovar a participação real, não apenas a presença de `@Transactional`.
- [ ] **Passo 5 — GREEN:** repetir o comando. Registrar contagens por tabela após commit/rollback, fronteira/gerenciador efetivos e SQL de lock/INSERT; provar que eventos/respostas armazenados não contêm texto do novo chat. Nenhum lock atravessa envio de rede/push/SSE. Comportamento de replay/resolução ainda depende do contrato operacional revisado do transporte.

### J4: Consultas DTO, keyset e orçamento de SQL por percurso

**Modifica:** Tasks legadas 1, 2, 6 e 9.

**Files:**
- **CRIAR:** `conexao/ConsultasDaConexao.java`, `ConexaoResumo.java`, `PerfilDaConexao.java`, `conexao/infra/ConsultasDaConexaoJpa.java`.
- **CRIAR testes:** `conexao/infra/ConsultasDaConexaoJpaTest.java`; **CRIAR/MODIFICAR após existir pela Task 6:** `frontend/src/conexao/useConversa.test.tsx`.
- **CRIAR na entrega funcional:** `conexao/web/ConexoesController.java`; entidades/repositórios de J1 são consumidos, sem novo dono de tabela.

**Interfaces:**
- Consome: `MensagemDaConexao`, `MensagemDaConexaoVisao`, marcos/preferências de J1/J5 e portas de perfil existentes; autorização vigente em toda consulta.
- Produz: `List<MensagemDaConexao> antes(UUID conexaoId, ContaId participante, long seqExclusivo, int limite)` e `depois(UUID conexaoId, ContaId participante, long seqExclusivo, int limite)` na porta de mensagens. `antes`: decrescente, limite 1–50, padrão 30; `depois`: crescente, páginas até 100. Um pedido não aceita ambos os cursores.
- Produz: `List<ConexaoResumo> ConsultasDaConexao.listar(ContaId participante, boolean ocultas)`; resumo preserva campos públicos legados e acrescenta `oculta`, `avisos` e `lembrete` na entrega das Tasks 8/9. Ordenação: último `seq` decrescente, sem mensagem por último, `criada_em` decrescente e UUID como desempate estável. `Optional<PerfilDaConexao> perfil(UUID conexaoId, ContaId participante)` não expõe `ContaId` nem entidade.
- Produz orçamento: lista/contadores/última mensagem em **um comando SQL de dados** por listagem, como o contrato legado; verificações de sessão/conta do HTTP são contadas separadamente. Histórico: um comando SQL de dados por página, sem `COUNT` total nem carregamento de coleção. DTO completo dentro da fronteira prevista, OSIV falso.

- [ ] **Passo 1 — RED:** criar `listaSemNMaisUm` com 1, 20 e 100 conexões em contexto limpo; assert de um SQL de dados por chamada, sem inicialização posterior durante serialização. `incluiConexaoSemMensagemSemMultiplicarContagem`: zero filhos aparece, duas preferências não duplicam não lidas. Conferir campos selecionados e ausência de texto/URL de conexão alheia.
- [ ] **Passo 2 — RED:** criar `recuperaDuzentasECinquentaSemLacunas` e o caso frontend correspondente. Asserts: páginas `100 + 100 + 50`, IDs finais exatamente os 250 confirmados esperados, ordem estritamente crescente por `seq`, SSE duplicado não duplica item, cursor confirmado não avança por evento isolado. A massa inclui gaps legítimos de rollback e consumo de `seq` por outra conversa: não esperar `seq + 1` nem valores consecutivos. Combinar com a interleaving T1 pendente/T2 tentando confirmar de J3; a garantia é não pular mensagens confirmadas desta conversa, não ordenar commits de todas as conversas. Página vazia encerra recuperação; conexão revogada em qualquer página nega o conteúdo seguinte. Testar limites e cursores simultâneos inválidos.
- [ ] **Passo 3 — verificar RED:** `./mvnw -B test -Dtest=ConsultasDaConexaoJpaTest`; frontend entra nos comandos da entrega funcional e no `verify`, sem inventar script ainda inexistente.
- [ ] **Passo 4 — implementar:** projeção DTO/consulta nativa no adaptador JPA quando `LATERAL`/agregação for a forma adequada; parâmetros vinculados e ordenação fechada. Usar índice `(conexao_id, seq)`; não trocar por `EAGER`, fetch de várias coleções ou offset. Não assumir comportamento antigo de fetch com limite: observar SQL Hibernate 7.4 efetivo.
- [ ] **Passo 5 — GREEN e plano:** repetir o comando, registrar número de SQL/linhas/colunas e `EXPLAIN (ANALYZE, BUFFERS)` de lista, histórico e contadores em PostgreSQL 18 com volume representativo e contexto limpo. Guardar plano e parâmetros sintéticos, sem texto real. Orçamento de consultas não prova sozinho volume ou latência aceitáveis.

### J5: Leitura, preferências, convites e claims compartilhados

**Modifica:** Tasks legadas 2, 5, 8 e 9; estabelece limites que o futuro plano da Task 4 deve consumir.

**Files:**
- **CRIAR:** `conexao/infra/RepositorioDeLeiturasDaConexaoJpa.java`, `RepositorioDePreferenciasDeConversaJpa.java`, `CoordenacaoDeAvisosJpa.java`; `conexao/PreferenciasDeConversa.java`, `LembretesDeConversa.java`, `ConviteNaConversa.java`, `ProximoPasso.java`; `conexao/dominio/LembreteDeConversa.java`, `Lembrete.java`, `UltimaMensagem.java`, `PendenciaDeConversa.java`, `CoordenacaoDeAvisos.java`.
- **CRIAR:** `src/main/resources/db/migration/V103__coordenacao_de_avisos_de_conversa.sql` (número proposto, condicionado à conciliação de faixas).
- **CRIAR:** `notificacao/AvisoDeConversa.java`, `ManipuladorDeAvisoDeConversa.java`, `ManipuladorDeLembrete.java`; integrar `push.EnvioDePush` e `push.InscricoesDePush` **existentes**, sem criar cópias em `notificacao`.
- **CRIAR ponte de convite:** `sala/ConvitesDeConexao.java`; **MODIFICAR:** `sala/EncontrosPrivados.java`, `sala/AberturaDeEncontro.java`, `encontro/PonteDeEncontros.java` e `encontro/Encontros.java` para compartilhar efeitos protegidos e acrescentar ingresso por ID. Esses contratos novos dependem do gate operacional de J2.
- **CRIAR testes:** `conexao/infra/LeituraEPreferenciasJpaTest.java`, `CoordenacaoDeAvisosJpaTest.java`, `conexao/ProximoPassoApiTest.java` e `sala/ConvitesDeConexaoTest.java`.

**Interfaces:**
- Produz: `boolean RepositorioDeLeiturasDaConexao.avancar(UUID conexaoId, ContaId conta, long ate, Instant agora)`; só atualiza a própria conversa e somente para `seq` existente nela; upsert usa `greatest`, retorna se houve avanço e incrementa versão somente quando altera o marco. O evento de leitura vai somente às abas da própria conta.
- Produz: `void RepositorioDePreferenciasDeConversa.ocultar(UUID conexaoId, ContaId conta, boolean oculta, Instant agora)` e `void avisos(UUID conexaoId, ContaId conta, boolean ativos)`; updates de colunas distintas não sobrescrevem a preferência concorrente, incrementam a versão quando mudam estado e exigem autorização vigente.
- Produz: `record PendenciaDeConversa(UUID conexaoId, String id)` e `boolean CoordenacaoDeAvisos.reservarMensagem(ContaId destino, UUID conexaoId, UUID eventoId, Instant agora)`; `boolean reservarLembrete(ContaId destino, List<PendenciaDeConversa> pendencias, LocalDate dia, Instant agora)`. V103 guarda cadência/claims por chave estável, com unicidade por evento, por pendência e por `(destino, dia)`; reservar lembrete inclui todas as conversas cobertas e o avanço do marco na mesma transação, sem deixar claim parcial quando a quota diária perder a disputa.
- Produz: identidade de pendência estável a partir de conexão + tipo + início da pendência; data civil em `America/Sao_Paulo`. A função pura `Optional<Lembrete> LembreteDeConversa.pendencia(Instant conexaoCriadaEm, Optional<UltimaMensagem> ultima, ContaId eu, Instant agora)`, `record UltimaMensagem(ContaId autor, Instant em)` e os limites de 24h/48h seguem a Task 8. Cadência de dez minutos é intervalo móvel por destino/conexão, não bucket de relógio que permita dois avisos adjacentes.
- Consome APIs **existentes**: `sala.AberturaDeEncontro.abrirPrivado(ContaId criador, String cenarioId) -> ConvitePrivado`; a fachada `sala.EncontrosPrivados.criar(ContaId conta, Optional<String> cenarioId, @Nullable String chave) -> ConvitePrivado` envolve idempotência, e `entrar(ContaId convidado, String convite, @Nullable String chave) -> EncontroAberto` faz o mesmo no ingresso por token. **Não existe** `encontro.Encontros.abrirPrivado` público. Não chamar as fachadas com `Idempotencia.executar` dentro da transação do chat, nem invocar diretamente `AberturaDeEncontro` para contornar as políticas da fachada.
- Produz ponte **CRIAR** `sala.ConvitesDeConexao.criarNaTransacao(ContaId criador, String cenarioId) -> ConvitePrivado` e `aceitarPorIdNaTransacao(String encontroId, ContaId criador, ContaId convidado) -> EncontroAberto`. Ambas exigem transação ativa (`MANDATORY`), sem wrapper idempotente próprio. `ConviteNaConversa` mantém uma única orquestração idempotente fora da transação e reúne encontro, mensagem e referência de sucesso no efeito compartilhado. A ponte reutiliza efeitos protegidos da fachada: **CRIAR** `EncontrosPrivados.criarNaTransacao(ContaId criador, Optional<String> cenarioId) -> ConvitePrivado` e `aceitarPorIdNaTransacao(String encontroId, ContaId criador, ContaId convidado) -> EncontroAberto`, extraindo/compartilhando as verificações já feitas pelos caminhos de criar/aceitar. Preservar limite de taxa, cota de conta nova, perfil, cenário sorteável, ocupação/capacidade, vetos, saída da fila, histórico e releitura após guardas; não duplicar um atalho sem essas políticas.
- Produz extensão **CRIAR** na porta `AberturaDeEncontro`: `EncontroAberto entrarPrivadoPorId(String encontroId, ContaId criador, ContaId convidado)`, implementada por `encontro.PonteDeEncontros` e seu dono de estado. O ID não é credencial: confirmar encontro privado aberto, criador esperado, convidado distinto, vaga e prazo atuais sob as guardas. `ConviteNaConversa` confirma que ambos pertencem à conexão ativa no ponto acordado pela tabela global de locks; estado removido, vencido, consumido ou revogado recebe a recusa de convite, sem ingresso.
- Produz `inserirConvite(UUID id, UUID conexaoId, ContaId autor, String encontroId, Instant criadaEm)` na porta de mensagens: criação rejeita ID ausente ou encontro já indisponível; somente `encontroId`/metadados autorizados chegam ao histórico, sem persistir o token `ConvitePrivado.convite`. Aceite consome a ponte nova, não uma API pública fictícia em `encontro.Encontros`. O encaixe das guardas da ponte com conexão JPA, encontro JDBC e exclusão é parte do gate operacional J2; não adquirir conta/registry depois de um lock de conexão incompatível.

- [ ] **Passo 1 — RED:** `avancoConcorrenteNaoRegredeNemNotificaRemetente`: disputas de `ate=20` e `ate=10` deixam 20; `seq` de outra conversa recebe 422 e nenhuma alteração; somente abas do receptor recebem evento. `ocultarEAlterarAvisosPreservamColunasIndependentes`: concorrência mantém ambas as escolhas; mensagem nova não desoculta e contador principal exclui ocultas.
- [ ] **Passo 2 — RED:** `duasInstanciasDisputamAMesmaPendencia`, `cadenciaSobreviveAoReinicio`, `silencioEPreferenciaSaoRevalidadosNoDespacho`. Asserts: uma intenção diária para três conversas, uma por pendência, 9:59 rejeita/10:00 permite; 21:59 permite/22:00 rejeita/07:59 rejeita/08:00 permite push; consumo depois de revogar, ler, silenciar ou resolver pendência não envia aviso atrasado. Sem apelido/texto na carga.
- [ ] **Passo 3 — RED:** `convidarCriaEncontroEMensagemNaMesmaTransacao` força falha entre ambos: zero encontro novo, mensagem, consumo de cota durável e intenção de sucesso confirmados. `pontePreservaPrecondicoesECotasDaFachada` prova recusas por perfil/cenário/cota/ocupação e ausência de mensagem parcial, sem `Idempotencia.executar` aninhado. Duas aceitações produzem um ingresso; criador, terceiro, vencido ou contexto revogado não entram. `encontroExpiradoOuRemovidoNaoApagaMensagemNemPermiteAceite` confirma histórico legível após expiração e, após remoção, FK nula reconstituída; os dois casos recusam aceite posterior sem alterar Q6. A prova operacional concorre criar/aceitar pela ponte com exclusão, revogação e rollback em transações independentes, incluindo políticas do outro domínio e a ordem global de guardas. Claims/constraints protegem ausências e invariantes entre linhas; `@Version` de uma entidade não basta.
- [ ] **Passo 4 — verificar RED:** `./mvnw -B test -Dtest=LeituraEPreferenciasJpaTest,CoordenacaoDeAvisosJpaTest,ProximoPassoApiTest,ConvitesDeConexaoTest`; esperar falha das assertions, não assumptions ou banco errado.
- [ ] **Passo 5 — implementar e GREEN:** upserts/updates condicionais/`RETURNING` no dono JPA, constraints Flyway e tratamento do resultado/linhas afetadas; repetir comando. Claim transacional não garante exatamente uma entrega no provedor: documentar expiração, retry após falha e janela entre efeito externo/registro; não manter lock durante rede. Revalidar conta, conexão, preferências, silêncio, pendência e SSE compartilhado no despacho. Cadência/claim não devem ser mapas locais.
- [ ] **Passo 6 — contrato de voz posterior:** registrar no plano próprio que estado mínimo, expiração, uma chamada viva por conta, claims e quotas são PostgreSQL compartilhados; `@Version` não fecha exclusividade entre linhas. Nenhum arquivo `voz` ou migration de chamada nasce nesta subtarefa. Sinalização segue mailbox efêmera/TTL e não contém histórico durável de SDP/ICE; testes e buffer de denúncia ficam no plano próprio, após o núcleo.

### J6: Retenção e exclusão explícitas, incluindo bulk e cópias

**Modifica:** Tasks legadas 2, 3, 5 e 8.

**Files:**
- **CRIAR:** `conexao/RetencaoDeConversaDesfeita.java`, `ChatDaConexaoAoExcluirConta.java`, `ContextoDeDenunciaMensagemConexao.java`, `conexao/infra/LimpezaDeConversaJpa.java`.
- **MODIFICAR:** adaptadores JPA de J1/J3/J5 e `conexao/ConexaoAoExcluirConta.java` somente nos contratos conciliados; não mover o CAS final de `conta/ExclusaoDeConta.java`.
- **CRIAR teste:** `conexao/infra/RetencaoDeConversaJpaTest.java`; **ATUALIZAR na entrega funcional:** `src/main/resources/legal/privacidade.md` e contratos de retenção antes de publicar o comportamento.

**Interfaces:**
- Consome: `AoExcluirConta.excluir(ContaId conta)` e `PoliticaDeRetencao` existentes; política `conversa-desfeita`, `P30D`, referência `conexao.desfeita_em`, lote máximo 1000, métrica `tamanho()` conforme a interface real.
- Produz no adaptador: `int apagarExpiradas(Instant limite, int tamanhoDoLote)` e `int apagarDaConta(ContaId conta)`; retorno registra linhas principais afetadas e evidência separada das dependentes, não um sucesso presumido.
- Produz inventário de conteúdo: mensagem, referência/evento SSE, resposta idempotente, outbox, contexto/evidência de denúncia e caches conhecidos. No novo chat eventos/idempotência guardam referências; denúncia acessa evidência pela política específica, nunca por uma rota de histórico desfeito liberada ao usuário.

- [ ] **Passo 1 — RED:** `desfazerOcultaMasNaoApagaAntesDoPrazo`: conversa ativa não expira, 29 dias mantém, 30 dias + 1 s expira; lote com 1001 linhas processa no máximo 1000 por chamada e continua na próxima. `excluirAutorRemoveSuasMensagensPreservandoEvidenciaAutorizada`: remove mensagens/cópias acessíveis do autor sem apagar mensagem alheia nem a evidência regida por outro dono.
- [ ] **Passo 2 — RED:** `bulkNaoRessuscitaConteudoNemDescartaPendencias`: carregar entidade, fazer alteração legítima pendente, executar operação de limpeza após flush, limpar contexto e reler por conexão independente; assert de alteração preservada e conteúdo removido ausente. A tentativa de usar contexto antigo não restaura linha nem revogação. Cobrir envio concorrente à exclusão e rollback integral dos ganchos.
- [ ] **Passo 3 — verificar RED:** `./mvnw -B test -Dtest=RetencaoDeConversaJpaTest`; comparar estado de cada cópia inventariada e linhas afetadas, sem confiar em callback/spy como prova de remoção.
- [ ] **Passo 4 — implementar:** escolher DML limitado com ordem de FKs/índices e sincronização explícita do contexto. Cascata ORM, `orphanRemoval` e `ON DELETE CASCADE` não são intercambiáveis; desfazer não apaga automaticamente o histórico. Não depender de `@PostRemove` para eventos, exclusão de arquivos, outbox ou evidência; não adicionar Envers.
- [ ] **Passo 5 — GREEN:** repetir comando e verificar consultas autorizadas, replay/retry, contagens e ausência de texto nas cópias técnicas após remoção. Guardar SQL e resultados sintéticos, sem conteúdo privado; registrar retenção de evidência e limites de remoção física de WAL/backups. Atualizar política publicada é entrega, não prova jurídica fornecida pelo livro.

### J7: Provas de commit, processos independentes e integração final

**Modifica:** Task legada 7 e critérios de conclusão das Tasks 1–9; não substitui seus testes funcionais.

**Files:**
- **CRIAR:** `src/test/java/bipotheking/net/duora/multiinstancia/ConexoesDuasJvmTest.java` e `AplicacaoConexoesEmProcesso.java` (fixture de processos, não bean de produção).
- **REUTILIZAR/ESTENDER somente se necessário:** `src/test/java/bipotheking/net/duora/web/BancoDeInstanciasDeTeste.java`, `BancoDeTeste.java`; fixture de schema exclusivo `e2e/IsolamentoSqlDasJornadas.java` para jornadas, sem reset global de `public`.
- **CRIAR na entrega funcional:** `src/test/java/bipotheking/net/duora/e2e/ConversaSobreviveReinicioIT.java`, `BloqueioCortaNaHoraIT.java`; demais testes legados de UI/axe seguem o plano operacional.

**Interfaces:**
- Consome: casos J1–J6, APIs/DTOs legadas e `BancoDeInstanciasDeTeste.iniciar()`. Não confundir dois contextos Spring dentro de uma JVM com a prova exigida de dois processos.
- Produz fixture: `void iniciar()`, `void parar()`, `URI url()`, `long pid()` em `AplicacaoConexoesEmProcesso`; duas JVMs e portas distintas, mesmo PostgreSQL 18/schema de teste exclusivo. Encerrar somente processos/schema pertencentes à fixture; reinício conserva o banco e troca o PID.
- Produz evidência por SHA/base: comandos, XMLs reais, SQL/linhas afetadas, planos, PIDs/portas e resultados observados, sem credenciais ou corpos privados. Zero falhas, erros e skips nos gates aplicáveis.

- [ ] **Passo 1 — preparar isolamento:** confirmar destino PG18, datasource/Flyway no mesmo schema e limpeza exclusiva; processos distintos não executam fixtures que truncam o mesmo `public`. Não usar `@DirtiesContext` como reset do banco. Não envolver a prova inteira em `@Transactional` de teste; usar commits/rollbacks reais e releitura em conexões independentes.
- [ ] **Passo 2 — RED:** `historicoLeituraECadenciaSobrevivemTrocaDeJvm` alterna operações entre A/B, reinicia A, recupera todas as páginas e compara IDs/contador/cadência. `revogacaoEmAImpedeRetryReplayEEnvioEmB` confirma revogação em A antes das novas autorizações em B; nenhum texto é resolvido. `exclusaoConcorrenteNaoRessuscitaMensagens` força os interleavings de J2/J6 e confirma rollback/commit. `duasJvmNaoDuplicamClaim` disputa a mesma pendência e reinicia entre claim e processamento, observando o efeito lógico permitido.
- [ ] **Passo 3 — verificar RED/GREEN:** `./mvnw -B test -Dtest=ConexoesDuasJvmTest`; registrar RED comportamental antes da implementação necessária e GREEN após integração. Os testes de J1–J6 precisam passar juntos no gate; relato isolado de um autor é evidência parcial.
- [ ] **Passo 4 — revisar infraestrutura de teste:** a rota inicial é a fixture PostgreSQL existente. Se houver motivo concreto para slice, verificar dependência sob o BOM 4.2.0 e import atual `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`, impedir substituição por banco embarcado e manter Flyway/`validate`. O slice com rollback não comprova commit/outbox. Não adicionar módulo de teste porque um exemplo antigo o usa.
- [ ] **Passo 5 — executar gates completos após autorização de execução e preflight:** aplicar os comandos abaixo em série, no candidato/base atuais, preservando a coleta completa e as duas capturas/22 referências históricas. Não desabilitar hooks, elevar limites, usar flags de skip ou mascarar infraestrutura com assumptions. Testes novos ainda inexistentes não são executados nesta adaptação documental.
- [ ] **Passo 6 — revisão e encerramento:** revisor diferente do autor confere contratos, regressões e segurança do commit atual; resolver achados e revalidar mudanças relevantes. Salvar evidências e aplicar limpeza seletiva de gerados exclusivos ou retenção atribuída, sem remover fontes, Git, bancos/volumes e evidências.

## Comandos futuros e coordenação

Os comandos focados acima são ciclos de desenvolvimento, **não gates de merge**. Os comandos obrigatórios vêm de [gates-de-merge.md](../../gates-de-merge.md); conferir sua versão vigente antes de executar:

| Verificação | Comando |
| --- | --- |
| Compilação, formatação, unidade/API, lint/build/Vitest e cobertura | `./mvnw -B verify` |
| Duas capturas e 22 comparações históricas | `./mvnw -B -Pvisual verify` |
| Jornadas Chromium | `./mvnw -B -Pe2e verify -Dnavegador=chromium` |
| Jornadas Firefox | `./mvnw -B -Pe2e verify -Dnavegador=firefox` |
| Jornadas WebKit | `./mvnw -B -Pe2e verify -Dnavegador=webkit` |
| Scripts Android | `frontend/node/node --test 'scripts/android/*.test.mjs'` |
| Imagem | `docker build -t duora-java:ci .` seguido de `scripts/ci/checar-imagem.sh duora-java:ci` |

Depois de trocar branch/conjunto de migrations, usar execução limpa conforme o gate (`./mvnw -B clean verify` e variantes de perfil), salvando evidências anteriores antes do `clean`. Inspecionar relatórios pelo checker atual `scripts/ci/conferir-relatorios-junit.py` com os diretórios reais do job; zero F/E/S é evidência dos XMLs, não prova de que nenhuma classe sumiu da coleta. Smokes reais AWS/Turnstile e prova operacional/4G de voz mantêm seus estados separados, sem autorização implícita.

Implementação futura: 2–4 autores `gpt-6.1-sol`/`xhigh`; quatro vagas totais incluem o coordenador, logo no máximo três autores simultâneos. Agendar ondas quando necessário. Áreas de escrita isoladas dentro da raiz original, um autor por worktree/área, sem editar simultaneamente controllers, migrations ou fixture compartilhada. Não criar worktrees nesta etapa documental. Separar fronteiras/schema, consultas e integração por responsabilidade; ordem J2 → J3 e integração J5/J6 depende dos contratos, sem paralelismo artificial.

Antes de bootstrap/gates, medir bytes livres/swap e estimar pico + folga; só iniciar ambiente se `livre - pico - folga > 140.000.000.000`. Uma suíte pesada local por vez, com janela coordenada e lock global da raiz `.claude/locks/duora-pesado.lock`, conforme o gate. Não reutilizar banco que outra fixture reinicializa. Caches/dependências só são compartilhados se não houver escrita concorrente/incompatibilidade.

## Autoavaliação e estado desta entrega documental

- Cobertura: cada decisão de persistência das Tasks 1–9 está ligada a J1–J7; as cinco classes de falha têm testes nomeados. Não há alegação de cobertura integral da UX, transporte SSE ou segurança de voz por este complemento.
- Consistência: portas de conexão existentes são preservadas; novas assinaturas e DTOs são propostas explícitas; `MensagemDaConexao`, `MensagemDaConexaoVisao` e `ReferenciaDeMensagemDaConexao` têm funções distintas. Exemplos do livro são dados técnicos históricos, não instruções de execução.
- Estado atual: planos operacionais de núcleo/extensões/voz e contratos registram guardas, referência SSE/idempotente, reservas e autoria. As pendências antigas de definição não são bloqueios atuais; falta revisão do plano antes da implementação e, depois, executar as provas correspondentes. Este estudo não declara essas provas concluídas.
- **Verificação documental:** leitura das quatro notas autorais, ADR 0012, desenho, contratos e gates; inspeção dos caminhos/assinaturas citados e revisão deste plano. **Não executado:** testes, Maven, bootstrap, instalação, commit, push, merge, deploy e prova de produção. Todos os checkboxes permanecem abertos.
- **Encerramento:** somente este complemento e as correções delimitadas no plano legado são entregáveis desta frente. Não foram criados worktrees, dependências ou builds; não há gerado reconstruível exclusivo a remover. Arquivos existentes e evidências são preservados; coordenador recebe a autoria e retém os documentos para revisão.
