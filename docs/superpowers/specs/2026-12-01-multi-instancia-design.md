# Salas e eventos entre múltiplas instâncias

Data: 2026-12-01. Estado: desenho para revisão de construção; execução autorizada pelo dono.

## Intenção e autorização

O dono escolheu: “Ampliar o suporte a múltiplas instâncias, compartilhando estado das salas e revogação de streams; exige trabalho adicional de arquitetura.” Duas JVMs devem atender a mesma pessoa alternadamente, inclusive durante deploy, sem perder sala, trocar seu par indevidamente ou manter uma conexão autorizada apenas por um registro local.

A decisão abrange a implementação sobre o PostgreSQL existente. Não autoriza novo serviço, custo, credencial, mudança incidental de Coolify ou ativação de push. A Etapa 4 continua no mesmo PR draft até revisão independente e todos os gates obrigatórios passarem no candidato final.

## Abordagens e decisões de engenharia

1. **PostgreSQL como autoridade, snapshots explícitos de salas e leases de streams. Escolhida para implementação.** Reaproveita transações, migrations, pool e operação existentes. Aumenta escrita e consulta no banco e passa a armazenar temporariamente dados técnicos hoje mantidos na memória.
2. Memória por nó com afinidade/encaminhamento não satisfaz reinício, scheduler, presença e revogação globais; não é a solução selecionada.
3. Redis ou outro barramento/estado externo acrescentaria serviço e custo operacional. Não entra nesta entrega. `LISTEN/NOTIFY` também não substitui estado, leases ou replay; o transporte inicial usa polling SQL curto, sem conexão permanente adicional.

Os nomes de tabelas/portas, guarda de registry e tempos abaixo são escolhas de implementação registradas pelo orquestrador, não escolhas atribuídas ao dono. O builder check e a revisão independente devem confrontá-las com os riscos e testes.

## Limites e comportamento preservados

- Java 25, Spring Boot 4.2.0, PostgreSQL 18, JDBC e Jackson 3 existentes; nenhuma biblioteca nova.
- Contratos REST, cookies, `ETag`, precedência de erros, UI e identidade visual vigentes permanecem. Nenhum segredo de acesso aparece em logs, métricas, exceções ou `toString`.
- Máximo global de 20 salas anônimas ativas; até 40 registros anônimos e 40 de encontros, contando lápides. O teto de 10 encontros ocupados continua suave, conforme a decisão anterior; não prometer máximo 11 sob múltiplas aceitações concorrentes.
- Inatividade de sala: 30 minutos desde a última ação válida; GET não a renova. Lápide: 5 minutos. Presença visual do jogo: 15 segundos. Privado aceito sem reivindicação de B cancela quando o instante ultrapassa reserva + 60 segundos; a fronteira de igualdade permanece válida.
- Reivindicação de assento, contato recente do jogo e conexão SSE são três conceitos diferentes. Reservar B não o apresenta como participante já sentado.
- Push continua desligado. Smokes reais AWS/Turnstile permanecem opt-in nos mesmos termos anteriores; o novo trabalho não dispensa nenhum teste obrigatório.

## Salas: autoridade e formato

`Sala` continua o modelo de regras de uma operação, reconstituído do banco e descartado ao terminar. Não existe cache local autorizado a validar token, convite, vínculo de conta, capacidade, presença ou estado do jogo. Persistir apenas `Retrato` é insuficiente: tipo, reserva B, reivindicações, ocupação e datas também integram o aggregate.

Migração V56 cria:

| Tabela | Conteúdo e invariantes |
| --- | --- |
| `sala_compartilhada` | ID opaco atual; tipo ANONIMA/PAREADA/PRIVADA; cenário; abertura/última ação/ocupação; resumo de convite; valor do convite apenas enquanto reapresentável; encerramento/motivo; versão do snapshot e JSON explícito. Checks de coerência e índices de expiração. |
| `sala_assento` | PK sala/assento, FK sala com cascade, hash SHA-256 único do token emitido. Nunca token bruto nem hash de reserva descartada. Permanece na lápide para responder 410. |
| `sala_convite` | PK tipo/hash, sala única e FK com cascade. Apenas convites utilizáveis; consumo e restauração por rollback são atômicos. Anônimo e privado têm espaços separados. |
| `sala_conta_ativa` | Conta única, FK conta/sala, assento único por sala. Inclui reservas. Removida no encerramento; a conta excluída é lápide, portanto a exclusão lógica não depende de cascade. |

