# API de Voz e Evidência de Áudio

Documentação fiel às rotas, payloads, eventos SSE, cotas e códigos de erro implementados no código em `17428bac5`.

## Convenções de segurança

- **Sessão obrigatória:** toda rota abaixo exige o cookie `duora_sessao` válido (`401 NAO_AUTENTICADO` caso ausente/inválido).
- **Mesma origem:** toda mutação (`POST`, `PUT`) exige o cabeçalho `X-Duora: 1` e `Origin`/`Host` compatíveis com loopback ou `duora.url-publica`.
- **Formato de erros:** `application/problem+json` (`ProblemDetail`) contendo `status`, `title`, `detail`, `codigo` e `mensagem`.

---

## Chamadas de voz (`/api/voz/chamadas`)

Implementado em `ChamadasController` e `CredenciaisController`.

### DTO `VisaoDaChamada`

```json
{
  "chamadaId": "01941234-5678-7000-8000-000000000001",
  "contexto": { "tipo": "ENCONTRO | CONEXAO", "id": "..." },
  "estado": "TOCANDO | ATIVA | ENCERRADA | RECUSADA | EXPIRADA",
  "educado": true,
  "versao": 1,
  "negociacao": 0,
  "toqueAte": "2026-12-05T10:00:45Z",
  "participacao": "PROPRIA | OUTRO_APARELHO | AINDA_NAO_ENTROU",
  "meuMicrofone": false,
  "microfoneDoOutro": false
}
```

- `contexto.tipo`: `ENCONTRO` (id opaco de encontro ativo) ou `CONEXAO` (UUID completo em forma canônica).
- `toqueAte`: instante ISO-8601 (ou `null` fora de `TOCANDO`); prazo de **45 segundos** pela hora do PostgreSQL (`clock_timestamp()`).
- `participacao`: visão da posse da chamada para o par `(sessaoId, clienteId)` solicitante.

### Rotas de ciclo de vida

| Método e rota | Corpo / Query | Resposta | Observações |
| --- | --- | --- | --- |
| `POST /api/voz/chamadas` | `{ "contexto": { "tipo", "id" }, "clienteId": "<UUID>" }` | `201 Created` (nova) ou `200 OK` (viva existente) -> `VisaoDaChamada` | Segundo pedido em `ENCONTRO` sem toque reivindica sem novo ID; em `CONEXAO` cria aviso `CHAMADA`. Com relay exigido e sem provedor, `503 VOZ_FORA_DO_AR` sem avisar a outra pessoa. |
| `GET /api/voz/chamadas/atual` | `?clienteId=<UUID>` | `200 OK` (`VisaoDaChamada`) ou `404 CHAMADA_INEXISTENTE` | Usa `Sessoes.vigente` sem lock nem renovação. |
| `GET /api/voz/chamadas/{id}` | `?clienteId=<UUID>` | `200 OK` (`VisaoDaChamada`) ou `404 CHAMADA_INEXISTENTE` | Filtra participante, expiração e autorização atual do contexto. |
| `POST /api/voz/chamadas/{id}/aceitar` | `{ "clienteId": "<UUID>", "negociacao": <long >= 0> }` | `200 OK` (`VisaoDaChamada`) | Destinatário aceita `TOCANDO` -> `ATIVA`, fixa posse (lease 30 s) e descarta avisos. |
| `POST /api/voz/chamadas/{id}/recusar` | `{ "clienteId": "<UUID>", "negociacao": <long >= 0> }` | `200 OK` (`VisaoDaChamada`) | Transiciona para `RECUSADA` e descarta avisos. |
| `POST /api/voz/chamadas/{id}/encerrar` | `{ "clienteId": "<UUID>", "negociacao": <long >= 0> }` | `200 OK` (`VisaoDaChamada`) | Transiciona para `ENCERRADA` e descarta avisos. Só o dono da posse encerra, e uma `negociacao` antiga também vale: quem desliga durante uma retomada ainda não viu a nova. |
| `POST /api/voz/chamadas/{id}/batimento` | `{ "clienteId": "<UUID>", "negociacao": <long >= 0> }` | `200 OK` (`VisaoDaChamada`) | Renova lease de 30 s do dono; não publica `voz.chamada`. |
| `POST /api/voz/chamadas/{id}/retomar` | `{ "clienteId": "<UUID>", "substituir": <boolean> }` | `200 OK` (`VisaoDaChamada`) | Transfere a posse para `(sessaoId, clienteId)` quando `substituir=true`, incrementando `negociacao`. |
| `PUT /api/voz/chamadas/{id}/microfone` | `{ "clienteId": "<UUID>", "negociacao": <long >= 0>, "ligado": <boolean> }` | `204 No Content` | Atualiza estado declarado `meuMicrofone` e publica `voz.chamada`. |

### Sinalização WebRTC (`POST /api/voz/chamadas/{id}/sinal`)

