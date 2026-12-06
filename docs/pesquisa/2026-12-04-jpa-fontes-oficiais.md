# JPA no Duora: versões verificadas e adaptação de material de 2023

Pesquisa em **2026-12-04**, limitada a leitura do projeto, documentação oficial e artefatos públicos já existentes no cache Maven. Base local observada: `main`, `cbe96ed73e250bff0f86cd3e8e37ad1b1b6180f0`. Esta nota não altera a arquitetura nem propõe atualizar ou rebaixar dependências.

## Matriz efetiva declarada

| Componente | Versão verificada | Evidência |
| --- | --- | --- |
| Java do projeto | 25 | [`pom.xml`](../../pom.xml), propriedade `java.version` |
| Spring Boot | 4.2.0 | Pai `spring-boot-starter-parent` no [`pom.xml`](../../pom.xml) |
| Spring Framework | 7.1.0 | Propriedade `spring-framework.version` do BOM Boot 4.2.0 |
| Spring Data JPA | 4.2.0 | Dependência explícita no POM publicado de `spring-boot-data-jpa:4.2.0` |
| Release train Spring Data | 2026.1.0 | Propriedade `spring-data-bom.version` do BOM Boot 4.2.0 |
| Hibernate ORM | 7.4.15.Final | `hibernate.version` do BOM e dependência de `spring-boot-hibernate:4.2.0` |
| Jakarta Persistence API | 3.2.0 | `jakarta-persistence.version` do BOM e dependência de `spring-boot-jpa:4.2.0` |

