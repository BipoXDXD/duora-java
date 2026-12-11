# ADR 0013 — Chamadas de voz 1:1 com WebRTC, TURN REST e sinalização em PostgreSQL

- **Estado:** Aceita
- **Data:** 2026-12-05
- **Etapa:** 6 (Fundação de voz operacional em encontros e conexões)
- **Relação:** Complementa a [ADR 0002](0002-sse-e-post-para-tempo-real.md), a [ADR 0006](0006-retencao-por-politica.md), a [ADR 0008](0008-privacidade-por-projecao.md), a [ADR 0010](0010-estado-compartilhado-de-salas-e-streams.md) e a [ADR 0012](0012-jpa-e-hibernate-em-modulos-novos.md).

## Contexto

O Duora precisava suportar chamadas de voz 1:1 opcionais tanto durante um **encontro** ativo quanto entre pessoas conectadas (**conexão**), preservando:

1. **Multi-JVM sem afinidade de sessão:** mais de uma instância da aplicação atrás do proxy, usando PostgreSQL 18 como autoridade única de estado e relógio (`clock_timestamp()`).
2. **Privacidade e captura voluntária:** sem vídeo, sem DataChannel, sem gravação contínua no servidor e com microfone inicialmente desligado.
3. **Travessia de NAT com segurança:** emissão de credenciais TURN efêmeras sem expor segredos estáticos ao navegador, nem incluir `ContaId` ou `chamadaId` no `username`.
4. **Revogação e corte síncronos na transação:** encerramento imediato da chamada quando uma conta sai, é suspensa, excluída, denunciada ou quando o encontro/conexão termina.
5. **Evidência restrita em denúncias:** opção explícita de anexar apenas os últimos 60 segundos do áudio remoto mantidos em RAM no cliente.

## Decisão

### 1. WebRTC 1:1 somente áudio com *perfect negotiation* e captura voluntária

- Cada chamada usa um único `RTCPeerConnection` com `addTransceiver("audio", { direction: "sendrecv" })`.
- O servidor valida toda descrição SDP (`SinalDeVoz.Descricao`, até `16.384` bytes UTF-8): aceita apenas `offer`/`answer`, proíbe caracteres de controle (exceto `\t`, `\r`, `\n`) e exige **exatamente uma** seção `m=audio ` (rejeitando `m=video` ou `m=application`).
- A negociação segue *perfect negotiation* (`educado` determinístico pela posição da conta no `ParDeContas`), mantendo o microfone desligado ao entrar e ligando/desligando por `replaceTrack` sem renegociar à toa.
- O áudio remoto toca em `HTMLAudioElement` com recuperação explícita de bloqueio de autoplay (`NotAllowedError`) via botão **Ouvir áudio**.

### 2. TURN REST (`coturn/coturn:4.19.2-r0`) com HMAC-SHA1/Base64 e TTL de 600s

- `CoturnRestAdapter` gera credenciais efêmeras no formato `username = "<expiraEpoch>:nonce"` e `credential = Base64(HMAC-SHA1(static-auth-secret, username))`, com TTL fixo de **600 segundos** calculado sobre o instante fornecido pelo PostgreSQL (`clock_timestamp()`).
- `username` carrega apenas expiração e `nonce` aleatório (`UUID`), nunca `ContaId` nem `chamadaId`.
- O segredo compartilhado é lido exclusivamente de arquivo `0600` em diretório `0700` via Spring `configtree` (`duora.turn.segredo`), sem passar por argumentos, variáveis de ambiente, Git ou logs.
- `POST /api/voz/chamadas/{id}/credenciais` devolve `Cache-Control: no-store`.
- O `compose.yaml` isola o serviço `coturn` no profile explícito `voz`, com bind apenas no loopback (`3478` TCP/UDP e `49160–49200` UDP), `cap_drop: [ALL]`, `cap_add: [NET_BIND_SERVICE]`, `security_opt: [no-new-privileges:true]` e sem logs. O TTL de 600s impede novas alocações expiradas, sem prometer interrupção de mídia já autorizada pelo kernel/relay.

