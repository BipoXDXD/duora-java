# Etapa 6 — Conexões, chat persistente e fundação de voz

**Estado: desenho confirmado para planejamento operacional, sem implementação iniciada.** As respostas Q1–Q8 e o produto permanecem inalterados. A orientação atual permite seguir com o plano e com o detalhamento JPA solicitado; os contratos técnicos decorrentes estão nos subplanos e passam por revisão antes da implementação. Isso não equivale a aprovação humana geral das decisões técnicas nem a gate executado. Ativação operacional, deploy e gastos permanecem separados.

## Intenção e resultado

Depois do sim mútuo, as duas pessoas precisam continuar a relação com segurança: encontrar suas conexões, consultar o perfil liberado, conversar sem perder mensagens num reinício e interromper o contato unilateralmente. O resultado principal da Etapa 6 é esse percurso completo. A voz vem depois do núcleo, construindo a fundação ausente da Etapa 7 e integrando os contextos de encontro e conexão.

O ponto de partida é o checkpoint vigente de [CONTINUACAO.md](../../../CONTINUACAO.md) e a [retomada](../../HANDOFF/retomada-duora.md): Etapa 5B consolidada em `main`, commit `cbe96ed73e250bff0f86cd3e8e37ad1b1b6180f0`. Estado de produção descrito nesses arquivos é evidência histórica; este desenho não o verificou novamente.

## Decisões aceitas na conversa

| Resposta | Decisão do usuário |
| --- | --- |
| Q1 | Avançar a Etapa 6: conexões, chat persistente, sobrevivência a reinício e corte imediato ao bloquear ou desfazer. |
| Q2 | Tratar os Minors da Etapa 5B em ciclo próprio, salvo impacto direto nesta entrega. |
| Q3 | Planejar a Etapa 6 inteira em entregas funcionais menores. |
| Q4 | Construir a base ausente da Etapa 7 em frente separada, depois do núcleo de conexões/chat. |
| Q5 | Não lidas pertencem somente ao receptor; não existe confirmação de leitura para a outra pessoa. |
| Q6 | Histórico acessível enquanto a conexão estiver ativa. Depois de desfazer, invisível para ambos e retido por até 30 dias para denúncia; depois expira. Exclusão de conta apaga suas mensagens; evidência de denúncia segue política específica. |
| Q7 | Push opcional; silêncio das 22h às 8h, em `America/Sao_Paulo`. Lembretes após 24h sem primeira mensagem ou 48h sem responder, enviados às 19h, no máximo um por pendência e um por pessoa/dia. Silêncio vale para push; chamadas continuam aparecendo dentro do app. Ativação operacional separada. |
| Q8 | Ocultar e silenciar avisos são independentes. Mensagem nova mantém a conversa oculta, em seção própria e fora do contador principal. O controle de avisos governa push. |

As demais escolhas abaixo são contratos técnicos detalhados nos planos operacionais ou contratos herdados identificados; não são novas respostas do usuário nem aprovação automática de execução.

## Objetivos, limites e abordagens

O núcleo entrega lista, conversa, perfil com foto nítida, não lidas, desfazer/bloquear e denúncia. As extensões acrescentam preferências, próximo encontro, lembretes e push. A fundação de voz oferece áudio 1:1 nos dois contextos, com autorização e segurança próprias.

Ficam fora: corrigir todos os Minors anteriores, imagens no chat de conexão, vídeo, grupos, painel administrativo completo da Etapa 8, trocar a stack ou reescrever módulos estabilizados. Não acrescentar punições por demora, limites artificiais de conversas ou exposição de quem bloqueou. Perder mensagens, revelar conteúdo após revogação ou depender da JVM que recebeu o pedido tornam a entrega inadequada mesmo com a interface funcionando.

A abordagem resultante de Q3/Q4 é **entregar percursos verticais: núcleo de conexões/chat → extensões → fundação e integração de voz**. O [índice operacional](../plans/2026-12-04-etapa-6-plano-operacional.md) coordena os planos de [núcleo N1–N6](../plans/2026-12-04-etapa-6-nucleo-operacional.md), [extensões E1–E5](../plans/2026-12-04-etapa-6-extensoes-operacional.md) e [voz V1–V8](../plans/2026-12-04-fundacao-voz-operacional.md). Essa divisão documental detalha a entrega menor já escolhida, sem mudar o produto; planos históricos não devem ser executados literalmente.

## Base atual e restrições de arquitetura

