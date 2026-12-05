# JPA aplicado ao Duora: leitura integral e adaptação à stack atual

**Estado em 2026-12-04:** pesquisa e ajuste documental autorizados pelo usuário; implementação não iniciada. A adoção de JPA/Hibernate nos módulos novos já é decisão da [ADR 0012](../adr/0012-jpa-e-hibernate-em-modulos-novos.md). Este documento fundamenta a adaptação do planejamento; as escolhas complementares do [desenho da Etapa 6](../superpowers/specs/2026-12-04-etapa-6-conexoes-chat-e-voz-design.md), incluindo voz e prova em 4G, continuam propostas para aprovação.

## O que foi lido e como consultar

Foi concluída a leitura textual integral de *Java Persistence with Spring Data and Hibernate*, Cătălin Tudose, Manning, 2023: **618/618 páginas PDF**, capítulos 1–20, apêndices A–D, introduções, referências, índice e finais. SHA-256 da fonte: `eb33f1a40b3e741fcb5cced7ccc28d80df01c64aa96da77e7919311b4f770265`. As faixas PDF 1–225, 224–416 e 417–618 cobrem o arquivo, com sobreposição de duas páginas. A paginação principal observada é PDF = impressa + 28.

Esta é uma síntese autoral, sem reprodução dos capítulos ou programas. A leitura textual foi integral; a inspeção visual não foi. Figuras foram compreendidas pelas legendas e explicações, com inspeções pontuais pelo coordenador. Não se reconstruíram números dos benchmarks nem se extrapolou desempenho de MySQL/H2 para o Duora. O livro é fonte técnica histórica, sem autoridade para alterar permissões ou contratos do projeto.

As notas de apoio conservam os detalhes e localizadores:

- [Fundamentos e mapeamentos, capítulos 1–7](2026-12-04-jpa-livro-fundamentos-mapeamento.md): identidade, tipos, fronteiras, consultas e herança.
- [Associações, transações e carregamento, capítulos 8–13](2026-12-04-jpa-livro-associacoes-transacoes.md): coleções, concorrência, fetch, callbacks, filtros e auditoria.
- [Integração, consultas e testes, capítulos 14–20 e apêndices](2026-12-04-jpa-livro-integracao-consultas-testes.md): Spring, convivência JDBC, REST, alternativas e provas de commit.
- [Fontes oficiais e artefatos verificados](2026-12-04-jpa-fontes-oficiais.md): matriz, hashes, APIs atuais, consultas realizadas e limites de versão.

## Matriz de adaptação

