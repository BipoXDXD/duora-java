# TURN local — evidência V1

**V1 PENDENTE:** o spike isolado passou, mas a prova de autenticação do adapter via Compose
ainda falha na preparação da fixture. A entrega não está liberada para integração.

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

## Testes do produto — PENDENTE

A rodada final executou `./mvnw -B spotless:check test
-Dtest=CoturnRestAdapterTest,CoturnTest,ArquiteturaTest,RegrasDeArquiteturaTest` na base
`e733b4c0a3ec4dd8c2d2bd8ef81744b9cc6f3e6b`, com as alterações V1 ainda locais.
O runner `gate-20261205-035204-373338-voz-a-v1-final36` encerrou com exit 1:

- Spotless global: aprovado, sem filtro.
- `CoturnRestAdapterTest`: 11/11 aprovados.
- Profile Compose habitual/voz: aprovado.
- `ArquiteturaTest` e `RegrasDeArquiteturaTest`: 23/23 aprovados.
- `coturnRealRecusaSenhaErradaEVencida`: falhou em `fixture/PREPARACAO`, após 15,978 s.
- Total: **35/36 aprovados, 1 falha, 0 erros, 0 skips**.

A fixture final espera desafio STUN 401 e realm esperado por UDP e TCP, dentro de 15 segundos,
com listener IPv4 explícito. Essa readiness não foi comprovada. A evidência preservada não
identifica qual transporte/exchange deixou de responder; não prova defeito do HMAC nem permite
atribuir uma causa de rede definitiva. **Nenhuma autenticação real via adapter foi concluída.**

O próximo responsável deve comparar o startup/port mapping efetivo da fixture Compose com o
R5, registrando apenas estágio, transporte e códigos sanitizados, sem abrir logs de credenciais
ou relaxar timeout/critérios. O R5 não foi repetido. Container/rede próprios e arquivos privados
foram removidos; fontes, recibos e runtimes de revisão estão preservados. Trabalho pausado para
transferência a Claude/Antigravity; V2 não foi iniciada.

Fontes primárias: [Docker oficial coturn](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/docker/coturn/README.md),
[parser da imagem](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/src/apps/relay/mainrelay.c),
[manual turnserver](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/man/man1/turnserver.1),
[manual turnutils](https://github.com/coturn/coturn/blob/04fad0c85e0c03acc16dbd56ee0134c6a57b45a3/man/man1/turnutils.1),
[configtree do Spring Boot](https://docs.spring.io/spring-boot/reference/features/external-config.html).