A [tabela oficial de dependências do Boot](https://docs.spring.io/spring-boot/appendix/dependency-versions/coordinates.html), identificada como 4.2.0 na consulta, confirma Hibernate 7.4.15.Final e Spring Data JPA 4.2.0. Os [requisitos oficiais do Boot](https://docs.spring.io/spring-boot/system-requirements.html) identificavam **4.2.0**, Java mínimo 17, compatibilidade até Java 27 e Spring Framework mínimo 7.1.0: **Java 25 está dentro da faixa suportada**. A URL solicitada com `/4.2/` redirecionou para essa página atual identificada. Isso verifica compatibilidade documentada, sem afirmar execução atual da aplicação.

### Comprovação local reproduzível, sem Maven

Foram lidos somente POMs/JARs públicos já presentes; não foi lido `settings.xml`, arquivo de credenciais ou `.env`. Identificadores e SHA-256, sem caminhos absolutos de cache:

| Artefato | SHA-256 |
| --- | --- |
| `org.springframework.boot:spring-boot-dependencies:4.2.0:pom` | `804e5814943891a723f74537ac9b5d5ce710ccce7a76dc643b231a1e4c62fd91` |
| `org.springframework.boot:spring-boot-starter-parent:4.2.0:pom` | `91049b50425c15577a8dd240fbc83f268b0f4156386c3d79ef99c672b298234b` |
| `org.springframework.boot:spring-boot-data-jpa:4.2.0:pom` | `20f0170d072de17964bfa03453511578ab29ad0d8ab78d2134bb78f97e56dc07` |
| `org.springframework.boot:spring-boot-hibernate:4.2.0:pom` | `a3bcfb7d138c2e34599eaafc6c05fa4a5efa78247f9519f231faa915e80cb44c` |
| `org.hibernate.orm:hibernate-core:7.4.15.Final:pom` | `79cc55ad64025c98b58cc415ad2cbc4326bdcab30c45ce114bc6c43a8dbc509d` |
| `org.hibernate.orm:hibernate-core:7.4.15.Final:jar:sources` | `9de085ff5c1d273b8a37be71be09f66edc847fc2425b8d4549a5a8ce370e97f2` |

Propriedades extraídas do primeiro artefato:

```xml
<hibernate.version>7.4.15.Final</hibernate.version>
<jakarta-persistence.version>3.2.0</jakarta-persistence.version>
<spring-data-bom.version>2026.1.0</spring-data-bom.version>
<spring-framework.version>7.1.0</spring-framework.version>
```

O POM `spring-boot-data-jpa:4.2.0` declara `org.springframework.data:spring-data-jpa:4.2.0`; o de `spring-boot-hibernate:4.2.0` declara `org.hibernate.orm:hibernate-core:7.4.15.Final`. O pai fornece `maven.compiler.release=${java.version}`, sobrescrito pelo `25` do projeto. A presença de JARs Boot 4.2.0 e Hibernate 7.4.15.Final foi observada no cache. **BOM, POM e JAR disponível não comprovam árvore resolvida desta execução nem versão carregada em produção.** Não foram executados Maven, bootstrap, build ou testes. As verificações anteriores descritas no [handoff](../HANDOFF/retomada-duora.md) são evidência histórica dos SHAs ali citados, não uma nova validação desta nota.

## Contrato do Duora a preservar

A [ADR 0012](../adr/0012-jpa-e-hibernate-em-modulos-novos.md) determina JPA/Hibernate somente nos módulos novos, entidades e repositórios confinados a `..infra..`, DTOs na fronteira, `@Version` onde houver corrida, constraints no PostgreSQL e um único dono de escrita por tabela. Mantém os módulos consolidados em `JdbcClient`; não autoriza reescrevê-los por causa do livro. OSIV desabilitado e `ddl-auto=validate` estão nos arquivos de [aplicação](../../src/main/resources/application.properties) e [teste](../../src/test/resources/config/application.properties); Flyway continua autoridade única de schema.

O [`DuoraApplication`](../../src/main/java/bipotheking/net/duora/DuoraApplication.java) limita `@EntityScan` a `chat.infra`, `moderacao.infra` e `conexao.infra`. No Boot 4 o import observado é `org.springframework.boot.persistence.autoconfigure.EntityScan`, também confirmado pela [API oficial 4.2.0](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/persistence/autoconfigure/EntityScan.html). Nos JARs públicos 4.2.0 foram encontrados `org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration` e `org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration`: não copiar imports antigos de autoconfiguração sem verificar os módulos atuais.

## Regras para adaptar os exemplos

1. **Namespace e tipos de objeto.** Usar `jakarta.persistence`, conforme os imports das [entidades atuais](../../src/main/java/bipotheking/net/duora/conexao/infra/ConexaoEntity.java). A regra não é substituir indiscriminadamente todo pacote `javax`. Jakarta Persistence 3.2 proíbe `record` como entidade e exige classe não final com construtor público/protegido sem argumentos; permite records como embeddables e classes de chave composta. Não confundir essas permissões. [Especificação, §§2.1, 2.4.1 e 2.7](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2).

2. **DTOs e datas.** Records são adequados a DTOs/projeções, inclusive por construtor; seguem separados das entidades gerenciadas. [Spring Data JPA, projeções](https://docs.spring.io/spring-data/jpa/reference/repositories/projections.html). Usar os tipos `java.time` básicos suportados; Persistence 3.2 inclui `Instant` e `Year`. Decidir semântica de instante/data/fuso e representação SQL antes de converter; não criar `UserType` apenas porque o exemplo antigo faz isso. [Especificação, §2.6 e mudanças 3.2](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2).

3. **API Hibernate.** O código-fonte público local **7.4.15.Final**, identificado pelo hash acima, confirma `UserType<J>`, `getSqlType()`, `nullSafeGet(ResultSet, int, WrapperOptions)` e `nullSafeSet(PreparedStatement, J, int, WrapperOptions)`; `@Type` recebe `Class<? extends UserType<?>>`. Adaptar assinaturas antigas e configuração por nome/string: não colar uma implementação 5.6. Preferir mapeamentos nativos ou `AttributeConverter` quando suficientes; tipos específicos de Hibernate ficam em infraestrutura. A [API oficial `UserType`](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/usertype/UserType.html) exemplifica `@Type(PeriodType.class)` e a alternativa com conversor. `Session.persist` e `merge` existem no fonte local; a [API `Session`](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/Session.html) registra a remoção, desde 7, das operações antigas de reanexação substituídas por `merge`. O retorno de `merge` é a instância gerenciada: não assumir que o argumento passou a sê-lo.

4. **Contexto e concorrência.** Para a unidade de trabalho do Duora, manter contexto de persistência vinculado à transação; não armazenar entidade gerenciada/`Session` para conversas longas nem compartilhar o contexto entre threads. `Session` não é thread-safe. [API `Session`](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/Session.html). Uma virtual thread não elimina essa restrição; é uma aplicação da mesma regra de não compartilhar contexto. Transações imperativas Spring vinculadas à thread não se propagam automaticamente para threads iniciadas dentro do método. [Spring Framework 7.1, implementação transacional](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/tx-decl-explained.html).

5. **Transações e flush.** Usar a fronteira de aplicação e `org.springframework.transaction.annotation.Transactional`; em modo proxy, chamada interna ao próprio objeto não ativa a anotação do método chamado. O padrão Spring reverte `RuntimeException`/`Error`, não toda checked exception; explicitar `rollbackFor` quando o contrato exigir e verificar eventual configuração global de rollback. [Spring Framework 7.1, `@Transactional`](https://docs.spring.io/spring-framework/reference/data-access/transaction/declarative/annotations.html). Flush sincroniza alterações com SQL e pode ocorrer antes do commit, inclusive antes de consultas no modo `AUTO`; não equivale a commit. [Hibernate `FlushMode`](https://docs.hibernate.org/orm/7.4/javadocs/org/hibernate/FlushMode.html).

6. **Bulk DML e SQL nativo.** Atualizações/remoções em massa não sincronizam o contexto e bypassam a checagem otimista; versão/condição concorrente exigem tratamento explícito. [Persistence 3.2, §4.11](https://jakarta.ee/specifications/persistence/3.2/jakarta-persistence-spec-3.2). Fazer flush das pendências antes de limpar o contexto, pois `clear` descarta alterações ainda não enviadas; invalidar/recarregar objetos afetados. [Spring Data, consultas modificadoras](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html#jpa.modifying-queries). O [`ConexaoJpaRepository`](../../src/main/java/bipotheking/net/duora/conexao/infra/ConexaoJpaRepository.java) já contém SQL nativo e `@Modifying(flushAutomatically=true, clearAutomatically=true)`: isso não acrescenta automaticamente um predicado de versão. Preservar o dono da tabela e revisar atomicidade, linhas afetadas, constraints e locks por operação, conforme a [ADR 0012](../adr/0012-jpa-e-hibernate-em-modulos-novos.md).

7. **Fetch, paginação e plano.** Planejar projeções, joins e carregamento dentro da transação; medir quantidade de consultas para detectar N+1. O guia HQL da linha 7.4 alerta para produto cartesiano com várias coleções e informa mudança do suporte a limites com fetch de coleções a partir de 7.4. Portanto, não repetir automaticamente a regra antiga de que toda paginação com coleção necessariamente ocorre em memória. Verificar SQL real; considerar DTOs ou duas etapas quando adequados. [Guia HQL, §§3.2.4 e 4.5.1](https://docs.hibernate.org/orm/7.4/querylanguage/html_single/). Para keyset, ordenar de modo estável, devolver as propriedades da ordenação, usar chaves não nulas e índice adequado; avaliar contrato de cursor e desempate. [Spring Data JPA, keyset](https://docs.spring.io/spring-data/jpa/reference/jpa/query-methods.html#scrolling.keyset). ORM não elimina SQL nativo, locks nem `EXPLAIN (ANALYZE, BUFFERS)` exigido pela [ADR 0012](../adr/0012-jpa-e-hibernate-em-modulos-novos.md).

8. **Testes com PostgreSQL real.** Verificar migrations, constraints, concorrência, rollback, SQL nativo e planos no PostgreSQL 18 exigido pelos [gates](../gates-de-merge.md). A configuração de [teste](../../src/test/resources/config/application.properties) e a fixture [`BancoDeTeste`](../../src/test/java/bipotheking/net/duora/web/BancoDeTeste.java) usam PostgreSQL/Testcontainers; não substituir essa evidência por H2. A fixture limpa tabelas de `public`: coordenar a execução e não iniciar suítes concorrentes sobre o mesmo banco. Esta pesquisa não executou a fixture ou qualquer gate.

## Cobertura das fontes e limites

| Consulta | O que foi realmente servido |
| --- | --- |
| Context7 `/spring-projects/spring-boot`, `version=4.2.0`, Java | Avisou ausência do índice exato e serviu documentação atual de `main`; não usada para atribuir versões exatas |
| Context7 `/hibernate/hibernate-orm`, `version=7.4.15.Final`, Java | Avisou ausência da versão e serviu **7.4.13**; não tratada como 7.4.15.Final |
| Context7 `/spring-projects/spring-framework`, `version=7.1.0`, Java | Avisou ausência do índice exato e serviu `main`; contratos foram confrontados com páginas oficiais identificadas como 7.1.0 |
| Web oficial Spring | Páginas identificadas como Boot **4.2.0**, Spring Data JPA **4.2.0**, Spring Framework **7.1.0** |
| Web oficial Hibernate | Javadocs da linha **7.4**; guia HQL identificava **7.4.17.Final**, não 7.4.15.Final |
| Cache público local | POMs e fontes exatos **Boot 4.2.0 / Hibernate 7.4.15.Final**, com hashes acima |

A URL tentada para guia HQL em `/orm/7.4.15.Final/` não foi acessível pela ferramenta. O guia da linha 7.4 é referência atual de comportamento, com a diferença de patch declarada; a assinatura dos tipos foi adicionalmente confirmada no source JAR exato. Nenhum resultado de versão próxima autoriza mudar o POM do usuário. Esta nota ainda deve ser cruzada com os trechos concretos do livro; não atribui ao livro afirmações que não foram lidas nesta frente.

## Verificação e encerramento desta frente

- **Aprovado:** inspeção de POMs/propriedades, SHA-256, entradas de JAR, assinaturas nos fontes públicos e correspondência com arquivos atuais do projeto. Git observado por leitura; nenhuma branch, ref ou configuração alterada.
- **Não executado:** Maven, instalação, bootstrap, testes, gates, PR, commit, push e deploy. A pesquisa não comprova runtime ou produção.
- **Limpeza:** nenhum worktree, dependência, build, download ou temporário criado; único artefato desta frente é esta nota. Caches preexistentes e arquivos locais foram preservados. Leitura `df -k .` observou `177572280` KiB disponíveis; `sysctl vm.swapusage` observou swap usado de `2612.19M`. Não houve bootstrap/gate nem alvo gerado exclusivo a remover. O coordenador retém a nota como evidência e conclui o encerramento da tarefa principal.