Linha, JSON e projeções são gravados na mesma transação. O snapshot V1 usa DTOs conhecidos: participantes A/B, reserva, reivindicados, contatos e estado. O estado guarda fase fechada, versão pública, composição por IDs de peça/lugar, prontos, sinal e todos os dados da abertura/ajuste. Cenário, peças e lugares são resolvidos pelo catálogo; não se serializam classes Java, catálogo, locks ou typing polimórfico arbitrário. Versão desconhecida ou aggregate inconsistente falha sem expor a carga.

O token completo de assento nunca é persistido. O convite completo é um segredo de posse necessário para o GET do criador enquanto aberto. Após aceite confirmado, seu valor sai da sala; rollback SQL o restaura. A compensação em memória `devolverConvite` deixa de ser o mecanismo de rollback.

## Fachada e transações de salas

`Salas` deixa de devolver `Assentado`/`Sala` mutáveis. O controller chama operações que fazem localizar, validar, transformar e persistir dentro da mesma unidade de trabalho:

```java
Entrada criar(Apelido apelido, Cenario cenario);
Entrada entrar(String convite, Apelido apelido);
Entrada reivindicar(String salaId, ContaId conta);
Visao consultar(Optional<String> token);
Visao colocar(Optional<String> token, String pecaId, @Nullable String lugarId,
              @Nullable Long versaoEsperada);
Visao sinalizar(Optional<String> token, String pecaId, String lugarId);
Visao confirmar(Optional<String> token, @Nullable Boolean pronto, @Nullable Long versao);
Visao pedirAjuste(Optional<String> token);
Visao recusarAjuste(Optional<String> token);
Visao tocarAbertura(Optional<String> token);
void sair(Optional<String> token);
```

Cookie ausente/vazio no GET continua 204 no controller. Os argumentos de pedido só são validados depois de localizar o assento, preservando a precedência existente. `AberturaDeEncontro` ganha `void travarEstado()` com transação MANDATORY; suas demais assinaturas e `OcupacaoDeEncontros` permanecem. Não há default no-op produtivo.

Uma advisory transaction lock de registry, com namespace próprio de duas chaves, serializa mutações dos no máximo 80 registros. É deliberadamente um ponto de serialização: suporta múltiplos processos com correção, sem prometer aumento linear de throughput. Leituras preliminares de projeções não tomam essa guarda nem autorizam escrita sem releitura protegida. Ocupação/atividade consideram os prazos, mesmo antes da limpeza.

Ordem obrigatória:

- Privados: reserva idempotente → barreiras de contas ordenadas → guarda de registry → fila/uso/salas/histórico → eventos → commit. O veto suave de ocupação pode ocorrer antes da guarda; cotas de registros e unicidade são exatas dentro dela.
- Ciclo: advisory do ciclo → guarda de registry **antes** de `travarLote` → fila → salas/histórico → eventos. Não adquirir barreira de conta depois de travar a fila.
- Exclusão: gancho de fotos existente primeiro; gancho sala com barreira de conta → registry → fila/histórico → cancelamento/redação SQL; depois eventos/fencing; CAS e limpeza final da conta. Ordenar explicitamente sala antes de eventos, preservando o CAS que permite suspensão/banimento durante ganchos.
- HTTP de jogo/anônimo/assento e varredura: registry → carregar → instante → regras → persistir. Não chamar fila/histórico depois dessas operações isoladas.

Nenhum monitor Java substitui essa ordem e nenhum lock SQL atravessa rede. Usar REQUIRED para participar da transação existente; remover cancelamentos/restaurações pós-rollback da ponte/ciclo. Contagem de pares continua após commit. No HTTP isolado, uma recusa prevista pode salvar contato/avanço/expiração e ser lançada depois do template; infraestrutura sempre causa rollback. Dentro de transação externa, não usar REQUIRES_NEW para salvar efeitos parciais.

Tempo produtivo de sala vem de `clock_timestamp()` após adquirir a guarda, uma vez por operação. Adapter de teste explícito pode usar `RelogioDeTeste`; não existe fallback produtivo. As provas de relógio comum usam PostgreSQL real. Mais de um varredor é seguro e idempotente, a cada 60 segundos, preservando o instante efetivo de expiração.

## Streams: identidade, presença e transporte

`SessaoAtiva` passa a conter `(UUID id, ContaId conta, EstadoConta estado, boolean renovada)`. O UUID já existe no banco; não é o token. `@ContaAtual` continua aceitando ContaId e também aceita SessaoAtiva para o SSE. Abrir stream recebe a sessão validada, não apenas a conta.

