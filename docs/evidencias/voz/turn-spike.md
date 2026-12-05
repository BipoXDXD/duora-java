# TURN local — evidência V1

**V1 concluída localmente (aguardando revisão/integração):** spike R5 isolado aprovado e prova real
de autenticação do `CoturnRestAdapter` via Compose aprovada (36/36 casos, Spotless global e checker
JUnit). Esta prova cobre Docker Desktop local e áudio sintético em Chromium; não valida microfone
real, Firefox/WebKit, TURN público, 4G ou fluxo de chamada integrado.

Spike real aprovado em 2026-12-05, 06:10:10–06:10:26 UTC, antes da integração do adapter.
Base executada: `c90adf2ef3ff6cdf52e5164a37a0f3a3adedc0aa`. O runner coordenado
`gate-20261205-031009-796411-voz-a-v1-spike-r5` terminou com exit 0 e relatório `PASS`.
Esta prova cobre Docker Desktop local e áudio sintético em Chromium; não valida microfone real,
Firefox/WebKit, TURN público, rede móvel ou fluxo de chamada integrado.

## Ambiente e configuração observados

- Imagem oficial: `coturn/coturn:4.19.2-r0`, executada em `linux/arm64`.
- Repo digest observado: `sha256:ccdbc51e6f072130b0fc9eebda21f8d026d0a25581746c52557e887818011a3f`.
- Manifest arm64 publicado: `sha256:820450023c8489ece54e5234b2311ead8719d7170d758a09219f349ab71be86a`.
- Revision do parser da imagem: `04fad0c85e0c03acc16dbd56ee0134c6a57b45a3`.
- Playwright 1.65.1; Chromium `159.0.8154.6`; PostgreSQL 18 forneceu `clock_timestamp()`.
- Bridge Docker exclusiva, bind loopback 3478 TCP/UDP e relay 49160–49200 UDP. Exceções de peer
  somente para os IPs exatos da fixture. Nenhum endereço de candidato foi preservado.
- Entrypoint direto `turnserver`, UID/GID do dono `501:20`, diretório 0700 e arquivo 0600 montado
  somente para leitura. Segredo aleatório em RAM/arquivo; nenhuma credencial em argv ou ambiente.
- O startup real aceitou a configuração com `use-auth-secret`, realm, fingerprint, range e
  restrições de peer. As provas de efeito observaram autenticação, realm recebido, range e
  mapeamento de relay, ausência de listener CLI e recusa 403 para peers fora da fixture/multicast.
  O log do coturn foi desativado, inclusive no Docker. Não foi feita asserção isolada do atributo
  fingerprint na resposta.
- `no-tcp-relay` desliga relay TCP RFC 6062, sem impedir cliente↔TURN por TCP.
  `no-tls` foi aceito; `no-dtls` não existe no parser dessa revision e não foi usado.

`turnserver -h` retornou 0 e usage reconhecida. `turnutils_uclient` sem argumentos retornou 255
com usage reconhecida; isso é metadado de interface, não prova de aceitação da configuração.
`turnutils_uclient -h` não é ajuda e não foi usado nas provas. Nenhuma opção de autenticação
por argumento (`-u`, `-w`, `-W`) foi executada. A prova autenticada usou protocolo TURN em Java
com credenciais exclusivamente em memória.

## Relay e recepção de áudio

Quatro pares novos de páginas/contextos Playwright foram usados: controles positivos antes e depois
das negativas para cada transporte. O sinal WebRTC ficou somente em RAM. Cada ponta exigiu
`transport.selectedCandidatePairId` com par `succeeded`, candidatos local/remoto `relay`,
`relayProtocol` do transporte pedido e duas amostras do mesmo inbound com todos os deltas positivos.
O gesto Playwright real manteve AudioContext `running`, track `live/enabled` e playout `playing`,
sem autoplay flag global. O elemento remoto estava desmutado, volume 0,02.

| Transporte/controle | Ponta | Conexão ms | Δ bytes | Δ pacotes | Δ energia | Δ duração s |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| UDP before | A | 2315 | 6026 | 76 | 0.00058335 | 1.51 |
| UDP before | B | 2315 | 6030 | 76 | 0.00058735 | 1.52 |
| UDP after | A | 2146 | 6072 | 75 | 0.00060337 | 1.51 |
| UDP after | B | 2146 | 6056 | 75 | 0.00060737 | 1.52 |
| TCP before | A | 2218 | 6153 | 76 | 0.00060337 | 1.51 |
| TCP before | B | 2218 | 6072 | 75 | 0.00060737 | 1.52 |
| TCP after | A | 2124 | 6044 | 75 | 0.00059938 | 1.50 |
| TCP after | B | 2124 | 6058 | 75 | 0.00060337 | 1.51 |