### 3. Estado compartilhado, fencing e sinalização SQL com TTL 10s

- O módulo `voz` segue a [ADR 0012](0012-jpa-e-hibernate-em-modulos-novos.md): tabelas `chamada_voz` (`V105`), `ocupacao_voz` (`V106`) e `voz_consumo_taxa` (`V106`), `open-in-view=false`, `ddl-auto=validate`, `@Version` e entidades JPA confinadas a `voz.infra`.
- **Relógio único no PostgreSQL:** todos os prazos usam `clock_timestamp()` no banco (`HoraDaVozPostgres` / consultas nativas): toque de **45 s**, lease de posse por `(sessaoId, clienteId)` de **30 s** (batimento de **10 s**) e retenção de chamadas terminais (**10 min**) e cotas (**1 h**).
- **Ordem determinística de travas:** fora da transação, consulta preliminar via `autorizador.participantesAtivos` (além de `exigirChamadaPreliminar` nas operações com ID de chamada); dentro da transação, `GuardasDeContas.travar -> autorizador.exigirAtivoParaAtualizar -> Sessoes.conferir -> canalDeEventos.reunirNaTransacao -> repositorio -> cotas.exigir -> avisos/eventos`. `GET /api/voz/chamadas/atual` e `GET /api/voz/chamadas/{id}` usam `Sessoes.vigente` sem lock nem renovação de sessão.
- **Sinalização efêmera SQL:** `POST /api/voz/chamadas/{id}/sinal` publica o evento `voz.sinal` no `StreamsJdbc` (`V57`, com coluna `cliente_id` em `stream_sse` adicionada na `V106`) endereçado exclusivamente ao par `(sessaoId, clienteId)` dono do outro lado, com **TTL de 10 s** e sem replay. Antes de entregar pelo SSE, `FiltroDeSinalDeVoz` revalida sessão, estado `ATIVA`, posse, negociação e autorização do contexto em transação somente leitura sem locks SQL.
- **Corte transacional e cotas:** `ColetaDeCortesDaTransacao` e `CorteDeVozJpa` encerram chamadas afetadas em lote antes de `commit` (`@Order(900)`), descartam avisos `CHAMADA` e emitem `voz.chamada`. As cotas em PostgreSQL limitam cada conta a **60 requisições / 10 s** (`VOZ_SINAL`) e **20 requisições / 1 h** (`VOZ_CREDENCIAIS`).

### 4. Evidência de áudio em denúncias: buffer circular em RAM e `bytea` restrito

- Durante uma chamada ativa, o `AudioWorklet` (`gravadorCircular.worklet.ts` + `BufferCircular`) mantém somente os últimos **60 segundos** (`960.000` amostras `Int16` a `16 kHz` mono) do áudio remoto em memória RAM. Ao encerrar ou descartar a chamada, o buffer é limpo.
- Nenhuma gravação é enviada sem ação do usuário: na denúncia de `ENCONTRO`, `MENSAGEM_ENCONTRO`, `CONEXAO` ou `MENSAGEM_CONEXAO`, o envio exige marcação explícita de consentimento (`consentimento=true`) dentro de **600 s** da criação da denúncia (medidos por `clock_timestamp()` no PG).
- O backend (`ClipesDeVoz`) valida o cabeçalho binário RIFF/WAVE PCM linear (`16.000 Hz`, mono, `16 bits`, `1.000–61.000 ms`, até `2.000.000 bytes`), ignorando nome de arquivo e `Content-Type` informado, com unicidade de 1 clipe por denúncia em `clipe_de_voz` (`V107`).
- O download administrativo (`GET /api/admin/denuncias/{id}/clipe`) passa por `ExigeSessao` (fail-closed em `/api/admin/**`) e `ExigeAdmin` (`Administradores`): lista `duora.admin.emails` normalizada por `Email.chaveDeBloqueio()` (lista vazia nega todos), bloqueio incondicional de `@teste.duora.invalid`, conta `ATIVA` e idade da sessão `< 12h` via `clock_timestamp()`.
- `RetencaoDeClipesDeVoz` (`clipes-de-voz`) remove clipes em lotes de `1.000` **30 dias após `denuncia.resolvida_em`**, preservando denúncias pendentes mesmo após exclusão da conta.

