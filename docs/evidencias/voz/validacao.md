# Validação da fundação de voz operacional

Registro das provas locais executadas sobre a fundação de voz (V1–V8), com rastreabilidade ao commit base e aos limites de cada evidência.

## Estado verificado até a base `17428bac5` (V1–V7)

| Bloco | Escopo validado | Evidência / Runner registrado | Status |
| --- | --- | --- | --- |
| **V1** | TURN REST (`CoturnRestAdapter`, `compose.yaml` profile `voz`, `CoturnTest` UDP/TCP com `coturn/coturn:4.19.2-r0` e spike R5 WebRTC relay em Chromium) | `gate-20261205-031009-796411-voz-a-v1-spike-r5` (PASS); `gate-20261205-055141-581324-voz-a-v1-green36` (`4 XMLs, 36 testes, exit 0`, Vitest `156 arquivos / 1682 testes`; ver [turn-spike.md](turn-spike.md)) | Aprovado |
| **V2** | Estado compartilhado multi-JVM (`chamada_de_voz`, `ocupacao_de_voz`), fencing, lease 30 s, toque 45 s, `clock_timestamp()` e cotas PG (`60/10s`, `20/1h`) | `gate-20261205-064033-025948-voz-a-v2-green` (`6 XMLs, 50 testes; skipped=0, failures=0, errors=0`) | Aprovado |
| **V3** | Revogação e corte transacional em lote (`GuardaAntesDeRevogarSessoes`, `ColetaDeCortesDaTransacao`, `CorteDeVozJpa`, hooks `@Order(900)` e `@Order(100)`) | `gate-20261205-071312-171397-voz-b-v3-green` (`17 XMLs, 196 testes; skipped=0, failures=0, errors=0`, `spotless:check` global) | Aprovado |
| **V4** | Endpoints `/api/voz/chamadas/**`, `voz.sinal` efêmero SQL TTL 10 s, `FiltroDeSinalDeVoz`, `EstadoInicialDaVoz`, `CredenciaisController` (`no-store`) e aviso `CHAMADA` | `gate-20261205-074615-791887-voz-b-v4-green5` (`26 XMLs, 315 testes; skipped=0, failures=0, errors=0`, Vitest `163 arquivos / 1720 testes`) | Aprovado |
| **V5 / V6** | Frontend WebRTC (`ConexaoDeVoz`, `useChamadaDeVoz`, `PainelDeVoz`, `ChamadaRecebida`, `AudioWorklet` buffer circular 60 s em RAM, janela transitória ICE e denúncia com clipe WAV) | Integrado e verificado no commit `ce4cccbac` com suíte Vitest `163 arquivos / 1729 testes`, `lint` e `build` verdes | Aprovado |
| **V7** | Upload consentido WAV PCM 16kHz (`V107__clipe_de_voz.sql`), janela 600 s, download admin restrito (`ExigeAdmin`, `< 12h`, allowlist normalizada) e retenção `clipes-de-voz` 30 dias | `gate-20261205-070136-517409-voz-a-v7-green` (`8 XMLs, 61 testes; skipped=0, failures=0, errors=0`, `spotless:check` global) | Aprovado |

## Scripts CI e Android (base `ce4cccbac`)

- `python3 -B -m unittest discover -s scripts/ci -p 'test_*.py' -v`: **10/10 testes aprovados, 0 falhas, 0 skips**.
- `./frontend/node/node --test 'scripts/android/*.test.mjs'`: **37/37 testes aprovados, 0 falhas, 0 skips** (inclui `voz-check.test.mjs`: sessão `0600`, injeção CDP de cookies, sonda WebRTC sem SDP/credenciais, espera de conexão antes de ligar microfone, validação de relay e deltas positivos e sanitização estrita de `voz-relatorio.json`).

## Gates finais e E2E integrados (SHA de código `ce4cccbac`, branch `codex/etapa6-persistencia`)

Todos os gates abaixo de [`docs/gates-de-merge.md`](../../gates-de-merge.md) e de `V8` foram executados em série diretamente sobre o commit `ce4cccbac` (zero `@Disabled`, zero skips e saída `0` em `scripts/ci/conferir-relatorios-junit.py`):