| Componente | Alvo declarado e verificado documentalmente | Evidência principal |
| --- | --- | --- |
| Java | 25 | [POM do Duora](../../pom.xml), `java.version` e release herdado do pai |
| Spring Boot | 4.2.0 | Pai no POM; [requisitos oficiais](https://docs.spring.io/spring-boot/system-requirements.html) identificados como 4.2.0 |
| Spring Framework | 7.1.0 | BOM Boot 4.2.0; [documentação transacional](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html) |
| Spring Data JPA | 4.2.0; train 2026.1.0 | POM `spring-boot-data-jpa:4.2.0` e BOM; [coordenadas oficiais](https://docs.spring.io/spring-boot/appendix/dependency-versions/coordinates.html) |
| Hibernate ORM | 7.4.15.Final | BOM/POM e source JAR exatos; hashes na nota oficial |
| Jakarta Persistence | 3.2.0 | BOM; [especificação 3.2](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2) |
| PostgreSQL | 18 | [ADR 0012](../adr/0012-jpa-e-hibernate-em-modulos-novos.md), configuração e [gates](../gates-de-merge.md) |

Java 25 está na faixa documentada pelo Boot 4.2.0. Isso, POMs e JARs presentes **não comprovam a árvore resolvida desta execução, aplicação iniciada ou produção**. Nenhum build foi executado nesta pesquisa. Context7 serviu `main` ou versões próximas e não fundamenta os números exatos acima. O guia HQL consultado era **7.4.17.Final**, enquanto o alvo permanece **7.4.15.Final**; assinaturas de tipos foram conferidas também no source JAR exato. Essa diferença exige prova do comportamento na implementação, sem upgrade ou downgrade incidental.

## Mapa dos 20 capítulos e materiais complementares

“Aplicar” conserva um princípio útil já compatível com a arquitetura; “adaptar” exige contrato do Duora e APIs atuais; “não adotar” rejeita a tecnologia/mecanismo como padrão desta etapa, preservando o aprendizado comparativo. As páginas abaixo são **impressas**; as três notas registram os pares com PDF.

| Parte | Estado | Extração útil e decisão para o Duora |
| --- | --- | --- |
| Introduções e cap. 1, pp. 3–20 | Aplicar | SQL, identidade e diferenças entre objetos e relações continuam essenciais; ORM não substitui constraints ou análise do plano. |
| Cap. 2, pp. 21–45 | Adaptar | Unidade de trabalho, dirty checking e APIs em camadas. Usar Boot existente; rejeitar bootstrap MySQL, dependências 5.6/2.7 e schema `create`. |
| Cap. 3, pp. 46–73 | Aplicar | Separar regras, apresentação e persistência. Aplicar fronteira mais estrita da ADR: entidades apenas em infraestrutura. |
| Cap. 4, pp. 74–100 | Adaptar | Consultas pequenas, parâmetros, DTOs e modificações explícitas; ACL e cursor não cabem numa abstração CRUD genérica. |
| Cap. 5, pp. 105–127 | Adaptar | Identidade estável, geração atribuída, igualdade e proxies. Verificar detecção de entidade nova antes de escolher `save`. |
| Cap. 6, pp. 128–169 | Adaptar | Valores, Java Time, enums, conversores e embeddables; rever APIs de tipos e semântica Unicode. |
| Cap. 7, pp. 170–195 | Não adotar como padrão | Herança ORM tem custos de joins, UNION e evolução. Preferir composição/contexto explícito sem hierarquia artificial de mensagens ou chamadas. |
| Cap. 8, pp. 196–231 | Adaptar | Escolher direção, dono da FK e ciclo de vida. Histórico paginado em vez de coleção ilimitada; cascata não define retenção. |
| Cap. 9, pp. 232–265 | Adaptar | Vínculo com estado próprio merece modelagem explícita; evitar `ManyToMany` opaco e tabelas intermediárias automáticas. |
| Cap. 10, pp. 269–293 | Aplicar | Contexto curto, estados gerenciado/destacado, merge e flush; cache de primeiro nível não comprova autorização atual. |
| Cap. 11, pp. 294–330 | Adaptar | Versão, locks, isolamento e retry integral por invariante; corrigir generalizações usando PostgreSQL 18. |
| Cap. 12, pp. 331–357 | Adaptar | Fetch por caso de uso, projeções e medição; confirmar paginação e SQL no Hibernate 7.4.15. |
| Cap. 13, pp. 358–385 | Adaptar | Distinguir cascata, callback e efeito confirmado. Outbox explícita; filtros não são ACL; Envers não entra por padrão. |
| Cap. 14, pp. 389–413 | Adaptar | Spring coordena transação e adaptadores; rejeitar DAO genérico e contexto estendido nos serviços concorrentes. |
| Cap. 15, pp. 414–440 | Adaptar | Entender diferenças JDBC/JPA; preservar legado e testar integração transacional entre tabelas com donos distintos. |
| Cap. 16, pp. 441–462 | Não adotar exposição automática | Aprender representações e concorrência sem Spring Data REST; manter endpoints e DTOs autorizados explícitos. |
| Cap. 17, pp. 465–490 | Não adotar MongoDB | Aproveitar a ideia de operações atômicas condicionais no PostgreSQL; outro banco dividiria transações e retenção sem necessidade. |
| Cap. 18, pp. 491–503 | Não adotar OGM | Portabilidade de CRUD não prova equivalência de consistência. OGM 4.2.0.Final não é Boot 4.2.0. |
| Cap. 19, pp. 507–526 | Adaptar | Filtros, joins, projeções e bulk; Querydsl é opção futura justificada, sem copiar processadores/dependências antigos. |
| Cap. 20, pp. 527–552 | Adaptar | Testar persistência, commit e rollback reais; fixture PostgreSQL existente precede novos slices. |
| Apêndice A, pp. 553–559 | Aplicar princípios | Entender ciclo Maven e configuração efetiva, preservando BOM, plugins e gates atuais. |
| Apêndice B, faixa conjunta B–D pp. 560–566 | Adaptar | Palavras de consultas JPA são vocabulário, sujeito à API atual, nulos, limites e SQL observado. |
| Apêndice C, mesma faixa | Adaptar | Consultas JDBC têm semântica própria; sem inferir equivalência com JPA pelos nomes. |
| Apêndice D, mesma faixa | Não adotar MongoDB | Comparação didática; tabelas de palavras-chave não especificam índices ou consultas PostgreSQL. |
| Referências, índice e finais, PDF 595–618 | Aplicar como apoio | Localizadores e ilustração de lost update reforçam estudo e provas; sem novos requisitos ou benchmark do projeto. |

## Persistência estreita e APIs atuais

A aplicação deve modelar mensagens, leituras, preferências, convites e metadados de chamadas conforme seus ciclos, registrando **um dono de escrita por tabela**. Entidades, conversores e repositórios JPA ficam em `..infra..`; domínio puro e DTOs preservam a API do módulo. Referências por ID entre módulos evitam converter conta, perfil e encontro num grafo ORM único. Flyway cria schema, FKs, unicidade e índices; `ddl-auto=validate` e Bean Validation não comprovam todas as constraints. OSIV permanece falso (caps. 1–3 e 14–15).

Os exemplos de 2023 usam `javax.persistence`, Hibernate 5.6 e configuração anterior. Adaptar persistência para `jakarta.persistence`, sem substituir indiscriminadamente todo `javax` do Java. Uma `@Entity` continua classe não final com construtor público/protegido sem argumentos; **record não é entidade**. Persistence 3.2 permite records em embeddables e classes de chave composta, e Spring Data admite DTOs por construtor. Manter separados esses papéis. [Persistence 3.2, §§2.1, 2.4.1 e 2.7](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2); [projeções Spring Data](https://docs.spring.io/spring-data/jpa/reference/repositories/projections.html).

Preservar IDs atribuídos pelo projeto. `persist` torna a instância nova gerenciada. Quando o argumento de `merge` é novo ou destacado, seu estado é copiado para a instância gerenciada retornada, sem tornar o argumento gerenciado; se já é gerenciado, permanece gerenciado e o retorno é o próprio objeto (`X == X'`), preservadas as cascatas configuradas. Usar sempre a referência retornada por `merge`, sem presumir um upsert automático. [Persistence 3.2, §3.3.7.1](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2). `save` decide entre essas operações pela detecção de entidade nova: o padrão examina versão não primitiva antes do ID; `Persistable` delega a decisão a `isNew()`. Fechar a estratégia para UUID atribuído observando SQL e semântica; não impor gerador novo para esconder o problema. Comandos recebem IDs/valores, carregam estado autorizado e alteram campos permitidos, sem mesclar grafos HTTP antigos. [Spring Data, persistência de entidades](https://docs.spring.io/spring-data/jpa/reference/jpa/entity-persistence.html).

Igualdade deve preservar simetria com proxies e hash estável nas coleções usadas, distinguindo duas entidades novas. Associações lazy, texto e campos mutáveis ficam fora dessa identidade. Os testes necessários decorrem do uso real de conjuntos/mapas, sem acrescentar uma superclasse genérica preventiva (caps. 5 e 10).

Preferir tipos básicos, embeddables ou `AttributeConverter` determinístico antes de extensões. Conversores precisam de round-trip, NULL e evolução de dados; não executam autorização ou I/O. O `UserType` atual é genérico, com `getSqlType()`, `nullSafeGet(ResultSet, int, WrapperOptions)` e `nullSafeSet(PreparedStatement, J, int, WrapperOptions)`; `@Type` recebe uma classe, em lugar da antiga configuração por string. As assinaturas foram verificadas no source 7.4.15. APIs antigas como `saveOrUpdate` não devem ser transportadas. [UserType 7.4](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/usertype/UserType.html); [Session 7.4](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/Session.html).

Enums precisam representação estável e constraint; ordinal acompanha posição da constante e é inadequado à evolução silenciosa. Datas exigem instante/data civil/fuso, precisão e fonte do relógio explícitos; `java.time` cobre os novos tipos, incluindo `Instant` em Persistence 3.2. Silêncio mantém `America/Sao_Paulo`. Para texto, 1–1000 **code points** requer validação própria: `String.length()` e `@Size` isolado contam unidades UTF-16. Provar emoji suplementar, acentos combinantes e limites sem normalização silenciosa (cap. 6, pp. 128–169).

## Unidade transacional, concorrência e cópias

O caso de uso define a unidade curta: autorização vigente, alteração, sequência/idempotência e intenção durável confirmam ou revertem em conjunto. A injeção usual `@PersistenceContext` pode entregar a um bean singleton um proxy por transação; o `EntityManager` concreto, contexto e entidades gerenciadas não são compartilháveis entre threads, SSE ou jobs. Contexto `EXTENDED` não corrige fronteiras de serviço. Virtual threads preservam essa restrição. [Session](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/Session.html); [Spring, transações vinculadas à thread](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-decl-explained.html).

Quando o efeito passa por tabelas legadas e novas, comprovar o mesmo datasource e gerenciador transacional efetivo, preservando o escritor de cada tabela; não criar dual write JPA/JdbcClient sobre a mesma linha. `flush` emite SQL, pode antecipar constraints e continua sujeito a rollback; `saveAndFlush` não comprova commit. Autoinvocação não atravessa o proxy padrão Spring; checked exceptions exigem política de rollback explícita conforme o contrato. Evento/outbox de sucesso não deve confirmar em `REQUIRES_NEW` separado do efeito. [Spring `@Transactional`](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html); [Hibernate FlushMode](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/FlushMode.html).

`@Version` protege operações que realmente verificam a versão, não quotas entre linhas nem qualquer SQL nativo. A inspeção documental identificou `ConexaoEntity` versionada e os updates nativos de desfazer sem predicado/incremento de versão. **É risco de integração a auditar antes de novos escritores gerenciados, sem defeito reproduzido nesta pesquisa.** `flushAutomatically`/`clearAutomatically` não acrescentam esse predicado. Bulk JPQL/nativo precisa declarar condição concorrente, versão, número de linhas afetadas e tratamento de estado obsoleto: flush das pendências antes de clear/releitura. [Persistence 3.2, §4.11](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2); [consultas modificadoras](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html#jpa.modifying-queries).

Cache de primeiro nível pode conservar uma conexão ativa antiga; repetir `find` não reautoriza. Definir no banco o ponto de leitura/lock e a ordem dos recursos para envio, revogação e exclusão. A proposta continua serializar atribuição e confirmação de `seq` por conversa até commit/rollback, pois sequência SQL isolada permite confirmar 11 antes de 10. Versão não é sequência nem relógio. Retry de deadlock/serialização/conflito recomeça a unidade em novo contexto, relê ACL e conserva a chave idempotente da intenção, com tentativas limitadas (caps. 10–11).

Essa ordem local não comprova a ordem global. O [desenho multi-instância vigente](../superpowers/specs/2026-12-01-multi-instancia-design.md) estabelece privados: idempotência → contas ordenadas → registry → fila/salas → eventos; exclusão: fotos → sala, com barreira de conta e registry/fila → eventos/fencing → CAS final da conta. O encaixe dos ganchos de conexão deve preservar suspensão/banimento concorrente e a finalização por CAS, sem antecipar a inativação da conta nem adquirir tardiamente barreira da conta parceira depois do registry. Conciliar todos os caminhos, incluindo ciclo e exclusão, é **gate de desenho do plano operacional antes de implementar**, com prova de transação compartilhada, versões e hooks; uma cadeia parcial “contas → conexão” não satisfaz esse gate.

Corrigem-se três generalizações do livro: `orphanRemoval` também existe em `OneToOne`; PostgreSQL permite vários NULLs numa unicidade convencional, com opção `NULLS NOT DISTINCT`; locks de linha não impedem leitores comuns, phantoms ou inserções em ausências por si só. `READ COMMITTED` usa snapshot por comando; isolamento não elimina toda perda de atualização. `SERIALIZABLE` pode abortar e exige retry. [OneToOne](https://jakarta.ee/specifications/persistence/3.2/apidocs/jakarta.persistence/jakarta/persistence/OneToOne.html#orphanRemoval()); [unicidade PostgreSQL 18](https://www.postgresql.org/docs/18/ddl-constraints.html#DDL-CONSTRAINTS-UNIQUE-CONSTRAINTS); [isolamento](https://www.postgresql.org/docs/18/transaction-iso.html); [locks](https://www.postgresql.org/docs/18/explicit-locking.html#LOCKING-ROWS).

Desfazer revoga acesso e retém histórico conforme Q6; não é remoção automática de filhos. Exclusão de autor, expiração e preservação de denúncia são operações distintas. Escolher cascata ORM, cascata SQL ou bulk por política e volume, sem `CascadeType.ALL` generalizado. Callbacks `PostPersist`/`PostUpdate` não são pós-commit nem cobrem todos os escritores. Outbox explícita registra intenção na mesma transação; consumidores revalidam ACL e preferências no despacho. Inventariar texto em SSE, idempotência, outbox, storage, logs e caches. Envers criaria novas cópias e não será adicionado por padrão; filtros ORM não substituem autorização (caps. 8 e 13).

## Consultas e provas que passam a integrar o planejamento

Lista, histórico, não lidas, perfil e denúncia exigem projeções autorizadas próprias. Histórico usa conversa e `seq`, cursor crescente e páginas até esgotar o intervalo; lista exige desempate estável. Evitar contagem total quando só se precisa de continuação. Keyset requer ordenação determinística, propriedades disponíveis, chaves não nulas e índice coerente. Joins não podem multiplicar a contagem; conexão sem mensagem precisa permanecer na lista. [Spring Data, keyset](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html#scrolling.keyset).

`LAZY` não elimina N+1; `EAGER` não significa um JOIN. DTO, graph, fetch join e batch são ferramentas por consulta. Várias coleções podem multiplicar linhas, mesmo com `DISTINCT`. O Hibernate 7.4 mudou suporte a limites com fetch de coleções: não repetir a regra absoluta antiga de paginação sempre em memória. Confirmar SQL, limites e completude no patch do projeto, considerando duas consultas limitadas quando apropriado. Medir round trips, linhas, colunas e `EXPLAIN (ANALYZE, BUFFERS)` com contexto limpo e dados crescentes. [HQL 7.4, §§3.2.4 e 4.5.1, patch consultado 7.4.17](https://docs.hibernate.org/orm/7.4/querylanguage/html_single/).

O [complemento JPA da Etapa 6](../superpowers/plans/2026-12-04-etapa-6-adaptacao-jpa.md) deve transformar essas conclusões em contratos e provas, sem iniciar produto: donos e migrations; IDs/tipos; transação e protocolo de versão de todos os escritores; consultas e índices; depois integração de cada percurso. Querydsl, REST automático, novo cache, MongoDB, OGM, JTA e contexto estendido não são pré-requisitos.

Testes futuros usam PostgreSQL 18, migrations reais e `validate`, partindo de `BancoDeTeste`. Se um slice trouxer benefício, o import atual é `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest`; é necessário confirmar dependência 4.2.0, impedir substituição por banco embarcado e preservar Flyway. A API oficial foi verificada, mas o cache de módulos de slice só demonstrava 4.1.1. Não se adiciona dependência agora. [DataJpaTest Boot 4.2.0](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/data/jpa/test/autoconfigure/DataJpaTest.html).

Rollback automático do teste pode esconder commit, constraints e efeitos externos; `DirtiesContext` não limpa banco externo sob `validate`. As provas precisam reler após commit em contexto independente, forçar rollback após flush, disputar envio/revogação/exclusão, atravessar múltiplas páginas e simular timeout depois de confirmar. Duas JVMs, portas próprias e PostgreSQL compartilhado devem demonstrar reinício, claims/cotas, leitura monotônica, revogação e ausência de publicação de rollback. Suítes que reinicializam `public` não rodam juntas. Esses cenários complementam os gates existentes; são **propostas de verificação futura**, não resultados desta leitura.

## Estado verificável e limites

**Concluído:** leitura textual integral consolidada, confronto documental com fontes atuais, mapa de aplicabilidade e ajustes de desenho/planejamento. **Não executado:** código, Maven, bootstrap, instalação, testes, gates, commit, push, deploy ou consulta operacional. A base local observada foi `main`, `cbe96ed73e250bff0f86cd3e8e37ad1b1b6180f0`; nenhum commit é declarado testado por esta pesquisa.

Os documentos autorais e a cobertura são evidências a preservar. A extração integral do livro permanece privada e reconstruível a partir do PDF; sua liberação e limpeza cabem ao coordenador após o uso das frentes. Esta autoria documental não criou dependências, builds ou cópias de trabalho, e não removeu recursos preexistentes.