### 5. Emenda de 2026-12-11: em produção, só por relay do Cloudflare

Quem conversa no Duora não se conhece, e a ligação direta mostra o IP de uma pessoa para a outra. Esta emenda substitui a seção 2 em produção; o Coturn fica para desenvolvimento e testes.

- **Provedor por configuração:** `duora.turn.provedor` (`nenhum`, `coturn`, `cloudflare`) escolhe a implementação de `CredenciaisTurn`. Provedor sem os seus valores impede o boot, sem mostrar o valor.
- **Cloudflare Realtime TURN em vez de Coturn na VPS:** o Coturn abriria portas numa máquina compartilhada e gastaria a banda dela. A credencial vale **4 horas**, para cobrir uma conversa longa sem renovação; a reconexão pede outra.
- **`duora.turn.somente-relay=true` em produção**, garantido nos dois lados. O navegador usa `iceTransportPolicy: "relay"`, e o servidor só repassa candidato `relay` sem a origem (`SinalSemEndereco`): uma aba aberta antes do deploy ainda mandaria o IP.
- **Falha fechada:** sem provedor ou com o Cloudflare fora, a API responde `503 VOZ_FORA_DO_AR` e nunca volta para a ligação direta. Se o Cloudflare Realtime cair, não há voz.
- **Emissão fora da transação:** autorização e cota são confirmadas antes da chamada HTTP (3 s de conexão, 5 s de leitura, sem nova tentativa), para um serviço externo lento não segurar as travas das contas nem uma conexão do banco.
- **Segredos por diretório montado:** `application-prod.properties` importa `optional:configtree:/run/segredos/`. O que estiver ali vence o ambiente; sem os arquivos, o app sobe e a voz fica fora do ar.
- **Risco aceito:** a credencial pode ser usada fora da chamada enquanto vale. Contêm isso a cota de 20 por hora por conta e o cadastro fechado.

## Consequências

- **Positivas:** estado e posse consistentes entre múltiplas JVMs sem afinidade; sinalização efêmera sem exposição de SDP em histórico durável; credenciais TURN sem PII; defesa em profundidade no download administrativo e na coleta de clipes.
- **Negativas / custos:** maior número de consultas curtas no PostgreSQL (batimento 10 s, cotas e filtro de sinalização); áudio de denúncia em `bytea` exige teto estrito de `2.000.000 bytes` e retenção em lotes para controlar crescimento e WAL; o `coturn` local não valida TURN público nem comportamento de rede móvel 4G em aparelho físico (reservados à Etapa 10).

## Fontes primárias consultadas

- Context7 `/websites/w3_tr_webrtc` e `/coturn/coturn`
- [W3C WebRTC — *perfect negotiation* e `replaceTrack`](https://www.w3.org/TR/webrtc/)
- [W3C Media Capture and Streams — permissões](https://www.w3.org/TR/mediacapture-streams/)
- [W3C Web Audio API — `AudioWorklet`](https://webaudio.github.io/web-audio-api/)
- [WHATWG HTML — `HTMLMediaElement.play()` e `NotAllowedError`](https://html.spec.whatwg.org/multipage/media.html)
- [W3C WebRTC Statistics (`selectedCandidatePairId`, `inbound-rtp`)](https://www.w3.org/TR/webrtc-stats/)
- [Cloudflare Realtime TURN — geração de credenciais](https://developers.cloudflare.com/realtime/turn/generate-credentials/)
- [coturn — manual oficial `turnserver.1` (`use-auth-secret`, `static-auth-secret`)](https://github.com/coturn/coturn/blob/master/man/man1/turnserver.1)
- [PostgreSQL 18 — *Date/Time Functions* (`clock_timestamp()`)](https://www.postgresql.org/docs/18/functions-datetime.html)