Aceita somente as chaves `clienteId`, `negociacao` e **exatamente uma** entre `descricao` ou `candidato`. Retorna `204 No Content`.

- **Descrição SDP:**
  ```json
  {
    "clienteId": "<UUID>",
    "negociacao": 1,
    "descricao": { "type": "offer | answer", "sdp": "..." }
  }
  ```
  Restrições (`SinalDeVoz.Descricao`): `type` deve ser `"offer"` ou `"answer"`; `sdp` não vazio, até `16.384` bytes UTF-8, sem caracteres de controle (exceto `\t`, `\r`, `\n`), com **exatamente uma** linha `m=audio ` e nenhuma outra seção `m=`.

- **Candidato ICE:**
  ```json
  {
    "clienteId": "<UUID>",
    "negociacao": 1,
    "candidato": {
      "candidate": "...",
      "sdpMid": "0",
      "sdpMLineIndex": 0,
      "usernameFragment": "..."
    }
  }
  ```
  `candidato` pode ser `null` (fim da coleta ICE). Quando objeto, exige `candidate` (até `1.024` bytes UTF-8); `sdpMid` e `usernameFragment` opcionais (até `256` bytes cada); `sdpMLineIndex` opcional (`>= 0`).

- **Sinal sem IP:** com `duora.turn.somente-relay=true`, o servidor limpa o sinal antes de publicar (`SinalSemEndereco`), porque uma aba antiga ou um cliente alterado ainda pode mandar o endereço de quem fala:
  - candidato que não é `relay`, solto ou dentro do SDP, é descartado; a resposta continua `204` e a cota é consumida;
  - candidato `relay` sai com `raddr 0.0.0.0 rport 0` e só com as extensões conhecidas (`generation`, `ufrag`, `network-id`, `network-cost`, `tcptype`);
  - as linhas `c=` e `a=rtcp:` do SDP saem com `IN IP4 0.0.0.0`; as demais não mudam;
  - o fim dos candidatos (`null` ou `candidate` vazio) passa.

  Com `false`, o sinal segue como veio.

### Credenciais TURN (`POST /api/voz/chamadas/{id}/credenciais`)

- **Payload:** `{ "clienteId": "<UUID>", "negociacao": <long >= 0> }`
- **Resposta (`200 OK`, `Cache-Control: no-store`):**
  ```json
  {
    "iceServers": [
      {
        "urls": ["turn:127.0.0.1:3478?transport=udp", "turn:127.0.0.1:3478?transport=tcp"],
        "username": "1764930000:0194...",
        "credential": "<HMAC-SHA1 Base64>"
      }
    ],
    "ttlSegundos": 600,
    "somenteRelay": false
  }
  ```
- **`somenteRelay`** repete `duora.turn.somente-relay`. Quando `true` (produção), o navegador só pode ligar com `iceTransportPolicy: "relay"`.
- **Provedor** (`duora.turn.provedor`):

  | Valor | `iceServers` | `ttlSegundos` |
  | --- | --- | --- |
  | `nenhum` (padrão) | `[]` | `600` |
  | `coturn` (desenvolvimento e testes) | um item, HMAC local | `600` |
  | `cloudflare` (produção) | um item, só URLs `turn:`/`turns:` | `14400` |

- **Voz fora do ar (`503 VOZ_FORA_DO_AR`):** quando o relay é exigido e não há provedor, ou quando o Cloudflare não responde em 3 s (conexão) / 5 s (leitura), responde com erro ou não devolve servidor TURN com credencial. A chamada continua aberta e dá para pedir de novo; nunca há volta para a ligação direta. A emissão acontece depois do commit que autoriza e consome a cota, então uma falha também conta nas 20 por hora.

---

## Eventos SSE (`GET /api/eventos`)

- **`voz.chamada`** (durável e emitido na abertura do stream via `EstadoInicialDaVoz` quando há chamada viva e autorizada):
  ```json
  { "chamadaId": "<UUID>", "versao": 2 }
  ```
- **`voz.sinal`** (efêmero, TTL de **10 s** no PostgreSQL, sem replay, enviado apenas ao `(sessaoId, clienteId)` dono do outro participante e revalidado por `FiltroDeSinalDeVoz` antes da entrega):
  ```json
  { "chamadaId": "<UUID>", "negociacao": 1, "descricao": { "type": "offer", "sdp": "..." } }
  ```
  ou
  ```json
  { "chamadaId": "<UUID>", "negociacao": 1, "candidato": { "candidate": "...", "sdpMid": "0", "sdpMLineIndex": 0, "usernameFragment": "..." } }
  ```

---

## Cotas compartilhadas (`voz_consumo_taxa`)

Implementado em `CotasDeVozJpa` (`V106`) com `pg_advisory_xact_lock` por conta e relógio `clock_timestamp()` do PostgreSQL:

