# 0010 — Estado compartilhado de salas e streams

- **Estado:** decisão aceita para o candidato; integração e gates finais pendentes
- **Data:** 2026-12-01
- **Etapa:** 4, suporte a múltiplas instâncias
- **Complementa:** [ADR 0002](0002-sse-e-post-para-tempo-real.md)

## Contexto e decisão

Instâncias novas precisam validar a mesma sala, convite, assento, presença e revogação, inclusive
após reinício de uma delas. Usamos o PostgreSQL 18 existente como autoridade, com JDBC, Jackson 3,
transações e polling SQL. Não há serviço, biblioteca, chave ou custo externo novo; push permanece
desligado. Redis/afinidade de nó e `LISTEN/NOTIFY` não são requisitos desta implementação.

O contrato foi confrontado com o código das frentes de salas e eventos. A integração precisa
revalidá-lo contra as fontes finais e provas reais; este documento não declara teste ou deploy
aprovado. Compilação e testes de um subconjunto não provam atendimento por duas portas HTTP.

## Estado de sala e segredos

V56 cria `sala_compartilhada`, `sala_assento`, `sala_convite` e `sala_conta_ativa`. `Sala` é
reconstituída e descartada por operação; controller não recebe um aggregate mutável para usar
fora da unidade de trabalho. Snapshot e projeções são gravados na mesma transação. Não existe
cache local que substitua o banco para autorizar convite, assento, conta ou capacidade.

O formato fechado `SnapshotSalaV1` guarda participantes A/B e reserva B (assento, apelido, resumo
do token e UUID de conta autenticada), reivindicações e últimos contatos. O estado contém fase,
versão pública, composição por IDs de peça/lugar, prontos, sinal (peça, assento, destino e prazo),
abertura (início, toques, conclusão e luz) e pedido de ajuste. Não copia e-mail, foto, localização,
bio ou filtros. O codec resolve IDs pelo catálogo, confere invariantes e rejeita versão/estado
inconsistente sem expor o payload; não serializa classes arbitrárias ou locks.

Credenciais de assento/sessão não são persistidas em claro. O convite é outro segredo de posse:
`convite_valor` guarda seu valor em claro enquanto reapresentável; `resumo_convite` e o índice
servem à localização/validação. Consumo ou encerramento remove o valor da sala e seu índice de
convite na gravação. A criação privada também guarda o convite em claro na resposta idempotente;
consumir ou encerrar a sala não apaga essa cópia.

## Consistência, prazos e capacidade

Mutações tomam uma advisory transaction lock global de registry, leem o instante PostgreSQL
após a guarda e validam/aplicam/gravam na mesma unidade de trabalho. Não se mantém lock SQL durante
rede. O guard de registry serializa até 80 registros (40 anônimos e 40 encontros, incluindo lápides),
um aumento real frente ao teto de 40 da base principal da Etapa 3. A separação de cotas já existia
na base em memória da Etapa 4, antes desta persistência; não é ganho de capacidade medido por trocar
o armazenamento. Não há promessa de throughput linear com mais nós. O máximo de anônimas ativas é 20. O veto de 10 encontros ocupados é suave, sem teto duro de 11.

Privados tomam barreiras de contas ordenadas antes de registry/fila; ciclo toma sua advisory e
registry antes do lote da fila; exclusão ordena sala antes de eventos. Rollback desfaz sala,
projeções e efeitos participantes de fila/histórico/eventos/idempotência. Recusa de regra no HTTP
isolado pode gravar contato/expiração e então responder erro; isso não autoriza commit parcial de
uma transação de negócio externa. Falha de infraestrutura causa rollback.

| Prazo | Efeito lógico e manutenção |
| --- | --- |
| Inatividade 30min | Desde a última ação válida; GET não renova. Expiração usa o horário limite, não o atraso da varredura. |
| Presença do jogo 15s | Baseada no último contato; distinta de reivindicação de assento e de lease SSE. |
| Reserva privada B 60s | Cancela somente quando o instante ultrapassa reserva + 60s; igualdade ainda é válida. |
| Lápide 5min | Responde encerramento ao hash emitido até vencer; depois não autoriza consulta de sala. Cota pode descartar lápide antes. |
| Varredura de salas 60s | Também ocorre em criação/entrada; indisponibilidade pode atrasar gravação/remoção, sem renovar validade lógica. |

## Encerramento, exclusão e retenção efetiva

A gravação do encerramento remove `snapshot` e `convite_valor`, elimina `sala_convite` e os vínculos
em `sala_conta_ativa`. Isso também ocorre ao excluir uma conta ligada à sala, incluindo reservas,
na transação da exclusão. Não apaga todos os metadados nem todas as cópias correlacionáveis.

