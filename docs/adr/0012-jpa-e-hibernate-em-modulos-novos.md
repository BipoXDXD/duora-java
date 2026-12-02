# ADR 0012 — Adoção de Spring Data JPA e Hibernate em módulos novos (PR #5B+)

- **Estado:** Aceita
- **Data:** 2026-12-02
- **Etapa:** 5 (transição do PR #5A para o PR #5B)
- **Relação:** Revisa parcialmente a [ADR 0001](0001-monolito-modular-e-postgres.md) e complementa a [ADR 0011](0011-encontro-em-jsonb-com-write-through.md).

## Contexto

Até o PR #5A da Etapa 5, todo o backend utilizou Spring Data JDBC / `JdbcClient` com SQL explícito conforme a [ADR 0001](0001-monolito-modular-e-postgres.md). As Tasks 1 a 4 (fundação V80, ciclo de vida de 30 min, encerramento por acordo e regra P3) já foram consolidadas e verificadas sobre `JdbcClient` no PR #5A.

A partir do **PR #5B** (`chat`, `moderacao` / denúncia e bloqueio, `conexao` / decisão mútua privada e liberação P4 da foto nítida), os novos domínios passam a modelar agregados e relacionamentos mais densos (mensagens, moderação, vetos, decisões simétricas por encontro e conexões mútuas) e o projeto passa a exigir proficiência explícita em **Spring Data JPA + Hibernate** com PostgreSQL 18 sem comprometer a estabilidade do núcleo já entregue no PR #5A.

## Decisão

Adotar **Spring Data JPA + Hibernate** **apenas para os módulos novos isolados a partir do PR #5B** (`chat`, `moderacao`, `conexao` e módulos subsequentes de domínio novo), mantendo **PR #5A** e os módulos já consolidados (`conta`, `perfil`, `pareamento`, `sala`, `encontro`) em **`JdbcClient` / Spring Data JDBC**.

Todo módulo que usar JPA/Hibernate deve cumprir obrigatoriamente os guardrails abaixo:

1. **Sem Open Session in View:** `spring.jpa.open-in-view=false` é obrigatório em todos os perfis; nenhum carregamento preguiçoso fora de transação de aplicação.
2. **Flyway como autoridade única do schema:** `spring.jpa.hibernate.ddl-auto=validate` em app e testes; todas as tabelas, FKs, constraints e índices continuam nascendo exclusivamente em migrations Flyway para PostgreSQL 18.
3. **Fronteira hexagonal estrita:** entidades `@Entity`, anotações `jakarta.persistence` / Hibernate e repositórios Spring Data JPA ficam **confinados a `..infra..`** (nunca em `..dominio..`, API pública do módulo ou controllers web). A validação será reforçada por regra ArchUnit em `RegrasDeArquitetura`.
4. **Concorrência explícita:** entidades sujeitas a corrida usam `@Version` para lock otimista, além de constraints únicas e índices parciais no Postgres para invariantes críticas.
5. **Proibido misturar escritas JPA e `JdbcClient` na mesma tabela na mesma transação:** cada tabela tem um único dono de escrita (ou Hibernate no módulo dono, ou `JdbcClient`), evitando dessincronização com o cache de primeiro nível do Hibernate.
6. **Projeções e planos de consulta:** controllers recebem apenas DTOs explícitos e nunca entidades gerenciadas; queries novas relevantes continuam validadas via `EXPLAIN (ANALYZE, BUFFERS)`.

## Consequências

- **Positivas:** zero retrabalho na fundação validada do PR #5A (`JdbcClient` e V80 intactos); domínio dos novos módulos livre de acoplamento com ORM; adoção prática e segura de JPA/Hibernate em produção com Flyway e ArchUnit protegendo contra N+1, OSIV e vazamento de entidades.
- **Negativas / custos:** presença controlada de duas abordagens de persistência no monólito modular (separadas estritamente por módulo e tabela) e necessidade de configurar os testes `BancoDeTeste` / contextos reduzidos compatíveis com `EntityManagerFactory` a partir do PR #5B.

## Alternativas consideradas

- **Refatorar imediatamente o PR #5A inteiro para JPA/Hibernate:** descartada porque reescreveria persistência JSONB (`V80`), `Idempotencia` e concorrentes de presença já estabilizados antes de entregar os módulos novos.
- **Permanecer integralmente sem JPA em todo o projeto:** descartada por decisão explícita de arquitetura e evolução técnica do projeto nos novos módulos a partir do PR #5B.