- [x] `./mvnw -B -Pe2e clean verify -Dnavegador=chromium` (`gate-20261205-115048-716977-final3-e2e-chromium`): **352 XMLs, 3249 testes; skipped=0, failures=0, errors=0** (`297 XMLs / 2942` Surefire + `55 XMLs / 307` Failsafe, incluindo `VozIT` `2/2`, `VozTurnIT` `1/1`, `ClipeDeVozIT` `1/1`, `AcessibilidadeFocoIT` `16/16` e `ConexoesIT` `3/3`).
- [x] `./mvnw -B -Pe2e clean verify -Dnavegador=firefox` (`gate-20261205-121312-136027-final3-e2e-firefox`): **351 XMLs, 3248 testes; skipped=0, failures=0, errors=0** (`297 XMLs / 2942` Surefire + `54 XMLs / 306` Failsafe, incluindo `VozIT` `2/2`, `ClipeDeVozIT` `1/1`, `AcessibilidadeFocoIT` `16/16` e `ConexoesIT` `3/3`; `VozTurnIT` excluído pelo perfil `e2e-firefox` conforme `pom.xml`).
- [x] `./mvnw -B -Pe2e clean verify -Dnavegador=webkit` (`gate-20261205-123719-067326-final3-e2e-webkit`): **351 XMLs, 3248 testes; skipped=0, failures=0, errors=0** (`297 XMLs / 2942` Surefire + `54 XMLs / 306` Failsafe, incluindo `VozIT` `2/2`, `ClipeDeVozIT` `1/1`, `AcessibilidadeFocoIT` `16/16` e `ConexoesIT` `3/3`; `VozTurnIT` excluído pelo perfil `e2e-webkit` conforme `pom.xml`).
- [x] `scripts/android/emulador.sh subir` -> `./mvnw -B spotless:check -Pe2e verify -Dtest=ArquiteturaTest,RegrasDeArquiteturaTest -Dit.test=VozAndroidIT -Dandroid=true -Dnavegador=chromium` -> `scripts/android/emulador.sh descer` (`gate-20261205-130029-868824-final3-android`): `VozAndroidIT` **1/1** (`32.15 s`) + `ArquiteturaTest` **12/12** + `RegrasDeArquiteturaTest` **11/11** (`0` falhas/skips). Relatório sanitizado `voz-relatorio.json` (`ok=true`, `relaySelecionado=true` / `relayProtocol="tcp"` nos dois lados, Android `pacotesRecebidosDelta=129` / `bytesRecebidosDelta=10206` / `energiaAudioDelta=0.00386873866225447`, Desktop `pacotesRecebidosDelta=28` / `bytesRecebidosDelta=1163` / `energiaAudioDelta=0.0000023863803515549194`) e capturas PNG (`voz-android.png` e `voz-desktop.png`) preservados em `.claude/tmp/implementacao-etapa6-20261204/android-v8-evidencia-final/`; emulador desligado ao fim.
- [x] `./mvnw -B clean verify` (`gate-20261205-113358-765308-final3-verify`): **297 XMLs, 2942 testes; skipped=0, failures=0, errors=0**, Vitest **163 arquivos / 1729 testes**, Spotless **1113 arquivos limpos** (inclui `PrazosDaPlataformaTest` com `chamadas-de-voz`, `cotas-de-voz` e `clipes-de-voz`).
- [x] `./mvnw -B -Pvisual clean verify` (`gate-20261205-114215-643381-final3-visual`): **299 XMLs, 2966 testes; skipped=0, failures=0, errors=0** (`297 XMLs / 2942` Surefire + `1 XML / 2` capturas em `VisualIT` + `1 XML / 22` comparações em `ComparacaoVisualIT`), preservando referências intactas.
- [x] `docker build -t duora-java:ci .` e `scripts/ci/checar-imagem.sh duora-java:ci` (`gate-20261205-130211-705258-final3-imagem`): `libvips ok: vips-8.15.1`, `usuário ok: uid 10001` e `HEALTHCHECK` declarado (`http://127.0.0.1:8080/actuator/health`).

## Limites conhecidos e itens não executados (fora deste escopo)

- **Smokes reais opt-in fora do gate padrão (`VerificacaoAwsSmokeIT` e `TurnstileChavesDeTesteIT`):** **não executados** nesta entrega (dependem de redes/credenciais/serviços externos opt-in conforme [`docs/gates-de-merge.md`](../../gates-de-merge.md)).
- **Produção, TURN público e aparelho físico em rede móvel 4G:** **não executados; Etapa 10**.
- A prova no emulador Android (`duora-pixel`) usa loopback via `adb reverse` e captura de áudio sintética em ambiente local, não equivalendo a microfone físico, NAT de operadora 4G ou servidor TURN público em produção.
- O TTL de 600 s das credenciais TURN impede novas alocações após o vencimento; o corte de mídia em curso depende da revogação/encerramento coordenados pela aplicação.
