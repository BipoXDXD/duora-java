# ADR 0011 — Persistência do encontro em JSONB com write-through e presença desacoplada

- **Estado:** Aceita
- **Data:** 2026-12-02
- **Etapa:** 5 (PR #5A — núcleo do encontro)

## Contexto

A Etapa 5 liga o encontro do terraço a contas reais, exige limite máximo de uma vaga ativa por conta, prazo inicial de presença de 60 s, cronômetro total de 30 min com aviso final em 25 min, pedido de encerramento por acordo válido por 60 s, idempotência nas ações autenticadas e privacidade de foto por relação de encontro dentro de 24 h (regra P3).

O motor de regras do jogo e do encontro (`Regras`, `RegrasDoEncontro`) opera de forma pura sobre retratos completos em memória, enquanto várias instâncias da aplicação compartilham o PostgreSQL 18 sem sessão fixa em RAM. Na Etapa 4, as salas anônimas já coexistiam em `sala_compartilhada` (`V56`). Para encontros com contas no PR #5A, a camada relacional precisa garantir unicidade concorrente por conta, leitura rápida de presença/P3 e durabilidade sem refatorar todas as telas anônimas ao mesmo tempo.

## Decisão

Adotar persistência **write-through** no PostgreSQL 18 (`V80__encontro.sql`) usando **`JdbcClient`** conforme a [ADR 0001](0001-monolito-modular-e-postgres.md):

1. **Tabelas `encontro` e `participante_encontro` (`V80`):**
   - `encontro` guarda metadados relacionais indexáveis (`id`, `origem`, `cenario_id`, `convite_resumo`, `convite_valor`, `aberto_em`, `termina_em`, `encerrado_em`, `motivo`, `versao`) e o retrato estruturado em `estado jsonb` (`RetratoJson`), preservando as 6 chaves legadas na raiz e acrescentando apenas os campos opcionais `faseNativa` e `avisoFinalEnviado`.
   - `participante_encontro` guarda `(encontro_id, conta_id, assento, chegou_em, ultimo_contato, ativo)` com índice parcial único `um_encontro_ativo_por_conta (conta_id) where ativo` e índice `participante_encontro_conta (conta_id)`.
2. **Controle de concorrência otimista sem inflar `versao` por heartbeat:**
   - Mutações do encontro atualizam `encontro` com `where id = :id and versao = :versao and encerrado_em is null`, incrementando `versao`.
   - Heartbeats e registro de chegada atualizam apenas `participante_encontro` (`registrarPresenca`), evitando conflito espúrio de versão a cada poll.
3. **Expiração isolada e regra P3 sem ciclo entre módulos:**
   - Vencimentos detectados em consultas autenticadas persistem o encerramento via `TransactionTemplate` em `PROPAGATION_REQUIRES_NEW` antes do lançamento de `FORA_DE_ENCONTRO`, garantindo commit e disparo de eventos `AFTER_COMMIT` mesmo quando a transação chamadora falha com erro de negócio.
   - `perfil` define a SPI `RelacaoParaFoto` e `encontro` a implementa consultando `participante_encontro` + `encontro` com índices de conta e PK, liberando `BORRADA` ao par com encontro ativo ou encerrado há no máximo 24 h.
4. **Coexistência temporária com `sala_compartilhada` (`V56`):** encontros ligados a contas usam `V80`; salas anônimas do terraço público continuam em `sala_compartilhada` até migração futura.

## Consequências

- **Positivas:** garantia relacional de no máximo um encontro ativo por conta; preservação de presença histórica e janela P3 de 24 h via SQL indexado; zero retrabalho nas regras puras nem quebra de contrato da API anônima.
- **Custos aceitos:** coexistência temporária de dois caminhos em `Encontros`/`Encontro` (anônimo em `sala` e autenticado em `V80`), que será simplificada quando o modelo anônimo for unificado ou aposentado.

## Alternativas consideradas

- **Normalizar todo o tabuleiro e jogadas em tabelas relacionais no PR #5A:** rejeitada porque `Retrato` e `Composicao` já têm serialização versionada estável e evoluem rápido por cenário.
- **Manter apenas memória + tabela `sala` sem índice parcial único por conta:** rejeitada por não garantir unicidade transacional entre instâncias nem suportar consultas relacionais P3 de 24 h.