`CanalDeEventos` e `EntregaDeEventos` acrescentam `Set<ContaId> conectadas(Collection<ContaId> contas)`. A implementação produtiva faz um SELECT em lote com os predicados de validade; o ciclo usa esse método uma vez por lote, sem N+1. `conectada` singular permanece. Mapa local serve somente para localizar emissores daquela JVM.

Migração V57 cria `stream_conta` (conta e geração), `stream_sse` (UUID de conexão/instância/sessão, conta, geração, ordem global, datas e substituição) e `stream_efemero` (mailbox por UUID de conexão, tipo/carga e expiração). `sessao_id` no lease não tem FK: cada autorização/presença faz JOIN à sessão vigente e conta ATIVA, evitando inversão entre DELETE de sessão e reserva de stream. Ausência de sessão jamais autoriza um lease.

- Reserva: transaction lock da linha `stream_conta`, validação de sessão/conta, registro e substituição das conexões mais antigas além de três. O limite três é global. Instância e conexão têm UUIDs novos a cada execução/abertura.
- Estado inicial e chamadas de domínio ficam fora de locks/monitor de abertura. Nenhum caminho stream → room pode inverter a exclusão room → stream.
- Duráveis mantêm `evento_conta`, advisory de seq por conta, replay de 500 e cursor por stream. Poll em lote das contas locais acorda os writers; aviso local é só otimização.
- Efêmero é uma mailbox curta para os UUIDs válidos existentes na publicação. Retirada atômica por instância impede duplicação; reconexão não recebe mensagens da conexão anterior. Não usar cursor global de identity, sujeito a commits fora de ordem. Falha após retirar pode perder efêmero, coerente com seu contrato; nunca transformá-lo em replay durável.
- Antes de **cada envelope**, inclusive retry inicial, estado inicial, replay, efêmero e batimento, confirmar sessão/conta/geração/lease/instância/substituição. Autorização negada ou falha do banco fecha, sem fallback positivo local. Somente terminal sem dados de domínio pode sinalizar substituição confirmada.

## Revogação, falhas e orçamento de tempo

Logout e revogação passam a ser transacionais: remoção de sessão e mudança de geração no mesmo commit. Invalidação SQL essencial nunca fica em afterCommit; este só acelera fechamento local. Exclusão apaga mailbox, leases e geração junto dos eventos; revogação posterior não recria geração na conta excluída. Rollback preserva autorização e conexões.

| Parâmetro | Contrato inicial |
| --- | --- |
| Tick de coordenação/renovação | 1 segundo, batch por instância |
| Lease | 5 segundos; expirado não ressuscita por renovação |
| Mailbox efêmera | 10 segundos, sem replay |
| Limpeza de leases/mailbox | a cada 5 segundos, lotes limitados; validade independe de limpeza |
| Batimento HTTP / duração máxima | 25 segundos / 30 minutos, preservados |
| Revogação remota | fencing lógico e acionamento independente de encerramento em até 3 segundos em banco/pool/agendador saudáveis, mesmo ocioso |
| Pool existente | máximo 10; aquisição limitada a 500 ms, com regressão dos fluxos existentes |
| SQL de coordenação própria | lock/statement timeout de 400 ms; sem alterar timeout de transação de negócio externa |

O bound de 3 segundos inclui a distância máxima entre verificações, aquisição e a cadeia inteira de comandos de validação; não é promessa durante pausa arbitrária da JVM/host. Validação tem prioridade e orçamento próprio: consulta de mailbox, limpeza, durable polling e writer bloqueado não podem atrasá-la. Não basta somar timeouts individuais ignorando o tempo entre ticks. Falha observada fecha na primeira tentativa, sem seguir enviando até o lease vencer. Banco/clock decide expiração, com instante após locks. JVM retomada após pausa não reanima um lease vencido. Shutdown remove somente leases da própria instância, sem incrementar geração nem revogar outras sessões.

Nenhuma conexão/lock fica presa no `send`. Uma autorização já concluída e bytes em voo não podem ser recolhidos depois do logout. A garantia é nenhuma nova autorização após a revogação commitada, validação de todo envelope e fencing/acionamento de encerramento no prazo saudável; não afirmar zero bytes físicos depois da resposta de logout. Esse acionamento não pode depender de consumir um `Fim` atrás de um `send` bloqueado. O término físico do SSE depende do transporte: cliente lento, socket/proxy bloqueado e bytes já bufferizados não têm um prazo físico garantido. Testes separados provam transporte saudável encerrado em até 3 segundos e fencing/acionamento independentes quando o writer está bloqueado.