| Estrutura | O que pode permanecer e como sai |
| --- | --- |
| Lápide `sala_compartilhada` | `id`, `tipo`, `cenario_id`, `aberta_em`, `ultima_acao`, `ocupa_vaga_desde`, `resumo_convite`, `encerrada_em`, `motivo`, `versao_snapshot`; `sala_assento` mantém assento e hash emitido. A remoção da linha da sala apaga projeções por cascade. |
| `chave_de_idempotencia` | Escopo/chave/impressão, UUID dono da reserva, resposta JSON e datas de criação/reserva. Escopo de convite contém UUID da conta; criação guarda `encontroId`, convite em claro e `cenarioId`; entrada guarda resposta de encontro e impressão do convite. Sem FK/gancho de encerramento ou exclusão que apague essa cópia. |
| `evento_conta` | `seq`, conta destinatária, nome/payload e criação. Fila/encontro podem incluir estado, instantes, posição, `encontroId` e cenário. Encerrar sala não apaga eventos. Exclusão apaga os da conta excluída, não os da outra conta. |
| `stream_conta` | Conta e geração de revogação persistem mesmo sem stream; exclusão remove explicitamente. |
| `stream_sse` | UUIDs de stream/instância/conta/sessão, ordem, geração, abertura, lease, fim máximo e substituição. Fechamentos entram na coleta por instância; exclusão remove explicitamente; queda de nó deixa registros para expiração/coleta. Nunca contém token de sessão. |
| `stream_efemero` | Nome/payload JSON e prazo por conexão destinatária. TTL 10s na mailbox; retirada remove lote e devolve só vigentes. Limpeza tentada a cada 5s; cascade com remoção do stream. Fila/bytes de transporte são separados dessa retenção SQL. |

Idempotência e eventos tornam-se elegíveis para limpeza após `P1D` desde a criação; a rotina diária
roda às 03:30 em `America/Sao_Paulo`, com atrasos possíveis. `Idempotencia.buscar/decidir` não verifica
idade antes de devolver uma resposta gravada: replay pode funcionar depois de um dia enquanto a
coleta não apagar a linha. Isso não restaura a validade de ingresso de um convite consumido ou de
uma sala encerrada. O encerramento/exclusão não elimina imediatamente a cópia idempotente ou seu
vínculo por UUID. A lápide e esses registros não representam anonimização irreversível.

Os prazos são regras de validade, elegibilidade e coleta de dados operacionais. Não comprovam
eliminação física naquele instante nem remoção de backups/WAL. A configuração e a política dessas
cópias não foram verificadas; tabelas comuns continuam sujeitas aos mecanismos de recuperação do
banco. `UNLOGGED` não foi adotado e não eliminaria automaticamente conteúdo de dumps. Este ADR não
introduz criptografia, chave ou serviço para modificar esse limite.

## Streams, revogação e custo

V57 coordena limite global de três streams por conta, geração de revogação e leases de 5s. Tick
nominal de validação de 1s é independente do transporte/limpeza; antes de cada envelope verifica
instância, lease, geração, substituição, sessão vigente e conta ATIVA. Falha observada fecha na
primeira verificação. Logout/revogação são transacionais; hooks de exclusão removem registros
explicitamente, pois conta é uma lápide. Shutdown remove só leases da própria JVM.

O contrato saudável é fencing lógico e acionamento independente de encerramento em até 3s,
inclusive se o writer estiver bloqueado; não é prazo de término físico de rede, nem retirada de
bytes já autorizados/bufferizados/em voo. Pausas arbitrárias de host/JVM não têm esse bound.
A implementação não mantém conexão/lock SQL durante `send`.

Caminho periódico habitual com streams: sete comandos SQL por ciclo, incluindo configuração
(três de renovação/validação, dois de maiores `seq`, dois de retirada de mailbox). Limpeza separada
acrescenta até sete a cada 5s, em lotes de até 1000; abertura, fechamentos pendentes, publicações,
presença e autorização/leitura por mensagem acrescentam custo. Pool produtivo máximo 10, aquisição
500ms e timeout próprio SQL/lock de 400ms são parâmetros a validar sob carga, não um benchmark
nem prova aritmética de latência. Transação de negócio participante não ganha segunda conexão
ou `SET LOCAL` que contamine seu orçamento. Detalhes do transporte e replay: ADR 0002.

## Primeira transição e validação

A versão anterior da base principal mantém salas anônimas na memória de uma JVM e documenta sua
perda no reinício. O protocolo novo não importa esse conteúdo. Não se garante continuidade da
primeira transição nem tráfego alternado entre nó antigo e novo; prova de dois nós novos vale
somente para nós que implementam o protocolo compartilhado. SHA efetivamente servido, afinidade,
proxy, rollout e backups no Coolify não foram confirmados. Nenhuma mudança de infraestrutura ou
publicação decorre desta documentação.

Exigir no candidato integrado duas aplicações/portas, pools e registries separados, mesmo banco:
operações alternadas, reinício, rollback, cotas, consumo/reivindicação/exclusão concorrentes,
presença remota, duráveis, efêmeros, revogação e falhas. Combinar a cadeia real de validação,
agendamento e transporte nos testes de prazo. Depois, gates completos do SHA/base finais e revisão
independente. Nenhuma evidência anterior aprova por herança este candidato.