## Recusas e controles

Senha errada e credencial expirada no passado foram testadas em novas allocations e novos
RTCPeerConnections, separadamente para UDP e TCP. Os quatro casos não produziram relay nem par
selecionado. Um cliente Java independente observou desafio inicial 401 e recusa autenticada final
401 em todos eles. Os controles válidos antes/depois passaram nos dois transportes.

O TTL de 600 segundos limita novas alocações; esta prova não afirma que o vencimento encerra uma
allocation ou mídia já autorizada. Não houve captura de áudio real, gravação, trace, HAR, vídeo ou
dump SDP/ICE/RTC. O relatório contém somente whitelist de números, estados e categorias.

## Rastreabilidade e limites

A fonte exata e o JSON sanitizado estão preservados na área privada Task12 da execução:

- `TurnSpike-attempt05-pass.java`: SHA-256
  `6e497b9350afc05472806b09346ea761b4d8e842f87d48422296137c81957d1c`.
- `spike-report-attempt05-pass.json`: SHA-256
  `a001b80d436f27d96a9975a6d121ea685a617a11ca22e3a5d8acfc256867b9c6`.

Tentativas anteriores falharam na fixture: seleção de help, inferência indevida de opções pela
usage, polling assíncrono e playout mutado. Fontes/recibos foram preservados e os critérios de
relay, transporte, energia, prazo e negativas permaneceram exigidos. O R5 corrigiu a fixture e
passou. Container e rede exclusivos foram removidos, com `exclusiveResourcesCleaned=true`.

## Testes do produto — APROVADO (V1)

Causa raiz corrigida após `10eadc3c`: a imagem oficial `coturn/coturn:4.19.2-r0` aplica
`setcap CAP_NET_BIND_SERVICE=+ep` em `/usr/bin/turnserver`, fazendo o kernel recusar `execve`
(`ExitCode=255`, `operation not permitted`) quando `cap_drop: [ALL]` remove essa capability do
bounding set. `compose.yaml` passou a manter `cap_drop: [ALL]` e `security_opt:
[no-new-privileges:true]` com `cap_add: [NET_BIND_SERVICE]` mínimo (usuário não-root sem elevação),
e `CoturnTest` acrescentou falha rápida com categoria sanitizada quando o container sai na
preparação, `EOFException` em respostas TCP truncadas durante startup e remoção da duplicação de
`userdb`/`pidfile`.

O runner `gate-20261205-055141-581324-voz-a-v1-green36` executou `./mvnw -B spotless:check test
-Dtest=CoturnRestAdapterTest,CoturnTest,ArquiteturaTest,RegrasDeArquiteturaTest` e encerrou com
exit 0:

- Spotless global: aprovado, sem filtro (1036 arquivos).
- `CoturnTest`: 2/2 aprovados (3,441 s), incluindo `coturnRealRecusaSenhaErradaEVencida` com
  `CoturnRestAdapter` real em UDP e TCP (`VALIDA_ANTES=0`, `SENHA_INCORRETA=401`, `VENCIDA=401`,
  `VALIDA_DEPOIS=0`) e `composeNormalNaoAtivaTurn`.
- `CoturnRestAdapterTest`: 11/11 aprovados.
- `ArquiteturaTest` e `RegrasDeArquiteturaTest`: 23/23 aprovados (12 + 11).
- Total Java do foco: **36/36 aprovados, 0 falhas, 0 erros, 0 skips**; `conferir-relatorios-junit.py`
  confirmou **4 XMLs, 36 testes, exit 0**.
- Suíte frontend Vitest executada no lifecycle `test`: 156 arquivos / 1682 testes aprovados.
- Container/rede próprios e arquivos privados removidos (`0` remanescentes); R5 preservado sem
  repetição.

Fontes primárias: [Docker oficial coturn](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/docker/coturn/README.md),
[parser da imagem](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/src/apps/relay/mainrelay.c),
[manual turnserver](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/man/man1/turnserver.1),
[manual turnutils](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/man/man1/turnutils.1),
[configtree do Spring Boot](https://docs.spring.io/spring-boot/reference/features/external-config.html).