| Regra | Limite | Janela | Operações contabilizadas |
| --- | --- | --- | --- |
| `VOZ_SINAL` | **60** requisições | **10 segundos** | abrir, aceitar, recusar, encerrar, batimento, retomar, microfone e sinal |
| `VOZ_CREDENCIAIS` | **20** requisições | **1 hora** | emissão de credenciais TURN (`POST .../credenciais`) |

Excesso retorna **`429 Too Many Requests`** com código `LIMITE_DE_TAXA`.

---

## Evidência de áudio em denúncia (`POST /api/denuncias/{id}/clipe`)

Implementado em `ClipeDeVozController` e `ClipesDeVoz`.

- **Content-Type:** `multipart/form-data`
- **Partes:**
  - `audio`: binário WAV RIFF/WAVE PCM linear (`audioFormat=1`), `16.000 Hz`, `1` canal (mono), `16 bits/amostra`, duração entre `1.000 ms` e `61.000 ms`, tamanho máximo `2.000.000 bytes`. Nome de arquivo e `Content-Type` da parte são ignorados como prova.
  - `consentimento`: parâmetro textual obrigatório (`"true"` ou `"false"`).
- **Regras:**
  - Apenas o autor da denúncia (`origem = PESSOA`); terceiro recebe `404 CONTEXTO_INEXISTENTE`.
  - Contextos aceitos: `ENCONTRO`, `MENSAGEM_ENCONTRO`, `CONEXAO`, `MENSAGEM_CONEXAO` (`IMAGEM_ENCONTRO` recebe `422 DENUNCIA_INVALIDA`).
  - Janela máxima de **600 segundos** após `denuncia.criada_em` (via `clock_timestamp()` do PostgreSQL).
  - Unicidade estrita de 1 clipe por denúncia.
- **Resposta:** `201 Created` (sem corpo).

---

## Download administrativo restrito (`GET /api/admin/denuncias/{id}/clipe`)

Implementado em `ClipeDeDenunciaController`, `ExigeAdmin`, `Administradores` e `ExigeSessao`.

- **Autorização:** exige sessão autenticada, conta `ATIVA`, e-mail normalizado via `Email.chaveDeBloqueio()` listado em `duora.admin.emails` (lista vazia nega todos), bloqueio incondicional de `@teste.duora.invalid` e idade da sessão `< min(duora.admin.sessao-maxima, PT12H)` no PostgreSQL (`clock_timestamp()`). `ExigeSessao` falha fechado para `/api/admin/**` se o provider administrativo estiver ausente.
- **Resposta (`200 OK`):**
  - `Content-Type: audio/wav`
  - `Cache-Control: no-store`
  - `X-Content-Type-Options: nosniff`
  - `Content-Disposition: attachment; filename="clipe-<id>.wav"`

---

## Catálogo de códigos de erro relevantes

| HTTP | Código | Origem |
| --- | --- | --- |
| `400` | `REQUISICAO_INVALIDA` / `CORPO_INVALIDO` | Payload ou parâmetros malformados |
| `401` | `NAO_AUTENTICADO` | Sessão ausente, expirada ou revogada |
| `403` | `ACESSO_NEGADO` | Conta fora da allowlist admin, inativa ou domínio de teste |
| `403` | `REAUTENTICACAO_NECESSARIA` | Sessão administrativa com idade `>= 12h` (ou `duora.admin.sessao-maxima`) |
| `404` | `CHAMADA_INEXISTENTE` | Chamada inexistente, expirada, terminal ou contexto não autorizado |
| `404` | `CONTEXTO_INEXISTENTE` | Denúncia inexistente ou pertencente a outro autor no upload de clipe |
| `404` | `CLIPE_INEXISTENTE` | Clipe ausente no endpoint administrativo |
| `409` | `VOZ_INDISPONIVEL` | Chamada viva simultânea em outro contexto/aparelho ou conflito de posse/negociação |
| `409` | `CLIPE_DUPLICADO` | Já existe clipe gravado para a denúncia |
| `413` | `CLIPE_GRANDE_DEMAIS` | Arquivo de áudio acima de `2.000.000 bytes` |
| `422` | `ACAO_INVALIDA` | Transição inválida para o estado atual da chamada |
| `422` | `SINAL_INVALIDO` / `SDP_INVALIDO` / `CANDIDATO_INVALIDO` | Envelope de sinalização, SDP ou candidato ICE inválidos |
| `422` | `CONSENTIMENTO_NECESSARIO` / `PRAZO_DO_CLIPE_EXPIRADO` / `CLIPE_INVALIDO` / `DENUNCIA_INVALIDA` | Regras de consentimento, janela de 600 s, WAV PCM 16kHz ou contexto de clipe |
| `429` | `LIMITE_DE_TAXA` | Excesso de `VOZ_SINAL` (60/10s) ou `VOZ_CREDENCIAIS` (20/1h) |
| `503` | `VOZ_FORA_DO_AR` | Relay exigido sem provedor de TURN, ou provedor sem responder, ao abrir a chamada ou pedir credenciais |