O [plano legado da Etapa 6](../plans/2026-11-22-etapa-6-conexoes-chat.md), o [plano de voz](../plans/2026-11-22-etapa-7-voz.md), a [spec social](2026-11-21-duora-social-design.md) e os [contratos entre etapas](../plans/2026-11-22-contratos-entre-etapas.md) são fontes de requisitos, reconciliadas com as decisões posteriores:

- A [ADR 0012](../../adr/0012-jpa-e-hibernate-em-modulos-novos.md) determina JPA/Hibernate nos módulos novos, entidades e repositórios confinados à infraestrutura, OSIV desabilitado, `ddl-auto=validate`, Flyway exclusivo e um dono de escrita por tabela. Preservam-se `@Version`, constraints e concorrência explícita.
- A [ADR 0002](../../adr/0002-sse-e-post-para-tempo-real.md), a [ADR 0010](../../adr/0010-estado-compartilhado-de-salas-e-streams.md) e o [desenho multi-instância](2026-12-01-multi-instancia-design.md) prevalecem sobre singleton e mapas locais como autoridade. PostgreSQL e SSE compartilhados já integram a base a preservar.
- Já existem desfazer transacional e versão da conexão. Bloqueio publica evento, mas falta completar o desfazer e o corte dos recursos da conexão. A retenção de 30 dias existente pertence ao chat do encontro.
- A última migration real é [V86](../../../src/main/resources/db/migration/V86__conexao.sql), não a V84 presumida no plano antigo. Não existem fundação de voz nem telas/rotas de conexões implementadas. A política de cabeçalhos ainda bloqueia microfone.
- Push possui inscrições e outbox, atualmente orientados a compatibilidade e `/encontrar`. A configuração padrão permanece desabilitada; não foi consultado seu estado operacional em produção.

A inspeção do [stream](../../../src/main/java/bipotheking/net/duora/eventos/web/Stream.java), do [chat do encontro](../../../src/main/java/bipotheking/net/duora/chat/ChatDoEncontro.java) e da [idempotência](../../../src/main/java/bipotheking/net/duora/web/Idempotencia.java) encontrou uma fronteira relevante: autorização SSE verifica conta/sessão/lease, mas o replay envia o JSON armazenado sem ACL do domínio. O chat existente copia texto para evento e resposta idempotente; a resposta repetida pode anteceder a autorização feita dentro do efeito. Isso exige um contrato próprio para o novo chat, sem presumir que os controles atuais já o atendem.

Não se reabrem Java, Spring, PostgreSQL, React, TypeScript, navegação, componentes e ferramentas de teste já adotados. Contratos, ADRs e privacidade precisarão refletir a implementação final; trechos antigos contraditórios não constituem autorização para regressão.

## Persistência JPA aplicada

A solicitação atual de estudar e adaptar *Java Persistence with Spring Data and Hibernate* reforça a ADR 0012. A [síntese da leitura integral](../../pesquisa/2026-12-04-jpa-adaptacao-duora.md) fundamenta o [complemento documental JPA](../plans/2026-12-04-etapa-6-adaptacao-jpa.md); a [nota de fontes oficiais](../../pesquisa/2026-12-04-jpa-fontes-oficiais.md) registra Java 25, Boot 4.2.0, Hibernate 7.4.15.Final e os limites da verificação. O detalhamento executável está nos três subplanos operacionais; a pesquisa não inicia implementação nem autoriza provas operacionais em produção/4G.

- Conservar JPA nos módulos novos, entidades/repositórios em `..infra..`, domínio puro e DTOs; legado `JdbcClient` permanece sob seu dono de escrita por tabela.
- Manter Flyway exclusivo, OSIV falso e `ddl-auto=validate`; constraints, índices e `@Version` participam do protocolo explícito de concorrência.
- Preservar IDs atribuídos, fechando detecção de entidade nova e diferenças entre `persist`, `merge` e `save`; igualdade/proxies e tipos têm contratos verificáveis.
- Definir transação curta por intenção: ACL vigente, efeito, idempotência e evento/outbox atômicos; integração JDBC/JPA exige comprovar datasource/gerenciador comuns, sem duas tecnologias escrevendo a mesma tabela.
- Auditar todos os escritores antes de novos fluxos gerenciados: bulk/nativo não ganha proteção de versão por `flushAutomatically`/`clearAutomatically`; validar condições, versão, linhas afetadas e flush/clear. A inspeção atual identifica risco de integração em desfazer, sem defeito reproduzido.
- Conciliar locks com os caminhos globais vigentes de privados, ciclo e exclusão antes de implementar; preservar hooks e CAS final da conta, sem antecipar inativação nem adquirir barreira de conta parceira depois do registry. Uma ordem parcial contas/conexão não comprova segurança global.
- Tratar `flush` como sincronização anterior ao commit; contexto real e entidades não atravessam threads/SSE. Um proxy `@PersistenceContext` injetado em singleton não torna seu contexto concreto compartilhável.
- Consultas autorizadas usam projeções, cursor `seq`, limites e recuperação completa; medir N+1, cardinalidade e `EXPLAIN`, verificando fetch/paginação no patch Hibernate efetivo.
- Retenção, exclusão e denúncia são operações próprias; cascatas, callbacks, cache de primeiro nível e filtros ORM não substituem ACL/outbox. Não adicionar Envers ou cópias de conteúdo por padrão.
- Provas usam PostgreSQL 18/Flyway, commit real, releitura independente, rollback e duas JVMs; a fixture existente precede novos slices/dependências.

