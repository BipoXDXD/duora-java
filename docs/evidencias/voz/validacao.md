# Validação da fundação de voz operacional

Registro das provas locais executadas sobre a fundação de voz (V1–V8), com rastreabilidade ao commit base e aos limites de cada evidência.

## Estado verificado até a base `17428bac5` (V1–V7)

| Bloco | Escopo validado | Evidência / Runner registrado | Status |
| --- | --- | --- | --- |
| **V1** | TURN REST (`CoturnRestAdapter`, `compose.yaml` profile `voz`, `CoturnTest` UDP/TCP com `coturn/coturn:4.19.2-r0` e spike R5 WebRTC relay em Chromium) | `gate-20261205-031009-796411-voz-a-v1-spike-r5` (PASS); `gate-20261205-055141-581324-voz-a-v1-green36` (`4 XMLs, 36 testes, exit 0`, Vitest `156 arquivos / 1682 testes`; ver [turn-spike.md](turn-spike.md)) | Aprovado |
| **V2** | Estado compartilhado multi-JVM (`chamada_de_voz`, `ocupacao_de_voz`), fencing, lease 30 s, toque 45 s, `clock_timestamp()` e cotas PG (`60/10s`, `20/1h`) | `gate-20261205-064033-025948-voz-a-v2-green` (`6 XMLs, 50 testes; skipped=0, failures=0, errors=0`) | Aprovado |
| **V3** | Revogação e corte transacional em lote (`GuardaAntesDeRevogarSessoes`, `ColetaDeCortesDaTransacao`, `CorteDeVozJpa`, hooks `@Order(900)` e `@Order(100)`) | `gate-20261205-071312-171397-voz-b-v3-green` (`17 XMLs, 196 testes; skipped=0, failures=0, errors=0`, `spotless:check` global) | Aprovado |
| **V4** | Endpoints `/api/voz/chamadas/**`, `voz.sinal` efêmero SQL TTL 10 s, `FiltroDeSinalDeVoz`, `EstadoInicialDaVoz`, `CredenciaisController` (`no-store`) e aviso `CHAMADA` | `gate-20261205-074615-791887-voz-b-v4-green5` (`26 XMLs, 315 testes; skipped=0, failures=0, errors=0`, Vitest `163 arquivos / 1720 testes`) | Aprovado |
| **V5 / V6** | Frontend WebRTC (`ConexaoDeVoz`, `useChamadaDeVoz`, `PainelDeVoz`, `ChamadaRecebida`, `AudioWorklet` buffer circular 60 s em RAM e fluxo de denúncia com clipe WAV) | Integrado na base `17428bac5` com suíte Vitest verde na Onda 2 | Integrado em `17428bac5` |
| **V7** | Upload consentido WAV PCM 16kHz (`V107__clipe_de_voz.sql`), janela 600 s, download admin restrito (`ExigeAdmin`, `< 12h`, allowlist normalizada) e retenção `clipes-de-voz` 30 dias | `gate-20261205-070136-517409-voz-a-v7-green` (`8 XMLs, 61 testes; skipped=0, failures=0, errors=0`, `spotless:check` global) | Aprovado |

## Scripts Android (Onda 3A — `codex/voz-v8-docs-android`)

- `./frontend/node/node --test 'scripts/android/*.test.mjs'`: **36/36 testes aprovados, 0 falhas, 0 skips** (inclui `voz-check.test.mjs`: sessão `0600`, injeção CDP de cookies, sonda WebRTC sem SDP/credenciais, validação de relay e deltas positivos e sanitização estrita de `voz-relatorio.json`).

## Gates finais e E2E pendentes de execução integrada (Onda 3B)

Os blocos abaixo permanecem **reservados para a integração V8 (`V8-E2E` + `V8-docs-android`) e gates de entrega** descritos em [`docs/gates-de-merge.md`](../../gates-de-merge.md); nenhum número não executado foi preenchido aqui:

- [ ] `./mvnw -B -Pe2e verify -Dit.test=VozIT,VozTurnIT,ClipeDeVozIT -Dnavegador=chromium` + checker Failsafe exit 0
- [ ] `./mvnw -B -Pe2e verify -Dit.test=VozIT,ClipeDeVozIT -Dnavegador=firefox` + checker Failsafe exit 0
- [ ] `./mvnw -B -Pe2e verify -Dit.test=VozIT,ClipeDeVozIT -Dnavegador=webkit` + checker Failsafe exit 0
- [ ] `scripts/android/emulador.sh subir` -> `./mvnw -B -Pe2e verify -Dit.test=VozAndroidIT -Dandroid=true` -> `target/android/voz-relatorio.json` (relay selecionado, `packetsReceived` crescente nos dois lados, energia crescente desktop→Android e capturas PNG dos dois lados)
- [ ] `./mvnw -B clean verify` (incluindo verificação do contrato de prazos em `PrazosDaPlataformaTest` com as novas políticas `chamadas-de-voz`, `cotas-de-voz` e `clipes-de-voz`)
- [ ] `./mvnw -B -Pvisual clean verify` (duas capturas + 22 comparações preservando referências)
- [ ] `./mvnw -B -Pe2e clean verify -Dnavegador={chromium,firefox,webkit}`
- [ ] `docker build -t duora-java:ci .` e `scripts/ci/checar-imagem.sh duora-java:ci`

## Limites conhecidos (fora deste escopo)

- **Produção, TURN público e aparelho físico em rede móvel 4G:** **não executado; Etapa 10**.
- A prova no emulador Android (`duora-pixel`) usa loopback via `adb reverse` e captura de áudio sintética em ambiente local, não equivalendo a microfone físico, NAT de operadora 4G ou servidor TURN público em produção.
- O TTL de 600 s das credenciais TURN impede novas alocações após o vencimento; o corte de mídia em curso depende da revogação/encerramento coordenados pela aplicação.
