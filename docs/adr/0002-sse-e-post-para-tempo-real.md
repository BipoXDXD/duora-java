# 0002 — SSE para eventos e POST por domínio

- **Estado:** aceita; complementada pelo [ADR 0010](0010-estado-compartilhado-de-salas-e-streams.md)
- **Data:** 2026-11-28; atualização: 2026-12-01
- **Etapa:** 4

## Contexto

A sala usa polling encadeado com `ETag`. Fila e pareamento precisam também receber eventos do
servidor. O protocolo compartilhado mantém SSE/REST e acrescenta coordenação PostgreSQL entre
JVMs; a prova integrada e os gates do candidato final continuam necessários.

## Decisão

- **Canal SSE para eventos, comandos por REST.** `GET /api/eventos` recebe os eventos dos domínios;
  comandos permanecem em suas rotas, com sessão, `X-Duora`, mesma origem e idempotência. A conexão
  é vinculada ao UUID interno da sessão validada, sem persistir o token. Há no máximo três leases
  válidos por conta globalmente; esse limite não impõe unicidade de stream por sessão.
- **Duráveis transacionais.** `CanalDeEventos.publicar` grava `evento_conta` na transação do domínio,
  sob advisory por conta, para ordenar `seq` pelo commit. Rollback não grava nem notifica. `seq`
  é o `id:` SSE. Eventos tornam-se elegíveis para limpeza após `P1D`, pela coleta diária às 03:30
  em `America/Sao_Paulo`; isso não garante remoção em exatamente 24h.
- **Retomada limitada.** `Last-Event-ID` prevalece sobre `?ultimoId=`. Quando o cursor ainda está no
  intervalo armazenado, reenviam-se até 500 eventos. Cursor fora desse intervalo ou excesso leva
  ao estado inicial dos módulos e ao cursor mais recente. Não é histórico infinito nem garantia
  de reprodução de todos os estados intermediários.
- **Efêmeros sem replay, com persistência temporária.** `publicarEfemero` grava nome/payload JSON em
  `stream_efemero` para as conexões válidas existentes na publicação. A mailbox tem prazo de 10s;
  a retirada atômica por instância remove o lote e devolve somente entradas ainda vigentes naquele
  instante. Falha após retirada pode perder o efêmero; conexão nova não recebe a mailbox antiga.
  A fila local de transporte é separada desse prazo SQL. O estado inicial é calculado diretamente
  pelos módulos e enviado sem `id`; não é uma publicação nessa mailbox.
- **Polling e presença compartilhados.** `stream_conta` guarda geração de revogação; `stream_sse`
  guarda conta/sessão/instância/conexão, ordem, geração, datas e substituição. Emissores continuam
  locais, mas presença e autorização consultam sessão vigente, conta ATIVA, geração e lease no
  banco. A integração do ciclo exige consulta de presença em lote, sem SELECT por candidato.
  Aviso local acelera; polling remoto em lote reconcilia duráveis e retira a mailbox sem depender
  desse aviso.
- **Validação independente do transporte.** Tick de validação a cada 1s renova leases de 5s em
  lote, sem ressuscitar vencidos. Transporte e limpeza usam outro executor; limpeza é tentada a
  cada 5s, em lotes de até 1000. Retry inicial, estado inicial, replay, efêmeros e batimentos passam
  por autorização antes de cada envelope. Falha observada de pool/SQL ou autorização negada aciona
  fencing e encerramento na primeira verificação, sem fallback positivo de memória.
- **Revogação transacional.** Logout/revogação removem sessão e atualizam geração no commit.
  Exclusão remove explicitamente leases/mailbox/geração e eventos da conta; a conta permanece
  como lápide, então não se depende só do cascade de sua FK. `afterCommit` acelera fechamento
  local; rollback preserva os registros. Shutdown remove apenas leases da própria instância.
- **Transporte.** Batimento `stream.batimento` a cada 25s sem outro evento, duração máxima de 30min,
  retry entre 2000 e 5000ms, fila local de 100 itens e escritor virtual permanecem. Substituir a
  quarta conexão marca a mais antiga; o terminal `stream.substituido` sem dados de domínio só é
  enviado após confirmação. Overflow fecha o stream e o cliente usa o mecanismo limitado de retomada.
- **Cabeçalhos e métricas.** `Cache-Control: no-store`, `X-Accel-Buffering: no`, gauge local
  `duora.eventos.streams` e contadores `duora.eventos.aberturas`/`duora.eventos.estouros`.

## Prazo e custo

Até 3s é o contrato saudável de fencing lógico e acionamento independente do encerramento,
inclusive com writer bloqueado; a integração deve comprová-lo com banco, pool e agendador
saudáveis. Não é prazo de término físico do socket/proxy nem recolhimento de bytes já autorizados,
bufferizados ou em voo. Pausas arbitrárias de JVM/host e indisponibilidade não recebem esse SLA.
Nenhuma conexão ou lock SQL atravessa `send`.

O pool produtivo permanece com máximo 10 e aquisição de até 500ms. Coordenação própria configura
`statement_timeout`/`lock_timeout` de 400ms em transação curta; ao participar de transação de negócio,
reutiliza-a sem segunda conexão e sem alterar seus limites. A cadência e a cadeia inteira precisam
ser medidas: somar timeouts não prova o prazo de 3s.

No caminho periódico atual com streams ativos, sem fechamentos pendentes, são sete comandos SQL
por ciclo: três da renovação/validação e dois de cada auxiliar (maior `seq` e retirada de mailbox),
incluindo seus comandos de configuração. Cleanup acrescenta até sete comandos a cada 5s. Abertura,
fechamentos, publicação, presença e autorização/leitura por envelope acrescentam trabalho. Essa
contagem não inclui todos os custos de conexão/commit/rede e não é benchmark de capacidade.

## Alternativas e consequências

WebSocket acrescentaria comandos bidirecionais e outra política de retomada; polling por domínio
multiplicaria requisições; uma outbox genérica acrescentaria um segundo estágio de entrega. Mantemos
SSE e tabelas existentes/específicas no mesmo PostgreSQL, sem serviço ou biblioteca novos.
`LISTEN/NOTIFY` não é necessário para a correção atual e não substitui leases, geração ou histórico.

A autoridade compartilhada permite atendimento entre nós do protocolo novo; não importa a memória
da versão antiga nem comprova seu rollout. Perda de acesso ao banco impede novas autorizações.
Configuração efetiva do proxy e SHA servido em produção não foram verificados. Um proxy pode cortar
SSE por timeout; a retomada continua limitada ao histórico disponível. Nenhuma configuração Coolify
ou ativação de push é feita por esta decisão. Retenção detalhada e primeira transição: ADR 0010.