## Componentes e fronteiras

`conexao` permanece dono do vínculo, consultas autorizadas, mensagens, leituras, preferências e regras de convite. `perfil` decide acesso ao perfil/foto pela conexão vigente; não basta possuir uma URL. `moderacao` resolve os contextos de denúncia e bloqueio, conservando evidências sob acesso restrito. `sala` e `encontro` continuam donos do ingresso e ciclo do próximo encontro.

O frontend oferece lista, conversa e perfil, com ações de segurança sempre acessíveis, navegação por teclado e estados de conexão indisponível. Preferências são por pessoa/conversa e sincronizadas entre abas. Ocultar não avisa a outra pessoa, não desfaz a conexão e não silencia push por si só. Ocultas conservam seu contador interno, separado do principal.

Tempo real usa o canal existente: eventos de negócio duráveis são gravados na transação do efeito, sem publicação de sucesso em rollback. Sinalização de voz e outros efêmeros não têm replay. O estado inicial e a recuperação consultam o domínio; o limite do replay SSE não limita o histórico do chat.

## Chat, ordenação e recuperação

Chat de conexão aceita somente texto de 1 a 1000 code points, com validação de texto e links seguros já existentes, aviso de saída e sem prévia externa. Imagens continuam restritas ao chat do encontro.

Mensagens têm identidade estável e ordem por `seq`, nunca pelo horário. **Uma sequência SQL isolada não garante ordem de commit:** propõe-se serializar a atribuição e confirmação por conversa no PostgreSQL, cobrindo toda a transação até commit/rollback. Assim um cursor não ultrapassa uma mensagem de número menor ainda não confirmada. A tabela de ordem global, releituras e commit/rollback está fechada documentalmente no [núcleo, N1](../plans/2026-12-04-etapa-6-nucleo-operacional.md#ordem-e-transações), incluindo exclusão, privados, decisões e eventos; sua implementação e prova continuam futuras.

O envio repetido após timeout reutiliza a mesma `Idempotency-Key`; uma nova intenção recebe outra chave. A recuperação por `depois` pagina em ordem crescente **até esgotar o intervalo pendente**. Cem itens são tamanho de página, não teto absoluto do histórico. O cliente deduplica por ID e não avança o cursor confirmado por um evento isolado que possa deixar lacunas; recuperação e SSE concorrentes precisam preservar esse contrato.

Não lidas contam apenas mensagens do outro participante. O marco de leitura só avança, pertence à própria conversa e sincroniza as abas da pessoa. Não produz sinal de “visualizado” ao remetente. Contadores e histórico permanecem corretos após reinício ou alternância de instância.

## Autorização, revogação e dados

Somente participante autenticado com conta e contexto ativos pode acessar perfil liberado, foto nítida, mensagens, sinalização ou chamada. Identificador alheio, inexistente ou indisponível recebe resposta sem conteúdo privado. Foto nítida servida a terceiros exige nova autorização e `private, no-store`; caches do cliente são invalidados ao perder acesso.

Desfazer e bloquear produzem a mesma visão para a outra pessoa: “Esta conexão não está mais disponível.” Veto do par e ingresso por convite não podem reabrir o contato. Convite é exclusivo da conexão ativa; criador não aceita o próprio, e convite expirado, consumido ou de conexão desfeita não permite ingresso.

“Imediato” significa que, após o commit da revogação, **nenhuma nova autorização** de leitura, envio ou sinalização pode ocorrer. Conteúdo já entregue, autorizado ou em voo não pode ser recolhido. O corte precisa valer entre JVMs, incluindo abas abertas, chamada e replay; apenas validar conta/sessão no SSE não comprova autorização do domínio da conexão. Novos envelopes, histórico, respostas idempotentes e despacho de avisos precisam respeitar a revogação. Rollback conserva o estado anterior e não dispara efeitos irreversíveis.

**Contrato técnico do plano, sujeito à revisão:** eventos e registros idempotentes do novo chat guardam referências mínimas à mensagem/conversa, sem duplicar seu texto. Resolver conteúdo exige ACL atual da conexão, inclusive após retry ou replay. N2 define `ReferenciaDeMensagemDaConexao`, o DTO único e a resolução REST autorizada; o evento `chat.conexao.mensagem` leva somente `{conexaoId,mensagemId,seq}`. A prova deve demonstrar o resultado: nenhum texto novo chega por um caminho que ignore a revogação. Push e sinalização também revalidam o contexto antes do despacho, inclusive quando a carga já foi retirada da outbox/mailbox.

| Dado | Regra deste desenho |
| --- | --- |
| Histórico da conexão ativa | Disponível aos dois participantes autorizados. |
| Conversa desfeita | Invisível imediatamente; até 30 dias exclusivamente para resolver contexto de denúncia, depois expira. |
| Mensagens de conta excluída | Removidas do chat e de suas cópias de conteúdo acessíveis; evidência já vinculada a denúncia tem política própria. |
| Evidência de denúncia | Acesso restrito à moderação; N5 define snapshot próprio, `denuncia.resolvida_em` e retenção de 30 dias após resolução, com atualização da política publicada na implementação. |
| Cópias técnicas | Inventariar conteúdo em eventos, respostas de idempotência, outbox e caches; minimizar, revogar acesso e definir exclusão/retenção coerentes. |

Remover a tabela principal não comprova eliminação das cópias. A [privacidade atual](../../../src/main/resources/legal/privacidade.md) descreve encontro e retenções técnicas anteriores; deverá distinguir conversa ativa/desfeita, evidências e metadados, declarando também o tratamento temporário dos metadados de sinalização no banco e suas cópias técnicas. Expiração lógica não promete remoção física instantânea sob falha, nem eliminação comprovada de backups/WAL.

## Push, lembretes e preferências

Push é opcional e usa a outbox transacional existente. No despacho, revalidar inscrição, preferência de avisos, silêncio, conta/contexto ativos e ausência de SSE válido compartilhado. Mensagem já lida, chamada encerrada, pendência resolvida ou contexto revogado não deve gerar aviso atrasado. Silêncio e avisos desligados não impedem o toque dentro do app aberto.

Corpos são genéricos, sem apelido ou trecho. Há no máximo um push de mensagem por conexão/destino em dez minutos. Cotas, deduplicação e identificação da pendência ficam no banco, seguras contra dois processadores e reinício; mapa local não satisfaz esses limites. E3/E4 fecham claim, reprocessamento e descarte no PostgreSQL, sem prometer entrega exatamente uma vez pelo provedor externo.

O lembrete respeita Q7 e a preferência de avisos de Q8, com até um por pendência e um por pessoa/dia, sem cobrança ou punição. A conversa pode sugerir cenário ainda não jogado e convite para novo encontro; mensagem de convite não é credencial suficiente para entrar. Ativar push em produção continua ação operacional separada.

## Fundação de voz e segurança

A fundação atende `ENCONTRO` e `CONEXAO`, com autorização delegada ao módulo dono do contexto. No encontro, acompanha seu ciclo; entre conexões, usa ligar/aceitar/recusar/encerrar, com toque de 45 segundos. Áudio é 1:1, microfones começam desligados e cada pessoa ativa o seu. Silenciar o outro é local e sempre acessível. Permissão negada mantém escuta e informação clara.

**Contrato técnico do plano, sujeito à revisão:** o PostgreSQL guarda o estado mínimo das chamadas e sua expiração, com exclusividade de uma chamada viva por conta entre instâncias. Não gravar o áudio da chamada nem manter histórico durável de SDP/ICE. Conforme a ADR 0010, a sinalização SSE usa a mailbox compartilhada existente no PostgreSQL, com TTL lógico de dez segundos, removida no consumo ou na coleta e sem replay para uma conexão nova. WAL, backups e filas de transporte não têm promessa de remoção física instantânea. Mapas JVM podem localizar recursos locais, nunca autorizar chamadas. Reconexão consulta o estado vigente e negocia novamente, sem reproduzir sinais antigos. Reinício não promete continuidade física de mídia.

Revogação encerra o contexto, fecha a conexão WebRTC, para/libera tracks e impede nova negociação. A política de microfone deverá ser liberada apenas onde necessária, preservando CSP e demais restrições. Credenciais TURN duram dez minutos; segredos, credenciais e SDP não aparecem em logs. O plano de voz fixa os limites herdados de SDP de 16 KiB, ICE de 1 KiB e taxas de sinal/credenciais, com provas próprias; não são capacidades instaladas.

**Dependência de segurança ainda ausente:** a spec social exige buffer local em memória dos últimos 60 segundos do áudio recebido, enviado somente após denúncia e consentimento explícito. A [Task 15 da Etapa 5](../plans/2026-11-22-etapa-5-encontro.md#task-15-clipe-de-voz-de-60-s-só-no-aparelho-para-denúncia-paridade) não está implementada e limita seu contrato a encontro, rejeitando conexão. O plano de voz aplica a mesma proteção nos dois contextos: aviso no início, sem armazenamento persistente no navegador, descarte ao terminar e envio restrito à denúncia correspondente, separado da mídia ao vivo. Formato, prazo de envio, storage, autorização de moderação e migrations estão detalhados no plano de voz, sob revisão antes da implementação; o painel completo da Etapa 8 fica fora. A integração de voz não pode declarar segurança pronta omitindo essa dependência.

Os [contratos vigentes](../plans/2026-11-22-contratos-entre-etapas.md) reservam, sem SQL aplicado: V100 mensagens; V101 leituras; V102 evidência textual/resolução de denúncia; V103 preferências; V104 claims/cadências/lembretes; V105 chamadas; V106 ocupação/cotas de voz; V107 clipes. V108–V119 permanecem livres. V70–V79 é faixa histórica fechada; não aplicar abaixo de V86 nem reservar V88 pelo plano antigo.

## Provas, entregas e decisões do construtor

Os planos operacionais sequenciam núcleo, preferências/convites/avisos e, em frente própria posterior, fundação e integração de voz com a proteção de denúncia. Cada entrega precisa ter resultado utilizável, contratos revisados e integração validada.

Para voz, o plano prevê prova local automatizável com TURN real de teste, relay forçado confirmado por estatísticas e tráfego/energia de áudio, incluindo Android quando pertinente. **Emulador não comprova celular em 4G.** A prova na rede de produção e em 4G permanece pendência explícita da Etapa 10, dependente de autorização operacional própria. TURN/CDP/emulador ainda não têm prova nesta tarefa; não há autorização para serviço pago ou ativação de TURN em produção.

Verificação futura inclui resultados, recusas, rollback e corridas: envio/revogação/exclusão, commits fora de ordem, recuperação com mais de uma página, idempotência e processadores simultâneos. Exigir duas JVMs e portas independentes usando o mesmo PostgreSQL, com reinício, replay e revogação cruzada. Preservar os [gates de merge](../../gates-de-merge.md): `verify` completo sem skips, testes/lint/build do frontend, jornadas Chromium/Firefox/WebKit, axe, imagem, scripts Android e duas capturas com 22 referências históricas preservadas. Provas de voz complementam esses gates.

A implementação usará 2–4 autores GPT 6.1 Sol/XHigh em áreas ou worktrees internas isoladas, agendados conforme as quatro vagas totais, incluindo o coordenador. Não haverá escrita simultânea no mesmo arquivo. Revisão independente, correções e validação final da integração precisam corresponder ao commit e à base atuais.

Antes de bootstrap/gates, medir espaço/swap e estimar pico mais folga, mantendo mais de 140 GB livres. Executar uma suíte pesada local por vez sob coordenação e lock global. Gerados, logs, evidências e cópias do projeto ficam na raiz original; encerramento aplica limpeza seletiva, preservando fontes e evidências, ou registra retenção com responsável e condição de liberação.

Os três subplanos e o índice operacional agora registram nomes/contratos, esquema/índices, ordem global de locks, paginação/watermarks, cópias, claims e autoria. O complemento JPA e o plano legado permanecem referências de estudo/históricas, subordinadas aos contratos vigentes e aos planos operacionais. **Nenhum gate foi executado neste trabalho documental.** O plano completo aguarda revisão antes da implementação; o método de execução já escolhido continua `subagent-driven-development`, sem reabrir o questionário. Mudanças materiais de produto, custo ou segurança exigem a decisão apropriada.

Esta frente atualizou somente documentação de desenho, retida como entregável junto da pesquisa e do complemento JPA. Não houve bootstrap, gate ou geração de dependências/builds nesta frente; o coordenador encerra o uso da extração privada do livro e sua limpeza seletiva, preservando a fonte e as evidências.