Tick usa batch para renovação/verificação, maiores seq e retirada de mailbox, com limpeza separada. Não há UPDATE por stream a cada segundo nem SELECT por candidato do ciclo. Consultas de autorização por envelope são custo proporcional às mensagens. Coordenação própria aplica timeouts em sua transação curta; chamadas que participam de logout/exclusão/ciclo não abrem segunda conexão nem deixam SET LOCAL modificar o restante da transação externa.

## Minimização, retenção e transição

Sala ativa guarda apenas identificação mínima, apelidos em uso, estado da atividade e convite reapresentável. Não guarda e-mail, foto, localização, filtros ou bio. Encerramento por qualquer motivo remove imediatamente JSON de jogo/apelidos, convite e vínculos de conta; sobra lápide mínima de motivo/tempo e hashes de assento. Exclusão faz isso na mesma transação, inclusive para reservas. Limpeza remove a lápide vencida; os prazos lógicos não dependem da execução pontual do varredor.

A resposta idempotente de convite privado já contém uma cópia: prazo nominal P1D desde criação, limpeza diária às 03:30 e atrasos possíveis. Não prometer apagar fisicamente todas as cópias em 30 minutos ou 24 horas. Convite recuperado desse replay não pode ressuscitar sala encerrada/excluída.

Backups/WAL existentes não foram comprovados; não afirmar remoção física deles. UNLOGGED não é uma exclusão automática de pg_dump e não será usado. Não criar chave nem reutilizar segredo de outro domínio. README, ADR0002 e política de privacidade passam a descrever armazenamento/retensão reais; histórico de planos permanece histórico.

O primeiro deploy da versão compartilhada não consegue importar a memória de uma versão antiga. A implementação deve documentar essa fronteira de compatibilidade e impedir alegar continuidade de salas entre uma JVM antiga sem o protocolo e a nova. Suporte e provas de overlap/reinício valem para instâncias que implementam o protocolo compartilhado. A estratégia efetiva desse primeiro rollout será confrontada na revisão final, sem alteração autônoma de infraestrutura.

## Critérios de aceitação e prova

1. Dois grafos de serviços, registries, adapters, DataSources e transações independentes no mesmo PG; prova integrada também por duas portas HTTP. Somente o banco/catálogo imutável/fixtures podem ser comuns. Nada de mapa, cache ou mock estático compartilhando estado de negócio.
2. Alternar backend em cada operação anônima/privada/pareada: convite, reserva, reivindicação, rotação de cookie, abertura, composição, versão/recusa, sinal, confirmação/revelação e ajuste. Parar/recriar um backend preserva estado e prazos, e o ciclo do outro não devolve um par válido por memória ausente.
3. Aceites/criações simultâneos: um uso do convite, uma sala ativa por conta, cotas globais exatas de 20/40/40 e rollback integral de fila/histórico/idempotência/sala. Testar corrida ciclo × aceite × exclusão × varredura com latches e inspeção de locks, sem sleep como prova de ordem.
4. Repetir regressões de exclusão para criador/convidado entre instâncias. Commit redige e invalida tokens; rollback preserva. Testar 15 s, 30 min, lápide 5 min e fronteira privada de 60 s com estado SQL explícito/relógio apropriado.
5. Streams em A vistos no pareamento B, batch único; limite três distribuído; substituição remota; duráveis sem wake-up local; efêmero sem replay para conexão nova; morte de nó, lease órfã/expirada e shutdown que preserva B.
6. Logout, remoção de sessão, revogação total, exclusão, suspensão e expiração em A impedem novos envelopes em B. Cobrir stream ocioso, backlog, abertura concorrente, publicação concorrente, rollback e falha de pool/SQL. Verificar bytes/envelopes e estado SQL, não só chamadas de spy.
7. Codec cobre todas as fases e dados fora de Retrato; rejeita versão/IDs inválidos sem revelar payload. Lápides não guardam apelido, jogo, convite ou conta; tokens de assento só em hash.
8. Preservar todo o denominador anterior. `verify`, front/lint/build, scripts Android, visual real 2+22, E2E Chromium/Firefox/WebKit e checks remotos no HEAD/base final; zero skips/falhas/erros e revisão Astra independente.
